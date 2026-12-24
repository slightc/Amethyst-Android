package net.kdt.pojavlaunch.multiplayer;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RoomCode {
    private static final Pattern CODE =
            Pattern.compile("(?:U/)?([A-Z0-9]{4}(?:-?[A-Z0-9]{4}){3})(?![A-Z0-9])");

    // Supports pasted invitation messages. The native parser verifies the checksum.
    static String extract(String input) {
        Matcher m = CODE.matcher(input.toUpperCase(Locale.ROOT));
        if (!m.find()) return null;
        String key = m.group(1).replace("-", "").replace('O', '0').replace('I', '1');
        return "U/" + key.substring(0, 4) + "-" + key.substring(4, 8) + "-"
                + key.substring(8, 12) + "-" + key.substring(12);
    }
}
