package com.example.ide.editor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Layout;
import android.text.Spannable;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Toast;

import androidx.appcompat.widget.AppCompatEditText;
import androidx.core.content.res.ResourcesCompat;

import com.example.R;
import com.example.ide.model.BuildIssue;
import com.example.ide.model.EditorTab;
import com.example.ide.settings.IdePreferences;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Custom high-performance Java and XML code editor view featuring:
 * - Pinned line numbers gutter & current line highlight
 * - Java & XML syntax highlighting
 * - Auto-indentation & auto bracket/tag closing
 * - Context-aware autocomplete with auto-import insertion
 * - Reversible code block folding & outline extraction
 * - Undo/Redo history stack, Find/Replace, Go to Line, and error underlining
 */
public class CodeEditorView extends AppCompatEditText {

    public enum Language { JAVA, XML, GRADLE, PLAIN }

    public interface OnEditorStateListener {
        void onTextModified(String newText);
        void onCursorMoved(int line, int column);
        void onAutocompleteTrigger(String token, boolean isXml);
        default void onContextAutocomplete(String fullText, int cursorPos, boolean isXml) {}
    }

    private static final Pattern JAVA_KEYWORDS = Pattern.compile(
            "\\b(abstract|assert|boolean|break|byte|case|catch|char|class|const|continue|default|do|double|else|enum|extends|final|finally|float|for|goto|if|implements|import|instanceof|int|interface|long|native|new|package|private|protected|public|return|short|static|strictfp|super|switch|synchronized|this|throw|throws|transient|try|void|volatile|while|true|false|null)\\b");
    private static final Pattern JAVA_TYPES = Pattern.compile(
            "\\b(String|Activity|AppCompatActivity|Bundle|View|TextView|Button|EditText|ImageView|LinearLayout|RelativeLayout|FrameLayout|ScrollView|RecyclerView|Intent|Toast|Log|Context|Color|Paint|Canvas|List|ArrayList|Map|HashMap|Override)\\b");
    private static final Pattern JAVA_ANNOTATIONS = Pattern.compile("@[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern NUMBERS = Pattern.compile("\\b(0x[0-9a-fA-F]+|\\d+(\\.\\d+)?[fFdDlL]?)\\b");
    private static final Pattern STRINGS = Pattern.compile("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'");
    private static final Pattern JAVA_COMMENTS = Pattern.compile("//[^\\n]*|/\\*[\\s\\S]*?\\*/");

    private static final Pattern XML_TAG = Pattern.compile("</?[A-Za-z0-9_.:-]+|/?>");
    private static final Pattern XML_ATTR = Pattern.compile("\\b([a-zA-Z0-9_-]+:[a-zA-Z0-9_-]+|[a-zA-Z0-9_-]+)(?=\\s*=)");
    private static final Pattern XML_COMMENT = Pattern.compile("<!--[\\s\\S]*?-->");

    private final Paint gutterBgPaint = new Paint();
    private final Paint gutterLinePaint = new Paint();
    private final Paint lineNumberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint currentLinePaint = new Paint();
    private final Paint errorDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint warnDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint errorWavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Language language = Language.JAVA;
    private IdePreferences.SyntaxPalette palette;
    private boolean showLineNumbers = true;
    private boolean autoCloseBrackets = true;
    private int tabSize = 4;
    private int gutterWidthPx = 96;

    private final Deque<String> undoStack = new ArrayDeque<>();
    private final Deque<String> redoStack = new ArrayDeque<>();
    private final Map<String, String> foldedBlocks = new LinkedHashMap<>();
    private int foldCounter = 1;

    private boolean suppressHistory = false;
    private boolean suppressAutoEdit = false;
    private String lastCommittedText = "";

    private final Set<Integer> errorLines = new HashSet<>();
    private final Set<Integer> warningLines = new HashSet<>();

    private final Handler highlightHandler = new Handler(Looper.getMainLooper());
    private final Runnable highlightRunnable = this::applySyntaxHighlighting;

    private OnEditorStateListener stateListener;

    public CodeEditorView(Context context) {
        super(context);
        init(context);
    }

    public CodeEditorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public CodeEditorView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        setGravity(Gravity.TOP | Gravity.START);
        setIncludeFontPadding(false);
        setHorizontallyScrolling(true);
        setVerticalScrollBarEnabled(true);
        setHorizontalScrollBarEnabled(true);
        setBackground(null);

        applyPreferences(IdePreferences.getInstance(context));

        errorDotPaint.setColor(0xFFF87171);
        warnDotPaint.setColor(0xFFFBBF24);
        errorWavePaint.setColor(0xFFF87171);
        errorWavePaint.setStrokeWidth(2f);

        addTextChangedListener(new TextWatcher() {
            private int changeStart;
            private int changeCount;

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                changeStart = start;
                changeCount = count;
            }

            @Override
            public void afterTextChanged(Editable s) {
                String current = s.toString();
                if (!suppressAutoEdit && changeCount == 1 && changeStart < s.length()) {
                    handleAutoEdit(s, changeStart);
                    current = s.toString();
                }
                if (!suppressHistory && !current.equals(lastCommittedText)) {
                    if (undoStack.size() >= 80) undoStack.removeLast();
                    undoStack.push(lastCommittedText);
                    redoStack.clear();
                    lastCommittedText = current;
                }
                scheduleHighlight();
                if (stateListener != null) {
                    String logical = unfoldString(current);
                    stateListener.onTextModified(logical);
                    checkAutocomplete(current, getSelectionStart());
                }
            }
        });
    }

    public void applyPreferences(IdePreferences prefs) {
        this.palette = prefs.getSyntaxPalette();
        this.showLineNumbers = prefs.isShowLineNumbers();
        this.autoCloseBrackets = prefs.isAutoCloseBrackets();
        this.tabSize = prefs.getTabSize();

        setHorizontallyScrolling(!prefs.isWordWrap());
        setBackgroundColor(palette.background);
        setTextColor(palette.text);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, prefs.getEditorFontSizeSp());

        Typeface tf = resolveTypeface(prefs.getEditorFontFamily());
        setTypeface(tf);

        gutterBgPaint.setColor(palette.gutterBg);
        gutterLinePaint.setColor(0x3364748B);
        gutterLinePaint.setStrokeWidth(2f);
        lineNumberPaint.setColor(palette.lineNumber);
        lineNumberPaint.setTypeface(tf);
        lineNumberPaint.setTextSize(getTextSize() * 0.85f);
        lineNumberPaint.setTextAlign(Paint.Align.RIGHT);
        currentLinePaint.setColor(palette.currentLine);

        updateGutterPadding();
        scheduleHighlight();
    }

    private Typeface resolveTypeface(String family) {
        switch (family) {
            case IdePreferences.FONT_MONOSPACE: return Typeface.MONOSPACE;
            case IdePreferences.FONT_SANS: return Typeface.SANS_SERIF;
            case IdePreferences.FONT_SERIF: return Typeface.SERIF;
            case IdePreferences.FONT_JETBRAINS_MONO:
            default:
                Typeface jb = ResourcesCompat.getFont(getContext(), R.font.jetbrains_mono);
                return jb != null ? jb : Typeface.MONOSPACE;
        }
    }

    private void updateGutterPadding() {
        float density = getResources().getDisplayMetrics().density;
        if (showLineNumbers) {
            gutterWidthPx = (int) (46 * density);
            setPadding(gutterWidthPx + (int) (10 * density), (int) (10 * density),
                    (int) (16 * density), (int) (48 * density));
        } else {
            gutterWidthPx = 0;
            setPadding((int) (12 * density), (int) (10 * density),
                    (int) (16 * density), (int) (48 * density));
        }
    }

    public void setLanguage(EditorTab.FileType fileType) {
        if (fileType == EditorTab.FileType.JAVA) this.language = Language.JAVA;
        else if (fileType == EditorTab.FileType.XML_LAYOUT
                || fileType == EditorTab.FileType.XML_MANIFEST
                || fileType == EditorTab.FileType.XML_OTHER) this.language = Language.XML;
        else if (fileType == EditorTab.FileType.GRADLE) this.language = Language.GRADLE;
        else this.language = Language.PLAIN;
        scheduleHighlight();
    }

    public Language getLanguage() {
        return language;
    }

    public void setOnEditorStateListener(OnEditorStateListener listener) {
        this.stateListener = listener;
    }

    public void loadContent(String content, EditorTab.FileType fileType) {
        suppressHistory = true;
        suppressAutoEdit = true;
        undoStack.clear();
        redoStack.clear();
        foldedBlocks.clear();
        foldCounter = 1;
        setLanguage(fileType);
        setText(content != null ? content : "");
        lastCommittedText = getText() != null ? getText().toString() : "";
        suppressHistory = false;
        suppressAutoEdit = false;
        applySyntaxHighlighting();
    }

    public String getUnfoldedText() {
        String raw = getText() != null ? getText().toString() : "";
        return unfoldString(raw);
    }

    private String unfoldString(String raw) {
        if (foldedBlocks.isEmpty() || raw == null) return raw != null ? raw : "";
        String res = raw;
        for (Map.Entry<String, String> entry : foldedBlocks.entrySet()) {
            res = res.replace(entry.getKey(), entry.getValue());
        }
        return res;
    }

    public void toggleFoldAtLine(int lineOneBased) {
        if (getText() == null) return;
        String text = getText().toString();
        int lineStart = lineOffset(text, lineOneBased);
        int lineEnd = text.indexOf('\n', lineStart);
        if (lineEnd < 0) lineEnd = text.length();
        String lineStr = text.substring(lineStart, lineEnd);

        // If already folded on this line, expand it back
        for (Map.Entry<String, String> entry : new ArrayList<>(foldedBlocks.entrySet())) {
            if (lineStr.contains(entry.getKey())) {
                int idx = text.indexOf(entry.getKey(), lineStart);
                if (idx >= 0) {
                    suppressAutoEdit = true;
                    getText().replace(idx, idx + entry.getKey().length(), entry.getValue());
                    suppressAutoEdit = false;
                    foldedBlocks.remove(entry.getKey());
                    Toast.makeText(getContext(), "Block unfolded", Toast.LENGTH_SHORT).show();
                    return;
                }
            }
        }

        // Otherwise find opening '{' on this line and fold through matching '}'
        int openBrace = text.indexOf('{', lineStart);
        if (openBrace < 0 || openBrace > lineEnd + 4) {
            Toast.makeText(getContext(), "Place cursor on a { block line to fold", Toast.LENGTH_SHORT).show();
            return;
        }
        int depth = 1;
        int i = openBrace + 1;
        while (i < text.length() && depth > 0) {
            char c = text.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') depth--;
            i++;
        }
        if (depth == 0 && i > openBrace + 1) {
            String originalBody = text.substring(openBrace, i);
            int hiddenLines = originalBody.split("\n", -1).length - 1;
            if (hiddenLines <= 0) return;
            String marker = "{ /* +" + hiddenLines + " lines (#" + (foldCounter++) + ") */ }";
            foldedBlocks.put(marker, originalBody);
            suppressAutoEdit = true;
            getText().replace(openBrace, i, marker);
            suppressAutoEdit = false;
            Toast.makeText(getContext(), "Folded " + hiddenLines + " line(s)", Toast.LENGTH_SHORT).show();
        }
    }

    public void unfoldAll() {
        if (foldedBlocks.isEmpty() || getText() == null) return;
        String unfolded = unfoldString(getText().toString());
        foldedBlocks.clear();
        replaceFullTextPreservingCursor(unfolded);
    }

    public void setIssues(List<BuildIssue> issues, String activeFilePath) {
        errorLines.clear();
        warningLines.clear();
        if (issues != null && activeFilePath != null) {
            for (BuildIssue issue : issues) {
                if (activeFilePath.equals(issue.getFilePath()) && issue.getLineNumber() > 0) {
                    if (issue.getSeverity() == BuildIssue.Severity.ERROR) {
                        errorLines.add(issue.getLineNumber());
                    } else if (issue.getSeverity() == BuildIssue.Severity.WARNING) {
                        warningLines.add(issue.getLineNumber());
                    }
                }
            }
        }
        applySyntaxHighlighting();
        invalidate();
    }

    private void handleAutoEdit(Editable s, int pos) {
        char ch = s.charAt(pos);
        if (ch == '\n') {
            int lineStart = pos - 1;
            while (lineStart >= 0 && s.charAt(lineStart) != '\n') lineStart--;
            lineStart++;
            StringBuilder indent = new StringBuilder();
            for (int i = lineStart; i < pos; i++) {
                char c = s.charAt(i);
                if (c == ' ' || c == '\t') indent.append(c);
                else break;
            }
            String prevTrimmed = s.subSequence(lineStart, pos).toString().trim();
            if (prevTrimmed.endsWith("{") || (language == Language.XML
                    && prevTrimmed.startsWith("<") && !prevTrimmed.startsWith("</")
                    && !prevTrimmed.endsWith("/>") && !prevTrimmed.startsWith("<?"))) {
                indent.append(tabSize == 2 ? "  " : "    ");
            }
            if (indent.length() > 0) {
                suppressAutoEdit = true;
                s.insert(pos + 1, indent.toString());
                setSelection(pos + 1 + indent.length());
                suppressAutoEdit = false;
            }
        } else if (autoCloseBrackets) {
            String closing = null;
            if (ch == '{') closing = "}";
            else if (ch == '(') closing = ")";
            else if (ch == '[') closing = "]";
            else if (ch == '"') closing = "\"";
            if (closing != null) {
                if (pos + 1 >= s.length() || s.charAt(pos + 1) != closing.charAt(0)) {
                    suppressAutoEdit = true;
                    s.insert(pos + 1, closing);
                    setSelection(pos + 1);
                    suppressAutoEdit = false;
                }
            } else if (ch == '>' && language == Language.XML) {
                int lt = pos - 1;
                while (lt >= 0 && s.charAt(lt) != '<' && s.charAt(lt) != '\n') lt--;
                if (lt >= 0 && s.charAt(lt) == '<' && pos > lt + 1) {
                    String inside = s.subSequence(lt + 1, pos).toString();
                    if (!inside.startsWith("/") && !inside.startsWith("?") && !inside.startsWith("!") && !inside.endsWith("/")) {
                        String tag = inside.trim().split("\\s+")[0];
                        if (tag.matches("[A-Za-z0-9_.:-]+")) {
                            suppressAutoEdit = true;
                            s.insert(pos + 1, "</" + tag + ">");
                            setSelection(pos + 1);
                            suppressAutoEdit = false;
                        }
                    }
                }
            }
        }
    }

    private void checkAutocomplete(String text, int cursor) {
        if (stateListener == null || cursor < 0 || cursor > text.length()) return;
        boolean isXml = language == Language.XML;
        stateListener.onContextAutocomplete(text, cursor, isXml);

        int start = cursor - 1;
        while (start >= 0) {
            char c = text.charAt(start);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '@' || c == ':') start--;
            else break;
        }
        String token = text.substring(start + 1, cursor);
        if (token.length() >= 2 || (cursor > 0 && (text.charAt(cursor - 1) == '.'
                || text.charAt(cursor - 1) == '@' || text.charAt(cursor - 1) == ':'
                || text.charAt(cursor - 1) == '<' || text.charAt(cursor - 1) == '/'))) {
            stateListener.onAutocompleteTrigger(token, isXml);
        }
    }

    public void applyCompletion(CompletionItem item, int replaceStart, int replaceEnd) {
        Editable e = getText();
        if (e == null || item == null) return;
        int safeStart = Math.max(0, Math.min(replaceStart, e.length()));
        int safeEnd = Math.max(safeStart, Math.min(replaceEnd, e.length()));
        suppressAutoEdit = true;
        e.replace(safeStart, safeEnd, item.insertText);
        int newCursor = Math.max(0, Math.min(e.length(), safeStart + item.insertText.length() + item.cursorOffsetFromEnd));
        setSelection(newCursor);

        if (item.requiredImport != null && language == Language.JAVA) {
            insertImportIfMissing(e, item.requiredImport);
        }
        suppressAutoEdit = false;
    }

    private void insertImportIfMissing(Editable e, String fqn) {
        String text = e.toString();
        String importStmt = "import " + fqn + ";";
        if (text.contains(importStmt)) return;
        int cur = getSelectionStart();

        Matcher lastImport = Pattern.compile("^import\\s+[^;]+;\\s*$", Pattern.MULTILINE).matcher(text);
        int insertPos = -1;
        while (lastImport.find()) {
            insertPos = lastImport.end();
        }
        String toInsert;
        if (insertPos >= 0) {
            toInsert = "\n" + importStmt;
        } else {
            Matcher pkg = Pattern.compile("^package\\s+[^;]+;\\s*$", Pattern.MULTILINE).matcher(text);
            if (pkg.find()) {
                insertPos = pkg.end();
                toInsert = "\n\n" + importStmt;
            } else {
                insertPos = 0;
                toInsert = importStmt + "\n";
            }
        }
        e.insert(insertPos, toInsert);
        int shifted = cur + toInsert.length();
        setSelection(Math.max(0, Math.min(e.length(), shifted)));
    }

    public boolean canUndo() { return !undoStack.isEmpty(); }
    public boolean canRedo() { return !redoStack.isEmpty(); }

    public void undo() {
        if (undoStack.isEmpty()) return;
        String prev = undoStack.pop();
        redoStack.push(getText() != null ? getText().toString() : "");
        replaceFullTextPreservingCursor(prev);
    }

    public void redo() {
        if (redoStack.isEmpty()) return;
        String next = redoStack.pop();
        undoStack.push(getText() != null ? getText().toString() : "");
        replaceFullTextPreservingCursor(next);
    }

    private void replaceFullTextPreservingCursor(String newText) {
        int sel = Math.min(getSelectionStart(), newText.length());
        suppressHistory = true;
        suppressAutoEdit = true;
        setText(newText);
        lastCommittedText = newText;
        setSelection(Math.max(0, sel));
        suppressHistory = false;
        suppressAutoEdit = false;
        applySyntaxHighlighting();
        if (stateListener != null) stateListener.onTextModified(unfoldString(newText));
    }

    public void insertSnippet(String snippet) {
        Editable e = getText();
        if (e == null) return;
        int start = Math.max(0, getSelectionStart());
        int end = Math.max(0, getSelectionEnd());
        e.replace(Math.min(start, end), Math.max(start, end), snippet);
    }

    public void insertAutocompleteSuggestion(String completion) {
        Editable e = getText();
        if (e == null) return;
        int cursor = Math.max(0, getSelectionStart());
        int start = cursor - 1;
        while (start >= 0) {
            char c = e.charAt(start);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '@' || c == ':') start--;
            else break;
        }
        e.replace(start + 1, cursor, completion);
    }

    public void goToLine(int lineOneBased) {
        Editable e = getText();
        if (e == null || lineOneBased < 1) return;
        int idx = lineOffset(e.toString(), lineOneBased);
        setSelection(Math.min(idx, e.length()));
        requestFocus();
    }

    private int lineOffset(String txt, int lineOneBased) {
        int line = 1;
        int idx = 0;
        while (line < lineOneBased && idx < txt.length()) {
            if (txt.charAt(idx) == '\n') line++;
            idx++;
        }
        return idx;
    }

    public int findNext(String query, boolean caseSensitive) {
        if (query == null || query.isEmpty() || getText() == null) return -1;
        String text = getText().toString();
        String hay = caseSensitive ? text : text.toLowerCase();
        String needle = caseSensitive ? query : query.toLowerCase();
        int start = Math.max(0, getSelectionEnd());
        int idx = hay.indexOf(needle, start);
        if (idx == -1 && start > 0) idx = hay.indexOf(needle, 0);
        if (idx != -1) {
            setSelection(idx, idx + query.length());
            requestFocus();
        }
        return idx;
    }

    public int replaceAllOccurrences(String query, String replacement, boolean caseSensitive) {
        if (query == null || query.isEmpty() || getText() == null) return 0;
        String text = getText().toString();
        int flags = caseSensitive ? 0 : Pattern.CASE_INSENSITIVE;
        Matcher m = Pattern.compile(Pattern.quote(query), flags).matcher(text);
        int count = 0;
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            count++;
        }
        m.appendTail(sb);
        if (count > 0) {
            setText(sb.toString());
        }
        return count;
    }

    public static class CodeBlock {
        public final int line;
        public final String label;
        public CodeBlock(int line, String label) { this.line = line; this.label = label; }
    }

    public List<CodeBlock> extractCodeOutline() {
        List<CodeBlock> blocks = new ArrayList<>();
        String txt = getText() != null ? getText().toString() : "";
        String[] lines = txt.split("\n");
        Pattern javaMethod = Pattern.compile("^\\s*(public|private|protected)\\s+[\\w<>\\[\\]]+\\s+(\\w+)\\s*\\([^)]*\\)\\s*\\{?");
        Pattern javaClass = Pattern.compile("^\\s*(public\\s+)?(class|interface|enum)\\s+(\\w+)");
        Pattern xmlElem = Pattern.compile("^\\s*<([A-Za-z0-9_.:-]+)");
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            if (language == Language.JAVA) {
                Matcher mc = javaClass.matcher(l);
                if (mc.find()) {
                    blocks.add(new CodeBlock(i + 1, "class " + mc.group(3)));
                    continue;
                }
                Matcher mm = javaMethod.matcher(l);
                if (mm.find()) {
                    blocks.add(new CodeBlock(i + 1, mm.group(2) + "()"));
                }
            } else if (language == Language.XML) {
                Matcher mx = xmlElem.matcher(l);
                if (mx.find() && !l.trim().startsWith("</") && !l.trim().startsWith("<?")) {
                    blocks.add(new CodeBlock(i + 1, "<" + mx.group(1) + ">"));
                }
            }
        }
        return blocks;
    }

    private void scheduleHighlight() {
        highlightHandler.removeCallbacks(highlightRunnable);
        highlightHandler.postDelayed(highlightRunnable, 90);
    }

    private void applySyntaxHighlighting() {
        Editable e = getText();
        if (e == null || palette == null) return;
        String text = e.toString();
        if (text.length() > 80000) return;

        ForegroundColorSpan[] oldFg = e.getSpans(0, e.length(), ForegroundColorSpan.class);
        for (ForegroundColorSpan s : oldFg) e.removeSpan(s);
        BackgroundColorSpan[] oldBg = e.getSpans(0, e.length(), BackgroundColorSpan.class);
        for (BackgroundColorSpan s : oldBg) e.removeSpan(s);
        UnderlineSpan[] oldUl = e.getSpans(0, e.length(), UnderlineSpan.class);
        for (UnderlineSpan s : oldUl) e.removeSpan(s);

        if (language == Language.JAVA || language == Language.GRADLE) {
            colorMatches(e, NUMBERS, text, palette.number);
            colorMatches(e, JAVA_TYPES, text, palette.type);
            colorMatches(e, JAVA_KEYWORDS, text, palette.keyword);
            colorMatches(e, JAVA_ANNOTATIONS, text, palette.annotation);
            colorMatches(e, STRINGS, text, palette.string);
            colorMatches(e, JAVA_COMMENTS, text, palette.comment);
        } else if (language == Language.XML) {
            colorMatches(e, XML_TAG, text, palette.xmlTag);
            colorMatches(e, XML_ATTR, text, palette.xmlAttr);
            colorMatches(e, STRINGS, text, palette.string);
            colorMatches(e, XML_COMMENT, text, palette.comment);
        }

        if (!errorLines.isEmpty() || !warningLines.isEmpty()) {
            String[] lines = text.split("\n", -1);
            int offset = 0;
            for (int i = 0; i < lines.length; i++) {
                int lineNum = i + 1;
                int end = offset + lines[i].length();
                if (errorLines.contains(lineNum) && end > offset) {
                    e.setSpan(new BackgroundColorSpan(0x33F87171), offset, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    e.setSpan(new UnderlineSpan(), offset, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else if (warningLines.contains(lineNum) && end > offset) {
                    e.setSpan(new BackgroundColorSpan(0x28FBBF24), offset, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                offset = end + 1;
            }
        }
    }

    private void colorMatches(Spannable s, Pattern p, String text, int color) {
        Matcher m = p.matcher(text);
        while (m.find()) {
            s.setSpan(new ForegroundColorSpan(color), m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    @Override
    protected void onSelectionChanged(int selStart, int selEnd) {
        super.onSelectionChanged(selStart, selEnd);
        invalidate();
        if (stateListener != null && getText() != null) {
            String txt = getText().toString();
            int pos = Math.max(0, Math.min(selStart, txt.length()));
            int line = 1;
            int lastNl = -1;
            for (int i = 0; i < pos; i++) {
                if (txt.charAt(i) == '\n') {
                    line++;
                    lastNl = i;
                }
            }
            int col = pos - lastNl;
            stateListener.onCursorMoved(line, col);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Layout layout = getLayout();
        if (layout != null && palette != null) {
            int curLine = getCurrentCursorLine(layout);
            int top = layout.getLineTop(curLine) + getTotalPaddingTop();
            int bottom = layout.getLineBottom(curLine) + getTotalPaddingTop();
            canvas.drawRect(gutterWidthPx, top, Math.max(getWidth(), getScrollX() + getWidth()), bottom, currentLinePaint);
        }

        super.onDraw(canvas);

        if (showLineNumbers && layout != null && palette != null) {
            int scrollX = getScrollX();
            int scrollY = getScrollY();
            int viewHeight = getHeight();
            canvas.drawRect(scrollX, scrollY, scrollX + gutterWidthPx, scrollY + viewHeight, gutterBgPaint);
            canvas.drawLine(scrollX + gutterWidthPx - 2, scrollY, scrollX + gutterWidthPx - 2, scrollY + viewHeight, gutterLinePaint);

            int firstLine = layout.getLineForVertical(Math.max(0, scrollY - getTotalPaddingTop()));
            int lastLine = layout.getLineForVertical(Math.max(0, scrollY + viewHeight - getTotalPaddingTop()));
            int padTop = getTotalPaddingTop();
            float rightX = scrollX + gutterWidthPx - 16f;
            float dotX = scrollX + 14f;

            for (int line = firstLine; line <= lastLine; line++) {
                int baseline = layout.getLineBaseline(line) + padTop;
                int lineNumber = line + 1;
                canvas.drawText(String.valueOf(lineNumber), rightX, baseline, lineNumberPaint);
                if (errorLines.contains(lineNumber)) {
                    canvas.drawCircle(dotX, baseline - lineNumberPaint.getTextSize() * 0.35f, 6f, errorDotPaint);
                } else if (warningLines.contains(lineNumber)) {
                    canvas.drawCircle(dotX, baseline - lineNumberPaint.getTextSize() * 0.35f, 5f, warnDotPaint);
                }
            }
        }
    }

    public int getCurrentLineNumber() {
        Layout layout = getLayout();
        if (layout == null) return 1;
        return getCurrentCursorLine(layout) + 1;
    }

    private int getCurrentCursorLine(Layout layout) {
        int sel = getSelectionStart();
        if (sel < 0) return 0;
        return layout.getLineForOffset(Math.min(sel, getText() != null ? getText().length() : 0));
    }
}
