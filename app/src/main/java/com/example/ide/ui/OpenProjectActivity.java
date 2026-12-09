package com.example.ide.ui;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.R;
import com.example.ide.model.ProjectConfig;
import com.example.ide.project.FileUtils;
import com.example.ide.project.ProjectManager;
import com.example.ide.settings.IdePreferences;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Real Open Project Browser (V3):
 * - Interactive folder browser starting at DroidForge workspace (with Up navigation)
 * - Direct SAF device folder picker (OpenDocumentTree) with safe copy + structure validation
 * - Direct ZIP import with structural validation & clear error reporting
 */
public class OpenProjectActivity extends AppCompatActivity {

    private ProjectManager projectManager;
    private File currentDir;
    private final List<File> entries = new ArrayList<>();
    private FolderAdapter adapter;

    private TextView tvCurrentPath;
    private TextView tvValidityStatus;

    private ActivityResultLauncher<Uri> safTreeLauncher;
    private ActivityResultLauncher<String[]> importZipLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_open_project);

        View root = findViewById(R.id.openProjectRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        projectManager = new ProjectManager(this);
        currentDir = projectManager.getProjectsRoot();

        MaterialToolbar toolbar = findViewById(R.id.toolbarOpenProject);
        toolbar.setNavigationOnClickListener(v -> finish());

        tvCurrentPath = findViewById(R.id.tvCurrentBrowserPath);
        tvValidityStatus = findViewById(R.id.tvFolderValidityStatus);

        safTreeLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocumentTree(),
                uri -> {
                    if (uri != null) handleSafTreeSelection(uri);
                });

        importZipLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null) handleImportZip(uri);
                });

        RecyclerView rv = findViewById(R.id.rvFolderBrowser);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new FolderAdapter();
        rv.setAdapter(adapter);

        findViewById(R.id.btnOpenPickSafDir).setOnClickListener(v -> safTreeLauncher.launch(null));
        findViewById(R.id.btnOpenImportZip).setOnClickListener(v ->
                importZipLauncher.launch(new String[]{"application/zip", "application/octet-stream"}));
        findViewById(R.id.btnFolderUp).setOnClickListener(v -> navigateUp());
        findViewById(R.id.btnOpenCurrentFolder).setOnClickListener(v -> tryOpenDirectory(currentDir, false));

        loadDirectory(currentDir);
    }

    private void navigateUp() {
        File parent = currentDir.getParentFile();
        if (parent != null && parent.canRead()) {
            loadDirectory(parent);
        } else {
            Toast.makeText(this, "Already at highest readable directory", Toast.LENGTH_SHORT).show();
        }
    }

    private void loadDirectory(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return;
        currentDir = dir;
        tvCurrentPath.setText(dir.getAbsolutePath());

        String validationErr = ProjectManager.validateAndroidProjectDirectory(dir);
        if (validationErr == null) {
            tvValidityStatus.setText("Valid Android project detected — tap 'Open This'");
            tvValidityStatus.setTextColor(getColor(R.color.ide_secondary));
        } else {
            tvValidityStatus.setText("Select a project folder or tap a subfolder to browse");
            tvValidityStatus.setTextColor(getColor(R.color.ide_text_secondary));
        }

        entries.clear();
        File[] children = dir.listFiles();
        if (children != null) {
            Arrays.sort(children, (a, b) -> {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            });
            for (File f : children) {
                if (f.isDirectory() && !f.getName().startsWith(".")) {
                    entries.add(f);
                }
            }
        }
        adapter.notifyDataSetChanged();
    }

    private void tryOpenDirectory(File dir, boolean copyToWorkspace) {
        try {
            ProjectConfig cfg = projectManager.openExistingDirectory(dir, copyToWorkspace);
            openProjectInIde(cfg);
        } catch (Exception e) {
            showInvalidProjectError(dir.getName(), e.getMessage());
        }
    }

    private void openProjectInIde(ProjectConfig cfg) {
        projectManager.markProjectOpened(cfg);
        IdePreferences.getInstance(this).setLastOpenedProjectPath(cfg.getProjectPath());
        Intent i = new Intent(this, IdeWorkspaceActivity.class);
        i.putExtra(IdeWorkspaceActivity.EXTRA_PROJECT_PATH, cfg.getProjectPath());
        startActivity(i);
        finish();
    }

    private void handleImportZip(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in != null) {
                ProjectConfig cfg = projectManager.importProjectZip(in, "ImportedProject");
                Toast.makeText(this, "Imported " + cfg.getName(), Toast.LENGTH_SHORT).show();
                openProjectInIde(cfg);
            }
        } catch (Exception e) {
            showInvalidProjectError("ZIP Archive", e.getMessage());
        }
    }

    private void handleSafTreeSelection(Uri treeUri) {
        File staging = new File(getCacheDir(), "saf_import_" + System.currentTimeMillis());
        try {
            String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
            copyDocumentTreeRecursive(treeUri, rootDocId, staging);
            ProjectConfig cfg = projectManager.openExistingDirectory(staging, true);
            FileUtils.deleteRecursive(staging);
            Toast.makeText(this, "Opened project: " + cfg.getName(), Toast.LENGTH_SHORT).show();
            openProjectInIde(cfg);
        } catch (Exception e) {
            FileUtils.deleteRecursive(staging);
            showInvalidProjectError("Selected Folder", e.getMessage());
        }
    }

    private void copyDocumentTreeRecursive(Uri treeUri, String parentDocId, File destDir) throws IOException {
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw new IOException("Cannot create staging directory " + destDir.getName());
        }
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        String[] proj = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
        };
        try (Cursor c = getContentResolver().query(childrenUri, proj, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String docId = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (name == null || name.equals("build") || name.equals(".gradle")) continue;

                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    copyDocumentTreeRecursive(treeUri, docId, new File(destDir, name));
                } else {
                    Uri fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                    try (InputStream in = getContentResolver().openInputStream(fileUri);
                         FileOutputStream out = new FileOutputStream(new File(destDir, name))) {
                        if (in != null) FileUtils.copyStream(in, out);
                    }
                }
            }
        }
    }

    private void showInvalidProjectError(String targetName, String message) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Cannot Open " + targetName)
                .setMessage(message + "\n\nAn Android project must contain AndroidManifest.xml and Java source files (.java).")
                .setPositiveButton("OK", null)
                .show();
    }

    private class FolderAdapter extends RecyclerView.Adapter<FolderAdapter.FolderVH> {

        @NonNull
        @Override
        public FolderVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_folder_entry, parent, false);
            return new FolderVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull FolderVH holder, int position) {
            File dir = entries.get(position);
            boolean isValidAndroid = ProjectManager.validateAndroidProjectDirectory(dir) == null;
            holder.tvName.setText(dir.getName());

            if (isValidAndroid) {
                ProjectConfig cfg = projectManager.loadProjectConfig(dir);
                holder.ivIcon.setImageResource(R.drawable.ic_android_apk);
                holder.ivIcon.setColorFilter(getColor(R.color.ide_secondary));
                holder.tvMeta.setText(cfg != null
                        ? cfg.getPackageName() + " • Valid Android Project"
                        : "Valid Android Project");
                holder.btnOpen.setVisibility(View.VISIBLE);
                holder.btnOpen.setOnClickListener(v -> tryOpenDirectory(dir, false));
            } else {
                holder.ivIcon.setImageResource(R.drawable.ic_folder);
                holder.ivIcon.setColorFilter(getColor(R.color.ide_warning));
                holder.tvMeta.setText("Folder • Tap to browse contents");
                holder.btnOpen.setVisibility(View.GONE);
            }

            holder.itemView.setOnClickListener(v -> {
                if (isValidAndroid) {
                    tryOpenDirectory(dir, false);
                } else {
                    loadDirectory(dir);
                }
            });
            holder.itemView.setOnLongClickListener(v -> {
                loadDirectory(dir);
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return entries.size();
        }

        class FolderVH extends RecyclerView.ViewHolder {
            final ImageView ivIcon;
            final TextView tvName, tvMeta;
            final Button btnOpen;

            FolderVH(@NonNull View itemView) {
                super(itemView);
                ivIcon = itemView.findViewById(R.id.ivFolderEntryIcon);
                tvName = itemView.findViewById(R.id.tvFolderEntryName);
                tvMeta = itemView.findViewById(R.id.tvFolderEntryMeta);
                btnOpen = itemView.findViewById(R.id.btnSelectProjectFolder);
            }
        }
    }
}
