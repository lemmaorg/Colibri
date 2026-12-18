# Colibri (binaural beats player): notes for Claude Code

The Java package stays `app.binaural.player`: changing it would make Android treat the app as a different one.

Android app (package `app.binaural.player`, v1.0, minSdk 23, targetSdk 33) that wraps a single-page web player. Owner: Steven.

## Layout
- `app/assets/index.html`: the whole UI and the browser version of the player (Web Audio). Must keep working when opened directly in a browser.
- In the app, `window.Native` is the Java bridge. In a browser there is none, so `index.html` defines a stand-in: `makeDSP` is a port of `Engine.loop()` running in an AudioWorklet (ScriptProcessor fallback), with the same `play/update/stop/earTest/state/night` calls. Change the sound in both places, `Engine.java` and `makeDSP`.
- `app/src/app/binaural/player/MainActivity.java`: WebView host and the JS bridge.
- `Engine.java`: native tone generation (left/right sine or other waveforms, noise, fades) so audio keeps going with the screen off.
- `PlayerService.java`: foreground service and its notification.

## Build
- No Gradle. `app/build.sh` uses aapt, javac (--release 8), dalvik-exchange, zipalign, apksigner with `/usr/lib/android-sdk/platforms/android-23/android.jar`.
- Signing reads `keystore/signing.env`. Never commit anything in `keystore/`.
- Bump `versionCode` and `versionName` in `app/AndroidManifest.xml` for each release.

## Conventions
- No network calls or tracking. Audio is generated locally.
- Presets should stay grounded: say plainly what research does and doesn't show about binaural beats.
