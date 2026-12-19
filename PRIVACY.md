# Privacy in StatusDot

StatusDot processes rules on your Android device. There is no server account, analytics SDK, advertising or Internet permission. WhatsApp handles direct replies. If you enable carrier replies or SMS fallback, your phone can send SMS through your carrier. The recipient, carrier and messaging app may retain a copy. Carrier charges can apply to every part of a message.

## WhatsApp notification access in 1.1

Android notification access can expose sensitive notifications from other apps. The listener filters for WhatsApp and WhatsApp Business before inspecting message details. Only enabled profiles and triggers are eligible. It checks recent structured sender and conversation metadata, the reply action and the message prefix to avoid automated loops. Incoming message text, contact names from notifications and raw notification objects are never stored in history. A masked number, profile, reason and keyed reservation may remain locally. The app skips groups, ambiguous identities and unselected numbers.

If you enable direct replies, WhatsApp handles transmission and may retain the reply. Paid SMS fallback is off by default. It can reveal your SIM number to the verified recipient and uses the same SMS allowance as regular call replies. Turning off fallback does not retract previous messages. You can revoke notification access through Android Settings at any time.

## What each permission does

| Access | Purpose |
| --- | --- |
| Call screening role | Android supplies eligible incoming calls for a ring, silence or decline decision. Android can omit private or unavailable numbers. |
| Contacts | Check whether the calling number is saved and allow a single number to be picked. The app does not import the address book. |
| Send SMS | Submit automatic replies through Android’s SMS service. Manual composition opens your messaging app for review. |
| Phone state | Identify active subscriptions for explicit SIM selection or detect a call ending in verified modes. |
| Call log | In optional verified modes, look for a recent matching incoming record. An idle phone alone cannot confirm a missed or declined call. |
| Usage Access | Optional Gaming rules check recent foreground activity for selected games. The app does not read game contents. |
| Notifications | Show an optional active status with extend and end controls. |
| Notification access | Optional WhatsApp status replies. Separate from permission to display notifications. |
| Boot completed and alarms | Refresh after reboot. Only the explicit Clock action asks the system Clock app to set a ringing alarm. |

## Data on your phone

- Android Keystore protects keys for encrypted settings, temporary pending call details and optional message bodies. Keyed hashes identify repeat callers and quota usage.
- History shows masked numbers, status, language, SIM, timestamps, parts and results. Private mode is enabled by default and omits message bodies. The default history retention is seven days. Cleanup runs during refresh.
- The separate quota ledger keeps recent counters and reservations for the current session. Clearing history removes pending events and local history without resetting sending limits.
- Android app backup is disabled. Widgets can display your status on your home screen. Use them only on a screen you consider private.

## Your controls

Automation starts off. Turn it off again in Settings or tap **Pause all** to suspend live rules. Neither action can retract a text already handed to the carrier. Unknown callers never receive custom text or your schedule. Caller ID can be spoofed, so avoid including sensitive details even in replies to saved numbers.

You can clear history, revoke permissions, restore the previous screening app and uninstall StatusDot. Uninstalling removes the app's local data. Separate system call logs, carrier records, the phone’s SMS history and alarms created in Clock remain outside the app. See the [setup guide](GUIDE.md).

Please keep personal data out of public GitHub issues.
