# LongArms Injector

Auto-injects liblongarms.so v2 into the **original** game on your
Quest, with root. No PC, no Termux. Long arms only — no headlock,
no speed, no world scale.

- **Detects your apps** — lists every launchable app on the headset.
  Tap one to pick it. Defaults to Gorilla Soccer, then Gorilla Tag.
- **INJECT NOW** — launches the game if it is not running, then injects.
- **AUTO** — watches for the picked game and injects the moment it
  launches. Leave it on, just play.
- **Arm length slider** — 1.0x to 4.0x, default 2.0x. Applies live
  via `gs.armlength`, no restart. Also works from adb:
  `adb shell setprop gs.armlength 2.5`
- **VERIFY** — one line: MOD LIVE / NOT LIVE / LOADED BUT NOT RUNNING.

## Why an injector, not a patcher APK

A re-signed game APK can fail attestation and get kicked from
online. This app never touches the game APK, so the original
signature (and attestation) stays intact and online works.

## Long arms v2 — untouched

liblongarms.so v2, md5 `981270418e3e44a225860b2391777ed5`, hooks
`ovrp_GetNodePose` / `ovrp_GetNodePose2` / `ovrp_GetNodePoseState`
in libOVRPlugin.so. Hands are scaled away from the head, head/eye
poses pass through untouched. No speed, no world scale.

Limitation: pure-OpenXR games (Unity 6 + com.unity.xr.openxr) get
poses from `xrLocateSpace`, not ovrp_* — this lib does nothing there.

## Build

GitHub Actions (`.github/workflows/android.yml`) builds the debug APK on
every push to main. `frida-inject` 17.28.0 is downloaded at build time
(md5-checked) and is not stored in the repo.

## Requirements

- Rooted Quest (Singularity/Magisk) — injection needs root.
- The game installed already — the app works with what you have.
