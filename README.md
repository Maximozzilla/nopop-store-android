# NoPop Store (Android)

Every NoPop game and app in one place. Browse the catalogue, see what's
new, spot updates for apps you already have, and install in one tap.

## The NoPop promise

> **No ads. No popups. Just play.**
> AD-FREE GAMES AND APPS

NoPop games and apps are **free and ad-free** — no ad banners, no popups
in the middle of your game, no accounts, and no tracking. New games and
apps are added daily, and existing apps are upgraded weekly.

## Features

- **Full catalogue** — games, learning apps and tools, with search and
  category filters. Works offline from a saved copy and refreshes itself
  when you're online.
- **Featured & new** rail, plus ✨ New and ↻ Upgraded badges.
- **Update detection** — the store checks which NoPop apps are on your
  phone and flags **⬆ Update available** when a newer version is out.
- **One-tap install** — downloads the APK and opens Android's installer.
  Android asks you to confirm each install; that's normal outside
  Google Play.
- **Daily update notifications** (optional, on/off in Settings) — a
  once-a-day background check for new apps and updates. Android may
  delay it to save battery; opening the store always checks instantly.

## Install

[⬇ Download NoPopStore-v1.1.apk](https://github.com/maximozzilla/nopop-store-android/releases/download/v1.1/NoPopStore-v1.1.apk)
on your phone and open it. Android may ask you to allow installs from
your browser once, and NoPop Store will ask once to be allowed to
install the apps you pick. Browse everything at
[maximozzilla.github.io/nopop](https://maximozzilla.github.io/nopop/).

## Build

Requires JDK 17 and Android SDK build-tools 34 + platform 34:

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_SDK_ROOT=/path/to/android-sdk
./build-apk.sh
```

This produces `build/NoPopStore-v1.1.apk`.

NoPop by Maximozzilla.
