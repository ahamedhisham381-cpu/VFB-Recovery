# VFB-Recovery

**A toolkit for recovering, repairing, and modernizing legacy Android APKs that only run on outdated hardware or older Android software.**

VFB-Recovery is designed to preserve access to valuable or difficult-to-replace Android apps by diagnosing compatibility problems and producing versions that can run on newer devices. It will focus on practical recovery workflows for APKs affected by obsolete SDKs, removed APIs, unsupported architectures, stale dependencies, and old hardware assumptions.

> Project status: **Early development.** The repository currently establishes the project; implementation, tooling, and usage instructions will be added as the toolkit grows.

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

## License

VFB-Recovery is licensed under the [MIT License](LICENSE).