# Build 5 browser permission review

Build 5 (1.0.3) uses Android's Internet permission for the built-in browser. This is the only reviewed permission delta from the published build 4 editions. Android grants it to the whole app, not only the Browser activity. The release check verifies declared permissions, that the Browser activity is private and has no deep links or alias, and that the application disallows cleartext with no alternate network-security configuration. It does not prove that every network call in the app is safe, private, or working.

The packaging and upgrade checks reject Internet access by default. For this specific release, use the explicit flag only after reviewing that permission change:

    python3 scripts/package.py --allow-reviewed-browser-network --require-published-signer
    python3 scripts/verify-signed-upgrade.py --allow-reviewed-browser-network standard published-build4-standard.apk dist/anything.apk
    python3 scripts/verify-signed-upgrade.py --allow-reviewed-browser-network sms published-build4-sms.apk dist/anything-with-sms.apk

Verify the signed candidate for both editions against their separate, pinned published artifacts. Preflight verifies package, forward version, the published certificate, exact permissions and their existing Android version limits. It does not install any APK. Before publishing, install each matching candidate over an isolated copy of the respective published edition and confirm that app data survives. A local fallback/debug certificate is never acceptable as an in-place upgrade. The existing anything.apk and anything-with-sms.apk names are unchanged; versioned debug and Play artifacts use the version in app/build.gradle.

GitHub CI explicitly enables only the reviewed build 5 policy and requires the published certificate for its main-branch artifact checks. This verifier change does not publish any release. A later version with Internet permission must update the review explicitly.
