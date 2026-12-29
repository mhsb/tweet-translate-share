package ir.sheibah.tafsir;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

/**
 * A floating pane of real frosted glass: whatever scrolls underneath is re-drawn inside it, blurred.
 * Needs Android 12; older phones get a nearly opaque pane. The views passed in must not contain the pane.
 */
final class GlassPane extends FrameLayout {
    private final View[] behind;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Path outline = new Path();
    private final int space;
    private Object node;   // RenderNode, kept untyped so the class loads on old phones

    private final ViewTreeObserver.OnScrollChangedListener scrolled = this::invalidate;
    private final ViewTreeObserver.OnGlobalLayoutListener laidOut = this::invalidate;

    GlassPane(Context c, View... behind) {
        super(c);
        this.behind = behind;
        space = Ui.dp(c, 12);
        setPadding(space, space, space, space);
        setWillNotDraw(false);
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
        float r = Math.min(Ui.dp(getContext(), 32), box.height() / 2);
        outline.reset();
        outline.addRoundRect(box, r, r, Path.Direction.CW);

        // soft shadow, outside the pane only
        c.save();
        if (Build.VERSION.SDK_INT >= 26) c.clipOutPath(outline);
        else c.clipPath(outline, android.graphics.Region.Op.DIFFERENCE);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        paint.setShadowLayer(space * .8f, 0, space * .3f, Ui.dark ? 0x80000000 : 0x33101C1A);
        c.drawRoundRect(box, r, r, paint);
        paint.clearShadowLayer();
        c.restore();

        boolean blurred = Build.VERSION.SDK_INT >= 31 && c.isHardwareAccelerated() && blur(c);
        paint.setColor(Ui.dark ? (blurred ? 0xA61A2624 : 0xF01A2624) : (blurred ? 0xA8FFFFFF : 0xF2FFFFFF));
        c.drawRoundRect(box, r, r, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(getContext(), 1));
        paint.setColor(Ui.dark ? 0x26FFFFFF : 0x14000000);
        c.drawRoundRect(box, r, r, paint);
    }

    private boolean blur(Canvas canvas) {
        if (Build.VERSION.SDK_INT < 31) return false;
        int w = getWidth(), h = getHeight();
        if (node == null) node = new RenderNode("glass");
        RenderNode n = (RenderNode) node;
        n.setPosition(0, 0, w, h);
        int[] me = new int[2], other = new int[2];
        getLocationInWindow(me);
        Canvas record = n.beginRecording(w, h);
        try {
            record.drawColor(Ui.bgTop());
            for (View v : behind) {
                v.getLocationInWindow(other);
                record.save();
                record.translate(other[0] - me[0], other[1] - me[1]);
                v.draw(record);
                record.restore();
            }
        } finally {
            n.endRecording();
        }
        float radius = Ui.dp(getContext(), 20);
        n.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        canvas.save();
        canvas.clipPath(outline);
        canvas.drawRenderNode(n);
        canvas.restore();
        return true;
    }
}
