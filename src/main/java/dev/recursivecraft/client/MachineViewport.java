package dev.recursivecraft.client;

/** One reversible mapping for machine paint, native slots, input and overlay bounds. */
record MachineViewport(double scale, int left, int top, int leftRail, int rightRail, int width, int height) {
    static MachineViewport fit(int windowWidth, int windowHeight, int width, int height, int leftRail, int rightRail) {
        double scale = Math.min(1, Math.min(Math.max(1, windowWidth - 8.0) / (width + leftRail + rightRail),
                Math.max(1, windowHeight - 8.0) / height));
        int left = (int)Math.floor((windowWidth / scale - width - leftRail - rightRail) / 2) + leftRail;
        int top = (int)Math.floor((windowHeight / scale - height) / 2);
        return new MachineViewport(scale, left, top, leftRail, rightRail, width, height);
    }
    double local(double coordinate) { return coordinate / scale; }
}
