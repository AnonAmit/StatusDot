![StatusDot for Android by AnonAmit. Home and Sleeping with a 7:30 AM wake time.](docs/images/statusdot-android.png)

# StatusDot 1.1 preview · Android call screening, WhatsApp and SMS auto-reply

Set a time when you’ll be free, choose whose calls can ring, and preview the text callers will receive. StatusDot runs on your phone and supports Indian mobile numbers (+91), dual SIM, and replies in English, Hindi and Hinglish.

**[WhatsApp setup and safe testing](WHATSAPP.md)** · [Preview builds](https://github.com/AnonAmit/StatusDot/actions?query=branch%3Afeature%2Fwhatsapp-1.1) · [Stable branch](https://github.com/AnonAmit/StatusDot/tree/main) · [1.0 preview](https://github.com/AnonAmit/StatusDot/releases/tag/v1.0-preview.1)

> **1.1 development build** · Android 10 or newer. The debug build installs separately as StatusDot 1.1 Preview. Keep live automation off in other installations. The screenshots, original build guide and historical verification report below describe 1.0. Real WhatsApp and carrier behavior require a consenting device test. All automatic messages now start with a disclosure, which may add billable SMS parts.

## Quiet hours with a way through

Say it’s 11:45 PM and you want to sleep until 7:30 AM. Choose **Sleeping → Wake up at**. StatusDot shows tomorrow’s date and a duration of 7 hours 45 minutes. Choose **Silence**, enable replies for saved contacts, and share your wake time with trusted people only.

![StatusDot UI mockups showing the wake-time picker, English and Hinglish SMS preview and early wake button](docs/images/sleep-and-sms.png)

With automation enabled, the default repeat-caller rules work like this for a trusted saved contact.

| Call | What StatusDot does |
| --- | --- |
| 1:10 AM | Silences the call and requests one bilingual SMS if the permissions, SIM and limits allow it. |
| 1:12 AM | Silences the call and skips another reply during the cooldown. |
| 1:14 AM | Lets the third distinct call ring without sending a text. Your phone’s volume and Do Not Disturb settings still apply. |
| 7:30 AM | Stops applying Sleeping rules, including at the exact cutoff. |

An example when you choose to share the wake time with this person

> This is an automated reply from StatusDot.<br>
> The person you're calling is asleep. Please call after 7:30 AM.<br>
> Aap jinhe call kar rahe hain, woh abhi so rahe hain. 7:30 AM ke baad call karein.

The mockup shows the default preview with time sharing off. [View the six original Android emulator captures](screenshots/README.md) or [download the UI pack](https://github.com/AnonAmit/StatusDot/raw/refs/heads/downloads/v1.0-preview.1/StatusDot-1.0-preview.1-ui.zip).

## What you can customize

- **Call screening** — Let calls ring, silence them or explicitly decline them. Set VIP exceptions, a repeat-caller bypass and a separate never-text list.
- **Auto-replies** — Send on the incoming call, wait for a verified missed or manually declined call, or turn texting off. Immediate replies can go out even if you answer.
- **Profiles and schedules** — Use Sleeping, Working, Busy, Gaming, Studying, Gym or your own profiles. Set a duration, an exact end time, or an overnight weekly schedule. Optional game detection uses Android Usage Access.
- **SMS language and cost** — Edit templates per profile and language. Choose a SIM, review message parts, and cap replies by hour, day and recipient. The default template combines English and Hinglish.
- **Quick access** — Start from a Quick Settings tile, check a home-screen widget or extend a session from the optional notification. **I'm awake** ends Sleeping early.
- **Local history** — Look up a masked number or a reason for a skipped text. See sent and confirmed delivery results separately.

## Try it without sending a message

1. Open the latest successful preview build and download the **StatusDot-1.1-preview** artifact. Extract it and verify the SHA-256 checksums before installing the debug APK.
2. Select **Explore with automation off**. Open **History → No-send simulator**.
3. Choose **Sleeping** and **Trusted**. Set the simulated clock to 11:45 PM and the session end to 7:30 AM. Tap **Simulate call**, then **Call again +2 min** twice.
4. Check the reply, cooldown and repeat-caller decisions. The simulator keeps separate counters and cannot send SMS.

### Before you enable live rules

Open **Settings → Access & diagnostics**. Choosing StatusDot as your call screening app can replace your current caller ID or spam filter. Your regular dialer stays in place. Android or the installer may restrict automatic SMS and call-log access. You can still use previews, the simulator and the manual SMS composer.

**Automation** enables live actions. **Pause all** suspends them while your schedules and session clocks keep running. Read the [permission and dual-SIM guide](GUIDE.md#optional-access-and-diagnostics) and use the [two-phone checklist](DEVICE_TESTS.md) before relying on a rule.

StatusDot screens ordinary SIM calls. Optional WhatsApp and WhatsApp Business notification support can request a reply or send an explicitly approved SMS fallback. It cannot screen or answer internet calls. It has no Internet permission, analytics, accounts or ads. [How data is handled](PRIVACY.md)

## Build from source

Open the project in Android Studio with JDK 21, Android SDK 36 and Build Tools 36.0.0. It uses Kotlin, Jetpack Compose, Material 3, Room and DataStore.

```sh
git clone https://github.com/AnonAmit/StatusDot.git
cd StatusDot
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

On Windows, use `.\gradlew.bat`. The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

[Build instructions and Nothing OS setup](GUIDE.md) · [Verification report](VERIFICATION.md) · [1.1 source ZIP](https://github.com/AnonAmit/StatusDot/archive/refs/heads/feature/whatsapp-1.1.zip) · [Change log](CHANGELOG.md)

## Project

Owned and maintained by [AnonAmit](https://github.com/AnonAmit). See [third-party notices](NOTICES.md). When [reporting a bug](https://github.com/AnonAmit/StatusDot/issues/new/choose), leave out phone numbers, contact names, SMS content and call logs.
