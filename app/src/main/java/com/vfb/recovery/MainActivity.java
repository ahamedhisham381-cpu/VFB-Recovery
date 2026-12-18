package com.vfb.recovery;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;

import androidx.core.content.FileProvider;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class MainActivity extends Activity {
    private static final int APK_INSTALL_REQUEST = 1001;
    private static final int UNKNOWN_INSTALL_REQUEST = 1002;

    private TextView statusText;
    private TextView deviceInfo;
    private Uri selectedUri;
    private File selectedFile;
    private PackageInfo selectedPackage;
    private String reportText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusText = findViewById(R.id.statusText);
        deviceInfo = findViewById(R.id.deviceInfo);
        Button selectApk = findViewById(R.id.selectApk);
        Button installApk = findViewById(R.id.installApk);
        Button launchTest = findViewById(R.id.launchTest);
        Button shareReport = findViewById(R.id.shareReport);

        selectApk.setOnClickListener(v -> selectApk());
        installApk.setOnClickListener(v -> installSelectedApk());
        launchTest.setOnClickListener(v -> launchRuntimeTest());
        shareReport.setOnClickListener(v -> shareReport());

        deviceInfo.setText(buildDeviceReport());
    }

    private void selectApk() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/vnd.android.package-archive");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/vnd.android.package-archive",
                "application/zip",
                "application/octet-stream"
        });
        startActivityForResult(intent, APK_INSTALL_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == APK_INSTALL_REQUEST && resultCode == RESULT_OK && data != null) {
            selectedUri = data.getData();
            if (selectedUri == null) {
                statusText.setText("The selected APK could not be opened.");
                return;
            }
            try {
                getContentResolver().takePersistableUriPermission(
                        selectedUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                );
            } catch (Exception ignored) {
            }
            analyzeSelectedApk();
        } else if (requestCode == UNKNOWN_INSTALL_REQUEST && resultCode == RESULT_OK) {
            installSelectedApk();
        }
    }

    private void analyzeSelectedApk() {
        try {
            selectedFile = copyUriToCache(selectedUri);
            selectedPackage = getPackageManager().getPackageArchiveInfo(
                    selectedFile.getAbsolutePath(),
                    PackageManager.GET_ACTIVITIES
                            | PackageManager.GET_PERMISSIONS
                            | PackageManager.GET_META_DATA
            );
            if (selectedPackage == null || selectedPackage.applicationInfo == null) {
                reportText = "Analysis failed\n\nThe selected file is not a readable Android APK.";
                statusText.setText(reportText);
                return;
            }

            ApplicationInfo appInfo = selectedPackage.applicationInfo;
            appInfo.sourceDir = selectedFile.getAbsolutePath();
            appInfo.publicSourceDir = selectedFile.getAbsolutePath();
            CharSequence label = getPackageManager().getApplicationLabel(appInfo);

            int abiCount = 0;
            Map<String, Integer> counts = new LinkedHashMap<>();
            List<String> nativeLibraries = new ArrayList<>();
            int dexCount = 0;
            int assetCount = 0;
            long zipBytes = 0;

            try (ZipFile zip = new ZipFile(selectedFile)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    zipBytes += entry.getSize() < 0 ? 0 : entry.getSize();
                    if (name.matches("(?i).*\\.dex$")) dexCount++;
                    if (name.startsWith("assets/") && !entry.isDirectory()) assetCount++;
                    if (name.startsWith("lib/") && !entry.isDirectory()) {
                        String[] parts = name.split("/");
                        if (parts.length >= 3) {
                            String abi = parts[1];
                            counts.put(abi, counts.getOrDefault(abi, 0) + 1);
                            nativeLibraries.add(parts[parts.length - 1]);
                        }
                    }
                }
            }

            StringBuilder report = new StringBuilder();
            report.append("VFB Recovery - APK Analysis\n");
            report.append("============================\n\n");
            report.append("App: ").append(label).append("\n");
            report.append("Package: ").append(selectedPackage.packageName).append("\n");
            report.append("Version name: ").append(selectedPackage.versionName == null ? "Unknown" : selectedPackage.versionName).append("\n");
            report.append("Version code: ").append(packageVersionCode(selectedPackage)).append("\n");
            report.append("File size: ").append(formatBytes(selectedFile.length())).append("\n");
            report.append("APK entry data: ").append(formatBytes(zipBytes)).append("\n");
            report.append("DEX files: ").append(dexCount).append("\n");
            report.append("Asset files: ").append(assetCount).append("\n");

            int minSdk = readMinSdk(appInfo);
            int targetSdk = appInfo.targetSdkVersion;
            report.append("Minimum SDK: ").append(minSdk > 0 ? minSdk : "Unknown").append("\n");
            report.append("Target SDK: ").append(targetSdk > 0 ? targetSdk : "Unknown").append("\n");
            report.append("Device API: ").append(Build.VERSION.SDK_INT).append("\n");
            report.append("SDK compatibility: ").append(checkSdkCompatibility(minSdk, targetSdk)).append("\n");

            report.append("\nNative libraries:\n");
            if (counts.isEmpty()) {
                report.append("- None detected (the APK may be managed code only)\n");
            } else {
                for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                    report.append("- ").append(entry.getKey()).append(": ")
                            .append(entry.getValue()).append(" library file(s)\n");
                }
            }

            List<String> deviceAbis = new ArrayList<>();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                Collections.addAll(deviceAbis, Build.SUPPORTED_ABIS);
            } else {
                deviceAbis.add(Build.CPU_ABI);
                if (Build.CPU_ABI2 != null) deviceAbis.add(Build.CPU_ABI2);
            }
            report.append("\nDevice ABI support:\n");
            if (deviceAbis.isEmpty()) {
                report.append("- Unknown\n");
            } else {
                for (String abi : deviceAbis) report.append("- ").append(abi).append("\n");
            }
            report.append("ABI compatibility: ").append(checkAbiCompatibility(counts.keySet(), deviceAbis)).append("\n");

            report.append("\nRequested permissions:\n");
            if (selectedPackage.requestedPermissions == null || selectedPackage.requestedPermissions.length == 0) {
                report.append("- None declared\n");
            } else {
                for (String permission : selectedPackage.requestedPermissions) {
                    report.append("- ").append(permission).append("\n");
                }
            }

            report.append("\nActivities:\n");
            if (selectedPackage.activities == null || selectedPackage.activities.length == 0) {
                report.append("- None declared or metadata unavailable\n");
            } else {
                for (android.content.pm.ActivityInfo activity : selectedPackage.activities) {
                    report.append("- ").append(activity.name).append("\n");
                }
            }

            report.append("\nLegacy compatibility findings:\n");
            report.append(buildCompatibilityFindings(minSdk, targetSdk, counts.keySet(), deviceAbis));
            reportText = report.toString();
            statusText.setText(reportText);
        } catch (Exception error) {
            reportText = "Analysis failed\n\n" + error.getClass().getSimpleName()
                    + ": " + (error.getMessage() == null ? "Unknown error" : error.getMessage());
            statusText.setText(reportText);
        }
    }

    private File copyUriToCache(Uri uri) throws IOException {
        File apkFile = new File(getCacheDir(), "selected.apk");
        try (InputStream input = getContentResolver().openInputStream(uri);
             OutputStream output = new FileOutputStream(apkFile)) {
            if (input == null) throw new IOException("Unable to open the selected APK.");
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
        return apkFile;
    }

    private void installSelectedApk() {
        if (selectedFile == null || !selectedFile.exists()) {
            statusText.setText("Select and analyze an APK before installing it.");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !getPackageManager().canRequestPackageInstalls()) {
            Intent settings = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())
            );
            startActivityForResult(settings, UNKNOWN_INSTALL_REQUEST);
            statusText.setText("Allow installs from this app, then press Install Selected APK again.");
            return;
        }

        try {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            int sessionId = installer.createSession(params);
            try (PackageInstaller.Session session = installer.openSession(sessionId);
                 BufferedInputStream input = new BufferedInputStream(
                         new java.io.FileInputStream(selectedFile))) {
                OutputStream output = session.openWrite("vfb_selected.apk", 0, selectedFile.length());
                try (OutputStream sessionOutput = output) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) sessionOutput.write(buffer, 0, count);
                    sessionOutput.flush();
                    session.fsync(sessionOutput);
                }
                Intent callback = new Intent(this, MainActivity.class);
                int pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    pendingIntentFlags |= PendingIntent.FLAG_MUTABLE;
                }
                PendingIntent pendingIntent = PendingIntent.getActivity(
                        this,
                        sessionId,
                        callback,
                        pendingIntentFlags
                );
                session.commit(pendingIntent.getIntentSender());
            }
            statusText.setText("Package installation request submitted. Complete the system install prompt.");
        } catch (Exception error) {
            statusText.setText("Installation failed: " + error.getMessage());
        }
    }

    private void launchRuntimeTest() {
        if (selectedPackage == null) {
            statusText.setText("Select and analyze an APK before running a launch test.");
            return;
        }
        try {
            Intent launchIntent = getPackageManager().getLaunchIntentForPackage(selectedPackage.packageName);
            if (launchIntent == null) {
                statusText.setText("Launch test: no launcher activity was found for "
                        + selectedPackage.packageName + ". Install the APK first.");
                return;
            }
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launchIntent);
            statusText.setText("Runtime launch test started for " + selectedPackage.packageName
                    + ". Watch the device for crashes, freezes, or missing features.");
        } catch (Exception error) {
            statusText.setText("Runtime launch test failed: " + error.getMessage());
        }
    }

    private void shareReport() {
        if (reportText.isEmpty()) {
            statusText.setText("Run an APK analysis before sharing a report.");
            return;
        }
        try {
            File reportDir = new File(getCacheDir(), "reports");
            if (!reportDir.exists() && !reportDir.mkdirs()) {
                throw new IOException("Could not create report directory.");
            }
            File reportFile = new File(reportDir, "vfb-apk-report.txt");
            try (FileWriter writer = new FileWriter(reportFile, false)) {
                writer.write(reportText);
            }
            Uri uri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    reportFile
            );
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.putExtra(Intent.EXTRA_TEXT, reportText);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Share APK report"));
        } catch (Exception error) {
            statusText.setText("Could not share report: " + error.getMessage());
        }
    }

    private String buildDeviceReport() {
        StringBuilder report = new StringBuilder();
        report.append("Model: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
        report.append("Android: ").append(Build.VERSION.RELEASE).append("\n");
        report.append("API level: ").append(Build.VERSION.SDK_INT).append("\n");
        report.append("Architectures:\n");
        List<String> abis = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            Collections.addAll(abis, Build.SUPPORTED_ABIS);
        } else {
            abis.add(Build.CPU_ABI);
            if (Build.CPU_ABI2 != null) abis.add(Build.CPU_ABI2);
        }
        if (abis.isEmpty()) {
            report.append("- Unknown");
        } else {
            for (String abi : abis) report.append("- ").append(abi).append("\n");
        }
        report.append("Emulator: ").append(isLikelyEmulator() ? "Possible" : "No").append("\n");
        return report.toString();
    }

    private boolean isLikelyEmulator() {
        String fingerprint = Build.FINGERPRINT == null ? "" : Build.FINGERPRINT.toLowerCase(Locale.ROOT);
        String model = Build.MODEL == null ? "" : Build.MODEL.toLowerCase(Locale.ROOT);
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(Locale.ROOT);
        String product = Build.PRODUCT == null ? "" : Build.PRODUCT.toLowerCase(Locale.ROOT);
        return fingerprint.contains("generic")
                || fingerprint.contains("unknown")
                || model.contains("google_sdk")
                || model.contains("emulator")
                || model.contains("android sdk built for")
                || manufacturer.contains("genymotion")
                || product.contains("sdk");
    }

    private long packageVersionCode(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return info.getLongVersionCode();
        }
        return info.versionCode;
    }

    private int readMinSdk(ApplicationInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return info.minSdkVersion;
        }
        return 0;
    }

    private String checkSdkCompatibility(int minSdk, int targetSdk) {
        if (minSdk <= 0) return "Minimum SDK unavailable";
        if (minSdk > Build.VERSION.SDK_INT) return "INCOMPATIBLE: APK requires API " + minSdk;
        if (targetSdk > 0 && targetSdk < Build.VERSION.SDK_INT) {
            return "Likely compatible with possible legacy behavior changes";
        }
        return "Compatible based on SDK metadata";
    }

    private String checkAbiCompatibility(java.util.Set<String> apkAbis, List<String> deviceAbis) {
        if (apkAbis.isEmpty()) return "No native libraries detected";
        for (String deviceAbi : deviceAbis) {
            if (apkAbis.contains(deviceAbi)) return "Compatible native ABI detected";
        }
        return "INCOMPATIBLE: no native ABI matches this device";
    }

    private String buildCompatibilityFindings(
            int minSdk,
            int targetSdk,
            java.util.Set<String> apkAbis,
            List<String> deviceAbis
    ) {
        StringBuilder findings = new StringBuilder();
        if (minSdk > Build.VERSION.SDK_INT) {
            findings.append("- Minimum SDK exceeds this device API level.\n");
        } else if (minSdk > 0) {
            findings.append("- Minimum SDK is not above this device API level.\n");
        }
        if (targetSdk > 0 && targetSdk < Build.VERSION.SDK_INT) {
            findings.append("- The target SDK is older than the device. Test removed APIs and background behavior.\n");
        }
        if (!apkAbis.isEmpty() && Collections.disjoint(apkAbis, deviceAbis)) {
            findings.append("- Native libraries do not match the device architecture.\n");
        }
        if (findings.length() == 0) {
            findings.append("- No obvious static SDK or architecture incompatibility detected.\n");
        }
        findings.append("- Runtime behavior still requires a real launch test and crash-log review.\n");
        return findings.toString();
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " bytes";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024f);
        if (bytes < 1024 * 1024 * 1024) {
            return String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f));
        }
        return String.format(Locale.US, "%.1f GB", bytes / (1024f * 1024f * 1024f));
    }
}
