package com.vpntime.app.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.vpntime.app.R;

public final class StatCard extends LinearLayout {

    private final TextView valueView;
    private final TextView subView;

    public StatCard(Context c, String label, int accent) {
        super(c);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(UiKit.dp(c, 16), UiKit.dp(c, 14), UiKit.dp(c, 16), UiKit.dp(c, 14));
        setBackground(UiKit.box(c, c.getColor(R.color.surface), 18, c.getColor(R.color.stroke)));
        setMinimumHeight(UiKit.dp(c, 92));

        LinearLayout labelRow = new LinearLayout(c);
        labelRow.setOrientation(HORIZONTAL);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(c);
        dot.setBackground(UiKit.circle(c, accent));
        labelRow.addView(dot, new LinearLayout.LayoutParams(UiKit.dp(c, 6), UiKit.dp(c, 6)));

        TextView labelView = UiKit.text(c, label, 11, c.getColor(R.color.text_muted), false);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        labelLp.setMargins(UiKit.dp(c, 7), 0, 0, 0);
        labelRow.addView(labelView, labelLp);
        addView(labelRow);

        valueView = UiKit.text(c, "0m", 25, c.getColor(R.color.text), true);
        valueView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        LinearLayout.LayoutParams valueLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        valueLp.setMargins(0, UiKit.dp(c, 8), 0, 0);
        addView(valueView, valueLp);

        subView = UiKit.text(c, "0 次记录", 10, c.getColor(R.color.text_dim), false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        subLp.setMargins(0, UiKit.dp(c, 3), 0, 0);
        addView(subView, subLp);
    }

    public void setValues(String value, String sub) {
        valueView.setText(value);
        subView.setText(sub);
    }
}
