package com.example.ide.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.R;
import com.example.ide.apk.ApkManagerActivity;
import com.example.ide.builder.BuildPipeline;
import com.example.ide.console.LogManager;
import com.example.ide.designer.ComponentPaletteAdapter;
import com.example.ide.designer.LayoutCanvasView;
import com.example.ide.designer.PropertyInspectorHelper;
import com.example.ide.designer.XmlLayoutCodec;
import com.example.ide.editor.AutocompleteHelper;
import com.example.ide.editor.CodeEditorView;
import com.example.ide.editor.CodeFormatter;
import com.example.ide.editor.CompletionItem;
import com.example.ide.editor.EditorTabsAdapter;
import com.example.ide.editor.LiveSyntaxValidator;
import com.example.ide.editor.ProjectFileTreeAdapter;
import com.example.ide.editor.ProjectSourceIndex;
import com.example.ide.editor.SdkClassIndex;
import com.example.ide.manifest.ManifestEditorActivity;
import com.example.ide.model.BuildIssue;
import com.example.ide.model.BuildProgress;
import com.example.ide.model.BuildResult;
import com.example.ide.model.EditorTab;
import com.example.ide.model.LayoutNode;
import com.example.ide.model.LogEntry;
import com.example.ide.model.ProjectConfig;
import com.example.ide.project.FileUtils;
import com.example.ide.project.ProjectManager;
import com.example.ide.resources.ResourceManagerActivity;
import com.example.ide.settings.IdePreferences;
import com.example.ide.settings.IdeSettingsActivity;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

/**
 * DroidForge Studio IDE Workspace V2:
 * - Left Navigation Drawer with searchable Android Project Explorer
 * - Multi-tab Java & XML Editor with SDK-backed context autocomplete, parameter hints,
 *   auto-imports, Go to Definition, live syntax validation, code folding & font controls
 * - Visual XML Layout Designer (Code | Split | Design) with bidirectional live sync
 * - 9-Stage Build Engine with cancellation, watchdog safety, incremental caching & verification
 * - Resizable Bottom Tool Window (Build Output, filterable Problems, Logcat, Interactive Terminal)
 */
public class IdeWorkspaceActivity extends AppCompatActivity {

    public static final String EXTRA_PROJECT_PATH = "project_path";
    public static final String EXTRA_OPEN_FILE_PATH = "open_file_path";
    public static final String EXTRA_OPEN_DESIGNER = "open_designer";

    private DrawerLayout drawerLayout;
    private ProjectManager projectManager;
    private ProjectConfig projectConfig;
    private File projectDir;
    private IdePreferences prefs;
    private LogManager logManager;

    private ProjectFileTreeAdapter treeAdapter;
    private final List<EditorTab> openTabs = new ArrayList<>();
    private EditorTabsAdapter tabsAdapter;
    private int activeTabIndex = -1;

    private CodeEditorView codeEditor;
    private TextView tvCursorStatus;
    private TextView tvParameterHint;
    private ChipGroup chipGroupAutocomplete;
    private LinearLayout symbolBar;

    // XML Designer views
    private View designerToolbarStrip;
    private TabLayout tabEditorMode;
    private View containerDesigner;
    private View containerCodeEditor;
    private LayoutCanvasView layoutCanvas;
    private LayoutNode currentLayoutRoot;
    private LayoutNode selectedLayoutNode;
    private int widgetIdCounter = 1;
    private int currentMode = 0; // 0 = Code, 1 = Split, 2 = Design

    // Bottom Console Tool Window
    private View bottomConsolePanel;
    private ProgressBar progressBuild;
    private TextView tvBuildStage;
    private View btnCancelBuild, btnRetryBuild, btnOpenApkOut;
    private TextView tvConsoleOutput;
    private ScrollView scrollConsoleOutput;
    private View containerProblemsPanel;
    private LinearLayout llProblemsContainer;
    private TextView btnFilterAll, btnFilterErrors, btnFilterWarnings;
    private LinearLayout llProblemCategories;
    private View containerTerminalInput;
    private EditText etTerminalCmd;
    private EditText etConsoleSearch;
    private int bottomTabMode = 0; // 0=Build, 1=Problems, 2=Logcat, 3=Terminal
    private int problemsFilterMode = 0; // 0=All, 1=Errors only, 2=Warnings only
    private String problemsCategoryFilter = "ALL";
    private LogEntry.Level logFilterLevel = LogEntry.Level.VERBOSE;
    private final List<BuildIssue> lastIssues = new ArrayList<>();
    private final StringBuilder buildLogBuffer = new StringBuilder();

    private BuildPipeline.BuildHandle activeBuildHandle;
    private boolean lastBuildRelease = false;
    private boolean suppressingSync = false;

