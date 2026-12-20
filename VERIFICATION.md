# StatusDot AI Beta verification

This report covers [v1.2-beta.1](https://github.com/AnonAmit/StatusDot/releases/tag/v1.2-beta.1), built from [02ca6eb](https://github.com/AnonAmit/StatusDot/commit/02ca6eb9fa94db3f5738949040ff6f512f2e16ef) on `beta/ai-replies`. The beta uses its own Android application ID and dedicated test signing certificate. The public 1.0 and 1.1 packages retain their own data.

## Automated coverage

| Area | What the tests exercise |
| --- | --- |
| Calls and SMS | Sleeping opening with bilingual text, Hindi follow-up, third-call ring-through, VIP, never-text, time visibility, outgoing SIM checks, SMS limits and cooldown |
| Notifications | Synthetic direct and group notifications, caller identity, missed calls, voice notes, unavailable actions, ambiguous actions, mismatched creator UID and SMS fallback rules |
| Conversation state | Simultaneous events on different channels, same ID after reopening a file-backed Room database, stale timestamps, a new handoff during generation, message batching and the final permission check |
| Limits and digest | Contact cap, one-reply budget, sign-off exactly once, logging after sign-off, expiry, urgent and private flags, digest closure and retention cleanup |
| Model safety | Injection attempts, private requests, commitments in edited templates, generated secrets, invented summary details, timeout fallback and hidden end times |
| Cloud companion | Offline request and response fixtures for Gemini and OpenAI, endpoint restrictions, rate limiting and malformed replies |

The five AI simulator scripts run the conversation manager against a separate in-memory Room database. The conversation script records three replies and stops. The private-request, urgent, voice-note and duplicate scripts record one reply each. **Real sends were zero.** No API credentials or model weights are used for these tests.

## Build and package checks

| Check | Outcome |
| --- | --- |
| Debug JVM and Robolectric tests | 54 app tests and 3 companion tests passed, zero failed or skipped |
| Release JVM and Robolectric tests | The same 57 tests passed again, zero failed or skipped |
| Android Gradle builds | Release APKs for both modules, main debug APK and Android instrumentation test APK |
| Android versions | Minimum API 29, compile and target API 36, version code 3 |
| Release signing | Both APKs passed `apksigner verify` with APK Signature Scheme v3. Both disable debugging. |
| Package alignment | Both APKs passed `zipalign -c -P 16 4` before and after signing |
| Network boundary | Main app omits INTERNET. Only the companion requests it. The companion lacks SMS, contacts and call-log permissions. |
| Device model support | Packaged LiteRT-LM native libraries for arm64-v8a and x86_64. No model weights included. |
| Lint, debug | Zero errors. App 28 warnings, companion 3 warnings. |
| Lint, release | Zero errors. App 29 warnings, companion 3 warnings. |

Warnings cover available dependency and plugin updates, Android KTX suggestions, icon resources and a model storage estimate. Release lint also reports the inlined Android 12 missed-call category string. On Android 10 and 11, a WhatsApp version that omits that notification category may leave the missed call undetected. The Gradle build uses 8.13 and reports deprecated features ahead of Gradle 9.

The certificate SHA-256 fingerprint for both APKs is `3a71d8060aca55dfbe5e828458339c99f0ef9acac2a239a1984bcdc0b6320d66`. The individual file hashes are in the release’s `SHA256SUMS.txt`.

## Connected Android tests

**4 of 4 passed** in 194.465 seconds on a no-SIM Android 10 emulator (API 29, x86). AndroidJUnitRunner ran these tests against the debug build. They are separate from the 57 JVM and Robolectric tests per variant.

| Test | Result |
| --- | --- |
| `ChatParsingTest.replyRouteIsBoundToThePostingPackage` | Passed. A synthetic Reply action was accepted only for the posting package. |
| `ChatParsingTest.privateOrAmbiguousEventsAreRejected` | Passed. Group, unidentified, automatic and summary notifications were rejected. |
| `JourneyTest.offlineSleepAndSimulator` | Passed. The walkthrough started, extended and ended Sleeping, visited Schedule and History, and checked the WhatsApp and call simulators with automation off. |
| `JourneyTest.durableReservationAndDuplicateCallbacks` | Passed. Concurrent reservations and duplicate callbacks preserved the expected counts after reopening the database. |

## Signed release APKs

The two APKs and Android Studio ZIP downloaded from the permanent GitHub links matched the published [SHA-256 manifest](https://github.com/AnonAmit/StatusDot/raw/e4047fb1e19aeb554fc1c9a5095812de689eb978/v1.2-beta.1/SHA256SUMS.txt). Both APKs passed signature verification with the same certificate.

| Android 10 package check | Result |
| --- | --- |
| Co-installation | Passed. Android installed both release APKs and reported separate package paths for `com.anonamit.statusdot.aibeta` and `com.anonamit.statusdot.aibeta.bridge`, each at version `1.2-beta.1`. |
| Service permission | Passed. Android reported `com.anonamit.statusdot.aibeta.bridge.GENERATE` as `prot=signature, INSTALLED` on the companion and `granted=true` on the main app. The service manifest requires this permission. |
| Access boundaries | Passed. The main app had no Internet permission. Android reported both SMS permissions as denied on the main app and Internet access as granted on the companion. |

**Signed launch remains unverified.** After both signed APKs installed, Android’s `am start -W` timed out after 13.712 seconds without confirming that the first screen had appeared. A fresh emulator lost its package service during the retry. The passing UI walkthrough used the debug APK. The timeout alone does not establish an app crash.

## Checks requiring a device or credentials

No real SMS, WhatsApp messages, calls, private API requests or payments were made during verification. A hardware test is still needed for carrier delivery, dual SIM routing, the screening role and Android sound policy. WhatsApp may hide sender details or omit the Reply action. Local model inference needs the separately licensed model and a supported phone. Provider tests use offline fixtures. Live API responses and the signed cross-app service on a physical phone remain unverified.

See [the device checklist](DEVICE_TESTS.md) for the manual tests, [build instructions](README.md) for the Gradle commands and [release downloads](https://github.com/AnonAmit/StatusDot/releases/tag/v1.2-beta.1) for SHA-256 values.
