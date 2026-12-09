package com.example.ide.apk;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.R;
import com.example.ide.builder.BuildPipeline;
import com.example.ide.builder.KeystoreHelper;
import com.example.ide.model.ApkInfo;
import com.example.ide.model.BuildProgress;
import com.example.ide.model.BuildResult;
import com.example.ide.model.ProjectConfig;
import com.example.ide.project.FileUtils;
import com.example.ide.project.ProjectManager;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * APK Manager & Signing Studio:
 * Executes 9-stage builds with real-time progress, cancellation, retry, clean/rebuild,
 * build log inspection, APK signature verification, and SAF/FileProvider export.
 */
public class ApkManagerActivity extends AppCompatActivity {

    public static final String EXTRA_PROJECT_PATH = "project_path";

    private File projectDir;
    private ProjectConfig projectConfig;
    private final List<ApkInfo> apkList = new ArrayList<>();
    private ApkAdapter adapter;
    private ProgressBar progressBar;
    private TextView tvBuildStatus, tvBuildPercent, tvBuildMetrics;
    private View btnCancelBuild, btnRetryBuild;
    private File pendingExportApk;

    private BuildPipeline.BuildHandle activeBuildHandle;
    private boolean lastWasRelease = false;
    private final StringBuilder lastBuildLogs = new StringBuilder();

