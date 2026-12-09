package com.example.ide.designer;

import androidx.appcompat.app.AlertDialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;

import com.example.R;
import com.example.ide.model.LayoutNode;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Displays a complete Material Property Inspector dialog/sheet for a selected LayoutNode,
 * covering Width/Height, Padding, Margin, Background, Text, TextSize, TextColor, Gravity,
 * Elevation, Corner Radius, Stroke, Drawable, ID, and Layout Weight.
 */
public final class PropertyInspectorHelper {

    public interface OnPropertyChangedListener {
        void onNodeUpdated(LayoutNode node);
        void onNodeDeleted(LayoutNode node);
        void onNodeMoveUp(LayoutNode node);
    }

    private PropertyInspectorHelper() {}

    public static void showInspector(Context context, LayoutNode node, File resDir,
                                     OnPropertyChangedListener listener) {
        if (node == null) return;
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_property_inspector, null);

        TextInputEditText etId = view.findViewById(R.id.etPropId);
        AutoCompleteTextView etWidth = view.findViewById(R.id.etPropWidth);
        AutoCompleteTextView etHeight = view.findViewById(R.id.etPropHeight);
        TextInputEditText etText = view.findViewById(R.id.etPropText);
        TextInputEditText etTextSize = view.findViewById(R.id.etPropTextSize);
        TextInputEditText etTextColor = view.findViewById(R.id.etPropTextColor);
        TextInputEditText etBackground = view.findViewById(R.id.etPropBackground);
        TextInputEditText etPadding = view.findViewById(R.id.etPropPadding);
        TextInputEditText etMargin = view.findViewById(R.id.etPropMargin);
        AutoCompleteTextView etGravity = view.findViewById(R.id.etPropGravity);
        TextInputEditText etElevation = view.findViewById(R.id.etPropElevation);
        TextInputEditText etCornerRadius = view.findViewById(R.id.etPropCornerRadius);
        TextInputEditText etStrokeColor = view.findViewById(R.id.etPropStrokeColor);
        TextInputEditText etStrokeWidth = view.findViewById(R.id.etPropStrokeWidth);
        AutoCompleteTextView etDrawable = view.findViewById(R.id.etPropDrawable);
        TextInputEditText etWeight = view.findViewById(R.id.etPropWeight);
        AutoCompleteTextView etOrientation = view.findViewById(R.id.etPropOrientation);

        String[] sizeOpts = {"match_parent", "wrap_content", "0dp", "48dp", "120dp", "200dp"};
        etWidth.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_dropdown_item_1line, sizeOpts));
        etHeight.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_dropdown_item_1line, sizeOpts));
        etGravity.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_dropdown_item_1line,
                new String[]{"center", "center_horizontal", "center_vertical", "start", "end", "top", "bottom"}));
        etOrientation.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_dropdown_item_1line,
                new String[]{"vertical", "horizontal"}));

        List<String> drawables = listProjectDrawables(resDir);
        etDrawable.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_dropdown_item_1line, drawables));

        etId.setText(nonNull(node.getAttr("android:id")));
        etWidth.setText(nonNull(node.getAttr("android:layout_width")), false);
        etHeight.setText(nonNull(node.getAttr("android:layout_height")), false);
        etText.setText(nonNull(node.getAttr("android:text")));
        etTextSize.setText(nonNull(node.getAttr("android:textSize")));
        etTextColor.setText(nonNull(node.getAttr("android:textColor")));
        etBackground.setText(nonNull(node.getAttr("android:background")));
        etPadding.setText(nonNull(node.getAttr("android:padding")));
        etMargin.setText(nonNull(node.getAttr("android:layout_margin")));
        etGravity.setText(nonNull(node.getAttr("android:gravity")), false);
        etElevation.setText(nonNull(node.getAttr("android:elevation")));
        etCornerRadius.setText(nonNull(node.getAttr("app:cardCornerRadius")));
        etStrokeColor.setText(nonNull(node.getAttr("app:strokeColor")));
        etStrokeWidth.setText(nonNull(node.getAttr("app:strokeWidth")));
        etDrawable.setText(nonNull(node.getAttr("android:src")), false);
        etWeight.setText(nonNull(node.getAttr("android:layout_weight")));
        etOrientation.setText(nonNull(node.getAttr("android:orientation")), false);

        Button btnMoveUp = view.findViewById(R.id.btnPropMoveUp);
        Button btnDelete = view.findViewById(R.id.btnPropDelete);
        boolean isRoot = node.getParent() == null;
        btnMoveUp.setEnabled(!isRoot);
        btnDelete.setEnabled(!isRoot);

        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(node.getTagName() + " Properties")
                .setView(view)
                .setPositiveButton("Apply", (d, w) -> {
                    node.setAttr("android:id", str(etId));
                    node.setAttr("android:layout_width", str(etWidth));
                    node.setAttr("android:layout_height", str(etHeight));
                    node.setAttr("android:text", str(etText));
                    node.setAttr("android:textSize", str(etTextSize));
                    node.setAttr("android:textColor", str(etTextColor));
                    node.setAttr("android:background", str(etBackground));
                    node.setAttr("android:padding", str(etPadding));
                    node.setAttr("android:layout_margin", str(etMargin));
                    node.setAttr("android:gravity", str(etGravity));
                    node.setAttr("android:elevation", str(etElevation));
                    node.setAttr("app:cardCornerRadius", str(etCornerRadius));
                    node.setAttr("app:strokeColor", str(etStrokeColor));
                    node.setAttr("app:strokeWidth", str(etStrokeWidth));
                    node.setAttr("android:src", str(etDrawable));
                    node.setAttr("android:layout_weight", str(etWeight));
                    node.setAttr("android:orientation", str(etOrientation));
                    listener.onNodeUpdated(node);
                })
                .setNegativeButton("Cancel", null)
                .create();

        btnMoveUp.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onNodeMoveUp(node);
        });
        btnDelete.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onNodeDeleted(node);
        });

        dialog.show();
    }

    private static List<String> listProjectDrawables(File resDir) {
        List<String> list = new ArrayList<>();
        if (resDir == null) return list;
        File d = new File(resDir, "drawable");
        if (d.exists() && d.isDirectory()) {
            File[] files = d.listFiles();
            if (files != null) {
                for (File f : files) {
                    String n = f.getName();
                    int dot = n.lastIndexOf('.');
                    if (dot > 0) n = n.substring(0, dot);
                    list.add("@drawable/" + n);
                }
            }
        }
        return list;
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    private static String str(android.widget.TextView tv) {
        return tv.getText() == null ? "" : tv.getText().toString().trim();
    }
}
