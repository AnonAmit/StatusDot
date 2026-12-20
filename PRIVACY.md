# StatusDot AI Beta privacy

The main app (com.anonamit.statusdot.aibeta) has no Internet permission, ads, accounts or analytics. All automation starts off. Android still routes any authorized SMS through the carrier and WhatsApp replies through WhatsApp. Recipients, providers and messaging apps can retain their own copies. SMS can reveal your SIM number and incur multipart charges.

## What stays on your phone

- **Templates** use local intent rules. The simulator uses an in-memory database and never sends a real message or model request.
- **On-device model** uses Google LiteRT-LM locally. Downloading the optional model is a separate browser action. The host website and browser may see the download request. Review the model license yourself. You can delete the model and cache from AI Replies. No inference service receives your texts in this mode.
- AI Replies saves an encrypted, per-contact digest even when ordinary private history is enabled. It includes a number and display label when available, incoming text up to 4,096 characters per event, assistant replies and optional summaries. Recognized private requests are marked and their content is replaced with a placeholder. Detection can miss sensitive information. Voice audio is never retrieved. Only a marker is saved.
- Android Keystore protects AES-GCM keys for settings, pending call details, provider keys and transcript content. Room stores local status, masked history, timing, flags, channel, transitions, counters, and keyed identifiers. The private digest can show contact names and message text. The notification hides its content on the lock screen. Android backup is disabled.
- Transcript cleanup runs during refresh. Default retention is seven days. A shorter history setting also shortens AI retention. Android may defer cleanup while the app is stopped. Active session counters and duplicate protection can outlive cleared messages. **History → Clear history** removes transcripts and pending messages while retaining rate limits. Uninstalling clears the app’s private data.

## Optional cloud companion

Android grants Internet access to an app at installation. The separate companion (com.anonamit.statusdot.aibeta.bridge) has that permission and no access to contacts, SMS, notification contents, or the main app’s files. It has no launcher icon. A signature permission and caller checks restrict its bound service to the matching host.

When you explicitly enable **My API key**, eligible requests send your public first name, status, authorized end time, allowed reply wording, and up to 600 characters of the current message to the provider you selected. Wording can contain the recipient’s first name. Digest requests can use up to six excerpts of 280 characters from this contact’s eligible notes in the same consent window. Messages and notes can themselves include personal information. Do not use this tier unless you have permission to share it. Each conversation is handled separately. No address book, audio, call log, or other thread is uploaded.

The host encrypts each provider’s key separately and passes it in memory to the matching signed companion for that request. The companion sends it only in an HTTPS header to the selected provider. Redirects are disabled. It does not persist keys, log payloads, or retry failed requests. OpenAI requests disable response storage. Provider terms, retention and billing still apply. See [Gemini API terms](https://ai.google.dev/gemini-api/terms) and [OpenAI data controls](https://platform.openai.com/docs/guides/your-data).

Switch to Templates and save to stop new model requests. **Forget key** removes that key from this device. To remove network capability, uninstall the companion from Android Settings. Revoke a key with its provider if concerned. Previously submitted requests, SMS and WhatsApp replies cannot be recalled.

## Android permissions

| Access | Purpose and scope |
| --- | --- |
| Call screening role | Apply eligible SIM call rules. This can replace the existing caller ID or spam filter. Without access, calls pass through. |
| Contacts | Verify saved numbers, look up one display name and pick people. The app does not import the full address book. |
| Receive SMS | Android delivers new SMS to the protected receiver. Processing requires opt-in, an active status and recipient checks. No inbox reading permission is requested. |
| Send SMS | Carrier submission for eligible messages and separately approved fallback. Restricted on some devices. |
| Phone state | List active SIMs and check phone state in verified modes. |
| Call log | Optional matching of a missed or rejected call. |
| Notification access | Android may share sensitive notifications from all apps. The listener filters WhatsApp and WhatsApp Business locally. It cannot read a complete chat. |
| Show notifications | Optional status controls and wake-up reminders. |
| Usage access | Optional Gaming detection from foreground app events. |
| Boot completed and alarm | Refresh schedules and allow explicit alarm creation in Clock. |

Revoke any access in Android Settings. Caller ID can be spoofed. Keep templates, labels and profile names free of private information. Always check the actual conversation or carrier record before relying on delivery.
