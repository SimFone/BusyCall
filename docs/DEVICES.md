# Test phones

App-specific results per phone. General keypad-phone quirks go in the
[Flip-DumbPhoneGuide](https://github.com/Ben-Showalter/Flip-DumbPhoneGuide)
(`docs/devices.md`, `docs/keys.md`), not here.

| Phone | Android | CALL | END reaches app in a call? | Outer END / Speaker | Camera reads QR? | Setup page: USB / Bluetooth / SD | Notes |
|---|---|---|---|---|---|---|---|
| Kyocera E4810 | | not tested yet | not tested yet | not tested yet | not tested yet | not tested yet | 2026-11-04 with a Grandstream UCM: number registers (Type it in); outgoing call works; voicemail PIN couldn't be typed on upstream's call screen (see SPIKES S1) |
| Kyocera E4610 | 7 | — | — | — | — | — | Phone-only (SIM calls and blocking, no VoIP), not tested yet (SPIKES S1) |
| Sonim XP3800 | 8.1 | — | — | — | — | — | Phone-only, 240×320 **mdpi** (the smallest screen: `values/bc_dimens.xml`; `values-sw320dp/` holds the larger text for the E4810 and M5). MENU on the left, C sends `CLEAR`, keys can register twice (`keys/KeyBounce`). `*#*#2387#*#*` ran from BusyCall (2026-12-19). Device owner is Verizon MDM, restored at every boot (see below) |

## Sonim XP3800 phone codes
Read from the phones' own manifests and its stock dialer (`SpecialCharSequenceMgr`), 2026-12-19.
Only `*#*#2387#*#*` has been tried on the hardware.

| Code | What it opens | Who runs it |
|---|---|---|
| `*#*#2387#*#*` | Developer options | Settings |
| `*#*#0701#*#*` | Diagnostic property | Settings |
| `*#*#4636#*#*` | Android's testing menu | Settings |
| `*#*#625327#*#*`, `*#*#248#*#*`, `*#*#2323424#*#*` | Settings' own test screens | Settings |
| `*#*#726887#*#*` / `*#*#726888#*#*` / `*#*#726889#*#*` / `*#*#726882#*#*` | Sonim Scout, its warranty screens, Sonim Care | Sonim apps |
| `*#*#70616#*#*` | Sonim App Updater | Sonim |
| `*#*#34353#*#*` (field test), `*#*#5644464#*#*` (LogCollector), `*#*#8998378#*#*` (Verizon test), `*#*#246#*#*` (GPS debug), `*#*#276738#*#*` (APN settings), `*#*#225#*#*` (calendar), `*#*#4382#*#*`, `*#*#2627x#*#*` (cell broadcast) | Test and debug tools | Borqs / Qualcomm / Verizon |
| `*#06#`, `*#07#` | IMEI, regulatory info | BusyCall itself |
| `*#0000#` (PRL), `*#92351#` (RPS), `*#276738#*` (APN) | The **stock dialer's** own codes | Handed to it (`PhoneCodes.handToOtherDialer`) |

## Sonim XP3800 device owner (Verizon MDM)
`com.verizon.mdm.basicphone` is the device owner, so **no other MDM can be enrolled**. It is not a
per-phone enrollment: `/system/etc/init/VZW_XP3800.rc` copies `/system/etc/device_owner_2.xml` to
`/data/system/` on **every boot**, so a factory reset or deleting the file does not clear it.
The bootloader is locked (`ro.boot.flash.locked=1`) but OEM unlocking is allowed
(`sys.oem_unlock_allowed=1`).
| Touch phone (model?) | | n/a | n/a | n/a | | | |
