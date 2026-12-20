package net.kdt.pojavlaunch.gamepad;

import static android.view.KeyEvent.*;

import android.content.Context;
import android.os.Build;
import android.view.InputDevice;
import android.view.MotionEvent;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Objects;

import fr.spse.gamepad_remapper.Remapper;
import fr.spse.gamepad_remapper.RemapperView;

/** One calibration per Android descriptor, shared by the launcher, the tester and the game. */
public final class ButtonCalibration {
    private String stored;
    private JsonObject keys;
    private boolean nintendo;

    public static RemapperView.Builder builder() {
        return new RemapperView.Builder(null)
                .remapA(true).remapB(true).remapX(true).remapY(true)
                .remapLeftJoystick(true).remapRightJoystick(true)
                .remapLeftJoystickButton(true).remapRightJoystickButton(true)
                .remapStart(true).remapSelect(true)
                .remapLeftShoulder(true).remapRightShoulder(true)
                .remapLeftTrigger(true).remapRightTrigger(true).remapDpad(true);
    }

    public void read(Context context, InputDevice device) {
        String data = device == null ? null : context.getSharedPreferences(
                Remapper.SHARED_PREFERENCE_KEY, Context.MODE_PRIVATE).getString(device.getDescriptor(), null);
        nintendo = device != null && Build.VERSION.SDK_INT >= 29
                && device.getVendorId() == 0x057e && device.getProductId() == 0x2009;
        if (Objects.equals(stored, data)) return;
        stored = data;
        keys = null;
        if (data == null) return;
        try {
            // Remapper 2.0.3 stores raw keyCode -> calibrated target in keyMap.
            // Its event callback alone cannot distinguish skipped buttons from explicit identity bindings.
            keys = JsonParser.parseString(data).getAsJsonObject().getAsJsonObject("keyMap");
        } catch (RuntimeException invalid) {
            // Never modify a corrupt or unrecognized calibration.
        }
    }

    boolean hasKeys() {
        return keys != null && keys.size() > 0;
    }

    int target(int raw) {
        if (keys == null) return KEYCODE_UNKNOWN;
        JsonElement entry = keys.get(Integer.toString(raw));
        if (entry == null) return KEYCODE_UNKNOWN;
        try {
            int code = entry.getAsInt();
            switch (code) {
                case MotionEvent.AXIS_LTRIGGER: return KEYCODE_BUTTON_L2;
                case MotionEvent.AXIS_RTRIGGER: return KEYCODE_BUTTON_R2;
                case MotionEvent.AXIS_HAT_X:
                    if (raw == KEYCODE_DPAD_LEFT || raw == KEYCODE_DPAD_RIGHT) return raw;
                    return KEYCODE_DPAD_RIGHT;
                case MotionEvent.AXIS_HAT_Y:
                    if (raw == KEYCODE_DPAD_UP || raw == KEYCODE_DPAD_DOWN) return raw;
                    return KEYCODE_DPAD_DOWN;
                default: return isGamepadButton(code) ? code : KEYCODE_UNKNOWN;
            }
        } catch (RuntimeException invalid) {
            return KEYCODE_UNKNOWN;
        }
    }

    public int sdlKey(int raw) {
        int button = target(raw);
        if (button == KEYCODE_UNKNOWN) return raw;
        // The calibration wizard asks for printed letters. SDL's Android driver takes positions.
        // On a Switch Pro, A is east and X is north. Convert only explicitly calibrated keys.
        if (nintendo) {
            switch (button) {
                case KEYCODE_BUTTON_A: return KEYCODE_BUTTON_B;
                case KEYCODE_BUTTON_B: return KEYCODE_BUTTON_A;
                case KEYCODE_BUTTON_X: return KEYCODE_BUTTON_Y;
                case KEYCODE_BUTTON_Y: return KEYCODE_BUTTON_X;
            }
        }
        return button;
    }
}
