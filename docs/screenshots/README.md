# Screenshots

Files are named `<language>-<theme>-<number>-<screen>.png`:

| Screen | What it shows |
|---|---|
| `1-home` | Home screen with the widgets: Kharkiv 4×2 (clear, 24-hour timeline), Zaporizhzhia 2×2 (red level), Kyiv and Poltava one-line (clear, yellow level) |
| `2-app` | The app's main screen |
| `3-picker` | Choosing a community inside a district |
| `4-notification` | An alert notification over the home screen |
| `5-tile` | Quick Settings with the tile: Zaporizhzhia on alert. Only `dark`: on Android 14 Quick Settings is dark in both themes |

Languages are `uk` and `en`, themes `light` and `dark`: 18 files in all.

They are 1080×1920 24-bit PNGs without transparency, which fits Google Play's phone screenshot rules:
each side 320 to 3840 px, the long side at most twice the short one, no alpha channel. Play takes 2 to 8
screenshots per device type, so pick one language's set for each store listing language.

Taken on an Android 14 emulator with real alert data and the status bar in demo mode: the notification
screenshots on 21 December 2026 with the release build 1.6.2 (the alert icon with its exclamation mark),
the tile on 27 December 2026 with 1.7.0, the others on 20 December 2026 with 1.6.1.
