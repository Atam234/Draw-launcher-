package com.drawlauncher.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Rounded dark menu with an icon beside each choice (like the stock Home screen menu). */
final class ActionPopup {

    static final class Action {
        final int icon;
        final String title;
        final Runnable run;

        Action(int icon, String title, Runnable run) {
            this.icon = icon;
            this.title = title;
            this.run = run;
        }
    }

    private final Context ctx;
    private final List<Action> actions = new ArrayList<>();
    private boolean animated = true;

    ActionPopup(Context ctx) {
        this.ctx = ctx;
    }

    ActionPopup animated(boolean on) {
        animated = on;
        return this;
    }

    ActionPopup add(int icon, String title, Runnable run) {
        actions.add(new Action(icon, title, run));
        return this;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                ctx.getResources().getDisplayMetrics()));
    }

    /** Shows the menu next to a view. */
    PopupWindow showAt(View parent, View anchor) {
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        return show(parent, loc[0], loc[1], loc[0] + anchor.getWidth(), loc[1] + anchor.getHeight());
    }

    /** Shows the menu at a point on the screen. */
    PopupWindow showAt(View parent, int screenX, int screenY) {
        return show(parent, screenX, screenY, screenX, screenY);
    }

    private PopupWindow show(View parent, int left, int top, int right, int bottom) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF3A3C40);
        bg.setCornerRadius(dp(18));
        box.setBackground(bg);
        box.setClipToOutline(true);

        final PopupWindow popup = new PopupWindow(box,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);

        for (Action a : actions) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(18), dp(11), dp(28), dp(11));
            row.setMinimumWidth(dp(220));
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null,
                    new ColorDrawable(Color.WHITE)));

            FrameLayout circle = new FrameLayout(ctx);
            GradientDrawable cbg = new GradientDrawable();
            cbg.setShape(GradientDrawable.OVAL);
            cbg.setColor(0xFF505357);
            circle.setBackground(cbg);
            ImageView iv = new ImageView(ctx);
            iv.setImageResource(a.icon);
            iv.setColorFilter(0xFFE8EAED);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER);
            circle.addView(iv, ilp);
            row.addView(circle, new LinearLayout.LayoutParams(dp(32), dp(32)));

            TextView tv = new TextView(ctx);
            tv.setText(a.title);
            tv.setTextColor(0xFFFFFFFF);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.leftMargin = dp(18);
            row.addView(tv, tlp);

            row.setOnClickListener(v -> {
                popup.dismiss();
                a.run.run();
            });
            box.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        box.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int w = box.getMeasuredWidth();
        int h = box.getMeasuredHeight();
        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;

        int x = (left + right) / 2 - w / 2;
        x = Math.max(dp(8), Math.min(x, screenW - w - dp(8)));
        int y = top - h - dp(8);
        if (y < dp(32)) y = bottom + dp(8);
        y = Math.max(dp(32), Math.min(y, screenH - h - dp(8)));

        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setElevation(dp(10));
        popup.setAnimationStyle(animated ? android.R.style.Animation_Dialog : 0);
        popup.showAtLocation(parent, Gravity.NO_GRAVITY, x, y);
        return popup;
    }
}
