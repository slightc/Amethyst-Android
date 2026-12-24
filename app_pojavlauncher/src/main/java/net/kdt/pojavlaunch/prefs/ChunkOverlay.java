package net.kdt.pojavlaunch.prefs;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;
import net.kdt.pojavlaunch.Tools;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.List;
import java.util.Locale;

/** A separate, non-interactive HUD. The Android and game VMs share one small mapped page. */
public final class ChunkOverlay extends TextView implements Runnable {
    private static WeakReference<FrameLayout> host = new WeakReference<>(null);
    private static ByteBuffer page;
    private final boolean zh = "zh".equals(Locale.getDefault().getLanguage());
    private int sequence, stale;

    public static void configure(List<String> args) throws IOException {
        File file = new File(Tools.DIR_CACHE, "chunk-hud.bin");
        final ByteBuffer data;
        try (RandomAccessFile channel = new RandomAccessFile(file, "rw")) {
            data = channel.getChannel().map(FileChannel.MapMode.READ_WRITE, 0, 24);
            data.putInt(0, 0);
        }
        args.add("-Damethyst.chunks.path=" + file.getAbsolutePath());
        new Handler(Looper.getMainLooper()).post(() -> {
            page = data;
            FrameLayout parent = host.get();
            if (parent != null) new ChunkOverlay(parent);
        });
    }

    static void attach(FrameLayout parent) {
        host = new WeakReference<>(parent);
        if (page != null) new ChunkOverlay(parent);
    }

    private ChunkOverlay(FrameLayout parent) {
        super(parent.getContext());
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(8 * d);
        setPadding(pad, pad / 2, pad, pad / 2);
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 11);
        setTextColor(Color.WHITE);
        setTypeface(Typeface.MONOSPACE);
        setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xCC101921);
        background.setCornerRadius(7 * d);
        setBackground(background);
        setVisibility(INVISIBLE);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.RIGHT);
        params.topMargin = params.rightMargin = Math.round(10 * d);
        parent.addView(this, params);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(this);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(this);
        super.onDetachedFromWindow();
    }

    private static String number(int n) { return n < 0 ? "–" : Integer.toString(n); }

    @Override public void run() {
        postDelayed(this, 500);
        if (getWindowVisibility() != VISIBLE) return;
        int current = page.getInt(0);
        if (current == 0 || current == sequence) {
            if (++stale >= 6) setVisibility(INVISIBLE);
            return;
        }
        int gen = page.getInt(4), load = page.getInt(8), queue = page.getInt(12), us = page.getInt(16);
        if (current != page.getInt(20) || current != page.getInt(0)) return;
        stale = 0;
        sequence = current;
        if (load < 0 && us < 0) return;
        setText(String.format(Locale.ROOT, zh ? "生成 %3s/s   载入 %3s/s\n队列峰值 %3s   MSPT %s"
                        : "GEN %3s/s   LOAD %3s/s\nQ peak %3s   MSPT %s",
                number(gen), number(load), number(queue),
                us < 0 ? "–" : String.format(Locale.ROOT, "%.1f", us / 1000.0)));
        setTextColor(us > 50000 ? 0xffffbd69 : Color.WHITE);
        setVisibility(VISIBLE);
    }
}
