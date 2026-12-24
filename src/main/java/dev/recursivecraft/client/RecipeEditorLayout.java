package dev.recursivecraft.client;

/** One geometry for rendering, JEI drops, list scrolling and hit tests. No global GUI scaling. */
public record RecipeEditorLayout(int x, int y, int width, int height) {
    public static RecipeEditorLayout fit(int screenWidth, int screenHeight) {
        int w = Math.min(340, Math.max(250, screenWidth - 36));
        int h = Math.min(188, Math.max(160, screenHeight - 12));
        return new RecipeEditorLayout((screenWidth - w + 28) / 2, (screenHeight - h) / 2, w, h);
    }
    public record Rect(int x, int y, int width, int height) {
        public boolean contains(double mx, double my) { return mx >= x && my >= y && mx < x + width && my < y + height; }
    }
    public int listWidth() { return width <= 280 ? 92 : 120; }
    public int editorX() { return x + listWidth() + 16; }
    public int editorWidth() { return width - listWidth() - 26; }
    public int rows() { return (height - 78) / 18; }
    public Rect row(int index) { return new Rect(x + 8, y + 44 + index * 18, listWidth(), 18); }
    public Rect grid() { return new Rect(editorX(), y + 54, 3 * 18, 3 * 18); }
    public int recipeCenterY() { return grid().y() + grid().height() / 2; }
    public Rect input(int index) { return new Rect(grid().x() + index % 3 * 18, grid().y() + index / 3 * 18, 18, 18); }
    public Rect output() { return new Rect(grid().x() + grid().width() + 34, recipeCenterY() - 18 / 2, 18, 18); }
    public Rect arrow() {
        int gapLeft = grid().x() + grid().width(), gapRight = output().x();
        return new Rect((gapLeft + gapRight - 14) / 2, recipeCenterY() - 10 / 2, 14, 10);
    }
    public int slotAt(double mx, double my) { for (int i = 0; i < 9; i++) if (input(i).contains(mx, my)) return i; return output().contains(mx, my) ? 9 : -1; }
}
