package dev.recursivecraft.client;

import java.util.List;
import java.util.TreeSet;

/** Geometry shared by the native JEI hook, hit tests and offline checks. */
public final class JeiBookmarkSelectionLayout {
    public static final int PITCH = 18, PADDING = 3;
    public record Area(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
        public boolean contains(double mx, double my) {
            return mx >= x && mx < right() && my >= y && my < bottom();
        }
        public boolean overlaps(Area other) {
            return x < other.right() && right() > other.x && y < other.bottom() && bottom() > other.y;
        }
    }
    public record Box(Area area, int columns, int rows, int cropTop) {
        public int maxScroll(int count) { return Math.max(0, (count + columns - 1) / columns - rows); }
        public Area slot(int index) {
            return new Area(area.x + PADDING + index % columns * PITCH,
                    area.y + PADDING + index / columns * PITCH, PITCH, PITCH);
        }
    }
    private JeiBookmarkSelectionLayout() { }

    public static Box fit(Area available, List<Area> exclusions, int count, int maxColumns) {
        if (count <= 0) return null;
        int left = available.x + 6, top = available.y + 6;
        // Keep JEI's navigation and at least one native bookmark row below the group.
        int bottom = Math.min(available.bottom() - 54, available.y + available.height / 2);
        TreeSet<Integer> xs = new TreeSet<>(List.of(left));
        TreeSet<Integer> ys = new TreeSet<>(List.of(top));
        for (Area blocked : exclusions) {
            if (blocked.overlaps(available)) {
                xs.add(Math.max(left, blocked.right() + 4));
                ys.add(Math.max(top, blocked.bottom() + 4));
            }
        }
        for (int y : ys) for (int x : xs) {
            int columns = Math.min(count, Math.min(maxColumns, (available.right() - 6 - x - 2 * PADDING) / PITCH));
            for (int c = columns; c >= 1; c--) {
                int rows = Math.min((count + c - 1) / c, (bottom - y - 2 * PADDING) / PITCH);
                for (int r = rows; r >= 1; r--) {
                    Area candidate = new Area(x, y, c * PITCH + 2 * PADDING, r * PITCH + 2 * PADDING);
                    if (exclusions.stream().noneMatch(candidate::overlaps))
                        return new Box(candidate, c, r, candidate.bottom() + 4 - available.y);
                }
            }
        }
        // Without a safe JEI area keep native entries visible; never float over the GUI.
        return null;
    }
}
