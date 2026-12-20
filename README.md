# StatusDot AI Beta for Android

StatusDot answers eligible calls and messages while you’re busy, then gives you a private digest when your status ends. It supports Indian mobile numbers (+91), English, हिन्दी and Hinglish, and Android 10–16.

**[Download the AI beta](https://github.com/AnonAmit/StatusDot/releases/tag/v1.2-beta.1)** · [Permissions and privacy](PRIVACY.md) · [Device checks](DEVICE_TESTS.md) · [Build verification](VERIFICATION.md)

This is a separate test app owned by [AnonAmit](https://github.com/AnonAmit). It installs alongside 1.0 and 1.1 with separate settings and data. **Pause any other installation before enabling real replies.** Android can have only one call screening app. Selecting this beta can replace your caller ID or spam filter.

## Try it before granting access

1. Download **StatusDot-AI-1.2-beta.1.apk** from the release notes. Compare the SHA-256 digest with `SHA256SUMS.txt`. The standard build includes LiteRT-LM for arm64-v8a and x86_64.
2. Choose **Explore with automation off → History → AI simulator**. No account, SIM, key, model, or permissions are needed.
3. Try the five scripts. Follow the transitions from greeting to sign-off, test a private request and an emergency, and check the voice note and duplicate delivery cases. The simulator uses a separate in-memory Room database, a three-reply limit and a recording transport. Nothing is transmitted.
4. In **Settings → AI Replies**, enter your first name, choose your reply limits and review the text in each language. Save before leaving. AI Replies and the main automation switch both start off.

## Set up live replies

- **People & languages** lets you mark trusted and selected contacts. VIP callers keep ringing. VIP and Never text contacts never receive AI messages. Time sharing follows the profile, including its trusted-only switch. Unknown numbers need the profile’s explicit unknown-number permission. By default they only get a generic opening. They never get a name, status details or end time.
- **Access & diagnostics** lets you enable individual capabilities. Choose SIM call rules only if you want screening. Incoming SMS needs Contacts, Receive SMS, Send SMS, an eligible profile with SMS enabled and a working outgoing SIM. Android may restrict permissions for sideloaded apps. The simulators work if you decline.
- **WhatsApp replies** lets you choose personal or business notifications, events and profiles. Enable notification access only after reading the privacy explanation. For verified selected or trusted contacts the assistant uses the notification’s Reply action. No audio is downloaded. A voice note prompts the sender to type. A missed call can receive an opening if Android exposes enough caller details. A separate explicit switch permits paid SMS fallback only when Reply is missing and immediate SMS is enabled. It never retries a dispatched WhatsApp reply over SMS.
- Start Sleeping, Working, Busy, Gaming, Studying, Gym or a custom status. The normal call bypass still applies. With the default rules, a saved contact’s third distinct SIM call within five minutes rings through. Phone volume, Do Not Disturb and other Android settings still apply.
- Automatic replies identify StatusDot. Follow-ups share a 20-second minimum gap across channels. The default limit is five replies, including the sign-off. Earlier SMS part caps, once-only settings and recipient limits take precedence. A delayed reply can be dropped if the process stops, the notification disappears or a safety check changes. A reserved or uncertain handoff is never retried.
- **I’m awake** ends the active session. Open **History → Wake-up digest** to review urgent and private requests first, expand the thread or open the dialer, SMS composer or WhatsApp. Grant notification permission for the end reminder. Background alarms may run late. Reply eligibility is checked against the actual end time on every handoff.

## Choose a reply engine

| Engine | Setup | Data use |
| --- | --- | --- |
| Smart templates | Default. Edit wording per language, including the opening, refusal and sign-off. | Entirely local processing. No model download. |
| On-device model | Choose **Open model download**. In the browser, review the Gemma terms and download the standard Gemma 3 270M Q8 file (304,005,120 bytes). Import it with the system picker. Delete it and its cache from the same panel. | LiteRT-LM runs locally on a supported 64-bit CPU. Only import the official file. The app checks its header and size. The browser handles any sign-in and download. |
| My API key | Install the companion APK from the same release. Choose Gemini or OpenAI, save that provider’s key, then explicitly enable the tier. Remove the key in settings or uninstall the helper to remove its network access. | Eligible message text and context go to the chosen provider. Usage charges and provider retention may apply. |

Android grants INTERNET at installation, with no runtime permission prompt. The main APK omits it. The optional **StatusDot Cloud** APK has no launcher and exposes a signature-protected bound service to this beta. It cannot access SMS, notifications, contacts or history. It accepts one generation request at a time from the matching signed app. Only cloud mode can invoke it.

All tiers share the same conversation manager. Models generate constrained replies from wording approved for the current language and conversation state. A free-form answer, sensitive content, unexpected reply, timeout, missing model, API error or rate limit falls back to local text. The digest accepts only a short extract from this contact’s eligible notes. It uses the first note when a model is unavailable. Review the [privacy details](PRIVACY.md) before enabling transcripts or cloud mode.

## Build the Android Studio project

Use JDK 21, SDK 36, Build Tools 36.0.0 and the Gradle wrapper. Open the folder containing `settings.gradle`.

```sh
git clone --branch beta/ai-replies https://github.com/AnonAmit/StatusDot.git
cd StatusDot
./gradlew :app:testDebugUnitTest :bridge:testDebugUnitTest
./gradlew :app:testReleaseUnitTest :bridge:testReleaseUnitTest :app:lintRelease :bridge:lintRelease
./gradlew :app:assembleRelease :bridge:assembleRelease
```

The release tasks produce unsigned APKs. Sign both with the same private key. Keep signing material outside the project. To run Android tests on a clean 32-bit x86 emulator use `./gradlew -PwithoutNativeModel :app:connectedDebugAndroidTest`. That flag excludes the native model binaries for testing. The debug package names have an additional `.debug` suffix.

The [original setup guide](GUIDE.md) covers SIM selection, scheduling, Nothing OS, widgets and the Quick Settings tile. The [WhatsApp guide](WHATSAPP.md) explains how notification identities are verified. Screenshots in this tree document the earlier 1.0 interface. See [third-party notices](NOTICES.md) and the [license](LICENSE).
