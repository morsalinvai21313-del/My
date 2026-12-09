package com.example;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import com.android.apksig.ApkVerifier;
import com.example.ide.builder.BuildCancellationToken;
import com.example.ide.builder.BuildPipeline;
import com.example.ide.designer.XmlLayoutCodec;
import com.example.ide.editor.AutocompleteHelper;
import com.example.ide.editor.CodeFormatter;
import com.example.ide.editor.CompletionItem;
import com.example.ide.editor.LiveSyntaxValidator;
import com.example.ide.editor.ProjectSourceIndex;
import com.example.ide.model.BuildIssue;
import com.example.ide.model.BuildProgress;
import com.example.ide.model.BuildResult;
import com.example.ide.model.EditorTab;
import com.example.ide.model.LayoutNode;
import com.example.ide.model.ProjectConfig;
import com.example.ide.model.ProjectTemplate;
import com.example.ide.project.FileUtils;
import com.example.ide.project.ProjectManager;
import com.example.ide.ui.DashboardActivity;
import com.example.ide.ui.NewProjectWizardActivity;
import com.example.ide.ui.OpenProjectActivity;

import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * DroidForge Studio V3 Acceptance Test Suite (Tests A–K + ECJ ART compatibility verification).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h740dp-xxhdpi")
public class DroidForgeBuildPipelineTest {

    @Test
    public void ecjCompilerHasNoUnsupportedSourceVersionOrModuleReferences() throws Exception {
        Class<?> ecjFs = Class.forName("org.eclipse.jdt.internal.compiler.batch.FileSystem");
        Class<?> ecjMain = Class.forName("org.eclipse.jdt.internal.compiler.batch.Main");
        Assert.assertNotNull(ecjFs);
        Assert.assertNotNull(ecjMain);

        for (Class<?> cls : new Class<?>[]{ecjFs, ecjMain}) {
            String res = "/" + cls.getName().replace('.', '/') + ".class";
            try (InputStream in = cls.getResourceAsStream(res)) {
                Assert.assertNotNull("Missing class resource for " + cls.getName(), in);
                byte[] bytes = in.readAllBytes();
                String poolAscii = new String(bytes, StandardCharsets.ISO_8859_1);
                Assert.assertFalse("ECJ must not reference javax/lang/model/SourceVersion: " + cls.getName(),
                        poolAscii.contains("javax/lang/model/SourceVersion"));
                Assert.assertFalse("ECJ must not reference java/lang/module: " + cls.getName(),
                        poolAscii.contains("java/lang/module"));
            }
        }
    }

    @Test
    public void testAandB_newProjectWizardAndGeneratedEmptyActivityFiles() {
        NewProjectWizardActivity wizard = Robolectric.buildActivity(NewProjectWizardActivity.class).setup().get();
        Assert.assertEquals(View.VISIBLE, wizard.findViewById(R.id.rvWizardTemplates).getVisibility());

        // Step 1 -> Step 2
        wizard.findViewById(R.id.btnWizardNext).performClick();
        Assert.assertEquals(View.VISIBLE, wizard.findViewById(R.id.stepWizardInfo).getVisibility());

        // Step 2 -> Step 3
        wizard.findViewById(R.id.btnWizardNext).performClick();
        Assert.assertEquals(View.VISIBLE, wizard.findViewById(R.id.stepWizardOptions).getVisibility());

        // Step 3 -> Step 4
        wizard.findViewById(R.id.btnWizardNext).performClick();
        Assert.assertEquals(View.VISIBLE, wizard.findViewById(R.id.stepWizardReview).getVisibility());

        // Step 4 -> Create Project
        wizard.findViewById(R.id.btnWizardNext).performClick();
        Intent next = Shadows.shadowOf(wizard).getNextStartedActivity();
        Assert.assertNotNull("Wizard should open IdeWorkspaceActivity after creation", next);
        String createdPath = next.getStringExtra("project_path");
        Assert.assertNotNull(createdPath);

        File dir = new File(createdPath);
        Assert.assertTrue(new File(dir, "app/src/main/AndroidManifest.xml").exists());
        Assert.assertTrue(new File(dir, "app/src/main/res/layout/activity_main.xml").exists());
        Assert.assertTrue(new File(dir, "app/src/main/res/values/strings.xml").exists());
        Assert.assertTrue(new File(dir, "app/build.gradle").exists());
        Assert.assertTrue(new File(dir, "app/src/main/java/com/droidforge/myandroidapp/MainActivity.java").exists());
    }

