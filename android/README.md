# Android 测试包

包名为 `app.liuzhandeng`，可安装在 Android 8.0（API 26）及以上。页面使用手机自带的 WebView，系统组件不可用时会显示重试提示。页面、雨声和图片随 APK 提供，离线也能使用。提醒保存在应用内，到期后打开应用可以查看。

## Windows 构建

准备 JDK 17 或更新版本，以及 Android SDK Platform 35 和 Build Tools 35.0.0。在项目目录执行以下命令：

```powershell
.\android\build.ps1 -SdkRoot 'C:\Android\Sdk' -JavaHome 'C:\Java\jdk-21'
```

APK 输出到 `android/build/outputs/`。构建会复用 `android/.signing/` 下的本地测试签名，用同一个签名生成的较新版本可以覆盖安装。安装时可在手机上打开 APK，也可通过 ADB 安装。
