package com.playbuddy.penbattery;

import android.graphics.Path;
import android.graphics.Region;
import android.text.Layout;
import android.text.Selection;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** 每个文本控件只有一个链接，触摸、键盘和无障碍激活共用 ClickableSpan。 */
public final class Links {
    public static final String INLINE = "  ·  ";
    public static final String STACKED = "\n";

    private static final LinkMovementMethod MOVEMENT = new LinkMovementMethod() {
        @Override public boolean onTouchEvent(TextView tv, Spannable text, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    ClickableSpan down = hit(tv, text, event);
                    if (down != null) {
                        Selection.setSelection(text, text.getSpanStart(down), text.getSpanEnd(down));
                    } else {
                        Selection.removeSelection(text);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    ClickableSpan up = hit(tv, text, event);
                    boolean sameLink = up != null && Selection.getSelectionStart(text) == text.getSpanStart(up)
                            && Selection.getSelectionEnd(text) == text.getSpanEnd(up);
                    Selection.removeSelection(text);
                    if (sameLink) up.onClick(tv);
                    break;
                case MotionEvent.ACTION_CANCEL:
                    Selection.removeSelection(text);
                    break;
            }
            return true;
        }

        @Override public boolean onKeyDown(TextView tv, Spannable text, int key, KeyEvent event) {
            if (key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_SPACE) {
                ClickableSpan[] spans = text.getSpans(0, text.length(), ClickableSpan.class);
                if (spans.length == 1) {
                    if (event.getRepeatCount() == 0) spans[0].onClick(tv);
                    return true;
                }
            }
            return super.onKeyDown(tv, text, key, event);
        }
    };

    private Links() { }

    public static void plain(@NonNull TextView tv, @NonNull String text) {
        tv.setMovementMethod(null);
        tv.setText(text);
        tv.setOnTouchListener(null);
    }

    public static void bind(@NonNull TextView tv, @Nullable String label, @NonNull String link,
                            @NonNull String sep, @NonNull Runnable onTap) {
        SpannableStringBuilder text = new SpannableStringBuilder();
        if (label != null && !label.isEmpty()) text.append(label).append(sep);
        int start = text.length();
        text.append(link);
        int color = BatteryFragment.color(tv, R.attr.colorPrimary);
        text.setSpan(new ClickableSpan() {
            @Override public void onClick(@NonNull View view) {
                onTap.run();
            }

            @Override public void updateDrawState(@NonNull android.text.TextPaint paint) {
                paint.setColor(color);
                paint.setUnderlineText(true);
            }
        }, start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        tv.setOnTouchListener(null);
        tv.setMovementMethod(MOVEMENT);
        tv.setText(text, TextView.BufferType.SPANNABLE);
    }

    @Nullable
    private static ClickableSpan hit(TextView tv, Spannable text, MotionEvent event) {
        Layout layout = tv.getLayout();
        if (layout == null) return null;
        int x = (int) event.getX() - tv.getTotalPaddingLeft() + tv.getScrollX();
        int y = (int) event.getY() - tv.getTotalPaddingTop() + tv.getScrollY();
        if (x < 0 || y < 0 || y >= layout.getHeight()) return null;

        int line = layout.getLineForVertical(y);
        if (x < layout.getLineLeft(line) || x >= layout.getLineRight(line)) return null;
        ClickableSpan[] spans = text.getSpans(layout.getLineStart(line), layout.getLineEnd(line),
                ClickableSpan.class);
        for (ClickableSpan span : spans) {
            Path path = new Path();
            layout.getSelectionPath(text.getSpanStart(span), text.getSpanEnd(span), path);
            Region bounds = new Region();
            bounds.setPath(path, new Region(0, layout.getLineTop(line), layout.getWidth(),
                    layout.getLineBottom(line)));
            if (bounds.contains(x, y)) return span;
        }
        return null;
    }
}
