# Android app

A native app (Kotlin, Jetpack Compose, Material 3; Android's recommended architecture), built the way RudWallet's is: the same Gradle setup (`build-logic/` convention plugins, `gradle/libs.versions.toml`), Hilt, Retrofit, DataStore, and the same design system and sign-in, on RudRoutine's colours. It talks to the same server as the website (`web/`), which stays for browsers.

It also does what the website can't: the **Today widget** and the **reminders**.

- Package `com.rudnam.routine` (permanent once published), talking to https://routine.rudnam.com (`rudroutine.server` in `gradle.properties`; `-Prudroutine.server=http://10.0.2.2:8080` for a local server on the emulator).
- App changes reach phones only with a new app build; server changes reach them at once, so keep the API compatible with builds still in use (add fields; don't rename or remove them).

## Modules

| Module | What it does |
|---|---|
| `app` | The activity, the tabs (`ui/RudRoutineApp.kt`), the widget (`widget/`) and the reminders (`nudge/`). |
| `core:model` | Routines, days and history in plain Kotlin; `Today.currentAt` and `dayAt` work out the routine and the day on the phone, as the server does. |
| `core:network` | The API (`RoutineNetworkDataSource`, Retrofit), signed in with a bearer token and `X-App-Client`; sends `X-Time-Zone`. |
| `core:datastore` | The session token (sealed with an Android Keystore key) and preferences. |
| `core:data` | Repositories. `RoutineRepository` keeps today on the phone, so the widget and the reminders work offline; a tick shows at once and is taken back if the server can't be reached. |
| `core:designsystem`, `core:ui` | The look (from RudWallet, recoloured) and the server's messages in Japanese. |
| `feature:signin`, `today`, `history`, `routines` | The pages. |

## The widget

`widget/TodayWidget.kt`: the routine whose time it is, up to eight items, each row a tap to tick or untick. It draws at once from what the phone has kept (a new day after 04:00 shows nothing ticked), then asks the server. While the app runs, every change to today redraws it.

## Reminders

`nudge/Nudges.kt`: one alarm per routine with a reminder time (`AlarmManager.setAndAllowWhileIdle`: within a few minutes, no exact-alarm permission). When it goes off, the phone asks the server how the routine stands (the website or Claude may have ticked it) and shows a notification only if it isn't done or set aside: what's left, a tap to open the app, and **Not today**. Ticking the last item takes a shown reminder away. Alarms are set again after a restart, an update or a clock change. Android 13+ asks for the notification permission on the Routines page.

## Build

You need a JDK 21 (`JAVA_HOME`) and the Android SDK (`ANDROID_HOME`) with platform 37, as for RudWallet.

```sh
cd android
./gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk ("RudRoutine Preview")
./gradlew installDebug             # onto the phone plugged in (USB debugging on)
./gradlew testDebugUnitTest        # unit tests
```

A debug build installs beside a release one as **RudRoutine Preview** (`com.rudnam.routine.preview`). Release signing (`android.keystore`, `signing-key.txt`) isn't set up yet: make a key the way RudWallet's README describes before the first release, and back it up.
