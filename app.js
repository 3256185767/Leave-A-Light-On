(() => {
  'use strict';

  const storageKey = 'liuzhandeng.reminder.v1';
  const minute = 60_000;
  const screens = [...document.querySelectorAll('[data-screen]')];
  const comfortMessage = document.querySelector('#comfort-message');
  const comfortNext = document.querySelector('#comfort-next');
  const comfortMessages = [
    comfortMessage.textContent,
    '想不出下一步，就先待一会儿。',
    '这一会儿，你不用解释什么。',
    '歇一下，也是在照顾自己。',
    '今天做得少一点也可以。',
    '能做到哪儿，就先到哪儿。',
    '如果事情太多，就先挑一件最省力的。',
    '先歇一歇，等有力气了再说。',
    '如果想找人陪，说一句「我有点累」就够了。',
    '这一会儿，慢一点也可以。',
  ];
  let comfortIndex = 0;
  const rainToggle = document.querySelector('#rain-toggle');
  const rainLabel = document.querySelector('#rain-label');
  const rainStatus = document.querySelector('#rain-status');
  const form = document.querySelector('#reminder-form');
  const note = document.querySelector('#reminder-note');
  const delays = [...form.querySelectorAll('[name="delay"]')];
  const customField = document.querySelector('#custom-field');
  const customMinutes = document.querySelector('#custom-minutes');
  const formError = document.querySelector('#form-error');
  const storageNote = document.querySelector('#form-storage-note');
  const active = document.querySelector('#reminder-active');
  const activeTitle = document.querySelector('#active-title');
  const activeNote = document.querySelector('#active-note');
  const activeTime = document.querySelector('#active-time');
  const activeCountdown = document.querySelector('#active-countdown');
  const cancel = document.querySelector('#cancel-reminder');
  const finish = document.querySelector('#finish-reminder');
  const edit = document.querySelector('#edit-reminder');
  const dueBanner = document.querySelector('#due-banner');
  const dueBannerNote = document.querySelector('#due-banner-note');
  const dateFormatter = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric' });
  const timeFormatter = new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });

  let currentScreen = 'home';
  let editing = false;
  let timer;
  let reminder = null;
  let storage;
  try {
    storage = window.localStorage;
    reminder = parseReminder(storage.getItem(storageKey));
  } catch {
    storage = undefined;
  }

  let audioContext;
  let rainBuffer;
  let rain;
  let rainRequested = false;
  let rainRequest = 0;

  function setText(element, text) {
    if (element.textContent !== text) element.textContent = text;
  }

  function focusHeading(heading) {
    heading.tabIndex = -1;
    heading.focus({ preventScroll: true });
  }

  comfortNext.addEventListener('click', () => {
    comfortIndex = (comfortIndex + 1) % comfortMessages.length;
    setText(comfortMessage, comfortMessages[comfortIndex]);
  });

  function parseReminder(value) {
    if (value === null) return null;
    try {
      const data = JSON.parse(value);
      if (data && typeof data.note === 'string' && data.note.trim() &&
          Number.isSafeInteger(data.dueAt) && data.dueAt > 0 &&
          data.dueAt <= 8.64e15 && Number.isInteger(data.delay) &&
          data.delay >= 1 && data.delay <= 1440) {
        return { note: data.note, dueAt: data.dueAt, delay: data.delay };
      }
    } catch {
      return null;
    }
    return null;
  }

  function setReminder(next) {
    reminder = next;
    editing = false;
    if (storage) {
      try {
        if (next) storage.setItem(storageKey, JSON.stringify(next));
        else storage.removeItem(storageKey);
      } catch {
        // Clear any outdated reminder if reads and deletes remain available.
        try { storage.removeItem(storageKey); } catch { /* Keep the current reminder in memory. */ }
        storage = undefined;
      }
    }
    syncReminder();
  }

  function updateCustomField() {
    const custom = delays.some((delay) => delay.checked && delay.value === 'custom');
    customField.hidden = !custom;
    customMinutes.disabled = !custom;
  }

  function resetForm() {
    form.reset();
    clearError();
    updateCustomField();
  }

  function clearError() {
    formError.hidden = true;
    setText(formError, '');
    note.removeAttribute('aria-invalid');
    customMinutes.removeAttribute('aria-invalid');
  }

  function showError(input, text) {
    setText(formError, text);
    formError.hidden = false;
    input.setAttribute('aria-invalid', 'true');
    input.focus();
  }

  function syncReminder() {
    window.clearTimeout(timer);
    storageNote.hidden = Boolean(storage);
    if (!storage) setText(storageNote, '提醒会保留到这个页面关闭。');

    const now = Date.now();
    const remaining = reminder ? reminder.dueAt - now : 0;
    const due = Boolean(reminder) && remaining <= 0;
    const focusWillBeHidden = currentScreen === 'reminder' && due && !active.hidden &&
      (document.activeElement === cancel || document.activeElement === edit);
    const focusWasEditing = currentScreen === 'reminder' && due && editing &&
      form.contains(document.activeElement);

    if (due) editing = false;
    form.hidden = Boolean(reminder) && !editing;
    active.hidden = !form.hidden;
    dueBanner.hidden = !due || currentScreen === 'reminder';
    if (due) setText(dueBannerNote, reminder.note);

    if (!reminder) return;

    const at = new Date(reminder.dueAt);
    const today = new Date(now).toDateString() === at.toDateString();
    const day = today ? '今天' : dateFormatter.format(at);
    setText(activeTitle, due ? '到约好的时间了' : '提醒已设好');
    setText(activeNote, reminder.note);
    setText(activeTime, `${day} ${timeFormatter.format(at)}`);
    if (activeTime.tagName === 'TIME') activeTime.dateTime = at.toISOString();
    activeCountdown.hidden = due;
    cancel.hidden = due;
    if (edit) edit.hidden = due;
    finish.hidden = !due;

    if (due) {
      if (focusWillBeHidden || focusWasEditing) focusHeading(activeTitle);
      return;
    }

    const seconds = Math.ceil(remaining / 1000);
    const hours = Math.floor(seconds / 3600);
    const minutes = Math.floor(seconds / 60) % 60;
    const rest = seconds % 60;
    const elapsed = [hours && `${hours} 小时`, minutes && `${minutes} 分`, `${rest} 秒`]
      .filter(Boolean).join(' ');
    setText(activeCountdown, `还有 ${elapsed}`);
    timer = window.setTimeout(syncReminder, (remaining % 1000) || 1000);
  }

  function route(focus) {
    const requestedScreen = window.location.hash.slice(1);
    const next = screens.find((screen) => screen.dataset.screen === requestedScreen) ||
      screens.find((screen) => screen.dataset.screen === 'home');
    const previousScreen = currentScreen;
    currentScreen = next.dataset.screen;
    if (currentScreen !== 'reminder' && editing) {
      editing = false;
      resetForm();
    }
    if (previousScreen === 'company' && currentScreen !== 'company') {
      stopRain();
      setRainStatus('');
    }
    for (const screen of screens) screen.hidden = screen !== next;
    syncReminder();
    if (focus) {
      window.scrollTo(0, 0);
      focusHeading(next.querySelector('[data-heading]'));
    }
  }

  function updateRainButton() {
    rainToggle.setAttribute('aria-pressed', String(rainRequested));
    setText(rainLabel, rainRequested ? '暂停雨声' : '播放雨声');
  }

  function setRainStatus(message) {
    if (!rainStatus) return;
    rainStatus.hidden = !message;
    setText(rainStatus, message);
  }

  function stopRain() {
    rainRequest += 1;
    rainRequested = false;
    updateRainButton();
    if (!rain) return;

    const now = audioContext.currentTime;
    rain.gain.gain.cancelScheduledValues(now);
    rain.gain.gain.setTargetAtTime(0, now, 0.02);
    rain.source.stop(now + 0.12);
    rain = undefined;
  }

  function makeRainBuffer(context) {
    const buffer = context.createBuffer(2, 5 * context.sampleRate, context.sampleRate);
    for (let channel = 0; channel < buffer.numberOfChannels; channel += 1) {
      const samples = buffer.getChannelData(channel);
      let smoothed = 0;
      for (let index = 0; index < samples.length; index += 1) {
        const noise = Math.random() * 2 - 1;
        smoothed = 0.86 * smoothed + 0.14 * noise;
        samples[index] = 0.72 * smoothed + 0.14 * noise;
      }
    }
    return buffer;
  }

  rainToggle.addEventListener('click', async () => {
    if (rainRequested) {
      stopRain();
      return;
    }

    const request = ++rainRequest;
    rainRequested = true;
    updateRainButton();
    setRainStatus('');
    try {
      const Audio = window.AudioContext || window.webkitAudioContext;
      if (!audioContext) audioContext = new Audio();
      await audioContext.resume();
      if (request !== rainRequest || currentScreen !== 'company') return;

      if (!rainBuffer) rainBuffer = makeRainBuffer(audioContext);
      const source = audioContext.createBufferSource();
      source.buffer = rainBuffer;
      source.loop = true;
      const filter = audioContext.createBiquadFilter();
      filter.type = 'highpass';
      filter.frequency.value = 180;
      const gain = audioContext.createGain();
      gain.gain.value = 0;
      source.connect(filter).connect(gain).connect(audioContext.destination);
      source.addEventListener('ended', () => {
        source.disconnect();
        filter.disconnect();
        gain.disconnect();
      }, { once: true });
      source.start();
      gain.gain.setTargetAtTime(0.28, audioContext.currentTime, 0.10);
      rain = { source, gain };
    } catch {
      if (request === rainRequest) {
        stopRain();
        setRainStatus('暂时无法播放雨声，仍然可以在这里待一会儿。');
      }
    }
  });

  form.noValidate = true;
  form.addEventListener('input', clearError);
  form.addEventListener('change', updateCustomField);
  form.addEventListener('submit', (event) => {
    event.preventDefault();
    clearError();
    const text = note.value.trim();
    if (!text) {
      showError(note, '写下一件想提醒自己的事。');
      return;
    }

    const selection = delays.find((delay) => delay.checked);
    const interval = selection.value === 'custom' ? customMinutes.valueAsNumber : Number(selection.value);
    if (!Number.isInteger(interval) || interval < 1 || interval > 1440) {
      showError(customMinutes, '请输入 1 到 1440 之间的整分钟数。');
      return;
    }

    setReminder({ note: text, dueAt: Date.now() + interval * minute, delay: interval });
    resetForm();
    focusHeading(activeTitle);
  });

  function dismissReminder() {
    resetForm();
    setReminder(null);
    note.focus();
  }

  cancel.addEventListener('click', dismissReminder);
  finish.addEventListener('click', dismissReminder);
  edit.addEventListener('click', () => {
    if (!reminder || reminder.dueAt <= Date.now()) {
      syncReminder();
      return;
    }
    editing = true;
    note.value = reminder.note;
    const delay = delays.find((option) => Number(option.value) === reminder.delay);
    (delay || delays.find((option) => option.value === 'custom')).checked = true;
    customMinutes.value = delay ? '' : reminder.delay;
    clearError();
    updateCustomField();
    syncReminder();
    note.focus();
  });

  window.addEventListener('hashchange', () => route(true));
  window.addEventListener('focus', syncReminder);
  window.addEventListener('pageshow', syncReminder);
  window.addEventListener('pagehide', stopRain);
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) syncReminder();
  });
  window.addEventListener('storage', (event) => {
    if (!storage || event.storageArea !== storage || (event.key !== storageKey && event.key !== null)) return;
    reminder = parseReminder(storage.getItem(storageKey));
    editing = false;
    resetForm();
    syncReminder();
  });

  updateRainButton();
  updateCustomField();
  route(false);
})();
