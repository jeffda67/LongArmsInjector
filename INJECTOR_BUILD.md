# LongArms Injector — build record

## What it is

An injector APP for LongArms v2 (Quest), built 2026-12-05 at sans's
ask: "Make a injector apk app for this that detects the apps u have
like a patcher and inject when in game".

It is an **injector, not a patcher**: it injects liblongarms.so v2
into the ORIGINAL running game with frida-inject as root. The game
APK is never touched, so the original signature stays intact and
online works.

## LongArms v2 — untouched

liblongarms.so v2, copied from `~/workspace/quest-longarms/`:

| File | md5 |
|---|---|
| `app/src/main/assets/liblongarms.so` | `981270418e3e44a225860b2391777ed5` |
| `app/src/main/assets/load-longarms.js` | `5c5a228a961191a0170dd17522ed8381` |

v2 is adb-adjustable (gs.armlength / debug.gs.armlength, 1.0-4.0,
default 2.0, re-read every 500 ms), head/eyes pass through
untouched — no headlock. Nothing in the .so was changed for this
app — only the delivery changed.

## App

Package `com.sans.longarmsinjector`, Kotlin, single Activity, plain
Views, zero libraries, minSdk 29, targetSdk 34. Files:

- `app/src/main/java/com/sans/longarmsinjector/MainActivity.kt` —
  one screen: root status, detected-apps list (tap to pick),
  arm-length slider 1.0-4.0 + Apply, INJECT NOW, AUTO toggle,
  VERIFY, log view.
- `app/src/main/java/com/sans/longarmsinjector/Injector.kt` —
  shared engine: `detectApps` (queryIntentActivities, launcher
  apps, sorted by label), `runSu`, `findPid`, `launchGame` (am
  start UnityPlayerActivity, monkey fallback, waits up to 20 s),
  `setArmScale` (su setprop gs.armlength + debug.gs.armlength),
  `inject` (stages assets, copies .so to /data/data/<pkg>/
  liblongarms.so first — game cannot dlopen from /data/local/tmp —
  plus /data/local/tmp, generates loader .js with __PKG__ replaced,
  `nohup frida-inject -p $PID -s load-longarms.js`), `verify`
  (frida alive + liblongarms.so in /proc/<pid>/maps + logcat
  LONGARMS ALL HOOKS INSTALLED → one VERDICT line).
- `app/src/main/java/com/sans/longarmsinjector/WatchService.kt` —
  foreground service (`dataSync` type): polls `pidof` for the
  SELECTED package every 2 s, injects once per game launch
  (tracked by PID + package), writes status to
  `/data/local/tmp/longarms-watch.log`, updates its notification.
  Selected package + arm scale shared via SharedPreferences.
- `app/src/main/assets/` — liblongarms.so v2 + load-longarms.js.
  `frida-inject` is NOT in the repo: the CI workflow downloads
  frida-inject 17.28.0 android-arm64 from the Frida release and
  md5-checks it (`cd28e21d009190639f6227498e747a9c`) before building.

## v1 limits

- Root required (injection via su). No root = the app says so.
- OVRPlugin games only — pure-OpenXR games get nothing (see above).
- AUTO watch runs until turned off; Android may still kill the
  service under heavy memory pressure — reopen the app and tap
  AUTO again.
- On-device test pending: pick a game, INJECT NOW / AUTO + VERDICT.

## Delivery

Repo: https://github.com/jeffda67/LongArmsInjector
CI: .github/workflows/android.yml, artifact LongArmsInjector-debug
