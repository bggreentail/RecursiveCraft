package dev.recursivecraft.client;

/** Shared geometry for the binding chooser, including its visible and interactive bounds. */
record MachineMappingLayout(int panelWidth, int visibleRows, boolean splitFooter,
                            int allWidth, int noneWidth, int confirmWidth, int cancelWidth) {
    record Rect(int x, int y, int width, int height) {
        boolean contains(double px, double py) {
            return px >= x && py >= y && px < x + width && py < y + height;
        }
    }

    static MachineMappingLayout fit(int windowWidth, int windowHeight, int count,
                                    int allWidth, int noneWidth, int confirmWidth, int cancelWidth) {
        int width = Math.max(180, Math.min(320, windowWidth - 52));
        boolean split = allWidth + noneWidth + confirmWidth + cancelWidth + 18 > width - 16;
        int footer = split ? 56 : 34;
        int rows = Math.max(1, Math.min(Math.min(8, Math.max(1, count)),
                (windowHeight - 24 - 66 - footer) / 26));
        return new MachineMappingLayout(width, rows, split, allWidth, noneWidth, confirmWidth, cancelWidth);
    }

    int height() { return 66 + visibleRows * 26 + (splitFooter ? 56 : 34); }
    int left(int windowWidth) { return (windowWidth - panelWidth - 28) / 2 + 28; }
    int top(int windowHeight) { return (windowHeight - height()) / 2; }
    Rect panel() { return new Rect(0, 0, panelWidth, height()); }
    Rect helpRail() { return new Rect(-28, 0, 30, 34); }
    Rect help() { return new Rect(-25, 4, 24, 24); }
    Rect context() { return new Rect(8, 34, panelWidth - 16, 24); }
    Rect list() { return new Rect(8, 62, panelWidth - 16, visibleRows * 26 + 4); }
    Rect row(int index) { var r = list(); return new Rect(r.x + 2, r.y + 2 + index * 26, r.width - 10, 24); }
    Rect scrollbar() { var r = list(); return new Rect(r.x + r.width - 7, r.y + 2, 5, r.height - 4); }
    Rect thumb(int count, int scroll) {
        var r = scrollbar();
        int trackHeight = r.height - 2;
        int height = Math.max(8, trackHeight * visibleRows / Math.max(1, count));
        int max = Math.max(1, count - visibleRows);
        return new Rect(r.x + 2, r.y + 1 + (trackHeight - height) * Math.clamp(scroll, 0, max) / max, 2, height);
    }
    Rect all() { return new Rect(8, height() - (splitFooter ? 48 : 26), allWidth, 18); }
    Rect none() { var r = all(); return new Rect(r.x + r.width + 6, r.y, noneWidth, 18); }
    Rect confirm() { return new Rect(panelWidth - 8 - cancelWidth - 6 - confirmWidth, height() - 26, confirmWidth, 18); }
    Rect cancel() { return new Rect(panelWidth - 8 - cancelWidth, height() - 26, cancelWidth, 18); }
}
