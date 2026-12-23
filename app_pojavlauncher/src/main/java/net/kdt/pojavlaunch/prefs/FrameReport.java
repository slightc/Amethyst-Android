package net.kdt.pojavlaunch.prefs;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import net.kdt.pojavlaunch.MinecraftGLSurface;
import net.kdt.pojavlaunch.PojavApplication;
import org.lwjgl.glfw.CallbackBridge;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class FrameReport {
    private static final int EXPORT = 7960;
    private final Activity host;
    private final MinecraftGLSurface surface;
    private final boolean zh;
    private FrameStats pending;
    private String settings;

    FrameReport(Activity host, MinecraftGLSurface surface) {
        this.host = host;
        this.surface = surface;
        zh = "zh".equals(host.getResources().getConfiguration().locale.getLanguage());
    }

    void show() {
        int[] pairs = FrameRateOverlay.nativeSnapshot();
        AlertDialog.Builder dialog = new AlertDialog.Builder(host)
                .setTitle(zh ? "帧时间报告" : "Frame time report")
                .setNegativeButton(android.R.string.cancel, null);
        if (pairs == null || pairs.length == 0) {
            dialog.setMessage(zh ? "进入世界，关闭菜单并移动一段时间后再查看。"
                    : "Enter a world and play with the menus closed before viewing this report.").show();
            return;
        }
        FrameStats stats = new FrameStats(pairs);
        int w = CallbackBridge.windowWidth, h = CallbackBridge.windowHeight;
        float hz = host.getWindowManager().getDefaultDisplay().getRefreshRate();
        String info = String.format(Locale.US, "%d × %d · %.1f Hz\n%s\n\n", w, h, hz,
                zh ? "帧率上限由游戏控制" : "Frame limit controlled by the game");
        dialog.setMessage(info + stats.summary(zh))
                .setNeutralButton(zh ? "重新统计" : "Reset", (d, which) -> surface.updateFrameTiming(true))
                .setPositiveButton(zh ? "导出 CSV" : "Export CSV", (d, which) -> {
                    pending = stats;
                    // Preserve the v7 CSV schema. Zero denotes no launcher limit.
                    settings = "0," + w + "," + h + "," + hz;
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv")
                            .putExtra(Intent.EXTRA_TITLE, "Amethyst-frames-" + System.currentTimeMillis() + ".csv");
                    try {
                        host.startActivityForResult(intent, EXPORT);
                    } catch (ActivityNotFoundException e) {
                        pending = null;
                        notifySaved(false);
                    }
                }).show();
    }

    boolean handleExport(int request, int result, Intent data) {
        if (request != EXPORT) return false;
        FrameStats stats = pending;
        String config = settings;
        pending = null;
        if (result != Activity.RESULT_OK) return true;
        Uri uri = data == null ? null : data.getData();
        if (stats == null || uri == null || !"content".equals(uri.getScheme())) {
            notifySaved(false);
            return true;
        }
        PojavApplication.sExecutorService.execute(() -> {
            try {
                OutputStream stream = host.getContentResolver().openOutputStream(uri, "wt");
                if (stream == null) throw new IOException("No document stream");
                try (Writer writer = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
                    stats.write(writer, config);
                }
                host.runOnUiThread(() -> notifySaved(true));
            } catch (IOException | RuntimeException e) {
                host.runOnUiThread(() -> notifySaved(false));
            }
        });
        return true;
    }

    private void notifySaved(boolean saved) {
        Toast.makeText(host, saved ? (zh ? "已保存帧时间报告" : "Report saved")
                : (zh ? "无法保存报告，请重试" : "Could not save report. Please retry."),
                Toast.LENGTH_SHORT).show();
    }
}
