package com.example.ide.designer;

import android.content.ClipDescription;
import android.content.Context;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.cardview.widget.CardView;

import com.example.ide.model.LayoutNode;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * Interactive Visual XML Layout Designer canvas.
 * Renders real live Android View previews from LayoutNode trees, highlights selected elements,
 * supports tap-to-select and drag-and-drop placement onto containers.
 */
public class LayoutCanvasView extends FrameLayout {

    public interface OnDesignerInteractionListener {
        void onNodeSelected(LayoutNode node);
        void onWidgetDropped(String tagName, LayoutNode targetContainer);
    }

    private LayoutNode rootNode;
    private LayoutNode selectedNode;
    private File projectResDir;
    private OnDesignerInteractionListener listener;
    private final Map<LayoutNode, View> nodeToViewMap = new HashMap<>();

    public LayoutCanvasView(Context context) {
        super(context);
        init();
    }

    public LayoutCanvasView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setBackgroundColor(0xFFFFFFFF);
        int pad = dp(8);
        setPadding(pad, pad, pad, pad);
    }

    public void setProjectResDir(File resDir) {
        this.projectResDir = resDir;
    }

    public void setOnDesignerInteractionListener(OnDesignerInteractionListener listener) {
        this.listener = listener;
    }

    public void renderLayout(LayoutNode root, LayoutNode selected) {
        this.rootNode = root;
        this.selectedNode = selected;
        removeAllViews();
        nodeToViewMap.clear();
        if (root == null) return;

        View renderedRoot = buildPreviewView(root, null);
        if (renderedRoot != null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            );
            addView(renderedRoot, lp);
        }
    }

    private View buildPreviewView(LayoutNode node, LayoutNode parent) {
        Context ctx = getContext();
        String tag = node.getTagName();
        String shortTag = tag.contains(".") ? tag.substring(tag.lastIndexOf('.') + 1) : tag;

        View view;
        switch (shortTag) {
            case "LinearLayout": {
                LinearLayout ll = new LinearLayout(ctx);
                String orient = node.getAttr("android:orientation");
                ll.setOrientation("horizontal".equals(orient) ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
                String g = node.getAttr("android:gravity");
                if (g != null) ll.setGravity(parseGravity(g));
                view = ll;
                break;
            }
            case "RelativeLayout":
                view = new RelativeLayout(ctx);
                break;
            case "FrameLayout":
            case "ConstraintLayout":
                view = new FrameLayout(ctx);
                break;
            case "ScrollView":
                view = new ScrollView(ctx);
                break;
            case "CardView": {
                CardView cv = new CardView(ctx);
                float radius = parseDimenPx(node.getAttr("app:cardCornerRadius"), 12);
                float elev = parseDimenPx(node.getAttr("app:cardElevation"), 4);
                cv.setRadius(radius);
                cv.setCardElevation(elev);
                LinearLayout inner = new LinearLayout(ctx);
                inner.setOrientation(LinearLayout.VERTICAL);
                cv.addView(inner, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                view = cv;
                break;
            }
            case "RecyclerView": {
                LinearLayout rvPreview = new LinearLayout(ctx);
                rvPreview.setOrientation(LinearLayout.VERTICAL);
                for (int i = 1; i <= 3; i++) {
                    TextView row = new TextView(ctx);
                    row.setText("• RecyclerView Item #" + i);
                    row.setTextColor(0xFF475569);
                    row.setTextSize(12);
                    row.setPadding(dp(8), dp(6), dp(8), dp(6));
                    row.setBackgroundColor(i % 2 == 0 ? 0xFFF1F5F9 : 0xFFE2E8F0);
                    rvPreview.addView(row);
                }
                view = rvPreview;
                break;
            }
            case "Button": {
                Button btn = new Button(ctx);
                btn.setAllCaps(false);
                btn.setFocusable(false);
                btn.setClickable(true);
                applyTextAttrs(btn, node, "Button");
                view = btn;
                break;
            }
            case "EditText": {
                EditText et = new EditText(ctx);
                et.setFocusable(false);
                et.setClickable(true);
                et.setCursorVisible(false);
                String hint = node.getAttr("android:hint");
                if (hint != null) et.setHint(resolveString(hint));
                applyTextAttrs(et, node, "");
                view = et;
                break;
            }
            case "ImageView": {
                ImageView iv = new ImageView(ctx);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                String src = node.getAttr("android:src");
                boolean loaded = false;
                if (src != null && src.startsWith("@drawable/") && projectResDir != null) {
                    String resName = src.substring("@drawable/".length());
                    File img = findDrawableImage(resName);
                    if (img != null) {
                        iv.setImageBitmap(BitmapFactory.decodeFile(img.getAbsolutePath()));
                        loaded = true;
                    }
                }
                if (!loaded) {
                    iv.setImageResource(android.R.drawable.ic_menu_gallery);
                }
                view = iv;
                break;
            }
            case "TextView":
            default: {
                TextView tv = new TextView(ctx);
                applyTextAttrs(tv, node, shortTag);
                view = tv;
                break;
            }
        }

        applyCommonVisualAttrs(view, node);
        nodeToViewMap.put(node, view);

        view.setOnClickListener(v -> {
            if (listener != null) listener.onNodeSelected(node);
        });

        if (node.isContainer()) {
            view.setOnDragListener((v, event) -> handleDrag(node, v, event));
            if (view instanceof ViewGroup && !(view instanceof ScrollView && node.getChildren().size() > 1)) {
                ViewGroup targetGroup = (view instanceof CardView)
                        ? (ViewGroup) ((CardView) view).getChildAt(0)
                        : (ViewGroup) view;
                for (LayoutNode child : node.getChildren()) {
                    View childView = buildPreviewView(child, node);
                    if (childView != null) {
                        ViewGroup.LayoutParams lp = createLayoutParams(child, targetGroup);
                        targetGroup.addView(childView, lp);
                    }
                }
            }
        }

        // Highlight selected node with crisp cyan border
        if (node == selectedNode) {
            GradientDrawable selBorder = new GradientDrawable();
            selBorder.setColor(Color.TRANSPARENT);
            selBorder.setCornerRadius(parseDimenPx(node.getAttr("app:cardCornerRadius"), 0));
            selBorder.setStroke(dp(2), 0xFF0284C7);
            view.setForeground(selBorder);
        } else if (node.isContainer() && node.getChildren().isEmpty()) {
            GradientDrawable emptyOutline = new GradientDrawable();
            emptyOutline.setColor(extractBgColor(node));
            emptyOutline.setStroke(dp(1), 0xFFCBD5E1, dp(4), dp(4));
            view.setBackground(emptyOutline);
        }

        return view;
    }

    private boolean handleDrag(LayoutNode targetContainer, View v, DragEvent event) {
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return event.getClipDescription() != null
                        && event.getClipDescription().hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN);
            case DragEvent.ACTION_DRAG_ENTERED:
                v.setAlpha(0.75f);
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
            case DragEvent.ACTION_DRAG_ENDED:
                v.setAlpha(1f);
                return true;
            case DragEvent.ACTION_DROP:
                v.setAlpha(1f);
                if (event.getClipData() != null && event.getClipData().getItemCount() > 0) {
                    String tag = String.valueOf(event.getClipData().getItemAt(0).getText());
                    if (listener != null) listener.onWidgetDropped(tag, targetContainer);
                }
                return true;
            default:
                return false;
        }
    }

    private void applyTextAttrs(TextView tv, LayoutNode node, String fallback) {
        String txt = node.getAttr("android:text");
        tv.setText(txt != null ? resolveString(txt) : fallback);
        String ts = node.getAttr("android:textSize");
        if (ts != null) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, parseDimenValue(ts, 14));
        }
        String tc = node.getAttr("android:textColor");
        if (tc != null) {
            try { tv.setTextColor(Color.parseColor(tc)); } catch (Exception ignored) {}
        } else {
            tv.setTextColor(0xFF0F172A);
        }
        String g = node.getAttr("android:gravity");
        if (g != null) tv.setGravity(parseGravity(g));
    }

    private void applyCommonVisualAttrs(View v, LayoutNode node) {
        int pad = (int) parseDimenPx(node.getAttr("android:padding"), 0);
        int pl = (int) parseDimenPx(node.getAttr("android:paddingLeft"), pad);
        int pt = (int) parseDimenPx(node.getAttr("android:paddingTop"), pad);
        int pr = (int) parseDimenPx(node.getAttr("android:paddingRight"), pad);
        int pb = (int) parseDimenPx(node.getAttr("android:paddingBottom"), pad);
        v.setPadding(pl, pt, pr, pb);

        String elev = node.getAttr("android:elevation");
        if (elev != null) v.setElevation(parseDimenPx(elev, 0));

        int bg = extractBgColor(node);
        float radius = parseDimenPx(node.getAttr("app:cardCornerRadius"), 0);
        String strokeColor = node.getAttr("app:strokeColor");
        String strokeWidth = node.getAttr("app:strokeWidth");

        if (bg != Color.TRANSPARENT || radius > 0 || strokeColor != null) {
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(bg);
            if (radius > 0) gd.setCornerRadius(radius);
            if (strokeColor != null) {
                try {
                    gd.setStroke((int) parseDimenPx(strokeWidth, 1), Color.parseColor(strokeColor));
                } catch (Exception ignored) {}
            }
            v.setBackground(gd);
        }
    }

    private int extractBgColor(LayoutNode node) {
        String bg = node.getAttr("android:background");
        if (bg != null && bg.startsWith("#")) {
            try { return Color.parseColor(bg); } catch (Exception ignored) {}
        }
        return Color.TRANSPARENT;
    }

    private ViewGroup.LayoutParams createLayoutParams(LayoutNode child, ViewGroup parent) {
        int w = parseSize(child.getAttr("android:layout_width"));
        int h = parseSize(child.getAttr("android:layout_height"));
        int margin = (int) parseDimenPx(child.getAttr("android:layout_margin"), 0);
        int ml = (int) parseDimenPx(child.getAttr("android:layout_marginLeft"), margin);
        int mt = (int) parseDimenPx(child.getAttr("android:layout_marginTop"), margin);
        int mr = (int) parseDimenPx(child.getAttr("android:layout_marginRight"), margin);
        int mb = (int) parseDimenPx(child.getAttr("android:layout_marginBottom"), margin);

        if (parent instanceof LinearLayout) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
            lp.setMargins(ml, mt, mr, mb);
            String wt = child.getAttr("android:layout_weight");
            if (wt != null) {
                try { lp.weight = Float.parseFloat(wt); } catch (Exception ignored) {}
            }
            return lp;
        }
        ViewGroup.MarginLayoutParams mlp = new ViewGroup.MarginLayoutParams(w, h);
        mlp.setMargins(ml, mt, mr, mb);
        return mlp;
    }

    private int parseSize(String val) {
        if ("match_parent".equals(val) || "fill_parent".equals(val)) return ViewGroup.LayoutParams.MATCH_PARENT;
        if (val == null || "wrap_content".equals(val)) return ViewGroup.LayoutParams.WRAP_CONTENT;
        return (int) parseDimenPx(val, 48);
    }

    private float parseDimenValue(String val, float fallback) {
        if (val == null) return fallback;
        try {
            return Float.parseFloat(val.replaceAll("[^0-9.\\-]", ""));
        } catch (Exception e) {
            return fallback;
        }
    }

    private float parseDimenPx(String val, float fallbackDp) {
        if (val == null) return fallbackDp == 0 ? 0 : dp((int) fallbackDp);
        float num = parseDimenValue(val, fallbackDp);
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, num, getResources().getDisplayMetrics());
    }

    private int parseGravity(String val) {
        int mask = 0;
        for (String p : val.split("\\|")) {
            switch (p.trim()) {
                case "center": mask |= Gravity.CENTER; break;
                case "center_vertical": mask |= Gravity.CENTER_VERTICAL; break;
                case "center_horizontal": mask |= Gravity.CENTER_HORIZONTAL; break;
                case "top": mask |= Gravity.TOP; break;
                case "bottom": mask |= Gravity.BOTTOM; break;
                case "start":
                case "left": mask |= Gravity.START; break;
                case "end":
                case "right": mask |= Gravity.END; break;
            }
        }
        return mask == 0 ? Gravity.START : mask;
    }

    private String resolveString(String val) {
        if (val.startsWith("@string/")) return val.substring("@string/".length()).replace('_', ' ');
        return val;
    }

    private File findDrawableImage(String name) {
        if (projectResDir == null) return null;
        File dir = new File(projectResDir, "drawable");
        if (!dir.exists()) return null;
        for (String ext : new String[]{".png", ".jpg", ".webp"}) {
            File f = new File(dir, name + ext);
            if (f.exists()) return f;
        }
        return null;
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
