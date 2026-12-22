import dev.isxander.sdl.*;
import dev.isxander.sdl.ffm.SdlFfmLoader;
import java.util.Arrays;

// Run with -ea and the Linux build of the bridge and SDL3 (no physical pad required).
public class ControllerProbe {
    public static void main(String[] args) {
        var sdl = new SdlFfmLoader().create();
        var g = sdl.gamepad();
        var j = sdl.joystick();
        var p = sdl.properties();
        if (!sdl.init().SDL_Init(25088)) throw new AssertionError(sdl.error().SDL_GetError());
        System.out.println("SDL " + sdl.version().SDL_GetVersion());
        var props = p.SDL_CreateProperties();
        assert p.SDL_GetNumProperties(props) == 0;
        assert p.SDL_SetBooleanProperty(props, "test", true);
        assert p.SDL_GetNumProperties(props) == 1;
        p.SDL_DestroyProperties(props);
        var desc = new SdlVirtualJoystickDesc(1, 0x057e, 0x2009, 6, 15, 0, 1,
                0x7fff, 0x3f, "Virtual Pro Controller", null, null, null,
                null, null, null, null, null, null, null, null);
        var id = j.SDL_AttachVirtualJoystick(desc);
        assert id.value() != 0 : sdl.error().SDL_GetError();
        assert Arrays.asList(g.SDL_GetGamepads()).contains(id);
        var pad = g.SDL_OpenGamepad(id);
        var joystick = g.SDL_GetGamepadJoystick(pad);
        System.out.println(g.SDL_GetGamepadName(pad));
        assert g.SDL_GetGamepadVendor(pad) == 0x057e;
        assert g.SDL_GetGamepadProduct(pad) == 0x2009;
        assert !g.SDL_GamepadHasCapSense(pad, 0);
        assert !j.SDL_JoystickHasSensor(joystick, 2);
        for (int b = 0; b < 15; b++) {
            for (boolean down : new boolean[]{true, false}) {
                assert j.SDL_SetJoystickVirtualButton(joystick, b, down);
                g.SDL_UpdateGamepads();
                assert g.SDL_GetGamepadButton(pad, b) == down : "button " + b;
            }
        }
        for (int a = 0; a < 6; a++) {
            for (short value : new short[]{32767, -32768}) {
                assert j.SDL_SetJoystickVirtualAxis(joystick, a, value);
                g.SDL_UpdateGamepads();
                int actual = g.SDL_GetGamepadAxis(pad, a);
                assert actual == (a >= 4 && value < 0 ? 0 : value) : "axis " + a + " " + actual;
            }
        }
        g.SDL_CloseGamepad(pad);
        assert j.SDL_DetachVirtualJoystick(id);
        assert !Arrays.asList(g.SDL_GetGamepads()).contains(id);
        sdl.init().SDL_Quit();
        System.out.println("PASS attach, 15 buttons, 6 axes, detach");
    }
}
