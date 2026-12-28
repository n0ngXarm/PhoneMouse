package com.local.bttouchpad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

public class TouchpadView extends View {
    public interface Listener {
        void onMove(int dx, int dy);
        void onScroll(int dx, int dy);
        void onTap(int fingerCount);
        void onDragStart();
        void onDragEnd();
    }

    private final Listener listener;
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private float sensitivity = 1.6f;
    private float scrollSensitivity = 0.08f;
    private boolean naturalScroll = true;

    private static final long TAP_TIMEOUT_MS = 220;
    private static final long DOUBLE_TAP_WINDOW_MS = 270;
    private static final float TAP_SLOP_PX = 24f;
    private static final float MOVE_THRESHOLD_PX = 6f;

    private long gestureStartMs = 0;
    private long lastSingleTapMs = 0;
    private int maxFingers = 0;
    private float totalMove = 0f;
    private boolean dragging = false;
    private boolean moveUnlocked = false;
    private int activePointerCount = 0;

    private float prevAvgX = 0f;
    private float prevAvgY = 0f;
    private float remX = 0f;
    private float remY = 0f;
    private float scrollRemX = 0f;
    private float scrollRemY = 0f;

    private final float[] touchX = new float[5];
    private final float[] touchY = new float[5];
    private int drawCount = 0;
    private boolean connected = false;
    private boolean airMouseActive = false;

    public TouchpadView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        float dp = context.getResources().getDisplayMetrics().density;

        bgPaint.setColor(0xFF10141E);
        bgPaint.setStyle(Paint.Style.FILL);

