package net.kdt.pojavlaunch.prefs;

import android.app.Activity;
import android.content.Intent;
import net.kdt.pojavlaunch.MinecraftGLSurface;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.Keep;

/** A non-interactive HUD above the game, independent of the touch-control layout. */
@Keep
public final class FrameRateOverlay extends View implements Runnable {
    static final String PREFERENCE = "showFrameRateGraph";
    public static native int nativeFrameCount();
    public static native void nativeConfigure(boolean capped, boolean record, boolean reset);
    static native int[] nativeSnapshot();

    private final MinecraftGLSurface surface;
    private final FrameReport report;
    private final String capKey;
    private boolean capped;

    boolean isCapped() { return capped; }

    void setCapped(boolean value) {
        if (capped == value) return;
        capped = value;
        LauncherPreferences.DEFAULT_PREF.edit().putBoolean(capKey, value).apply();
        surface.setCap60(value);
        updateSampling();
        invalidate();
    }

    void settingsOpen(boolean open) { surface.setSettingsOpen(open); }

    void showReport() { report.show(capped); }

    public boolean handleExport(int request, int result, Intent data) {
        return report.handleExport(request, result, data);
    }

    private final FrameRateHistory history = new FrameRateHistory();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curve = new Path();
    private String number = "–";
    private int displayed = -1;
    private final float density;
    private int ceiling = 60;
    private String renderScale;

    public void showRenderScale(int percent) {
        renderScale = percent + "% · 15 s";
        invalidate();
    }
    private String scale = "0–60 · 15 s";

    public FrameRateOverlay(FrameLayout container, Activity activity, MinecraftGLSurface surface,
                            boolean performancePreset) {
        super(container.getContext());
        this.surface = surface;
        report = new FrameReport(activity, surface);
        capKey = performancePreset ? "cap60MakeUpPerformance" : "cap60Other";
        capped = LauncherPreferences.DEFAULT_PREF.getBoolean(capKey, performancePreset);
        surface.setCap60(capped);
        density = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFocusable(false);
        setClickable(false);
        setVisibility(LauncherPreferences.DEFAULT_PREF.getBoolean(PREFERENCE, false) ? VISIBLE : GONE);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                Math.round(144 * density), Math.round(60 * density), Gravity.TOP | Gravity.LEFT);
        params.leftMargin = Math.round(10 * density);
        params.topMargin = Math.round(10 * density);
        container.addView(this, params);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateSampling();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(this);
        super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (isAttachedToWindow()) updateSampling();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (isAttachedToWindow()) updateSampling();
    }

    private boolean active() {
        return isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE;
    }

    private void updateSampling() {
        removeCallbacks(this);
        if (!active()) return;
        history.reset(System.nanoTime(), nativeFrameCount());
        displayed = -1;
        number = "–";
        updateScale();
        invalidate();
        postDelayed(this, FrameRateHistory.SAMPLE_MS);
    }

    @Override public void run() {
        if (!active()) return;
        history.add(System.nanoTime(), nativeFrameCount());
        int fps = history.average();
        if (displayed != fps) {
            displayed = fps;
            number = fps < 0 ? "–" : Integer.toString(fps);
        }
        updateScale();
        invalidate();
        postDelayed(this, FrameRateHistory.SAMPLE_MS);
    }

    private void updateScale() {
        // Allow sampling jitter around common caps without constantly rescaling.
        float peak = 0;
        for (int i = 0; i < history.intervals(); i++) peak = Math.max(peak, history.sample(i));
        int limit = Math.max(capped ? 90 : (renderScale == null ? 60 : 120), 30 * (int) Math.ceil((peak - 2) / 30));
        if (limit != ceiling) {
            ceiling = limit;
            scale = "0–" + limit + " · 15 s";
        }
    }

    private float ordinate(int sample) {
        return 53 - 24 * Math.min(1f, history.sample(sample) / ceiling);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.save();
        canvas.scale(density, density);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xC010171E);
        canvas.drawRoundRect(0, 0, 144, 60, 7, 7, paint);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(17);
        canvas.drawText(number, 9, 20, paint);
        float label = 13 + paint.measureText(number);
        paint.setTextSize(10);
        paint.setColor(0xFF7AEAD2);
        canvas.drawText("FPS", label, 20, paint);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setColor(0xFFCCD4DD);
        String caption = renderScale == null ? scale : renderScale;
        canvas.drawText(caption, 135 - paint.measureText(caption), 19, paint);
        paint.setStrokeWidth(0.6f);
        paint.setColor(0x40FFFFFF);
        canvas.drawLine(9, 41, 135, 41, paint);
        canvas.drawLine(9, 53, 135, 53, paint);
        if (capped || renderScale != null) {
            float target = 53 - 24 * (capped ? 60f : 90f) / ceiling;
            paint.setColor(0xCCFFCB64);
            canvas.drawLine(9, target, 135, target, paint);
        }
        int n = history.intervals();
        if (n > 0) {
            curve.rewind();
            float x = 135;
            curve.moveTo(x, ordinate(0));
            for (int i = 0; i < n; i++) {
                x = 135 - 126f * Math.min(1f, (float) history.age(i + 1) / FrameRateHistory.SPAN_NS);
                curve.lineTo(x, ordinate(i));
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(0xFF7AEAD2);
            canvas.drawPath(curve, paint);
            curve.lineTo(x, 53);
            curve.lineTo(135, 53);
            curve.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x337AEAD2);
            canvas.drawPath(curve, paint);
        }
        canvas.restore();
    }
}
