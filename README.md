# Lull

English &nbsp;&nbsp;|&nbsp;&nbsp; [简体中文](README_ZH.md)

Lull is an Xposed module for the X (Twitter) Android app, providing ad filtering, UI cleanup, and bilingual translation enhancements.

## Features

- **Module settings**: Adds a `Lull` entry at the top of X Settings (also accessible from LSPosed), with live updates.
- **Timeline ad filter**: Removes promoted posts, users, trends, upsells, and who-to-follow modules.
- **Google ad hiding**: Hides `NativeAdView` when present.
- **Hide home upgrade button**: Removes the Premium `Upgrade` button in the home header.
- **Hide sidebar items**: Selectively hides drawer items such as Premium, Money, Spaces, and Creator Studio.
- **Hide settings items**: Selectively hides entries from X's Settings screen.
- **Hide bottom tabs**: Selectively hides Explore, Grok, Notifications, and Chat tabs.
- **Local Premium UI unlock**: Bypasses client-side Premium UI gates only (no server-side perks).
- **Force enable Grok translation**: Bypasses server-side regional disablement (e.g. HK/MO proxies) for Grok post and auto-translation.
- **Bilingual Grok translation**: Shows translated text alongside the original post text.
- **Post share card**: Adds a `Share card` action to the X share sheet with light/dark, reply context, translation, stats, and watermark toggles.
- **Unlock all video downloads**: Bypasses author download restrictions for all X videos and GIFs, with readable filenames.

*More features are under development.*

## Supported Versions

- Android: 8.1 and later, minimum SDK 27.
- Xposed Framework: supporting libxposed API 102.

## Adapting & Wish Coding

If your X version isn't supported yet, or you'd like to add new features, you can adapt it locally with a Coding Agent:

1. Clone this repository and open it in your Coding Agent.
2. Connect your device over ADB with root access.
3. Send: "My device is connected via ADB. Check the LSPosed logs and adapt to the current X version." — or simply describe the feature you want.