        borderPaint.setColor(0xFF232B3B);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1.5f * dp);

        gridPaint.setColor(0xFF1B2231);
        gridPaint.setStyle(Paint.Style.FILL);

        float sp = context.getResources().getDisplayMetrics().scaledDensity;
        titlePaint.setColor(0xFF94A3B8);
        titlePaint.setTextAlign(Paint.Align.CENTER);
        titlePaint.setTextSize(15f * sp);
        titlePaint.setFakeBoldText(true);

        hintPaint.setColor(0xFF475569);
        hintPaint.setTextAlign(Paint.Align.CENTER);
        hintPaint.setTextSize(12f * sp);

        dotPaint.setColor(0x403B82F6);
        dotPaint.setStyle(Paint.Style.FILL);

        ringPaint.setColor(0xCC60A5FA);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(2f * dp);

        outerRingPaint.setColor(0x3360A5FA);
        outerRingPaint.setStyle(Paint.Style.STROKE);
        outerRingPaint.setStrokeWidth(1.2f * dp);
    }

    private void updateAccent() {
        int border = connected ? (airMouseActive ? 0xFF10B981 : 0xFF3B82F6) : 0xFF232B3B;
        int dot = airMouseActive ? 0x4010B981 : 0x403B82F6;
        int ring = airMouseActive ? 0xCC34D399 : 0xCC60A5FA;
        int outer = airMouseActive ? 0x3334D399 : 0x3360A5FA;
        borderPaint.setColor(border);
        dotPaint.setColor(dot);
        ringPaint.setColor(ring);
        outerRingPaint.setColor(outer);
        invalidate();
    }

    public void setConnected(boolean connected) {
        this.connected = connected;
        updateAccent();
    }

    public void setAirMouseActive(boolean active) {
        this.airMouseActive = active;
        updateAccent();
    }

    public void setSettings(float sensitivity, float scrollSensitivity, boolean naturalScroll) {
        this.sensitivity = sensitivity;
        this.scrollSensitivity = scrollSensitivity;
        this.naturalScroll = naturalScroll;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float dp = getResources().getDisplayMetrics().density;
        float pad = 2f * dp;
        float radius = 22f * dp;
        rect.set(pad, pad, getWidth() - pad, getHeight() - pad);
        canvas.drawRoundRect(rect, radius, radius, bgPaint);

        // Subtle precision dot-grid texture
        float step = 28f * dp;
        float inset = 24f * dp;
        float dotR = 1.4f * dp;
        for (float y = inset; y < getHeight() - inset; y += step) {
            for (float x = inset; x < getWidth() - inset; x += step) {
                canvas.drawCircle(x, y, dotR, gridPaint);
            }
        }

        canvas.drawRoundRect(rect, radius, radius, borderPaint);

        if (drawCount == 0) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            String title = airMouseActive
                    ? "AIR MOUSE ACTIVE"
                    : (connected ? "TOUCHPAD READY" : "CONNECT BLUETOOTH TO START");
            titlePaint.setColor(airMouseActive ? 0xFF34D399 : (connected ? 0xFF60A5FA : 0xFF64748B));
            canvas.drawText(title, cx, cy - 10f * dp, titlePaint);
            canvas.drawText("1 finger: Move / Tap  •  Double-tap & hold: Drag", cx, cy + 16f * dp, hintPaint);
            canvas.drawText("2 fingers: Scroll / Right click  •  3 fingers: Middle click", cx, cy + 36f * dp, hintPaint);
        } else {
            for (int i = 0; i < drawCount; i++) {
                canvas.drawCircle(touchX[i], touchY[i], 38f * dp, outerRingPaint);
                canvas.drawCircle(touchX[i], touchY[i], 24f * dp, dotPaint);
                canvas.drawCircle(touchX[i], touchY[i], 24f * dp, ringPaint);
            }
        }
    }

    private float avgX(MotionEvent ev, int skipIdx) {
        float sum = 0f;
        int n = 0;
        for (int i = 0; i < ev.getPointerCount(); i++) {
            if (i == skipIdx) continue;
            sum += ev.getX(i);
            n++;
        }
        return n > 0 ? sum / n : 0f;
    }

    private float avgY(MotionEvent ev, int skipIdx) {
        float sum = 0f;
        int n = 0;
        for (int i = 0; i < ev.getPointerCount(); i++) {
            if (i == skipIdx) continue;
            sum += ev.getY(i);
            n++;
        }
        return n > 0 ? sum / n : 0f;
    }

    public void resetGesture() {
        if (dragging) {
            dragging = false;
            listener.onDragEnd();
        }
        maxFingers = 0;
        totalMove = 0f;
        moveUnlocked = false;
        remX = 0f;
        remY = 0f;
        scrollRemX = 0f;
        scrollRemY = 0f;
        activePointerCount = 0;
        drawCount = 0;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        int count = ev.getPointerCount();
        long now = SystemClock.uptimeMillis();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                gestureStartMs = now;
                maxFingers = 1;
                totalMove = 0f;
                moveUnlocked = false;
                remX = 0f;
                remY = 0f;
                scrollRemX = 0f;
                scrollRemY = 0f;
                activePointerCount = 1;
                prevAvgX = ev.getX(0);
                prevAvgY = ev.getY(0);
                if (now - lastSingleTapMs <= DOUBLE_TAP_WINDOW_MS) {
                    dragging = true;
                    moveUnlocked = true;
                    listener.onDragStart();
                }
                break;

            case MotionEvent.ACTION_POINTER_DOWN:
                activePointerCount = count;
                if (count > maxFingers) maxFingers = count;
                prevAvgX = avgX(ev, -1);
                prevAvgY = avgY(ev, -1);
                break;

            case MotionEvent.ACTION_MOVE: {
                float curX = avgX(ev, -1);
                float curY = avgY(ev, -1);
                float dx = curX - prevAvgX;
                float dy = curY - prevAvgY;
                prevAvgX = curX;
                prevAvgY = curY;
                totalMove += Math.abs(dx) + Math.abs(dy);

                if (count == 1 && (maxFingers == 1 || dragging)) {
                    if (!moveUnlocked && totalMove >= MOVE_THRESHOLD_PX) {
                        moveUnlocked = true;
                    }
                    if (!moveUnlocked) break;
                    float mag = (float) Math.hypot(dx, dy);
                    float accel = 1.0f + Math.min(mag / 18f, 1.8f);
                    remX += dx * sensitivity * accel;
                    remY += dy * sensitivity * accel;
                    int ix = (int) remX;
                    int iy = (int) remY;
                    remX -= ix;
                    remY -= iy;
                    if (ix != 0 || iy != 0) {
                        listener.onMove(clamp(ix), clamp(iy));
                    }
                } else if (count == 2) {
                    float sign = naturalScroll ? 1f : -1f;
                    scrollRemY += dy * scrollSensitivity * sign;
                    scrollRemX += -dx * scrollSensitivity * sign;
                    int sy = (int) scrollRemY;
                    int sx = (int) scrollRemX;
                    scrollRemY -= sy;
                    scrollRemX -= sx;
                    if (sx != 0 || sy != 0) {
                        listener.onScroll(clamp(sx), clamp(sy));
                    }
                }
                break;
            }

            case MotionEvent.ACTION_POINTER_UP: {
                int skip = ev.getActionIndex();
                activePointerCount = count - 1;
                prevAvgX = avgX(ev, skip);
                prevAvgY = avgY(ev, skip);
                break;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                long dt = now - gestureStartMs;
                if (dragging) {
                    listener.onDragEnd();
                    dragging = false;
                    lastSingleTapMs = 0;
                } else if (action == MotionEvent.ACTION_UP
                        && dt <= TAP_TIMEOUT_MS
                        && totalMove <= TAP_SLOP_PX) {
                    if (maxFingers == 1) {
                        listener.onTap(1);
                        lastSingleTapMs = now;
                    } else if (maxFingers == 2) {
                        listener.onTap(2);
                        lastSingleTapMs = 0;
                    } else if (maxFingers >= 3) {
                        listener.onTap(3);
                        lastSingleTapMs = 0;
                    }
                } else {
                    lastSingleTapMs = 0;
                }
                activePointerCount = 0;
                drawCount = 0;
                invalidate();
                return true;
            }
        }

        drawCount = Math.min(count, touchX.length);
        for (int i = 0; i < drawCount; i++) {
            touchX[i] = ev.getX(i);
            touchY[i] = ev.getY(i);
        }
        invalidate();
        return true;
    }

    private static int clamp(int v) {
        if (v > 127) return 127;
        if (v < -127) return -127;
        return v;
    }
}
