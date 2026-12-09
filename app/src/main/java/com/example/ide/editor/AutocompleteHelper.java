package com.example.ide.editor;

import android.content.Context;

import com.example.ide.builder.AndroidAttrRegistry;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Context-aware Java, Android SDK, and XML attribute/resource autocomplete engine.
 * Backed dynamically by assets/sdk/android-36.jar, AndroidAttrRegistry, and project res/ & java/.
 */
public final class AutocompleteHelper {

    public static class CompletionResult {
        public final List<CompletionItem> items = new ArrayList<>();
        public final int replaceStart;
        public final int replaceEnd;
        public String parameterHint = "";

        public CompletionResult(int replaceStart, int replaceEnd) {
            this.replaceStart = replaceStart;
            this.replaceEnd = replaceEnd;
        }
    }

    private static final List<String> JAVA_KEYWORDS = Arrays.asList(
            "public", "private", "protected", "class", "interface", "extends", "implements",
            "void", "return", "new", "if", "else", "for", "while", "switch", "case", "break",
            "try", "catch", "finally", "throw", "throws", "static", "final", "boolean", "int",
            "String", "true", "false", "null", "super", "this", "@Override"
    );

    private static final List<String> XML_TAGS = Arrays.asList(
            "LinearLayout", "RelativeLayout", "FrameLayout", "ScrollView", "ConstraintLayout",
            "TextView", "Button", "EditText", "ImageView", "CheckBox", "Switch", "ProgressBar",
            "RecyclerView", "CardView", "View", "androidx.cardview.widget.CardView"
    );

    private static final List<String> CORE_XML_ATTRS = Arrays.asList(
            "layout_width", "layout_height", "id", "orientation", "text", "textSize",
            "textColor", "background", "padding", "paddingHorizontal", "paddingVertical",
            "layout_margin", "layout_marginTop", "layout_marginBottom", "layout_marginStart",
            "layout_marginEnd", "layout_gravity", "layout_weight", "gravity", "src",
            "hint", "visibility", "elevation", "clickable", "enabled", "maxLines", "ellipsize"
    );

    private AutocompleteHelper() {}

    public static List<String> getSuggestions(String token, boolean isXml, File projectDir) {
        return getSuggestions(null, token, isXml, projectDir);
    }

    public static List<String> getSuggestions(Context context, String token, boolean isXml, File projectDir) {
        if (token == null || token.isEmpty()) return Collections.emptyList();
        CompletionResult res = getCompletions(context, projectDir, token, token.length(), isXml);
        List<String> out = new ArrayList<>();
        for (CompletionItem item : res.items) {
            out.add(item.insertText);
            if (out.size() >= 14) break;
        }
        return out;
    }

    public static CompletionResult getCompletions(Context context, File projectDir,
                                                  String fullText, int cursorPos, boolean isXml) {
        if (fullText == null) fullText = "";
        int pos = Math.max(0, Math.min(cursorPos, fullText.length()));
        return isXml
                ? computeXmlCompletions(context, projectDir, fullText, pos)
                : computeJavaCompletions(context, projectDir, fullText, pos);
    }

    private static CompletionResult computeJavaCompletions(Context context, File projectDir,
                                                           String text, int pos) {
        // Compute parameter hint if cursor is inside method(...) call
        String paramHint = detectParameterHint(context, text, pos);

        // Scan backward across identifier/dot chain: e.g., "android.wid" or "tv.setT" or "R.id.tv" or "TextVi"
        int start = pos;
        while (start > 0) {
            char c = text.charAt(start - 1);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '@') start--;
            else break;
        }
        String chain = text.substring(start, pos);
        int lastDot = chain.lastIndexOf('.');

