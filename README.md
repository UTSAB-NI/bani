<p align="center"><img src="docs/icon.png" width="112" alt="Bani app icon: a capsule growing a sprout"></p>

# Bani

Bani (बानी, Nepali for "habit") is an Android app that helps you keep up a prescribed routine and see slow progress over months. You tick off medicines, take the same photos each day, and a plant grows as you go.

It was made for hair treatment, and also works for weight loss or anything else you want to follow over time.

| Garden | Today | History | Garden friends |
|---|---|---|---|
| ![Garden with a young tree and floating care tasks](docs/garden.png) | ![Today's checklist](docs/today.png) | ![Calendar of past days](docs/history.png) | ![Care streak and garden friends](docs/friends.png) |

The screenshots use made-up data.

## Install

1. Download the APK from the [latest release](https://github.com/UTSAB-NI/bani/releases/latest) on an Android 10 or newer phone.
2. Open it, and allow installs from that app if Android asks. Play Protect may warn you because Bani is not on the Play Store.

To update, install the newer APK over the old one. Your data stays. Do not uninstall first: that erases everything. Bani does not check for updates itself.

## Features

**Medicines and habits**
- Schedule each task every day, on set weekdays, or a number of times a week on any days.
- Reminders repeat until the task is done or skipped. Each task has its own interval, or can ring once.
- A morning reminder stops well before the evening dose, so a late dose is never pushed close to the next one.

**Photos**
- Choose your own angles, such as hairline or crown.
- Front and back camera, flash, zoom, a timer, and an overlay of an earlier photo to help you line up the next one.
- Import older photos. They keep their original date when the file has one.

**Motivation**
- Each day with a photo or a logged number grows a leaf, from seed to grand tree.
- The care streak forgives one missed day a week. Milestones bring garden friends, which stay even if the streak ends.
- Chapters, badges, and a letter to yourself that opens after 180 days.

**Records**
- A calendar shows what was done on any day, and when.
- Each day locks at midnight, so the history stays honest. Notes can still be edited.

## Privacy

Everything stays on the phone. Bani has no account and no internet permission, and its data is excluded from Android's cloud backup.

That also means nothing is saved elsewhere for you. Use **Edit journey > Backup and restore** to save a ZIP file of all data and photos. The ZIP is not encrypted, so keep it somewhere private.

## Build

You need the Android SDK with platform 37.2, and a JDK to start Gradle. The JDK bundled with Android Studio works.

```sh
export JAVA_HOME=/path/to/android-studio/jbr
export ANDROID_HOME=/path/to/Android/Sdk

./gradlew testDebugUnitTest   # unit tests
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/release/app-release.apk
```

Bani runs on Android 10 (API 29) and newer.

Release builds are signed with your computer's debug key (`~/.android/debug.keystore`). Back that file up: without it, a new build cannot install over the old one, and uninstalling erases the app's data.

## Code

Kotlin, Jetpack Compose, Room, CameraX and Coil, in one module. Everything is in `app/src/main/java/app/trackapp`. The package name is from before the app was called Bani; changing the application ID would make Android treat it as a different app.

| File | What it holds |
|---|---|
| `Data.kt` | Database, migrations, photo storage |
| `Care.kt` | Schedules, streaks and daily reports, as plain functions |
| `Game.kt` | Growth stages, chapters and badges |
| `Reminders.kt` | Alarms and notifications |
| `Garden.kt`, `Plant.kt`, `CareUi.kt`, `Friends.kt` | Main screen and its drawings |
| `CameraScreen.kt`, `Album.kt` | Taking and viewing photos |
| `LogScreen.kt`, `HistoryScreen.kt`, `PathScreen.kt`, `EditScreen.kt` | The other screens |
| `Backup.kt` | Export and restore |

When you change a database entity, raise `DB_VERSION`, add an `AutoMigration`, and commit the new file in `app/schemas`.

## Not medical advice

Bani records what you tell it. It does not check doses or interactions. Follow your doctor's instructions, and never take extra to make up for a missed dose.

## Credits

The typeface is [Baloo 2](https://github.com/EkType/Baloo2), under the [SIL Open Font License](BALOO2-OFL.txt).