    private final Handler validationHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingValidation;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ide_workspace);

        View root = findViewById(R.id.ideRootCoordinator);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets sysAndIme = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(sysAndIme.left, sysAndIme.top, sysAndIme.right, sysAndIme.bottom);
            return insets;
        });

        String path = getIntent().getStringExtra(EXTRA_PROJECT_PATH);
        if (path == null) { finish(); return; }
        projectDir = new File(path);
        projectManager = new ProjectManager(this);
        projectConfig = projectManager.loadProjectConfig(projectDir);
        if (projectConfig == null) { finish(); return; }

        prefs = IdePreferences.getInstance(this);
        logManager = LogManager.getInstance();

        // Warm up SDK index asynchronously for instant autocomplete
        Executors.newSingleThreadExecutor().execute(() -> SdkClassIndex.ensureIndexed(getApplicationContext()));

        initToolbarAndDrawer();
        initEditorAndDesigner();
        initBottomConsole();

        String specificFile = getIntent().getStringExtra(EXTRA_OPEN_FILE_PATH);
        boolean startDesigner = getIntent().getBooleanExtra(EXTRA_OPEN_DESIGNER, false);

        openInitialFiles(specificFile, startDesigner);
    }

    @Override
    protected void onResume() {
        super.onResume();
        projectConfig = projectManager.loadProjectConfig(projectDir);
        if (codeEditor != null) codeEditor.applyPreferences(prefs);
        if (treeAdapter != null) treeAdapter.rebuildTree();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (prefs.isAutoSaveEnabled()) saveAllTabs(true);
    }

    private void initToolbarAndDrawer() {
        drawerLayout = findViewById(R.id.ideDrawerLayout);
        MaterialToolbar toolbar = findViewById(R.id.toolbarIde);
        toolbar.setTitle(projectConfig.getName());
        toolbar.setSubtitle(projectConfig.getPackageName());
        setSupportActionBar(toolbar);

        toolbar.setNavigationOnClickListener(v -> {
            if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                drawerLayout.closeDrawer(GravityCompat.START);
            } else {
                drawerLayout.openDrawer(GravityCompat.START);
            }
        });

        RecyclerView rvTree = findViewById(R.id.rvProjectTree);
        rvTree.setLayoutManager(new LinearLayoutManager(this));
        treeAdapter = new ProjectFileTreeAdapter(new ProjectFileTreeAdapter.OnFileTreeListener() {
            @Override
            public void onFileClicked(File file) {
                openFileInTab(file, false);
                drawerLayout.closeDrawer(GravityCompat.START);
            }

            @Override
            public void onFileLongClicked(File file) {
                showFileContextMenu(file);
            }
        });
        treeAdapter.setRootDirectory(projectDir);
        rvTree.setAdapter(treeAdapter);

        EditText etSearchTree = findViewById(R.id.etDrawerFileFilter);
        etSearchTree.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                treeAdapter.setFilterQuery(s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        findViewById(R.id.btnDrawerNewJava).setOnClickListener(v -> showNewFileDialog(".java", null));
        findViewById(R.id.btnDrawerNewLayout).setOnClickListener(v -> showNewFileDialog(".xml", null));
        findViewById(R.id.btnDrawerNewFolder).setOnClickListener(v -> showCreateFolderDialog(projectDir));
        findViewById(R.id.btnDrawerNewResource).setOnClickListener(v -> showNewResourceFileDialog());
        findViewById(R.id.btnDrawerDashboard).setOnClickListener(v -> finish());
    }

    private void initEditorAndDesigner() {
        RecyclerView rvTabs = findViewById(R.id.rvEditorTabs);
        rvTabs.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        tabsAdapter = new EditorTabsAdapter(openTabs, new EditorTabsAdapter.OnTabActionListener() {
            @Override public void onTabSelected(int position) { selectTab(position); }
            @Override public void onTabClosed(int position) { closeTab(position); }
        });
        rvTabs.setAdapter(tabsAdapter);

        codeEditor = findViewById(R.id.codeEditorView);
        tvCursorStatus = findViewById(R.id.tvEditorCursorStatus);
        tvParameterHint = findViewById(R.id.tvEditorParameterHint);
        chipGroupAutocomplete = findViewById(R.id.chipGroupAutocomplete);
        symbolBar = findViewById(R.id.llQuickSymbols);

        designerToolbarStrip = findViewById(R.id.llDesignerModeStrip);
        tabEditorMode = findViewById(R.id.tabLayoutEditorMode);
        containerDesigner = findViewById(R.id.containerVisualDesigner);
        containerCodeEditor = findViewById(R.id.containerCodeEditor);
        layoutCanvas = findViewById(R.id.layoutCanvasView);
        layoutCanvas.setProjectResDir(new File(projectDir, "app/src/main/res"));

        tabEditorMode.addTab(tabEditorMode.newTab().setText(R.string.tab_code));
        tabEditorMode.addTab(tabEditorMode.newTab().setText(R.string.tab_split));
        tabEditorMode.addTab(tabEditorMode.newTab().setText(R.string.tab_design));
        tabEditorMode.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                applyEditorMode(tab.getPosition());
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });

        // Quick symbol keys
        String[] syms = {"{", "}", "(", ")", ";", "=", ".", "<", ">", "\"", "/", "@", "    "};
        for (String s : syms) {
            Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
            b.setText(s.equals("    ") ? "TAB" : s);
            b.setAllCaps(false);
            b.setMinimumWidth(0);
            b.setMinWidth(84);
            b.setTextSize(13f);
            b.setOnClickListener(v -> codeEditor.insertSnippet(s));
            symbolBar.addView(b);
        }

        // Quick font & Go-to-Definition controls
        findViewById(R.id.btnEditorFontMinus).setOnClickListener(v -> {
            prefs.setEditorFontSizeSp(prefs.getEditorFontSizeSp() - 1);
            codeEditor.applyPreferences(prefs);
        });
        findViewById(R.id.btnEditorFontPlus).setOnClickListener(v -> {
            prefs.setEditorFontSizeSp(prefs.getEditorFontSizeSp() + 1);
            codeEditor.applyPreferences(prefs);
        });
        findViewById(R.id.btnEditorGotoDef).setOnClickListener(v -> goToDefinitionAtCursor());

        codeEditor.setOnEditorStateListener(new CodeEditorView.OnEditorStateListener() {
            @Override
            public void onTextModified(String newText) {
                if (activeTabIndex >= 0 && activeTabIndex < openTabs.size()) {
                    EditorTab tab = openTabs.get(activeTabIndex);
                    tab.setContent(newText);
                    tabsAdapter.notifyItemChanged(activeTabIndex);
                    if (!suppressingSync && currentMode == 1
                            && tab.getFileType() == EditorTab.FileType.XML_LAYOUT) {
                        syncXmlToDesigner(newText);
                    }
                    scheduleLiveValidation(tab, newText);
                }
            }

            @Override
            public void onCursorMoved(int line, int column) {
                tvCursorStatus.setText("Ln " + line + ", Col " + column);
            }

            @Override
            public void onAutocompleteTrigger(String token, boolean isXml) {}

            @Override
            public void onContextAutocomplete(String fullText, int cursorPos, boolean isXml) {
                updateContextAutocomplete(fullText, cursorPos, isXml);
            }
        });

        // Designer Palette & Interactions
        RecyclerView rvPalette = findViewById(R.id.rvDesignerPalette);
        rvPalette.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvPalette.setAdapter(new ComponentPaletteAdapter(this::addWidgetToSelectedOrRoot));

        layoutCanvas.setOnDesignerInteractionListener(new LayoutCanvasView.OnDesignerInteractionListener() {
            @Override
            public void onNodeSelected(LayoutNode node) {
                selectedLayoutNode = node;
                layoutCanvas.renderLayout(currentLayoutRoot, selectedLayoutNode);
                updateSelectedNodeBadge();
            }

            @Override
            public void onWidgetDropped(String tagName, LayoutNode targetContainer) {
                LayoutNode newNode = XmlLayoutCodec.createDefaultComponent(tagName, widgetIdCounter++);
                targetContainer.addChild(newNode);
                selectedLayoutNode = newNode;
                onDesignerMutated();
            }
        });

        findViewById(R.id.btnDesignerInspect).setOnClickListener(v -> {
            LayoutNode target = selectedLayoutNode != null ? selectedLayoutNode : currentLayoutRoot;
            PropertyInspectorHelper.showInspector(this, target, new File(projectDir, "app/src/main/res"),
                    new PropertyInspectorHelper.OnPropertyChangedListener() {
                        @Override
                        public void onNodeUpdated(LayoutNode node) {
                            onDesignerMutated();
                        }

                        @Override
                        public void onNodeDeleted(LayoutNode node) {
                            if (node.getParent() != null) {
                                node.getParent().removeChild(node);
                                selectedLayoutNode = currentLayoutRoot;
                                onDesignerMutated();
                            }
                        }

                        @Override
                        public void onNodeMoveUp(LayoutNode node) {
                            LayoutNode p = node.getParent();
                            if (p != null) {
                                int idx = p.getChildren().indexOf(node);
                                if (idx > 0) {
                                    p.getChildren().remove(idx);
                                    p.getChildren().add(idx - 1, node);
                                    onDesignerMutated();
                                }
                            }
                        }
                    });
        });
    }

    private void scheduleLiveValidation(EditorTab tab, String logicalText) {
        if (pendingValidation != null) validationHandler.removeCallbacks(pendingValidation);
        pendingValidation = () -> {
            List<BuildIssue> liveIssues = LiveSyntaxValidator.validate(
                    tab.getFile(), tab.getFileType(), logicalText, projectDir);
            // Replace previous issues for this file while preserving issues from other files
            lastIssues.removeIf(issue -> tab.getPath().equals(issue.getFilePath()));
            lastIssues.addAll(liveIssues);
            if (activeTabIndex >= 0 && activeTabIndex < openTabs.size()
                    && openTabs.get(activeTabIndex).getPath().equals(tab.getPath())) {
                codeEditor.setIssues(lastIssues, tab.getPath());
            }
            updateProblemsCounters();
            if (bottomTabMode == 1) renderProblemsList();
        };
        validationHandler.postDelayed(pendingValidation, 450);
    }

    private void updateContextAutocomplete(String fullText, int cursorPos, boolean isXml) {
        chipGroupAutocomplete.removeAllViews();
        AutocompleteHelper.CompletionResult result = AutocompleteHelper.getCompletions(
                this, projectDir, fullText, cursorPos, isXml);

        if (result.parameterHint != null && !result.parameterHint.isEmpty()) {
            tvParameterHint.setText(result.parameterHint);
            tvParameterHint.setVisibility(View.VISIBLE);
        } else {
            tvParameterHint.setVisibility(View.GONE);
        }

        for (CompletionItem item : result.items) {
            Chip chip = new Chip(this);
            chip.setText(item.chipDisplayText());
            chip.setEnsureMinTouchTargetSize(false);
            chip.setTextSize(11f);
            chip.setOnClickListener(v -> {
                codeEditor.applyCompletion(item, result.replaceStart, result.replaceEnd);
                chipGroupAutocomplete.removeAllViews();
                if (item.requiredImport != null) {
                    Toast.makeText(this, "Imported " + item.requiredImport, Toast.LENGTH_SHORT).show();
                }
            });
            chipGroupAutocomplete.addView(chip);
        }
    }

    private void goToDefinitionAtCursor() {
        if (activeTabIndex < 0 || activeTabIndex >= openTabs.size()) return;
        EditorTab tab = openTabs.get(activeTabIndex);
        String text = codeEditor.getUnfoldedText();
        int cursor = Math.max(0, codeEditor.getSelectionStart());
        ProjectSourceIndex.DefinitionTarget def = ProjectSourceIndex.findDefinition(
                this, projectDir, tab.getFile(), text, cursor);
        if (def == null) {
            Toast.makeText(this, "No definition found under cursor", Toast.LENGTH_SHORT).show();
            return;
        }
        if (def.file != null && def.file.exists()) {
            openFileInTab(def.file, false);
            codeEditor.post(() -> codeEditor.goToLine(def.line));
            Toast.makeText(this, def.summary, Toast.LENGTH_SHORT).show();
        } else {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("SDK Symbol Reference")
                    .setMessage(def.summary)
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    private void addWidgetToSelectedOrRoot(String tagName) {
        if (currentLayoutRoot == null) return;
        LayoutNode container = (selectedLayoutNode != null && selectedLayoutNode.isContainer())
                ? selectedLayoutNode
                : (selectedLayoutNode != null && selectedLayoutNode.getParent() != null
                        ? selectedLayoutNode.getParent() : currentLayoutRoot);
        LayoutNode newNode = XmlLayoutCodec.createDefaultComponent(tagName, widgetIdCounter++);
        container.addChild(newNode);
        selectedLayoutNode = newNode;
        onDesignerMutated();
    }

    private void onDesignerMutated() {
        if (currentLayoutRoot == null) return;
        layoutCanvas.renderLayout(currentLayoutRoot, selectedLayoutNode);
        updateSelectedNodeBadge();
        String xml = XmlLayoutCodec.serialize(currentLayoutRoot);
        suppressingSync = true;
        codeEditor.loadContent(xml, EditorTab.FileType.XML_LAYOUT);
        if (activeTabIndex >= 0 && activeTabIndex < openTabs.size()) {
            openTabs.get(activeTabIndex).setContent(xml);
            tabsAdapter.notifyItemChanged(activeTabIndex);
        }
        suppressingSync = false;
    }

    private void syncXmlToDesigner(String xml) {
        try {
            currentLayoutRoot = XmlLayoutCodec.parse(xml);
            if (selectedLayoutNode == null) selectedLayoutNode = currentLayoutRoot;
            layoutCanvas.renderLayout(currentLayoutRoot, selectedLayoutNode);
            updateSelectedNodeBadge();
        } catch (Exception ignored) {}
    }

    private void updateSelectedNodeBadge() {
        TextView tv = findViewById(R.id.tvDesignerSelectedNode);
        tv.setText(selectedLayoutNode != null
                ? "Selected: " + selectedLayoutNode.getTagName() + " (" + selectedLayoutNode.getDisplayId() + ")"
                : "Tap component to edit");
    }

    private void applyEditorMode(int mode) {
        currentMode = mode;
        if (activeTabIndex >= 0 && activeTabIndex < openTabs.size()) {
            String xml = codeEditor.getUnfoldedText();
            if (mode == 1 || mode == 2) {
                syncXmlToDesigner(xml);
            }
        }
        if (mode == 0) {
            containerDesigner.setVisibility(View.GONE);
            containerCodeEditor.setVisibility(View.VISIBLE);
            ((LinearLayout.LayoutParams) containerCodeEditor.getLayoutParams()).weight = 1f;
        } else if (mode == 1) {
            containerDesigner.setVisibility(View.VISIBLE);
            containerCodeEditor.setVisibility(View.VISIBLE);
            ((LinearLayout.LayoutParams) containerDesigner.getLayoutParams()).weight = 1f;
            ((LinearLayout.LayoutParams) containerCodeEditor.getLayoutParams()).weight = 1f;
        } else {
            containerDesigner.setVisibility(View.VISIBLE);
            containerCodeEditor.setVisibility(View.GONE);
            ((LinearLayout.LayoutParams) containerDesigner.getLayoutParams()).weight = 1f;
        }
        containerDesigner.requestLayout();
        containerCodeEditor.requestLayout();
    }

    private void initBottomConsole() {
        bottomConsolePanel = findViewById(R.id.bottomConsoleContainer);
        progressBuild = findViewById(R.id.progressIdeBuild);
        tvBuildStage = findViewById(R.id.tvIdeBuildStage);
        btnCancelBuild = findViewById(R.id.btnIdeCancelBuild);
        btnRetryBuild = findViewById(R.id.btnIdeRetryBuild);
        btnOpenApkOut = findViewById(R.id.btnIdeOpenApkOut);
        tvConsoleOutput = findViewById(R.id.tvConsoleOutput);
        scrollConsoleOutput = findViewById(R.id.scrollConsoleOutput);
        containerProblemsPanel = findViewById(R.id.containerProblemsPanel);
        llProblemsContainer = findViewById(R.id.llProblemsContainer);
        btnFilterAll = findViewById(R.id.btnFilterProblemsAll);
        btnFilterErrors = findViewById(R.id.btnFilterProblemsErrors);
        btnFilterWarnings = findViewById(R.id.btnFilterProblemsWarnings);
        llProblemCategories = findViewById(R.id.llProblemCategories);
        containerTerminalInput = findViewById(R.id.llTerminalInputBar);
        etTerminalCmd = findViewById(R.id.etTerminalCmd);
        etConsoleSearch = findViewById(R.id.etConsoleSearch);

        TabLayout bottomTabs = findViewById(R.id.tabBottomConsole);
        bottomTabs.addTab(bottomTabs.newTab().setText(R.string.panel_build));
        bottomTabs.addTab(bottomTabs.newTab().setText(R.string.panel_problems));
        bottomTabs.addTab(bottomTabs.newTab().setText(R.string.panel_logcat));
        bottomTabs.addTab(bottomTabs.newTab().setText(R.string.panel_terminal));
        bottomTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                bottomTabMode = tab.getPosition();
                refreshBottomConsoleView();
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });

        btnFilterAll.setOnClickListener(v -> { problemsFilterMode = 0; renderProblemsList(); });
        btnFilterErrors.setOnClickListener(v -> { problemsFilterMode = 1; renderProblemsList(); });
        btnFilterWarnings.setOnClickListener(v -> { problemsFilterMode = 2; renderProblemsList(); });
        buildProblemCategoryTabs();

        btnCancelBuild.setOnClickListener(v -> {
            if (activeBuildHandle != null) {
                activeBuildHandle.cancel();
                tvBuildStage.setText("Cancelling build...");
            }
        });
        btnRetryBuild.setOnClickListener(v -> runBuild(lastBuildRelease, false));
        btnOpenApkOut.setOnClickListener(v -> {
            Intent i = new Intent(this, ApkManagerActivity.class);
            i.putExtra(ApkManagerActivity.EXTRA_PROJECT_PATH, projectDir.getAbsolutePath());
            startActivity(i);
        });

        // Drag handle to resize bottom console smoothly
        View dragHandle = findViewById(R.id.viewConsoleResizeHandle);
        dragHandle.setOnTouchListener(new View.OnTouchListener() {
            float startY;
            int startH;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startY = event.getRawY();
                        startH = bottomConsolePanel.getHeight();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int delta = (int) (startY - event.getRawY());
                        int nextH = Math.max(180, Math.min(900, startH + delta));
                        ViewGroup.LayoutParams lp = bottomConsolePanel.getLayoutParams();
                        lp.height = nextH;
                        bottomConsolePanel.setLayoutParams(lp);
                        return true;
                }
                return false;
            }
        });

        findViewById(R.id.btnToggleConsole).setOnClickListener(v -> {
            View body = findViewById(R.id.llBottomConsoleBody);
            boolean visible = body.getVisibility() == View.VISIBLE;
            body.setVisibility(visible ? View.GONE : View.VISIBLE);
            ViewGroup.LayoutParams lp = bottomConsolePanel.getLayoutParams();
            lp.height = visible ? ViewGroup.LayoutParams.WRAP_CONTENT
                    : (int) (240 * getResources().getDisplayMetrics().density);
            bottomConsolePanel.setLayoutParams(lp);
        });

        findViewById(R.id.btnConsoleCopy).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("DroidForge Logs", tvConsoleOutput.getText()));
                Toast.makeText(this, "Logs copied", Toast.LENGTH_SHORT).show();
            }
        });

        findViewById(R.id.btnConsoleClear).setOnClickListener(v -> {
            buildLogBuffer.setLength(0);
            logManager.clear();
            refreshBottomConsoleView();
        });

        findViewById(R.id.btnLogFilterLevel).setOnClickListener(v -> showLogFilterMenu());

        etConsoleSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                refreshBottomConsoleView();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        findViewById(R.id.btnRunTerminalCmd).setOnClickListener(v -> executeTerminalCommand());
        refreshBottomConsoleView();
    }

    private void showLogFilterMenu() {
        String[] lvls = {"All Logs", "Debug+", "Info+", "Warning+", "Error Only"};
        new MaterialAlertDialogBuilder(this)
                .setTitle("Log Level Filter")
                .setItems(lvls, (d, which) -> {
                    switch (which) {
                        case 0: logFilterLevel = LogEntry.Level.VERBOSE; break;
                        case 1: logFilterLevel = LogEntry.Level.DEBUG; break;
                        case 2: logFilterLevel = LogEntry.Level.INFO; break;
                        case 3: logFilterLevel = LogEntry.Level.WARN; break;
                        case 4: logFilterLevel = LogEntry.Level.ERROR; break;
                    }
                    refreshBottomConsoleView();
                })
                .show();
    }

    private void refreshBottomConsoleView() {
        String query = etConsoleSearch.getText() != null ? etConsoleSearch.getText().toString().trim().toLowerCase() : "";
        boolean isProblems = bottomTabMode == 1;
        scrollConsoleOutput.setVisibility(isProblems ? View.GONE : View.VISIBLE);
        containerProblemsPanel.setVisibility(isProblems ? View.VISIBLE : View.GONE);
        containerTerminalInput.setVisibility(bottomTabMode == 3 ? View.VISIBLE : View.GONE);

        if (bottomTabMode == 0) {
            String txt = buildLogBuffer.length() > 0 ? buildLogBuffer.toString()
                    : "Ready. Tap Build to compile, verify, and sign an installable APK.";
            tvConsoleOutput.setText(filterLines(txt, query));
        } else if (bottomTabMode == 1) {
            renderProblemsList();
        } else if (bottomTabMode == 2) {
            List<LogEntry> captured = logManager.captureDeviceLogcat(120);
            StringBuilder sb = new StringBuilder();
            for (LogEntry e : captured) {
                if (e.level.ordinal() >= logFilterLevel.ordinal()) {
                    String line = e.formatLine();
                    if (query.isEmpty() || line.toLowerCase().contains(query)) {
                        sb.append(line).append('\n');
                    }
                }
            }
            tvConsoleOutput.setText(sb.length() > 0 ? sb.toString() : "No matching logcat entries.");
        } else {
            String txt = logManager.exportText(LogEntry.Source.TERMINAL);
            tvConsoleOutput.setText(txt.isEmpty() ? "DroidForge Terminal — type 'help' for commands.\n" : filterLines(txt, query));
        }
        scrollConsoleOutput.post(() -> scrollConsoleOutput.fullScroll(View.FOCUS_DOWN));
    }

    private String filterLines(String raw, String query) {
        if (query.isEmpty()) return raw;
        StringBuilder sb = new StringBuilder();
        for (String l : raw.split("\n")) {
            if (l.toLowerCase().contains(query)) sb.append(l).append('\n');
        }
        return sb.toString();
    }

    private void buildProblemCategoryTabs() {
        if (llProblemCategories == null) return;
        llProblemCategories.removeAllViews();
        String[][] cats = {
                {"ALL", "All Categories"},
                {"JAVA", "Java"},
                {"XML", "XML"},
                {"RESOURCE", "Resource"},
                {"MANIFEST", "Manifest"},
                {"DEPENDENCY", "Dependency"},
                {"BUILD_SYSTEM", "Build System"}
        };
        for (String[] pair : cats) {
            String key = pair[0];
            String label = pair[1];
            int count = countCategoryIssues(key);
            TextView tv = new TextView(this);
            tv.setText(count > 0 && !"ALL".equals(key) ? label + " (" + count + ")" : label);
            tv.setTextSize(11f);
            tv.setPadding(20, 8, 20, 8);
            boolean active = key.equals(problemsCategoryFilter);
            tv.setTextColor(getColor(active ? R.color.ide_primary : R.color.ide_text_secondary));
            if (active) tv.setTypeface(null, android.graphics.Typeface.BOLD);
            tv.setOnClickListener(v -> {
                problemsCategoryFilter = key;
                buildProblemCategoryTabs();
                renderProblemsList();
            });
            llProblemCategories.addView(tv);
        }
    }

    private int countCategoryIssues(String key) {
        if ("ALL".equals(key)) return lastIssues.size();
        int c = 0;
        for (BuildIssue i : lastIssues) {
            if (matchesCategoryKey(i, key)) c++;
        }
        return c;
    }

    private boolean matchesCategoryKey(BuildIssue issue, String key) {
        if ("ALL".equals(key)) return true;
        BuildIssue.Category cat = issue.getCategory();
        if ("JAVA".equals(key)) return cat == BuildIssue.Category.JAVA;
        if ("XML".equals(key)) return cat == BuildIssue.Category.XML;
        if ("RESOURCE".equals(key)) return cat == BuildIssue.Category.RESOURCE;
        if ("MANIFEST".equals(key)) return cat == BuildIssue.Category.MANIFEST;
        if ("DEPENDENCY".equals(key)) return cat == BuildIssue.Category.DEPENDENCY || cat == BuildIssue.Category.GRADLE;
        if ("BUILD_SYSTEM".equals(key)) {
            return cat == BuildIssue.Category.BUILD_SYSTEM || cat == BuildIssue.Category.SDK || cat == BuildIssue.Category.PACKAGING;
        }
        return false;
    }

    private void updateProblemsCounters() {
        int errs = 0, warns = 0;
        for (BuildIssue i : lastIssues) {
            if (i.getSeverity() == BuildIssue.Severity.ERROR) errs++;
            else if (i.getSeverity() == BuildIssue.Severity.WARNING) warns++;
        }
        btnFilterAll.setText("All (" + lastIssues.size() + ")");
        btnFilterErrors.setText("Errors (" + errs + ")");
        btnFilterWarnings.setText("Warnings (" + warns + ")");
        buildProblemCategoryTabs();
    }

    private void renderProblemsList() {
        updateProblemsCounters();
        llProblemsContainer.removeAllViews();
        String query = etConsoleSearch.getText() != null ? etConsoleSearch.getText().toString().trim().toLowerCase() : "";
        int shown = 0;
        for (BuildIssue issue : lastIssues) {
            if (problemsFilterMode == 1 && issue.getSeverity() != BuildIssue.Severity.ERROR) continue;
            if (problemsFilterMode == 2 && issue.getSeverity() != BuildIssue.Severity.WARNING) continue;
            if (!matchesCategoryKey(issue, problemsCategoryFilter)) continue;
            if (!query.isEmpty() && !(issue.getMessage() + " " + issue.getFileName() + " " + issue.getErrorTypeLabel()).toLowerCase().contains(query)) continue;

            shown++;
            View row = getLayoutInflater().inflate(R.layout.item_build_issue, llProblemsContainer, false);
            TextView tvSev = row.findViewById(R.id.tvIssueSeverity);
            tvSev.setText(issue.getSeverity().name() + " • " + issue.getErrorTypeLabel());
            tvSev.setTextColor(getColor(issue.getSeverity() == BuildIssue.Severity.ERROR
                    ? R.color.ide_error : R.color.ide_warning));
            ((TextView) row.findViewById(R.id.tvIssueLocation)).setText(
                    issue.getFileName() + (issue.getLineNumber() > 0 ? ":" + issue.getLineNumber() : ""));
            ((TextView) row.findViewById(R.id.tvIssueMessage)).setText(issue.getMessage());
            ((TextView) row.findViewById(R.id.tvIssueCompilerInfo)).setText(
                    "Compiler: " + issue.getCompilerInfo());
            ((TextView) row.findViewById(R.id.tvIssueFix)).setText(
                    "Fix: " + issue.getExplanation());
            row.setOnClickListener(v -> {
                File f = new File(issue.getFilePath());
                if (f.exists() && f.isFile()) {
                    openFileInTab(f, false);
                    codeEditor.post(() -> codeEditor.goToLine(Math.max(1, issue.getLineNumber())));
                }
            });
            llProblemsContainer.addView(row);
        }
        if (shown == 0) {
            TextView tv = new TextView(this);
            tv.setText("No matching errors or warnings.");
            tv.setTextColor(getColor(R.color.ide_text_secondary));
            tv.setPadding(16, 16, 16, 16);
            llProblemsContainer.addView(tv);
        }
    }

    private void executeTerminalCommand() {
        String cmd = etTerminalCmd.getText().toString().trim();
        if (cmd.isEmpty()) return;
        etTerminalCmd.setText("");
        logManager.info(LogEntry.Source.TERMINAL, "$", cmd);
        String lower = cmd.toLowerCase();
        if ("help".equals(lower)) {
            logManager.info(LogEntry.Source.TERMINAL, "sh",
                    "Commands: help | ls | stats | build debug | build release | rebuild | clean | clear");
        } else if ("clear".equals(lower)) {
            logManager.clear();
        } else if ("ls".equals(lower)) {
            File[] files = projectDir.listFiles();
            StringBuilder sb = new StringBuilder();
            if (files != null) for (File f : files) sb.append(f.getName()).append(f.isDirectory() ? "/  " : "  ");
            logManager.info(LogEntry.Source.TERMINAL, "sh", sb.toString());
        } else if ("stats".equals(lower)) {
            ProjectManager.ProjectStats st = projectManager.computeStats(projectDir);
            logManager.info(LogEntry.Source.TERMINAL, "sh",
                    "Java: " + st.javaFiles + ", XML: " + st.xmlFiles + ", Lines: " + st.totalLines
                            + ", APKs: " + st.builtApks + ", Size: " + FileUtils.formatBytes(st.totalBytes));
        } else if ("build debug".equals(lower)) {
            runBuild(false, false);
        } else if ("build release".equals(lower)) {
            runBuild(true, false);
        } else if ("rebuild".equals(lower)) {
            runBuild(false, true);
        } else if ("clean".equals(lower)) {
            runClean();
        } else {
            logManager.warn(LogEntry.Source.TERMINAL, "sh", "Unknown command: " + cmd + " (try 'help')");
        }
        refreshBottomConsoleView();
    }

    private void openInitialFiles(String specificFile, boolean startDesigner) {
        if (specificFile != null) {
            openFileInTab(new File(specificFile), startDesigner);
            return;
        }
        File pkgJava = new File(projectDir, "app/src/main/java/"
                + projectConfig.getPackageName().replace('.', '/') + "/MainActivity.java");
        if (pkgJava.exists()) openFileInTab(pkgJava, false);
        File layoutMain = new File(projectDir, "app/src/main/res/layout/activity_main.xml");
        if (layoutMain.exists()) openFileInTab(layoutMain, false);
        if (!openTabs.isEmpty()) selectTab(0);
    }

    public void openFileInTab(File file, boolean openDesigner) {
        if (!file.exists() || file.isDirectory()) return;
        for (int i = 0; i < openTabs.size(); i++) {
            if (openTabs.get(i).getPath().equals(file.getAbsolutePath())) {
                selectTab(i);
                if (openDesigner && openTabs.get(i).getFileType() == EditorTab.FileType.XML_LAYOUT) {
                    TabLayout.Tab t = tabEditorMode.getTabAt(2);
                    if (t != null) t.select();
                }
                return;
            }
        }
        try {
            String content = FileUtils.readText(file);
            EditorTab tab = new EditorTab(file, content, EditorTab.detectType(file));
            openTabs.add(tab);
            tabsAdapter.notifyDataSetChanged();
            selectTab(openTabs.size() - 1);
            if (openDesigner && tab.getFileType() == EditorTab.FileType.XML_LAYOUT) {
                TabLayout.Tab t = tabEditorMode.getTabAt(2);
                if (t != null) t.select();
            }
        } catch (IOException e) {
            Toast.makeText(this, "Open failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void selectTab(int index) {
        if (index < 0 || index >= openTabs.size()) return;
        if (prefs.isAutoSaveEnabled()) saveCurrentTab(true);

        activeTabIndex = index;
        tabsAdapter.setActiveIndex(index);
        EditorTab tab = openTabs.get(index);

        suppressingSync = true;
        codeEditor.loadContent(tab.getContent(), tab.getFileType());
        codeEditor.setIssues(lastIssues, tab.getPath());
        suppressingSync = false;
        chipGroupAutocomplete.removeAllViews();
        tvParameterHint.setVisibility(View.GONE);

        boolean isLayout = tab.getFileType() == EditorTab.FileType.XML_LAYOUT;
        designerToolbarStrip.setVisibility(isLayout ? View.VISIBLE : View.GONE);
        if (isLayout) {
            syncXmlToDesigner(tab.getContent());
            applyEditorMode(tabEditorMode.getSelectedTabPosition());
        } else {
            applyEditorMode(0);
        }
        scheduleLiveValidation(tab, tab.getContent());
    }

    private void closeTab(int index) {
        if (index < 0 || index >= openTabs.size()) return;
        EditorTab tab = openTabs.get(index);
        if (tab.isDirty() && prefs.isAutoSaveEnabled()) saveTab(tab, true);
        openTabs.remove(index);
        tabsAdapter.notifyDataSetChanged();
        if (openTabs.isEmpty()) {
            activeTabIndex = -1;
            codeEditor.loadContent("", EditorTab.FileType.OTHER);
            designerToolbarStrip.setVisibility(View.GONE);
        } else {
            selectTab(Math.min(index, openTabs.size() - 1));
        }
    }

    private void saveCurrentTab(boolean silent) {
        if (activeTabIndex >= 0 && activeTabIndex < openTabs.size()) {
            saveTab(openTabs.get(activeTabIndex), silent);
        }
    }

    private void saveTab(EditorTab tab, boolean silent) {
        try {
            if (activeTabIndex >= 0 && activeTabIndex < openTabs.size()
                    && openTabs.get(activeTabIndex) == tab) {
                tab.setContent(codeEditor.getUnfoldedText());
            }
            FileUtils.writeText(tab.getFile(), tab.getContent());
            tab.markSaved();
            tabsAdapter.notifyDataSetChanged();
            if (!silent) Toast.makeText(this, "Saved " + tab.getTitle(), Toast.LENGTH_SHORT).show();
        } catch (IOException e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void saveAllTabs(boolean silent) {
        for (EditorTab t : openTabs) {
            if (t.isDirty() || (activeTabIndex >= 0 && activeTabIndex < openTabs.size() && openTabs.get(activeTabIndex) == t)) {
                saveTab(t, true);
            }
        }
        if (!silent) Toast.makeText(this, "All files saved", Toast.LENGTH_SHORT).show();
    }

    private void runBuild(boolean release, boolean forceRebuild) {
        if (activeBuildHandle != null && !activeBuildHandle.isCancelled()) {
            activeBuildHandle.cancel();
        }
        lastBuildRelease = release;
        saveAllTabs(true);
        buildLogBuffer.setLength(0);
        lastIssues.clear();
        updateProblemsCounters();
        progressBuild.setVisibility(View.VISIBLE);
        progressBuild.setProgress(0);
        btnCancelBuild.setVisibility(View.VISIBLE);
        btnRetryBuild.setVisibility(View.GONE);
        btnOpenApkOut.setVisibility(View.GONE);
        findViewById(R.id.llBottomConsoleBody).setVisibility(View.VISIBLE);
        TabLayout bt = findViewById(R.id.tabBottomConsole);
        if (bt.getTabAt(0) != null) bt.getTabAt(0).select();

        BuildPipeline pipeline = new BuildPipeline(this);
        activeBuildHandle = pipeline.buildApkAsync(projectConfig, release, forceRebuild,
                null, null, null, null, new BuildPipeline.BuildCallback() {
            @Override
            public void onProgress(int percent, String stage) {
                runOnUiThread(() -> {
                    progressBuild.setProgress(percent);
                    tvBuildStage.setText(percent + "% • " + stage);
                });
            }

            @Override
            public void onStageUpdate(BuildProgress p) {
                runOnUiThread(() -> {
                    progressBuild.setProgress(p.percent);
                    String filePart = p.currentFile.isEmpty() ? "" : " (" + p.currentFile + ")";
                    tvBuildStage.setText(p.percent + "% [" + p.stageIndex + "/" + BuildProgress.TOTAL_STAGES
                            + "] " + p.stageName + filePart + " • " + p.elapsedMs + "ms");
                });
            }

            @Override
            public void onLog(String line, boolean isError) {
                runOnUiThread(() -> {
                    buildLogBuffer.append(line).append('\n');
                    if (bottomTabMode == 0) refreshBottomConsoleView();
                });
            }

            @Override
            public void onComplete(BuildResult result) {
                runOnUiThread(() -> {
                    activeBuildHandle = null;
                    progressBuild.setVisibility(View.GONE);
                    btnCancelBuild.setVisibility(View.GONE);
                    btnRetryBuild.setVisibility(result.isSuccess() ? View.GONE : View.VISIBLE);
                    btnOpenApkOut.setVisibility(result.isSuccess() ? View.VISIBLE : View.GONE);
                    tvBuildStage.setText(result.getSummaryMessage());
                    tvBuildStage.setTextColor(getColor(result.isSuccess() ? R.color.ide_secondary : R.color.ide_error));
                    lastIssues.clear();
                    lastIssues.addAll(result.getIssues());
                    if (activeTabIndex >= 0 && activeTabIndex < openTabs.size()) {
                        codeEditor.setIssues(lastIssues, openTabs.get(activeTabIndex).getPath());
                    }
                    refreshBottomConsoleView();
                    if (result.isSuccess()) {
                        Toast.makeText(IdeWorkspaceActivity.this,
                                "APK Built & Verified: " + result.getApkFile().getName(), Toast.LENGTH_LONG).show();
                    } else if (!result.isCancelled()) {
                        TabLayout t = findViewById(R.id.tabBottomConsole);
                        if (t.getTabAt(1) != null) t.getTabAt(1).select();
                    }
                });
            }
        });
    }

    private void runClean() {
        if (activeBuildHandle != null && !activeBuildHandle.isCancelled()) {
            activeBuildHandle.cancel();
        }
        progressBuild.setVisibility(View.VISIBLE);
        new BuildPipeline(this).cleanProjectAsync(projectConfig, new BuildPipeline.BuildCallback() {
            @Override public void onProgress(int percent, String stage) {
                runOnUiThread(() -> {
                    progressBuild.setProgress(percent);
                    tvBuildStage.setText(stage);
                });
            }
            @Override public void onLog(String line, boolean isError) {
                runOnUiThread(() -> {
                    buildLogBuffer.append(line).append('\n');
                    refreshBottomConsoleView();
                });
            }
            @Override public void onComplete(BuildResult result) {
                runOnUiThread(() -> {
                    progressBuild.setVisibility(View.GONE);
                    tvBuildStage.setText(result.getSummaryMessage());
                });
            }
        });
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_ide_workspace, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.menu_build_debug) { runBuild(false, false); return true; }
        if (id == R.id.menu_build_release) { runBuild(true, false); return true; }
        if (id == R.id.menu_clean) { runClean(); return true; }
        if (id == R.id.menu_rebuild) { runBuild(lastBuildRelease, true); return true; }
        if (id == R.id.menu_save) { saveAllTabs(false); return true; }
        if (id == R.id.menu_undo) { codeEditor.undo(); return true; }
        if (id == R.id.menu_redo) { codeEditor.redo(); return true; }
        if (id == R.id.menu_goto_definition) { goToDefinitionAtCursor(); return true; }
        if (id == R.id.menu_fold_block) { codeEditor.toggleFoldAtLine(codeEditor.getCurrentLineNumber()); return true; }
        if (id == R.id.menu_format) { formatActiveFile(); return true; }
        if (id == R.id.menu_find_replace) { showFindReplaceDialog(); return true; }
        if (id == R.id.menu_goto_line) { showGoToLineDialog(); return true; }
        if (id == R.id.menu_outline) { showCodeOutlineDialog(); return true; }
        if (id == R.id.menu_search_project) { showProjectSearchDialog(); return true; }
        if (id == R.id.menu_resources) {
            Intent i = new Intent(this, ResourceManagerActivity.class);
            i.putExtra(ResourceManagerActivity.EXTRA_PROJECT_PATH, projectDir.getAbsolutePath());
            startActivity(i);
            return true;
        }
        if (id == R.id.menu_manifest) {
            Intent i = new Intent(this, ManifestEditorActivity.class);
            i.putExtra(ManifestEditorActivity.EXTRA_PROJECT_PATH, projectDir.getAbsolutePath());
            startActivity(i);
            return true;
        }
        if (id == R.id.menu_apk_manager) {
            Intent i = new Intent(this, ApkManagerActivity.class);
            i.putExtra(ApkManagerActivity.EXTRA_PROJECT_PATH, projectDir.getAbsolutePath());
            startActivity(i);
            return true;
        }
        if (id == R.id.menu_project_config) {
            Intent i = new Intent(this, ProjectConfigActivity.class);
            i.putExtra(ProjectConfigActivity.EXTRA_PROJECT_PATH, projectDir.getAbsolutePath());
            startActivity(i);
            return true;
        }
        if (id == R.id.menu_ide_settings) {
            startActivity(new Intent(this, IdeSettingsActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void formatActiveFile() {
        if (activeTabIndex < 0 || activeTabIndex >= openTabs.size()) return;
        codeEditor.unfoldAll();
        EditorTab tab = openTabs.get(activeTabIndex);
        String txt = codeEditor.getUnfoldedText();
        String formatted = tab.getFileType() == EditorTab.FileType.JAVA
                ? CodeFormatter.formatJava(txt, prefs.getTabSize())
                : CodeFormatter.formatXml(txt, prefs.getTabSize());
        codeEditor.setText(formatted);
        Toast.makeText(this, "Code formatted", Toast.LENGTH_SHORT).show();
    }

    private void showFindReplaceDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 12);
        EditText etFind = new EditText(this);
        etFind.setHint("Find text");
        EditText etReplace = new EditText(this);
        etReplace.setHint("Replace with");
        box.addView(etFind);
        box.addView(etReplace);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.action_find_replace)
                .setView(box)
                .setPositiveButton("Find Next", (d, w) -> {
                    int idx = codeEditor.findNext(etFind.getText().toString(), false);
                    if (idx < 0) Toast.makeText(this, "Not found", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("Replace All", (d, w) -> {
                    int count = codeEditor.replaceAllOccurrences(
                            etFind.getText().toString(), etReplace.getText().toString(), false);
                    Toast.makeText(this, "Replaced " + count + " occurrence(s)", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showGoToLineDialog() {
        EditText et = new EditText(this);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        et.setHint("Line number");
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.action_goto_line)
                .setView(et)
                .setPositiveButton("Go", (d, w) -> {
                    try {
                        codeEditor.goToLine(Integer.parseInt(et.getText().toString().trim()));
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showCodeOutlineDialog() {
        List<CodeEditorView.CodeBlock> blocks = codeEditor.extractCodeOutline();
        if (blocks.isEmpty()) {
            Toast.makeText(this, "No foldable blocks or declarations found", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[blocks.size()];
        for (int i = 0; i < blocks.size(); i++) {
            labels[i] = "Ln " + blocks.get(i).line + "  " + blocks.get(i).label;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Code Outline & Foldable Blocks")
                .setItems(labels, (d, which) -> codeEditor.goToLine(blocks.get(which).line))
                .setNeutralButton("Unfold All", (d, w) -> codeEditor.unfoldAll())
                .show();
    }

    private void showProjectSearchDialog() {
        EditText et = new EditText(this);
        et.setHint("Search across all Java & XML files...");
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.action_search_project)
                .setView(et)
                .setPositiveButton("Search", (d, w) -> {
                    String q = et.getText().toString().trim();
                    if (q.isEmpty()) return;
                    List<String> hits = new ArrayList<>();
                    List<File> hitFiles = new ArrayList<>();
                    searchFilesRecursive(projectDir, q.toLowerCase(), hits, hitFiles);
                    if (hits.isEmpty()) {
                        Toast.makeText(this, "No matches for \"" + q + "\"", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new MaterialAlertDialogBuilder(this)
                            .setTitle("Matches (" + hits.size() + ")")
                            .setItems(hits.toArray(new String[0]), (d2, which) -> openFileInTab(hitFiles.get(which), false))
                            .show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void searchFilesRecursive(File dir, String q, List<String> hits, List<File> hitFiles) {
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.getName().equals("build")) continue;
            if (f.isDirectory()) searchFilesRecursive(f, q, hits, hitFiles);
            else if (f.getName().endsWith(".java") || f.getName().endsWith(".xml") || f.getName().endsWith(".gradle")) {
                try {
                    String text = FileUtils.readText(f);
                    if (text.toLowerCase().contains(q)) {
                        hits.add(f.getName() + " (" + f.getParentFile().getName() + ")");
                        hitFiles.add(f);
                    }
                } catch (IOException ignored) {}
            }
        }
    }

    private void showNewFileDialog(String ext, File customTargetDir) {
        EditText et = new EditText(this);
        et.setHint(".java".equals(ext) ? "SecondActivity" : "activity_second");
        new MaterialAlertDialogBuilder(this)
                .setTitle(".java".equals(ext) ? "New Java Class" : "New XML Layout")
                .setView(et)
                .setPositiveButton("Create", (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (name.isEmpty()) return;
                    try {
                        File target;
                        String content;
                        if (".java".equals(ext)) {
                            String cls = name.replace(".java", "");
                            File pkgDir = customTargetDir != null
                                    ? customTargetDir
                                    : new File(projectDir, "app/src/main/java/"
                                            + projectConfig.getPackageName().replace('.', '/'));
                            target = new File(pkgDir, cls + ".java");
                            content = "package " + projectConfig.getPackageName() + ";\n\n"
                                    + "import android.app.Activity;\nimport android.os.Bundle;\n\n"
                                    + "public class " + cls + " extends Activity {\n"
                                    + "    @Override\n"
                                    + "    protected void onCreate(Bundle savedInstanceState) {\n"
                                    + "        super.onCreate(savedInstanceState);\n"
                                    + "    }\n}\n";
                        } else {
                            String xmlName = name.toLowerCase().replace(".xml", "") + ".xml";
                            File xmlDir = customTargetDir != null
                                    ? customTargetDir
                                    : new File(projectDir, "app/src/main/res/layout");
                            target = new File(xmlDir, xmlName);
                            content = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                                    + "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"match_parent\"\n"
                                    + "    android:layout_height=\"match_parent\"\n"
                                    + "    android:orientation=\"vertical\"\n"
                                    + "    android:padding=\"16dp\" />\n";
                        }
                        FileUtils.writeText(target, content);
                        treeAdapter.rebuildTree();
                        openFileInTab(target, false);
                    } catch (IOException e) {
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showCreateFolderDialog(File parentDir) {
        EditText et = new EditText(this);
        et.setHint("Folder name (e.g. utils or drawable)");
        new MaterialAlertDialogBuilder(this)
                .setTitle("Create Folder in " + parentDir.getName())
                .setView(et)
                .setPositiveButton("Create", (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (name.isEmpty()) return;
                    File folder = new File(parentDir, name);
                    if (folder.mkdirs()) {
                        treeAdapter.rebuildTree();
                        Toast.makeText(this, "Created folder " + name, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "Could not create folder", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showNewResourceFileDialog() {
        String[] types = {"Drawable XML (res/drawable)", "Values XML (res/values)", "Menu XML (res/menu)"};
        new MaterialAlertDialogBuilder(this)
                .setTitle("New Resource File")
                .setItems(types, (d, which) -> {
                    EditText et = new EditText(this);
                    et.setHint(which == 0 ? "bg_card" : (which == 1 ? "dimens" : "menu_main"));
                    new MaterialAlertDialogBuilder(this)
                            .setTitle("Resource File Name")
                            .setView(et)
                            .setPositiveButton("Create", (d2, w2) -> {
                                String raw = et.getText().toString().trim().toLowerCase().replace(".xml", "");
                                if (raw.isEmpty()) return;
                                try {
                                    File dir;
                                    String content;
                                    if (which == 0) {
                                        dir = new File(projectDir, "app/src/main/res/drawable");
                                        content = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                                                + "<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">\n"
                                                + "    <solid android:color=\"#1E293B\" />\n"
                                                + "    <corners android:radius=\"12dp\" />\n"
                                                + "</shape>\n";
                                    } else if (which == 1) {
                                        dir = new File(projectDir, "app/src/main/res/values");
                                        content = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n</resources>\n";
                                    } else {
                                        dir = new File(projectDir, "app/src/main/res/menu");
                                        content = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<menu xmlns:android=\"http://schemas.android.com/apk/res/android\">\n</menu>\n";
                                    }
                                    File out = new File(dir, raw + ".xml");
                                    FileUtils.writeText(out, content);
                                    treeAdapter.rebuildTree();
                                    openFileInTab(out, false);
                                } catch (IOException e) {
                                    Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
                                }
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                })
                .show();
    }

    private void showFileContextMenu(File file) {
        if (file.isDirectory()) {
            String[] opts = {"Create Folder", "New Java File", "New XML File", "Rename", "Duplicate", "Delete"};
            new MaterialAlertDialogBuilder(this)
                    .setTitle(file.getName() + "/")
                    .setItems(opts, (d, which) -> {
                        switch (which) {
                            case 0: showCreateFolderDialog(file); break;
                            case 1: showNewFileDialog(".java", file); break;
                            case 2: showNewFileDialog(".xml", file); break;
                            case 3: showRenameFileDialog(file); break;
                            case 4: showDuplicateFileDialog(file); break;
                            case 5: confirmDeleteFile(file); break;
                        }
                    })
                    .show();
        } else {
            String[] opts = {"Open in Editor", "Rename", "Duplicate", "Copy to...", "Move to...", "Delete"};
            new MaterialAlertDialogBuilder(this)
                    .setTitle(file.getName())
                    .setItems(opts, (d, which) -> {
                        switch (which) {
                            case 0:
                                openFileInTab(file, false);
                                drawerLayout.closeDrawer(GravityCompat.START);
                                break;
                            case 1: showRenameFileDialog(file); break;
                            case 2: showDuplicateFileDialog(file); break;
                            case 3: showCopyOrMoveDialog(file, false); break;
                            case 4: showCopyOrMoveDialog(file, true); break;
                            case 5: confirmDeleteFile(file); break;
                        }
                    })
                    .show();
        }
    }

    private void showRenameFileDialog(File file) {
        EditText et = new EditText(this);
        et.setText(file.getName());
        new MaterialAlertDialogBuilder(this)
                .setTitle("Rename")
                .setView(et)
                .setPositiveButton("Rename", (d, w) -> {
                    String next = et.getText().toString().trim();
                    if (next.isEmpty()) return;
                    File target = new File(file.getParentFile(), next);
                    if (file.renameTo(target)) {
                        closeTabByPath(file.getAbsolutePath());
                        treeAdapter.rebuildTree();
                        if (target.isFile()) openFileInTab(target, false);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showDuplicateFileDialog(File file) {
        EditText et = new EditText(this);
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        et.setText(dot > 0 ? name.substring(0, dot) + "_copy" + name.substring(dot) : name + "_copy");
        new MaterialAlertDialogBuilder(this)
                .setTitle("Duplicate")
                .setView(et)
                .setPositiveButton("Duplicate", (d, w) -> {
                    try {
                        File target = new File(file.getParentFile(), et.getText().toString().trim());
                        if (file.isDirectory()) {
                            FileUtils.copyDirectory(file, target);
                        } else {
                            FileUtils.writeText(target, FileUtils.readText(file));
                        }
                        treeAdapter.rebuildTree();
                    } catch (IOException e) {
                        Toast.makeText(this, "Duplicate failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showCopyOrMoveDialog(File file, boolean move) {
        List<File> dirs = new ArrayList<>();
        collectDirectoriesRecursive(projectDir, dirs);
        String[] labels = new String[dirs.size()];
        String rootPrefix = projectDir.getAbsolutePath() + "/";
        for (int i = 0; i < dirs.size(); i++) {
            String p = dirs.get(i).getAbsolutePath();
            labels[i] = p.startsWith(rootPrefix) ? p.substring(rootPrefix.length()) : "/";
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle((move ? "Move " : "Copy ") + file.getName() + " to...")
                .setItems(labels, (d, which) -> {
                    File destDir = dirs.get(which);
                    File dest = new File(destDir, file.getName());
                    try {
                        if (dest.equals(file)) return;
                        byte[] bytes = FileUtils.readBytes(file);
                        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(dest)) {
                            fos.write(bytes);
                        }
                        if (move) {
                            closeTabByPath(file.getAbsolutePath());
                            file.delete();
                        }
                        treeAdapter.rebuildTree();
                        openFileInTab(dest, false);
                    } catch (IOException e) {
                        Toast.makeText(this, (move ? "Move" : "Copy") + " failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void collectDirectoriesRecursive(File dir, List<File> out) {
        if (!dir.isDirectory() || "build".equals(dir.getName())) return;
        out.add(dir);
        File[] children = dir.listFiles();
        if (children != null) {
            for (File c : children) {
                if (c.isDirectory() && !"build".equals(c.getName())) {
                    collectDirectoriesRecursive(c, out);
                }
            }
        }
    }

    private void confirmDeleteFile(File file) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Delete " + file.getName() + "?")
                .setMessage(file.isDirectory() ? "This will delete the folder and all files inside it." : "Remove this file from the project?")
                .setPositiveButton("Delete", (d, w) -> {
                    closeTabByPath(file.getAbsolutePath());
                    FileUtils.deleteRecursive(file);
                    treeAdapter.rebuildTree();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void closeTabByPath(String path) {
        for (int i = openTabs.size() - 1; i >= 0; i--) {
            if (openTabs.get(i).getPath().equals(path)) {
                openTabs.remove(i);
                tabsAdapter.notifyDataSetChanged();
                if (openTabs.isEmpty()) {
                    activeTabIndex = -1;
                    codeEditor.loadContent("", EditorTab.FileType.OTHER);
                } else {
                    selectTab(Math.min(i, openTabs.size() - 1));
                }
            }
        }
    }
}
