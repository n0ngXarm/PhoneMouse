package com.local.bttouchpad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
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
    private final Paint innerHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mouseFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mouseStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mouseWheelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF innerRect = new RectF();
    private final RectF mouseRect = new RectF();
    private final RectF wheelRect = new RectF();
    private final RectF waveRect = new RectF();
    private final Path cursorPath = new Path();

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
    private boolean showMouseGraphic = true;

    public TouchpadView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        float dp = context.getResources().getDisplayMetrics().density;
        float sp = context.getResources().getDisplayMetrics().scaledDensity;

        bgPaint.setStyle(Paint.Style.FILL);

        borderPaint.setColor(0xFF232C42);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1.4f * dp);

        innerHighlightPaint.setColor(0x14FFFFFF);
        innerHighlightPaint.setStyle(Paint.Style.STROKE);
        innerHighlightPaint.setStrokeWidth(1f * dp);

        gridPaint.setColor(0xFF1A2233);
        gridPaint.setStyle(Paint.Style.FILL);

        mouseFillPaint.setColor(0xFF151D2F);
        mouseFillPaint.setStyle(Paint.Style.FILL);

        mouseStrokePaint.setColor(0xFF334155);
        mouseStrokePaint.setStyle(Paint.Style.STROKE);
        mouseStrokePaint.setStrokeWidth(2.2f * dp);
        mouseStrokePaint.setStrokeCap(Paint.Cap.ROUND);

        mouseWheelPaint.setColor(0xFF60A5FA);
        mouseWheelPaint.setStyle(Paint.Style.FILL);

        titlePaint.setColor(0xFF94A3B8);
        titlePaint.setTextAlign(Paint.Align.CENTER);
        titlePaint.setTextSize(12.5f * sp);
        titlePaint.setLetterSpacing(0.14f);
        titlePaint.setFakeBoldText(true);

        hintPaint.setColor(0xFF475569);
        hintPaint.setTextAlign(Paint.Align.CENTER);
        hintPaint.setTextSize(11f * sp);

        cursorFillPaint.setColor(0xFFF8FAFC);
        cursorFillPaint.setStyle(Paint.Style.FILL);

        cursorStrokePaint.setColor(0xFF0B0E16);
        cursorStrokePaint.setStyle(Paint.Style.STROKE);
        cursorStrokePaint.setStrokeWidth(2f * dp);
        cursorStrokePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h > 0) {
            bgPaint.setShader(new LinearGradient(
                    0, 0, 0, h,
                    0xFF141927, 0xFF0B0E16,
                    Shader.TileMode.CLAMP
            ));
        }
    }

    private void updateAccent() {
        int border = connected ? (airMouseActive ? 0xFF10B981 : 0xFF3B82F6) : 0xFF232C42;
        int stroke = connected ? (airMouseActive ? 0xFF34D399 : 0xFF60A5FA) : 0xFF3B4761;
        int wheel = connected ? (airMouseActive ? 0xFF34D399 : 0xFF38BDF8) : 0xFF475569;
        borderPaint.setColor(border);
        mouseStrokePaint.setColor(stroke);
        mouseWheelPaint.setColor(wheel);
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

    public void setShowMouseGraphic(boolean show) {
        this.showMouseGraphic = show;
        invalidate();
    }

    public void setSettings(float sensitivity, float scrollSensitivity, boolean naturalScroll) {
        this.sensitivity = sensitivity;
        this.scrollSensitivity = scrollSensitivity;
        this.naturalScroll = naturalScroll;
    }

    private void drawCenterMouse(Canvas canvas, float cx, float cy, float dp) {
        // Scale mouse nicely to fit both compact landscape and tall portrait
        float mw = Math.min(getWidth() * 0.24f, 64f * dp);
        float mh = mw * 1.48f;
        float top = cy - mh * 0.58f;
        float left = cx - mw * 0.5f;
        float right = cx + mw * 0.5f;
        float bottom = top + mh;

        // Soft ambient glow behind the mouse
        int glowColor = connected
                ? (airMouseActive ? 0x3310B981 : 0x333B82F6)
                : 0x1864748B;
        float glowR = mh * 0.85f;
        haloPaint.setShader(new RadialGradient(cx, top + mh * 0.5f, glowR, glowColor, 0x00000000, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, top + mh * 0.5f, glowR, haloPaint);

        // Wireless signal arcs above the mouse when connected
        if (connected) {
            float arcCy = top - 4f * dp;
            for (int i = 1; i <= 2; i++) {
                float r = (10f + i * 8f) * dp;
                waveRect.set(cx - r, arcCy - r, cx + r, arcCy + r);
                canvas.drawArc(waveRect, 225f, 90f, false, mouseStrokePaint);
            }
        }

        // Ergonomic rounded mouse body
        float corner = mw * 0.48f;
        mouseRect.set(left, top, right, bottom);
        canvas.drawRoundRect(mouseRect, corner, corner, mouseFillPaint);
        canvas.drawRoundRect(mouseRect, corner, corner, mouseStrokePaint);

        // Button seam (horizontal + vertical center split)
        float seamY = top + mh * 0.40f;
        canvas.drawLine(left + 2f * dp, seamY, right - 2f * dp, seamY, mouseStrokePaint);
        canvas.drawLine(cx, top + 2f * dp, cx, seamY, mouseStrokePaint);

        // Glowing center scroll wheel pill
        float ww = mw * 0.14f;
        float wh = mh * 0.19f;
        float wy = top + mh * 0.14f;
        wheelRect.set(cx - ww * 0.5f, wy, cx + ww * 0.5f, wy + wh);
        canvas.drawRoundRect(wheelRect, ww * 0.5f, ww * 0.5f, mouseWheelPaint);

        // Compact status label under the mouse
        String title = airMouseActive
                ? "AIR MOUSE ACTIVE"
                : (connected ? "PHONEMOUSE READY" : "TAP STATUS TO CONNECT");
        titlePaint.setColor(airMouseActive ? 0xFF34D399 : (connected ? 0xFF60A5FA : 0xFF64748B));
        canvas.drawText(title, cx, bottom + 22f * dp, titlePaint);
        canvas.drawText("1F Move / Tap  •  2F Scroll / Right  •  3F Middle", cx, bottom + 40f * dp, hintPaint);
    }

    private void drawMiniMouseAt(Canvas canvas, float x, float y, float dp) {
        int haloCenter = airMouseActive ? 0x6610B981 : 0x663B82F6;
        float rHalo = 44f * dp;
        haloPaint.setShader(new RadialGradient(x, y, rHalo, haloCenter, 0x00000000, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, rHalo, haloPaint);

        if (!showMouseGraphic) return;

        // Sleek glowing mini real mouse silhouette centered on fingertip
        float mw = 30f * dp;
        float mh = 44f * dp;
        float left = x - mw * 0.5f;
        float top = y - mh * 0.5f;
        float right = x + mw * 0.5f;
        float bottom = y + mh * 0.5f;
        float corner = mw * 0.48f;

        mouseRect.set(left, top, right, bottom);
        canvas.drawRoundRect(mouseRect, corner, corner, mouseFillPaint);
        canvas.drawRoundRect(mouseRect, corner, corner, mouseStrokePaint);

        // Left/Right button seam
        float seamY = top + mh * 0.42f;
        canvas.drawLine(left + 1.5f * dp, seamY, right - 1.5f * dp, seamY, mouseStrokePaint);
        canvas.drawLine(x, top + 1.5f * dp, x, seamY, mouseStrokePaint);

        // Glowing scroll wheel pill
        float ww = mw * 0.18f;
        float wh = mh * 0.20f;
        float wy = top + mh * 0.14f;
        wheelRect.set(x - ww * 0.5f, wy, x + ww * 0.5f, wy + wh);
        canvas.drawRoundRect(wheelRect, ww * 0.5f, ww * 0.5f, mouseWheelPaint);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float dp = getResources().getDisplayMetrics().density;
        float w = getWidth();
        float h = getHeight();
        float pad = 1.5f * dp;
        float radius = 22f * dp;

        rect.set(pad, pad, w - pad, h - pad);
        canvas.drawRoundRect(rect, radius, radius, bgPaint);

        // Subtle precision dot-grid
        float step = 30f * dp;
        float inset = 28f * dp;
        float dotR = 1.1f * dp;
        for (float y = inset; y < h - inset; y += step) {
            for (float x = inset; x < w - inset; x += step) {
                canvas.drawCircle(x, y, dotR, gridPaint);
            }
        }

        // Inner glass bevel + outer rim
        innerRect.set(pad + 1.5f * dp, pad + 1.5f * dp, w - pad - 1.5f * dp, h - pad - 1.5f * dp);
        canvas.drawRoundRect(innerRect, radius - 1.5f * dp, radius - 1.5f * dp, innerHighlightPaint);
        canvas.drawRoundRect(rect, radius, radius, borderPaint);

        if (drawCount == 0) {
            if (showMouseGraphic) {
                drawCenterMouse(canvas, w / 2f, h / 2f, dp);
            } else {
                String title = airMouseActive
                        ? "AIR MOUSE ACTIVE"
                        : (connected ? "PHONEMOUSE READY" : "TAP STATUS TO CONNECT");
                titlePaint.setColor(airMouseActive ? 0xFF34D399 : (connected ? 0xFF60A5FA : 0xFF64748B));
                canvas.drawText(title, w / 2f, h / 2f - 6f * dp, titlePaint);
                canvas.drawText("1F Move / Tap  •  2F Scroll / Right  •  3F Middle", w / 2f, h / 2f + 16f * dp, hintPaint);
            }
        } else {
            for (int i = 0; i < drawCount; i++) {
                drawMiniMouseAt(canvas, touchX[i], touchY[i], dp);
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
                    float accel = 1.0f + Math.min(mag / 40f, 0.9f);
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
