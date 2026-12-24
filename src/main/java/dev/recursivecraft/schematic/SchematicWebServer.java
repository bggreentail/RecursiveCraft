package dev.recursivecraft.schematic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Tiny embedded HTTP panel exposing schematics, AE gap comparison and BG2 template export. */
public final class SchematicWebServer {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final MinecraftServer server;
    private final Path schematicsDir;
    private final GlobalPos anchor;
    private final UUID owner;
    private HttpServer http;

    public SchematicWebServer(MinecraftServer server, Path schematicsDir, GlobalPos anchor, UUID owner) {
        this.server = server;
        this.schematicsDir = schematicsDir;
        this.anchor = anchor;
        this.owner = owner;
    }

    public void start(int port) throws IOException {
        http = HttpServer.create(new InetSocketAddress(port), 0);
        http.createContext("/", this::handleIndex);
        http.createContext("/api/blueprints", this::handleBlueprints);
        http.createContext("/api/blueprint", this::handleBlueprint);
        http.createContext("/api/gap", this::handleGap);
        http.createContext("/api/template", this::handleTemplate);
        http.createContext("/api/restock", this::handleRestock);
        http.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        http.start();
    }

    public void stop() {
        if (http != null) {
            http.stop(0);
            http = null;
        }
    }

    public int port() {
        return http == null ? -1 : http.getAddress().getPort();
    }

    private void handleIndex(HttpExchange exchange) throws IOException {
        respond(exchange, 200, "text/html; charset=utf-8", INDEX_HTML.getBytes(StandardCharsets.UTF_8));
    }

    private void handleBlueprints(HttpExchange exchange) throws IOException {
        List<String> names = onServer(() -> {
            try (var stream = Files.list(schematicsDir)) {
                return stream.map(Path::getFileName).map(Path::toString)
                        .filter(name -> name.endsWith(".schem") || name.endsWith(".schematic"))
                        .sorted().toList();
            } catch (IOException ignored) {
                return List.of();
            }
        });
        respondJson(exchange, 200, names);
    }

    private void handleBlueprint(HttpExchange exchange) throws IOException {
        String name = query(exchange, "name");
        if (name == null) {
            respondJson(exchange, 400, Map.of("error", "missing name"));
            return;
        }
        Object payload = onServer(() -> {
            Schematic schematic = parse(name);
            if (schematic == null) return Map.of("error", "not found or unreadable");
            return Map.of(
                    "name", name,
                    "width", schematic.width(),
                    "height", schematic.height(),
                    "length", schematic.length(),
                    "materials", SchematicService.gap(schematic, null));
        });
        respondJson(exchange, 200, payload);
    }

    private void handleGap(HttpExchange exchange) throws IOException {
        String name = query(exchange, "name");
        if (name == null) {
            respondJson(exchange, 400, Map.of("error", "missing name"));
            return;
        }
        Object payload = onServer(() -> {
            Schematic schematic = parse(name);
            if (schematic == null) return Map.of("error", "not found or unreadable");
            var network = AeNetworkLink.resolve(server, anchor).orElse(null);
            return SchematicService.gap(schematic, network == null ? null : network.grid());
        });
        respondJson(exchange, 200, payload);
    }

    private void handleTemplate(HttpExchange exchange) throws IOException {
        String name = query(exchange, "name");
        if (name == null) {
            respondJson(exchange, 400, Map.of("error", "missing name"));
            return;
        }
        Object payload = onServer(() -> {
            Schematic schematic = parse(name);
            if (schematic == null) return Map.of("error", "not found or unreadable");
            String json = BuildingGadgetsTemplate.toJson(schematic, baseName(name));
            if (json == null) return Map.of("error", "buildinggadgets2 not loaded");
            return Map.of("name", baseName(name), "template", json);
        });
        respondJson(exchange, 200, payload);
    }

    private void handleRestock(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            respondJson(exchange, 405, Map.of("error", "POST required"));
            return;
        }
        String name = query(exchange, "name");
        Object payload = onServer(() -> {
            Schematic schematic = parse(name == null ? "" : name);
            if (schematic == null) return Map.of("error", "not found or unreadable");
            ServerPlayer player = server.getPlayerList().getPlayer(owner);
            if (player == null) return Map.of("error", "owner offline");
            var network = AeNetworkLink.resolve(server, anchor).orElse(null);
            if (network == null || !AeNetworkLink.canAccess(player, network.grid())) {
                return Map.of("error", "network offline or no permission");
            }
            int submitted = SchematicService.restock(
                    player, anchor, SchematicService.gap(schematic, network.grid()));
            return Map.of("submitted", submitted);
        });
        respondJson(exchange, 200, payload);
    }

    private Schematic parse(String name) {
        if (name == null || name.isBlank()) return null;
        Path path = schematicsDir.resolve(name).normalize();
        if (!path.startsWith(schematicsDir)) return null;
        if (!Files.isRegularFile(path)) return null;
        try {
            return SchematicReader.read(path, server.registryAccess());
        } catch (IOException ignored) {
            return null;
        }
    }

    private <T> T onServer(java.util.function.Supplier<T> work) {
        if (server.isSameThread()) return work.get();
        CompletableFuture<T> future = new CompletableFuture<>();
        server.execute(() -> {
            try {
                future.complete(work.get());
            } catch (Throwable throwable) {
                future.completeExceptionally(throwable);
            }
        });
        try {
            return future.get(30, TimeUnit.SECONDS);
        } catch (Exception error) {
            throw new RuntimeException(error);
        }
    }

    private static String query(HttpExchange exchange, String key) {
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null) return null;
        for (String part : raw.split("&")) {
            int split = part.indexOf('=');
            if (split < 0) continue;
            String name = java.net.URLDecoder.decode(part.substring(0, split), StandardCharsets.UTF_8);
            if (name.equals(key)) {
                return java.net.URLDecoder.decode(part.substring(split + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private static String baseName(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    private static void respondJson(HttpExchange exchange, int status, Object value) throws IOException {
        respond(exchange, status, "application/json; charset=utf-8",
                GSON.toJson(value).getBytes(StandardCharsets.UTF_8));
    }

    private static void respond(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static final String INDEX_HTML = """
            <!doctype html>
            <html lang="zh-CN">
            <head><meta charset="utf-8"><title>AE 蓝图管理</title></head>
            <body>
            <h1>AE 蓝图管理</h1>
            <ul id="list"></ul>
            <pre id="detail"></pre>
            <script>
            const list = document.getElementById('list');
            const detail = document.getElementById('detail');
            fetch('/api/blueprints').then(r => r.json()).then(names => {
              names.forEach(name => {
                const li = document.createElement('li');
                const a = document.createElement('a');
                a.textContent = name; a.href = '#';
                a.onclick = () => fetch('/api/gap?name=' + encodeURIComponent(name))
                  .then(r => r.json()).then(d => { detail.textContent = JSON.stringify(d, null, 2); });
                li.appendChild(a); list.appendChild(li);
              });
            });
            </script>
            </body>
            </html>
            """;
}
