# VFB-Recovery

**A toolkit for recovering, repairing, and modernizing legacy Android APKs that only run on outdated hardware or older Android software.**

VFB-Recovery helps preserve access to valuable or difficult-to-replace Android apps by diagnosing compatibility problems and supporting recovery workflows for APKs affected by obsolete SDKs, removed APIs, unsupported architectures, stale dependencies, and old hardware assumptions.

> Project status: **Early release.** APK inspection, compatibility reporting, installation, and launch testing are available. Automated APK repair and in-app emulation are not yet provided.

## Android app

The repository includes a native Android app with an APK inspection and compatibility-testing workflow:

- Select an APK with Android's document picker
- Decode Android's compiled binary manifest and inspect package metadata, SDK requirements, permissions, activities, DEX files, assets, native libraries, and signing indicators
- Compare APK SDK and ABI requirements with the current device
- Flag compatibility risks such as legacy permission assumptions, storage behavior, architecture mismatch, unsigned packages, and filtered components without an explicit exported setting
- Show actionable findings and suggested next steps
- Generate and share a detailed Markdown report
- Install the selected APK through Android Package Installer
- Launch the installed app for a manual runtime test
- Display device model, Android version, API level, and supported architectures

### Runtime and emulator limits

Android prevents ordinary apps from reading another app's private crash logs. VFB-Recovery provides static APK analysis and a launch handoff; it cannot monitor another app's private runtime state or host a nested Android emulator. For detailed crash logs, use Android Studio/ADB on a connected device or emulator. VFB-Recovery can be installed and used inside a separately launched emulator, but it does not emulate other apps itself.

### Using the app

1. Install the latest release APK.
2. Allow the app to install unknown applications if Android requests it.
3. Choose **Choose an APK to analyze** and select a local APK.
4. Review the generated compatibility report.
5. Choose **Install APK** and complete the system package installer prompt.
6. Choose **Launch test**, then observe the app for crashes, freezes, missing features, or hardware failures.
7. Use **Share full report** to save or send the findings.

Only analyze or install software that you own or are authorized to test.

## What VFB-Recovery aims to help with

- **Recover original APK assets** from damaged, incomplete, or unavailable app packages
- **Inspect legacy apps** for SDK, API, architecture, and dependency compatibility issues
- **Fix obsolete code paths** that prevent an APK from launching or functioning correctly
- **Modernize Android components** without losing the app's original purpose or behavior
- **Improve hardware compatibility** for devices, processors, cameras, sensors, and peripherals
- **Prepare maintainable builds** that can be recompiled and tested on current Android systems
- **Document recovery decisions** so the original app and its replacements remain understandable

## Typical recovery workflow

1. Preserve an original copy of the APK and any related data.
2. Inspect the package, manifest, resources, native libraries, and signing details.
3. Identify compatibility failures and hardware-specific assumptions.
4. Apply targeted repairs or modern replacements.
5. Rebuild the APK and verify its behavior on appropriate test devices.
6. Compare the recovered app against the original to detect unintended changes.

The exact workflow and tooling will depend on the app, source availability, and the type of incompatibility being addressed.

## Planned components

Future versions may add utilities for:

- APK and manifest inspection
- Source and resource extraction
- Dependency and SDK analysis
- Architecture and native-library checks
- Automated compatibility reports
- Patch generation and application
- Rebuilding and signing assistance
- Device and emulator testing helpers

Tools should remain composable, so each step can be used independently or as part of an end-to-end recovery pipeline.

## Safety and responsible use

Only use VFB-Recovery with software and data that you own or have permission to analyze and modify.

- Always keep the original APK and a separate working copy.
- Do not bypass licensing, DRM, authentication, or security controls.
- Retain original licenses and third-party notices.
- Test recovered apps carefully before relying on them.
- Be cautious with apps that handle sensitive data or communicate with external services.

## Contributing

Contributions are welcome. Useful starting points include compatibility analyzers, Android build fixes, legacy API mappings, documentation for recovery workflows, and test APK fixtures that can be shared legally.

Before contributing a fix or utility, include:

- The problem or compatibility gap being addressed
- The Android/API versions and hardware involved
- Steps to reproduce the issue
- The intended behavior of the repair
- Test devices or configurations used for verification

## Building

The Android project uses Java 17 and Gradle. The recommended build route is GitHub Actions:

1. Push a tag such as `v1.1.0`, or run the **Build and release APK** workflow manually.
2. The workflow builds a signed release APK.
3. Download the APK and checksum from the generated GitHub release or workflow artifacts.

For repeatable upgrades, configure a persistent signing key in repository Actions secrets: `VFB_RELEASE_KEYSTORE_BASE64`, `VFB_RELEASE_STORE_PASSWORD`, `VFB_RELEASE_KEY_ALIAS`, and `VFB_RELEASE_KEY_PASSWORD`. The private key should never be committed to the repository. If these secrets are not configured, the workflow creates a temporary signing key for that build; APKs signed with different temporary keys cannot update each other, so the prior app must be uninstalled first.

## License

VFB-Recovery is licensed under the [MIT License](LICENSE).