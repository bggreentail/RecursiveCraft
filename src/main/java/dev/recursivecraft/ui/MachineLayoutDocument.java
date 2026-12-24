package dev.recursivecraft.ui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Client-only layout drafts. Coordinates are GUI units relative to the captured page origin. */
public final class MachineLayoutDocument {
    public static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    public int schema = 1;
    public String screen = "", version = "", purpose = "layout-draft-for-source-integration";
    public String paintFingerprint = "", coordinateSystem = "GUI units relative to page; preview zoom is separate";
    public double sourcePageWidth, sourcePageHeight;
    public double pageWidth, pageHeight, zoom = 1, offsetX, offsetY;
    public int grid = 1;
    public Map<String, Part> parts = new LinkedHashMap<>();
    public static final class Part {
        public String kind = "", label = "", source = "", parent = "";
        public double baseX, baseY, baseWidth, baseHeight;
        public double dx, dy, scaleX = 1, scaleY = 1, z;
        public boolean hidden, locked;
        public String color = "";
        // Resolved geometry is exported separately from the editable deltas.
        public double finalX, finalY, finalWidth, finalHeight;
    }
    public record Rect(double x, double y, double width, double height) {
        public boolean contains(double px, double py) { return px >= x && py >= y && px < x + width && py < y + height; }
    }
    public static double finite(double value, double fallback) { return Double.isFinite(value) ? value : fallback; }
    public static double scale(double value) { return Math.clamp(finite(value, 1), .1, 8); }
    public double snap(double value) { return Math.rint(value / Math.max(1, grid)) * Math.max(1, grid); }
    public void sanitize() {
        if (schema != 1 || parts == null || parts.size() > 20000) throw new IllegalArgumentException("Unsupported layout schema or size");
        pageWidth = Math.clamp(finite(pageWidth, 0), 0, 4096); pageHeight = Math.clamp(finite(pageHeight, 0), 0, 4096);
        zoom = scale(zoom); offsetX = Math.clamp(finite(offsetX, 0), -8192, 8192); offsetY = Math.clamp(finite(offsetY, 0), -8192, 8192);
        grid = Math.clamp(grid, 1, 32);
        parts.values().removeIf(Objects::isNull);
        for (Part p : parts.values()) {
            p.kind=Objects.requireNonNullElse(p.kind,"");p.label=Objects.requireNonNullElse(p.label,"");p.source=Objects.requireNonNullElse(p.source,"");p.parent=Objects.requireNonNullElse(p.parent,"");
            p.dx = Math.clamp(finite(p.dx, 0), -8192, 8192); p.dy = Math.clamp(finite(p.dy, 0), -8192, 8192);
            p.scaleX = scale(p.scaleX); p.scaleY = scale(p.scaleY); p.z = Math.clamp(finite(p.z, 0), -500, 500);
            p.baseX=finite(p.baseX,0);p.baseY=finite(p.baseY,0);p.baseWidth=Math.max(0,finite(p.baseWidth,0));p.baseHeight=Math.max(0,finite(p.baseHeight,0));
            p.finalX=finite(p.finalX,0);p.finalY=finite(p.finalY,0);p.finalWidth=Math.max(0,finite(p.finalWidth,0));p.finalHeight=Math.max(0,finite(p.finalHeight,0));
            if (p.color == null || !p.color.matches("(?i)[0-9a-f]{8}")) p.color = "";
        }
    }
    public MachineLayoutDocument copy() { return JSON.fromJson(JSON.toJson(this), MachineLayoutDocument.class); }
    public MachineLayoutDocument finalReference() {
        MachineLayoutDocument output=copy();output.purpose="layout-final-reference-for-source-integration";
        double sx=pageWidth/Math.max(1,sourcePageWidth),sy=pageHeight/Math.max(1,sourcePageHeight);
        for(Part p:output.parts.values()){p.finalX*=sx;p.finalY*=sy;p.finalWidth*=sx;p.finalHeight*=sy;}
        return output;
    }
    public static MachineLayoutDocument read(Path path, String expectedScreen) throws IOException {
        if (Files.size(path) > 8_000_000) throw new IOException("Layout file too large");
        MachineLayoutDocument doc = JSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), MachineLayoutDocument.class);
        if (doc == null || !expectedScreen.equals(doc.screen)) throw new IOException("Layout belongs to a different screen");
        try { doc.sanitize(); } catch (RuntimeException e) { throw new IOException("Invalid layout", e); }
        return doc;
    }
    public void write(Path path) throws IOException {
        sanitize(); Files.createDirectories(path.toAbsolutePath().getParent());
        Path temp = Files.createTempFile(path.toAbsolutePath().getParent(), "layout-", ".tmp");
        try {
            Files.writeString(temp, JSON.toJson(this), StandardCharsets.UTF_8);
            try { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }
}
