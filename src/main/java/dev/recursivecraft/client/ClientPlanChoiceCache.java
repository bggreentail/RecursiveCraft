package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.CraftlinePayloads;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.neoforged.fml.loading.FMLPaths;

/** Cross-save cache of validated recipe/ingredient routes selected by the client worker. */
final class ClientPlanChoiceCache {
    private static final int MAGIC = 0x52435043; // RCPC
    private static final int FORMAT = 12; // Revised route scoring and structural fingerprint keys.
    private static final int MAX_ENTRIES = 1_024;
    private static final int MAX_CHOICES = 32_768;
    private static Path file() {return FMLPaths.CONFIGDIR.get().resolve("recursivecraft/tree-choice-cache-v1.bin");}
    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>(64, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
            return size() > MAX_ENTRIES;
        }
    };
    private static boolean loaded;
    private static java.util.concurrent.CompletableFuture<Map<String,Entry>> loading;
    private static boolean writeScheduled;
    private static final java.util.concurrent.ScheduledExecutorService WRITER =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "RecursiveCraft planning cache writer");
                thread.setDaemon(true);
                return thread;
            });

    private ClientPlanChoiceCache() {
    }

    static synchronized void warmup() {
        if(loaded || loading!=null)return;
        Path source=file();
        loading=java.util.concurrent.CompletableFuture.supplyAsync(()->{
            long started=System.nanoTime();var result=read(source);
            RecursiveCraftMod.LOGGER.info("Planning route cache loaded entries={} elapsedMs={}",result.size(),(System.nanoTime()-started)/1_000_000.0);
            return result;
        },WRITER);
    }

    static synchronized Entry get(String key) {
        load();
        return ENTRIES.get(key);
    }

    static synchronized void put(String key, boolean complete,
            List<CraftlinePayloads.PlanningChoice> recipes,
            List<CraftlinePayloads.PlanningChoice> ingredients) {
        if (recipes.size() > MAX_CHOICES || ingredients.size() > MAX_CHOICES) return;
        load();
        Entry previous = ENTRIES.get(key);
        if (previous != null && previous.complete() && !complete) return;
        ENTRIES.put(key, new Entry(complete, recipes, ingredients));
        if (!writeScheduled) {
            writeScheduled = true;
            WRITER.schedule(ClientPlanChoiceCache::persistSnapshot, 1, java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    private static void load() {
        if (loaded) return;
        warmup();
        if(!loading.isDone())return; // Route hints are optional; never block a planner on disk IO.
        Map<String,Entry> disk;
        try {disk=loading.join();}
        catch(java.util.concurrent.CompletionException failed) {
            RecursiveCraftMod.LOGGER.warn("Ignoring unreadable client tree choice cache",failed);disk=Map.of();
        }
        var merged=mergeLoaded(disk,ENTRIES);ENTRIES.clear();ENTRIES.putAll(merged);
        loaded = true;
        loading=null;
    }

    /** New completed routes win; an older completed route still outranks a new incomplete hint. */
    static Map<String,Entry> mergeLoaded(Map<String,Entry> disk,Map<String,Entry> current) {
        var merged=new LinkedHashMap<>(disk);
        current.forEach((key,value)->{
            var previous=merged.remove(key);
            merged.put(key,previous!=null&&previous.complete()&&!value.complete()?previous:value);
        });
        while(merged.size()>MAX_ENTRIES)merged.remove(merged.keySet().iterator().next());
        return merged;
    }

    static Map<String,Entry> read(Path source) {
        if (!Files.isRegularFile(source)) return Map.of();
        var entries=new LinkedHashMap<String,Entry>();
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(source)))) {
            if (input.readInt() != MAGIC) return Map.of();
            int format = input.readInt();
            if (format != FORMAT) return Map.of();
            int count = bounded(input.readInt(), MAX_ENTRIES);
            for (int index = 0; index < count; index++) {
                String key = readString(input);
                boolean complete = input.readBoolean();
                entries.put(key, new Entry(complete, readChoices(input), readChoices(input)));
            }
        } catch (IOException | RuntimeException exception) {
            RecursiveCraftMod.LOGGER.warn("Ignoring unreadable client tree choice cache", exception);
            return Map.of();
        }
        return entries;
    }

    private static void persistSnapshot() {
        Map<String, Entry> snapshot;
        synchronized (ClientPlanChoiceCache.class) {
            load();
            if(!loaded) {WRITER.schedule(ClientPlanChoiceCache::persistSnapshot,1,java.util.concurrent.TimeUnit.SECONDS);return;}
            snapshot = new LinkedHashMap<>(ENTRIES);
            writeScheduled = false;
        }
        write(snapshot);
    }

    private static void write(Map<String, Entry> snapshot) {
        Path FILE=file();
        try {
            Files.createDirectories(FILE.getParent());
            Path temporary = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            try (DataOutputStream output = new DataOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(temporary)))) {
                output.writeInt(MAGIC);
                output.writeInt(FORMAT);
                output.writeInt(snapshot.size());
                for (var entry : snapshot.entrySet()) {
                    writeString(output, entry.getKey());
                    output.writeBoolean(entry.getValue().complete());
                    writeChoices(output, entry.getValue().recipes());
                    writeChoices(output, entry.getValue().ingredients());
                }
            }
            try {
                Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            RecursiveCraftMod.LOGGER.warn("Could not persist client tree choice cache", exception);
        }
    }

    private static void writeChoices(
            DataOutputStream output, List<CraftlinePayloads.PlanningChoice> choices) throws IOException {
        output.writeInt(choices.size());
        for (CraftlinePayloads.PlanningChoice choice : choices) {
            writeString(output, choice.key());
            writeString(output, choice.value());
        }
    }

    private static List<CraftlinePayloads.PlanningChoice> readChoices(DataInputStream input) throws IOException {
        int count = bounded(input.readInt(), MAX_CHOICES);
        List<CraftlinePayloads.PlanningChoice> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            result.add(new CraftlinePayloads.PlanningChoice(readString(input), readString(input)));
        }
        return List.copyOf(result);
    }

    private static void writeString(DataOutputStream output, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        output.writeInt(bytes.length);
        output.write(bytes);
    }

    private static String readString(DataInputStream input) throws IOException {
        int length = bounded(input.readInt(), 1_048_576);
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) throw new EOFException();
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static int bounded(int value, int maximum) throws IOException {
        if (value < 0 || value > maximum) throw new IOException("Invalid choice cache length " + value);
        return value;
    }

    record Entry(
            boolean complete,
            List<CraftlinePayloads.PlanningChoice> recipes,
            List<CraftlinePayloads.PlanningChoice> ingredients) {
        Entry {
            recipes = List.copyOf(recipes);
            ingredients = List.copyOf(ingredients);
        }
    }
}
