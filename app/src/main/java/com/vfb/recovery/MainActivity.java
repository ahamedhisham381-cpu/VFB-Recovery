package com.vfb.recovery;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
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
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int APK_SELECT_REQUEST = 1001;
    private static final int INSTALL_PERMISSION_REQUEST = 1002;

    private final ExecutorService analyzerExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private TextView analysisStatus;
    private TextView apkSummary;
    private TextView findingSummary;
    private TextView statusText;
    private TextView deviceInfo;
    private LinearLayout findingsList;
    private Button selectApkButton;
    private Button installButton;
    private Button launchButton;
    private Button shareButton;

    private Uri selectedUri;
    private File selectedFile;
    private ApkAnalyzer.Result selectedAnalysis;
    private String reportText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        analysisStatus = findViewById(R.id.analysisStatus);
        apkSummary = findViewById(R.id.apkSummary);
        findingSummary = findViewById(R.id.findingSummary);
        statusText = findViewById(R.id.statusText);
        deviceInfo = findViewById(R.id.deviceInfo);
        findingsList = findViewById(R.id.findingsList);
        selectApkButton = findViewById(R.id.selectApk);
        installButton = findViewById(R.id.installApk);
        launchButton = findViewById(R.id.launchTest);
        shareButton = findViewById(R.id.shareReport);

        selectApkButton.setOnClickListener(v -> selectApk());
        installButton.setOnClickListener(v -> installSelectedApk());
        launchButton.setOnClickListener(v -> launchRuntimeTest());
        shareButton.setOnClickListener(v -> shareReport());

        installButton.setEnabled(false);
        launchButton.setEnabled(false);
        shareButton.setEnabled(false);
        deviceInfo.setText(buildDeviceReport());
        handleInstallStatus(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleInstallStatus(intent);
    }

    @Override
    protected void onDestroy() {
        analyzerExecutor.shutdownNow();
        super.onDestroy();
    }

    private void selectApk() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/vnd.android.package-archive",
                "application/zip",
                "application/octet-stream"
        });
        startActivityForResult(intent, APK_SELECT_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == APK_SELECT_REQUEST && resultCode == RESULT_OK && data != null) {
            selectedUri = data.getData();
            if (selectedUri == null) {
                showError("The selected file could not be opened.");
                return;
            }
            resetResults();
            setStatus("Reading APK…");
            analyzeSelectedApk(selectedUri);
        } else if (requestCode == INSTALL_PERMISSION_REQUEST) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    || getPackageManager().canRequestPackageInstalls()) {
                installSelectedApk();
            } else {
                setStatus("Allow installs from VFB Recovery in Android settings, then try again.");
            }
        }
    }

    private void analyzeSelectedApk(Uri uri) {
        analyzerExecutor.execute(() -> {
            try {
                File apk = copyUriToCache(uri);
                PackageInfo packageInfo = getPackageManager().getPackageArchiveInfo(
                        apk.getAbsolutePath(),
                        PackageManager.GET_ACTIVITIES | PackageManager.GET_PERMISSIONS
                );
                List<String> deviceAbis = supportedAbis();
                ApkAnalyzer.Result analysis = ApkAnalyzer.analyze(
                        apk, Build.VERSION.SDK_INT, deviceAbis
                );
                ApplicationInfo appInfo = packageInfo == null ? null : packageInfo.applicationInfo;
                CharSequence label = null;
                if (appInfo != null) {
                    appInfo.sourceDir = apk.getAbsolutePath();
                    appInfo.publicSourceDir = apk.getAbsolutePath();
                    label = getPackageManager().getApplicationLabel(appInfo);
                }
                if (analysis.packageName.equals("Unknown")) {
                    if (packageInfo == null) {
                        throw new IOException("The APK manifest does not contain a readable package name.");
                    }
                    analysis.packageName = packageInfo.packageName;
                }
                analysis.applicationLabel = label == null
                        ? analysis.packageName : label.toString();
                if (appInfo != null && analysis.minSdk < 0
                        && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    analysis.minSdk = appInfo.minSdkVersion;
                }
                if (appInfo != null && analysis.targetSdk < 0) {
                    analysis.targetSdk = appInfo.targetSdkVersion;
                }
                if (packageInfo != null && analysis.versionName.equals("Unknown")
                        && packageInfo.versionName != null) {
                    analysis.versionName = packageInfo.versionName;
                }
                if (packageInfo != null) analysis.versionCode = packageVersionCode(packageInfo);

                mainHandler.post(() -> {
                    selectedFile = apk;
                    selectedAnalysis = analysis;
                    renderAnalysis(analysis, apk.getName());
                });
            } catch (Exception error) {
                String message = error.getMessage() == null
                        ? error.getClass().getSimpleName() : error.getMessage();
                mainHandler.post(() -> showError("Could not analyze this APK: " + message));
            }
        });
    }

    private void renderAnalysis(ApkAnalyzer.Result result, String sourceName) {
        reportText = result.toMarkdown(sourceName, Build.MODEL, Build.VERSION.SDK_INT);
        apkSummary.setText(
                result.applicationLabel + "\n"
                        + result.packageName + "\n"
                        + "Version " + result.versionName
                        + "  ·  min API " + (result.minSdk < 0 ? "?" : result.minSdk)
                        + "  ·  target API " + (result.targetSdk < 0 ? "?" : result.targetSdk)
                        + "\n" + formatBytes(selectedFile.length())
                        + "  ·  " + result.dexCount + " DEX"
                        + "  ·  " + (result.abis.isEmpty() ? "No native code" : joinValues(result.abis))
        );

        int critical = result.count(ApkAnalyzer.Severity.CRITICAL);
        int high = result.count(ApkAnalyzer.Severity.HIGH);
        int medium = result.count(ApkAnalyzer.Severity.MEDIUM);
        int low = result.count(ApkAnalyzer.Severity.LOW);
        int info = result.count(ApkAnalyzer.Severity.INFO);
        findingSummary.setText(
                critical + " critical  ·  " + high + " high  ·  "
                        + medium + " medium  ·  " + low + " low  ·  " + info + " info"
        );
        findingSummary.setVisibility(View.VISIBLE);
        renderFindingCards(result);
        statusText.setVisibility(View.GONE);
        analysisStatus.setText(result.overallStatus().toUpperCase(Locale.ROOT));
        if (critical > 0) {
            analysisStatus.setTextColor(Color.rgb(174, 45, 59));
            analysisStatus.setBackground(roundBackground(Color.rgb(255, 232, 234), 24, 0));
        } else if (high > 0 || medium > 0) {
            analysisStatus.setTextColor(Color.rgb(145, 91, 20));
            analysisStatus.setBackground(roundBackground(Color.rgb(255, 244, 224), 24, 0));
        } else {
            analysisStatus.setTextColor(Color.rgb(8, 127, 120));
            analysisStatus.setBackground(roundBackground(Color.rgb(221, 245, 241), 24, 0));
        }
        installButton.setEnabled(true);
        shareButton.setEnabled(true);
        launchButton.setEnabled(true);
        setStatus("Analysis complete. Findings are based on APK metadata, not app execution.");
    }

    private void renderFindingCards(ApkAnalyzer.Result result) {
        findingsList.removeAllViews();
        findingsList.setVisibility(result.findings.isEmpty() ? View.GONE : View.VISIBLE);
        for (ApkAnalyzer.Finding finding : result.findings) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(13), dp(11), dp(13), dp(11));
            card.setBackground(roundBackground(severityBackground(finding.severity), 12, 0));
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            cardParams.topMargin = dp(8);
            card.setLayoutParams(cardParams);

            TextView label = new TextView(this);
            label.setText(finding.severity.name() + "  ·  " + finding.category.toUpperCase(Locale.ROOT));
            label.setTextColor(severityColor(finding.severity));
            label.setTextSize(10);
            label.setLetterSpacing(0.06f);
            label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            card.addView(label);

            TextView title = new TextView(this);
            title.setText(finding.title);
            title.setTextColor(Color.rgb(25, 40, 61));
            title.setTextSize(15);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            );
            titleParams.topMargin = dp(4);
            title.setLayoutParams(titleParams);
            card.addView(title);

            TextView detail = new TextView(this);
            detail.setText(finding.detail + "\n\nNext step: " + finding.fix);
            detail.setTextColor(Color.rgb(82, 98, 119));
            detail.setTextSize(13);
            detail.setLineSpacing(dp(2), 1f);
            LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            );
            detailParams.topMargin = dp(5);
            detail.setLayoutParams(detailParams);
            card.addView(detail);
            findingsList.addView(card);
        }
    }

    private void installSelectedApk() {
        if (selectedFile == null || !selectedFile.exists()) {
            setStatus("Choose and analyze an APK before installing it.");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !getPackageManager().canRequestPackageInstalls()) {
            Intent settings = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())
            );
            startActivityForResult(settings, INSTALL_PERMISSION_REQUEST);
            setStatus("Allow this app to install APKs in Android settings.");
            return;
        }

        try {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL
            );
            int sessionId = installer.createSession(params);
            try (PackageInstaller.Session session = installer.openSession(sessionId);
                 BufferedInputStream input = new BufferedInputStream(
                         new java.io.FileInputStream(selectedFile))) {
                try (OutputStream output = session.openWrite(
                        "vfb_selected.apk", 0, selectedFile.length())) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                    output.flush();
                    session.fsync(output);
                }
                Intent callback = new Intent(this, MainActivity.class);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent pending = PendingIntent.getActivity(this, sessionId, callback, flags);
                session.commit(pending.getIntentSender());
            }
            setStatus("Installation submitted. Complete the Android package installer prompt.");
        } catch (Exception error) {
            setStatus("Installation could not start: " + error.getMessage());
        }
    }

    private void handleInstallStatus(Intent intent) {
        if (intent == null || !intent.hasExtra(PackageInstaller.EXTRA_STATUS)) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        if (status == PackageInstaller.STATUS_SUCCESS) {
            setStatus("APK installed successfully. Choose Launch test to open it.");
        } else {
            setStatus("APK installation failed"
                    + (message == null || message.isEmpty() ? "." : ": " + message));
        }
    }

    private void launchRuntimeTest() {
        if (selectedAnalysis == null) {
            setStatus("Choose and analyze an APK before starting a launch test.");
            return;
        }
        try {
            Intent launchIntent = getPackageManager().getLaunchIntentForPackage(
                    selectedAnalysis.packageName
            );
            if (launchIntent == null) {
                setStatus("No launcher activity is available. Install the APK first, then retry.");
                return;
            }
            startActivity(launchIntent);
            setStatus("App launched. Check its behavior on-device; VFB cannot read another app's private crash logs.");
        } catch (Exception error) {
            setStatus("Launch test could not start: " + error.getMessage());
        }
    }

    private void shareReport() {
        if (reportText.isEmpty()) {
            setStatus("Analyze an APK before sharing a report.");
            return;
        }
        try {
            File reportDir = new File(getCacheDir(), "reports");
            if (!reportDir.exists() && !reportDir.mkdirs()) {
                throw new IOException("Could not create the report folder.");
            }
            File reportFile = new File(reportDir, "vfb-compatibility-report.md");
            try (FileWriter writer = new FileWriter(reportFile, false)) {
                writer.write(reportText);
            }
            Uri uri = FileProvider.getUriForFile(
                    this, getPackageName() + ".fileprovider", reportFile
            );
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/markdown");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.putExtra(Intent.EXTRA_TEXT, reportText);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Share compatibility report"));
        } catch (Exception error) {
            setStatus("Could not share the report: " + error.getMessage());
        }
    }

    private File copyUriToCache(Uri uri) throws IOException {
        File apkFile = new File(getCacheDir(), "selected.apk");
        try (InputStream input = getContentResolver().openInputStream(uri);
             OutputStream output = new FileOutputStream(apkFile)) {
            if (input == null) throw new IOException("Android could not open the selected file.");
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
        return apkFile;
    }

    private String buildDeviceReport() {
        StringBuilder report = new StringBuilder();
        report.append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
        report.append("Android ").append(Build.VERSION.RELEASE)
                .append("  ·  API ").append(Build.VERSION.SDK_INT).append("\n");
        report.append("CPU: ").append(joinValues(supportedAbis()));
        return report.toString();
    }

    private List<String> supportedAbis() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            return new ArrayList<>(Arrays.asList(Build.SUPPORTED_ABIS));
        }
        List<String> abis = new ArrayList<>();
        abis.add(Build.CPU_ABI);
        if (Build.CPU_ABI2 != null && !Build.CPU_ABI2.isEmpty()) abis.add(Build.CPU_ABI2);
        return abis;
    }

    private void resetResults() {
        selectedFile = null;
        selectedAnalysis = null;
        reportText = "";
        apkSummary.setText(R.string.select_apk_hint);
        findingSummary.setVisibility(View.GONE);
        findingsList.removeAllViews();
        findingsList.setVisibility(View.GONE);
        statusText.setVisibility(View.GONE);
        analysisStatus.setText("ANALYZING");
        installButton.setEnabled(false);
        launchButton.setEnabled(false);
        shareButton.setEnabled(false);
    }

    private void showError(String message) {
        analysisStatus.setText("ANALYSIS FAILED");
        apkSummary.setText(message);
        findingSummary.setVisibility(View.GONE);
        findingsList.removeAllViews();
        findingsList.setVisibility(View.GONE);
        statusText.setVisibility(View.GONE);
        installButton.setEnabled(false);
        launchButton.setEnabled(false);
        shareButton.setEnabled(false);
    }

    private void setStatus(String message) {
        statusText.setText(message);
        statusText.setVisibility(View.VISIBLE);
    }

    private long packageVersionCode(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) return info.getLongVersionCode();
        return info.versionCode;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024f);
        return String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f));
    }

    private String joinValues(List<String> values) {
        StringBuilder joined = new StringBuilder();
        for (String value : values) {
            if (joined.length() > 0) joined.append(", ");
            joined.append(value);
        }
        return joined.toString();
    }

    private int severityColor(ApkAnalyzer.Severity severity) {
        switch (severity) {
            case CRITICAL: return Color.rgb(174, 45, 59);
            case HIGH: return Color.rgb(187, 94, 29);
            case MEDIUM: return Color.rgb(145, 105, 18);
            case LOW: return Color.rgb(39, 101, 151);
            default: return Color.rgb(67, 105, 103);
        }
    }

    private int severityBackground(ApkAnalyzer.Severity severity) {
        switch (severity) {
            case CRITICAL: return Color.rgb(255, 240, 241);
            case HIGH: return Color.rgb(255, 245, 234);
            case MEDIUM: return Color.rgb(255, 249, 226);
            case LOW: return Color.rgb(237, 247, 255);
            default: return Color.rgb(239, 248, 246);
        }
    }

    private GradientDrawable roundBackground(int color, int radiusDp, int strokeColor) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) background.setStroke(dp(1), strokeColor);
        return background;
    }
}
