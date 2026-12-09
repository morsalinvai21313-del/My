package com.example.ide.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.R;
import com.example.ide.model.ProjectConfig;
import com.example.ide.model.ProjectTemplate;
import com.example.ide.project.ProjectManager;
import com.example.ide.settings.IdePreferences;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;

/**
 * Multi-step New Project Wizard (V3):
 * Step 1: Project Template Selection (8 templates)
 * Step 2: Project Information & Strict Validation
 * Step 3: Project Options (Java Level, SDK, Theme, Icon, Launcher, Basic Resources)
 * Step 4: Review Blueprint & Create Project -> Opens IDE Workspace
 */
public class NewProjectWizardActivity extends AppCompatActivity {

    public static final String EXTRA_PRESELECTED_TEMPLATE = "preselected_template";

    private ProjectManager projectManager;
    private int currentStep = 1;
    private ProjectTemplate selectedTemplate = ProjectTemplate.EMPTY_ACTIVITY;

    private TextView tvStepLabel, tvErrorBanner, tvReviewSummary;
    private ProgressBar progressStep;
    private View stepTemplates, stepInfo, stepOptions, stepReview;
    private Button btnBack, btnNext;

    private TextInputEditText etAppName, etProjectName, etPackageName, etSaveLocation;
    private TextInputEditText etVersionName, etVersionCode, etMinSdk, etTargetSdk;
    private Spinner spJavaLevel, spSdkVersion, spAppTheme, spAppIcon;
    private SwitchMaterial swGenLauncher, swGenResources;

    private boolean userEditedSaveLocation = false;
    private boolean userEditedPackage = false;

