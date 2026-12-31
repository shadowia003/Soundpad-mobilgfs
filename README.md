# SoundpadMobile

Soundboard-into-mic for Discord and Roblox voice chat on rooted Android.
Two modules:

- **hook-module** — LSPosed/Zygisk module. Hooks every `AudioRecord.read()`
  overload inside `com.discord` and `com.roblox.client`'s own processes and
  mixes in audio pulled from the companion app over a loopback socket.
- **soundboard-app** — the app you actually use: import sound clips, a
  floating overlay with play buttons over the game/voice app, a foreground
  service that decodes clips and streams PCM to any connected hook.

## Build

Standard Gradle/Android Studio project, two application modules.

```
./gradlew :hook-module:assembleDebug :soundboard-app:assembleDebug
```

Outputs: `hook-module/build/outputs/apk/debug/hook-module-debug.apk`,
`soundboard-app/build/outputs/apk/debug/soundboard-app-debug.apk`.

## Install order (every boot, since your root is temporary)

1. Root via Shark-en as usual. Let the automatic soft reboot run — that's
   what actually activates Zygisk/LSPosed on your KernelSU late-load; the
   first few seconds after root lands, before that reboot, modules aren't
   active yet.
2. Install both APKs once (they persist across reboots — only root and
   loaded modules reset).
3. In LSPosed Manager, enable the SoundHook module and scope it to
   `com.discord` and `com.roblox.client`.
4. Open the Soundboard app once: grant the overlay permission, add a few
   sound files.
5. Open Discord or Roblox, join voice chat. The hook connects to the
   soundboard's socket automatically (retries every second until it's up).
   Drag the floating bubble out of the way, tap a sound — the other side
   hears it mixed into your mic, and you hear it too through the phone
   speaker (local monitor).

## Known limitations / not yet checked

- **Not compiled or run** — no Android SDK/device available in this
  environment. Logic has been checked by hand but not built or tested
  on-device.
- **Resampling** is nearest-neighbor, done only if the target's negotiated
  `AudioRecord` sample rate differs from the fixed 48kHz the companion
  streams. Fine for voice chat; not audiophile-grade.
- **Queue headroom** is ~10s of audio (500 chunks); a soundboard clip longer
  than that will have its tail dropped silently. Raise `outQueue` capacity
  in `SoundboardService` if you use longer clips.
- Hooking the shared `android.media.AudioRecord` class is deliberate — it
  catches both apps' WebRTC-based voice capture without needing to reverse
  either app individually. If either app later switches to a fully native
  (JNI-only, no Java `AudioRecord`) capture path, this hook stops seeing it
  and would need a native-level hook (e.g. hooking `AAudioStream_read` or
  OpenSL ES) instead.
