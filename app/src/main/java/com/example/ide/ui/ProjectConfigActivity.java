package com.example.ide.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.R;
import com.example.ide.model.ProjectConfig;
import com.example.ide.project.ProjectManager;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;

/**
 * Full Project Configuration Editor (V3):
 * Application Name, Project Name, Package Name (with refactor), Version Code/Name,
 * Min SDK, Target SDK, Java Compiler Level, App Theme, App Icon Style, Build Type,
 * and Gradle Dependencies with strict validation.
 */
public class ProjectConfigActivity extends AppCompatActivity {

    public static final String EXTRA_PROJECT_PATH = "project_path";

    private static final String[] JAVA_LEVELS = {"1.8", "1.7"};
    private static final String[] BUILD_TYPES = {"debug", "release"};
    private static final String[] THEME_LABELS = {
            "Material Light DarkActionBar",
            "Material Light",
            "Material Dark",
            "Material Light NoActionBar"
    };
    private static final String[] THEME_VALUES = {
            "@android:style/Theme.Material.Light.DarkActionBar",
            "@android:style/Theme.Material.Light",
            "@android:style/Theme.Material",
            "@android:style/Theme.Material.Light.NoActionBar"
    };
    private static final String[] ICON_LABELS = {
            "Cyber Blue Badge",
            "Emerald Matrix",
            "Amber Forge",
            "Crimson Studio"
    };
    private static final String[] ICON_KEYS = {
            "cyber_blue",
            "emerald_code",
            "amber_forge",
            "crimson_studio"
    };

    private ProjectManager projectManager;
    private ProjectConfig config;
    private String oldPackage;

