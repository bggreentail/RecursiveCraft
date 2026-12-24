package dev.recursivecraft.client;

/** Fixed target on the left, independently scrollable first-level branches on the right. */
record PlanningBranchBar(int x, int y, int width, int rows, int first, int count) {
    static final int ROOT = -1, NONE = -2, PITCH = 23;

    static PlanningBranchBar layout(int x, int top, int width, int bottom, int count, int scroll) {
        int capacity = Math.clamp((bottom - top - 104) / PITCH, 1, 3);
        int rows = Math.min(capacity, count);
        return new PlanningBranchBar(x, bottom - height(rows), width, rows,
                Math.clamp(scroll, 0, count - rows), count);
    }

    private static int height(int rows) { return rows == 0 ? 0 : 20 + rows * PITCH; }
    int height() { return height(rows); }
    int rootX() { return x + 6; }
    int rootWidth() { return width < 210 ? 24 : Math.min(103, width / 4); }
    int rootY() { return rowY(0) + (rows - 1) * PITCH / 2 - 2; }
    int rowX() { return rootX() + rootWidth() + 22; }
    int rowY(int row) { return y + 17 + row * PITCH; }
    int right() { return x + width - 8; }
    boolean contains(double mx, double my) {
        return mx >= x && mx < x+width && my >= y && my < y+height();
    }
    int hit(double mx, double my) {
        if (!contains(mx, my)) return NONE;
        if (mx >= rootX() && mx < rootX()+rootWidth() && my >= rootY() && my < rootY()+24)
            return ROOT;
        if (mx < rowX() || mx >= right()) return NONE;
        for (int r = 0; r < rows; r++)
            if (my >= rowY(r) && my < rowY(r)+20) return first+r;
        return NONE;
    }
}