        if (lastDot >= 0) {
            String qualifier = chain.substring(0, lastDot);
            String memberPrefix = chain.substring(lastDot + 1);
            int replaceStart = start + lastDot + 1;
            CompletionResult res = new CompletionResult(replaceStart, pos);
            res.parameterHint = paramHint;

            // Case 1: Package / import prefix like "android." or "android.widget."
            if (qualifier.equals("android") || qualifier.equals("java") || qualifier.equals("javax")
                    || qualifier.equals("androidx") || qualifier.startsWith("android.")
                    || qualifier.startsWith("java.") || qualifier.startsWith("androidx.")) {
                if (context != null) {
                    List<String> pkgs = SdkClassIndex.getSubpackagesAndClasses(context, qualifier + "." + memberPrefix);
                    for (String p : pkgs) {
                        String shortSegment = p.endsWith(".")
                                ? p.substring(p.lastIndexOf('.', p.length() - 2) + 1, p.length() - 1)
                                : p.substring(p.lastIndexOf('.') + 1);
                        if (p.endsWith(".")) {
                            res.items.add(new CompletionItem(CompletionItem.Kind.PACKAGE,
                                    shortSegment, shortSegment + ".", p, null, 0));
                        } else {
                            res.items.add(new CompletionItem(CompletionItem.Kind.CLASS,
                                    shortSegment, shortSegment, qualifier, null, 0));
                        }
                    }
                }
                if (!res.items.isEmpty()) return res;
            }

            // Case 2: R.* resources from project
            ProjectSourceIndex.ResourceIndex resIdx = ProjectSourceIndex.scanResources(projectDir);
            if ("R".equals(qualifier)) {
                for (String sub : Arrays.asList("id", "layout", "string", "drawable", "color", "dimen", "menu")) {
                    if (sub.startsWith(memberPrefix.toLowerCase())) {
                        res.items.add(new CompletionItem(CompletionItem.Kind.FIELD, sub, sub + ".", "R." + sub, null, 0));
                    }
                }
                return res;
            }
            if (qualifier.startsWith("R.")) {
                String rType = qualifier.substring(2);
                Set<String> pool = Collections.emptySet();
                if ("id".equals(rType)) pool = resIdx.ids;
                else if ("layout".equals(rType)) pool = resIdx.layouts;
                else if ("string".equals(rType)) pool = resIdx.strings;
                else if ("drawable".equals(rType)) pool = resIdx.drawables;
                else if ("color".equals(rType)) pool = resIdx.colors;
                else if ("dimen".equals(rType)) pool = resIdx.dimens;
                else if ("menu".equals(rType)) pool = resIdx.menus;

                String pLow = memberPrefix.toLowerCase();
                for (String name : pool) {
                    if (name.toLowerCase().contains(pLow)) {
                        res.items.add(new CompletionItem(CompletionItem.Kind.RESOURCE,
                                name, name, "R." + rType, null, 0));
                    }
                }
                return res;
            }

            // Case 3: Receiver variable or Class member lookup via SdkClassIndex
            List<String> imports = ProjectSourceIndex.extractImports(text);
            Map<String, String> vars = ProjectSourceIndex.extractDeclaredVariables(text);
            String typeName = vars.getOrDefault(qualifier, qualifier);
            String fqn = context != null ? SdkClassIndex.resolveFirstFqn(context, typeName, imports) : null;
            if (fqn != null) {
                List<SdkClassIndex.MemberInfo> members = SdkClassIndex.getClassMembers(context, fqn);
                String mLow = memberPrefix.toLowerCase();
                for (SdkClassIndex.MemberInfo m : members) {
                    if (mLow.isEmpty() || m.name.toLowerCase().startsWith(mLow)) {
                        if (m.isMethod) {
                            boolean hasArgs = !m.paramList.isEmpty();
                            String insert = m.name + (hasArgs ? "()" : "();");
                            int cursorOff = hasArgs ? -1 : 0;
                            res.items.add(new CompletionItem(CompletionItem.Kind.METHOD,
                                    m.signature, insert, m.returnType, null, cursorOff));
                        } else {
                            res.items.add(new CompletionItem(CompletionItem.Kind.FIELD,
                                    m.name, m.name, m.returnType, null, 0));
                        }
                        if (res.items.size() >= 18) break;
                    }
                }
            }
            return res;
        }

        // Plain identifier prefix (e.g. "TextVi", "findView", "btn")
        CompletionResult res = new CompletionResult(start, pos);
        res.parameterHint = paramHint;
        if (chain.isEmpty()) return res;
        String lower = chain.toLowerCase();
        Set<String> seenLabels = new LinkedHashSet<>();

