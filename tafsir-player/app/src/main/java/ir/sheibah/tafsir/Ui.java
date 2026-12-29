package ir.sheibah.tafsir;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Glass design language: colours, surfaces, backdrop, motion and icons. */
final class Ui {
    static final int PRIMARY = 0xFF0F8A75, PRIMARY_DARK = 0xFF0A5A4C, GOLD = 0xFFE5B454;
    static boolean dark;

    static int bgTop() { return dark ? 0xFF07110F : 0xFFE9F3EF; }
    static int bgBottom() { return dark ? 0xFF0D1B24 : 0xFFF6EFE2; }
    static int ink() { return dark ? 0xFFEDF5F2 : 0xFF12221F; }
    static int muted() { return dark ? 0xFF9DB3AD : 0xFF566A65; }
    static int accent() { return dark ? 0xFF5EDCC0 : 0xFF0B7865; }
    static int track() { return dark ? 0x33FFFFFF : 0x22000000; }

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

    // ---------- surfaces ----------

    static final int PANE = 0, ACTIVE = 1, SOLID = 2;

    /** Frosted pane with a soft shadow around it, a sheen and a bright edge. */
    static final class Glass extends Drawable {
        private final int kind;
        private final float radius, spread;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF(), ring = new RectF();
        private final Path outline = new Path();

        Glass(Context c, int kind, float radius) {
            this.kind = kind;
            this.radius = dp(c, radius);
            spread = dp(c, 5);
        }

