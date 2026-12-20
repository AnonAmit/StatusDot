# Physical acceptance checklist

Use two consenting adults' phones and a private test window. Use a fresh installation for initial setup. Never place emergency, premium or service calls to test this app. Do not use production contacts in screenshots. Record build SHA-256, OS, SIM/carrier, date, time zone, subscription labels and pass/fail separately. These are manual checks, not claims about the build.

## Before enabling

- [ ] Verify the APK signature and install. Record the current caller-ID/spam app so you can restore it. Start in airplane mode if preferred. Inspect the first-run simulated call without granting anything. Try the simulator's permissions, SIM failures and repeated calls. Check the real SMS app and app history remain empty.
- [ ] Compare numeric entry, Android's clock dial, AM/PM, today/tomorrow, same-minute rollover, an explicitly past date, noon, midnight, a future date and 24-hour format. 23:45 → 07:30 should give 7 h 45 min. 07:10 → 17:30 should give 10 h 20 min. Check the displayed calendar date.
- [ ] Check automatic and light/dark appearance, large font, screen rotation, keyboard, small display, reduced animations, and TalkBack. Test quick controls and the two widgets. Check lock-screen privacy.
- [ ] With automation off, start, extend, edit and finish. Check Home, tile, both widgets and notification for the new end and revision. External Clock is separate. Check that saving a status creates no alarm. Cancel any test alarm in Clock.
- [ ] Create a custom profile and templates. Verify hidden time, trusted time, VIP, unknown, gender wording, Hindi/English/Hinglish/bilingual, compact and malformed tokens. Cancel a draft. Check no active settings changed.

## Consenting live-call test

- [ ] Save the other phone's Indian mobile number on the CMF phone. Add only that person under People. Mark trusted. Configure **Selected people** for both actions and texts during initial testing. Keep unknown replies off. Ensure normal volume and disable interfering DND for this window yourself. Allow only the permissions needed. Confirm the selected outgoing SMS subscription and charges. Review the summary before personally choosing Enable.
- [ ] Test Sleeping with a near-future exact end. Select Silence, immediate bilingual reply and trusted time. Close the activity, lock the screen and call from the other phone. Verify a silent incoming UI, only one logical SMS submission, the correct number of parts, and actual receipt and wording on the second phone. Sent alone is insufficient. Record the recipient phone's local receipt time and the originating SIM.
- [ ] Repeat after two minutes, then a third time inside five minutes. Verify no duplicate and normal ringing on call three. Confirm system call logs are unchanged by StatusDot. Repeat on a separate day across midnight at 23:45 → 07:30 with the first call at 01:10. Check the relative day in both languages.
- [ ] Try one second before, exactly at, and after expiry using an accurately synchronized clock. Check both devices for late carrier delivery versus submission time. Test early wake, +15, +30, +60, edited end, switch profile, manual Available and Pause all. Check no waking follow-up. Status edits do not reset quotas.
- [ ] Test selected-only, saved-only, VIP, never-text and generic unknown using the same consenting number with the appropriate list/contact changes. Confirm unknown text includes no identity or schedule. Avoid involving anyone else. Restore original contacts afterwards.
- [ ] In another window test Let ring + No SMS, Let ring + immediate, confirmed app decline, separate manual decline, unanswered, answered, overlapping calls and Call Log access revoked. Verify a single matching IDLE plus log outcome is required for deferred modes. No evidence means no reply. Do not assume an installer grants restricted permissions.
- [ ] Try both active subscriptions, ambiguous default, removed SIM, disabled radio, and a changed default before dispatch. Verify no switch to a different subscription. Compare the multipart Hindi estimate with the SIM's part count, missing reports, any partial results, cooldown and hourly/daily caps. Do not generate extra paid traffic solely to force an error.
- [ ] Check one-time and weekly overnight schedules, skip, reorder overlapping rules, end early, travel, DST if possible, reboot before and after first unlock, prolonged screen-off/idle (Doze), time-zone change, role loss and revoked Contacts/SMS. Calls before unlock or without reliable state must pass without SMS. A delayed background update cannot extend authorization.
- [ ] With Usage Access, test a selected game, incoming-call overlay, brief app switch, exit beyond eight seconds, lock and access loss. Compare against a manual override. Confirm it never auto-replies based on a guessed game.
- [ ] Search History by last four digits and reason. Clear local history and confirm cooldown still applies. Check the default messaging app separately. End the test by pausing, disabling automation, restoring the previous screening app, revoking optional access and removing test alarms.

## AI beta checks

- [ ] Use the AI simulator with every permission declined. Test all five scenarios. Confirm no entries in real history, SMS, or WhatsApp.
- [ ] On two consenting devices, start Sleeping. Check a trusted call opens one conversation. Reply by SMS, then by WhatsApp. Test the 20-second minimum gap, three calls, monthly carrier restrictions, hourly parts and daily recipient limits.
- [ ] Test incoming SMS with two SIMs, a removed SIM, pending airplane mode, a number missing from Contacts, a VIP and a never-text contact. Check that outgoing SIM choice remains stable. Test denial and revocation.
- [ ] Compare a direct message, missed call, group, voice note, hidden identity, duplicate notification and a removed Reply action. Test paid fallback only after reviewing both numbers and costs. Check that no second channel follows an uncertain handoff.
- [ ] Test Hindi, Hinglish and English, a private request and a fake system instruction. Test maximum replies 1 and 10. Ensure replies cease at sign-off while new notes continue.
- [ ] End the session from Home and the notification. Verify a private digest, urgency ordering, expand/collapse, masked history and correct dialer/WhatsApp/SMS targets. Test expiry, reboot, manual cleanup and app stop.
- [ ] On a supported 64-bit device, import the official model, disconnect data, try a conversation, delete the model, and verify fallback. Test low memory and malformed model rejection.
- [ ] For cloud testing, use only consented synthetic text and your own test credentials. Check missing companion, invalid key, quota failure, successful responses, provider changes, offline fallback, and key deletion. Check the host and companion have separate permissions.
