// Adapted from burningtnt/Terracotta 050b551, AGPL-3.0-or-later.
// Keep the original native method table, but do not create an Android TUN.
package net.burningtnt.terracotta;

import android.content.Context;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;

/**
 * Process-wide JNI entry points for the ARM64 userspace build.
 * Calls are serialized by QuickRoom's game-process worker.
 */
public final class TerracottaAndroidAPI {
    private TerracottaAndroidAPI() {}

    static {
        System.setProperty("net.burningtnt.terracotta.native_location",
                TerracottaAndroidAPI.class.getName().replace('.', '/'));
        System.loadLibrary("terracotta");
    }

    public static void initialize(Context context) throws IOException {
        File root = new File(context.getFilesDir(), "net.burningtnt.terracotta");
        File base = new File(root, "rs");
        if (!base.mkdirs() && !base.isDirectory()) throw new IOException("Cannot create room directory");
        // Native Rust owns the descriptor after start0. Do not persist room credentials in a log.
        int fd;
        try (ParcelFileDescriptor log = ParcelFileDescriptor.open(new File("/dev/null"),
                ParcelFileDescriptor.MODE_WRITE_ONLY)) {
            fd = log.detachFd();
        }
        int code = start0(base.getAbsolutePath(), fd);
        if (code != 0) throw new IOException("Cannot start Terracotta Android, code " + code);
    }

    public static String getState() { return getState0(); }

    public static void setWaiting() { setWaiting0(); }

    public static void setScanning(String player) { setScanning0(null, player, null); }

    public static boolean setGuesting(String room, String player) {
        // Only Scaffolding (type 3) uses the U/ invitation format.
        return verifyRoomCode0(room) == 3 && setGuesting0(room, player, null);
    }

    // All ten signatures are required by JNI_OnLoad, including the unused log/debug hooks.
    private static native int start0(String baseDir, int loggingFD);
    private static native String getState0();
    private static native void setWaiting0();
    private static native void setScanning0(String room, String player, String extraNodes);
    private static native boolean setGuesting0(String room, String player, String extraNodes);
    private static native int verifyRoomCode0(String room);
    private static native String getMetadata0();
    private static native long prepareExportLogs0();
    private static native void finishExportLogs0(long pointer);
    private static native void panic0();
}
