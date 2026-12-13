# Android app

A native app (Kotlin, Jetpack Compose, Material 3; Android's recommended architecture), built the way RudWallet's is: the same Gradle setup (`build-logic/` convention plugins, `gradle/libs.versions.toml`), Hilt, Retrofit, DataStore, and the same design system and sign-in, on RudRoutine's colours. It talks to the same server as the website (`web/`), which stays for browsers.

It also does what the website can't: the **Today widget** and the **reminders**. And it's **offline-first**: the routines, ticks, days set aside, settings and history all live in a database on the phone, which the app, the widget and the reminders work from, connection or not; a sync keeps it in step with the server (below).

- Package `com.rudnam.routine` (permanent once published), talking to https://routine.rudnam.com (`rudroutine.server` in `gradle.properties`; `-Prudroutine.server=http://10.0.2.2:8080` for a local server on the emulator).
- App changes reach phones only with a new app build; server changes reach them at once, so keep the API compatible with builds still in use (add fields; don't rename or remove them).

## Modules

| Module | What it does |
|---|---|
| `app` | The activity, the tabs (`ui/RudRoutineApp.kt`), the widget (`widget/`) and the reminders (`nudge/`). |
| `core:model` | Routines, days and history in plain Kotlin; `Today.currentAt` and `dayAt` work out the routine and the day on the phone, as the server does. |
| `core:network` | The API (`RoutineNetworkDataSource`, Retrofit), signed in with a bearer token and `X-App-Client`; sends `X-Time-Zone`. |
| `core:database` | The phone's routines (Room, `RoutineDatabase`): routines, items, ticks, days set aside and settings, each change marked `dirty` until the server has it. Schemas in `schemas/`: a new version adds a migration, never a destructive one, since unsynced changes live only here. |
| `core:datastore` | The session token (sealed with an Android Keystore key) and preferences (the theme: Settings › Appearance). |
| `core:data` | Repositories. `RoutineRepository` reads and writes the phone's database and works out a day and the history by habit there (`local/Days.kt`, as the server does; deleted routines are kept, archived, for it); `sync/Syncer.kt` syncs it with the server. |
| `core:designsystem`, `core:ui` | The look (from RudWallet, recoloured) and the server's messages in Japanese. |
| `feature:signin`, `today`, `history`, `routines` | The pages (`routines` has the Settings tab too). |

## Offline-first, and sync

Every change (a tick, "not today", a new routine, an item renamed, a setting) is saved in `core:database` at once and shows everywhere; nothing waits for the server. `Syncer` then sends what the server hasn't had, in one `POST /api/sync` that also brings back what changed there (on the website, through Claude, on another phone) since the last revision the phone saw:

- **When:** a couple of seconds after a change (WorkManager's `OutboxWorker`, once there's a connection, retrying until it works), on opening the app, from the widget, before a reminder decides whether to show, and every six hours.
- **New things made offline** get a `uid` on the phone, so they keep who they are on the server. The phone's own row IDs never leave it.
- **Clashes:** of two changes to the same thing, the later wins (by each device's clock, capped at the server's), and a deleted routine stays deleted. A change made while a sync is out is still `dirty`, so what comes back doesn't overwrite it; it goes with the next sync.
- **Signing out** empties the database, and with it anything not synced yet (as RudWallet does).
- **Updating from an older version:** the first sync sends what the old outbox held, by the old routes, then takes in everything.

## The widgets

`widget/TodayWidget.kt`: the routine whose time it is, in the web app's "Sky" look (its panel is the colour of the sky at the routine's start time: dawn, day, dusk or night). They draw at once from the phone's database (a new day after 04:00 shows nothing ticked), then sync. While the app runs, every change to today redraws them all.

There are five, each its own entry in the launcher's widget list, sized for a home screen four or five icons wide:

| Widget | Class, layout | What it shows |
|---|---|---|
| Today's routine | `TodayWidget`, `widget_today` | The sky card: up to eight items on a white sheet, each a tap to tick or untick. Kept the original class name, so widgets placed before stay. |
| Today's routine, light | `BandWidget`, `widget_band` | A plain card with the sky across its top, and the same list. |
| Next item | `NextWidget`, `widget_next` | 2×2: the count, and the next item to tick, one tap. |
| Next item, wide | `StripWidget`, `widget_strip` | One row: the next item and a big round tick. |
| Today's routine, see-through | `GlassWidget`, `widget_glass` | A light veil over the wallpaper, items in two columns (widgets can't blur what's behind them). |

Ticks from every widget go to `TodayWidget`. On Android 12 and later a list widget's rows are checkboxes (`layout-v31/widget_item*.xml`): the launcher ticks one at once, with the tick drawing itself in (`drawable/widget_tick_check*.xml`), then tells the app. When a routine is done, its sun (or moon) brightens in (a `ViewFlipper`, `anim/widget_sun_*.xml`). The list widgets have no "done" line: the ticks, the count and the sun say it; the next-item widgets show "Morning done." in place of the next item. Widgets can animate only these ways: a change of state the launcher applies to views it already shows. `WidgetScreenshotTest` draws each one.

## Reminders

`nudge/Nudges.kt`: one alarm per routine with its reminder on, at its start (`starts_at`), on the days of the week it's on (`resting` in `/api/today` has the routines not on today, so their alarms are set too) (`AlarmManager.setAndAllowWhileIdle`: within a few minutes, no exact-alarm permission). When it goes off, the phone syncs first (the website or Claude may have ticked it; offline, it goes by what it has) and shows a notification only if it isn't done or set aside: what's left, a tap to open the app, and **Not today**. Ticking the last item takes a shown reminder away. Alarms are set again after a restart, an update or a clock change. Android 13+ asks for the notification permission on the Routines page.

## Icon

One drawing, `web/public/icon.svg` (a latte seen from above, with a tick poured in the foam, on terracotta), is the icon everywhere. A vector drawable can't draw the foam or the soft shadows, so `./icons.sh` draws it into PNGs, in Docker: the web icons, `store_icon.png` (the Play listing's 512px icon, uploaded by hand), the launcher's foreground in each `mipmap-*` (the cup without its tile; `drawable/ic_launcher_gradient` is the tile), which the splash screen shows too, Android 13's themed icon (`ic_launcher_monochrome`: the same cup, its lightness turned into opacity, since the launcher tints it with one colour and keeps only that, so the foam and the coffee's swirls stay as texture), and the sign-in screen's logo. Run it after changing the SVG. The reminder's notification icon, which the system draws flat, is a vector drawn by hand, `drawable/ic_notification`: the cup's rim and the coffee, with a tick cut out of it.

## Build

You need a JDK 21 (`JAVA_HOME`) and the Android SDK (`ANDROID_HOME`) with platform 37, as for RudWallet.

```sh
cd android
./gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk ("RudRoutine Preview")
./gradlew installDebug             # onto the phone plugged in (USB debugging on)
./gradlew testDebugUnitTest        # unit tests
```

A debug build installs beside a release one as **RudRoutine Preview** (`com.rudnam.routine.preview`).

CI checks the app on every push and pull request (the `android` job in `.github/workflows/ci.yml`): the release build (unsigned, which also checks R8's shrinking), every module's tests (which draw the screens and the widget, kept as the `native-screenshots` artifact), Android Lint, and `check-viewmodels.sh` (every `@HiltViewModel` is in the app, or its page would crash).

## Releases

Releases go to the Play Console's **internal testing** track by themselves, as RudWallet's do (`.github/workflows/android-release.yml`):

- After CI passes on `main`, if `android/` changed since the last release, it builds and signs the app, keeps the `.apk` and `.aab` as a GitHub release `android-<versionCode>`, and uploads the `.aab` with `play-upload.sh`. Phones on the track update from Play. By hand: Actions → Android release → Run workflow, on `main`.
- The versionCode is one above the last `android-<n>` release; the versionName is `1.<n-1>` (`android-1` was 1.0, uploaded by hand).
- Signing: the upload key is in the `android-release` environment (main only), as secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD` and `ANDROID_KEY_PASSWORD`; the workflow checks the build is signed with it (SHA-256 `46:A6:84:D2:87:41:8D:D4:AB:83:6B:17:CA:AA:A5:51:5A:F5:81:F1:0C:DD:8F:99:23:7D:C4:B1:30:C9:87:05`). The key also lives in `~/.config/rudroutine/` (linked here, git-ignored) and is backed up in Google Drive ("RudRoutine signing key").
- Play upload needs no key: GitHub's OIDC token is traded for a Google one through workload identity federation (Google Cloud project `wallet-app-511308`, pool `github`, provider `rudroutine`, which only accepts this repository's `android-release` jobs on `main`) as the `play-publisher` service account, which the Play Console lets release RudRoutine to testing tracks. The environment's variables `GCP_WORKLOAD_IDENTITY_PROVIDER`, `PLAY_SERVICE_ACCOUNT` and `PLAY_TRACK` (`internal`) say where.

To build a signed release by hand instead, put `ROUTINE_KEYSTORE_PASSWORD`, `ROUTINE_KEY_PASSWORD`, `ROUTINE_VERSION_CODE` and `ROUTINE_VERSION_NAME` in the environment and run `./gradlew bundleRelease`.