    @Test
    public void testCtoF_allEightTemplatesBuildIntoSignedVerifiedApksAndArscAligned() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        Assert.assertEquals("DroidForge", context.getString(R.string.app_name));
        ProjectManager pm = new ProjectManager(context);
        BuildPipeline pipeline = new BuildPipeline(context);

        for (ProjectTemplate tpl : ProjectTemplate.values()) {
            String slug = tpl.id.replace("_", "");
            ProjectConfig cfg = pm.createProject(
                    "App_" + tpl.name(),
                    "com.test." + slug,
                    tpl,
                    24, 34, 1, "1.0.0"
            );

            List<String> observedStages = new ArrayList<>();
            BuildResult result = pipeline.buildApkSync(cfg, false, false, null, null, null, null,
                    new BuildCancellationToken(), new BuildPipeline.BuildCallback() {
                        @Override public void onProgress(int percent, String stage) {}
                        @Override public void onLog(String line, boolean isError) {}
                        @Override public void onComplete(BuildResult result) {}
                        @Override
                        public void onStageUpdate(BuildProgress p) {
                            if (!observedStages.contains(p.stageName)) {
                                observedStages.add(p.stageName);
                            }
                        }
                    });

            Assert.assertTrue("Template " + tpl.name() + " APK build failed: "
                    + result.getSummaryMessage() + " logs=" + result.getLogs(), result.isSuccess());
            Assert.assertTrue("Template " + tpl.name() + " APK not verified", result.isVerified());

            if (tpl == ProjectTemplate.EMPTY_ACTIVITY) {
                Assert.assertTrue(observedStages.contains("Project Validation"));
                Assert.assertTrue(observedStages.contains("Dependency Resolution"));
                Assert.assertTrue(observedStages.contains("Resource Processing"));
                Assert.assertTrue(observedStages.contains("Manifest Processing"));
                Assert.assertTrue(observedStages.contains("Java Compilation"));
                Assert.assertTrue(observedStages.contains("DEX Generation"));
                Assert.assertTrue(observedStages.contains("APK Packaging"));
                Assert.assertTrue(observedStages.contains("APK Signing"));
                Assert.assertTrue(observedStages.contains("APK Verification"));
                Assert.assertTrue(observedStages.contains("Build Completed"));
            }

            File apk = result.getApkFile();
            Assert.assertNotNull(apk);
            Assert.assertTrue(apk.exists() && apk.length() > 1024);

            try (ZipFile zf = new ZipFile(apk)) {
                Assert.assertNotNull(zf.getEntry("AndroidManifest.xml"));
                ZipEntry arsc = zf.getEntry("resources.arsc");
                Assert.assertNotNull(arsc);
                Assert.assertEquals(ZipEntry.STORED, arsc.getMethod());
                Assert.assertNotNull(zf.getEntry("classes.dex"));
                Assert.assertNotNull(zf.getEntry("res/layout/activity_main.xml"));
            }

            ApkVerifier.Result sigResult = new ApkVerifier.Builder(apk).build().verify();
            Assert.assertTrue("Expected valid APK signature for " + tpl.name(), sigResult.isVerified());
        }
    }

    @Test
    public void testGtoH_zipImportOpenDirectoryAndConfigUpdateWork() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        ProjectManager pm = new ProjectManager(context);
        ProjectConfig cfg = pm.createProject("ExportSourceApp", "com.test.exportsource",
                ProjectTemplate.EMPTY_ACTIVITY, 24, 34, 1, "1.0");

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        pm.exportProjectZip(cfg, baos);
        ProjectConfig imported = pm.importProjectZip(new ByteArrayInputStream(baos.toByteArray()), "ImportedFromZip");
        Assert.assertNotNull(imported);
        Assert.assertEquals("com.test.exportsource", imported.getPackageName());

        // Reject invalid folder cleanly
        File invalidDir = new File(context.getCacheDir(), "not_an_android_project");
        invalidDir.mkdirs();
        FileUtils.writeText(new File(invalidDir, "readme.txt"), "hello");
        Assert.assertNotNull(ProjectManager.validateAndroidProjectDirectory(invalidDir));
        FileUtils.deleteRecursive(invalidDir);

        // Open existing directory, edit Java & config, and rebuild
        ProjectConfig reopened = pm.openExistingDirectory(new File(imported.getProjectPath()), false);
        String oldPkg = reopened.getPackageName();
        reopened.setPackageName("com.test.refactored");
        reopened.setAppName("RefactoredApp");
        reopened.setVersionCode(2);
        pm.applyConfigurationUpdates(reopened, oldPkg);

        File movedMain = new File(reopened.getProjectPath(),
                "app/src/main/java/com/test/refactored/MainActivity.java");
        Assert.assertTrue("Refactored MainActivity.java missing", movedMain.exists());

        BuildResult rebuilt = new BuildPipeline(context).buildApkSync(
                reopened, false, null, null, null, null, null);
        Assert.assertTrue("Refactored project build failed: " + rebuilt.getSummaryMessage(), rebuilt.isSuccess());
    }

    @Test
    public void testIandJ_dashboardCardsAndNavigationButtonsWork() {
        DashboardActivity activity = Robolectric.buildActivity(DashboardActivity.class).setup().get();
        int[] cardIds = {
                R.id.btnToolJavaEditor, R.id.btnToolXmlDesigner, R.id.btnToolBuildApk,
                R.id.btnToolResources, R.id.btnToolManifest, R.id.btnToolProjectCfg
        };
        int[] labelIds = {
                R.id.tvToolJavaLabel, R.id.tvToolDesignerLabel, R.id.tvToolBuildLabel,
                R.id.tvToolResourcesLabel, R.id.tvToolManifestLabel, R.id.tvToolConfigLabel
        };
        String[] expected = {
                "Java Editor", "XML Designer", "Build APK",
                "Resources", "Manifest", "Project Config"
        };
        for (int i = 0; i < cardIds.length; i++) {
            View card = activity.findViewById(cardIds[i]);
            TextView label = activity.findViewById(labelIds[i]);
            Assert.assertNotNull("Card missing for index " + i, card);
            Assert.assertNotNull("Label missing for index " + i, label);
            Assert.assertEquals(expected[i], label.getText().toString());
            Assert.assertEquals(2, label.getMaxLines());
        }

        activity.findViewById(R.id.btnDashNewProject).performClick();
        Intent wizardIntent = Shadows.shadowOf(activity).getNextStartedActivity();
        Assert.assertNotNull(wizardIntent);
        Assert.assertEquals(NewProjectWizardActivity.class.getName(),
                wizardIntent.getComponent().getClassName());

        activity.findViewById(R.id.btnDashOpenExisting).performClick();
        Intent openIntent = Shadows.shadowOf(activity).getNextStartedActivity();
        Assert.assertNotNull(openIntent);
        Assert.assertEquals(OpenProjectActivity.class.getName(),
                openIntent.getComponent().getClassName());
    }

    @Test
    public void testK_buildDiagnosticsCategorizeJavaXmlDependencyAndSupportCancel() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        ProjectManager pm = new ProjectManager(context);
        ProjectConfig cfg = pm.createProject(
                "BrokenJavaApp",
                "com.test.brokenapp",
                ProjectTemplate.EMPTY_ACTIVITY,
                24, 34, 1, "1.0"
        );

        BuildPipeline pipeline = new BuildPipeline(context);
        BuildCancellationToken cancelToken = new BuildCancellationToken();
        cancelToken.cancel("Unit test abort");
        BuildResult cancelledRes = pipeline.buildApkSync(cfg, false, false, null, null, null, null, cancelToken, null);
        Assert.assertFalse(cancelledRes.isSuccess());
        Assert.assertTrue(cancelledRes.isCancelled());

        // Inject real Java syntax error
        File mainJava = new File(cfg.getProjectPath(), "app/src/main/java/com/test/brokenapp/MainActivity.java");
        FileUtils.writeText(mainJava, "package com.test.brokenapp;\npublic class MainActivity { broken_token; }\n");
        BuildResult failedRes = pipeline.buildApkSync(cfg, false, true, null, null, null, null,
                new BuildCancellationToken(), null);
        Assert.assertFalse(failedRes.isSuccess());
        Assert.assertTrue("Expected Java error issue", failedRes.getErrorCount() >= 1);
        BuildIssue firstErr = failedRes.getIssues().get(0);
        Assert.assertEquals(BuildIssue.Category.JAVA, firstErr.getCategory());
        Assert.assertEquals("Java Error", firstErr.getErrorTypeLabel());
        Assert.assertTrue(firstErr.getCompilerInfo().contains("ECJ"));
        Assert.assertTrue(firstErr.getLineNumber() > 0);
        Assert.assertFalse(firstErr.getExplanation().isEmpty());

        // Inject invalid external dependency to check Dependency Error reporting
        cfg.getDependencies().add("libs/missing-lib.jar");
        pm.saveProjectConfig(cfg);
        BuildResult depFail = pipeline.buildApkSync(cfg, false, true, null, null, null, null,
                new BuildCancellationToken(), null);
        Assert.assertFalse(depFail.isSuccess());
        Assert.assertEquals(BuildIssue.Category.DEPENDENCY, depFail.getIssues().get(0).getCategory());
        Assert.assertEquals("Dependency Error", depFail.getIssues().get(0).getErrorTypeLabel());
    }

    @Test
    public void contextAwareJavaAndXmlAutocompleteWithDynamicResources() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        ProjectManager pm = new ProjectManager(context);
        ProjectConfig cfg = pm.createProject(
                "AutoApp",
                "com.test.autoapp",
                ProjectTemplate.EMPTY_ACTIVITY,
                24, 34, 1, "1.0"
        );
        File projDir = new File(cfg.getProjectPath());

        String javaSrc1 = "package com.test.autoapp;\npublic class MainActivity {\n  TextVi";
        AutocompleteHelper.CompletionResult r1 = AutocompleteHelper.getCompletions(
                context, projDir, javaSrc1, javaSrc1.length(), false);
        boolean foundTextView = false;
        for (CompletionItem it : r1.items) {
            if ("TextView".equals(it.insertText)) {
                foundTextView = true;
                Assert.assertEquals("android.widget.TextView", it.requiredImport);
                break;
            }
        }
        Assert.assertTrue("Expected TextView completion", foundTextView);

        String javaSrc2 = "package com.test.autoapp;\npublic class MainActivity { void a() { findView";
        AutocompleteHelper.CompletionResult r2 = AutocompleteHelper.getCompletions(
                context, projDir, javaSrc2, javaSrc2.length(), false);
        Assert.assertTrue(r2.parameterHint.contains("findViewById"));

        String javaSrc3 = "import android.";
        AutocompleteHelper.CompletionResult r3 = AutocompleteHelper.getCompletions(
                context, projDir, javaSrc3, javaSrc3.length(), false);
        boolean foundWidgetPkg = false;
        for (CompletionItem it : r3.items) {
            if ("widget.".equals(it.insertText)) { foundWidgetPkg = true; break; }
        }
        Assert.assertTrue("Expected real android.widget subpackage from android-36.jar", foundWidgetPkg);

        String javaSrc4 = "import android.widget.TextView;\nclass A { void f() { TextView tv = null; tv.setT";
        AutocompleteHelper.CompletionResult r4 = AutocompleteHelper.getCompletions(
                context, projDir, javaSrc4, javaSrc4.length(), false);
        boolean foundSetText = false;
        for (CompletionItem it : r4.items) {
            if (it.label.startsWith("setText(")) { foundSetText = true; break; }
        }
        Assert.assertTrue("Expected real setText method on TextView variable", foundSetText);

        String xmlSrc1 = "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:layout_";
        AutocompleteHelper.CompletionResult x1 = AutocompleteHelper.getCompletions(
                context, projDir, xmlSrc1, xmlSrc1.length(), true);
        boolean hasLayoutWidth = false;
        for (CompletionItem it : x1.items) {
            if ("android:layout_width".equals(it.label)) { hasLayoutWidth = true; break; }
        }
        Assert.assertTrue("Expected android:layout_width attribute suggestion", hasLayoutWidth);

        File newDrawable = new File(projDir, "app/src/main/res/drawable/custom_hero_art.png");
        newDrawable.getParentFile().mkdirs();
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(newDrawable)) {
            fos.write(new byte[]{1, 2, 3, 4});
        }
        String xmlSrc2 = "<ImageView android:src=\"@drawable/custom";
        AutocompleteHelper.CompletionResult x2 = AutocompleteHelper.getCompletions(
                context, projDir, xmlSrc2, xmlSrc2.length(), true);
        boolean hasCustomDrawable = false;
        for (CompletionItem it : x2.items) {
            if ("@drawable/custom_hero_art".equals(it.insertText)) { hasCustomDrawable = true; break; }
        }
        Assert.assertTrue("Expected imported @drawable/custom_hero_art suggestion", hasCustomDrawable);

        String refSrc = "setContentView(R.layout.activity_main);";
        ProjectSourceIndex.DefinitionTarget def = ProjectSourceIndex.findDefinition(
                context, projDir, null, refSrc, refSrc.indexOf("activity_main") + 2);
        Assert.assertNotNull(def);
        Assert.assertNotNull(def.file);
        Assert.assertEquals("activity_main.xml", def.file.getName());

        List<BuildIssue> xmlErrs = LiveSyntaxValidator.validate(
                new File(projDir, "app/src/main/res/layout/activity_main.xml"),
                EditorTab.FileType.XML_LAYOUT,
                "<LinearLayout><TextView></LinearLayout>",
                projDir);
        Assert.assertFalse("Expected live XML mismatch detection", xmlErrs.isEmpty());
        Assert.assertEquals("XML Error", xmlErrs.get(0).getErrorTypeLabel());
    }

    @Test
    public void xmlLayoutCodecRoundTripAndFormatterWork() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                + "    android:layout_width=\"match_parent\"\n"
                + "    android:layout_height=\"match_parent\"\n"
                + "    android:orientation=\"vertical\">\n"
                + "    <Button android:id=\"@+id/btnOk\" android:layout_width=\"wrap_content\" android:layout_height=\"wrap_content\" android:text=\"OK\" />\n"
                + "</LinearLayout>";
        LayoutNode root = XmlLayoutCodec.parse(xml);
        Assert.assertEquals("LinearLayout", root.getTagName());
        Assert.assertEquals(1, root.getChildren().size());
        String serialized = XmlLayoutCodec.serialize(root);
        Assert.assertTrue(serialized.contains("@+id/btnOk"));

        String formattedJava = CodeFormatter.formatJava("public class A{void x(){int y=1;}}", 4);
        Assert.assertTrue(formattedJava.contains("    void x()"));
    }
}
