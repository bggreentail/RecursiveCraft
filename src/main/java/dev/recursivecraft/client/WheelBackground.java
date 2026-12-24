package dev.recursivecraft.client;

import java.util.ArrayList;
import java.util.List;

/** Pixel-continuous annular sectors, cached by the screen until its size changes. */
final class WheelBackground {
    record Span(int x, int y, int width, int sector) { }

    static List<Span> create(int radius, int count) {
        if (count <= 0) return List.of();
        int outer = radius + 22, inner = Math.max(1, radius - 21);
        var spans = new ArrayList<Span>();
        for (int y = -outer; y < outer; y++) {
            int start = -outer, previous = -1;
            for (int x = -outer; x <= outer; x++) {
                int sector = -1;
                double px = x + .5, py = y + .5, distance = px * px + py * py;
                if (x < outer && distance >= inner * inner && distance < outer * outer) {
                    double turn = (Math.atan2(py, px) + Math.PI / 2 + Math.PI / count + Math.PI * 2) % (Math.PI * 2);
                    double part = turn / (Math.PI * 2 / count);
                    double edge = Math.min(part - Math.floor(part), 1 - (part - Math.floor(part)));
                    if (count == 1 || edge * Math.PI * 2 / count * Math.sqrt(distance) >= 1)
                        sector = Math.min(count - 1, (int) part);
                }
                if (sector != previous) {
                    if (previous >= 0) spans.add(new Span(start, y, x - start, previous));
                    start = x;
                    previous = sector;
                }
            }
        }
        return List.copyOf(spans);
    }
}
