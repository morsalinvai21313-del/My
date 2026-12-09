package com.example.ide.manifest;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.R;
import com.example.ide.editor.CodeEditorView;
import com.example.ide.model.EditorTab;
import com.example.ide.project.FileUtils;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;

/**
 * Dual-mode AndroidManifest.xml editor: Visual Configuration + Raw XML Source.
 */
public class ManifestEditorActivity extends AppCompatActivity {

    public static final String EXTRA_PROJECT_PATH = "project_path";

    private static final String[] COMMON_PERMISSIONS = {
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.CAMERA",
            "android.permission.VIBRATE",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.BLUETOOTH_CONNECT"
    };

    private File manifestFile;
    private ManifestEditorHelper.ParsedManifest parsed;
    private CodeEditorView xmlEditor;
    private View visualContainer;
    private View rawContainer;

    private TextInputEditText etLabel, etIcon, etTheme;
    private SwitchMaterial swBackup;
    private ChipGroup chipPermissions;
    private LinearLayout llComponents;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_manifest_editor);

        View root = findViewById(R.id.manifestRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        String path = getIntent().getStringExtra(EXTRA_PROJECT_PATH);
        if (path == null) { finish(); return; }
        manifestFile = new File(path, "app/src/main/AndroidManifest.xml");
        if (!manifestFile.exists()) manifestFile = new File(path, "AndroidManifest.xml");

        MaterialToolbar toolbar = findViewById(R.id.toolbarManifest);
        toolbar.setNavigationOnClickListener(v -> finish());

        visualContainer = findViewById(R.id.scrollManifestVisual);
        rawContainer = findViewById(R.id.containerManifestRaw);
        xmlEditor = findViewById(R.id.editorManifestRaw);

        etLabel = findViewById(R.id.etManifestLabel);
        etIcon = findViewById(R.id.etManifestIcon);
        etTheme = findViewById(R.id.etManifestTheme);
        swBackup = findViewById(R.id.swManifestBackup);
        chipPermissions = findViewById(R.id.chipGroupPermissions);
        llComponents = findViewById(R.id.llManifestComponents);

        TabLayout tabs = findViewById(R.id.tabManifestMode);
        tabs.addTab(tabs.newTab().setText(R.string.tab_visual));
        tabs.addTab(tabs.newTab().setText(R.string.tab_raw_xml));
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                if (tab.getPosition() == 0) {
                    syncRawToVisual();
                    visualContainer.setVisibility(View.VISIBLE);
                    rawContainer.setVisibility(View.GONE);
                } else {
                    syncVisualToRaw();
                    visualContainer.setVisibility(View.GONE);
                    rawContainer.setVisibility(View.VISIBLE);
                }
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });

        findViewById(R.id.btnAddPermission).setOnClickListener(v -> showAddPermissionDialog());
        findViewById(R.id.btnAddComponent).setOnClickListener(v -> showAddComponentDialog());
        findViewById(R.id.btnSaveManifest).setOnClickListener(v -> saveManifest());

        loadManifestFromDisk();
    }

    private void loadManifestFromDisk() {
        try {
            String xml = FileUtils.readText(manifestFile);
            xmlEditor.loadContent(xml, EditorTab.FileType.XML_MANIFEST);
            parsed = ManifestEditorHelper.parse(xml);
            renderVisual();
        } catch (Exception e) {
            Toast.makeText(this, "Error reading AndroidManifest.xml: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void renderVisual() {
        if (parsed == null) return;
        etLabel.setText(parsed.appLabel);
        etIcon.setText(parsed.appIcon);
        etTheme.setText(parsed.theme);
        swBackup.setChecked(parsed.allowBackup);

        chipPermissions.removeAllViews();
        for (String perm : parsed.permissions) {
            Chip c = new Chip(this);
            c.setText(perm.replace("android.permission.", ""));
            c.setCloseIconVisible(true);
            c.setOnCloseIconClickListener(v -> {
                parsed.permissions.remove(perm);
                renderVisual();
            });
            chipPermissions.addView(c);
        }

        llComponents.removeAllViews();
        for (int i = 0; i < parsed.components.size(); i++) {
            ManifestEditorHelper.ComponentEntry ce = parsed.components.get(i);
            View row = getLayoutInflater().inflate(R.layout.item_manifest_component, llComponents, false);
            ((TextView) row.findViewById(R.id.tvCompType)).setText(ce.type.toUpperCase());
            ((TextView) row.findViewById(R.id.tvCompName)).setText(ce.name);
            ((TextView) row.findViewById(R.id.tvCompDetails)).setText(
                    "exported=" + ce.exported + (ce.intentAction != null ? " • " + ce.intentAction : ""));
            row.findViewById(R.id.btnCompDelete).setOnClickListener(v -> {
                parsed.components.remove(ce);
                renderVisual();
            });
            llComponents.addView(row);
        }
    }

    private void syncVisualToRaw() {
        if (parsed == null) return;
        try {
            parsed.appLabel = String.valueOf(etLabel.getText()).trim();
            parsed.appIcon = String.valueOf(etIcon.getText()).trim();
            parsed.theme = String.valueOf(etTheme.getText()).trim();
            parsed.allowBackup = swBackup.isChecked();
            String xml = ManifestEditorHelper.serialize(parsed);
            xmlEditor.loadContent(xml, EditorTab.FileType.XML_MANIFEST);
        } catch (Exception e) {
            Toast.makeText(this, "Sync failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void syncRawToVisual() {
        try {
            String raw = xmlEditor.getText() != null ? xmlEditor.getText().toString() : "";
            parsed = ManifestEditorHelper.parse(raw);
            renderVisual();
        } catch (Exception e) {
            Toast.makeText(this, "Invalid XML: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showAddPermissionDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Add Android Permission")
                .setItems(COMMON_PERMISSIONS, (d, which) -> {
                    String p = COMMON_PERMISSIONS[which];
                    if (!parsed.permissions.contains(p)) {
                        parsed.permissions.add(p);
                        renderVisual();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showAddComponentDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 12);
        Spinner spType = new Spinner(this);
        spType.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"activity", "service", "receiver", "provider"}));
        EditText etName = new EditText(this);
        etName.setHint("Class name (e.g. .SecondActivity)");
        EditText etAction = new EditText(this);
        etAction.setHint("Intent filter action (optional)");
        CheckBox cbExported = new CheckBox(this);
        cbExported.setText("android:exported=\"true\"");
        box.addView(spType);
        box.addView(etName);
        box.addView(etAction);
        box.addView(cbExported);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Register Component")
                .setView(box)
                .setPositiveButton("Add", (d, w) -> {
                    String n = etName.getText().toString().trim();
                    if (!n.isEmpty()) {
                        ManifestEditorHelper.ComponentEntry ce = new ManifestEditorHelper.ComponentEntry(
                                spType.getSelectedItem().toString(), n, cbExported.isChecked());
                        ce.intentAction = etAction.getText().toString().trim();
                        if ("provider".equals(ce.type)) {
                            ce.authorities = parsed.packageName + ".provider";
                        }
                        parsed.components.add(ce);
                        renderVisual();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void saveManifest() {
        try {
            if (visualContainer.getVisibility() == View.VISIBLE) {
                syncVisualToRaw();
            }
            String xml = xmlEditor.getText() != null ? xmlEditor.getText().toString() : "";
            FileUtils.writeText(manifestFile, xml);
            Toast.makeText(this, "AndroidManifest.xml saved", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
