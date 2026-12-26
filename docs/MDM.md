# Limiting calls with SimFone MDM

BusyCall reads a call list from **SimFone MDM** ([UncleAndy123/simfone-mdm](https://github.com/UncleAndy123/simfone-mdm))
(owner, 2026-12-16). Only SimFone is supported.

SimFone runs on an unchanged Headwind server. Every Application setting registered under an app's
package is sent to that app as Android managed configuration
(`DevicePolicyManager.setApplicationRestrictions`, SimFone's `AppRestrictionUpdater`), and BusyCall
reads its own with `RestrictionsManager`. The keys copy SimFone's SMS filter
(`sms_filter_mode`, `sms_allowed_numbers`, `sms_blocked_numbers`) for calls.

## Admin step

Headwind panel → Configuration → **Application settings**, package **`com.busycall.app`**
(on the Kyocera Cadence, **`com.android.cts.busycall.app`**):

| Setting | Value | Effect |
|---|---|---|
| `call_filter_mode` | `off` (default) · `whitelist` · `blocklist` | anything else counts as `off` |
| `call_allowed_numbers` | comma-separated, or `*` | whitelist: only these numbers; `*` = everyone; empty = no one |
| `call_blocked_numbers` | comma-separated | blocklist: these numbers only |

Then sync SimFone. BusyCall picks up the change at once
(`ACTION_APPLICATION_RESTRICTIONS_CHANGED`).

- Numbers match as SimFone matches them: digits only, and North American numbers without the
  leading 1, so `+1 (415) 555-1234`, `14155551234` and `4155551234` are the same. A SIP
  extension (`104`) is listed as itself.
- **Both directions:** a number the list refuses can't be called (the Dialer says so and tags it
  "Not allowed"), and its calls in are rejected without ringing and listed in Blocked calls as
  "Not allowed by your organization". That covers SIP numbers and Phone (SIM), while BusyCall is
  the phone's dialer.
- Hidden callers are refused in whitelist mode unless the list is `*`.
- **Emergency numbers and voicemail always go through.**
- The MDM list wins over the user's own blocking settings.
- In code: `bridge/MdmPolicy` (the rules, unit-tested), `BaresipBridge.mdmAllows` (reading the
  settings), checked in `placeCall`, `CallFrom.start`, `CallRouter.onOutgoingCall` (calls started
  elsewhere are hung up) and the `callFilter` / `BlockScreeningService` path for incoming calls.
  The lists and the numbers checked are never logged.