    private static final String[] JAVA_LEVELS = {"1.8", "1.7"};
    private static final int[] SDK_VERSIONS = {36, 35, 34, 33};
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_new_project_wizard);

        View root = findViewById(R.id.wizardRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        projectManager = new ProjectManager(this);

        String pre = getIntent().getStringExtra(EXTRA_PRESELECTED_TEMPLATE);
        if (pre != null) selectedTemplate = ProjectTemplate.fromId(pre);

        MaterialToolbar toolbar = findViewById(R.id.toolbarWizard);
        toolbar.setNavigationOnClickListener(v -> finish());

        tvStepLabel = findViewById(R.id.tvWizardStepLabel);
        tvErrorBanner = findViewById(R.id.tvWizardError);
        tvReviewSummary = findViewById(R.id.tvWizardReviewSummary);
        progressStep = findViewById(R.id.progressWizardStep);
        btnBack = findViewById(R.id.btnWizardBack);
        btnNext = findViewById(R.id.btnWizardNext);

        stepTemplates = findViewById(R.id.rvWizardTemplates);
        stepInfo = findViewById(R.id.stepWizardInfo);
        stepOptions = findViewById(R.id.stepWizardOptions);
        stepReview = findViewById(R.id.stepWizardReview);

        initTemplateList((RecyclerView) stepTemplates);
        initInfoStep();
        initOptionsStep();

        btnBack.setOnClickListener(v -> {
            tvErrorBanner.setVisibility(View.GONE);
            if (currentStep <= 1) finish();
            else {
                currentStep--;
                updateStepUi();
            }
        });

        btnNext.setOnClickListener(v -> {
            if (currentStep == 2 && !validateStep2()) return;
            if (currentStep < 4) {
                currentStep++;
                if (currentStep == 4) populateReviewSummary();
                updateStepUi();
            } else {
                createProjectNow();
            }
        });

        updateStepUi();
    }

    private void initTemplateList(RecyclerView rv) {
        rv.setLayoutManager(new LinearLayoutManager(this));
        ProjectTemplate[] templates = ProjectTemplate.values();
        TemplateAdapter adapter = new TemplateAdapter(templates);
        rv.setAdapter(adapter);
    }

    private void initInfoStep() {
        etAppName = findViewById(R.id.etWizardAppName);
        etProjectName = findViewById(R.id.etWizardProjectName);
        etPackageName = findViewById(R.id.etWizardPackageName);
        etSaveLocation = findViewById(R.id.etWizardSaveLocation);
        etVersionName = findViewById(R.id.etWizardVersionName);
        etVersionCode = findViewById(R.id.etWizardVersionCode);
        etMinSdk = findViewById(R.id.etWizardMinSdk);
        etTargetSdk = findViewById(R.id.etWizardTargetSdk);

        String defaultProj = "MyAndroidApp";
        etAppName.setText("My Android App");
        etProjectName.setText(defaultProj);
        etPackageName.setText("com.droidforge.myandroidapp");
        etSaveLocation.setText(new File(projectManager.getProjectsRoot(), defaultProj).getAbsolutePath());
        etVersionName.setText("1.0.0");
        etVersionCode.setText("1");
        etMinSdk.setText("24");
        etTargetSdk.setText("34");

        etProjectName.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String clean = ProjectManager.sanitizeFolderName(s.toString());
                if (!userEditedSaveLocation) {
                    etSaveLocation.setText(new File(projectManager.getProjectsRoot(), clean).getAbsolutePath());
                }
                if (!userEditedPackage) {
                    String slug = clean.toLowerCase().replaceAll("[^a-z0-9]", "");
                    if (slug.isEmpty()) slug = "myapp";
                    if (Character.isDigit(slug.charAt(0))) slug = "app" + slug;
                    etPackageName.setText("com.droidforge." + slug);
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        etPackageName.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) userEditedPackage = true;
        });
        etSaveLocation.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) userEditedSaveLocation = true;
        });
    }

    private void initOptionsStep() {
        spJavaLevel = findViewById(R.id.spWizardJavaLevel);
        spSdkVersion = findViewById(R.id.spWizardSdkVersion);
        spAppTheme = findViewById(R.id.spWizardAppTheme);
        spAppIcon = findViewById(R.id.spWizardAppIcon);
        swGenLauncher = findViewById(R.id.swWizardGenLauncher);
        swGenResources = findViewById(R.id.swWizardGenResources);

        spJavaLevel.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Java 8 (1.8) — Recommended", "Java 7 (1.7)"}));
        spSdkVersion.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"API 36 (Android 16)", "API 35 (Android 15)", "API 34 (Android 14)", "API 33 (Android 13)"}));
        spAppTheme.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, THEME_LABELS));
        spAppIcon.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, ICON_LABELS));
    }

    private boolean validateStep2() {
        tvErrorBanner.setVisibility(View.GONE);
        String appName = textOf(etAppName);
        String projName = textOf(etProjectName);
        String pkg = textOf(etPackageName);
        String loc = textOf(etSaveLocation);
        String verName = textOf(etVersionName);

        int verCode, minSdk, targetSdk;
        try {
            verCode = Integer.parseInt(textOf(etVersionCode));
        } catch (NumberFormatException e) {
            showValidationError("Version Code must be a valid integer.");
            return false;
        }
        try {
            minSdk = Integer.parseInt(textOf(etMinSdk));
            targetSdk = Integer.parseInt(textOf(etTargetSdk));
        } catch (NumberFormatException e) {
            showValidationError("Minimum SDK and Target SDK must be valid API integers.");
            return false;
        }

        File targetDir = loc.isEmpty() ? null : new File(loc);
        String err = ProjectManager.validateProjectInputs(appName, projName, pkg,
                targetDir, minSdk, targetSdk, verCode, verName);
        if (err != null) {
            showValidationError(err);
            return false;
        }
        return true;
    }

    private void showValidationError(String msg) {
        tvErrorBanner.setText(msg);
        tvErrorBanner.setVisibility(View.VISIBLE);
    }

    private void populateReviewSummary() {
        String javaLvl = JAVA_LEVELS[spJavaLevel.getSelectedItemPosition()];
        int compileSdk = SDK_VERSIONS[spSdkVersion.getSelectedItemPosition()];
        String themeLabel = THEME_LABELS[spAppTheme.getSelectedItemPosition()];
        String iconLabel = ICON_LABELS[spAppIcon.getSelectedItemPosition()];

        String summary = "Template: " + selectedTemplate.title + "\n"
                + "Application Name: " + textOf(etAppName) + "\n"
                + "Project Name: " + textOf(etProjectName) + "\n"
                + "Package Name: " + textOf(etPackageName) + "\n"
                + "Save Location: " + textOf(etSaveLocation) + "\n"
                + "Version: " + textOf(etVersionName) + " (code " + textOf(etVersionCode) + ")\n"
                + "SDK Range: minSdk " + textOf(etMinSdk) + " • targetSdk " + textOf(etTargetSdk)
                + " • compileSdk " + compileSdk + "\n"
                + "Java Compiler Level: " + javaLvl + " (ECJ 3.12.3)\n"
                + "App Theme: " + themeLabel + "\n"
                + "App Icon: " + iconLabel + "\n"
                + "Launcher Activity: " + (swGenLauncher.isChecked() ? "Yes" : "No") + "\n"
                + "Basic Resources: " + (swGenResources.isChecked() ? "Yes" : "Minimal strings.xml only");
        tvReviewSummary.setText(summary);
    }

    private void updateStepUi() {
        stepTemplates.setVisibility(currentStep == 1 ? View.VISIBLE : View.GONE);
        stepInfo.setVisibility(currentStep == 2 ? View.VISIBLE : View.GONE);
        stepOptions.setVisibility(currentStep == 3 ? View.VISIBLE : View.GONE);
        stepReview.setVisibility(currentStep == 4 ? View.VISIBLE : View.GONE);

        progressStep.setProgress(currentStep);
        String[] titles = {
                "",
                "Step 1 of 4 • Choose Project Template",
                "Step 2 of 4 • Project Information & SDKs",
                "Step 3 of 4 • Compiler, Theme & Resources",
                "Step 4 of 4 • Confirm & Generate Project"
        };
        tvStepLabel.setText(titles[currentStep]);
        btnBack.setText(currentStep == 1 ? "Cancel" : "Back");
        btnNext.setText(currentStep == 4 ? "Create Project" : "Next");
    }

    private void createProjectNow() {
        if (!validateStep2()) {
            currentStep = 2;
            updateStepUi();
            return;
        }
        try {
            ProjectConfig cfg = new ProjectConfig();
            cfg.setAppName(textOf(etAppName));
            cfg.setName(textOf(etProjectName));
            cfg.setPackageName(textOf(etPackageName));
            cfg.setVersionName(textOf(etVersionName));
            cfg.setVersionCode(Integer.parseInt(textOf(etVersionCode)));
            cfg.setMinSdk(Integer.parseInt(textOf(etMinSdk)));
            cfg.setTargetSdk(Integer.parseInt(textOf(etTargetSdk)));
            cfg.setCompileSdk(SDK_VERSIONS[spSdkVersion.getSelectedItemPosition()]);
            cfg.setJavaLanguageLevel(JAVA_LEVELS[spJavaLevel.getSelectedItemPosition()]);
            cfg.setAppTheme(THEME_VALUES[spAppTheme.getSelectedItemPosition()]);
            cfg.setAppIconStyle(ICON_KEYS[spAppIcon.getSelectedItemPosition()]);
            cfg.setGenerateLauncherActivity(swGenLauncher.isChecked());
            cfg.setGenerateBasicResources(swGenResources.isChecked());

            File targetDir = new File(textOf(etSaveLocation));
            ProjectConfig created = projectManager.createProject(cfg, selectedTemplate, targetDir);
            projectManager.markProjectOpened(created);
            IdePreferences.getInstance(this).setLastOpenedProjectPath(created.getProjectPath());

            Intent intent = new Intent(this, IdeWorkspaceActivity.class);
            intent.putExtra(IdeWorkspaceActivity.EXTRA_PROJECT_PATH, created.getProjectPath());
            startActivity(intent);
            finish();
        } catch (Exception e) {
            Toast.makeText(this, "Project creation failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String textOf(TextInputEditText et) {
        return et.getText() != null ? et.getText().toString().trim() : "";
    }

    private class TemplateAdapter extends RecyclerView.Adapter<TemplateAdapter.TplVH> {
        private final ProjectTemplate[] items;

        TemplateAdapter(ProjectTemplate[] items) {
            this.items = items;
        }

        @NonNull
        @Override
        public TplVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_wizard_template, parent, false);
            return new TplVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull TplVH holder, int position) {
            ProjectTemplate tpl = items[position];
            boolean selected = tpl == selectedTemplate;
            holder.tvTitle.setText(tpl.title);
            holder.tvDesc.setText(tpl.description);
            holder.tvBadge.setVisibility(selected ? View.VISIBLE : View.GONE);
            holder.card.setStrokeColor(getColor(selected ? R.color.ide_primary : R.color.ide_outline));
            holder.card.setStrokeWidth(selected ? 4 : 2);

            holder.card.setOnClickListener(v -> {
                selectedTemplate = tpl;
                notifyDataSetChanged();
            });
        }

        @Override
        public int getItemCount() {
            return items.length;
        }

        class TplVH extends RecyclerView.ViewHolder {
            final MaterialCardView card;
            final TextView tvTitle, tvDesc, tvBadge;

            TplVH(@NonNull View itemView) {
                super(itemView);
                card = itemView.findViewById(R.id.cardWizardTemplate);
                tvTitle = itemView.findViewById(R.id.tvTemplateTitle);
                tvDesc = itemView.findViewById(R.id.tvTemplateDesc);
                tvBadge = itemView.findViewById(R.id.tvTemplateSelectedBadge);
            }
        }
    }
}
