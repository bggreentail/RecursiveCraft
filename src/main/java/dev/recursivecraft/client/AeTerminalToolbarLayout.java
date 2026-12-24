package dev.recursivecraft.client;

/** Screen-space geometry shared by overflow buttons and their stepped native-style silhouette. */
public record AeTerminalToolbarLayout(int x, int y, int width, int height,
                                      int columnPitch, int rows, int firstButtonX, int firstButtonY,
                                      int nativeHeight, int overflowCount) {
    public static final int ROW_PITCH = 22;
    // IconButton has a 16x16 hit box, but its native background extends to 18x20.
    public static final int BUTTON_BACKGROUND_HEIGHT = 20;
    public static final int BOTTOM_MARGIN = 6;

    public static AeTerminalToolbarLayout of(int nativeX, int nativeY, int nativeWidth, int nativeHeight,
                                             int firstButtonX, int firstButtonY,
                                             int screenHeight, int overflowCount) {
        int rows = Math.max(1, 1 + Math.floorDiv(
                screenHeight - BOTTOM_MARGIN - firstButtonY - BUTTON_BACKGROUND_HEIGHT, ROW_PITCH));
        int columns = (overflowCount + rows - 1) / rows;
        int bottom = nativeY + nativeHeight;
        if (overflowCount > 0) {
            bottom = Math.max(bottom, firstButtonY + (Math.min(rows, overflowCount) - 1) * ROW_PITCH
                    + BUTTON_BACKGROUND_HEIGHT + BOTTOM_MARGIN);
        }
        return new AeTerminalToolbarLayout(nativeX - columns * nativeWidth, nativeY,
                nativeWidth * (columns + 1), bottom - nativeY,
                nativeWidth, rows, firstButtonX, firstButtonY, nativeHeight, overflowCount);
    }

    /** Columns are numbered from right to left. The root strip belongs to AE2. */
    public int columns() { return width / columnPitch; }
    public int columnX(int column) { return x + width - (column+1)*columnPitch; }
    public int columnHeight(int column) {
        // The inner strip must connect every occupied row to the terminal.
        if (column == 0) return height;
        int last = Math.min(overflowCount, column * rows) - 1;
        return buttonY(last) - y + BUTTON_BACKGROUND_HEIGHT + BOTTOM_MARGIN;
    }

    public int buttonX(int index) {
        return firstButtonX - (index / rows + 1) * columnPitch;
    }

    public int buttonY(int index) {
        return firstButtonY + index % rows * ROW_PITCH;
    }
}
