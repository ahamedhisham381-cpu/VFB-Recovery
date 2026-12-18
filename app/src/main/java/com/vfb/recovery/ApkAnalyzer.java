package com.vfb.recovery;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class ApkAnalyzer {
    private static final Set<String> KNOWN_ABIS = new HashSet<>(Arrays.asList(
            "armeabi", "armeabi-v7a", "arm64-v8a", "x86", "x86_64", "mips", "mips64"
    ));
    private static final Set<String> DANGEROUS_PERMISSIONS = new HashSet<>(Arrays.asList(
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.READ_CONTACTS",
            "android.permission.CALL_PHONE",
            "android.permission.SEND_SMS"
    ));
    private static final Set<String> LEGACY_STORAGE_PERMISSIONS = new HashSet<>(Arrays.asList(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE"
    ));
    private static final int MAX_MANIFEST_BYTES = 16 * 1024 * 1024;
    private static final int EOCD_SIGNATURE = 0x06054b50;
    private static final byte[] APK_SIGNING_MAGIC =
            "APK Sig Block 42".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    enum Severity {
        CRITICAL, HIGH, MEDIUM, LOW, INFO
    }

    static final class Finding {
        final Severity severity;
        final String category;
        final String title;
        final String detail;
        final String fix;

        Finding(Severity severity, String category, String title, String detail, String fix) {
            this.severity = severity;
            this.category = category;
            this.title = title;
            this.detail = detail;
            this.fix = fix;
        }
    }

    static final class Result {
        String packageName = "Unknown";
        String versionName = "Unknown";
        long versionCode;
        int minSdk = -1;
        int targetSdk = -1;
        int maxSdk = -1;
        int dexCount;
        int assetCount;
        int resourceCount;
        int entryCount;
        long uncompressedBytes;
        long compressedBytes;
        boolean hasSigningBlock;
        boolean hasV1Signing;
        String applicationLabel = "Unknown app";
        String manifestError;
        final List<String> permissions = new ArrayList<>();
        final List<String> activities = new ArrayList<>();
        final List<String> abis = new ArrayList<>();
        final List<Finding> findings = new ArrayList<>();

        int count(Severity severity) {
            int count = 0;
            for (Finding finding : findings) if (finding.severity == severity) count++;
            return count;
        }

        String overallStatus() {
            if (count(Severity.CRITICAL) > 0) return "Needs attention";
            if (count(Severity.HIGH) > 0) return "Review recommended";
            if (findings.isEmpty() || count(Severity.MEDIUM) == 0) return "Looks promising";
            return "Review recommended";
        }

        String toMarkdown(String sourceName, String deviceName, int deviceApi) {
            StringBuilder report = new StringBuilder();
            report.append("# VFB Recovery compatibility report\n\n");
            report.append("- **APK:** ").append(sourceName).append("\n");
            report.append("- **App:** ").append(applicationLabel).append("\n");
            report.append("- **Package:** `").append(packageName).append("`\n");
            report.append("- **Version:** ").append(versionName).append(" (")
                    .append(versionCode).append(")\n");
            report.append("- **Generated for:** ").append(deviceName).append(" · API ")
                    .append(deviceApi).append("\n\n");
            report.append("## Package details\n\n");
            report.append("- Minimum SDK: ").append(sdk(minSdk)).append("\n");
            report.append("- Target SDK: ").append(sdk(targetSdk)).append("\n");
            if (maxSdk > 0) report.append("- Maximum SDK: ").append(maxSdk).append("\n");
            report.append("- APK size: ").append(formatBytes(compressedBytes))
                    .append(" compressed / ").append(formatBytes(uncompressedBytes))
                    .append(" unpacked\n");
            report.append("- Archive entries: ").append(entryCount)
                    .append(" · DEX files: ").append(dexCount)
                    .append(" · Assets: ").append(assetCount)
                    .append(" · Resources: ").append(resourceCount).append("\n");
            report.append("- Native ABIs: ").append(abis.isEmpty() ? "None detected" : join(abis))
                    .append("\n");
            report.append("- Signing: ").append(hasSigningBlock ? "APK signing block detected"
                    : hasV1Signing ? "Legacy v1/JAR signature detected" : "No signature files detected")
                    .append("\n\n");

            if (!permissions.isEmpty()) {
                report.append("## Declared permissions\n\n");
                for (String permission : permissions) report.append("- `").append(permission).append("`\n");
                report.append("\n");
            }
            if (!activities.isEmpty()) {
                report.append("## Activities\n\n");
                for (String activity : activities) report.append("- `").append(activity).append("`\n");
                report.append("\n");
            }

            report.append("## Compatibility findings\n\n");
            if (findings.isEmpty()) {
                report.append("No issues were detected by the current static checks. This is not a guarantee of runtime compatibility.\n");
            } else {
                for (Severity severity : Severity.values()) {
                    for (Finding finding : findings) {
                        if (finding.severity != severity) continue;
                        report.append("### ").append(finding.severity.name()).append(" · ")
                                .append(finding.title).append("\n\n")
                                .append(finding.detail).append("\n\n")
                                .append("**Suggested next step:** ").append(finding.fix).append("\n\n");
                    }
                }
            }
            report.append("---\n\n");
            report.append("Static analysis cannot execute the app or inspect its private runtime logs. ")
                    .append("Test the original app in a controlled environment and preserve a backup APK.");
            return report.toString();
        }
    }

    private ApkAnalyzer() {
    }

    static Result analyze(java.io.File apk, int deviceApi, List<String> deviceAbis)
            throws IOException {
        Result result = new Result();
        List<BinaryManifest.Element> components = new ArrayList<>();
        BinaryManifest.Element manifest = null;
        Set<String> abiSet = new HashSet<>();

        try (ZipFile zip = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            byte[] manifestBytes = null;
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                result.entryCount++;
                result.compressedBytes = addSaturated(result.compressedBytes, entry.getCompressedSize());
                result.uncompressedBytes = addSaturated(result.uncompressedBytes, entry.getSize());
                if (name.matches("classes([0-9]+)?\\.dex")) result.dexCount++;
                if (name.startsWith("assets/") && !entry.isDirectory()) result.assetCount++;
                if (name.startsWith("res/") && !entry.isDirectory()) result.resourceCount++;
                if (name.startsWith("lib/") && !entry.isDirectory()) {
                    String[] parts = name.split("/");
                    if (parts.length >= 3 && KNOWN_ABIS.contains(parts[1])) abiSet.add(parts[1]);
                }
                if (name.equals("AndroidManifest.xml")) {
                    if (entry.getSize() > MAX_MANIFEST_BYTES) {
                        throw new IOException("The APK manifest is unexpectedly large.");
                    }
                    try (InputStream input = zip.getInputStream(entry)) {
                        manifestBytes = readBounded(input, MAX_MANIFEST_BYTES);
                    }
                }
                String upperName = name.toUpperCase(Locale.ROOT);
                if (upperName.startsWith("META-INF/")
                        && (upperName.endsWith(".RSA") || upperName.endsWith(".DSA")
                        || upperName.endsWith(".EC"))) {
                    result.hasV1Signing = true;
                }
            }
            if (manifestBytes == null) throw new IOException("No AndroidManifest.xml was found in the selected APK.");
            result.abis.addAll(abiSet);
            Collections.sort(result.abis);
            result.hasSigningBlock = hasApkSigningBlock(apk);
            try {
                manifest = BinaryManifest.parse(manifestBytes);
            } catch (Exception parseError) {
                result.manifestError = parseError.getMessage();
            }

            if (manifest != null) {
                readManifest(result, manifest, components);
            }
        }
        buildFindings(result, manifest, components, deviceApi, deviceAbis);
        result.findings.sort(Comparator.comparingInt(finding -> finding.severity.ordinal()));
        return result;
    }

    private static void readManifest(
            Result result, BinaryManifest.Element manifest,
            List<BinaryManifest.Element> components
    ) {
        result.packageName = valueOr(manifest.get("package"), "Unknown");
        result.versionName = valueOr(manifest.get("versionName"), "Unknown");
        result.versionCode = parseInt(manifest.get("versionCode"), 0);
        for (BinaryManifest.Element sdk : manifest.findAll("uses-sdk")) {
            result.minSdk = parseSdk(sdk.get("minSdkVersion"));
            result.targetSdk = parseSdk(sdk.get("targetSdkVersion"));
            result.maxSdk = parseSdk(sdk.get("maxSdkVersion"));
        }
        for (BinaryManifest.Element permission : manifest.findAll("uses-permission")) {
            String name = permission.get("name");
            if (name != null && !result.permissions.contains(name)) result.permissions.add(name);
        }
        for (BinaryManifest.Element permission : manifest.findAll("uses-permission-sdk-23")) {
            String name = permission.get("name");
            if (name != null && !result.permissions.contains(name)) result.permissions.add(name);
        }
        BinaryManifest.Element application = first(manifest.findAll("application"));
        if (application == null) return;
        for (BinaryManifest.Element activity : application.findAll("activity")) {
            String name = activity.get("name");
            if (name != null) result.activities.add(name);
            components.add(activity);
        }
        for (BinaryManifest.Element alias : application.findAll("activity-alias")) {
            components.add(alias);
        }
        for (BinaryManifest.Element service : application.findAll("service")) components.add(service);
        for (BinaryManifest.Element receiver : application.findAll("receiver")) components.add(receiver);
    }

    private static void buildFindings(
            Result result, BinaryManifest.Element manifest, List<BinaryManifest.Element> components,
            int deviceApi, List<String> deviceAbis
    ) {
        if (result.manifestError != null) {
            add(result, Severity.MEDIUM, "Manifest", "Could not decode the APK manifest",
                    result.manifestError,
                    "Verify the APK is intact and try a fresh copy. Package-manager metadata may still be available.");
        }
        if (result.minSdk < 0) {
            add(result, Severity.MEDIUM, "Manifest", "Minimum Android version is not available",
                    "The manifest does not declare a readable minSdkVersion.",
                    "Confirm the app's supported Android versions from its source or publisher.");
        } else if (result.minSdk > deviceApi) {
            add(result, Severity.CRITICAL, "SDK compatibility",
                    "This device is below the APK's minimum Android version",
                    "The APK requires API " + result.minSdk + ", while this device runs API " + deviceApi + ".",
                    "Use a compatible Android version or locate a build that supports this device's API level.");
        }

        if (result.targetSdk < 0) {
            add(result, Severity.HIGH, "Manifest", "Target Android version is not available",
                    "The APK does not declare a readable targetSdkVersion.",
                    "Inspect the original project or publisher build metadata before attempting changes.");
        } else if (result.targetSdk < 23) {
            add(result, Severity.HIGH, "Platform behavior",
                    "The app predates Android's runtime permission model",
                    "Apps targeting below API 23 can assume permissions are granted at install time, which is not true for modern targets.",
                    "Update permission handling in the app code and test each protected feature on the target Android release.");
        } else if (result.targetSdk < 26) {
            add(result, Severity.MEDIUM, "Platform behavior",
                    "Background execution behavior may differ",
                    "The target SDK predates Android 8 background execution limits.",
                    "Test background services and broadcasts; migrate persistent work to supported background APIs.");
        } else if (result.targetSdk < 29) {
            add(result, Severity.MEDIUM, "Storage",
                    "The app predates scoped storage",
                    "Direct shared-storage file paths may behave differently on current Android versions.",
                    "Test file access and migrate shared files to Storage Access Framework or MediaStore APIs.");
        } else if (result.targetSdk < 31) {
            add(result, Severity.LOW, "Platform behavior",
                    "The app predates newer component and Bluetooth rules",
                    "Newer Android releases changed exported-component and Bluetooth permission behavior.",
                    "Review filtered components and Bluetooth features during runtime testing.");
        }

        if (result.minSdk >= 0 && result.targetSdk >= 0 && result.minSdk > result.targetSdk) {
            add(result, Severity.CRITICAL, "Manifest", "Minimum SDK is higher than target SDK",
                    "minSdkVersion exceeds targetSdkVersion, an inconsistent package configuration.",
                    "Check the original build configuration before rebuilding the APK.");
        }

        for (BinaryManifest.Element component : components) {
            boolean hasIntentFilter = !component.findAll("intent-filter").isEmpty();
            if (hasIntentFilter && component.get("exported") == null
                    && (result.targetSdk < 0 || result.targetSdk >= 31)) {
                add(result, Severity.HIGH, "Manifest",
                        "A filtered component has no explicit exported setting",
                        component.get("name") + " has an intent filter but no readable android:exported value.",
                        "Set android:exported explicitly in the source manifest and rebuild. Binary APKs should not be patched blindly.");
                break;
            }
        }

        if (result.abis.isEmpty()) {
            add(result, Severity.INFO, "Native code", "No native libraries were found",
                    "The APK contains no libraries under lib/. This often means it uses managed Java/Kotlin code.",
                    "No native ABI action is indicated by this scan.");
        } else if (deviceAbis != null && !deviceAbis.isEmpty()
                && Collections.disjoint(result.abis, deviceAbis)) {
            add(result, Severity.CRITICAL, "Hardware compatibility",
                    "The APK's native libraries do not match this device",
                    "APK ABIs: " + join(result.abis) + ". Device ABIs: " + join(deviceAbis) + ".",
                    "Find a build with compatible native libraries or rebuild native code for a supported ABI.");
        } else if (!contains64Bit(result.abis)) {
            add(result, Severity.MEDIUM, "Native code",
                    "No 64-bit native library was found",
                    "The APK includes native code but only 32-bit libraries. Some Android devices do not include a 32-bit compatibility layer.",
                    "Check the device's supported ABIs and obtain or build a 64-bit variant if necessary.");
        }

        Set<String> declared = new HashSet<>(result.permissions);
        Set<String> legacyStorage = new HashSet<>(declared);
        legacyStorage.retainAll(LEGACY_STORAGE_PERMISSIONS);
        boolean legacyStorageRequested = manifest != null
                && "true".equalsIgnoreCase(
                valueOr(first(manifest.findAll("application")) == null ? null
                        : first(manifest.findAll("application")).get("requestLegacyExternalStorage"), "false"));
        if (!legacyStorage.isEmpty() && result.targetSdk >= 29 && !legacyStorageRequested) {
            add(result, Severity.HIGH, "Storage",
                    "Legacy shared-storage permissions may no longer work as expected",
                    "The APK declares " + join(new ArrayList<>(legacyStorage))
                            + " without opting into legacy storage behavior.",
                    "Test file access. Prefer migrating code to the Storage Access Framework or MediaStore.");
        }

        Set<String> dangerous = new HashSet<>(declared);
        dangerous.retainAll(DANGEROUS_PERMISSIONS);
        if (!dangerous.isEmpty() && result.targetSdk >= 23) {
            add(result, Severity.MEDIUM, "Permissions",
                    "Sensitive permissions need runtime handling",
                    "Declared permissions include " + join(new ArrayList<>(dangerous)) + ".",
                    "Verify the app requests permission at runtime and handles denial before using protected features.");
        }

        if (result.dexCount == 0) {
            add(result, Severity.CRITICAL, "Package integrity", "No DEX bytecode was found",
                    "No classes.dex file was found in the archive. The APK may be incomplete or use an unusual packaging scheme.",
                    "Verify the source file and compare it with a known-good APK before rebuilding.");
        }

        if (!result.hasSigningBlock && result.hasV1Signing) {
            add(result, Severity.MEDIUM, "Signing", "Only a legacy v1 signature was detected",
                    "JAR signature files are present, but no APK Signing Block was detected.",
                    "If rebuilding from authorized source, sign the output with current Android signing tools.");
        } else if (!result.hasSigningBlock && !result.hasV1Signing) {
            add(result, Severity.HIGH, "Signing", "No APK signature files were detected",
                    "Neither a v1 signature file nor an APK Signing Block was found.",
                    "The system package installer will reject an unsigned APK. Verify the archive and its origin.");
        }
    }

    private static boolean hasApkSigningBlock(java.io.File apk) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(apk, "r")) {
            long length = file.length();
            int tailLength = (int) Math.min(length, 65_557);
            if (tailLength < 22) return false;
            byte[] tail = new byte[tailLength];
            file.seek(length - tailLength);
            file.readFully(tail);
            for (int i = tail.length - 22; i >= 0; i--) {
                if (littleInt(tail, i) != EOCD_SIGNATURE) continue;
                long centralDirectory = littleUnsignedInt(tail, i + 16);
                long centralAbsolute = length - tailLength + centralDirectory;
                if (centralAbsolute < 24 || centralAbsolute > length) return false;
                byte[] magic = new byte[APK_SIGNING_MAGIC.length];
                file.seek(centralAbsolute - APK_SIGNING_MAGIC.length);
                file.readFully(magic);
                return Arrays.equals(magic, APK_SIGNING_MAGIC);
            }
        }
        return false;
    }

    private static byte[] readBounded(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if ((long) output.size() + count > maxBytes) {
                throw new IOException("The APK manifest exceeds the safe analysis size limit.");
            }
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static long addSaturated(long total, long amount) {
        if (amount <= 0) return total;
        if (Long.MAX_VALUE - total < amount) return Long.MAX_VALUE;
        return total + amount;
    }

    private static int littleInt(byte[] bytes, int offset) {
        return bytes[offset] & 0xff
                | (bytes[offset + 1] & 0xff) << 8
                | (bytes[offset + 2] & 0xff) << 16
                | (bytes[offset + 3] & 0xff) << 24;
    }

    private static long littleUnsignedInt(byte[] bytes, int offset) {
        return littleInt(bytes, offset) & 0xffffffffL;
    }

    private static int parseSdk(String value) {
        if (value == null) return -1;
        try {
            if (value.startsWith("0x")) return (int) Long.parseLong(value.substring(2), 16);
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static long parseInt(String value, long fallback) {
        if (value == null) return fallback;
        try {
            if (value.startsWith("0x")) return Long.parseLong(value.substring(2), 16);
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String sdk(int value) {
        return value < 0 ? "Not declared" : "API " + value;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024f);
        return String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f));
    }

    private static String join(List<String> values) {
        if (values.isEmpty()) return "None";
        StringBuilder joined = new StringBuilder();
        for (String value : values) {
            if (joined.length() > 0) joined.append(", ");
            joined.append(value);
        }
        return joined.toString();
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    private static BinaryManifest.Element first(List<BinaryManifest.Element> values) {
        return values.isEmpty() ? null : values.get(0);
    }

    private static boolean contains64Bit(List<String> abis) {
        return abis.contains("arm64-v8a") || abis.contains("x86_64") || abis.contains("mips64");
    }

    private static void add(
            Result result, Severity severity, String category, String title, String detail, String fix
    ) {
        result.findings.add(new Finding(severity, category, title, detail, fix));
    }
}
