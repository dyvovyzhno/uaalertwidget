# UA Alerts Widget

Android home-screen widget that shows whether there is an air raid alert right now in a chosen
Ukrainian community, when the current state started, and the last 24 hours of alerts as a timeline.

- Red when an alert is on, amber for the yellow (drone) level, calm blue with a check mark when clear, gray with a
  question mark and "No fresh data" when the data is over 12 minutes old, for example without internet.
- Follows the phone's light or dark theme.
- Sizes: compact one-line, 2×2, and wide 4×2 with the 24-hour timeline.
- Refreshes about every 5 minutes (as Android allows); tap the widget to refresh now.
- A Quick Settings tile for one community, the first in the app's list or another chosen in the app, by the same rules:
  a triangle on alert, a check mark when clear, a question mark without fresh data. Android picks the colors of tiles,
  so the icon and the words carry the state. A tap refreshes, a long press opens the app; a button in the app adds the
  tile (Android 13 and newer).
- A new user chooses their community on the first start, also without internet; until then nothing is watched and
  nothing notifies. (Up to 1.6.7 everyone started with Kharkiv; those who update keep what they had.)
- Choose a widget's community when adding it or from widget settings.
  An alert for the community's district or oblast counts as an alert for the community.
- The app lists every community on a widget, plus any added in the app to follow without a widget,
  each with its state now and its alerts over the last 24 hours.
- Notifies when an alert starts, its level changes, or it ends (an air alert also while another threat, such as
  artillery, stays on): within about a minute through a push
  from the server in `firebase/`, otherwise at the next 5-minute check. Set per community: with sound,
  silent (still pops up, but makes no sound and does not pause music), or off. In Android's notification
  settings each community is a group of its own with the channels "Alert started" and "All clear".
- Ukrainian and English, following the phone's language.
- Tells you about new versions: the app checks GitHub releases once a day, and its button downloads the new
  version in the browser.

