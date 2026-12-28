package ir.sheibah.tafsir;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colours and small view builders. */
final class Ui {
    static final int PRIMARY = 0xFF0F6B5C, PRIMARY_DARK = 0xFF0A4A40, GOLD = 0xFFD9A441;
    static boolean dark;

    static int bg() { return dark ? 0xFF0F1413 : 0xFFF4F1EA; }
    static int card() { return dark ? 0xFF1A2220 : 0xFFFFFFFF; }
    static int ink() { return dark ? 0xFFE8EDEB : 0xFF1C2624; }
    static int muted() { return dark ? 0xFF93A5A0 : 0xFF6B7A76; }
    static int accent() { return dark ? 0xFF4CC3AC : PRIMARY; }
    static int line() { return dark ? 0xFF2A3532 : 0xFFE3DED2; }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static String fa(Object o) {
        String s = String.valueOf(o);
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            b.append(ch >= '0' && ch <= '9' ? (char) ('۰' + ch - '0') : ch);
        }
        return b.toString();
    }

    static String time(int ms) {
        int s = ms / 1000;
        String t = s >= 3600
            ? String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
            : String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
        return fa(t);
    }

    static Drawable round(Context c, int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    static Drawable touch(Context c, int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x33808080), round(c, color, radius),
            round(c, 0xFFFFFFFF, radius));
    }

    static TextView text(Context c, String value, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static TextView oneLine(TextView t) {
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static TextView chip(Context c, String value, int color, int fill, Runnable action) {
        TextView t = text(c, value, 14, color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 14), dp(c, 9), dp(c, 14), dp(c, 9));
        t.setBackground(touch(c, fill, 20));
        t.setOnClickListener(v -> action.run());
        return t;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(-1, -2);
    }

    static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    /** Media buttons drawn by hand so they look the same on every phone. */
    static final class Icon extends View {
        static final int PLAY = 0, PAUSE = 1, NEXT = 2, PREV = 3, BACK = 4, MORE = 5;
        private int kind;
        private final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Context c, int kind, int color, Runnable action) {
            super(c);
            this.kind = kind;
            this.color = color;
            setOnClickListener(v -> action.run());
            setContentDescription(new String[]{"پخش", "مکث", "بعدی", "قبلی", "بازگشت", "بیشتر"}[kind]);
        }

        void kind(int k) {
            if (k != kind) {
                kind = k;
                invalidate();
            }
        }

        private void triangle(Canvas c, float x1, float y1, float x2, float y2, float x3, float y3) {
            Path p = new Path();
            p.moveTo(x1, y1);
            p.lineTo(x2, y2);
            p.lineTo(x3, y3);
            p.close();
            c.drawPath(p, paint);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), x = w / 2, y = h / 2, r = Math.min(w, h) * 0.22f;
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeWidth(r / 4);
            if (kind == PLAY) {
                triangle(c, x - r * .7f, y - r, x + r, y, x - r * .7f, y + r);
            } else if (kind == PAUSE) {
                c.drawRect(x - r * .8f, y - r, x - r * .2f, y + r, paint);
                c.drawRect(x + r * .2f, y - r, x + r * .8f, y + r, paint);
            } else if (kind == NEXT || kind == PREV) {
                // right-to-left layout: "next" points left
                float d = kind == NEXT ? -1 : 1;
                triangle(c, x - d * r * .8f, y - r * .8f, x + d * r * .5f, y, x - d * r * .8f, y + r * .8f);
                c.drawRect(x + d * r * .5f - r * .15f, y - r * .8f, x + d * r * .5f + r * .15f, y + r * .8f, paint);
            } else if (kind == BACK) {
                // points right, which is "back" in a right-to-left layout
                paint.setStyle(Paint.Style.STROKE);
                c.drawLine(x - r, y, x + r, y, paint);
                c.drawLine(x + r, y, x + r * .2f, y - r * .8f, paint);
                c.drawLine(x + r, y, x + r * .2f, y + r * .8f, paint);
            } else {
                for (int i = -1; i <= 1; i++) c.drawCircle(x, y + i * r * .8f, r / 6, paint);
            }
        }
    }
}
