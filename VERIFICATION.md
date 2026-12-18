# StatusDot verification report

## Public preview 1.0

The GitHub preview uses the release build variant with debugging disabled. Android Build Tools signed it with the same Android Debug test certificate used during development. This is a test distribution. No production signing keys are in this project.

| Check | Result |
| --- | --- |
| Package | `com.anonamit.statusdot` · version 1.0 (1) |
| Minimum and target SDK | 29 and 36 |
| Release JVM tests | 19 passed, no failures or skipped tests |
| Release lint | 0 errors, 17 warnings |
| APK integrity | Android signature and 16 KB page alignment checks passed |
| Certificate SHA-256 | `c748f65753399d4d1495843722ec604fd301992ab43c7b56f307d6eb085615b2` |
| APK SHA-256 | `acb5eb144557b9717cdc49c767912e22c44a2bd7df6e80cf9184f614f7e13ffe` |

The build used the [pinned toolchain](GUIDE.md#build-the-project). The debug and release checks use the same application sources. The two emulator journeys below ran on the debug variant. The public preview itself has not been installed on a physical phone or exercised on a mobile network.

```sh
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease --continue
```

To check the download, save the three files and SHA256SUMS.txt from the [versioned download folder](https://github.com/AnonAmit/StatusDot/tree/downloads/v1.0-preview.1) in the same directory. With Android Build Tools on your path run the following commands.

```sh
sha256sum --check SHA256SUMS.txt
aapt dump badging StatusDot-1.0-preview.1.apk
apksigner verify --verbose --print-certs StatusDot-1.0-preview.1.apk
zipalign -c -P 16 4 StatusDot-1.0-preview.1.apk
unzip -t StatusDot-1.0-preview.1-source.zip
unzip -t StatusDot-1.0-preview.1-ui.zip
```

GitHub also automatically provides its own source archives. Use the named ZIP files above to verify the published checksums. The named source package includes the tagged application with updated documentation links.

## Debug build and Android emulator tests

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest --continue
./gradlew :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --continue
```

Both command sequences succeeded on the final app code. The second includes a test-only Espresso timeout option for the slow software emulator. JVM results were 19 passed across TestCore and TestBoundaries. Lint completed with 0 errors and 21 warnings on the second run. Sixteen were dependency or tool update suggestions, four suggested Kotlin URI extensions, and one concerns the legacy launcher icon. The API 33 resource overrides that icon with a monochrome layer.

The merged manifest and packaged manifest were inspected. The package is `com.anonamit.statusdot` with one launch activity, minimum API 29 and target API 36. Screening and tile services require the corresponding Android binding permissions. Application receivers are non-exported. Backup is disabled. No Internet, microphone, exact alarm, query-all-packages, read-SMS or write-call-log permission was present.

The app APK was installed on a fresh no-SIM AOSP x86 API 29 virtual device. Android reported the expected package path. The host lacked hardware virtualization and ran the emulator in software. Boot required recovery from Android system service timeouts. The initial Compose run reached Home and timed out on the Sleeping sheet. The Room concurrency and reopen test passed on that run. The test harness then used longer Espresso timeouts without changing any app deadline.

The rerun finished in 390.36 seconds with `OK (2 tests)`. The Compose journey opened the Sleeping editor, chose tomorrow, started the session, verified a 900-second extension, ended it early and visited Schedule and History. It ran the no-send simulator and confirmed automation was still disabled and the live quota table was empty. The Room test raced eight tasks against one remaining reservation, closed and reopened the database, then verified a single charge and rejection of a duplicate. A database reopen exercises persistence without simulating a system process kill.

[Six screenshots](screenshots/README.md) show the actual debug app during this run. The emulator had no SIM. No permissions were granted, roles changed or external messages sent.

Reproduce the no-send device tests on a dedicated emulator with no personal data, starting from a fresh installation. Never run them against an actively configured phone.

```sh
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r -e capture true -e slowEmulator true com.anonamit.statusdot.test/androidx.test.runner.AndroidJUnitRunner
```

Optional captures use Android UI automation on the test device. They are stored in the debug app's private cache. The UI test uses automation off. The simulator has no path to SmsManager. The Room test has its own disposable database.

## Physical checks outstanding

Working role selection, restricted grants, permission revocation, real call-response latency, Doze and OEM behavior, dual-SIM routing, reliable call log timing, network submission, per-part results and actual SMS receipt require a consenting physical-device test. No carrier calls or messages were made during this build. Follow [DEVICE_TESTS.md](DEVICE_TESTS.md) before relying on automation.
