# Spike results

One section per spike from `PLAN.md §8`. Each spike is throwaway code with a
written answer here: what was tried, on which phones, and the decision it forces.

## S1 — Fork builds and runs low

**Code review done (2026-11-04), not built yet.** Read through upstream 94.1.5
with no Android SDK available (the build environment couldn't reach
`dl.google.com`), so this is from reading the code, not from lint or a device.
Android Studio's lint (`NewApi`) is the next check.

What stands between upstream and older Android versions:

| Blocker | Needs | Where | What it takes |
|---|---|---|---|
| **Calls go through a self-managed `ConnectionService`.** Incoming calls ring only via `TelecomManager.addNewIncomingCall` → `ConnectionService.onCreateIncomingConnection` → `BaresipService.handleIncomingCall`; outgoing calls are created in `onCreateOutgoingConnection`. Self-managed calls don't exist before Android 8. | **API 26** | `BaresipService.kt` (`call incoming`, `registerPhoneAccount`), `ConnectionService.kt` | For Android 7: a second call path that skips Telecom (ring, answer and hang up straight from `BaresipService`, `AudioManager` + audio focus). A real backend change, its own milestone. |
| **Audio uses AAudio.** `libbaresip-android` builds with `API_LEVEL := 28` and the `aaudio` module; the app's `cpp/CMakeLists.txt` links `aaudio`, and `cpp/baresip.c` calls AAudio directly (`AAudio_open_stream`, used by `Utils.aecAgcNsCheck` to probe echo cancelling). Without `libaaudio.so` the app's native library can't even load. | **API 26** | `libbaresip-android/Makefile`, `app/src/main/cpp/`, `assets/config.static` | For Android 7: build with `opensles` instead of `aaudio` (baresip 4.12 still has it), and load AAudio with `dlopen` only where it exists. baresip's `opensles` recorder doesn't ask for the voice-communication preset, so echo cancelling must be checked (S4). |
| Smaller calls: `setShowWhenLocked`/`setTurnScreenOn` (27), `KeyguardManager.requestDismissKeyguard` (26), `Files.readAttributes` (26), `Connection.PROPERTY_SELF_MANAGED` (26), notification channels (26), plus `RoleManager` (29, already guarded) | 26–28 | `MainActivity.kt`, `Utils.kt`, `BaresipService.kt` | Ordinary `if (SDK_INT >= …)` guards |

**So the realistic floors are:**

- **Android 9 (API 28), as upstream:** no code changes. Runs on every phone
  that's on Android 9 or 10 (E4810 if it's on 9, E4811 on 10).
- **Android 8 (API 26):** small changes (native `API_LEVEL` 26, a handful of
  guards). Keeps AAudio and Telecom.
- **Android 7 (API 24):** both big changes above. Needed only for phones like
  the E4610.

**First run on hardware (2026-11-04, Kyocera E4810, Grandstream UCM):** the fork builds in
Android Studio (native libraries from the `native-libs-94.1.5-1` release), installs as
BusyCall, registers a UCM extension added with BusyCall's own Number setup, and places an
outgoing call with audio. **Keypad tones failed on upstream's in-call screen**: it sends DTMF
only from a small Compose text field beside the hang-up button (`MainScreen.kt` ~L2140),
which keys on a keypad phone never reach. The backend path (`Call.sendDigit` →
`Api.call_send_digit`) is fine, so BusyCall's own In-call screen sends digits straight from
the keys. Still to test: incoming calls, CALL/END (S2), idle re-registration (S3).

**Decision (owner, 2026-11-04): stay on Android 9 (`minSdk 28`), as upstream.**
Android 7 support is out of scope for now; the notes above stay as the starting
point if it comes back.

### Android 7 with VoIP off: phone (SIM) calls and blocking only (analysis, 2026-12-17)

Asked by the owner: basic calling and call blocking on Android 7 (E4610); VoIP may be off there.
Measured, not guessed: the build at `minSdk 24` with lint `NewApi`/`InlinedApi` only, plus a read
of the SIM call path. **Built 2026-12-17 (owner: "Build Android 7 mode"), not tested on hardware
yet.** Phone-only below Android 9 (`BaresipService.voip`), not 26 as in row 1: the library is
built for API 28. Android 7 rings SIM calls itself (`METADATA_IN_CALL_SERVICE_RINGING` is API 24),
so Silent and business hours still apply. USSD is off below Android 8.

**The path already exists, minus the native library.** SIM calls run through upstream's
`InCallService` → `BaresipService.handleExternalCall` on a *virtual* Mobile account
(`Account(0L, "sip:mobile@pstn")`, no native handle). The call log (`CallHistory`), blocked
calls (`Blocked`, `BlockRule`) and BusyCall's `CallFilter` / `BlockScreeningService` are plain
Kotlin. Android 7 has everything they need: default dialer (`TelecomManager`, API 23),
`InCallService` (23), `CallScreeningService` (24; on 24–28 Android calls it only for the default
dialer, which BusyCall is in this mode).

**What stops it today, in order:**