        @Override public void draw(Canvas c) {
            box.set(getBounds());
            box.inset(spread, spread);
            if (box.width() <= 0 || box.height() <= 0) return;
            // tighter corners read as a cut pane; only round buttons stay fully round
            float big = radius >= spread * 8 ? radius : radius * .7f;
            float r = Math.min(big, box.height() / 2);
            float px = spread / 5; // about one dp
            outline.reset();
            outline.addRoundRect(box, r, r, Path.Direction.CW);

            // one short, close shadow outside the pane: a sheet lying just above the page
            c.save();
            if (android.os.Build.VERSION.SDK_INT >= 26) c.clipOutPath(outline);
            else c.clipPath(outline, android.graphics.Region.Op.DIFFERENCE);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(dark ? 0x40000000 : 0x140E2E27);
            ring.set(box);
            ring.offset(0, px * 2);
            c.drawRoundRect(ring, r, r, paint);
            c.restore();

            int sheen, body;
            if (kind == SOLID) {
                sheen = 0xF2139880;
                body = 0xF20D7A67;
            } else if (kind == ACTIVE) {
                sheen = dark ? 0x4D5EDCC0 : 0xB3CFF3E8;
                body = dark ? 0x385EDCC0 : 0x99C2EDE0;
            } else {
                sheen = dark ? 0x1FFFFFFF : 0x85FFFFFF;
                body = dark ? 0x12FFFFFF : 0x5CFFFFFF;
            }
            // a reflection with a hard border, not a fade
            paint.setColor(0xFF000000);
            paint.setShader(new LinearGradient(box.left, box.top, box.left + box.height() * .9f,
                box.top + box.height() * 1.6f, new int[]{sheen, sheen, body, body},
                new float[]{0, .36f, .362f, 1}, Shader.TileMode.CLAMP));
            c.drawRoundRect(box, r, r, paint);

            // crisp double edge: thin dark outline, bright line just inside it
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(px);
            paint.setColor(dark ? 0x80000000 : 0x2E0E4A3E);
            c.drawRoundRect(box, r, r, paint);
            box.inset(px, px);
            paint.setColor(kind == SOLID ? 0x80FFFFFF : dark ? 0x52FFFFFF : 0xF2FFFFFF);
            c.drawRoundRect(box, r - px, r - px, paint);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    static Drawable glass(Context c, int kind, float radius) {
        return new Glass(c, kind, radius);
    }

    static Drawable touch(Context c, int kind, float radius) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(-1);
        mask.setCornerRadius(dp(c, radius));
        LayerDrawable inset = new LayerDrawable(new Drawable[]{mask});
        int s = dp(c, 5);
        inset.setLayerInset(0, s, s, s, s);
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x33FFFFFF : 0x22000000), glass(c, kind, radius), inset);
    }

    /** Gentle press-in while a finger is down; the click itself is untouched. */
    static void springy(View v) {
        v.setOnTouchListener((view, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(.95f).scaleY(.95f).setDuration(120).start();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1).scaleY(1).setInterpolator(new OvershootInterpolator(2f))
                    .setDuration(320).start();
            }
            return false;
        });
    }

    static void enter(View v, int delay, float from) {
        v.setAlpha(0);
        v.setTranslationY(dp(v.getContext(), from));
        v.animate().alpha(1).translationY(0).setStartDelay(delay).setDuration(440)
            .setInterpolator(new DecelerateInterpolator(1.8f)).start();
    }

    static void style(SeekBar bar) {
        Context c = bar.getContext();
        GradientDrawable back = new GradientDrawable();
        back.setColor(track());
        back.setCornerRadius(dp(c, 4));
        back.setSize(-1, dp(c, 6));
        GradientDrawable front = new GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT,
            new int[]{PRIMARY, 0xFF5EDCC0});
        front.setCornerRadius(dp(c, 4));
        front.setSize(-1, dp(c, 6));
        LayerDrawable layers = new LayerDrawable(new Drawable[]{back,
            new ClipDrawable(front, Gravity.RIGHT, ClipDrawable.HORIZONTAL)});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        for (int i = 0; i < 2; i++) {
            layers.setLayerGravity(i, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL);
            layers.setLayerHeight(i, dp(c, 6));
        }
        bar.setProgressDrawable(layers);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(-1);
        thumb.setStroke(dp(c, 4), PRIMARY);
        thumb.setSize(dp(c, 18), dp(c, 18));
        bar.setThumb(thumb);
        bar.setSplitTrack(false);
    }

    // ---------- backdrop ----------

    /** Slowly drifting soft lights behind the glass; this is what makes the panes look frosted. */
    static final class Backdrop extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ValueAnimator drift = ValueAnimator.ofFloat(0, (float) (Math.PI * 2));
        private float phase;

        Backdrop(Context c) {
            super(c);
            drift.setDuration(32000);
            drift.setRepeatCount(ValueAnimator.INFINITE);
            drift.setInterpolator(new LinearInterpolator());
            drift.addUpdateListener(a -> {
                // 20 frames a second is plenty for something this slow
                float next = (float) a.getAnimatedValue();
                if (Math.abs(next - phase) >= .0098f) {
                    phase = next;
                    invalidate();
                }
            });
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            drift.start();
        }

        @Override protected void onDetachedFromWindow() {
            drift.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (drift == null) return;
            if (visibility == VISIBLE) drift.resume(); else drift.pause();
        }

        private void light(Canvas c, float x, float y, float r, int color) {
            paint.setShader(new RadialGradient(x, y, r, color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, r, paint);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            paint.setColor(0xFF000000);
            paint.setShader(new LinearGradient(0, 0, 0, h, bgTop(), bgBottom(), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, paint);
            float s = (float) Math.sin(phase), k = (float) Math.cos(phase);
            light(c, w * (.85f + .10f * s), h * (.12f + .05f * k), w * .80f, dark ? 0x8014A58B : 0x8C4FD1B5);
            light(c, w * (.08f + .08f * k), h * (.45f + .07f * s), w * .75f, dark ? 0x662B5FB8 : 0x668FB8FF);
            light(c, w * (.75f - .12f * s), h * (.88f + .04f * k), w * .85f, dark ? 0x55B98428 : 0x80F4C76A);
        }
    }

    // ---------- text and layout ----------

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

    static TextView chip(Context c, String value, int color, int kind, Runnable action) {
        TextView t = text(c, value, 14, color);
        t.setGravity(Gravity.CENTER);
        t.setBackground(touch(c, kind, 22));
        t.setPadding(dp(c, 14), dp(c, 13), dp(c, 14), dp(c, 13));
        t.setOnClickListener(v -> action.run());
        springy(t);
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

    /** Buttons drawn by hand so they look the same on every phone; shape changes are animated. */
    static final class Icon extends View {
        static final int PLAY = 0, PAUSE = 1, NEXT = 2, PREV = 3, BACK = 4, MORE = 5, SUN = 6, MOON = 7;
        private int kind;
        private final int color;
        private float scale = 1, turn = 0, halo = 0;
        private ValueAnimator pulse;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Context c, int kind, int color, Runnable action) {
            super(c);
            this.kind = kind;
            this.color = color;
            setOnClickListener(v -> action.run());
            setContentDescription(new String[]{"پخش", "مکث", "بعدی", "قبلی", "بازگشت", "بیشتر",
                "حالت روز", "حالت شب"}[kind]);
            springy(this);
        }

        void kind(int k) {
            if (k == kind) return;
            kind = k;
            ValueAnimator a = ValueAnimator.ofFloat(0, 1);
            a.setDuration(360);
            a.setInterpolator(new OvershootInterpolator(2.2f));
            a.addUpdateListener(x -> {
                scale = (float) x.getAnimatedValue();
                turn = (1 - scale) * -90;
                invalidate();
            });
            a.start();
        }

        /** Soft rings that breathe around the main button while audio plays. */
        void pulsing(boolean on) {
            if (on && pulse == null) {
                pulse = ValueAnimator.ofFloat(0, 1);
                pulse.setDuration(2200);
                pulse.setRepeatCount(ValueAnimator.INFINITE);
                pulse.addUpdateListener(x -> {
                    halo = (float) x.getAnimatedValue();
                    invalidate();
                });
                pulse.start();
            } else if (!on && pulse != null) {
                pulse.cancel();
                pulse = null;
                halo = 0;
                invalidate();
            }
        }

        @Override protected void onDetachedFromWindow() {
            pulsing(false);
            super.onDetachedFromWindow();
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
            paint.setStrokeCap(Paint.Cap.ROUND);
            if (pulse != null) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(r / 6);
                for (int i = 0; i < 2; i++) {
                    float t = (halo + i * .5f) % 1;
                    paint.setColor(accent());
                    paint.setAlpha((int) (110 * (1 - t)));
                    c.drawCircle(x, y, Math.min(w, h) * (.38f + .11f * t), paint);
                }
            }
            c.save();
            c.scale(scale, scale, x, y);
            c.rotate(turn, x, y);
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeWidth(r / 4);
            if (kind == PLAY) {
                triangle(c, x - r * .7f, y - r, x + r, y, x - r * .7f, y + r);
            } else if (kind == PAUSE) {
                c.drawRoundRect(x - r * .8f, y - r, x - r * .2f, y + r, r / 5, r / 5, paint);
                c.drawRoundRect(x + r * .2f, y - r, x + r * .8f, y + r, r / 5, r / 5, paint);
            } else if (kind == NEXT || kind == PREV) {
                // right-to-left layout: "next" points left
                float d = kind == NEXT ? -1 : 1;
                triangle(c, x - d * r * .8f, y - r * .8f, x + d * r * .5f, y, x - d * r * .8f, y + r * .8f);
                c.drawRoundRect(x + d * r * .5f - r * .15f, y - r * .8f, x + d * r * .5f + r * .15f, y + r * .8f,
                    r / 6, r / 6, paint);
            } else if (kind == BACK) {
                // points right, which is "back" in a right-to-left layout
                paint.setStyle(Paint.Style.STROKE);
                c.drawLine(x - r, y, x + r, y, paint);
                c.drawLine(x + r, y, x + r * .2f, y - r * .8f, paint);
                c.drawLine(x + r, y, x + r * .2f, y + r * .8f, paint);
            } else if (kind == SUN) {
                c.drawCircle(x, y, r * .5f, paint);
                paint.setStrokeWidth(r / 5);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * i / 4;
                    c.drawLine(x + (float) Math.cos(a) * r * .8f, y + (float) Math.sin(a) * r * .8f,
                        x + (float) Math.cos(a) * r * 1.15f, y + (float) Math.sin(a) * r * 1.15f, paint);
                }
            } else if (kind == MOON) {
                Path moon = new Path(), bite = new Path();
                moon.addCircle(x, y, r, Path.Direction.CW);
                bite.addCircle(x + r * .55f, y - r * .45f, r * .85f, Path.Direction.CW);
                moon.op(bite, Path.Op.DIFFERENCE);
                c.drawPath(moon, paint);
            } else {
                for (int i = -1; i <= 1; i++) c.drawCircle(x, y + i * r * .8f, r / 6, paint);
            }
            c.restore();
        }
    }
}
