[CmdletBinding()]
param(
    [string]$SdkRoot,
    [string]$JavaHome
)

$ErrorActionPreference = 'Stop'

function Invoke-BuildTool {
    param([string]$Path, [string[]]$Arguments)

    & $Path @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "$(Split-Path -Leaf $Path) exited with code $LASTEXITCODE."
    }
}

if (-not $SdkRoot) { $SdkRoot = $env:ANDROID_HOME }
if (-not $SdkRoot) { $SdkRoot = $env:ANDROID_SDK_ROOT }
if (-not $SdkRoot -and $env:LOCALAPPDATA) {
    $SdkRoot = Join-Path $env:LOCALAPPDATA 'Android/Sdk'
}
if (-not $SdkRoot -or -not (Test-Path -LiteralPath $SdkRoot -PathType Container)) {
    throw 'Set ANDROID_HOME or pass -SdkRoot with the Android SDK directory.'
}
$SdkRoot = (Resolve-Path -LiteralPath $SdkRoot).ProviderPath

if (-not $JavaHome) { $JavaHome = $env:JAVA_HOME }
if (-not $JavaHome) {
    $javacCommand = Get-Command javac.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($javacCommand) { $JavaHome = Split-Path -Parent (Split-Path -Parent $javacCommand.Source) }
}
if (-not $JavaHome -or -not (Test-Path -LiteralPath $JavaHome -PathType Container)) {
    throw 'Set JAVA_HOME or pass -JavaHome with the JDK 17 or later directory.'
}
$JavaHome = (Resolve-Path -LiteralPath $JavaHome).ProviderPath

$platformJar = Join-Path $SdkRoot 'platforms/android-35/android.jar'
$buildTools = Join-Path $SdkRoot 'build-tools/35.0.0'
$aapt2 = Join-Path $buildTools 'aapt2.exe'
$d8 = Join-Path $buildTools 'd8.bat'
$zipalign = Join-Path $buildTools 'zipalign.exe'
$apksigner = Join-Path $buildTools 'apksigner.bat'
foreach ($file in @($platformJar, $aapt2, $d8, $zipalign, $apksigner)) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) {
        throw "Missing $file. Install Android SDK Platform 35 and Build Tools 35.0.0."
    }
}

$javac = Join-Path $JavaHome 'bin/javac.exe'
$jar = Join-Path $JavaHome 'bin/jar.exe'
$keytool = Join-Path $JavaHome 'bin/keytool.exe'
foreach ($file in @((Join-Path $JavaHome 'bin/java.exe'), $javac, $jar, $keytool)) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) {
        throw "Missing $file. Pass -JavaHome pointing to a complete JDK 17 or later."
    }
}

$compilerVersion = & $javac '-version'
if ($LASTEXITCODE -ne 0 -or $compilerVersion -notmatch '^javac (\d+)' -or [int]$Matches[1] -lt 17) {
    throw "JDK 17 or later is required. Detected: $compilerVersion"
}

