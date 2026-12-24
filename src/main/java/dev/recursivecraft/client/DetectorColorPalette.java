package dev.recursivecraft.client;

import net.minecraft.ChatFormatting;

/** Vanilla-compatible outline colors; entity glow uses the matching team color. */
final class DetectorColorPalette {
    static final int[] COLORS = {
            0xFFAA00, 0xFFFF55, 0x55FF55, 0x00AA00,
            0x55FFFF, 0x00AAAA, 0x5555FF, 0x0000AA,
            0xFF55FF, 0xAA00AA, 0xFF5555, 0xAA0000,
            0xFFFFFF, 0xAAAAAA, 0x555555, 0x000000
    };
    private static final ChatFormatting[] FORMATS = {
            ChatFormatting.GOLD, ChatFormatting.YELLOW,
            ChatFormatting.GREEN, ChatFormatting.DARK_GREEN,
            ChatFormatting.AQUA, ChatFormatting.DARK_AQUA,
            ChatFormatting.BLUE, ChatFormatting.DARK_BLUE,
            ChatFormatting.LIGHT_PURPLE, ChatFormatting.DARK_PURPLE,
            ChatFormatting.RED, ChatFormatting.DARK_RED,
            ChatFormatting.WHITE, ChatFormatting.GRAY,
            ChatFormatting.DARK_GRAY, ChatFormatting.BLACK
    };

    private DetectorColorPalette() { }

    static int next(int color) {
        int nearest = nearestIndex(color);
        return COLORS[(nearest + 1) % COLORS.length];
    }

    static ChatFormatting format(int color) {
        return FORMATS[nearestIndex(color)];
    }

    static int index(int color) { return nearestIndex(color); }

    private static int nearestIndex(int color) {
        int red = color >> 16 & 0xFF;
        int green = color >> 8 & 0xFF;
        int blue = color & 0xFF;
        long best = Long.MAX_VALUE;
        int result = 0;
        for (int index = 0; index < COLORS.length; index++) {
            int candidate = COLORS[index];
            int dr = red - (candidate >> 16 & 0xFF);
            int dg = green - (candidate >> 8 & 0xFF);
            int db = blue - (candidate & 0xFF);
            long distance = (long) dr * dr + (long) dg * dg + (long) db * db;
            if (distance < best) {
                best = distance;
                result = index;
            }
        }
        return result;
    }
}
