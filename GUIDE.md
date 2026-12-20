# StatusDot AI Beta setup and build guide

[Project overview](README.md) · [GitHub releases](https://github.com/AnonAmit/StatusDot/releases)

StatusDot handles Android call screening and SMS replies on the device for Indian mobile numbers. Package `com.anonamit.statusdot.aibeta`. Android 10–16 (API 29–36), with compile and target SDK 36. Automation starts off. The main APK has no Internet permission. Only the optional cloud companion can make provider requests. No StatusDot accounts, telemetry, call recording, accessibility service or default-dialer role. See [AI setup](README.md) and [data use](PRIVACY.md) before turning on conversations.

[Build and test results](VERIFICATION.md) · [Earlier 1.0 screenshots](screenshots/README.md) · [Two-phone checklist](DEVICE_TESTS.md)

## Start safely

1. Open StatusDot. Read the simulated incoming call and bilingual text. Choose **Explore with automation off**. No access is required.
2. In **History → No-send simulator**, select Sleeping and Trusted. Set the simulated clock to 11:45 PM and the end to 7:30 AM. Simulate, then tap **Call again +2 min** twice. Expect a text preview, cooldown, then normal ringing on the third distinct attempt. Simulation assumes the master switch is enabled and uses isolated, in-memory counters. It cannot send anything.
3. From Home choose **Sleeping → Wake up at**. Tap the clock or use **Type time**, check AM/PM, date, duration and recipients. Turn on time sharing only for chosen people. Read each preview, then start. With automation off this only changes the displayed status.
4. Before live use read [the two-phone checklist](DEVICE_TESTS.md). A claim of delivery requires a positive delivery report. To check actual arrival use a second consenting phone.

## Build the project

Open the directory containing `settings.gradle` in Android Studio with AGP 8.11 support (Narwhal 2025.1.1 or newer). Install Android SDK Platform 36, Build Tools 36.0.0 and Platform Tools in SDK Manager. Choose JDK 21 as the Gradle JDK and let Studio create machine-local SDK settings. Use the wrapper. The first sync needs Google Maven, Maven Central and the Gradle distribution. Smart templates and installed models run offline.

| Component | Pinned build |
| --- | --- |
| Java used here | Eclipse Temurin 21.0.13+9, JVM bytecode 17 |
| Android Gradle Plugin / Gradle | 8.11.1 / 8.13 |
| Kotlin / Compose compiler | 2.1.21 |
| Compose BOM / Material 3 | 2025.06.01 / 1.3.2 |
| KSP / Room | 2.1.21-2.0.1 / 2.7.2 |
| Navigation Compose / Lifecycle | 2.9.1 / 2.9.1 |
| DataStore / kotlinx.serialization JSON | 1.1.7 / 1.8.1 |
| libphonenumber | 9.0.20 |

Unix, in the project directory with `ANDROID_HOME` and `JAVA_HOME` set

```sh
chmod +x gradlew
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:assembleDebugAndroidTest
# Use a fresh, isolated Android emulator with automation off for this command.
./gradlew :app:connectedDebugAndroidTest
```

Windows PowerShell, from the extracted project

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat --version
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
.\gradlew.bat :app:assembleDebugAndroidTest
# On an isolated clean emulator only
.\gradlew.bat :app:connectedDebugAndroidTest
```

Use a JDK 21 installation in place of Studio's jbr if the version differs. The debug output is `app/build/outputs/apk/debug/app-debug.apk`. Android build tools create a local test signer. To produce an **unsigned** release APK run `./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease` (PowerShell users can use `.\gradlew.bat`). Find it in `app/build/outputs/apk/release/`. Use Android Studio’s **Generate Signed Bundle / APK** with your own key for independent builds. Keep all signing material outside the repository.

The [AI beta](https://github.com/AnonAmit/StatusDot/releases/tag/v1.2-beta.1) is a non-debuggable build with a dedicated test certificate. This app installs separately from both previous public previews. Sign both modules with the same key for independent builds. Android requires matching signing certificates for updates. Uninstalling removes local data.

## Install on Android and configure Nothing OS

* Verify the provided SHA-256 before installing, for example with `Get-FileHash .\StatusDot-AI-1.2-beta.1.apk -Algorithm SHA256`. You can also download the APK directly on your phone from the release page. Open it in Files, grant Install unknown apps to that source only if you choose, then revoke that source permission. Alternatively use Android Studio Run or `adb install StatusDot-AI-1.2-beta.1.apk` on your authorized test device. Do not use automatic permission grants.
* In **Settings → Access & diagnostics**, review the consequences before allowing screening. Android supports one caller ID / spam screening holder. Choosing StatusDot can replace your spam filter. The regular Phone app stays your dialer. Contacts enables Android to include saved callers and lets the app check one incoming number. Both are required for SIM call screening. WhatsApp-only mode uses separate notification access.
* Allow Automatic SMS only for carrier submission. Android or the installer can block this restricted permission. If unavailable, review the preview and manually open the SMS composer from the unlocked editor. Select the recipient, check the text and SIM, then decide whether to send. Manual messages are outside automatic limits.
* Review the activation summary and choose **Enable** only when ready. Turning Automation off stops call actions and automatic texting. **Pause all** overrides every rule. Time continues to pass while paused. Resume re-evaluates current rules. Ending the status stops replies and makes the AI digest available. Selecting Available manually overrides a running schedule until its own end.
* Nothing OS labels vary. If updates appear delayed, check **Settings → Apps → StatusDot → App battery usage** and allow background usage. Review any battery saver restrictions and test with the screen off. No permanent service runs. Force stopping the app can suppress callbacks until reopened. Unlock once after restart.
* For **People & languages**, pick one phone number or enter an Indian mobile. Add an optional label. VIP always passes through. Never text does not affect ringing. Trusted counts as selected. Activity and times are limited to saved contacts. A manually entered trusted number still needs to be saved in Android Contacts. Unknown callers get generic wording. Extra AI follow-ups require a separate opt-in. Avoid manually typing sensitive details into hidden-time templates. Caller ID can be spoofed.
* The status editor saves both session and profile preferences. Defaults can be edited independently under Manage profiles. Template variants are independent by language, time visibility, compact mode and sleeping style. Reset an override to see its fallback. **Set alarm in Clock** is separate. Confirm there. Clock may require manual setup for dates beyond the next occurrence. Ending, pausing or editing a status never modifies external alarms.
* From Quick Settings edit tiles and add StatusDot. Tap to unlock and open the status picker. Long-press the home screen to add Compact or Countdown. Keep widgets on a private home screen. An inexact Android refresh can be late. Prefer the displayed fixed end over a stale widget or notification. The app evaluates expiry independently on calls and dispatch.
* To restore your previous screener, pause, then open **Settings → Default apps → Caller ID & spam app** in Android and select the old app or None. Disable Usage Access, revoke optional permissions and remove widgets if desired. Uninstall in Android App info to erase local settings, keys, pending events and history. Already-submitted messages, system call/SMS records, carrier records and Clock alarms remain separate.

## Optional access and diagnostics

| Access | When to enable | Failure behavior |
| --- | --- | --- |
| Screening role and Contacts | Live SIM call rules | Fail open, no automatic SMS |
| Send SMS | Automatic replies | Manual composer and simulator remain available |
| Phone state | Explicit outgoing SIM selection or verified outcomes | Explicit SIM unavailable without access |
| Call log and Phone state | Verified missed or verified manual decline | No substitute trigger. Requires matching call-log evidence after IDLE |
| Usage Access | Selected launchable games | No inferred Gaming when locked or evidence is missing |
| Notifications | Optional active status | Other surfaces continue to work |
| Boot completed / Set alarm | Refresh after reboot / explicit Clock action | No exact-alarm permission or alarm created on status save |

If a permission is blocked, review App info and installation policy. Do not bypass Android protection. A direct installation does not guarantee restricted access. Google Play separately limits apps using SMS and call-log permissions and may require eligibility, declarations and approval. The GitHub preview is distributed directly and has no Play approval.

Dual SIM users should set a single default under Android SIM preferences or grant Phone access and choose an active carrier/slot globally or per profile. An ambiguous default, changed subscription, removed explicit SIM or known service outage skips the message. Default routing without Phone access uses the OS-provided SMS subscription ID. Service state is not always observable. A network error may surface only via a sent callback. There is no incoming-SIM matching assumption or silent fallback.

## Implementation notes

* `Model.kt`, `Policy.kt` and `Messages.kt` contain JVM-testable time, rule resolution, recipient safety and rendering. A manual session stores its instant and creation zone. Intervals include the start and exclude the end. An implicit minute rolls forward. An explicit past instant fails validation. In a DST fold manual selection uses the first still-future offset. Recurrences skip nonexistent endpoints and use the earlier fold offset. Weekly overnight rules start on the selected weekday. Higher ordered rules win. The last chosen sleeping time is retained without its date.
* `Calls.kt` and `Phone.kt` use public Android APIs. Incoming callbacks race a 1.4-second allow deadline. No callback waits for SMS results. Only validated Indian mobile numbers are eligible. Contacts loss is fail-open. Only eligible distinct attempts count for bypass. The call key combines a Keystore HMAC and Telecom creation time. A matching caller and timestamp collision is treated as a duplicate. Android may withhold private, emergency, unavailable, VoIP and other calls entirely.
* Verified mode uses the protected telephony IDLE event as an end signal and checks a narrow call-log window after a short delay. It requires one matching normalized number, start within four seconds, matching account when provided, and the required missed or rejected type. The bounded path skips calls over two minutes, overlaps, missing records and late signals. An app decline is recorded separately. No role switch or inferred answer. Immediate handoff expires after 30 seconds, verified handoff after 60 seconds from the observed idle event. A carrier may deliver a submitted message later.
* Room reserves quota and event ownership in a single transaction. Failures after reservation consume allowance conservatively. Uncertain submissions are never retried. Sent and delivery callbacks are per part. Missing delivery evidence remains Sent or Unknown. Delivery reports depend on carrier and format support. A confirmed report does not prove the recipient read the text.
* Encrypted settings, temporary events and optional history bodies use AES-GCM with Android Keystore keys. Persistent counters use keyed hashes. Room stores masked history metadata privately. Private mode defaults on. History retention defaults to seven days. Clearing local history also discards pending events but leaves the rate-limit ledger intact. The ledger retains recent events and the active session's reservations. DataStore holds appearance. Settings and permission changes are rechecked before handoff. Backup is disabled.
* Gaming uses up to six hours of UsageEvents evidence and an eight-second overlay grace period. Detection runs on relevant events and foreground UI refreshes. A locked screen, missing evidence, or missing access ends detection. Device software may delay or omit usage events. Manual Gaming remains available. Scheduled refreshes use inexact AlarmManager callbacks. No background polling loop.
* Material 3 uses system sans-serif, monospace and Hindi fallback fonts. The clock, profile glyphs and adaptive icon are original dot geometry. No font files or third-party artwork are bundled. See [notices](NOTICES.md).

## Platform references

[Call screening](https://developer.android.com/reference/android/telecom/CallScreeningService) · [Responses](https://developer.android.com/reference/android/telecom/CallScreeningService.CallResponse.Builder) · [Permissions](https://developer.android.com/reference/android/Manifest.permission#SEND_SMS) · [SMS](https://developer.android.com/reference/android/telephony/SmsManager) · [Call log](https://developer.android.com/reference/android/provider/CallLog.Calls) · [Usage](https://developer.android.com/reference/android/app/usage/UsageStatsManager) · [Inexact alarms](https://developer.android.com/develop/background-work/services/alarms) · [Clock](https://developer.android.com/reference/android/provider/AlarmClock) · [Tiles](https://developer.android.com/develop/ui/views/quicksettings-tiles) · [Android 16 behavior](https://developer.android.com/about/versions/16/behavior-changes-16) · [Play policy](https://support.google.com/googleplay/android-developer/answer/10208820?hl=en)
