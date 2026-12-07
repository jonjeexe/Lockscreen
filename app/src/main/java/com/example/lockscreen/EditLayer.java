package com.example.lockscreen;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Edit-mode layer: frame around the clock, corner handle, pinch, Cancel/Done. */
final class EditLayer extends FrameLayout {

    private final View target;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float inset, radius, knobR, knobHit;
    private final ScaleGestureDetector pinch;

    private boolean dragging;
    private float startScale, startDist, pivotX, pivotY;

    EditLayer(Context c, View target, Runnable onCancel, Runnable onDone) {
        super(c);
        this.target = target;
        setWillNotDraw(false);
        setClickable(true);

        inset = Styler.dp(c, 12);
        radius = Styler.dp(c, 24);
        knobR = Styler.dp(c, 10);
        knobHit = Styler.dp(c, 32);

        fill.setColor(0x14FFFFFF);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Styler.dp(c, 1.5f));
        stroke.setColor(0xAAFFFFFF);
        knob.setColor(0xF2FFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Styler.dp(c, 2));
        ring.setColor(0x55000000);

        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                Styler.setScale(Styler.scale * d.getScaleFactor());
                return true;
            }
        });

        int sb = 0;
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (id > 0) sb = c.getResources().getDimensionPixelSize(id);
        int m = Styler.dp(c, 16);

        FrameLayout.LayoutParams lc = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        lc.setMargins(m, sb + Styler.dp(c, 8), 0, 0);
        addView(pill(c, "Cancel", onCancel), lc);

        FrameLayout.LayoutParams ld = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        ld.setMargins(0, sb + Styler.dp(c, 8), m, 0);
        addView(pill(c, "Done", onDone), ld);

        TextView hint = new TextView(c);
        hint.setText("Pinch or drag the corner to resize");
        hint.setTextColor(0xCCFFFFFF);
        hint.setTextSize(13);
        FrameLayout.LayoutParams lh = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lh.bottomMargin = Styler.dp(c, 150);
        addView(hint, lh);
    }

    private TextView pill(Context c, String text, Runnable action) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        int h = Styler.dp(c, 16), v = Styler.dp(c, 8);
        t.setPadding(h, v, h, v);
        t.setBackground(Styler.glassPill(c));
        t.setOnClickListener(x -> action.run());
        return t;
    }

    private void updateRect() {
        int[] a = new int[2], b = new int[2];
        target.getLocationOnScreen(a);
        getLocationOnScreen(b);
        float l = a[0] - b[0], t = a[1] - b[1];
        rect.set(l + inset, t, l + target.getWidth() - inset, t + target.getHeight());
    }

    @Override
    protected void onDraw(Canvas c) {
        updateRect();
        c.drawRoundRect(rect, radius, radius, fill);
        c.drawRoundRect(rect, radius, radius, stroke);
        c.drawCircle(rect.right, rect.bottom, knobR, knob);
        c.drawCircle(rect.right, rect.bottom, knobR, ring);
        postInvalidateOnAnimation();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        pinch.onTouchEvent(e);
        if (pinch.isInProgress() || e.getPointerCount() > 1) {
            dragging = false;
            return true;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                updateRect();
                if (Math.hypot(e.getX() - rect.right, e.getY() - rect.bottom) <= knobHit) {
                    dragging = true;
                    startScale = Styler.scale;
                    pivotX = rect.centerX();
                    pivotY = rect.top;
                    startDist = (float) Math.max(1.0,
                            Math.hypot(e.getX() - pivotX, e.getY() - pivotY));
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    float d = (float) Math.hypot(e.getX() - pivotX, e.getY() - pivotY);
                    Styler.setScale(startScale * d / startDist);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
            default:
                return true;
        }
    }
}
