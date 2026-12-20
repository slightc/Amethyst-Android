package net.kdt.pojavlaunch.gamepad;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.res.Configuration;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Bundle;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import android.text.TextUtils;

import net.kdt.pojavlaunch.BaseActivity;
import net.kdt.pojavlaunch.BuildConfig;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.utils.LauncherEnvironment;
import net.kdt.pojavlaunch.utils.SwitchProMapping;

import org.libsdl.app.SDL;
import org.libsdl.app.SDLControllerManager;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class GamepadTestActivity extends BaseActivity implements InputManager.InputDeviceListener {
    private static boolean jniReady;
    private InputManager manager;
    private GamepadView diagram;
    private TextView device, rawKey, rawValue, rawAxes, mappedKey, mappedValue, mappedAxes, note, history;
    private final ButtonCalibration calibration = new ButtonCalibration();
    private TextView calibrationStatus;
    private View calibrate;
    private SdlGamepad pad;
    private int selected = -1;
    private boolean listening;
    private final ArrayDeque<String> entries = new ArrayDeque<>();
    private final Set<String> pressed = new LinkedHashSet<>();
    private MotionEvent pending;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_gamepad_test);
        manager = (InputManager) getSystemService(INPUT_SERVICE);
        device = findViewById(R.id.pad_device);
        diagram = findViewById(R.id.pad_view);
        rawKey = findViewById(R.id.pad_raw_key);
        rawValue = findViewById(R.id.pad_raw_value);
        rawAxes = findViewById(R.id.pad_raw_axes);
        mappedKey = findViewById(R.id.pad_sdl_key);
        mappedValue = findViewById(R.id.pad_sdl_value);
        mappedAxes = findViewById(R.id.pad_sdl_axes);
        note = findViewById(R.id.pad_note);
        history = findViewById(R.id.pad_history);
        calibrationStatus = findViewById(R.id.pad_calibration);
        calibrate = findViewById(R.id.pad_calibrate);
        calibrate.setOnClickListener(v -> startCalibration());
        findViewById(R.id.pad_back).setOnClickListener(v -> finish());
        findViewById(R.id.pad_clear).setOnClickListener(v -> {
            entries.clear();
            history.setText("—");
        });
        findViewById(R.id.pad_copy).setOnClickListener(v -> copy());
        arrange(getResources().getConfiguration());
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        arrange(config);
    }

    private void arrange(Configuration config) {
        boolean wide = config.screenWidthDp >= 640;
        LinearLayout live = findViewById(R.id.pad_live);
        live.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        for (int i = 0; i < live.getChildCount(); i++) {
            live.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(wide ? 0 : -1, -2,
                    wide ? (i == 0 ? 0.42f : 0.58f) : 0));
        }
    }

    @Override protected void onResume() {
        super.onResume();
        listening = true;
        manager.registerInputDeviceListener(this, null);
        select(firstPad());
    }

    @Override protected void onPause() {
        listening = false;
        manager.unregisterInputDeviceListener(this);
        stop();
        super.onPause();
    }

    private static boolean isPad(InputDevice d) {
        return d != null && !d.isVirtual() && (d.supportsSource(InputDevice.SOURCE_GAMEPAD)
                || d.supportsSource(InputDevice.SOURCE_JOYSTICK));
    }

    private InputDevice firstPad() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (isPad(d)) return d;
        }
        return null;
    }

    @Override public void onInputDeviceAdded(int id) {
        if (listening && selected < 0 && isPad(InputDevice.getDevice(id))) select(InputDevice.getDevice(id));
    }

    @Override public void onInputDeviceChanged(int id) {
        if (listening && id == selected) select(InputDevice.getDevice(id));
        else onInputDeviceAdded(id);
    }

    @Override public void onInputDeviceRemoved(int id) {
        if (listening && selected == id) select(firstPad());
    }

    private void stop() {
        diagram.removeCallbacks(drawMotion);
        if (pending != null) pending.recycle();
        pending = null;
        pressed.clear();
        diagram.show(null);
        if (pad != null) {
            SDLControllerManager.endDeviceTest();
            pad.close();
            pad = null;
        }
        if (jniReady) SDL.setContext(null);
    }

    private void startCalibration() {
        InputDevice current = InputDevice.getDevice(selected);
        if (!isPad(current)) return;
        String descriptor = current.getDescriptor();
        ButtonCalibration.builder().setRemapListener(result -> {
            if (result == null || isFinishing() || isDestroyed()) return;
            InputDevice connected = InputDevice.getDevice(selected);
            if (connected == null || !descriptor.equals(connected.getDescriptor())) return;
            result.save(this, descriptor);
            if (listening) select(connected);
        }).build(this);
    }

    private void select(InputDevice d) {
        stop();
        if (!isPad(d)) d = null;
        selected = d == null ? -1 : d.getId();
        for (TextView v : new TextView[]{rawKey, rawValue, rawAxes, mappedKey, mappedValue, mappedAxes})
            v.setText("—");
        note.setText(R.string.pad_help);
        calibrate.setEnabled(d != null);
        calibration.read(this, d);
        calibrationStatus.setText(d == null ? "" : getString(calibration.hasKeys() ? R.string.pad_saved : R.string.pad_unsaved));
        if (d == null) {
            device.setText(R.string.pad_waiting);
            return;
        }
        String id = String.format(Locale.ROOT, "%s  ·  %04X:%04X  ·  #%d",
                d.getName(), d.getVendorId(), d.getProductId(), selected);
        device.setText(id);
        log(id + "  " + calibrationStatus.getText());
        try {
            Map<String, String> env = new HashMap<>();
            LauncherEnvironment.applyOverrides(env);
            String config = env.get(SwitchProMapping.HINT);
            if (config != null && !SwitchProMapping.mapping().equals(config)) note.setText(R.string.pad_custom);
            if (!jniReady) {
                System.loadLibrary("SDL3");
                SDL.setupJNI();
                SDL.initialize();
                jniReady = true;
            }
            SDL.setContext(this);
            SDLControllerManager.selectTestDevice(-1);
            pad = new SdlGamepad();
            pad.start(config == null ? "" : config);
            SDLControllerManager.selectTestDevice(selected);
            pad.open();
            diagram.show(pad);
            mappedAxes.setText(pad.axisText());
        } catch (Exception | LinkageError failure) {
            unavailable(failure);
        }
    }

    private void unavailable(Throwable failure) {
        stop();
        note.setText(getString(R.string.pad_unavailable, failure.toString()));
        log(note.getText().toString());
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        InputDevice d = e.getDevice();
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (!listening || !isPad(d) || (!down && e.getAction() != KeyEvent.ACTION_UP)
                || !(KeyEvent.isGamepadButton(code) || e.isFromSource(InputDevice.SOURCE_GAMEPAD)
                || e.isFromSource(InputDevice.SOURCE_DPAD) || code == KeyEvent.KEYCODE_BACK
                || code == KeyEvent.KEYCODE_MENU)) return super.dispatchKeyEvent(e);
        if (e.getRepeatCount() > 0) return true;
        if (selected != d.getId()) select(d);
        if (pending != null) {
            diagram.removeCallbacks(drawMotion);
            drawMotion.run();
        }
        String action = getString(down ? R.string.pad_down : R.string.pad_up);
        String name = KeyEvent.keyCodeToString(code).replace("KEYCODE_", "");
        String raw = name + " (" + code + ")  scan=" + e.getScanCode();
        int target = calibration.target(code);
        int key = calibration.sdlKey(code);
        String binding = target == KeyEvent.KEYCODE_UNKNOWN ? getString(R.string.pad_default)
                : getString(R.string.pad_target) + " · " + KeyEvent.keyCodeToString(target).replace("KEYCODE_BUTTON_", "");
        if (down) pressed.add(name);
        else pressed.remove(name);
        rawKey.setText(name);
        rawValue.setText(action + "  key=" + code + "\nscan=" + e.getScanCode() + "\n" + binding
                + (pressed.size() > 1 ? "\n" + TextUtils.join(" + ", pressed) : ""));
        String mapped = "—";
        if (pad != null) {
            try {
                int before = pad.active();
                if (down) SDLControllerManager.onNativePadDown(selected, key, e.getScanCode());
                else SDLControllerManager.onNativePadUp(selected, key, e.getScanCode());
                pad.sample();
                mapped = pad.describe(before ^ pad.active());
                mappedKey.setText(mapped);
                mappedValue.setText(action + "\n" + getString(R.string.pad_held) + "  " + pad.describe(pad.active()));
                mappedAxes.setText(pad.axisText());
                diagram.invalidate();
            } catch (RuntimeException | LinkageError failure) {
                unavailable(failure);
            }
        }
        log(action + "  " + raw + "  →  " + binding + "  →  " + mapped);
        return true;
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (!listening || event.getActionMasked() != MotionEvent.ACTION_MOVE
                || !event.isFromSource(InputDevice.SOURCE_JOYSTICK) || !isPad(event.getDevice()))
            return super.dispatchGenericMotionEvent(event);
        if (event.getDeviceId() != selected) select(event.getDevice());
        if (pad != null) {
            try {
                SDLControllerManager.handleJoystickMotionEvent(event);
            } catch (RuntimeException | LinkageError failure) {
                unavailable(failure);
            }
        }
        if (pending != null) pending.recycle();
        else diagram.postOnAnimation(drawMotion);
        pending = MotionEvent.obtainNoHistory(event);
        return true;
    }

    private final Runnable drawMotion = () -> {
        MotionEvent e = pending;
        pending = null;
        if (e == null) return;
        try {
            InputDevice device = e.getDevice();
            if (device == null) return;
            StringBuilder values = new StringBuilder();
            int n = 0;
            for (InputDevice.MotionRange range : device.getMotionRanges()) {
                if ((range.getSource() & InputDevice.SOURCE_CLASS_JOYSTICK) == 0) continue;
                int axis = range.getAxis();
                String name = MotionEvent.axisToString(axis).replace("AXIS_", "");
                if (n++ > 0) values.append(n % 2 == 0 ? "  " : "\n");
                values.append(name).append(String.format(Locale.ROOT, "%+.2f", e.getAxisValue(axis)));
            }
            rawAxes.setText(values);
            if (pad == null) return;
            int before = pad.active();
            pad.sample();
            int changed = before ^ pad.active();
            if (changed != 0) {
                String delta = pad.describe(changed);
                mappedKey.setText(delta);
                mappedValue.setText(getString(R.string.pad_held) + "  " + pad.describe(pad.active()));
                log("AXIS  " + values.toString().replace('\n', ' ') + "  →  " + pad.describe(pad.active()));
            }
            mappedAxes.setText(pad.axisText());
            diagram.invalidate();
        } catch (RuntimeException | LinkageError failure) {
            unavailable(failure);
        } finally {
            e.recycle();
        }
    };

    private void log(String line) {
        if (entries.size() == 40) entries.removeLast();
        entries.addFirst(line);
        history.setText(TextUtils.join("\n", entries));
    }

    private void copy() {
        String report = BuildConfig.VERSION_NAME + " · Android " + Build.VERSION.RELEASE
                + "\n" + device.getText() + "\n" + calibrationStatus.getText() + "\n" + note.getText()
                + (pad == null ? "" : "\n" + pad.mapping)
                + "\nAndroid  " + rawAxes.getText() + "\nSDL  " + mappedAxes.getText()
                + "\n" + history.getText();
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.pad_test), report));
        Toast.makeText(this, R.string.pad_copied, Toast.LENGTH_SHORT).show();
    }
}
