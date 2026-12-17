# Upstream tracking

This repo is built on [juha-h/baresip-studio](https://github.com/juha-h/baresip-studio)
(BSD-3-Clause, Copyright (c) 2018 TutPro Inc.). We keep its backend and replace its UI
(see `PLAN.md §4.1` and `AGENTS.md §0`).

## Current base

| | |
|---|---|
| Upstream repo | https://github.com/juha-h/baresip-studio |
| Upstream version | `94.1.5` (`app/build.gradle.kts` `versionName`) |
| Upstream commit | `6db813f10740ca835d8f7fbdca9c837315974a6e` ("Submodule update", 2026-11-03) |
| Native libraries | `libbaresip-android` submodule → https://github.com/juha-h/libbaresip-android (`master`, pinned at `bf8448d`). Built by `.github/workflows/native-libs.yml` and published as release `native-libs-<version>` (`native-libs.properties`); the build downloads it into `distribution/` |

## Changes to upstream files

Every edit to an upstream file is listed here: file, what changed, why, and the
upstream PR if one was offered. Keep each change as small as possible.

| File | Change | Why | Upstream PR |
|---|---|---|---|
| `app/build.gradle.kts` | `applicationId` `com.tutpro.baresip` → `com.busycall.app` | Installs next to the real baresip app instead of replacing it. `namespace` stays `com.tutpro.baresip` so upstream code compiles and merges unchanged. | No (fork-only) |
| `app/build.gradle.kts` | One `apply(from = "gradle/native-libs.gradle.kts")` line at the end | Downloads the prebuilt native libraries into `distribution/` so the app builds in Android Studio on Windows. All the logic is in our own file (`gradle/native-libs.gradle.kts`); see BUILDING.md. | No (fork-only) |
| `app/src/main/AndroidManifest.xml` | Removed MAIN/LAUNCHER from `.MainActivity`; added BusyCall's activities (`com.busycall.app.*`), with HomeActivity as the launcher | BusyCall's own screens replace upstream's UI step by step. `MainActivity` and its other intent filters (dial, call, links) stay, so upstream's notifications and the phone's dial requests still reach it, and it hands each to BusyCall's screens (`CallRouter`). Upstream's own screens never show (owner, 2026-12-16). | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/MainActivity.kt` | One line at the top of `onCreate` and of `onNewIntent`: `if (CallRouter.route(this, intent)) { finish(); return }`; a `routedToBusyCall` flag so `onDestroy` skips cleanup that was never set up | Upstream opens `MainActivity` for every call event (`call show`, `call answer`, `call missed`, MAIN from the status notification). `com.busycall.app.call.CallRouter` sends those to BusyCall's call screens; since 2026-12-16 it takes every other intent too (transfer requests → In call, the rest → Home), so upstream's UI never shows. No change to `BaresipService` or `ConnectionService`. | No (fork-only) |
| `app/build.gradle.kts` | One more `apply(from = "gradle/busycall.gradle.kts")` line | BusyCall's own build additions: JUnit for its unit tests, ZXing core for QR setup codes, and copying the setup page into `assets/` | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipService.kt` | A companion map `registrationFailures` (aor → baresip's reason), set in the "registering failed" branch of `uaEvent`, cleared on "registered" and "unregistering"; 5 lines, marked `// BusyCall` | Upstream only toasts the reason, and only while its screen is open. BusyCall shows it on Home and Numbers in plain words ("Wrong extension or password"), as AGENTS §6 requires. No behaviour change. | No (could be offered) |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipService.kt` | Call blocking hook: a companion `callFilter: ((aor, peerUri, callerName) -> Boolean)?`, checked next to upstream's own block rules for SIP incoming ("incoming call") and SIM incoming (`handleExternalCall`). When it says block, upstream's own reject and `Blocked` log run. About 12 lines, each marked `// BusyCall` | BusyCall's blocking modes (known spam; not in contacts unless they call twice within 5 minutes; owner, 2026-11-20). The decisions live in BusyCall's `bridge/CallFilter`. | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipService.kt` | Status notification switch: a companion `hideStatusNotification`. When true, the status notification is dropped right after the service's required `startForeground` (`stopForeground(true)`), and `updateStatusNotification` posts nothing while there's no active call (the call notification during a call is unchanged). 6 lines, each marked `// BusyCall` | Owner, 2026-11-20: no persistent notification while BusyCall's END-key accessibility service keeps the app alive. BusyCall's bridge sets it when that service connects and clears it when it stops. | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipApp.kt`, `BaresipService.kt` | The native library loads on a background thread in `BaresipApp.onCreate`; `BaresipService.onCreate` first calls `BaresipApp.awaitLibrary()`. About 10 lines, `// BusyCall` | Owner, 2026-12-02: the app opened slowly; loading the library on the main thread held up the first screen ("Skipped 66 frames" at start). | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipService.kt` | Outgoing-call hook: `CallRouter.onOutgoingCall(this, callp)` in the SIP `"call outgoing"` event and for outgoing phone (SIM) calls in `handleExternalCall` (its `else` gets braces). 4 lines, each marked `// BusyCall` | Owner, 2026-11-20: every new call opens BusyCall's call screen, however it was started (the phone's voicemail key, another app). | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/CallHistory.kt`, `Blocked.kt` | Restore race: a companion `restored` flag; `save()` does nothing until `restore()` has run, and `restore()` (now a wrapper around the old body, `restoreFromFile()`) keeps entries added since startup and saves once. About 10 lines each, marked `// BusyCall` | After a phone restart the call log was empty (owner, 2026-11-20): upstream restores on a background thread after loading contacts, while the main thread's startup `CallHistory.save()` ("started", `addMobileUserAgent`) could run first and write an empty list over the file. Same for blocked calls. | Not offered (fork-only); worth reporting upstream |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipService.kt` | Removing the Mobile account (`uaEvent` create, `addMobileUserAgent`) no longer calls `CallHistory.clear` and `Blocked.clear` for it; a `Log.d` says so. 4 lines, marked `// BusyCall` | The call log still reset after a reboot (owner, 2026-12-16): right after boot the SIM isn't READY yet, so upstream removed the Mobile account and wiped every SIM call and blocked SIM call with it. The account comes back once the SIM is ready; now its history is still there. | Not offered (fork-only); worth reporting upstream |
| `app/src/main/AndroidManifest.xml` | `<meta-data android.content.APP_RESTRICTIONS>` pointing at `@xml/bc_app_restrictions` (BusyCall's managed-configuration keys). 4 lines, marked as BusyCall's | SimFone MDM limits calls through managed configuration (owner, 2026-12-16; `docs/MDM.md`). Declaring the keys lets MDM consoles show them. | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipService.kt`, `AndroidManifest.xml` | Ringing: the InCallService declares `android.telecom.IN_CALL_SERVICE_RINGING`, and `handleIncomingCall` rings phone (SIM) calls too (was skipped for `Call.ExternalCall`); a companion `ringFilter: ((aor) -> Boolean)?` lets BusyCall keep a call silent (`startRinging()` skipped). 3 lines + manifest meta-data, marked `// BusyCall` | Owner, 2026-11-26: a blocked SIM call rang for a split second (Android's Telecom rang before upstream rejected it); per-number Silent switch and business hours (BusyCall's `bridge/RingRule`). SIM calls now use the app's ringtone. | No (fork-only) |
| `app/src/main/AndroidManifest.xml` | `.MainActivity` uses `@style/Theme.BusyCall.Handoff` | Owner, 2026-11-26: notifications and dial requests open MainActivity first, which flashed the default Material purple status bar before handing off to BusyCall's screens. | No (fork-only) |
| `app/src/main/AndroidManifest.xml` | `android:allowBackup="false"` on `<application>` | Accounts (with SIP passwords) are kept in plain text in app storage; with backup on, `adb backup` copies them off an unlocked phone on Android 9–11. Upstream's own encrypted backup (Settings) is unaffected. | Could be offered |
| `app/src/main/AndroidManifest.xml` | `.TaskReceiver` `exported="false"` (was `true` with no permission) | Any installed app could unregister numbers or quit BusyCall with a broadcast. Nothing in BusyCall sends these. | Could be offered |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipService.kt` | SIM calling on Android 9: a private `hasRole(role)` (RoleManager on 10+, `TelecomManager.defaultDialerPackage` / `Telephony.Sms.getDefaultSmsPackage` on 9) used at the four RoleManager checks, and the Mobile-account gates lowered from API 29 to 28 (`uaEvent` create, `addMobileUserAgent`, `updateMobileStatus`, `updateMobileStatusFromServiceState`, the airplane/SIM receivers, start-up). About 27 lines, each marked `// BusyCall` | Upstream runs SIM calls (default phone app, Mobile account) only on Android 10+ because of RoleManager; the E4810 is on Android 9 (owner, 2026-11-20). On a merge, keep the `// BusyCall` lines. | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipService.kt` | One line in `handleIncomingCall`, after ringing starts: `com.busycall.app.call.CallRouter.onIncomingCall(this, callp)`, marked `// BusyCall` | Upstream only posts a full-screen notification, which Android 9 shows full-screen only when the phone is locked or off. BusyCall opens its Incoming screen in front of any app (owner, 2026-11-20). The notification is unchanged. | No (fork-only) |
| `app/src/main/AndroidManifest.xml` | `android:icon`/`roundIcon` → `@mipmap/bc_ic_launcher(_round)` | BusyCall's own launcher icon (the D-pad design), in BusyCall's own resources. Upstream's `ic_launcher` files stay untouched (still used for the phone-account icon). | No (fork-only) |
| `app/src/main/AndroidManifest.xml` | `uses-permission CAMERA`; `uses-feature` `camera.any` and `camera.autofocus` with `required="false"`; BusyCall's Scan, Make a setup code, Contacts, Call log and Blocked calls activities | Scan QR setup code (PLAN §5.1). The camera stays optional, so phones without one still install. | No (fork-only) |
| `app/src/main/res/values/strings.xml` | `app_name` `baresip` → `BusyCall` | Launcher, notification and phone-account name. The other "baresip" strings credit the library and stay. Untranslatable, so no translation files change. | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipService.kt` | The status notification's `setSmallIcon` (2 lines) uses `R.drawable.bc_ic_notification`; the two Telecom `PhoneAccount` icons use `R.mipmap.bc_ic_launcher`. 4 lines, each marked `// BusyCall` | Owner, 2026-12-16: no baresip symbols left. The status bar showed baresip's "b" logo, and Android's calling-accounts list showed baresip's launcher icon. | No (fork-only) |
| `app/src/main/res/values/strings.xml` | `no_calls` (English only) "baresip needs…" → "Allow the \"Microphone\" permission for voice calls." | Owner, 2026-12-16: the service shows it as a toast, so it named baresip on screen. Neutral words, so a rename stays a one-file change (AGENTS §0a). Translations are upstream's, unchanged. | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipService.kt` | Phone-only below Android 9: `BaresipService.voip` (`SDK_INT >= 28`, `@ChecksSdkIntAtLeast`). Without it the start skips `baresipStart` and calls `started()` itself; Stop, `updateNetwork`, `setMicMute`, `net_debug` and the SIP phone account skip native code. SDK guards for notification channels (26), USSD (26), `ImageDecoder` (28), `VibrationEffect` (26), ringtone looping (28; a 1 s replay timer below), audio focus requests (26), `getDeviceId`. The Mobile-account gates go from 28 to 24. Each line marked `// BusyCall` | Owner, 2026-12-17: basic calling and blocking on Android 7 (E4610), VoIP off there. The native library needs Android 9 (AAudio). | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/BaresipApp.kt` | `System.loadLibrary` only when `BaresipService.voip` | The library can't load below Android 9 (above). | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/ConnectionService.kt` | `PROPERTY_SELF_MANAGED` only with `voip` (2 lines); `setOutput` returns below 26 | Phone-only (above): self-managed connections are API 26 and SIP-only. | No (fork-only) |
| `app/src/main/kotlin/com/tutpro/baresip/MainActivity.kt` | `setShowWhenLocked`/`setTurnScreenOn` only on 27+ | Phone-only on Android 7–8 (above). | Could be offered |
| `app/src/main/kotlin/com/tutpro/baresip/Utils.kt` | `requestDismissKeyguard` returns below 26; no `@RequiresApi(29)` on `getLine1Number` (it uses API 24 calls below 33) | Phone-only on Android 7–8 (above). | Could be offered |
| `app/src/main/res/mipmap-anydpi/ic_launcher(_round).xml` | Moved to `mipmap-anydpi-v26/` | Adaptive icons need Android 8; the build refuses them at minSdk 24. Nothing references them now (BusyCall uses `bc_ic_launcher`). | No (fork-only) |
| `app/src/main/AndroidManifest.xml` | `<uses-sdk tools:overrideLibrary="com.klinker.android.send_message" />` | mmslib declares `minSdk 26`; it only serves SIP messages, which never run below Android 9. | No (fork-only) |

## Notes

- `minSdk` is **24** (owner, 2026-12-17; set in `gradle/busycall-android.gradle`, upstream's
  build file still says 28). Below Android 9 BusyCall runs **phone-only**: no native library,
  no SIP numbers, Phone (SIM) calls and blocking through upstream's InCallService.
  `docs/SPIKES.md` S1.
- Hard-coded `com.tutpro.baresip…` strings (intent actions, notification
  channel IDs, wakelock tags) are only names, so they keep working under the
  new `applicationId`. `BaresipService.onCreate` sets an `intent` with
  `setPackage("com.tutpro.baresip")`, but that field is never broadcast, so it
  is left alone. File providers already use `${applicationId}`.

## Merging a new upstream release

1. `git fetch https://github.com/juha-h/baresip-studio master`
2. Merge into a branch, resolve conflicts (most should be in upstream UI files we
   deleted: keep them deleted).
3. Update the "Current base" table above.
4. If the `libbaresip-android` submodule or `ndkVersion` changed, bump
   `version` in `native-libs.properties` and let the workflow publish new libraries.
5. Run the S1 smoke test on a real phone before merging to `master`.
