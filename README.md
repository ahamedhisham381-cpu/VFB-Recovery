# VFB-Recovery

**A toolkit for recovering, repairing, and modernizing legacy Android APKs that only run on outdated hardware or older Android software.**

VFB-Recovery is designed to preserve access to valuable or difficult-to-replace Android apps by diagnosing compatibility problems and producing versions that can run on newer devices. It will focus on practical recovery workflows for APKs affected by obsolete SDKs, removed APIs, unsupported architectures, stale dependencies, and old hardware assumptions.

> Project status: **Early development.** The repository currently establishes the project; implementation, tooling, and usage instructions will be added as the toolkit grows.

## Android app

The repository includes a native Android app that provides an initial recovery and compatibility-testing workflow:

- Select an APK with Android's document picker
- Analyze package name, app label, versions, SDK requirements, permissions, activities, DEX files, assets, and native libraries
- Compare APK SDK and ABI requirements with the current device
- Generate a human-readable compatibility report
- Install the selected APK through Android Package Installer
- Launch the installed app for a manual runtime test
- Share reports with text and file sharing
- Display device model, Android version, API level, architectures, and emulator detection

### Runtime and emulator limits

Android intentionally prevents apps from reading private logs or runtime state belonging to another app. VFB-Recovery therefore provides launch testing and static compatibility analysis; it does not claim to provide unrestricted crash logs or nested emulation. A real-device or emulator/ADB workflow is still required for detailed crash and log review.

### Using the app

1. Install the latest release APK.
2. Allow the app to install unknown applications if Android requests it.
3. Choose **Select & Analyze APK** and select a local APK.
4. Review the generated compatibility report.
5. Choose **Install Selected APK** and complete the system package installer prompt.
6. Choose **Launch Runtime Test**, then observe the app for crashes, freezes, missing features, or hardware failures.
7. Use **Share Report** to save or send the findings.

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

The project may include utilities for:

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

1. Push a tag such as `v1.0.0`, or run the **Build and release APK** workflow manually.
2. The workflow builds a signed release APK.
3. Download the APK and checksum from the generated GitHub release or workflow artifacts.

The workflow generates an ephemeral signing key for each build. This keeps private signing material out of the repository while producing an installable release APK. For a production publishing key, configure GitHub Actions secrets and update `app/build.gradle` to use them.

## License

VFB-Recovery is licensed under the [MIT License](LICENSE).