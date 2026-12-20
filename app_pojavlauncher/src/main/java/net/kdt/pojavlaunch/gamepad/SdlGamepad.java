package net.kdt.pojavlaunch.gamepad;

import androidx.annotation.Keep;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;

import net.kdt.pojavlaunch.utils.SwitchProMapping;

import java.util.Locale;

/** Reads SDL's own mapped state. All calls run on the same thread as the Android input callbacks. */
final class SdlGamepad {
    private static final int GAMEPAD = 0x2000;
    private static final int OVERRIDE = 2;

    @Keep
    public interface Api extends Library {
        byte SDL_SetHintWithPriority(String name, String value, int priority);
        byte SDL_InitSubSystem(int flags);
        void SDL_QuitSubSystem(int flags);
        String SDL_GetError();
        Pointer SDL_GetGamepads(IntByReference count);
        Pointer SDL_OpenGamepad(int instance);
        Pointer SDL_GetGamepadMapping(Pointer gamepad);
        void SDL_free(Pointer ptr);
        void SDL_UpdateGamepads();
        byte SDL_GetGamepadButton(Pointer gamepad, int button);
        int SDL_GetGamepadButtonLabel(Pointer gamepad, int button);
        short SDL_GetGamepadAxis(Pointer gamepad, int axis);
        void SDL_FlushEvents(int first, int last);
        void SDL_CloseGamepad(Pointer gamepad);
    }

    private static final String[] LABELS = {"", "A", "B", "X", "Y", "×", "○", "□", "△"};
    private static final String[] NAMES = {"SOUTH", "EAST", "WEST", "NORTH", "BACK", "GUIDE", "START",
            "L3", "R3", "L1", "R1", "D↑", "D↓", "D←", "D→", "MISC1", "RP1", "LP1",
            "RP2", "LP2", "TOUCHPAD", "MISC2", "MISC3", "MISC4", "MISC5", "MISC6"};
    final String[] face = {"↓", "→", "←", "↑"};
    final short[] axes = new short[6];
    int buttons;
    String mapping;
    private final Api api;
    private Pointer pad;
    private boolean initialized;

    SdlGamepad() {
        api = Native.load("SDL3", Api.class);
    }

    void start(String config) {
        // Use the Android input driver exclusively. No USB scans or video subsystem.
        hint("SDL_JOYSTICK_HIDAPI", "0");
        hint("SDL_JOYSTICK_ALLOW_BACKGROUND_EVENTS", "1");
        hint(SwitchProMapping.HINT, config);
        if (api.SDL_InitSubSystem(GAMEPAD) == 0) throw new IllegalStateException(api.SDL_GetError());
        initialized = true;
    }

    private void hint(String name, String value) {
        if (api.SDL_SetHintWithPriority(name, value, OVERRIDE) == 0) throw new IllegalStateException(name);
    }

    void open() {
        api.SDL_UpdateGamepads();
        IntByReference count = new IntByReference();
        Pointer list = api.SDL_GetGamepads(count);
        if (list == null) throw new IllegalStateException(api.SDL_GetError());
        try {
            // SDLControllerManager registers just the selected device, even for identical controllers.
            if (count.getValue() != 1) throw new IllegalStateException("SDL gamepads = " + count.getValue());
            pad = api.SDL_OpenGamepad(list.getInt(0));
        } finally {
            api.SDL_free(list);
        }
        if (pad == null) throw new IllegalStateException(api.SDL_GetError());
        Pointer text = api.SDL_GetGamepadMapping(pad);
        if (text == null) throw new IllegalStateException(api.SDL_GetError());
        try {
            mapping = text.getString(0, "UTF-8");
        } finally {
            api.SDL_free(text);
        }
        for (int i = 0; i < face.length; i++) {
            int label = api.SDL_GetGamepadButtonLabel(pad, i);
            if (label > 0 && label < LABELS.length) face[i] = LABELS[label];
        }
        sample();
    }

    void sample() {
        // Android has already pushed the key or motion into SDL synchronously.
        buttons = 0;
        for (int i = 0; i < NAMES.length; i++) {
            if (api.SDL_GetGamepadButton(pad, i) != 0) buttons |= 1 << i;
        }
        for (int i = 0; i < axes.length; i++) axes[i] = api.SDL_GetGamepadAxis(pad, i);
        api.SDL_FlushEvents(0, 0xffff);
    }

    // Include digital triggers, which SDL converts into axis values.
    int active() {
        return buttons | (axes[4] > 16383 ? 1 << 26 : 0) | (axes[5] > 16383 ? 1 << 27 : 0);
    }

    String describe(int mask) {
        StringBuilder out = new StringBuilder();
        while (mask != 0) {
            int i = Integer.numberOfTrailingZeros(mask);
            mask &= mask - 1;
            if (out.length() > 0) out.append(" + ");
            if (i < 4) out.append(face[i]).append(" · ");
            out.append(i == 26 ? "L2" : i == 27 ? "R2" : NAMES[i]);
        }
        return out.length() == 0 ? "—" : out.toString();
    }

    String axisText() {
        return String.format(Locale.ROOT, "L  %+.2f  %+.2f\nR  %+.2f  %+.2f\nL2 %.2f  R2 %.2f",
                axis(0), axis(1), axis(2), axis(3), axis(4), axis(5));
    }

    float axis(int i) {
        return axes[i] / (axes[i] < 0 ? 32768f : 32767f);
    }

    void close() {
        if (pad != null) api.SDL_CloseGamepad(pad);
        pad = null;
        if (initialized) api.SDL_QuitSubSystem(GAMEPAD);
        initialized = false;
    }
}
