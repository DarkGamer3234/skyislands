package dev.skyislands;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ColorUtil {

    private static final Map<String, Integer> NAMED = new LinkedHashMap<>();

    static {
        NAMED.put("red", 0xFF3B30);
        NAMED.put("orange", 0xFF9500);
        NAMED.put("yellow", 0xFFD60A);
        NAMED.put("lime", 0xA6E22E);
        NAMED.put("green", 0x34C759);
        NAMED.put("aqua", 0x30D5C8);
        NAMED.put("cyan", 0x32ADE6);
        NAMED.put("blue", 0x0A84FF);
        NAMED.put("purple", 0xAF52DE);
        NAMED.put("magenta", 0xFF2D95);
        NAMED.put("pink", 0xFF8AD8);
        NAMED.put("white", 0xFFFFFF);
    }

    private ColorUtil() {
    }

    public static Set<String> names() {
        return NAMED.keySet();
    }

    /** Parses a colour name or #RRGGBB. Returns null if invalid. */
    public static Integer parse(String input) {
        String s = input.toLowerCase(Locale.ROOT).trim();
        Integer named = NAMED.get(s);
        if (named != null) {
            return named;
        }
        if (s.length() == 7 && s.startsWith("#")) {
            try {
                return Integer.parseInt(s.substring(1), 16);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /** Evenly spread, bright colours (golden-ratio hue stepping). */
    public static int fromIndex(int index) {
        float hue = (float) ((index * 0.61803398875) % 1.0);
        return hsv(hue, 0.75f, 1.0f);
    }

    public static String hex(int rgb) {
        return String.format("#%06X", rgb & 0xFFFFFF);
    }

    private static int hsv(float h, float s, float v) {
        int i = (int) (h * 6);
        float f = h * 6 - i;
        float p = v * (1 - s);
        float q = v * (1 - f * s);
        float t = v * (1 - (1 - f) * s);
        float r;
        float g;
        float b;
        switch (i % 6) {
            case 0 -> { r = v; g = t; b = p; }
            case 1 -> { r = q; g = v; b = p; }
            case 2 -> { r = p; g = v; b = t; }
            case 3 -> { r = p; g = q; b = v; }
            case 4 -> { r = t; g = p; b = v; }
            default -> { r = v; g = p; b = q; }
        }
        return ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
    }
}
