# Lull

English &nbsp;&nbsp;|&nbsp;&nbsp; [简体中文](README_ZH.md)

Lull is an Xposed module for the X (Twitter) Android app, providing ad filtering and bilingual translation enhancements.

## Features

- Filters promoted posts, promoted users, promoted trends, Premium upsells, explore/RTB promotions, and who-to-follow modules from the new URT timeline.
- Hides Google native ad views when the target app includes `NativeAdView`.
- Hides the Premium `Upgrade` button in the home header.
- Locally bypasses Premium UI gates (this only affects local UI and does not grant a real subscription or server-side benefits).
- Provides bilingual Grok translation: when enabled, it shows translation plus original text; when disabled, it lets the official UI render normally.
- Adds a `Bilingual translation` toggle to the official Grok translation bottom sheet.
- Updates the translation status action label to `Hide translation` while bilingual mode is enabled, and restores the official `Show original` label when disabled.

*More features are under development.*

## Supported Versions

- Android: 8.1 and later, minimum SDK 27.
- Xposed Framework: supporting libxposed API 102.

## Adapting & Wish Coding

If your X version isn't supported yet, or you'd like to add new features, you can adapt it locally with a Coding Agent:

1. Clone this repository and open it in your Coding Agent.
2. Connect your device over ADB with root access.
3. Send: "My device is connected via ADB. Check the LSPosed logs and adapt to the current X version." — or simply describe the feature you want.
