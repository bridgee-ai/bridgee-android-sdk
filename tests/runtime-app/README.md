# Native Android app runtime

This minimal debug app consumes the actual SDK project and uses its public API, native HTTP serializer/parser, Android SQLite, file locking, no-backup storage and Play referrer failure/timeout fallback. It is a test app, not part of the SDK AAR or Maven sources.

The app-only URLStreamHandlerFactory intercepts HTTP and HTTPS. It never forwards requests; only the fixed synthetic tenant, exact match URL, POST, consent=true and a stable UUIDv4 are accepted. First request returns 404, later requests return fixed UTMs. Invalid scope fails closed. No SDK test hook or real credential is added. TLS/live matching, real Play referrer delivery and Firebase are outside this proof.

The app asserts dry run, denied consent and native Google do not create identity or use HTTP, unmatched does not deliver analytics, positive UTMs/events/properties are exact and repeated/recreated SDKs preserve the delivery claim. The runner creates a private disposable AVD, waits for boot and a virtual default network, installs this app, then force-stops and relaunches it to verify the same identity and no repeated campaign delivery across process restart. Reports contain fixed stage names and booleans, not credentials or the synthetic UUID. The UUID used for restart verification stays in the app's private fixture file.

Build with Gradle 8.2 / JDK 17: `gradle -p tests/runtime-app :app:assembleDebug --no-daemon`. Run `python3 tests/runtime-app/run-runtime.py --sdk "$ANDROID_HOME" --apk tests/runtime-app/app/build/outputs/apk/debug/app-debug.apk --output tests/runtime-app/runtime-evidence`. The default image is the locally installed API 36 arm64 16KB image; CI explicitly uses API 35 google_apis x86_64. An installed image and emulator are required. The runner never selects an existing AVD/device, never kills the adb server, and removes only its own process/temp AVD.

This does not execute the RN JavaScript bridge, real attribution/charges, registry consumption, restore/reinstall, signed store devices or App Link/DDL navigation. Do not infer those from a passing app contract.
