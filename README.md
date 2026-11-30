# Contour EQ

Contour EQ is a native, offline, no-root equalizer for Android 13 and later. It stores independent profiles for the phone speaker, wired media devices, and Bluetooth media devices. Switching outputs while EQ is on loads the associated profile automatically.

Version 1.1 uses a monochrome theme with red accents and a dot-matrix wordmark. New built-in presets include Sub-bass, Warm balance, Clear speech, Bass cleanup, V-shaped, and Treble lift. Saved presets are listed at the top of the picker.

## Use the app

1. Open Contour EQ and switch on EQ. The media output and the Android effect state appear in the top card.
2. Select a preset or use the five band buttons and the Frequency, Gain, and Bandwidth sliders. Edits persist for the current output as an unsaved preset. **Save as…** also adds a named preset to the picker for use on any output.
3. For a quick comparison, select **Test cut · 500 Hz**, play the test signal, and toggle EQ. The lower tone should get quieter when the playback path supports the effect.

The graph shows the target peaking-filter response. Android's DynamicsProcessing approximates it with ordered frequency slices, typically 48. Narrow bass bands can be less precise. The automatic input trim shown next to the graph provides headroom for boosts.

The app first tries Android's shared media mix. That API is deprecated and coverage depends on the device, route, and playback path. If the mix is unavailable, the app can attach to playback apps that share an EQ session. The **Help** dialog includes a session-only mode, which can be useful on a route that bypasses the shared mix. Turn on EQ before starting playback if the player only announces its session once. Direct, offloaded, remote, or separately routed playback can bypass a successfully enabled mix. The displayed state comes from Android's effect and media APIs, which do not confirm audio coverage for every player.

## Build

Open this directory as an Android Studio project. Install the Android SDK Platform 35 and use Android Studio's bundled JDK. The Gradle wrapper pins the toolchain used for the test build.

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

## Audio verification fixture

The optional `qa` module plays a controlled 500 Hz and 2 kHz signal in a separate Android app. It requests audio measurement permission for its test modes. The main app has no microphone permission.

```powershell
.\gradlew.bat :qa:assembleDebug
adb install -r -g qa\build\outputs\apk\debug\qa-debug.apk
adb shell am instrument -w -e mix true com.contoureq.qa/.AudioProbe
```

For a wired or Bluetooth output, check the route type in the fixture result. The Android Visualizer can sit upstream of DynamicsProcessing if both are installed in the same chain. A flat tap therefore cannot rule out processing further downstream. For a speaker-to-microphone comparison, keep the phone stationary and run the following once with EQ off and again with **Test cut · 500 Hz** selected and EQ on. The fixture reports relative tone levels and noise estimates. No recording is saved.

```powershell
adb shell am instrument -w -e acoustic true -e share false com.contoureq.qa/.AudioProbe
```

### Hardware results

Tested on a Samsung Galaxy S21 (SCG09) running Android 15. Each change below is measured against an EQ-off baseline, using the second tone as a reference.

| Path | Measurement | Result |
| --- | --- | --- |
| Phone speaker, shared mix | Acoustic, 500 Hz relative to 2 kHz | −12.5 dB |
| Phone speaker, compatible session | Android output tap downstream of the fixture’s session effect, 500 Hz relative to 2 kHz | −11.3 dB |
| Bluetooth A2DP headset, shared mix | Acoustic, 2 kHz relative to 3.5 kHz | −9.4 dB |
| Wired and USB-C audio | Physical accessory unavailable | Untested |

The Bluetooth test used a −12 dB band centered near 2 kHz with a bandwidth of 1 octave. On this phone the general media-route API returned an empty result while Bluetooth was selected. The app recovered the active Bluetooth route from Android's media router. With EQ still running, switching back to the speaker restored the speaker's separate 500 Hz cut preset automatically.

References [Android AudioEffect](https://developer.android.com/reference/android/media/audiofx/AudioEffect) and [DynamicsProcessing.EqBand](https://developer.android.com/reference/android/media/audiofx/DynamicsProcessing.EqBand).

The title uses [Doto](https://github.com/oliverlalan/Doto). Its SIL Open Font License is included in the app assets and source.