$repoRoot = Split-Path -Parent $PSScriptRoot
$manifestPath = Join-Path $PSScriptRoot 'AndroidManifest.xml'
$resourceDirectory = Join-Path $PSScriptRoot 'res'
$sourceDirectory = Join-Path $PSScriptRoot 'src'
[xml]$manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8
$androidNamespace = 'http://schemas.android.com/apk/res/android'
$version = $manifest.DocumentElement.GetAttribute('versionName', $androidNamespace)
$usesSdk = $manifest.DocumentElement.SelectSingleNode('uses-sdk')
if ($version -notmatch '^[0-9][0-9A-Za-z._-]*$') {
    throw 'AndroidManifest.xml must declare a versionName suitable for an APK filename.'
}
if (-not $usesSdk -or $usesSdk.GetAttribute('minSdkVersion', $androidNamespace) -notmatch '^[1-9][0-9]*$') {
    throw 'AndroidManifest.xml must declare a numeric minSdkVersion.'
}
$minSdk = $usesSdk.GetAttribute('minSdkVersion', $androidNamespace)
$buildDirectory = Join-Path $PSScriptRoot 'build'
$outputDirectory = Join-Path $buildDirectory 'outputs'
$signingDirectory = Join-Path $PSScriptRoot '.signing'
# Some Windows SDK tools cannot open project paths containing non-ASCII characters.
$workRoot = [System.IO.Path]::GetTempPath()
$buildId = [guid]::NewGuid().ToString('N')
$workDirectory = Join-Path $workRoot "liuzhandeng-build-$buildId"
$buildManifest = Join-Path $workDirectory 'AndroidManifest.xml'
$buildResources = Join-Path $workDirectory 'res'
$buildSources = Join-Path $workDirectory 'src'
$generatedDirectory = Join-Path $workDirectory 'generated'
$classesDirectory = Join-Path $workDirectory 'classes'
$dexDirectory = Join-Path $workDirectory 'dex'
$compiledResources = Join-Path $workDirectory 'resources.zip'
$unsignedApk = Join-Path $workDirectory 'unsigned.apk'
$alignedApk = Join-Path $workDirectory 'aligned.apk'
$signedApk = Join-Path $workDirectory 'signed.apk'
$classesJar = Join-Path $workDirectory 'classes.jar'
$debugKey = Join-Path $signingDirectory 'debug.keystore'
$buildKey = Join-Path $workDirectory 'debug.keystore'
$outputApk = Join-Path $outputDirectory "liuzhandeng-v$version.apk"
$outputCandidate = Join-Path $outputDirectory ".build-$buildId.apk"
$previousApk = Join-Path $outputDirectory ".previous-$buildId.apk"