        // 1. Local variables & fields in file
        Map<String, String> vars = ProjectSourceIndex.extractDeclaredVariables(text);
        for (Map.Entry<String, String> v : vars.entrySet()) {
            if (v.getKey().toLowerCase().startsWith(lower) && seenLabels.add(v.getKey())) {
                res.items.add(new CompletionItem(CompletionItem.Kind.VARIABLE,
                        v.getKey(), v.getKey(), v.getValue(), null, 0));
            }
        }

        // 2. Declared methods & inherited Activity methods (e.g. findViewById, setContentView)
        for (String m : ProjectSourceIndex.extractDeclaredMethodNames(text)) {
            if (m.toLowerCase().startsWith(lower) && seenLabels.add(m + "()")) {
                res.items.add(new CompletionItem(CompletionItem.Kind.METHOD, m + "()", m + "()", "local method", null, -1));
            }
        }
        if ("findviewbyid".startsWith(lower)) {
            res.items.add(new CompletionItem(CompletionItem.Kind.METHOD,
                    "findViewById(int id)", "findViewById(R.id.)", "View • Activity", null, -1));
            res.parameterHint = "findViewById(int id) : <T extends View>";
        }
        if ("setcontentview".startsWith(lower)) {
            res.items.add(new CompletionItem(CompletionItem.Kind.METHOD,
                    "setContentView(int layoutResID)", "setContentView(R.layout.activity_main);", "void • Activity", null, 0));
        }

        // 3. Android SDK classes from android-36.jar (with auto-import metadata!)
        if (context != null) {
            List<String> existingImports = ProjectSourceIndex.extractImports(text);
            List<String> fqns = SdkClassIndex.searchClassesByPrefix(context, chain);
            for (String fqn : fqns) {
                int dot = fqn.lastIndexOf('.');
                String pkg = fqn.substring(0, dot);
                String simple = fqn.substring(dot + 1);
                boolean alreadyImported = pkg.equals("java.lang")
                        || existingImports.contains(fqn)
                        || existingImports.contains(pkg + ".*");
                String reqImport = alreadyImported ? null : fqn;
                if (seenLabels.add(fqn)) {
                    res.items.add(new CompletionItem(CompletionItem.Kind.CLASS,
                            simple, simple, pkg, reqImport, 0));
                }
                if (res.items.size() >= 18) break;
            }
        }

        // 4. Java keywords
        for (String kw : JAVA_KEYWORDS) {
            if (kw.toLowerCase().startsWith(lower) && seenLabels.add("KW:" + kw)) {
                res.items.add(new CompletionItem(CompletionItem.Kind.KEYWORD, kw, kw + " ", "keyword", null, 0));
            }
        }

