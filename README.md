<p align="center"><img src="docs/icon.png" width="112" alt="Bani app icon: a capsule growing a sprout"></p>

# Bani

Bani (बानी, Nepali for "habit") is an Android app that helps you keep up a prescribed routine and see slow progress over months. You tick off medicines, take the same photos each day, and a plant grows as you go. An exercise journey has its own gym, where a character gets fitter with every workout.

It was made for hair treatment, and also works for exercise or anything else you want to follow over time.

| Garden | Football | Gym | Widgets |
|---|---|---|---|
| ![Garden with a young tree and floating care tasks](docs/garden.png) | ![Stadium at night with a player, the squad and floating care tasks](docs/stadium.png) | ![Gym with a character, a dog and a Finish workout button](docs/gym.png) | ![Two home screen widgets with buttons to tick each dose](docs/widget.png) |

| Today | History | Stats | Care streak |
|---|---|---|---|
| ![Today's checklist](docs/today.png) | ![Calendar of past days](docs/history.png) | ![How regularly each medicine was taken, and the doctor report](docs/stats.png) | ![Care streak and garden friends](docs/friends.png) |

| Photos | Compare: slide | Compare: both | By month |
|---|---|---|---|
| ![One photo on a dark full screen, with a strip of small photos below](docs/photo.png) | ![Before and after on one photo, split by a line you drag](docs/compare.png) | ![Before above after, zoomed to the same spot](docs/compare-both.png) | ![The first photo of each month](docs/months.png) |

The screenshots use made-up data. The heads are drawings, not results of a treatment.

## Install

1. Download the APK from the [latest release](https://github.com/UTSAB-NI/bani/releases/latest) on an Android 10 or newer phone.
2. Open it, and allow installs from that app if Android asks. Play Protect may warn you because Bani is not on the Play Store.

To update, install the newer APK over the old one. Your data stays. Do not uninstall first: that erases everything. Bani does not check for updates itself.

## Features

**Medicines and habits**
- Schedule each task every day, on set weekdays, a number of times a week, spaced from the last time you did it, or every few days, weeks or month.
- Each task belongs to the morning, afternoon, evening or any time. What is due now glows on the home page, and later ones are faded.
- Tap a task on the home page to read its instructions. Keep the automatic order by time of day, or drag the tasks into your own: pencil > **Arrange home page**.
- Enter how many doses are left, and the app warns you a week before they run out.
- A prescription can have an end date. The app says so a week before; after the last day the task and its reminders stop by themselves.
- Changing a schedule counts from that day on. Past days keep the schedule they had, so a streak is never rewritten.
- Reminders repeat until the task is done or skipped. Each task has its own interval, or can ring once.
- A morning reminder stops well before the evening dose, so a late dose is never pushed close to the next one.
- On the home page, hold a task to mark it done, so a stray touch does nothing.

**Photos**
- Choose your own angles, such as hairline or crown.
- Front and back camera, flash, zoom, a timer, and an overlay of an earlier photo to help you line up the next one.
- A volume key works as the shutter, for photos you cannot see yourself take.
- Import older photos. They keep their original date when the file has one.
- Swipe through your photos on the whole screen and zoom in.
- Compare two dates by dragging a line across one photo, one above the other with a shared zoom, or by flipping between them; play an angle as a time-lapse and save it as a video, or see one photo per month.

**Exercise**
- Aim to stay fit, lose weight or build muscle. One tap logs a workout; sets, reps and weights are optional.
- The character changes a little with every workout and reaches six stages, which are never lost. With a weight goal, its size follows your average weight.
- Full weeks in a row unlock shoes, a dumbbell rack, a dog and more. Rest days never break the run, and weight never earns or costs a reward.
- An older weight journey can move to the gym from **Edit journey**, with its data.

**Motivation**
- Each day with a photo or a logged number grows a leaf, from seed to grand tree.
- The care streak forgives one missed day a week. Milestones bring garden friends, which stay even if the streak ends.
- A football look for any journey except exercise: pencil > **Look**. The stadium grows, full days count as wins, and a six-month season has cups to win. Switching back and forth loses nothing.
- Chapters, badges, and a letter to yourself that opens after 180 days.

**Records**
- A calendar shows what was done on any day, and when.
- How regularly each medicine was taken, and charts for every number and exercise.
- Symptoms to pick from a list, and appointments with reminders.
- A PDF report for your doctor with all of this, and photos and notes if you want.
- A home screen widget for each journey shows its scene, streak and what is left today, with buttons to tick each task. A second tap confirms. The buttons show medicine names, so anyone who sees your home screen can read them.
- Each day locks at 3 AM the next morning, so a dose taken before bed can still be ticked and the history stays honest. Notes can still be edited.

## Privacy

Everything stays on the phone, unless you share a photo or report, save a video to the gallery, or turn on a backup. Bani has no account, and its data is excluded from Android's cloud backup. It uses the internet only for the Telegram copy, which is off until you set it up.

That also means nothing is saved elsewhere for you. **Edit journey > Backup and restore** has three ways to keep a copy. None of them is encrypted, so keep the files somewhere private.

- **Back up now** makes every copy you have set up below. With none set up, it saves one ZIP file with all data and photos where you choose.
- **Automatic backup** saves the same ZIP to a folder every 7, 15 or 30 days while the phone is charging, and keeps the last 2. If nothing changed since the last one, no new file is made.
- **Telegram copy** sends your records and new photos to your own group through your own bot, on Wi-Fi while charging. Each file holds different photos, so keep them all. If one was deleted, the next backup sends its photos again. To restore, download every file and select them together. Bot chats are not end-to-end encrypted. The bot token stays on the phone and is not part of any backup.

An optional lock asks for your fingerprint, face or PIN. It hides the screens; it does not encrypt the files.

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
| `Gym.kt` | Exercise stages, unlocks and body size, as plain functions |
| `Reminders.kt` | Alarms and notifications |
| `Garden.kt`, `Plant.kt`, `CareUi.kt`, `Arrange.kt`, `Friends.kt` | Main screen and its drawings |
| `GymUi.kt`, `Person.kt` | The gym and its drawings |
| `Season.kt`, `Football.kt`, `Matchday.kt`, `SeasonScreen.kt`, `PreviewScreen.kt` | The football look: rules, drawings and screens |
| `CameraScreen.kt`, `Album.kt`, `PhotoStage.kt`, `Compare.kt`, `TimeLapse.kt` | Taking, viewing and comparing photos |
| `LogScreen.kt`, `HistoryScreen.kt`, `PathScreen.kt`, `EditScreen.kt`, `Charts.kt` | The other screens |
| `Report.kt`, `Visits.kt` | Medicine statistics, the PDF report, and appointments |
| `Widget.kt`, `WidgetArt.kt`, `WidgetSetup.kt` | The home screen widget |
| `Backup.kt`, `AutoBackup.kt`, `Telegram.kt`, `BackupProgress.kt`, `Lock.kt` | Export and restore, automatic copies, app lock |

When you change a database entity, raise `DB_VERSION`, add an `AutoMigration`, and commit the new file in `app/schemas`.

## Not medical advice

Bani records what you tell it. It does not check doses or interactions. Follow your doctor's instructions, and never take extra to make up for a missed dose.

## Credits

The typeface is [Baloo 2](https://github.com/EkType/Baloo2), under the [SIL Open Font License](BALOO2-OFL.txt).

The football look is an unofficial fan drawing. Bani is not connected to or endorsed by FC Barcelona or any player. The club crest belongs to FC Barcelona.
