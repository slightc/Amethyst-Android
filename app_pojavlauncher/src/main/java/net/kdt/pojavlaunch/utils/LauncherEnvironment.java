package net.kdt.pojavlaunch.utils;

import android.os.Build;

import net.kdt.pojavlaunch.Tools;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.Map;

/** Shared by the game and the SDL tester. Never show unrelated environment values in test reports. */
public final class LauncherEnvironment {
    private LauncherEnvironment() {}

    public static void applyOverrides(Map<String, String> env) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) {
            env.put(SwitchProMapping.HINT, SwitchProMapping.mapping());
        }
        File file = new File(Tools.DIR_GAME_HOME, "custom_env.txt");
        if (!file.isFile()) return;
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int split = line.indexOf('=');
                if (split > 0) env.put(line.substring(0, split), line.substring(split + 1));
            }
        }
    }
}
