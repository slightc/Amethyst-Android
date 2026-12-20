package org.angelauramc.preview;

/** Scope the pose override to the synchronous inventory model draw, never world rendering. */
public final class InventoryPreview {
    private static final ThreadLocal<Boolean> DRAWING = new ThreadLocal<>();

    private InventoryPreview() {}

    // null outside a preview, false until the player renderer observes a glide.
    public static boolean showFlight(boolean gliding) {
        if (!gliding || DRAWING.get() == null) return gliding;
        DRAWING.set(Boolean.TRUE);
        return false;
    }

    public static boolean glidingPreview() {
        return DRAWING.get() == Boolean.TRUE;
    }

    public static Runnable wrap(Runnable draw) {
        return () -> {
            Boolean outer = DRAWING.get();
            DRAWING.set(Boolean.FALSE);
            try {
                draw.run();
            } finally {
                if (outer == null) DRAWING.remove();
                else DRAWING.set(outer);
            }
        };
    }
}
