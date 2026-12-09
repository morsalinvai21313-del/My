package com.example.ide.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.PopupMenu;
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
import com.example.ide.apk.ApkManagerActivity;
import com.example.ide.manifest.ManifestEditorActivity;
import com.example.ide.model.ProjectConfig;
import com.example.ide.model.ProjectTemplate;
import com.example.ide.project.FileUtils;
import com.example.ide.project.ProjectManager;
import com.example.ide.resources.ResourceManagerActivity;
import com.example.ide.settings.IdePreferences;
import com.example.ide.settings.IdeSettingsActivity;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * DroidForge Studio Dashboard:
 * Entry screen featuring project management, templates, quick studio tools,
 * recent projects, and live workspace statistics.
 */
public class DashboardActivity extends AppCompatActivity {

    private ProjectManager projectManager;
    private IdePreferences prefs;
    private final List<ProjectConfig> projects = new ArrayList<>();
    private ProjectAdapter projectAdapter;
    private ProjectConfig selectedProject;

    private TextView tvStatProjects, tvStatFiles, tvStatApks, tvStatStorage;
    private TextView tvActiveProjectLabel;
    private View emptyStateCard;

    private ProjectConfig pendingExportProject;
    private ActivityResultLauncher<String[]> importZipLauncher;
    private ActivityResultLauncher<String> exportZipLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dashboard);

        View root = findViewById(R.id.dashboardRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        projectManager = new ProjectManager(this);
        prefs = IdePreferences.getInstance(this);

        tvStatProjects = findViewById(R.id.tvStatProjects);
        tvStatFiles = findViewById(R.id.tvStatFiles);
        tvStatApks = findViewById(R.id.tvStatApks);
        tvStatStorage = findViewById(R.id.tvStatStorage);
        tvActiveProjectLabel = findViewById(R.id.tvActiveProjectLabel);
        emptyStateCard = findViewById(R.id.cardEmptyProjects);

        importZipLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null) handleImportZip(uri);
                });

        exportZipLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/zip"),
                uri -> {
                    if (uri != null && pendingExportProject != null) {
                        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                            if (out != null) {
                                projectManager.exportProjectZip(pendingExportProject, out);
                                Toast.makeText(this, "Project exported as ZIP!", Toast.LENGTH_SHORT).show();
                            }
                        } catch (Exception e) {
                            Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                });

        RecyclerView rvProjects = findViewById(R.id.rvRecentProjects);
        rvProjects.setLayoutManager(new LinearLayoutManager(this));
        rvProjects.setNestedScrollingEnabled(false);
        projectAdapter = new ProjectAdapter(projects);
        rvProjects.setAdapter(projectAdapter);

        findViewById(R.id.btnDashNewProject).setOnClickListener(v -> launchNewProjectWizard(ProjectTemplate.EMPTY_ACTIVITY));
        findViewById(R.id.btnDashOpenExisting).setOnClickListener(v ->
                startActivity(new Intent(this, OpenProjectActivity.class)));
        findViewById(R.id.btnDashImportZip).setOnClickListener(v ->
                importZipLauncher.launch(new String[]{"application/zip", "application/octet-stream"}));
        findViewById(R.id.btnDashSettings).setOnClickListener(v ->
                startActivity(new Intent(this, IdeSettingsActivity.class)));

        // Quick Studio Tool tiles
        findViewById(R.id.btnToolJavaEditor).setOnClickListener(v -> launchToolForActive("JAVA"));
        findViewById(R.id.btnToolXmlDesigner).setOnClickListener(v -> launchToolForActive("DESIGNER"));
        findViewById(R.id.btnToolBuildApk).setOnClickListener(v -> launchToolForActive("BUILD"));
        findViewById(R.id.btnToolResources).setOnClickListener(v -> launchToolForActive("RESOURCES"));
        findViewById(R.id.btnToolManifest).setOnClickListener(v -> launchToolForActive("MANIFEST"));
        findViewById(R.id.btnToolProjectCfg).setOnClickListener(v -> launchToolForActive("CONFIG"));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDashboard();
    }

    private void refreshDashboard() {
        projects.clear();
        projects.addAll(projectManager.listProjects());
        projectAdapter.notifyDataSetChanged();

        emptyStateCard.setVisibility(projects.isEmpty() ? View.VISIBLE : View.GONE);

        String lastPath = prefs.getLastOpenedProjectPath();
        selectedProject = null;
        if (lastPath != null) {
            for (ProjectConfig p : projects) {
                if (lastPath.equals(p.getProjectPath())) {
                    selectedProject = p;
                    break;
                }
            }
        }
        if (selectedProject == null && !projects.isEmpty()) {
            selectedProject = projects.get(0);
        }

        tvActiveProjectLabel.setText(selectedProject != null
                ? "Active: " + selectedProject.getName() + " (" + selectedProject.getPackageName() + ")"
                : "Create or import a project to use Studio Tools");

        int totalFiles = 0;
        int totalApks = 0;
        long totalBytes = 0;
        for (ProjectConfig p : projects) {
            ProjectManager.ProjectStats st = projectManager.computeStats(new File(p.getProjectPath()));
            totalFiles += st.javaFiles + st.xmlFiles;
            totalApks += st.builtApks;
            totalBytes += st.totalBytes;
        }
        tvStatProjects.setText(String.valueOf(projects.size()));
        tvStatFiles.setText(String.valueOf(totalFiles));
        tvStatApks.setText(String.valueOf(totalApks));
        tvStatStorage.setText(FileUtils.formatBytes(totalBytes));
    }

    private void launchToolForActive(String tool) {
        if (selectedProject == null) {
            Toast.makeText(this, "Create a project first!", Toast.LENGTH_SHORT).show();
            launchNewProjectWizard(ProjectTemplate.EMPTY_ACTIVITY);
            return;
        }
        switch (tool) {
            case "JAVA":
                openInIde(selectedProject, null, false);
                break;
            case "DESIGNER":
                File layout = new File(selectedProject.getProjectPath(), "app/src/main/res/layout/activity_main.xml");
                openInIde(selectedProject, layout.getAbsolutePath(), true);
                break;
            case "BUILD":
                Intent apkIntent = new Intent(this, ApkManagerActivity.class);
                apkIntent.putExtra(ApkManagerActivity.EXTRA_PROJECT_PATH, selectedProject.getProjectPath());
                startActivity(apkIntent);
                break;
            case "RESOURCES":
                Intent resIntent = new Intent(this, ResourceManagerActivity.class);
                resIntent.putExtra(ResourceManagerActivity.EXTRA_PROJECT_PATH, selectedProject.getProjectPath());
                startActivity(resIntent);
                break;
            case "MANIFEST":
                Intent manIntent = new Intent(this, ManifestEditorActivity.class);
                manIntent.putExtra(ManifestEditorActivity.EXTRA_PROJECT_PATH, selectedProject.getProjectPath());
                startActivity(manIntent);
                break;
            case "CONFIG":
                Intent cfgIntent = new Intent(this, ProjectConfigActivity.class);
                cfgIntent.putExtra(ProjectConfigActivity.EXTRA_PROJECT_PATH, selectedProject.getProjectPath());
                startActivity(cfgIntent);
                break;
        }
    }

    private void openInIde(ProjectConfig project, String openFilePath, boolean openDesignerMode) {
        projectManager.markProjectOpened(project);
        prefs.setLastOpenedProjectPath(project.getProjectPath());
        Intent i = new Intent(this, IdeWorkspaceActivity.class);
        i.putExtra(IdeWorkspaceActivity.EXTRA_PROJECT_PATH, project.getProjectPath());
        if (openFilePath != null) i.putExtra(IdeWorkspaceActivity.EXTRA_OPEN_FILE_PATH, openFilePath);
        if (openDesignerMode) i.putExtra(IdeWorkspaceActivity.EXTRA_OPEN_DESIGNER, true);
        startActivity(i);
    }

    private void launchNewProjectWizard(ProjectTemplate preselected) {
        Intent intent = new Intent(this, NewProjectWizardActivity.class);
        if (preselected != null) {
            intent.putExtra(NewProjectWizardActivity.EXTRA_PRESELECTED_TEMPLATE, preselected.id);
        }
        startActivity(intent);
    }

    private void handleImportZip(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in != null) {
                ProjectConfig cfg = projectManager.importProjectZip(in, "ImportedApp");
                Toast.makeText(this, "Imported " + cfg.getName(), Toast.LENGTH_SHORT).show();
                refreshDashboard();
                openInIde(cfg, null, false);
            }
        } catch (Exception e) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Import Failed")
                    .setMessage("Could not import ZIP project:\n\n" + e.getMessage())
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    private class ProjectAdapter extends RecyclerView.Adapter<ProjectAdapter.ProjVH> {
        private final List<ProjectConfig> list;

        ProjectAdapter(List<ProjectConfig> list) { this.list = list; }

        @NonNull
        @Override
        public ProjVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_project_card, parent, false);
            return new ProjVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ProjVH holder, int position) {
            ProjectConfig p = list.get(position);
            holder.tvName.setText(p.getName());
            holder.tvPkg.setText(p.getPackageName() + " • SDK " + p.getMinSdk() + "-" + p.getTargetSdk());
            String date = new SimpleDateFormat("MMM d, HH:mm", Locale.US).format(new Date(p.getLastOpenedAt()));
            ProjectManager.ProjectStats st = projectManager.computeStats(new File(p.getProjectPath()));
            holder.tvMeta.setText(st.javaFiles + " Java • " + st.xmlFiles + " XML • " + date);

            holder.itemView.setOnClickListener(v -> openInIde(p, null, false));
            holder.btnMore.setOnClickListener(v -> showProjectMenu(v, p));
        }

        @Override
        public int getItemCount() { return list.size(); }

        class ProjVH extends RecyclerView.ViewHolder {
            final TextView tvName, tvPkg, tvMeta;
            final ImageButton btnMore;

            ProjVH(@NonNull View itemView) {
                super(itemView);
                tvName = itemView.findViewById(R.id.tvProjName);
                tvPkg = itemView.findViewById(R.id.tvProjPackage);
                tvMeta = itemView.findViewById(R.id.tvProjMeta);
                btnMore = itemView.findViewById(R.id.btnProjMore);
            }
        }
    }

    private void showProjectMenu(View anchor, ProjectConfig p) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Open in IDE");
        menu.getMenu().add(0, 2, 1, "Project Configuration");
        menu.getMenu().add(0, 3, 2, "Rename Project");
        menu.getMenu().add(0, 4, 3, "Duplicate Project");
        menu.getMenu().add(0, 5, 4, "Export Project ZIP");
        menu.getMenu().add(0, 6, 5, "Delete Project");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: openInIde(p, null, false); break;
                case 2:
                    Intent i = new Intent(this, ProjectConfigActivity.class);
                    i.putExtra(ProjectConfigActivity.EXTRA_PROJECT_PATH, p.getProjectPath());
                    startActivity(i);
                    break;
                case 3: showRenameDialog(p); break;
                case 4: showDuplicateDialog(p); break;
                case 5:
                    pendingExportProject = p;
                    exportZipLauncher.launch(ProjectManager.sanitizeFolderName(p.getName()) + ".zip");
                    break;
                case 6: confirmDelete(p); break;
            }
            return true;
        });
        menu.show();
    }

    private void showRenameDialog(ProjectConfig p) {
        EditText et = new EditText(this);
        et.setText(p.getName());
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.project_rename)
                .setView(et)
                .setPositiveButton("Rename", (d, w) -> {
                    try {
                        projectManager.renameProject(p, et.getText().toString());
                        refreshDashboard();
                    } catch (Exception e) {
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showDuplicateDialog(ProjectConfig p) {
        EditText et = new EditText(this);
        et.setText(p.getName() + " Copy");
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.project_duplicate)
                .setView(et)
                .setPositiveButton("Duplicate", (d, w) -> {
                    try {
                        projectManager.duplicateProject(p, et.getText().toString());
                        refreshDashboard();
                    } catch (Exception e) {
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDelete(ProjectConfig p) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Delete " + p.getName() + "?")
                .setMessage("This will permanently remove all project files and built APKs.")
                .setPositiveButton("Delete", (d, w) -> {
                    projectManager.deleteProject(p);
                    refreshDashboard();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
