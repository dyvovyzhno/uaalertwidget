# UA Alerts Widget

Android home-screen widget that shows whether there is an air raid alert right now in a chosen
Ukrainian community (default: Kharkiv city), when the current state started, and the last 24 hours
of alerts as a timeline.

- Red when an alert is on, amber for the yellow (drone) level, calm blue with a check mark when clear.
- Follows the phone's light or dark theme.
- Sizes: compact one-line, 2×2, and wide 4×2 with the 24-hour timeline.
- Refreshes about every 5 minutes (as Android allows); tap the widget to refresh now.
- Choose the community when adding a widget, from widget settings, or in the app for all widgets.
  An alert for the community's district or oblast counts as an alert for the community.

Data: [siren.pp.ua](https://siren.pp.ua), a public mirror of the Ukraine Alarm service.

## Repository layout

- `android/`: the Android app (Java, Gradle).
- `ios/`: reserved for a future iOS version.

## Environments

The Android app has three build flavors so each stage can be tested on its own, side by side on one phone:

| Flavor | Application id | Launcher label | Use |
|---|---|---|---|
| `dev` | `se.muntian.uaalertwidget.dev` | Тривога Віджет DEV | local testing, later a local mock or own server |
| `staging` | `se.muntian.uaalertwidget.staging` | Тривога Віджет STG | checking a release candidate before it goes out |
| `prod` | `se.muntian.uaalertwidget` | Тривога Віджет | the real app |

Per-environment settings (data source URL, labels, icon color) live in `android/app/build.gradle`
under `productFlavors` and reach the code through `BuildConfig` (`BuildConfig.ENV`, `BuildConfig.API_BASE_URL`).
All three point at siren.pp.ua for now.

## Build (Android)

Needs JDK 17+ and the Android SDK (platform 34, build-tools 34).

```
# android/local.properties
sdk.dir=C\:\\path\\to\\Android\\sdk
```

```
cd android
./gradlew assembleProdDebug      # or assembleDevDebug, assembleStagingDebug, assembleDebug for all
```

APKs are written to `android/app/build/outputs/apk/<flavor>/debug/`. Install it on the phone and allow
installs from unknown sources when asked.
