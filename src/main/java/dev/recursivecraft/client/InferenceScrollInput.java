package dev.recursivecraft.client;

import static dev.recursivecraft.client.InferencePanelLayout.WELL;

/** Sidebar wheel input only changes the visible row; it never performs inventory operations. */
final class InferenceScrollInput {
    private InferenceScrollInput() { }

    static Result route(InferencePanelLayout layout, double screenX, double screenY,
                        double deltaY, boolean dragging, int row, int maxRow) {
        if (!layout.contains(screenX, screenY)) return new Result(false, row);
        int next = Math.clamp(row, 0, maxRow);
        // Keep a drag's resource indices stable until its mouse release.
        if (!dragging && WELL.contains(layout.x(screenX), layout.y(screenY)) && Double.isFinite(deltaY)) {
            next = Math.clamp(next - (int) Math.signum(deltaY), 0, maxRow);
        }
        // Consume the whole overlay, including blank results and the scrollbar, before native slot handlers.
        return new Result(true, next);
    }

    record Result(boolean consumed, int row) { }
}