Data: Ukraine Alarm (api.ukrainealarm.com). The app reads it through [siren.pp.ua](https://siren.pp.ua), a public
mirror of the service; the push server also gets Ukraine Alarm's webhooks directly, so notifications come seconds
after a change. When the mirror does not answer, the app asks its own server, which reads Ukraine Alarm itself.

## Download

For phones with Android 8.0 or newer. The app is not on Google Play yet, so you install it from a file.

1. On the phone, open the [latest version](https://github.com/dyvovyzhno/uaalertwidget/releases/latest).
2. Under **Assets**, tap the file `UAAlertsWidget-….apk`. The browser downloads it.
3. Open the downloaded file. If Android says installs from this source are not allowed, tap **Settings**,
   turn on **Allow from this source**, go back and tap **Install**.
4. If Google Play Protect warns about an unknown app, tap **More details**, then **Install anyway**.
5. Open the app "Тривога Віджет" and choose your community. To see it on the home screen, tap **Add widget to home
   screen** and choose the widget's community.
   You can also add the widget the usual way: touch and hold the home screen, then **Widgets**, **Тривога Віджет**.

When a new version is out, the app shows a notification and a **Download update** button. The browser downloads the
file; open it and tap **Update**, as with the first install. The app does not install updates itself: Google Play
Protect blocks any sideloaded app that may install apps as harmful (up to 1.6.3 this app had that permission, and
Play Protect said "Harmful app blocked").

#### Check where a download came from

Since 1.6.3 every APK on the Releases page is built by GitHub Actions from the release's commit, not on anyone's
computer, and GitHub signs a record of it (a build provenance attestation). The release notes name the commit,
the APK's SHA-256 and the signing certificate.

- The app shows its commit under the help text: "Version 1.6.3 · commit 1a2b3c4", the first 7 characters of the
  commit in the release notes. Tap it to open the commit on GitHub.
- The file's SHA-256 matches the release notes (GitHub also shows it next to the file under **Assets**):
  `Get-FileHash UAAlertsWidget-1.6.3-15.apk` in PowerShell, `sha256sum` on Linux, `shasum -a 256` on macOS.
- With the [GitHub CLI](https://cli.github.com), signed in to any GitHub account,
  `gh attestation verify UAAlertsWidget-1.6.3-15.apk --repo dyvovyzhno/uaalertwidget` checks GitHub's signature
  and shows which commit and workflow built the file.

### Завантажити

Для телефонів з Android 8.0 або новішим. У Google Play застосунку поки немає, тому його встановлюють з файлу.

1. На телефоні відкрийте [останню версію](https://github.com/dyvovyzhno/uaalertwidget/releases/latest).
2. У розділі **Assets** натисніть на файл `UAAlertsWidget-….apk`. Браузер його завантажить.
3. Відкрийте завантажений файл. Якщо Android каже, що встановлення з цього джерела заборонене, натисніть
   **Налаштування**, увімкніть **Дозволити з цього джерела**, поверніться назад і натисніть **Установити**.
4. Якщо Google Play Захист попереджає про невідомий застосунок, натисніть **Докладніше**, потім **Усе одно встановити**.
5. Відкрийте застосунок «Тривога Віджет» і виберіть свою громаду. Щоб бачити її на головному екрані, натисніть
   **Додати віджет на головний екран** і виберіть громаду для віджета.
   Віджет можна додати і звичайним способом: довго натисніть на головний екран, далі **Віджети**, **Тривога Віджет**.

Коли виходить нова версія, застосунок покаже сповіщення і кнопку **Завантажити оновлення**. Браузер завантажить файл;
відкрийте його і натисніть **Оновити**, як під час першого встановлення. Сам застосунок оновлень не встановлює: Google
Play Захист блокує як шкідливий будь-який застосунок не з Google Play, якому дозволено встановлювати застосунки (до 1.6.3
цей застосунок мав такий дозвіл, і Play Захист називав його шкідливим).

#### Як перевірити, звідки файл

Починаючи з 1.6.3, кожен APK на сторінці релізів збирає GitHub Actions з коміту цього релізу, а не чийсь
комп'ютер, і GitHub підписує запис про це (атестацію походження збірки). У нотатках релізу вказано коміт,
SHA-256 файлу APK і сертифікат підпису.

- Застосунок показує свій коміт під текстом довідки: «Версія 1.6.3 · коміт 1a2b3c4», це перші 7 символів коміту
  з нотаток релізу. Натисніть на нього, щоб відкрити коміт на GitHub.
- SHA-256 файлу збігається з нотатками релізу (GitHub також показує його біля файлу в **Assets**):
  `Get-FileHash UAAlertsWidget-1.6.3-15.apk` у PowerShell, `sha256sum` у Linux, `shasum -a 256` у macOS.
- З [GitHub CLI](https://cli.github.com), увійшовши в будь-який обліковий запис GitHub, команда
  `gh attestation verify UAAlertsWidget-1.6.3-15.apk --repo dyvovyzhno/uaalertwidget` перевіряє підпис GitHub
  і показує, з якого коміту й яким workflow зібрано файл.

## Screenshots

<p>
<img src="docs/screenshots/uk-dark-1-home.png" width="200" alt="Home screen with widgets">
<img src="docs/screenshots/uk-light-2-app.png" width="200" alt="The app">
<img src="docs/screenshots/uk-dark-3-picker.png" width="200" alt="Choosing a community">
<img src="docs/screenshots/uk-light-4-notification.png" width="200" alt="Alert notification">
<img src="docs/screenshots/uk-dark-5-tile.png" width="200" alt="Quick Settings tile">
</p>
<p>
<img src="docs/screenshots/en-light-1-home.png" width="200" alt="Home screen with widgets, English">
<img src="docs/screenshots/en-dark-2-app.png" width="200" alt="The app, English">
<img src="docs/screenshots/en-light-3-picker.png" width="200" alt="Choosing a community, English">
<img src="docs/screenshots/en-dark-4-notification.png" width="200" alt="Alert notification, English">
<img src="docs/screenshots/en-dark-5-tile.png" width="200" alt="Quick Settings tile, English">
</p>

All 18 screenshots, in Ukrainian and English and in the light and dark theme, are in
[docs/screenshots](docs/screenshots).

## Repository layout

- `android/`: the Android app (Java, Gradle).
- `firebase/`: the push server, a Cloud Function that watches the alerts.
- `ios/`: reserved for a future iOS version.

## Environments

The Android app has three build flavors so each stage can be tested on its own, side by side on one phone:

| Flavor | Application id | Launcher label | Use |
|---|---|---|---|
| `dev` | `se.muntian.uaalertwidget.dev` | Тривога Віджет DEV | local testing, later a local mock or own server |
| `staging` | `se.muntian.uaalertwidget.staging` | Тривога Віджет STG | checking a release candidate before it goes out |
| `prod` | `se.muntian.uaalertwidget` | Тривога Віджет | the real app |

Per-environment settings (data source URL, update source, labels, icon color) live in `android/app/build.gradle`
under `productFlavors` and reach the code through `BuildConfig`. All three read siren.pp.ua; only prod checks for
app updates. Widgets of `dev` and `staging` carry a small "DEV" or "STG" mark at the top (`src/test-copy/res`), and
otherwise look as in prod. `dev` can also talk to a mock server on the computer over plain HTTP (the emulator sees the computer
as `10.0.2.2`), also in place of the app's own server (`-Puaaw.devFallbackUrl=http://10.0.2.2:8790/alerts.json`):

```
./gradlew assembleDevDebug -Puaaw.devApiUrl=http://10.0.2.2:8080/api/v3/ -Puaaw.devUpdateUrl=http://10.0.2.2:8765/latest.json
```

## Code (Android)

All in `android/app/src/main/java/se/muntian/uaalertwidget/`:

| Class | Does |
|---|---|
| `AlertWidgetProvider` | the widget's entry points: Android's widget events, a tap, the 5-minute tick, reboot, app update |
| `Refresher` | plans the next tick, then fetches every place in use within Android's time limit, saves, redraws |
| `RefreshJob` | the same as an expedited job for a tap and the 5-minute tick in Battery Saver, when Android gives a broadcast no network |
| `SirenApi`, `Http` | every request to siren.pp.ua; the one HTTP client |
| `LiveList` | the alerts on now and how new they are: from siren.pp.ua, or from the app's own server when the mirror fails |
| `Overlay` | what a webhook push said, laid over that list until the list shows it too |
| `KnownList` | the watched places' part of the last list, for when a push comes and no list can be fetched |
| `AlertState` | the state of one place: worked out from the live list and the history, saved per place |
| `AlertText` | the words for a state, in Ukrainian or English |
| `WidgetRenderer`, `Palette` | the widget's layouts for each size, its colors by day and night, the 24-hour bar |
| `Region`, `RegionPickerActivity` | a place, the place of each widget, and the picker |
| `Places` | the watched places: those added in the app and those on widgets; tells a new user from an update |
| `App` | runs first when the app starts and lets `Places` decide that, before anything else is saved |
| `MainActivity` | the app screen: a card per place with its notification setting |
| `Updater` | new versions from GitHub releases: check, notify, open the APK in the browser |
| `Notifier` | the alert notifications: each place's mode, what changed, telling it; a channel group per place |
| `Push`, `AlertMessagingService` | Firebase Cloud Messaging: topics of the places in use; a push starts a refresh |
| `BuildInfo` | the commit the app is built from, shown next to the version and linked to GitHub |

The app carries a copy of the list of communities, `android/app/src/main/assets/regions.json`, for a first start without
internet; otherwise it fetches the list and keeps it for a week. To renew the copy before a release:
`curl -o android/app/src/main/assets/regions.json https://siren.pp.ua/api/v3/regions`, then run the unit tests.

Third-party notices shown in the app ("Licenses and sources"): `android/app/src/main/assets/licenses.txt`.
Update it when a dependency is added (`./gradlew :app:dependencies --configuration prodReleaseRuntimeClasspath`).

Unit tests for the alert logic, names and update parsing are in `android/app/src/test/`:
`./gradlew testProdDebugUnitTest`. GitHub Actions runs them and builds every flavor on each push.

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

## Releases and updates

Releases are built by GitHub Actions (`.github/workflows/release.yml`) from a version tag, so each APK can be traced
to its commit (see [Check where a download came from](#check-where-a-download-came-from)).

They are signed with one permanent key. The original is kept outside the repository, in
`~/.uaalertwidget-signing/` (`release.jks` and `keystore.properties`). **Keep a backup of that folder**: an update
signed with any other key will not install, so losing the key means everyone reinstalls the app. A copy, with
`google-services.json`, is stored as secrets in the repository's `release` environment on GitHub, which only
version tags (`v*`) can use. To set it up or change it: `cd android`, then `.\release-secrets.ps1` (it prints none
of the secrets).

To publish a version:

1. Raise `versionCode` and `versionName` in `android/app/build.gradle`, commit and push.
2. `cd android`, then `.\release.ps1 -Notes "What changed"` on Windows, or `./release.sh --notes "What changed"` on
   macOS and Linux.

Both scripts do the same: run the unit tests, tag the commit with the notes as the tag's message and push the tag. The
workflow then checks that the tag matches `versionName` and that `versionCode` is above the latest release, builds and
signs the prod APK, checks that it carries the release certificate (`uaaw.signingCertSha256` in
`android/gradle.properties`) and the tagged commit, attests it and publishes the release in the repository named by
`uaaw.updateRepo`: the tag's message, then the commit, the APK's SHA-256 and the certificate. The script waits for it
and prints the link. If the build fails for good, delete the tag (`git push origin :refs/tags/v1.2.3`,
`git tag -d v1.2.3`), fix the cause and run the script again.

Once it is published, a second workflow (`.github/workflows/app-distribution.yml`) gives the same APK and notes to the
testers in [Firebase App Distribution](https://console.firebase.google.com/project/uaalertwidget/appdistribution), group
`friends`, so a copy from either place updates from the other. Firebase keeps a release for 150 days. If the upload
fails, the GitHub release is not affected: re-run it, or upload any release by hand in Actions > App Distribution > Run
workflow. No key is stored for it: Google Cloud trusts that workflow's own GitHub token (workload identity pool
`github`), only for that file on `main`, and the service account `github-app-distribution` may do nothing but App
Distribution. Renaming the file means changing the provider's condition in Google Cloud as well.

`.\release.ps1 -Notes "..." -DryRun` (`./release.sh --notes "..." --dry-run`) builds the release APK on this computer
with the local key and publishes nothing. A pull request that changes the release build runs the workflow as a dry
run, with a throwaway key; its summary shows the notes it would publish.

Installed apps find the release within a day (or when opened) and show a notification and a "Download update"
button, which opens the APK in the browser; Android installs it when the user opens the file. The app must never ask
for a permission to install or remove apps (`REQUEST_INSTALL_PACKAGES` and the like): Google Play Protect blocks such
a sideloaded app as harmful. The manifest removes them even if a library adds one, and both workflows run
`android/check-permissions.sh` on the built APKs.

To try the updater end to end, build a dev copy and a "newer" one with `-Puaaw.testVersionCode=99`, serve the newer
APK and a `latest.json` in the shape of GitHub's latest-release answer from the computer, and point
`-Puaaw.devUpdateUrl` at it.

## Push server

`firebase/functions/index.js` runs once a minute in Firebase (project `uaalertwidget`, region europe-central2).
It reads the active alerts from siren.pp.ua, compares them with the last minute (kept in Firestore,
`watch/active`) and sends a data message to FCM topic `r<regionId>` for every region whose alerts started,
ended or changed. Sooner than that, `ukrainealarmWebhook` pushes each Ukraine Alarm webhook to the same topic a few
seconds after the change (see [Ukraine Alarm webhooks](#ukraine-alarm-webhooks)); the minute check is the fallback. The app subscribes to the topics of its places, their districts and oblasts. A push carries
no text: it makes the app refresh, and the app decides what to show, so the push and the 5-minute check
can never disagree.

The app's Firebase config, `android/app/google-services.json`, is not in git (download it from the Firebase
console: Project settings, Your apps). Without it the app builds and works, with notifications from the
5-minute checks only. The release scripts refuse to build a release without it.

Deploy (needs the Blaze plan, for the scheduler; at this volume it stays within the free quotas):

```powershell
npm install -g firebase-tools
firebase login
cd firebase/functions; npm install; npm test; cd ..
firebase deploy --only functions,firestore,hosting
```

Logs: `firebase functions:log` or Google Cloud console, Logging.

### Alert kinds catalog

No public list names every kind of alert the source can send, so the push server keeps one from what it sees
(`firebase/functions/kinds.js`). Every minute, after the pushes:

- Firestore collection `alertKinds`: one document per alert type, level and reason, such as `AIR · Yellow` or
  `ARTILLERY · Red`, with when it was first and last seen, how many times a place went on alert with it
  (`starts`), the most places at once, an example place, the most recent start and the raw JSON of one alert.
- Collection `alertFields`: every field name in the answer, such as `activeAlerts[].activeAlertLevels[].reason`,
  with the first value that was not empty. A new field (a list of threats, say) shows up here.

Each new kind, new field, or first value of a field that was always empty is also logged as a warning that
starts with `catalog:`.

To look: [Firestore in the Firebase console](https://console.firebase.google.com/project/uaalertwidget/firestore/databases/-default-/data/~2FalertKinds),
or `firebase functions:log --only watchAlerts` for the `catalog:` lines. The catalog is kept in memory between
runs, so it reads Firestore only after a cold start and writes only what changed, plus `lastSeen` of a kind that is
on every 10 minutes: a few hundred writes a day, inside the free quota. Nothing in the app reads it; it is for
deciding what the app should show.

### Ukraine Alarm webhooks

siren.pp.ua mirrors the official Ukraine Alarm API (api.ukrainealarm.com, key from their site, about one request a
minute per key). Its list has nothing more than the mirror, but its webhooks may: their documentation shows a
reason such as "Missile threat" in each change. `ukrainealarmWebhook` (in `index.js`, checks in `webhook.js`)
receives them, refuses any request without Ukraine Alarm's signature (RSA-SHA256 over `<timestamp>.<body>`, at most
5 minutes old), logs every body (`firebase functions:log --only ukrainealarmWebhook`) and records what it names in
the collections `webhookKinds` (type, level, reason; first and last seen, events, activations, an example region)
and `webhookFields`. The reason has been empty in webhooks too.

Each webhook is pushed at once to topic `r<regionId>`, with the region's levels for that alert type after the change
(`type`, `lv` such as `Red:<start ms>,Yellow:<start ms>` or empty when over, `at`, `src: hook`). A webhook comes 1 to
4 seconds after the change; siren.pp.ua shows it 3 to 8 seconds after, and the minute check up to a minute after.
So the app (1.6.5 and later, `Overlay.java`) lays the push over the list it fetches until siren.pp.ua shows the same
or something newer, for at most 10 minutes. Older versions just refresh on it.

Since 1.6.7 a push that starts an alert or raises its level is told before any request, so a bad connection neither
delays nor loses it (`Refresher.push`). An end, or a lower level, waits for the list. When no list can be fetched, the
push is laid over the last one the app got, if that is at most 10 minutes old; with an older one the end is not
told until a list comes, since another alert may have started unseen, and the widget turns gray meanwhile.

The key is a Firebase secret, `UKRAINEALARM_KEY` (set with `firebase functions:secrets:set UKRAINEALARM_KEY`, then
deploy again: `alertsNow` below reads it). Subscribing the key to the receiver, from `firebase/`, and `Delete` instead
of `Post` to stop:

```powershell
$key = firebase functions:secrets:access UKRAINEALARM_KEY
$hook = @{webHookUrl = "https://europe-central2-uaalertwidget.cloudfunctions.net/ukrainealarmWebhook"} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri https://api.ukrainealarm.com/api/v3/webhook -Headers @{Authorization = $key} -ContentType application/json -Body $hook
```

### When siren.pp.ua does not answer

The app then asks https://uaalertwidget.web.app/alerts.json (`LiveList.java`). Firebase Hosting passes the request to
the function `alertsNow` (`index.js`, `fallback.js`), which asks Ukraine Alarm for the whole list with the project's
key; the key is never in the app. The answer is `{"at": <ms>, "alerts": [...]}`, the alerts in the shape of siren.pp.ua
with only the fields the app reads, about 2 KB compressed.

- **When the app asks.** The mirror fails, sends an empty list (some areas are always on alert), or says in its
  `X-Snapshot-Age` header that its list is over 3 minutes old. Otherwise the server is not asked at all.
- **Age.** `at` is when Ukraine Alarm was asked. An answer lives until the next minute, in the function and in
  Hosting's cache together, so it is about a minute old at most. If Ukraine Alarm fails, the last list is given out for
  3 minutes, then the answer is 503. The app counts the age by the server's clock, refuses anything over 5 minutes, and
  shows "data as of" as always when it has nothing newer. A list older than what a place already shows does not change
  it, and webhook pushes are laid over it like over the mirror's.
- **Limits.** Ukraine Alarm allows about one request a minute per key; the function (one instance at most) keeps to
  that however many phones ask. Hosting answers the rest of the minute from its cache, so an outage costs about one
  short function run a minute per Hosting location, and nothing when the mirror works.
- **Not covered.** The 24-hour history and the list of communities come only from siren.pp.ua: during an outage the
  history the phone has stays, and new alerts are added to it as the phone sees them; the list is the last one fetched
  or the copy inside the app.

Deploy with `firebase deploy --only functions,hosting`. To look: `firebase functions:log --only alertsNow`; a line that
starts with `fallback:` is a request Ukraine Alarm did not answer.

## License

[MIT](LICENSE). The alert data and the libraries inside the app have their own terms, listed in
`android/app/src/main/assets/licenses.txt` and in the app under "Licenses and sources".
