package dev.recursivecraft.client;

import java.util.function.IntConsumer;

/** Track coordinates are in the same content space as AeUi.wellScrollbar. */
final class MachineScrollDrag {
    private IntConsumer target;
    private int start, travel, max, last;
    private double grip;

    boolean press(double x, double y, int railX, int top, int height, int visible,
                  int total, int offset, IntConsumer write) {
        if (total <= visible || x < railX - 1 || x >= railX + 3 || y < top || y >= top + height) return false;
        int thumb = Math.max(8, height * visible / total);
        travel = height - thumb;
        if (travel <= 0) return false;
        start = top;
        max = total - visible;
        last = Math.clamp(offset, 0, max);
        int at = top + travel * last / max;
        target = write;
        if (y >= at && y < at + thumb) {
            grip = y - at;
            // Preserve the original row even if many rows share one pixel.
            grip -= travel * (double)last / max - (at - top);
        } else {
            grip = thumb / 2d;
            move(y);
        }
        return true;
    }
    boolean move(double y) {
        if (target == null) return false;
        int value = Math.clamp(Math.round((y - start - grip) * max / travel), 0, max);
        if (last != value) target.accept(last = value);
        return true;
    }
    boolean cancel() {
        boolean active = target != null;
        target = null;
        return active;
    }
}
