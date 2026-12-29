package ir.sheibah.tafsir;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/**
 * Time line that runs right to left. Drawn by hand: the system SeekBar mirrors its drawables
 * differently from its thumb on some phones.
 */
final class TimeBar extends View {
    interface Listener {
        void scrub(int value, boolean released);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Listener listener;
    private int max = 1, progress;
    boolean dragging;

    TimeBar(Context c, Listener listener) {
        super(c);
        this.listener = listener;
    }

    void set(int value, int length) {
        if (dragging) return;
        max = Math.max(1, length);
        progress = Math.max(0, Math.min(max, value));
        invalidate();
    }

    private float edge() {
        return Ui.dp(getContext(), 14);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(getContext(), 34));
    }

    @Override protected void onDraw(Canvas c) {
        float left = edge(), right = getWidth() - edge(), y = getHeight() / 2f;
        float thumb = right - (right - left) * progress / (float) max;
        float half = Ui.dp(getContext(), 3);
        paint.setColor(Ui.track());
        c.drawRoundRect(left, y - half, right, y + half, half, half, paint);
        paint.setColor(Ui.accent());
        c.drawRoundRect(thumb, y - half, right, y + half, half, half, paint);
        c.drawCircle(thumb, y, Ui.dp(getContext(), dragging ? 11 : 9), paint);
        paint.setColor(-1);
        c.drawCircle(thumb, y, Ui.dp(getContext(), 4), paint);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            dragging = true;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (!dragging) return false;
        float width = getWidth() - 2 * edge();
        float part = (getWidth() - edge() - e.getX()) / Math.max(1, width);
        progress = Math.round(Math.max(0, Math.min(1, part)) * max);
        boolean end = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
        if (end) dragging = false;
        if (action != MotionEvent.ACTION_CANCEL) listener.scrub(progress, end);
        invalidate();
        return true;
    }
}
