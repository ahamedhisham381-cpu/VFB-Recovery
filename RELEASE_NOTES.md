# VFB-Recovery v1.0.0

## Summary

VFB-Recovery v1.0.0 is the initial Android release of a legacy APK analysis and compatibility-testing utility.

## Included

- Select and analyze APK files from device storage
- Read package name, app label, version metadata, SDK requirements, permissions, activities, and DEX counts
- Inspect APK assets and native-library ABIs
- Compare APK SDK and architecture requirements against the current device
- Install selected APKs with the Android Package Installer
- Launch selected apps for manual runtime testing
- Generate and share a text compatibility report
- Report local device model, Android API level, architectures, and emulator status

## Platform limitations

The Android platform restricts one app from reading another app's private crash logs or launching a nested Android emulator. Runtime testing requires the APK to be launched manually on the device, emulator, or test environment. The app clearly reports launch attempts but cannot claim that a crash-free launch proves full compatibility.

## Installation

1. Download `VFB-Recovery-v1.0.0.apk`.
2. Open the APK on a compatible Android device.
3. Allow installation from the browser or file manager if Android requests it.
4. Use "Select & Analyze APK" to choose a local APK for review.

## Verification

The accompanying `.sha256` file contains the SHA-256 checksum for the APK.

## Responsible use

Use VFB-Recovery only with APKs and data that you own or are authorized to analyze and modify. Keep original files and do not bypass licensing, DRM, authentication, or security controls.