    private TextInputEditText etProjectName, etAppName, etPackage, etVersionCode, etVersionName, etMinSdk, etTargetSdk;
    private Spinner spJavaLevel, spBuildType, spAppTheme, spAppIcon;
    private ChipGroup chipDeps;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_project_config);

        View root = findViewById(R.id.projectConfigRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        String path = getIntent().getStringExtra(EXTRA_PROJECT_PATH);
        if (path == null) { finish(); return; }

        projectManager = new ProjectManager(this);
        config = projectManager.loadProjectConfig(new File(path));
        if (config == null) { finish(); return; }
        oldPackage = config.getPackageName();

        MaterialToolbar toolbar = findViewById(R.id.toolbarProjectConfig);
        toolbar.setNavigationOnClickListener(v -> finish());

        etProjectName = findViewById(R.id.etCfgProjectName);
        etAppName = findViewById(R.id.etCfgAppName);
        etPackage = findViewById(R.id.etCfgPackage);
        etVersionCode = findViewById(R.id.etCfgVersionCode);
        etVersionName = findViewById(R.id.etCfgVersionName);
        etMinSdk = findViewById(R.id.etCfgMinSdk);
        etTargetSdk = findViewById(R.id.etCfgTargetSdk);
        spJavaLevel = findViewById(R.id.spCfgJavaLevel);
        spBuildType = findViewById(R.id.spCfgBuildType);
        spAppTheme = findViewById(R.id.spCfgAppTheme);
        spAppIcon = findViewById(R.id.spCfgAppIcon);
        chipDeps = findViewById(R.id.chipGroupDeps);

        etProjectName.setText(config.getName());
        etAppName.setText(config.getAppName());
        etPackage.setText(config.getPackageName());
        etVersionCode.setText(String.valueOf(config.getVersionCode()));
        etVersionName.setText(config.getVersionName());
        etMinSdk.setText(String.valueOf(config.getMinSdk()));
        etTargetSdk.setText(String.valueOf(config.getTargetSdk()));

        spJavaLevel.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Java 8 (1.8)", "Java 7 (1.7)"}));
        spJavaLevel.setSelection("1.7".equals(config.getJavaLanguageLevel()) ? 1 : 0);

        spBuildType.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Debug", "Release"}));
        spBuildType.setSelection("release".equalsIgnoreCase(config.getBuildType()) ? 1 : 0);

        spAppTheme.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, THEME_LABELS));
        for (int i = 0; i < THEME_VALUES.length; i++) {
            if (THEME_VALUES[i].equals(config.getAppTheme())) {
                spAppTheme.setSelection(i);
                break;
            }
        }

        spAppIcon.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, ICON_LABELS));
        for (int i = 0; i < ICON_KEYS.length; i++) {
            if (ICON_KEYS[i].equals(config.getAppIconStyle())) {
                spAppIcon.setSelection(i);
                break;
            }
        }

        ((TextView) findViewById(R.id.tvCfgPath)).setText("Location: " + config.getProjectPath());

        renderDeps();

        findViewById(R.id.btnAddDependency).setOnClickListener(v -> showAddDependencyDialog());
        findViewById(R.id.btnSaveProjectConfig).setOnClickListener(v -> saveConfig());
    }

    private void renderDeps() {
        chipDeps.removeAllViews();
        for (String dep : config.getDependencies()) {
            Chip c = new Chip(this);
            c.setText(dep);
            c.setCloseIconVisible(true);
            c.setOnCloseIconClickListener(v -> {
                config.getDependencies().remove(dep);
                renderDeps();
            });
            chipDeps.addView(c);
        }
    }

    private void showAddDependencyDialog() {
        EditText et = new EditText(this);
        et.setHint("e.g. libs/custom-helper.jar or group:artifact:1.0");
        new MaterialAlertDialogBuilder(this)
                .setTitle("Add Project Dependency")
                .setView(et)
                .setPositiveButton("Add", (d, w) -> {
                    String dep = et.getText().toString().trim();
                    if (!dep.isEmpty()) {
                        config.getDependencies().add(dep);
                        renderDeps();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void saveConfig() {
        try {
            String projName = String.valueOf(etProjectName.getText()).trim();
            String appName = String.valueOf(etAppName.getText()).trim();
            String pkg = String.valueOf(etPackage.getText()).trim();
            String verName = String.valueOf(etVersionName.getText()).trim();
            int verCode = Integer.parseInt(String.valueOf(etVersionCode.getText()).trim());
            int minSdk = Integer.parseInt(String.valueOf(etMinSdk.getText()).trim());
            int tgtSdk = Integer.parseInt(String.valueOf(etTargetSdk.getText()).trim());

            if (projName.isEmpty() || appName.isEmpty()) {
                Toast.makeText(this, "Project Name and Application Name are required.", Toast.LENGTH_LONG).show();
                return;
            }
            if (!ProjectManager.isValidPackageName(pkg)) {
                Toast.makeText(this, "Invalid Package Name (e.g. com.example.myapp).", Toast.LENGTH_LONG).show();
                return;
            }
            if (verCode < 1 || verName.isEmpty() || minSdk < 14 || tgtSdk < minSdk || tgtSdk > 36) {
                Toast.makeText(this, "Check Version Code (>=1), Version Name, and SDK range (14..36).", Toast.LENGTH_LONG).show();
                return;
            }

            config.setName(projName);
            config.setAppName(appName);
            config.setPackageName(pkg);
            config.setVersionCode(verCode);
            config.setVersionName(verName);
            config.setMinSdk(minSdk);
            config.setTargetSdk(tgtSdk);
            config.setJavaLanguageLevel(JAVA_LEVELS[spJavaLevel.getSelectedItemPosition()]);
            config.setBuildType(BUILD_TYPES[spBuildType.getSelectedItemPosition()]);
            config.setAppTheme(THEME_VALUES[spAppTheme.getSelectedItemPosition()]);
            config.setAppIconStyle(ICON_KEYS[spAppIcon.getSelectedItemPosition()]);

            projectManager.applyConfigurationUpdates(config, oldPackage);
            oldPackage = config.getPackageName();
            Toast.makeText(this, "Project configuration updated!", Toast.LENGTH_SHORT).show();
            finish();
        } catch (Exception e) {
            Toast.makeText(this, "Invalid configuration: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