        return res;
    }

    private static CompletionResult computeXmlCompletions(Context context, File projectDir,
                                                          String text, int pos) {
        ProjectSourceIndex.ResourceIndex resIdx = ProjectSourceIndex.scanResources(projectDir);

        // Check if cursor is inside an attribute value quote: android:attr="prefix
        int lineStart = text.lastIndexOf('\n', Math.max(0, pos - 1)) + 1;
        String beforeOnLine = text.substring(lineStart, pos);

        // Case A: Resource reference @drawable/..., @string/..., @id/...
        int atPos = Math.max(beforeOnLine.lastIndexOf('@'), beforeOnLine.lastIndexOf('"'));
        Matcher quoteAttr = Pattern.compile("([a-zA-Z0-9_:-]+)\\s*=\\s*\"([^\"]*)$").matcher(beforeOnLine);
        if (quoteAttr.find()) {
            String attrName = quoteAttr.group(1);
            String valPrefix = quoteAttr.group(2);
            int valStart = lineStart + quoteAttr.start(2);
            CompletionResult res = new CompletionResult(valStart, pos);

            if (valPrefix.startsWith("@")) {
                addXmlResourceSuggestions(valPrefix, resIdx, res);
                return res;
            }

            String lowVal = valPrefix.toLowerCase();
            if (attrName.endsWith("layout_width") || attrName.endsWith("layout_height")) {
                for (String opt : Arrays.asList("match_parent", "wrap_content", "0dp", "48dp", "120dp", "200dp")) {
                    if (opt.startsWith(lowVal)) {
                        res.items.add(new CompletionItem(CompletionItem.Kind.XML_VALUE, opt, opt, "size", null, 0));
                    }
                }
                return res;
            } else if (attrName.endsWith("orientation")) {
                for (String opt : Arrays.asList("vertical", "horizontal")) {
                    if (opt.startsWith(lowVal)) {
                        res.items.add(new CompletionItem(CompletionItem.Kind.XML_VALUE, opt, opt, "orientation", null, 0));
                    }
                }
                return res;
            } else if (attrName.endsWith("gravity")) {
                for (String opt : Arrays.asList("center", "center_vertical", "center_horizontal", "start", "end", "top", "bottom")) {
                    if (opt.startsWith(lowVal)) {
                        res.items.add(new CompletionItem(CompletionItem.Kind.XML_VALUE, opt, opt, "gravity", null, 0));
                    }
                }
                return res;
            } else if (attrName.endsWith("visibility")) {
                for (String opt : Arrays.asList("visible", "invisible", "gone")) {
                    if (opt.startsWith(lowVal)) {
                        res.items.add(new CompletionItem(CompletionItem.Kind.XML_VALUE, opt, opt, "visibility", null, 0));
                    }
                }
                return res;
            } else if (attrName.endsWith("src") || attrName.endsWith("drawableStart") || attrName.endsWith("icon")) {
                addXmlResourceSuggestions("@drawable/" + valPrefix, resIdx, res);
                return res;
            } else if (attrName.endsWith("text") || attrName.endsWith("hint") || attrName.endsWith("title")) {
                addXmlResourceSuggestions("@string/" + valPrefix, resIdx, res);
                return res;
            } else if (attrName.endsWith("Color") || attrName.endsWith("background") || attrName.endsWith("Tint")) {
                addXmlResourceSuggestions("@color/" + valPrefix, resIdx, res);
                addXmlResourceSuggestions("@drawable/" + valPrefix, resIdx, res);
                for (String hex : Arrays.asList("#38BDF8", "#10B981", "#0B111E", "#131B2E", "#F1F5F9", "#FFFFFF")) {
                    res.items.add(new CompletionItem(CompletionItem.Kind.XML_VALUE, hex, hex, "color", null, 0));
                }
                return res;
            }
        }

        // Case B: Token extraction for <Tag, @res/..., or android:attr
        int start = pos;
        while (start > 0) {
            char c = text.charAt(start - 1);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '@' || c == ':' || c == '/' || c == '+' || c == '<' || c == '.') {
                start--;
            } else break;
        }
        String token = text.substring(start, pos);
        CompletionResult res = new CompletionResult(start, pos);

        if (token.startsWith("@")) {
            addXmlResourceSuggestions(token, resIdx, res);
            return res;
        }

        if (token.startsWith("<")) {
            String tagPrefix = token.substring(1).toLowerCase();
            for (String tag : XML_TAGS) {
                if (tag.toLowerCase().contains(tagPrefix)) {
                    res.items.add(new CompletionItem(CompletionItem.Kind.XML_TAG,
                            "<" + tag, "<" + tag + "\n    android:layout_width=\"wrap_content\"\n    android:layout_height=\"wrap_content\" />",
                            "View", null, 0));
                }
            }
            return res;
        }

        // Case C: Android attribute names from AndroidAttrRegistry (1,551 attrs)
        String attrQuery = token.startsWith("android:") ? token.substring("android:".length()) : token;
        String qLow = attrQuery.toLowerCase();
        Set<String> added = new LinkedHashSet<>();

        for (String core : CORE_XML_ATTRS) {
            if (core.toLowerCase().contains(qLow) && added.add(core)) {
                String fullAttr = "android:" + core;
                res.items.add(new CompletionItem(CompletionItem.Kind.XML_ATTR,
                        fullAttr, fullAttr + "=\"\"", "framework attr", null, -1));
            }
        }
        if (context != null && res.items.size() < 20) {
            Map<String, Integer> allAttrs = AndroidAttrRegistry.getAttrMap(context);
            List<String> matching = new ArrayList<>();
            for (String attr : allAttrs.keySet()) {
                if (!added.contains(attr) && attr.toLowerCase().startsWith(qLow)) {
                    matching.add(attr);
                }
            }
            Collections.sort(matching);
            for (String attr : matching) {
                added.add(attr);
                String fullAttr = "android:" + attr;
                res.items.add(new CompletionItem(CompletionItem.Kind.XML_ATTR,
                        fullAttr, fullAttr + "=\"\"", "SDK attr", null, -1));
                if (res.items.size() >= 22) break;
            }
        }
        return res;
    }

    private static void addXmlResourceSuggestions(String prefix, ProjectSourceIndex.ResourceIndex idx, CompletionResult out) {
        String low = prefix.toLowerCase();
        if ("@".equals(low)) {
            for (String dir : Arrays.asList("@drawable/", "@string/", "@color/", "@dimen/", "@layout/", "@+id/", "@id/")) {
                out.items.add(new CompletionItem(CompletionItem.Kind.RESOURCE, dir, dir, "resource type", null, 0));
            }
            return;
        }
        addPrefixedRefs("@drawable/", idx.drawables, low, "drawable", out);
        addPrefixedRefs("@string/", idx.strings, low, "string", out);
        addPrefixedRefs("@color/", idx.colors, low, "color", out);
        addPrefixedRefs("@dimen/", idx.dimens, low, "dimen", out);
        addPrefixedRefs("@layout/", idx.layouts, low, "layout", out);
        addPrefixedRefs("@id/", idx.ids, low, "id", out);
        addPrefixedRefs("@+id/", idx.ids, low, "new id", out);
    }

    private static void addPrefixedRefs(String prefix, Set<String> names, String lowQuery,
                                        String detail, CompletionResult out) {
        String pLow = prefix.toLowerCase();
        if (!pLow.startsWith(lowQuery) && !lowQuery.startsWith(pLow)) return;
        for (String name : names) {
            String full = prefix + name;
            if (full.toLowerCase().startsWith(lowQuery) || full.toLowerCase().contains(lowQuery.replace(pLow, ""))) {
                out.items.add(new CompletionItem(CompletionItem.Kind.RESOURCE, full, full, detail, null, 0));
                if (out.items.size() >= 20) break;
            }
        }
    }

    private static String detectParameterHint(Context context, String text, int pos) {
        int paren = text.lastIndexOf('(', Math.max(0, pos - 1));
        if (paren <= 0) return "";
        int close = text.lastIndexOf(')', Math.max(0, pos - 1));
        if (close > paren) return "";
        int lineStart = text.lastIndexOf('\n', paren) + 1;
        String beforeParen = text.substring(lineStart, paren).trim();
        Matcher m = Pattern.compile("(?:([A-Za-z0-9_]+)\\.)?([A-Za-z_][A-Za-z0-9_]*)$").matcher(beforeParen);
        if (!m.find()) return "";
        String receiver = m.group(1);
        String method = m.group(2);
        if ("findViewById".equals(method)) return "findViewById(int id) : T";
        if ("setContentView".equals(method)) return "setContentView(int layoutResID)";
        if ("makeText".equals(method)) return "Toast.makeText(Context context, CharSequence text, int duration)";
        if (receiver != null && context != null) {
            List<String> imports = ProjectSourceIndex.extractImports(text);
            Map<String, String> vars = ProjectSourceIndex.extractDeclaredVariables(text);
            String typeName = vars.getOrDefault(receiver, receiver);
            String fqn = SdkClassIndex.resolveFirstFqn(context, typeName, imports);
            if (fqn != null) {
                for (SdkClassIndex.MemberInfo mi : SdkClassIndex.getClassMembers(context, fqn)) {
                    if (mi.isMethod && mi.name.equals(method)) {
                        return mi.signature + " : " + mi.returnType;
                    }
                }
            }
        }
        return "";
    }
}
