package dev.recursivecraft.client;

/** A machine-scale sidebar, sharing rendering and hit coordinates. */
record InferencePanelLayout(double scale, double left, double top) {
    static final int WIDTH = 208, HEIGHT = 308, COLUMNS = 9, ROWS = 8, CELL = 18;
    static final Rect WELL = new Rect(8, 88, 192, 158);
    static final Rect INVENTORY = new Rect(22, 94, COLUMNS * CELL, ROWS * CELL);
    static final Rect SEARCH = new Rect(10, 44, 188, 18);
    static final Rect REFRESH = new Rect(108, 8, 48, 18);
    static final Rect BACK = new Rect(162, 8, 36, 18);

    static InferencePanelLayout beside(int width, int height, int machineLeft, int machineTop, int machineWidth) {
        return beside(width, height, machineLeft, machineTop, machineWidth, 1);
    }
    /** Side gutters choose placement, never scale. A full-width machine may be overlapped. */
    static InferencePanelLayout beside(int width, int height,
            int machineLeft, int machineTop, int machineWidth, double machineScale) {
        double scale = Math.max(.01, Math.min(machineScale,
                Math.min((width - 8.0) / WIDTH, (height - 8.0) / HEIGHT)));
        double panelWidth = WIDTH * scale;
        double leftSpace = machineLeft - 8.0;
        double rightSpace = width - machineLeft - machineWidth - 8.0;
        boolean leftSide = leftSpace >= panelWidth || leftSpace >= rightSpace;
        double left = leftSide ? machineLeft - panelWidth - 4 : machineLeft + machineWidth + 4;
        left = Math.max(4, Math.min(left, width - panelWidth - 4));
        double top = Math.max(4, Math.min(machineTop, height - HEIGHT * scale - 4));
        return new InferencePanelLayout(scale, left, top);
    }
    double x(double screenX) { return (screenX - left) / scale; }
    double y(double screenY) { return (screenY - top) / scale; }
    boolean contains(double screenX, double screenY) { return new Rect(0, 0, WIDTH, HEIGHT).contains(x(screenX), y(screenY)); }
    static Rect tab(int index) { return new Rect(10 + index * 64, 68, 60, 18); }
    static int inventoryCell(int rowOffset, double x, double y) {
        return cell(INVENTORY, CELL, CELL, COLUMNS, rowOffset, x, y);
    }
    static Rect inventoryCellRect(int localIndex) {
        return new Rect(INVENTORY.x() + localIndex % COLUMNS * CELL,
                INVENTORY.y() + localIndex / COLUMNS * CELL, CELL, CELL);
    }
    static int maxScroll(int itemCount) {
        return Math.max(0, (itemCount + COLUMNS - 1) / COLUMNS - ROWS);
    }
    static int visibleCells(int itemCount, int rowOffset) {
        return Math.clamp(itemCount - rowOffset * COLUMNS, 0, COLUMNS * ROWS);
    }
    static Rect inventoryFrame(int visibleCount) {
        if (visibleCount <= 0) return new Rect(INVENTORY.x() - 1, INVENTORY.y() - 1, 0, 0);
        int columns = Math.min(COLUMNS, visibleCount);
        int rows = Math.min(ROWS, (visibleCount + COLUMNS - 1) / COLUMNS);
        return new Rect(INVENTORY.x() - 1, INVENTORY.y() - 1, columns * CELL + 2, rows * CELL + 2);
    }
    static int cell(Rect area, int step, int size, int columns, int rowOffset, double x, double y) {
        if (!area.contains(x, y)) return -1;
        int dx = (int) (x - area.x), dy = (int) (y - area.y);
        if (dx % step >= size || dy % step >= size) return -1;
        return (dy / step + rowOffset) * columns + dx / step;
    }
    record Rect(int x, int y, int width, int height) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + width && my >= y && my < y + height; }
    }
}
