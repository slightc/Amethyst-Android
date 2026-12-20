package net.kdt.pojavlaunch.utils;

/** Android 10+ Bluetooth layout, scoped to Nintendo 057e:2009 with digital triggers. */
public final class SwitchProMapping {
    public static final String HINT = "SDL_GAMECONTROLLERCONFIG";

    private SwitchProMapping() {}

    public static String mapping() {
        // SDL mapping tokens a/b/x/y are positions SOUTH/EAST/WEST/NORTH.
        // Controlify applies Nintendo glyphs to those positions itself.
        return "050000007e05000009200000ffff0f00,Nintendo Switch Pro Controller,a:b0,b:b1,x:b2,y:b3,"
                + "back:b4,guide:b5,start:b6,leftstick:b7,rightstick:b8,"
                + "leftshoulder:b9,rightshoulder:b10,lefttrigger:b15,righttrigger:b16,"
                + "dpup:b11,dpdown:b12,dpleft:b13,dpright:b14,leftx:a0,lefty:a1,rightx:a2,righty:a3,"
                + "type:switchpro,platform:Android,";
    }
}
