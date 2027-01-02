# Tabu's tracker

This app is dedicated to my wife.

An Android app for daily prayers, dhikr, Quran reading and everyday tasks, with alarms that can ring in your own voice.

It works offline, has no account and no ads, and does not ask for internet access.

| Today | Counter | Task alarm | Progress | Alerts |
|---|---|---|---|---|
| ![Today's prayers](docs/today.png) | ![Counting durud](docs/counter.png) | ![Choosing a sound for a task](docs/task-sound.png) | ![A week of progress](docs/progress.png) | ![Alert times](docs/alerts.png) |

## What it does

- **Prayers and daily tasks:** tick the five prayers, morning and evening dhikr, and Quran reading. Add your own daily tasks.
- **Late or missed:** mark it, write the reason, and get an alert next time that shows that reason. Your own reasons are suggested next time. Hold one to delete it from the list.
- **Counter:** set a daily number for a task, such as 100 durud, and tap to count.
- **To-do list:** add a task for any day, with an alert at a set time.
- **Your own voice:** record up to 1 minute and choose a different recording for each alarm. Hold a recording to rename it, record it again or delete it.
- **Progress:** see each week, your days in a row, and each reason you wrote with the times it happened.

Prayer times are not calculated. You set the times yourself and change them with the season.

### Alarm buttons

| Button | What happens |
|---|---|
| **I prayed** / **Done** | Ticks it for that day |
| **In 10 minutes** | Rings again in 10 minutes |
| **Dismiss** | Stops it. A daily alert also skips the next day, then comes back |

An alarm rings for up to 2 minutes, also when the phone is locked. After that it stays in the notifications.

## Install

Needs Android 8.1 or newer.

1. Download [tabu.apk](tabu.apk) to your phone and open it.
2. If the phone asks, allow installing apps from that source.
3. Allow notifications when the app asks. Allow the microphone if you want to record your voice.
4. In the app, open **Alerts** and tap **Test alert**, then lock the phone and wait for it to ring.

If alarms do not ring on time, turn off battery saving for the app in the phone's settings.

To update, install the newer APK over the old one. Your tasks and recordings stay.

## Privacy

Tasks, reasons and recordings are saved only in the app's own storage, and the app never sends them anywhere. If backup is turned on in the phone's settings, Android may include them in the phone's own backup. Uninstalling the app deletes them from the phone.

## For developers

The screens are one HTML page inside a small Java app. The Java code handles alarms, recording and saving.

| Path | What it is |
|---|---|
| `index.html` | All screens and their logic |
| `android/src/MainActivity.java` | Shows the page and connects it to the phone |
| `android/src/Alerts.java` | Plans the alerts and handles their buttons |
| `android/src/AlertReceiver.java` | Wakes the app for alarms, restarts and clock changes |
| `android/src/RingService.java` | Keeps the alarm sounding while the app is closed |
| `android/src/RingActivity.java` | The full-screen alarm |
| `android/src/Voices.java` | Records and plays voices |
| `build_apk.py` | Builds and signs `tabu.apk`, without Gradle |
| `tests/test.cjs` | Tests the page in Chrome with a pretend phone and clock |

### Build

`build_apk.py` needs Python 3 and these tools in `~/.local/share/android-build`, or in the folder named by `ANDROID_BUILD`:

| Folder | Contents |
|---|---|
| `dl/jdk/<any name>/` | JDK 17 |
| `dl/bt/android-15/` | Android SDK Build-Tools 35 |
| `dl/pf/android-35/` | Android SDK Platform 35 |

```bash
python3 build_apk.py
```

The first build creates a signing key: `android/signing.p12` and `android/signing-password.txt`. Git ignores both. Back them up and never share them, because phones accept an update only when it is signed with the same key.

### Test

Needs Node.js and Google Chrome.

```bash
npm install --no-save playwright
node tests/test.cjs
```

The tests cover the page. Check ringing, recording and restarts on a phone or an emulator.