| # | Blocker | Fix | Where |
|---|---|---|---|
| 1 | `libbaresip.so` links AAudio (API 26): `System.loadLibrary` throws at app start, so the app dies before any screen | Don't load it below API 26; VoIP off there | `BaresipApp` (upstream, ~3 lines) |
| 2 | `BaresipService` assumes the library: `baresipStart` thread, `registerPhoneAccount` (self-managed, 26), `isNativeReady` | A "no VoIP" start: skip those, still add the virtual Mobile account | `BaresipService` (upstream, ~15 lines) |
| 3 | `isNativeReady` also gates **saving** `CallHistory`, `Blocked`, `BlockRule`, `Message`: without native, SIM calls and blocks would never be saved | A separate "storage ready" flag, true once files are read | 4 upstream files, 1 line each |
| 4 | 61 newer-API calls in upstream: 24 `NotificationChannel`, 8 `RoleManager` (already behind `hasRole`), `VibrationEffect`, `ImageDecoder` (28), USSD callback, `Connection` 25/26, `setShowWhenLocked`/`setTurnScreenOn` (27) in MainActivity | `SDK_INT` guards; most are one-liners, channels need one guarded block | `BaresipService`, `ConnectionService`, `MainActivity`, `Utils` |
| 5 | `org.fossify:mmslib` declares `minSdk 26` | `tools:overrideLibrary`, and never reach MMS below 26 (BusyCall sends texts through the default SMS app) | Manifest (1 line) |
| 6 | BusyCall: 35 `java.time` uses (call times, business hours), `startForegroundService` (26), `clearPrimaryClip` (28) | Core library desugaring (1 Gradle setting + 1 dependency); 2 guards | `gradle/`, `bridge/`, `numbers/` |
| 7 | BusyCall's SIP screens (Numbers, setup codes, Call from… SIP rows) would offer VoIP that can't run | `Bridge.voipAvailable()`; hide SIP rows and "Add a number" below 26, Phone (SIM) is the only number | `bridge/`, Numbers, Dialer |

**Unknowns to test on the E4610 first** (a half-day spike before any of the above):
- Kyocera Android 7 lets a third-party app become the default dialer, and its CALL/END keys still
  reach it.
- Who rings: `IN_CALL_SERVICE_RINGING` is API 24, so BusyCall should ring (and Silent / business
  hours apply). Check that Kyocera's Telecom doesn't ring as well.
- Emergency calls placed through `TelecomManager.placeCall` as default dialer (S7 step 4).

**Size:** about 100–150 changed lines in upstream files, every one marked `// BusyCall` and
listed in UPSTREAM.md (merges get noisier, not harder), plus ~30 lines of ours. Roughly 3–5 days
with the hardware tests. VoIP on Android 7 is the separate, much larger change in the table
above (OpenSL ES audio and a non-Telecom SIP call path).

**Owner's say-so:** given 2026-12-17; AGENTS.md §6 and PLAN §4.1 updated.

## S7 — BusyCall as the phone's dialer (E4810, Android 9)
_Built 2026-11-20, not tested yet._ Settings › Use for phone (SIM) calls. Record:
1. Android's prompt appears; BusyCall becomes the default dialer.
2. A SIM call in: Incoming screen, Answer, audio both ways, End. Also with BusyCall closed and
   after a reboot. **Risk:** upstream's InCallService forwards a call only if its service is
   running; a lost call here means adding a small pending-call queue to the fork patch.
3. A SIM call out from Call from… › Phone (SIM).
4. Emergency numbers (BusyCall's rule: the phone network, VoIP only with no cell service).
   **Never call 911 just to test.** Ask the local police non-emergency line first; on the call,
   say "This is a test call" right away; if you dial it by mistake, don't hang up, explain.
   Many carriers have `933`, which reads back the address on file. It isn't an emergency
   number to Android, so call it from Call from… › Phone (SIM) and from the VoIP number.
   - Type 911 (don't call): the button reads "Emergency call", "On the phone network" under it.
   - An arranged test call with cell service: it goes out on the SIM, audio both ways.
   - VoIP fallback: somewhere with no coverage (or SIM out *and* no tower; with no SIM Android
     often still reaches a tower, "emergency calls only", and then uses it): the hint reads
     "No cell service: over Office · 104", the call goes out there, the call screen says
     "Tell them where you are". Check with the UCM admin first (PBX-NOTES).
   - Emergency calls still work from the lock screen.
5. CALL/END and the stock launcher's digit keys with BusyCall as the dialer.
6. Switch back to the stock dialer; everything works again.

## S8 — END key, opening during a call, no status notification (E4810)
_Built 2026-11-20, not tested yet._ The Pure Speech HMDM dialer found END arrives as HOME on
Kyocera; BusyCall's call screens now hang up in `onUserLeaveHint`. Record:
1. During a call press Clear once, then END once; open Settings › **Key log** (with Stay ready on
   too, so the service logs keys the screen never gets). Note END's and Clear's keycode and
   scan code for the guide's docs/keys.md. If END's scan code isn't 107, add it to `KeyRouter`.
2. In call screen: END hangs up. The Home softkey, + Call and Transfer leave it without hanging up.
3. Ringing: END declines.
4. During a call: go to another app, then open BusyCall from the launcher → In call. Close and
   open the flip → In call. BACK from In call to Home stays on Home.
5. Hold 1 on the phone's home screen (voicemail): BusyCall's In call opens; the log says Voicemail.
6. No status icon while Stay ready is on; a call still shows its call notification. Still
   registered the next morning, after a reboot (does the service come back by itself?).
7. Turning Stay ready off brings the status notification back at once.

## S2 — CALL and END keys
_Not started._ Record per phone: keycode and scan code for CALL, END, outer END,
headset button; whether END reaches the app during a call; whether Android's own
END handling ends a self-managed call.

## S3 — Ringing and battery with two accounts
_Not started._

## S4 — Audio routing
_Not started._

## S5 — Off-network (NAT)
_Not started._

## S6 — Camera, QR and the setup page
**Built, not tested on a phone yet (2026-11-04).** The scan screen uses the classic
`android.hardware.Camera` API (preview about 640×480, continuous or auto focus) and ZXing core's
`QRCodeReader` (normal and inverted) on a background thread. A unit test decodes a generated code.
Record per phone: does the preview open, how far away does a code on a PC screen read, does the
setup page save to Download (API 28 path vs 29+), and which of USB, Bluetooth and SD card work.