    private ActivityResultLauncher<String> exportApkLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_apk_manager);

        View root = findViewById(R.id.apkManagerRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        String path = getIntent().getStringExtra(EXTRA_PROJECT_PATH);
        if (path == null) { finish(); return; }
        projectDir = new File(path);
        projectConfig = new ProjectManager(this).loadProjectConfig(projectDir);

        MaterialToolbar toolbar = findViewById(R.id.toolbarApkManager);
        toolbar.setNavigationOnClickListener(v -> finish());

        progressBar = findViewById(R.id.progressApkBuild);
        tvBuildStatus = findViewById(R.id.tvApkBuildStatus);
        tvBuildPercent = findViewById(R.id.tvApkBuildPercent);
        tvBuildMetrics = findViewById(R.id.tvApkBuildMetrics);
        btnCancelBuild = findViewById(R.id.btnCancelApkBuild);
        btnRetryBuild = findViewById(R.id.btnRetryApkBuild);

        exportApkLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/vnd.android.package-archive"),
                uri -> {
                    if (uri != null && pendingExportApk != null) {
                        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                            if (out != null) {
                                out.write(FileUtils.readBytes(pendingExportApk));
                                Toast.makeText(this, "APK exported!", Toast.LENGTH_SHORT).show();
                            }
                        } catch (Exception e) {
                            Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                });

        RecyclerView rv = findViewById(R.id.rvBuiltApks);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ApkAdapter(apkList);
        rv.setAdapter(adapter);

        findViewById(R.id.btnBuildDebugApk).setOnClickListener(v -> triggerBuild(false, false));
        findViewById(R.id.btnBuildReleaseApk).setOnClickListener(v -> triggerBuild(true, false));
        findViewById(R.id.btnCleanApkBuild).setOnClickListener(v -> triggerClean());
        findViewById(R.id.btnRebuildApk).setOnClickListener(v -> triggerBuild(lastWasRelease, true));
        findViewById(R.id.btnCreateKeystore).setOnClickListener(v -> showCreateKeystoreDialog());
        findViewById(R.id.btnBuildHistory).setOnClickListener(v -> showBuildHistoryDialog());
        findViewById(R.id.btnViewApkBuildLogs).setOnClickListener(v -> showLogsDialog());

        btnCancelBuild.setOnClickListener(v -> {
            if (activeBuildHandle != null) {
                activeBuildHandle.cancel();
                tvBuildStatus.setText("Cancelling build...");
            }
        });
        btnRetryBuild.setOnClickListener(v -> triggerBuild(lastWasRelease, false));

        refreshApks();
    }

    private void refreshApks() {
        apkList.clear();
        File apkOutDir = new File(projectDir, "app/build/outputs/apk");
        scanApks(apkOutDir);
        adapter.notifyDataSetChanged();
        findViewById(R.id.tvNoApks).setVisibility(apkList.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void scanApks(File dir) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) scanApks(f);
            else if (f.getName().endsWith(".apk")) apkList.add(ApkAnalyzer.analyze(this, f));
        }
    }

    private void triggerClean() {
        if (activeBuildHandle != null && !activeBuildHandle.isCancelled()) {
            activeBuildHandle.cancel();
        }
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setProgress(10);
        tvBuildStatus.setText("Cleaning project build cache...");
        new BuildPipeline(this).cleanProjectAsync(projectConfig, new BuildPipeline.BuildCallback() {
            @Override public void onProgress(int percent, String stage) {
                runOnUiThread(() -> {
                    progressBar.setProgress(percent);
                    tvBuildStatus.setText(stage);
                });
            }
            @Override public void onLog(String line, boolean isError) {
                lastBuildLogs.append(line).append('\n');
            }
            @Override public void onComplete(BuildResult result) {
                runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    tvBuildStatus.setText(result.getSummaryMessage());
                    refreshApks();
                });
            }
        });
    }

    private void triggerBuild(boolean release, boolean forceRebuild) {
        if (activeBuildHandle != null && !activeBuildHandle.isCancelled()) {
            activeBuildHandle.cancel();
        }
        lastWasRelease = release;
        lastBuildLogs.setLength(0);
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        tvBuildPercent.setVisibility(View.VISIBLE);
        tvBuildPercent.setText("0%");
        btnCancelBuild.setVisibility(View.VISIBLE);
        btnRetryBuild.setVisibility(View.GONE);
        tvBuildStatus.setText("Starting " + (release ? "Release" : "Debug") + " APK build...");
        tvBuildMetrics.setText("Stage: 1/9  •  Errors: 0  •  Warnings: 0");

        BuildPipeline pipeline = new BuildPipeline(this);
        activeBuildHandle = pipeline.buildApkAsync(projectConfig, release, forceRebuild,
                null, null, null, null, new BuildPipeline.BuildCallback() {
            @Override
            public void onProgress(int percent, String stage) {
                runOnUiThread(() -> {
                    progressBar.setProgress(percent);
                    tvBuildPercent.setText(percent + "%");
                    tvBuildStatus.setText(stage);
                });
            }

            @Override
            public void onStageUpdate(BuildProgress p) {
                runOnUiThread(() -> {
                    progressBar.setProgress(p.percent);
                    tvBuildPercent.setText(p.percent + "%");
                    String filePart = p.currentFile.isEmpty() ? "" : " (" + p.currentFile + ")";
                    tvBuildStatus.setText("[" + p.stageIndex + "/" + BuildProgress.TOTAL_STAGES + "] " + p.stageName + filePart);
                    tvBuildMetrics.setText("Elapsed: " + p.elapsedMs + " ms  •  Errors: " + p.errorCount + "  •  Warnings: " + p.warningCount);
                });
            }

            @Override
            public void onLog(String line, boolean isError) {
                synchronized (lastBuildLogs) {
                    lastBuildLogs.append(line).append('\n');
                }
            }

            @Override
            public void onComplete(BuildResult result) {
                runOnUiThread(() -> {
                    activeBuildHandle = null;
                    progressBar.setVisibility(View.GONE);
                    tvBuildPercent.setVisibility(View.GONE);
                    btnCancelBuild.setVisibility(View.GONE);
                    btnRetryBuild.setVisibility(result.isSuccess() ? View.GONE : View.VISIBLE);
                    tvBuildStatus.setText(result.getSummaryMessage());
                    tvBuildMetrics.setText("Duration: " + result.getDurationMs() + " ms  •  Errors: "
                            + result.getErrorCount() + "  •  Warnings: " + result.getWarningCount()
                            + (result.isVerified() ? "  •  Verified APK" : ""));
                    refreshApks();
                });
            }
        });
    }

    private void showLogsDialog() {
        String txt;
        synchronized (lastBuildLogs) {
            txt = lastBuildLogs.length() > 0 ? lastBuildLogs.toString() : "No build logs recorded in this session.";
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Build Output Logs")
                .setMessage(txt)
                .setPositiveButton("Close", null)
                .show();
    }

    private void showCreateKeystoreDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 12);
        EditText etCn = new EditText(this);
        etCn.setHint("Common Name (CN)");
        etCn.setText(projectConfig != null ? projectConfig.getAppName() : "DroidForge");
        EditText etOrg = new EditText(this);
        etOrg.setHint("Organization (O)");
        etOrg.setText("DroidForge Studio");
        EditText etAlias = new EditText(this);
        etAlias.setHint("Key Alias");
        etAlias.setText("release");
        EditText etPass = new EditText(this);
        etPass.setHint("Password");
        etPass.setText("droidforge");
        box.addView(etCn);
        box.addView(etOrg);
        box.addView(etAlias);
        box.addView(etPass);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Generate Release PKCS12 Keystore")
                .setView(box)
                .setPositiveButton("Generate", (d, w) -> {
                    try {
                        File ks = KeystoreHelper.getDefaultReleaseKeystoreFile(this);
                        String pass = etPass.getText().toString();
                        KeystoreHelper.createSelfSignedPkcs12(
                                ks, pass, etAlias.getText().toString().trim(), pass,
                                etCn.getText().toString().trim(), etOrg.getText().toString().trim(), 3650);
                        Toast.makeText(this, "Release keystore created: " + ks.getName(), Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Keystore error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showBuildHistoryDialog() {
        List<String> history = BuildPipeline.loadBuildHistory(projectDir);
        if (history.isEmpty()) {
            Toast.makeText(this, "No build history recorded yet.", Toast.LENGTH_SHORT).show();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Build History")
                .setItems(history.toArray(new String[0]), null)
                .setPositiveButton("Close", null)
                .show();
    }

    private void showApkDetailsDialog(ApkInfo info) {
        String details = "File: " + info.fileName + "\n"
                + "Size: " + FileUtils.formatBytes(info.fileSizeBytes) + "\n"
                + "Package: " + info.packageName + "\n"
                + "App Name: " + info.appName + "\n"
                + "Version: " + info.versionName + " (code " + info.versionCode + ")\n"
                + "Min SDK: " + info.minSdk + "  |  Target SDK: " + info.targetSdk + "\n"
                + "DEX Files: " + info.dexCount + "\n"
                + "Signed: " + (info.isSigned ? "YES (" + info.signatureScheme + ")" : "NO") + "\n"
                + "Signer: " + (info.signerSubject != null ? info.signerSubject : "N/A") + "\n"
                + "SHA-256: " + (info.sha256Fingerprint != null ? info.sha256Fingerprint : "N/A") + "\n"
                + "Activities: " + info.activities.size() + "\n"
                + "Path: " + info.file.getAbsolutePath();

        new MaterialAlertDialogBuilder(this)
                .setTitle("APK Inspector")
                .setMessage(details)
                .setPositiveButton("Export APK", (d, w) -> {
                    pendingExportApk = info.file;
                    exportApkLauncher.launch(info.fileName);
                })
                .setNeutralButton("Share", (d, w) -> shareApk(info.file))
                .setNegativeButton("Close", null)
                .show();
    }

    private void shareApk(File apkFile) {
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apkFile);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("application/vnd.android.package-archive");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Share Built APK"));
        } catch (Exception e) {
            Toast.makeText(this, "Share failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private class ApkAdapter extends RecyclerView.Adapter<ApkAdapter.ApkVH> {
        private final List<ApkInfo> items;

        ApkAdapter(List<ApkInfo> items) { this.items = items; }

        @NonNull
        @Override
        public ApkVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_apk_card, parent, false);
            return new ApkVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ApkVH holder, int position) {
            ApkInfo info = items.get(position);
            holder.tvTitle.setText(info.fileName);
            holder.tvMeta.setText((info.packageName != null ? info.packageName : "APK")
                    + " • v" + (info.versionName != null ? info.versionName : "1.0")
                    + " • " + FileUtils.formatBytes(info.fileSizeBytes));
            holder.tvSig.setText(info.isSigned
                    ? "Signed (" + info.signatureScheme + ") • Min SDK " + info.minSdk + " / Target " + info.targetSdk
                    : "Unsigned APK");

            holder.btnInspect.setOnClickListener(v -> showApkDetailsDialog(info));
            holder.btnExport.setOnClickListener(v -> {
                pendingExportApk = info.file;
                exportApkLauncher.launch(info.fileName);
            });
            holder.btnDelete.setOnClickListener(v -> {
                info.file.delete();
                refreshApks();
            });
        }

        @Override
        public int getItemCount() { return items.size(); }

        class ApkVH extends RecyclerView.ViewHolder {
            final TextView tvTitle, tvMeta, tvSig;
            final Button btnInspect, btnExport, btnDelete;

            ApkVH(@NonNull View itemView) {
                super(itemView);
                tvTitle = itemView.findViewById(R.id.tvApkTitle);
                tvMeta = itemView.findViewById(R.id.tvApkMeta);
                tvSig = itemView.findViewById(R.id.tvApkSig);
                btnInspect = itemView.findViewById(R.id.btnApkInspect);
                btnExport = itemView.findViewById(R.id.btnApkExport);
                btnDelete = itemView.findViewById(R.id.btnApkDelete);
            }
        }
    }
}
