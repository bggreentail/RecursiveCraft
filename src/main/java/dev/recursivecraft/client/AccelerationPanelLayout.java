package dev.recursivecraft.client;

/** Joined right extension: the only overlap with the terminal is its two border pixels. */
public record AccelerationPanelLayout(int x, int y, int width, int height, double scale) {
    public static final int WIDTH = 176;
    public static final int HEIGHT = 160;
    public static final int SEAM = 2;
    public static final int PAD = 8;
    public static final int CONTENT_WIDTH = WIDTH - PAD * 2;
    public static final int RETURN_X = WIDTH - 18 - 1, RETURN_Y = -6;
    public static final int TRACK_X = PAD, TRACK_Y = 100, TRACK_WIDTH = CONTENT_WIDTH;
    public static final int REGION_Y = 130, REGION_HEIGHT = 18;
    public static final int REGION_WIDTH = (CONTENT_WIDTH - 6) / 2;

    public static int reserve(int viewportWidth, int nativeWidth, int nativeHeight, int leftOverhang) {
        return reserve(viewportWidth, nativeWidth, nativeHeight, leftOverhang, WIDTH, HEIGHT);
    }

    public static int reserve(int viewportWidth, int nativeWidth, int nativeHeight, int leftOverhang, int panelWidth, int panelHeight) {
        int available = Math.max(1, viewportWidth - nativeWidth - leftOverhang - 8 + SEAM);
        double scale = Math.min(1, Math.min(available / (double) panelWidth, nativeHeight / (double) panelHeight));
        return Math.max(0, (int) Math.floor(panelWidth * scale) - SEAM);
    }

    public static AccelerationPanelLayout of(int nativeLeft, int nativeTop, int nativeWidth, int nativeHeight,
                                             int viewportWidth) {
        return of(nativeLeft, nativeTop, nativeWidth, nativeHeight, viewportWidth, WIDTH, HEIGHT);
    }

    public static AccelerationPanelLayout of(int nativeLeft, int nativeTop, int nativeWidth, int nativeHeight,
                                             int viewportWidth, int panelWidth, int panelHeight) {
        int x = nativeLeft + nativeWidth - SEAM;
        double scale = Math.min(1, Math.min(Math.max(1, viewportWidth - x - 4) / (double) panelWidth,
                nativeHeight / (double) panelHeight));
        return new AccelerationPanelLayout(x, nativeTop, (int) Math.floor(panelWidth * scale),
                (int) Math.floor(panelHeight * scale), scale);
    }
}
