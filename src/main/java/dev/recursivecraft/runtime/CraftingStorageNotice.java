package dev.recursivecraft.runtime;

import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Bounded numeric diagnostics carried by the existing preview/notice strings. */
public final class CraftingStorageNotice {
    public static final String KEY = "error.recursivecraft.cpu_storage_insufficient";
    private static final String PREFIX = KEY + "|";
    private CraftingStorageNotice() { }

    public static String encode(long required, long available) {
        return PREFIX + Math.max(1, required) + "|" + Math.max(0, available);
    }

    public record Capacity(long required, long available) { }

    public static Capacity decode(String notice) {
        if (notice == null || !notice.startsWith(PREFIX) || notice.length() > 128) return null;
        String[] values = notice.substring(PREFIX.length()).split("\\|", -1);
        if (values.length != 2) return null;
        try {
            long required = Long.parseLong(values[0]), available = Long.parseLong(values[1]);
            return required > 0 && available >= 0 ? new Capacity(required, available) : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public static boolean isStorageError(String notice) {
        return KEY.equals(notice) || notice != null && notice.startsWith(PREFIX);
    }

    public static Component component(String notice) {
        var failure=OrderFailureNotice.decode(notice);
        if(failure!=null) {
            Component cause=failure.cause().startsWith("error.recursivecraft.") || failure.cause().startsWith("order.recursivecraft.")
                    ?Component.translatable(failure.cause()):Component.literal(failure.cause().isBlank()?failure.type():failure.cause());
            return Component.translatable("order.recursivecraft.internal_error.detail",
                    failure.step()<0?"?":Integer.toString(failure.step()+1),cause,failure.type());
        }
        if(notice!=null && notice.startsWith("order.recursivecraft.internal_error|"))
            return Component.translatable("order.recursivecraft.internal_error");
        Capacity capacity = decode(notice);
        if (capacity != null) return Component.translatable(KEY + ".detail",
                formatBytes(capacity.required()), formatBytes(capacity.available()));
        if (isStorageError(notice)) return Component.translatable(KEY);
        if (notice == null || notice.isEmpty()) return Component.empty();
        return notice.contains(".") ? Component.translatable(notice) : Component.literal(notice);
    }

    public static Component suggestion(String notice) {
        return isStorageError(notice)
                ? Component.translatable("gui.recursivecraft.cpu_storage_suggestion") : Component.empty();
    }

    /** Exact bytes stay visible even when the binary unit is rounded for readability. */
    public static String formatBytes(long bytes) {
        bytes = Math.max(0, bytes);
        if (bytes < 1_024) return String.format(Locale.ROOT, "%,d B", bytes);
        String[] units = {"KiB", "MiB", "GiB", "TiB", "PiB", "EiB"};
        double scaled = bytes / 1_024.0;
        int unit = 0;
        while (scaled >= 1_024 && unit < units.length - 1) { scaled /= 1_024; unit++; }
        return String.format(Locale.ROOT, "%,d B (%.2f %s)", bytes, scaled, units[unit]);
    }
}
