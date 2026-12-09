package com.example.ide.resources;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.R;
import com.example.ide.model.ResourceItem;
import com.example.ide.project.FileUtils;
import com.example.ide.ui.IdeWorkspaceActivity;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Full Android Resource Manager supporting Drawables (PNG/JPG/WebP/GIF/XML),
 * Colors, Strings, Dimensions, Styles, Themes, Animations, Fonts, Menus, and Layouts.
 */
public class ResourceManagerActivity extends AppCompatActivity {

    public static final String EXTRA_PROJECT_PATH = "project_path";

    private File projectDir;
    private ResourceManager resourceManager;
    private ResourceItem.Category currentCategory = ResourceItem.Category.DRAWABLE;
    private final List<ResourceItem> currentItems = new ArrayList<>();
    private ResourceAdapter adapter;

    private ActivityResultLauncher<PickVisualMediaRequest> photoPickerLauncher;
    private ActivityResultLauncher<String[]> documentImportLauncher;
    private ActivityResultLauncher<String[]> replaceResourceLauncher;
    private ResourceItem pendingReplaceItem;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_resource_manager);

        View root = findViewById(R.id.resourceRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        String path = getIntent().getStringExtra(EXTRA_PROJECT_PATH);
        if (path == null) { finish(); return; }
        projectDir = new File(path);
        resourceManager = new ResourceManager(projectDir);

        MaterialToolbar toolbar = findViewById(R.id.toolbarResources);
        toolbar.setNavigationOnClickListener(v -> finish());

        photoPickerLauncher = registerForActivityResult(
                new ActivityResultContracts.PickVisualMedia(),
                uri -> {
                    if (uri != null) importUriIntoCategory(uri, ResourceItem.Category.DRAWABLE);
                });

        documentImportLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null) importUriIntoCategory(uri, currentCategory);
                });

        replaceResourceLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null && pendingReplaceItem != null) {
                        replaceFileResourceWithUri(pendingReplaceItem, uri);
                        pendingReplaceItem = null;
                    }
                });

        RecyclerView rv = findViewById(R.id.rvResources);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ResourceAdapter(currentItems, new ResourceAdapter.Listener() {
            @Override
            public void onItemClick(ResourceItem item) {
                handleItemClick(item);
            }

            @Override
            public void onReplaceClick(ResourceItem item) {
                handleReplaceResource(item);
            }

            @Override
            public void onRenameClick(ResourceItem item) {
                showRenameDialog(item);
            }

            @Override
            public void onDeleteClick(ResourceItem item) {
                confirmDelete(item);
            }
        });
        rv.setAdapter(adapter);

        setupCategoryChips();

        Button btnImportImg = findViewById(R.id.btnImportImage);
        Button btnImportFile = findViewById(R.id.btnImportFile);
        FloatingActionButton fabAdd = findViewById(R.id.fabAddResource);

        btnImportImg.setOnClickListener(v ->
                photoPickerLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build()));

        btnImportFile.setOnClickListener(v ->
                documentImportLauncher.launch(new String[]{"*/*"}));

        fabAdd.setOnClickListener(v -> showAddResourceDialog());

        loadCategory(ResourceItem.Category.DRAWABLE);
    }

    private void setupCategoryChips() {
        ChipGroup group = findViewById(R.id.chipGroupResCategories);
        for (ResourceItem.Category cat : ResourceItem.Category.values()) {
            Chip chip = new Chip(this);
            chip.setText(cat.name());
            chip.setCheckable(true);
            chip.setChecked(cat == currentCategory);
            chip.setOnClickListener(v -> loadCategory(cat));
            group.addView(chip);
        }
    }

    private void loadCategory(ResourceItem.Category cat) {
        currentCategory = cat;
        currentItems.clear();
        currentItems.addAll(resourceManager.listByCategory(cat));
        adapter.notifyDataSetChanged();
        findViewById(R.id.tvEmptyResources).setVisibility(currentItems.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void importUriIntoCategory(Uri uri, ResourceItem.Category targetCat) {
        try {
            String name = queryDisplayName(uri);
            String clean = name.toLowerCase().replaceAll("[^a-z0-9_.]", "_");
            File dir = resourceManager.getCategoryDir(targetCat);
            if (!dir.exists()) dir.mkdirs();
            File dest = new File(dir, clean);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(dest)) {
                if (in != null) FileUtils.copyStream(in, out);
            }
            Toast.makeText(this, "Imported " + clean, Toast.LENGTH_SHORT).show();
            loadCategory(currentCategory);
        } catch (Exception e) {
            Toast.makeText(this, "Import failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) {}
        return "resource_" + System.currentTimeMillis() + ".png";
    }

    private void handleReplaceResource(ResourceItem item) {
        if (item.isValueEntry) {
            showEditValueDialog(item.name, item.valuePreview);
            return;
        }
        pendingReplaceItem = item;
        String mime = (item.category == ResourceItem.Category.DRAWABLE && !item.name.endsWith(".xml"))
                ? "image/*"
                : "*/*";
        replaceResourceLauncher.launch(new String[]{mime});
    }

    private void replaceFileResourceWithUri(ResourceItem item, Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(item.file, false)) {
            if (in != null) {
                FileUtils.copyStream(in, out);
                Toast.makeText(this, "Replaced " + item.name, Toast.LENGTH_SHORT).show();
                loadCategory(currentCategory);
            }
        } catch (Exception e) {
            Toast.makeText(this, "Replace failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void handleItemClick(ResourceItem item) {
        if (item.isValueEntry) {
            showEditValueDialog(item.name, item.valuePreview);
        } else if (item.category == ResourceItem.Category.FONT) {
            try {
                TextView tv = new TextView(this);
                tv.setPadding(48, 48, 48, 48);
                tv.setTextSize(20);
                tv.setText("The quick brown fox jumps over the lazy dog.\n0123456789 {} ()");
                tv.setTypeface(Typeface.createFromFile(item.file));
                new MaterialAlertDialogBuilder(this)
                        .setTitle(item.name)
                        .setView(tv)
                        .setPositiveButton("Close", null)
                        .setNeutralButton("Replace", (d, w) -> handleReplaceResource(item))
                        .show();
            } catch (Exception e) {
                Toast.makeText(this, "Font preview unavailable", Toast.LENGTH_SHORT).show();
            }
        } else if (item.name.endsWith(".png") || item.name.endsWith(".jpg")
                || item.name.endsWith(".jpeg") || item.name.endsWith(".webp") || item.name.endsWith(".gif")) {
            Bitmap bmp = BitmapFactory.decodeFile(item.file.getAbsolutePath());
            if (bmp != null) {
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(36, 24, 36, 12);
                ImageView iv = new ImageView(this);
                iv.setImageBitmap(bmp);
                iv.setAdjustViewBounds(true);
                iv.setMaxHeight(600);
                TextView meta = new TextView(this);
                meta.setPadding(0, 16, 0, 0);
                meta.setText(bmp.getWidth() + " x " + bmp.getHeight() + " px • " + FileUtils.formatBytes(item.file.length()));
                box.addView(iv);
                box.addView(meta);
                new MaterialAlertDialogBuilder(this)
                        .setTitle(item.name)
                        .setView(box)
                        .setPositiveButton("Close", null)
                        .setNeutralButton("Replace", (d, w) -> handleReplaceResource(item))
                        .show();
            } else {
                Toast.makeText(this, item.name + " (" + item.valuePreview + ")", Toast.LENGTH_SHORT).show();
            }
        } else if (item.name.endsWith(".xml")) {
            Intent intent = new Intent(this, IdeWorkspaceActivity.class);
            intent.putExtra(IdeWorkspaceActivity.EXTRA_PROJECT_PATH, projectDir.getAbsolutePath());
            intent.putExtra(IdeWorkspaceActivity.EXTRA_OPEN_FILE_PATH, item.file.getAbsolutePath());
            startActivity(intent);
        } else {
            Toast.makeText(this, item.name + " (" + item.valuePreview + ")", Toast.LENGTH_SHORT).show();
        }
    }

    private void showAddResourceDialog() {
        if (currentCategory == ResourceItem.Category.COLOR
                || currentCategory == ResourceItem.Category.STRING
                || currentCategory == ResourceItem.Category.DIMEN
                || currentCategory == ResourceItem.Category.STYLE
                || currentCategory == ResourceItem.Category.THEME) {
            showEditValueDialog("", "");
        } else {
            EditText et = new EditText(this);
            et.setHint("Resource name (e.g. bg_button)");
            new MaterialAlertDialogBuilder(this)
                    .setTitle("New " + currentCategory.name() + " XML")
                    .setView(et)
                    .setPositiveButton("Create", (d, w) -> {
                        try {
                            resourceManager.createXmlResourceFile(currentCategory, et.getText().toString().trim());
                            loadCategory(currentCategory);
                        } catch (Exception e) {
                            Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }
    }

    private void showEditValueDialog(String existingName, String existingVal) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 12);
        EditText etName = new EditText(this);
        etName.setHint("Name (e.g. accent_blue)");
        etName.setText(existingName);
        EditText etVal = new EditText(this);
        etVal.setHint(currentCategory == ResourceItem.Category.COLOR ? "#38BDF8" : "Value");
        etVal.setText(existingVal.replace("parent=", ""));
        box.addView(etName);
        box.addView(etVal);

        new MaterialAlertDialogBuilder(this)
                .setTitle(existingName.isEmpty() ? "Add " + currentCategory.name() : "Edit " + existingName)
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    try {
                        resourceManager.addOrUpdateValueEntry(currentCategory,
                                etName.getText().toString().trim(),
                                etVal.getText().toString().trim());
                        loadCategory(currentCategory);
                    } catch (Exception e) {
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showRenameDialog(ResourceItem item) {
        EditText et = new EditText(this);
        et.setText(item.name);
        new MaterialAlertDialogBuilder(this)
                .setTitle("Rename Resource")
                .setView(et)
                .setPositiveButton("Rename", (d, w) -> {
                    File target = new File(item.file.getParentFile(), et.getText().toString().trim());
                    if (item.file.renameTo(target)) {
                        loadCategory(currentCategory);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDelete(ResourceItem item) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Delete " + item.name + "?")
                .setPositiveButton("Delete", (d, w) -> {
                    try {
                        if (item.isValueEntry) resourceManager.deleteValueEntry(item);
                        else item.file.delete();
                        loadCategory(currentCategory);
                    } catch (Exception e) {
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
