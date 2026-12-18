# VFB-Recovery v1.1.0

## What's new

- Refreshed the Android app with a custom VFB Recovery launcher icon and a redesigned interface.
- Added an in-app Android binary manifest decoder for APK inspection.
- Added actionable compatibility checks for minimum/target SDK, legacy permissions and storage, exported components, native CPU architectures, DEX contents, and signing indicators.
- Added a prioritized findings view with practical next steps.
- Expanded reports with package, archive, permissions, activity, device, and compatibility details; reports can be shared as Markdown.
- Improved installation feedback and the handoff for launching an installed app.
- Added an automated fixture test for binary manifest decoding and APK analysis.
- Added support for a persistent signing key in repository Actions secrets.

## Important upgrade note

The original v1.0.0 workflow used a temporary signing key that was not retained. Android will not install this release as an update over v1.0.0. If v1.0.0 is installed, uninstall it before installing v1.1.0. This release workflow supports a persistent signing key when all four `VFB_RELEASE_*` repository Actions secrets are configured. Without those secrets, it generates a temporary key per build; versions signed by different keys require uninstalling the previous version before upgrading.

## Runtime limitations

Android does not let ordinary apps read another app's private crash logs, and VFB Recovery does not run a nested emulator. This version performs static analysis and launches installed apps for manual testing. Use Android Studio/ADB with a separate device or emulator session for detailed runtime logs.

Static checks are best-effort indicators, not proof that an APK is safe, installable, or fully compatible. Keep an untouched copy of the original and only analyze software you are authorized to use.

## Installation

1. Download `VFB-Recovery-v1.1.0.apk`.
2. If upgrading from v1.0.0, uninstall that version first.
3. Open the APK and allow installation from the file manager or browser if Android asks.
4. Choose **Choose an APK to analyze** to inspect a local package.

The accompanying `.sha256` asset contains the APK checksum.
