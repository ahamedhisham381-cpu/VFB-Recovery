package com.vfb.recovery;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class BinaryManifestFixtureTest {
    private static final String MANIFEST = "AwAIAPQDAAABABwANAIAAA8AAAAAAAAAAAAAAFgAAAAAAAAAAAAAABQAAAAmAAAATgAAAGgAAACCAAAAkAAAAKQAAADCAAAA5gAA"
            + "AAgBAAAUAQAAagEAAIQBAACYAQAACABtAGEAbgBpAGYAZQBzAHQAAAAHAHAAYQBjAGsAYQBnAGUAAAASAGMAbwBtAC4AZQB4AGEA"
            + "bQBwAGwAZQAuAGwAZQBnAGEAYwB5AAAACwB2AGUAcgBzAGkAbwBuAEMAbwBkAGUAAAALAHYAZQByAHMAaQBvAG4ATgBhAG0AZQAA"
            + "AAUAMQAuADIALgAzAAAACAB1AHMAZQBzAC0AcwBkAGsAAAANAG0AaQBuAFMAZABrAFYAZQByAHMAaQBvAG4AAAAQAHQAYQByAGcA"
            + "ZQB0AFMAZABrAFYAZQByAHMAaQBvAG4AAAAPAHUAcwBlAHMALQBwAGUAcgBtAGkAcwBzAGkAbwBuAAAABABuAGEAbQBlAAAAKQBh"
            + "AG4AZAByAG8AaQBkAC4AcABlAHIAbQBpAHMAcwBpAG8AbgAuAFcAUgBJAFQARQBfAEUAWABUAEUAUgBOAEEATABfAFMAVABPAFIA"
            + "QQBHAEUAAAALAGEAcABwAGwAaQBjAGEAdABpAG8AbgAAAAgAYQBjAHQAaQB2AGkAdAB5AAAAHwBjAG8AbQAuAGUAeABhAG0AcABs"
            + "AGUALgBsAGUAZwBhAGMAeQAuAE0AYQBpAG4AQQBjAHQAaQB2AGkAdAB5AAAAAAACARAAYAAAAP///////////////wAAAAAUABQA"
            + "AwAAAAAAAAD/////AQAAAAIAAAAIAAADAgAAAP////8DAAAA/////wgAABAHAAAA/////wQAAAAFAAAACAAAAwUAAAACARAATAAA"
            + "AP///////////////wYAAAAUABQAAgAAAAAAAAD/////BwAAAP////8IAAAQDgAAAP////8IAAAA/////wgAABATAAAAAwEQABgA"
            + "AAD///////////////8GAAAAAgEQADgAAAD///////////////8JAAAAFAAUAAEAAAAAAAAA/////woAAAALAAAACAAAAwsAAAAD"
            + "ARAAGAAAAP///////////////wkAAAACARAAJAAAAP///////////////wwAAAAUABQAAAAAAAAAAAACARAAOAAAAP//////////"
            + "/////w0AAAAUABQAAQAAAAAAAAD/////CgAAAA4AAAAIAAADDgAAAAMBEAAYAAAA////////////////DQAAAAMBEAAYAAAA////"
            + "////////////DAAAAAMBEAAYAAAA////////////////AAAAAA==";

    private BinaryManifestFixtureTest() {
    }

    public static void main(String[] args) throws Exception {
        byte[] manifestBytes = Base64.getDecoder().decode(MANIFEST);
        BinaryManifest.Element manifest = BinaryManifest.parse(manifestBytes);
        check("com.example.legacy".equals(manifest.get("package")), "package name");
        check("7".equals(manifest.get("versionCode")), "version code");
        check("1.2.3".equals(manifest.get("versionName")), "version name");
        BinaryManifest.Element sdk = manifest.findAll("uses-sdk").get(0);
        check("14".equals(sdk.get("minSdkVersion")), "minimum SDK");
        check("19".equals(sdk.get("targetSdkVersion")), "target SDK");
        check("android.permission.WRITE_EXTERNAL_STORAGE".equals(
                manifest.findAll("uses-permission").get(0).get("name")), "declared permission");
        check("com.example.legacy.MainActivity".equals(
                manifest.findAll("activity").get(0).get("name")), "activity name");

        try {
            BinaryManifest.parse(Arrays.copyOf(manifestBytes, manifestBytes.length - 1));
            throw new AssertionError("Truncated manifest should be rejected");
        } catch (BinaryManifest.ParseException expected) {
            // Malformed input must not be accepted as a partial manifest.
        }

        File apk = File.createTempFile("vfb-fixture", ".apk");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(apk))) {
                put(zip, "AndroidManifest.xml", manifestBytes);
                put(zip, "classes.dex", "dex\n035\u0000".getBytes(StandardCharsets.US_ASCII));
                put(zip, "assets/config.txt", "fixture".getBytes(StandardCharsets.UTF_8));
                put(zip, "res/layout/main.xml", "<view/>".getBytes(StandardCharsets.UTF_8));
                put(zip, "lib/armeabi-v7a/libold.so", new byte[]{1, 2, 3});
                put(zip, "META-INF/CERT.RSA", new byte[]{4, 5, 6});
            }
            ApkAnalyzer.Result result = ApkAnalyzer.analyze(
                    apk, 29, Arrays.asList("arm64-v8a")
            );
            check("com.example.legacy".equals(result.packageName), "APK package");
            check(result.minSdk == 14 && result.targetSdk == 19, "APK SDK values");
            check(result.dexCount == 1, "DEX count");
            check(result.assetCount == 1 && result.resourceCount == 1, "resource counts");
            check(result.abis.contains("armeabi-v7a"), "native ABI");
            check(result.hasV1Signing, "legacy signature detection");
            check(result.count(ApkAnalyzer.Severity.CRITICAL) > 0,
                    "architecture incompatibility finding");
            check(result.count(ApkAnalyzer.Severity.HIGH) > 0, "legacy target SDK finding");
            check(result.toMarkdown("fixture.apk", "Fixture Device", 29)
                    .contains("Compatibility findings"), "shareable report");
        } finally {
            if (!apk.delete()) apk.deleteOnExit();
        }
        System.out.println("Binary manifest and APK analyzer fixture checks passed.");
    }

    private static void put(ZipOutputStream zip, String name, byte[] bytes) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError("Failed fixture check: " + label);
    }
}
