# BusyCall

A SIP softphone for **keypad flip phones**: work and office numbers on a phone with no
touchscreen, driven by the D-pad, the keypad, CALL and END. It also works on touchscreen phones.

BusyCall is a fork of [baresip-studio](https://github.com/juha-h/baresip-studio). Its backend
(SIP, registration, audio, codecs, encryption, call history, Android's Telecom) is upstream's,
unchanged except for the small edits listed in [UPSTREAM.md](UPSTREAM.md). BusyCall replaces the
whole user interface with its own Android Views screens. None of baresip's own screens show.

- No Google Play services and no push service: BusyCall stays registered itself.
- No analytics and no crash reporting. Phone numbers, names and keypad tones are never logged.

## Phones

| Phone | Android | Status |
|---|---|---|
| Kyocera DuraXV Extreme E4810 | 9 | Main test phone (US Mobile Warp SIM, SimFone MDM) |
| Kyocera E4811 / E4610, Sonim XP series | 9–10 | Should work (same key rules); see [docs/DEVICES.md](docs/DEVICES.md) |

Android 9 or newer. The screens are designed for 240×320.

## What it does

- **Home is the call log.** Every row shows who called, the time under the name, where the
  number is from, and which of your numbers the call was on. Opening Home clears the missed-call
  notification.
- **Dialer:** digits match numbers and contact names (2 = ABC … 9 = WXYZ). OK or CALL opens
  **Call from…**; holding them calls from your ★ default number. Options › Add to contacts.
- **Several numbers** (SIP accounts), each with its label, status in plain words and Retry.
  Settings › Default for new calls picks the ★ number (Phone (SIM) too).
  Each number has a Silent switch and business hours (calls then ring silently).
- **Phone (SIM)** is in the same list. It hands calls to the phone's dialer, or, with
  Settings › "Use for phone (SIM) calls", runs SIM calls on BusyCall's own call screens.
- **Calls:** a D-pad ring. ▲ Speaker · ◀ Mute · ▶ Hold · ▼ Call options (Add a call, Transfer…,
  Park) · OK = End. Incoming calls open over any app and show on the Kyocera outer display.
- **Texts:** Send a text from a contact, a call in the log, or a typed number opens the phone's
  messaging app. Incoming phone (SIM) calls can be declined with one of the phone's quick
  responses (Settings › Decline messages).
- **Look:** light gray with black text by default; Settings › Theme also offers Dark (black) and
  Follow system (the phone's dark mode, on Android 10 and newer).
- **Blocking:** known spam (including numbers often reported to the US FTC), unknown callers, and
  your own list. No caller is ever looked up online. Blocked calls are listed with the
  reason.
- **Emergency numbers** always go out on the phone network. They use a VoIP number only when there
  is no cell service at all.
- **Setup codes:** add a number by scanning a QR code or opening a `busycall:` link, made on a
  computer with the setup page (Numbers › + Add a number).
- **MDM:** SimFone MDM can limit which numbers may call and be called. See
  [docs/MDM.md](docs/MDM.md).

## Keys

| Key | On Home and in lists | Incoming call | In a call |
|---|---|---|---|
| 0–9 `*` `#` | Open the Dialer with that digit | — | Keypad tones |
| Hold 0 | Types `+` (in the Dialer) | — | — |
| CALL | Dialer/Contacts: Call from… (hold: call from ★). Home: call back | Answer | — |
| END | Left to the phone (usually its home screen) | Decline | Hang up |
| Options softkey / MENU | Options for this screen | Home | Home (the call carries on) |
| The other softkey | Nothing | — | — |
| D-pad | Move | Answer / Decline | ▲ Speaker · ◀ Mute · ▶ Hold · ▼ Call options |
| OK | Open the focused item | The focused button | End call |
| BACK / Clear | Delete a digit, or go back | Silence the ringer | Leave the screen (the call goes on) |
| Outer END / outer Speaker (Kyocera) | — | Decline | Hang up / Speaker |

"Options" starts on the right softkey. On phones with a MENU key (Sonim), the first MENU press
moves it to the left for good.

## Install (sideload)

1. Download the APK from this repository's **Releases** page.
   The Kyocera Cadence (S2720) needs the release ending in `-cadence`; every other phone uses the normal one.
2. Copy it to the phone and open it with the file manager, or from a computer run:
   ```bash
   adb install -r BusyCall.apk
   ```
3. Open BusyCall. It asks, one at a time, for the microphone, contacts, and **Stay ready for
   calls**.

### Permissions with the D-pad

- **Microphone, contacts:** answer Allow when asked. If you refused: Settings › Apps & notifications
  › BusyCall › Permissions.
- **Stay ready for calls (END key):** Settings › Accessibility › Call END key › On. If the switch
  doesn't stay on (E4811), use the adb line below.
- **Appear on top** (Android 10+, so incoming calls open over other apps): Settings › Apps &
  notifications › Special app access › Display over other apps › BusyCall › On.
- **SIM calls in BusyCall:** BusyCall › Settings › Use for phone (SIM) calls. To undo it, use
  Android's Default apps › Phone app.

### Permissions with adb

```bash
adb shell pm grant com.busycall.app android.permission.RECORD_AUDIO
```

```bash
adb shell pm grant com.busycall.app android.permission.READ_CONTACTS
```

```bash
adb shell pm grant com.busycall.app android.permission.WRITE_CONTACTS
```

```bash
adb shell appops set com.busycall.app SYSTEM_ALERT_WINDOW allow
```

The END-key service, added without turning off other apps' services (Mac/Linux; on Windows use
double quotes in place of the outer single quotes):

```bash
adb shell 'S=com.busycall.app/com.busycall.app.keys.EndKeyService; C=$(settings get secure enabled_accessibility_services); case $C in *$S*) N=$C;; null|"") N=$S;; *) N=$C:$S;; esac; settings put secure enabled_accessibility_services $N; settings put secure accessibility_enabled 1'
```

## Setting up a number

See [docs/PBX-NOTES.md](docs/PBX-NOTES.md) for PBX and carrier notes, and
[docs/UX-SPEC.md](docs/UX-SPEC.md) for every screen.

## Building

See [BUILDING.md](BUILDING.md). It builds in Android Studio on any computer. GitHub builds the
native libraries and the build downloads them.

For contributors and AI agents: [AGENTS.md](AGENTS.md), [PLAN.md](PLAN.md),
[UPSTREAM.md](UPSTREAM.md).

## License and credits

BusyCall is built on [baresip-studio](https://github.com/juha-h/baresip-studio), Copyright (c)
2018 TutPro Inc., and the [baresip](https://github.com/baresip/baresip) library. Distributed under
the BSD-3-Clause license ([LICENSE](LICENSE)). Handset icon: Material icons (Apache License 2.0).
Area codes from libphonenumber (Apache License 2.0); map shapes from Natural Earth (public domain).
Reported numbers from the US Federal Trade Commission, collected by
[DNC_snapshot](https://github.com/aj3423/DNC_snapshot) (MIT); blocking ideas from
[SpamBlocker](https://github.com/aj3423/SpamBlocker).
