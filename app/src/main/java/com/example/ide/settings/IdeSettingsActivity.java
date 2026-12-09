package com.example.ide.settings;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.R;
import com.example.ide.DroidForgeApp;
import com.example.ide.project.FileUtils;
import com.example.ide.project.ProjectManager;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Advanced IDE Settings:
 * Theme (Dark/Light/System), Editor Font Size & Family, Syntax Color Presets & Overrides,
 * Auto-Save, Tab Size, Word Wrap, Line Numbers, Java Build Target, Language, and Workspace Backup/Restore.
 */
public class IdeSettingsActivity extends AppCompatActivity {

    private IdePreferences prefs;
    private ActivityResultLauncher<String> backupLauncher;
    private ActivityResultLauncher<String[]> restoreLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ide_settings);

        View root = findViewById(R.id.settingsRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        prefs = IdePreferences.getInstance(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbarSettings);
        toolbar.setNavigationOnClickListener(v -> finish());

        backupLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/zip"),
                uri -> {
                    if (uri != null) {
                        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                            if (out != null) {
                                FileUtils.zipDirectory(new ProjectManager(this).getProjectsRoot(), out);
                                Toast.makeText(this, "Workspace backup exported!", Toast.LENGTH_SHORT).show();
                            }
                        } catch (Exception e) {
                            Toast.makeText(this, "Backup failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                });

        restoreLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null) {
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            if (in != null) {
                                FileUtils.unzipToDirectory(in, new ProjectManager(this).getProjectsRoot());
                                Toast.makeText(this, "Workspace backup restored!", Toast.LENGTH_SHORT).show();
                            }
                        } catch (Exception e) {
                            Toast.makeText(this, "Restore failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                });

        Spinner spTheme = findViewById(R.id.spSettingsTheme);
        spTheme.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Follow System", "Dark IDE", "Light Studio"}));
        spTheme.setSelection(prefs.getThemeMode());

        Spinner spSyntax = findViewById(R.id.spSettingsSyntax);
        spSyntax.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Darcula Dark", "Studio Light", "Cyber Slate", "Emerald Night"}));
        spSyntax.setSelection(prefs.getSyntaxTheme());

        Spinner spFont = findViewById(R.id.spSettingsFontFamily);
        String[] fonts = {IdePreferences.FONT_JETBRAINS_MONO, IdePreferences.FONT_MONOSPACE,
                IdePreferences.FONT_SANS, IdePreferences.FONT_SERIF};
        spFont.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"JetBrains Mono", "System Monospace", "Sans Serif", "Serif"}));
        for (int i = 0; i < fonts.length; i++) {
            if (fonts[i].equals(prefs.getEditorFontFamily())) spFont.setSelection(i);
        }

        Spinner spJavaTarget = findViewById(R.id.spSettingsJavaTarget);
        spJavaTarget.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Java 8 (1.8)", "Java 7 (1.7)"}));
        spJavaTarget.setSelection("1.7".equals(prefs.getJavaSourceTarget()) ? 1 : 0);

        Spinner spLang = findViewById(R.id.spSettingsLanguage);
        String[] langs = {"en", "es", "fr", "ar", "hi", "id"};
        spLang.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"English", "Español", "Français", "العربية", "हिन्दी", "Bahasa Indonesia"}));
        for (int i = 0; i < langs.length; i++) {
            if (langs[i].equals(prefs.getLanguageCode())) spLang.setSelection(i);
        }

        TextView tvFontSize = findViewById(R.id.tvSettingsFontSize);
        Slider sliderFontSize = findViewById(R.id.sliderFontSize);
        sliderFontSize.setValue(prefs.getEditorFontSizeSp());
        tvFontSize.setText("Editor Font Size: " + prefs.getEditorFontSizeSp() + " sp");
        sliderFontSize.addOnChangeListener((slider, value, fromUser) ->
                tvFontSize.setText("Editor Font Size: " + (int) value + " sp"));

        SwitchMaterial swAutoSave = findViewById(R.id.swAutoSave);
        SwitchMaterial swLineNums = findViewById(R.id.swLineNumbers);
        SwitchMaterial swAutoBrackets = findViewById(R.id.swAutoBrackets);
        SwitchMaterial swWordWrap = findViewById(R.id.swWordWrap);
        SwitchMaterial swVerboseLogs = findViewById(R.id.swVerboseLogs);

        swAutoSave.setChecked(prefs.isAutoSaveEnabled());
        swLineNums.setChecked(prefs.isShowLineNumbers());
        swAutoBrackets.setChecked(prefs.isAutoCloseBrackets());
        swWordWrap.setChecked(prefs.isWordWrap());
        swVerboseLogs.setChecked(prefs.isVerboseBuildLogs());

        File rootDir = new ProjectManager(this).getProjectsRoot();
        ((TextView) findViewById(R.id.tvStoragePath)).setText(
                "Storage: " + rootDir.getAbsolutePath() + "\nUsed: "
                        + FileUtils.formatBytes(FileUtils.directorySize(rootDir)));

        findViewById(R.id.btnCustomizeSyntaxColors).setOnClickListener(v -> showSyntaxColorDialog());
        findViewById(R.id.btnBackupWorkspace).setOnClickListener(v ->
                backupLauncher.launch("droidforge_workspace_backup.zip"));
        findViewById(R.id.btnRestoreWorkspace).setOnClickListener(v ->
                restoreLauncher.launch(new String[]{"application/zip", "application/octet-stream"}));

        findViewById(R.id.btnSaveSettings).setOnClickListener(v -> {
            int newTheme = spTheme.getSelectedItemPosition();
            prefs.setThemeMode(newTheme);
            prefs.setSyntaxTheme(spSyntax.getSelectedItemPosition());
            prefs.setEditorFontFamily(fonts[spFont.getSelectedItemPosition()]);
            prefs.setJavaSourceTarget(spJavaTarget.getSelectedItemPosition() == 1 ? "1.7" : "1.8");
            prefs.setLanguageCode(langs[spLang.getSelectedItemPosition()]);
            prefs.setEditorFontSizeSp((int) sliderFontSize.getValue());
            prefs.setAutoSaveEnabled(swAutoSave.isChecked());
            prefs.setShowLineNumbers(swLineNums.isChecked());
            prefs.setAutoCloseBrackets(swAutoBrackets.isChecked());
            prefs.setWordWrap(swWordWrap.isChecked());
            prefs.setVerboseBuildLogs(swVerboseLogs.isChecked());

            DroidForgeApp.applyThemeMode(newTheme);
            Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show();
            finish();
        });
    }

    private void showSyntaxColorDialog() {
        String[] opts = {"Default Preset", "Electric Cyan Keywords", "Emerald Strings", "Reset Custom Colors"};
        new MaterialAlertDialogBuilder(this)
                .setTitle("Syntax Color Customization")
                .setItems(opts, (d, which) -> {
                    switch (which) {
                        case 0: prefs.resetCustomSyntaxColors(); break;
                        case 1: prefs.setCustomKeywordColor(0xFF38BDF8); break;
                        case 2: prefs.setCustomStringColor(0xFF34D399); break;
                        case 3: prefs.resetCustomSyntaxColors(); break;
                    }
                    Toast.makeText(this, "Syntax color preference updated", Toast.LENGTH_SHORT).show();
                })
                .show();
    }
}
