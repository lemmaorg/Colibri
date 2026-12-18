# Colibri

Binaural beats player for Android and the browser.

![Colibri: picking a purpose changes the beat, and the display shows each ear's tone and the pulse between them](media/colibri.gif)

A binaural beats player. Pick a purpose (deep sleep, meditation, relaxation, focus), then adjust the carrier tone, beat frequency, waveform, background noise, volume, fades and a sleep timer. An animated display shows the left and right tones and the pulse between them. Use headphones.

It comes two ways from the same page:

- **Android app** (`app/`): plays in the background with the screen off, through a foreground service with a notification.
- **Web player**: play it online at **https://lemmaorg.github.io/Colibri/**. `app/assets/index.html` also runs on its own in any browser; the root `index.html` just forwards to it for GitHub Pages.

## What's in this folder

| Path | What it is |
|---|---|
| `app/assets/index.html` | The player UI (HTML, CSS, JS in one file) |
| `app/src/app/binaural/player/` | Java: `MainActivity` (WebView), `Engine` (tone generator), `PlayerService` (background playback) |
| `app/build.sh` | Command-line build |
| `keystore/` | Private signing key. Not in git (see `keystore/README.md`) |

## Build the APK

Linux (or WSL on Windows), no Android Studio needed:

```bash
sudo apt-get install aapt apksigner dalvik-exchange android-sdk-platform-23 zipalign openjdk-21-jdk
# Put debug.keystore and signing.env in keystore/ (from the signing-keys download), then:
app/build.sh    # -> app/build/Colibri.apk
adb install -r app/build/Colibri.apk
```

## Licence

MIT. See [LICENSE](LICENSE).