$previousJavaHome = $env:JAVA_HOME
$env:JAVA_HOME = $JavaHome
try {
    foreach ($directory in @($outputDirectory, $signingDirectory, $generatedDirectory, $classesDirectory, $dexDirectory)) {
        [System.IO.Directory]::CreateDirectory($directory) | Out-Null
    }
    Copy-Item -LiteralPath $manifestPath -Destination $buildManifest
    Copy-Item -LiteralPath $resourceDirectory -Destination $buildResources -Recurse
    Copy-Item -LiteralPath $sourceDirectory -Destination $buildSources -Recurse
    Invoke-BuildTool $aapt2 @('compile', '--dir', $buildResources, '-o', $compiledResources)
    Invoke-BuildTool $aapt2 @(
        'link', '-I', $platformJar, '--manifest', $buildManifest, '--debug-mode',
        '--java', $generatedDirectory, '-o', $unsignedApk, $compiledResources
    )

    $sources = @(Get-ChildItem -LiteralPath $buildSources -Recurse -File -Filter '*.java' | Sort-Object FullName)
    if ($sources.Count -eq 0) { throw "No Java sources found under $sourceDirectory." }
    $generatedSources = @(Get-ChildItem -LiteralPath $generatedDirectory -Recurse -File -Filter '*.java' | Sort-Object FullName)
    $sourcePaths = @($sources.FullName) + @($generatedSources | ForEach-Object FullName)
    Invoke-BuildTool $javac (@('--release', '8', '-encoding', 'UTF-8', '-g', '-classpath', $platformJar, '-d', $classesDirectory) + $sourcePaths)
    Invoke-BuildTool $jar @('--create', '--file', $classesJar, '-C', $classesDirectory, '.')
    Invoke-BuildTool $d8 @('--debug', '--min-api', $minSdk, '--lib', $platformJar, '--output', $dexDirectory, $classesJar)

    if (-not (Test-Path -LiteralPath (Join-Path $dexDirectory 'classes.dex') -PathType Leaf)) {
        throw 'The dex compiler did not produce classes.dex.'
    }
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [System.IO.Compression.ZipFile]::Open($unsignedApk, [System.IO.Compression.ZipArchiveMode]::Update)
    try {
        # Windows AAPT2 can emit backslashes in nested asset names, which Android cannot open.
        foreach ($asset in @('index.html', 'style.css', 'app.js', 'lamp.webp')) {
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
                $archive, (Join-Path $repoRoot $asset), "assets/web/$asset", [System.IO.Compression.CompressionLevel]::Optimal
            ) | Out-Null
        }
        $dexFiles = Get-ChildItem -LiteralPath $dexDirectory -File -Filter 'classes*.dex' | Sort-Object Name
        foreach ($dexFile in $dexFiles) {
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
                $archive, $dexFile.FullName, $dexFile.Name, [System.IO.Compression.CompressionLevel]::NoCompression
            ) | Out-Null
        }
    } finally {
        $archive.Dispose()
    }
    Invoke-BuildTool $zipalign @('-f', '4', $unsignedApk, $alignedApk)

    if (-not [System.IO.File]::Exists($debugKey)) {
        $candidateKey = Join-Path $signingDirectory ".debug-$buildId.keystore"
        try {
            Invoke-BuildTool $keytool @(
                '-genkeypair', '-keystore', $buildKey, '-storetype', 'PKCS12',
                '-storepass', 'android', '-keypass', 'android', '-alias', 'androiddebugkey',
                '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=Android Debug,O=Android,C=US'
            )
            [System.IO.File]::Copy($buildKey, $candidateKey)
            try {
                [System.IO.File]::Move($candidateKey, $debugKey)
            } catch [System.IO.IOException] {
                if (-not [System.IO.File]::Exists($debugKey)) { throw }
            }
        } finally {
            [System.IO.File]::Delete($candidateKey)
        }
    }
    [System.IO.File]::Copy($debugKey, $buildKey, $true)

    Invoke-BuildTool $apksigner @(
        'sign', '--ks', $buildKey, '--ks-key-alias', 'androiddebugkey', '--ks-pass', 'pass:android',
        '--key-pass', 'pass:android', '--out', $signedApk, $alignedApk
    )
    Invoke-BuildTool $apksigner @('verify', '--verbose', '--print-certs', $signedApk)
    Invoke-BuildTool $zipalign @('-c', '4', $signedApk)

    [System.IO.File]::Copy($signedApk, $outputCandidate)
    try {
        [System.IO.File]::Move($outputCandidate, $outputApk)
    } catch [System.IO.IOException] {
        if (-not [System.IO.File]::Exists($outputApk)) { throw }
        [System.IO.File]::Replace($outputCandidate, $outputApk, $previousApk)
    }
    Write-Output "APK: $outputApk"
} finally {
    $env:JAVA_HOME = $previousJavaHome
    foreach ($temporaryApk in @($outputCandidate, $previousApk)) {
        if ([System.IO.File]::Exists($temporaryApk)) { [System.IO.File]::Delete($temporaryApk) }
    }
    if (Test-Path -LiteralPath $workDirectory -PathType Container) {
        $workItem = Get-Item -LiteralPath $workDirectory
        $resolvedWorkRoot = (Resolve-Path -LiteralPath $workRoot).ProviderPath.TrimEnd('\', '/')
        $expectedDirectory = $resolvedWorkRoot + [System.IO.Path]::DirectorySeparatorChar
        $resolvedWorkDirectory = (Resolve-Path -LiteralPath $workDirectory).ProviderPath
        if ($resolvedWorkDirectory.StartsWith($expectedDirectory, [System.StringComparison]::OrdinalIgnoreCase) -and
            $workItem.Parent.FullName -eq $resolvedWorkRoot -and
            -not ($workItem.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -and
            -not ($workItem.Parent.Attributes -band [System.IO.FileAttributes]::ReparsePoint)) {
            Remove-Item -LiteralPath $workDirectory -Recurse -Force
        }
    }
}
