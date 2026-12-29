package ir.sheibah.tafsir;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

/**
 * A floating pane of frosted glass: what lies underneath is drawn small, blurred here in the app
 * (so it does not depend on the Android version or the phone maker) and shown through a thin tint.
 * The views passed in must not contain the pane.
 */
final class GlassPane extends FrameLayout {
    private static final int SHRINK = 6, RADIUS = 3;

    private final View[] behind;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glass = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private final Path outline = new Path();
    private final int space;
    private Bitmap small;
    private int[] pixels, scratch;

    private final ViewTreeObserver.OnScrollChangedListener scrolled = this::invalidate;
    private final ViewTreeObserver.OnGlobalLayoutListener laidOut = this::invalidate;

    GlassPane(Context c, View... behind) {
        super(c);
        this.behind = behind;
        space = Ui.dp(c, 12);
        setPadding(space, space, space, space);
        setWillNotDraw(false);
        ColorMatrix vivid = new ColorMatrix();
        vivid.setSaturation(1.8f);
        glass.setColorFilter(new ColorMatrixColorFilter(vivid));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnScrollChangedListener(scrolled);
        getViewTreeObserver().addOnGlobalLayoutListener(laidOut);
        postDelayed(this::invalidate, 700); // once more after the entrance animation
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnScrollChangedListener(scrolled);
        getViewTreeObserver().removeOnGlobalLayoutListener(laidOut);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        box.set(space, space, getWidth() - space, getHeight() - space);
        if (box.width() <= 0 || box.height() <= 0) return;
        float r = Math.min(Ui.dp(getContext(), 30), box.height() / 2);
        outline.reset();
        outline.addRoundRect(box, r, r, Path.Direction.CW);

        // soft shadow, outside the pane only
        c.save();
        if (Build.VERSION.SDK_INT >= 26) c.clipOutPath(outline);
        else c.clipPath(outline, android.graphics.Region.Op.DIFFERENCE);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        paint.setShadowLayer(space * .8f, 0, space * .3f, Ui.dark ? 0x99000000 : 0x40101C1A);
        c.drawRoundRect(box, r, r, paint);
        paint.clearShadowLayer();
        c.restore();

        c.save();
        c.clipPath(outline);
        snapshot();
        c.drawBitmap(small, null, new RectF(0, 0, small.getWidth() * SHRINK, small.getHeight() * SHRINK), glass);
        c.restore();

        // a thin tint: enough to read on, little enough to see through
        paint.setColor(Ui.dark ? 0x70101B1A : 0x66FFFFFF);
        c.drawRoundRect(box, r, r, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(getContext(), 1));
        paint.setColor(Ui.dark ? 0x40FFFFFF : 0xCCFFFFFF);
        c.drawRoundRect(box, r, r, paint);
    }

    private void snapshot() {
        int w = Math.max(1, getWidth() / SHRINK + 1), h = Math.max(1, getHeight() / SHRINK + 1);
        if (small == null || small.getWidth() != w || small.getHeight() != h) {
            small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            pixels = new int[w * h];
            scratch = new int[w * h];
        }
        small.eraseColor(Ui.bgTop());
        Canvas record = new Canvas(small);
        record.scale(1f / SHRINK, 1f / SHRINK);
        int[] me = new int[2], other = new int[2];
        getLocationOnScreen(me);
        for (View v : behind) {
            v.getLocationOnScreen(other);
            record.save();
            // a scrolled view draws in content coordinates, so take its scroll off as well
            record.translate(other[0] - me[0] - v.getScrollX(), other[1] - me[1] - v.getScrollY());
            v.draw(record);
            record.restore();
        }
        small.getPixels(pixels, 0, w, 0, 0, w, h);
        Blur.apply(pixels, scratch, w, h, RADIUS);
        small.setPixels(pixels, 0, w, 0, 0, w, h);
    }
}
