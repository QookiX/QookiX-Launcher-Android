package net.kdt.pojavlaunch.customcontrols;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.zhayi.qookix.R;

import net.kdt.pojavlaunch.Tools;

import java.io.File;

/**
 * 游戏内外共用的控件编辑器弹窗与操作（添加控件 / 导出布局分享）。
 */
public final class ControlEditorActions {
    private ControlEditorActions() {}

    public static void showAddWidgetDialog(ControlLayout layout) {
        if (layout == null) return;
        Context context = layout.getContext();
        float d = context.getResources().getDisplayMetrics().density;
        int pad = Math.round(d * 14);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Math.round(d * 8), pad, Math.round(d * 10));

        final AlertDialog dialog = new AlertDialog.Builder(context, R.style.QookixAlertDialog)
                .setTitle(R.string.qk_control_add_widget)
                .setView(root)
                .setNegativeButton(R.string.dialog_cancel, null)
                .create();

        int[] labels = {
                R.string.qk_control_add_button,
                R.string.qk_control_add_drawer,
                R.string.qk_control_add_joystick,
                R.string.qk_control_add_direction_pad,
                R.string.customctrl_add_wheel,
                R.string.qk_control_add_text_label,
        };
        Runnable[] actions = {
                () -> layout.addControlButton(new ControlData("New")),
                () -> layout.addDrawer(new ControlDrawerData()),
                () -> layout.addJoystickButton(new ControlJoystickData()),
                layout::addDirectionPad,
                () -> MouseWheelControls.showAddDialog(layout),
                layout::addTextLabel,
        };

        for (int i = 0; i < labels.length; i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = Math.round(d * 8);
            row.setLayoutParams(rlp);
            for (int j = 0; j < 2 && i + j < labels.length; j++) {
                final Runnable act = actions[i + j];
                TextView card = new TextView(context);
                card.setText(labels[i + j]);
                card.setTextSize(13f);
                card.setGravity(Gravity.CENTER);
                card.setTextColor(ContextCompat.getColor(context, R.color.qk_text_1));
                card.setPadding(Math.round(d * 10), Math.round(d * 14), Math.round(d * 10), Math.round(d * 14));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xFF1E2331);
                bg.setCornerRadius(Math.round(d * 12));
                bg.setStroke(Math.round(d * 1), ContextCompat.getColor(context, R.color.qk_border));
                card.setBackground(bg);
                card.setOnClickListener(v -> {
                    dialog.dismiss();
                    act.run();
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (j == 0) clp.rightMargin = Math.round(d * 8);
                row.addView(card, clp);
            }
            root.addView(row);
        }
        dialog.show();
    }

    public static void exportLayout(Context context, ControlLayout layout) {
        if (context == null || layout == null || layout.getLayout() == null) return;
        try {
            File snapshot = File.createTempFile("control-layout-", ".json", context.getCacheDir());
            layout.getLayout().save(snapshot.getAbsolutePath());
            Uri contentUri = FileProvider.getUriForFile(
                    context, context.getPackageName() + ".fileprovider", snapshot);

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            shareIntent.setType("application/json");

            Intent sendIntent = Intent.createChooser(shareIntent, layout.mLayoutFileName);
            context.startActivity(sendIntent);
        } catch (Exception e) {
            Tools.showError(context, e);
        }
    }
}
