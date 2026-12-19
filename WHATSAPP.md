# StatusDot 1.1 · WhatsApp replies

The preview handles new notifications from WhatsApp and WhatsApp Business. It cannot answer, decline or silence a WhatsApp call. Android and WhatsApp decide which events, sender details and reply actions are available. An incoming call can trigger a reply before you answer.

## Install and try it without messaging anyone

1. Sign into GitHub and open [the preview builds](https://github.com/AnonAmit/StatusDot/actions?query=branch%3Afeature%2Fwhatsapp-1.1). Choose a successful build of the 1.1 branch. Download **StatusDot-1.1-preview** under Artifacts. Extract the ZIP and check `SHA256SUMS.txt` with `sha256sum --check SHA256SUMS.txt` or compare with PowerShell `Get-FileHash .\StatusDot-1.1-debug.apk`.
2. Install the debug APK on a test device. The app is called **StatusDot 1.1 Preview** and has its own data and package `com.anonamit.statusdot.preview11`. Your existing StatusDot app and settings remain separate. CI generates a fresh test certificate. Updating an earlier CI preview can require removing that preview, which erases its own data.
3. Choose **Explore with automation off** → **History** → **WhatsApp simulator**. Try a direct message for a trusted person. Read the full message beginning with “This is an automated reply from StatusDot.”
4. Choose **missing** under Notification reply. Simulate SMS fallback and check the number of parts. Test **Group**, **Already replied**, **unsafe** and missing SMS access. The simulation cannot send anything. No access or real number is required.

## Configure live replies

Pause any other installation before enabling live automation. Test with one consenting person first.

- In **Settings → People & languages**, choose a saved Indian mobile number. Mark it Selected or Trusted. VIP and Never text override these choices. You can set an individual language. Time sharing remains opt-in per profile.
- Open **Settings → WhatsApp replies**. Read the notification-access explanation before visiting Android Settings. Grant access only if comfortable with Android sharing notifications with StatusDot. If your installer restricts access, keep using the simulator. Do not bypass device restrictions.
- Choose personal WhatsApp, WhatsApp Business or both. Choose messages and/or calls and the allowed profiles. Enable automatic WhatsApp replies, review the summary and tap **Save rules**. **SMS when Reply is missing** has a separate paid-message confirmation and defaults off.
- In **Access & diagnostics**, grant Contacts. Allow Send SMS only for carrier messages. Select the correct outgoing SIM. Choose **Enable WhatsApp only** to leave SIM calls alone, or explicitly enable SIM call rules with the Android screening role. WhatsApp-only mode still permits a separately enabled SMS fallback.
- Start a selected profile such as Sleeping. Confirm its text, time sharing and SMS parts. **Pause all** or disabling Automation stops new actions. Revoke Android notification access to disconnect the listener.

## How a reply is chosen

StatusDot looks for a new, one-to-one notification with structured sender information. A saved, explicitly selected +91 mobile must match. It never infers a phone number from a name, message body, title or a list of recent calls. Calls require unambiguous direction and matching individual chat and caller metadata. Many WhatsApp versions omit those details, particularly for calls. These events will be skipped.

| Event | Action |
| --- | --- |
| Valid inline reply | Request one WhatsApp reply. History shows Requested because delivery cannot be verified. |
| No inline reply | Only when explicitly enabled, submit a carrier SMS to the same verified number. The profile must allow immediate SMS. The outgoing SIM, cooldown, SMS parts and shared limits still apply. |
| Protected or conflicting action, group, unknown sender, expired status or missing access | Skip. No carrier fallback. |
| Reply action dispatched, cancelled during handoff or outcome uncertain | Never retry over SMS. Check the conversation yourself. |

An unavailable trigger cannot be detected when Android never posts a notification. This includes some muted chats, conversations already open on screen, hidden notifications and calls. WhatsApp needs its own data connection. Sending SMS can disclose your SIM number and incur charges. All automatic replies include a disclosure in the selected language. Manual composition omits the disclosure. Existing 1.0 users upgrading with a matching signing key must re-enable live automation after reviewing the longer templates.

## Two-phone test

Use a private test window and a consenting contact. Verify the message on the second phone before assuming receipt.

- Test personal and business accounts independently. Verify time sharing off and on. Check the automatic notice and each language override.
- Try a direct message, repeated messages, incoming and missed calls, and a group notification. Confirm that the group gets no response. Test with the app closed, the screen locked and the phone idle.
- Check History for skips when Android hides the caller or provides no reply action. Confirm SMS fallback stays off until separately approved. If testing a paid fallback, check the recipient, SIM and actual part count on both phones.
- Repeat with a VIP, a never-text person, a paused session, expired status, removed SIM and revoked access. Check that a second channel never follows a WhatsApp handoff. Disable automation after the test.

## Developer checks

Build with JDK 21, Android SDK 36 and Build Tools 36.0.0. Run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest`. Use `./gradlew :app:connectedDebugAndroidTest` on an isolated clean emulator. Instrumentation creates synthetic notifications without posting them. No connected test requires a WhatsApp account, sensitive permission or carrier service.
