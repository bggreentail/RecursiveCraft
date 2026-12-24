package dev.recursivecraft.runtime;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.planner.RecipeContentHash;
import dev.recursivecraft.planner.RecipeSpec;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/** Only immutable wire rows can be decoded on the cache worker. Registry,
 * recipe and world access, validation and publication stay on the server. */
final class RecipePreloadCache {
    private static final int MAGIC=0x52435031,FORMAT=5,LEGACY=4;
    private static Path file(){return FMLPaths.CONFIGDIR.get().resolve("recursivecraft/recipe-preload-v2.bin");}
    private static Path sourceFile(){
        Path path=file();
        return Files.isRegularFile(path)?path:path.resolveSibling("recipe-preload-v1.bin");
    }
    record Prefetch(Path path,long length,java.nio.file.attribute.FileTime modified,String environment,String fingerprint,Map<String,Entry> rows) {}
    private static CompletableFuture<Prefetch> early;
    // The bytes alone do not authorize a cache hit. All fingerprints below
    // are still computed after the registries and server config are ready.
    static void prefetch() {
        early=CompletableFuture.supplyAsync(()->prefetchFile(sourceFile()),IO);
    }
    static Prefetch prefetchFile(Path path){
        try {
            long n=Files.size(path);if(n<=0||n>512L*1024*1024)return null;
            var modified=Files.getLastModifiedTime(path);
            String seed,files;
            try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))){
                if(in.readInt()!=MAGIC)return null;
                int version=in.readInt();if(version!=FORMAT && version!=LEGACY)return null;
                seed=in.readUTF();files=in.readUTF();
            }
            // At this point no rows are trusted. Only decompress opaque payloads.
            return new Prefetch(path,n,modified,seed,files,read(path,seed,files));
        } catch(IOException unavailable){return null;}
    }
    static void stop(){ early=null; GENERATION.incrementAndGet(); }
    static final class Ahead {
        private final ConcurrentHashMap<Entry,List<RecipeSpec<CraftResource>>> rows=new ConcurrentHashMap<>();
        private volatile boolean closed;
        void start(Loaded loaded,Map<String,Saved> inherited) {
            if(loaded==null || loaded.entries().isEmpty())return;
            IO.execute(()->{
                var local=new Decoder();long bytes=0;
                for(var row:loaded.entries().entrySet()){
                    var e=row.getValue();
                    if(closed || loaded.generation()!=GENERATION.get() || rows.size()>=100000)break;
                    var prior=inherited.get(row.getKey());
                    if(prior!=null && prior.content().equals(e.content()))continue;
                    if((bytes+=e.specs().length)>180L*1024*1024)break;
                    try { rows.put(e,local.decode(e)); }
                    catch(IOException|RuntimeException invalid){ /* foreground fallback */ }
                }
                if(closed)rows.clear();
            });
        }
        List<RecipeSpec<CraftResource>> take(Entry entry){return rows.remove(entry);}
        void close(){closed=true;rows.clear();}
    }
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(task->{var thread=new Thread(task,"RecursiveCraft recipe cache IO");thread.setDaemon(true);return thread;});
    private static final AtomicLong GENERATION=new AtomicLong();
    record Entry(String content,byte[] specs) {}
    record Loaded(long generation,String environment,String fingerprint,Map<String,Entry> entries) {}
    record Saved(String content,List<RecipeSpec<CraftResource>> specs) {
        Saved {specs=List.copyOf(specs);}
    }
    private RecipePreloadCache() {}

    /** Only consume completed IO. Failure is a cold session, never a verified empty disk cache. */
    static Loaded consume(CompletableFuture<Loaded> loading) {
        try { return loading.join(); }
        catch (CompletionException | CancellationException failure) {
            RecursiveCraftMod.LOGGER.warn("Recipe cache preparation failed; reparsing without persistent reuse", failure);
            // Real generations start at one. Generation zero can never pass save's write guard.
            return new Loaded(0, "", "", Map.of());
        }
    }

    static CompletableFuture<Loaded> begin(MinecraftServer server) { return begin(server,null); }
    static CompletableFuture<Loaded> begin(MinecraftServer server,Loaded previous) {
        long generation=GENERATION.incrementAndGet();
        var pending=early;early=null;
        List<String> environment=new ArrayList<>();
        ModList.get().getMods().forEach(mod->environment.add(mod.getModId().equals("recursivecraft")
                ?"recursivecraft:preload-schema-22":mod.getModId()+"@"+mod.getVersion()));
        server.getPackRepository().getSelectedIds().forEach(id->environment.add("pack:"+id));
        long tagStart=System.nanoTime();
        // Stream registry data on the server thread. Building and sorting a giant string for every
        // tag used to dominate the first cache stage in large packs.
        String tags=tagFingerprint(server);
        long tagMs=(System.nanoTime()-tagStart)/1_000_000;
        var roots=fingerprintRoots(FMLPaths.GAMEDIR.get(),server.getWorldPath(LevelResource.ROOT));
        return CompletableFuture.supplyAsync(()-> {
            environment.sort(String::compareTo);
            String seed=RecipeContentHash.hash(String.join("\n",environment)+"\ntags:"+tags);
            long ioStart=System.nanoTime();
            String fingerprint;
            try {fingerprint=recipeFilesFingerprint(seed,roots);}
            catch(Exception failure) {
                RecursiveCraftMod.LOGGER.warn("Recipe cache environment cannot be verified; cold indexing this session",failure);
                fingerprint=UUID.randomUUID().toString();
            }
            Prefetch prefetched=null;
            if(pending!=null && pending.isDone() && !pending.isCompletedExceptionally())prefetched=pending.getNow(null);
            // Same-manager replacement while still indexing: recheck all
            // environment inputs, then reuse the immutable disk image.
            boolean carry=previous!=null && !previous.entries().isEmpty()
                    && seed.equals(previous.environment()) && fingerprint.equals(previous.fingerprint());
            var entries=carry?previous.entries():read(sourceFile(),seed,fingerprint,prefetched);
            RecursiveCraftMod.LOGGER.debug("RC preload disk carry={} generation={}",carry,generation);
            RecursiveCraftMod.LOGGER.info("Recipe preload cache preparation: tagMs={}, filesAndReadMs={}, holders={}",
                    tagMs,(System.nanoTime()-ioStart)/1_000_000,entries.size());
            return new Loaded(generation,seed,fingerprint,entries);
        },IO);
    }

    static List<Path> fingerprintRoots(Path game,Path world) {
        // Runtime/UI configs are often rewritten by unrelated mods during startup. Recipe.CODEC
        // is checked per holder, so keep only inputs that can define recipes without changing
        // their serialized holder. Tags and the loaded mod set are checked separately.
        Path kubejs=game.resolve("kubejs");
        return List.of(kubejs.resolve("server_scripts"),kubejs.resolve("startup_scripts"),
                kubejs.resolve("data"),game.resolve("scripts"),world.resolve("serverconfig"));
    }

    private static String tagFingerprint(MinecraftServer server) {
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            appendTags(BuiltInRegistries.ITEM,digest);
            appendTags(BuiltInRegistries.FLUID,digest);
            appendTags(BuiltInRegistries.BLOCK,digest);
            server.registryAccess().registries()
                    .sorted(Comparator.comparing(entry->entry.key().location().toString()))
                    .forEach(entry->appendTags(entry.value(),digest));
            return HexFormat.of().formatHex(digest.digest());
        } catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static <T> void appendTags(Registry<T> registry,MessageDigest digest) {
        update(digest,registry.key().location().toString());
        registry.getTags().sorted(Comparator.comparing(pair->pair.getFirst().location().toString())).forEach(pair->{
            update(digest,pair.getFirst().location().toString());
            pair.getSecond().stream().map(holder->holder.unwrapKey()
                    .map(key->key.location().toString()).orElse("unbound"))
                    .sorted().forEach(value->update(digest,value));
            digest.update((byte)0);
        });
    }
    private static void update(MessageDigest digest,String value) {
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
        digest.update((byte)(bytes.length>>>24));digest.update((byte)(bytes.length>>>16));
        digest.update((byte)(bytes.length>>>8));digest.update((byte)bytes.length);
        digest.update(bytes);
    }

    static String filesFingerprint(String seed,List<Path> roots) throws Exception {
        return filesFingerprint(seed,roots,(index,file)->configurationFile(file));
    }
    static String recipeFilesFingerprint(String seed,List<Path> roots) throws Exception {
        return filesFingerprint(seed,roots,(index,file)->
                (index==0||index==1||index==3)?scriptFile(file):configurationFile(file));
    }
    private static String filesFingerprint(String seed,List<Path> roots,
            java.util.function.BiPredicate<Integer,Path> include) throws Exception {
        var digest=MessageDigest.getInstance("SHA-256");digest.update(seed.getBytes(StandardCharsets.UTF_8));
        byte[] buffer=new byte[65536];
        for(int index=0;index<roots.size();index++) {
            Path root=roots.get(index);if(!Files.isDirectory(root))continue;
            List<Path> files;
            int rootIndex=index;
            try(var stream=Files.walk(root)) {files=stream.filter(Files::isRegularFile)
                    .filter(file->include.test(rootIndex,file)).sorted().toList();}
            for(Path file:files) {
                digest.update((index+":"+root.relativize(file)+"\n").getBytes(StandardCharsets.UTF_8));
                try(var input=Files.newInputStream(file)){int n;while((n=input.read(buffer))>=0)if(n>0)digest.update(buffer,0,n);}
                digest.update((byte)0);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
    private static boolean configurationFile(Path file) {
        String name=file.getFileName().toString().toLowerCase(Locale.ROOT);
        return List.of(".toml",".json",".json5",".js",".zs",".properties",".yaml",".yml",".cfg",".conf").stream().anyMatch(name::endsWith);
    }
    private static boolean scriptFile(Path file) {
        String name=file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".js")||name.endsWith(".zs");
    }

    static Map<String,Entry> read(Path file,String environment,String fingerprint) {
        return read(file,environment,fingerprint,null);
    }
    static boolean valid(Prefetch early,Path file,String environment,String fingerprint) throws IOException {
        return early!=null && early.path().equals(file) && early.environment().equals(environment)
                && early.fingerprint().equals(fingerprint) && Files.size(file)==early.length()
                && Files.getLastModifiedTime(file).equals(early.modified());
    }
    private static Map<String,Entry> read(Path file,String environment,String fingerprint,Prefetch early) {
        if(!Files.isRegularFile(file))return Map.of();
        try {
            if(valid(early,file,environment,fingerprint)){
                RecursiveCraftMod.LOGGER.debug("RC preload prefetched rows={}",early.rows().size());
                return early.rows();
            }
        } catch(IOException changed){ /* repeat checked read */ }
        try(var input=new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            int magic=input.readInt(),version=input.readInt();
            if(magic!=MAGIC || (version!=FORMAT && version!=LEGACY)) {
                RecursiveCraftMod.LOGGER.info("Recipe preload cache miss: format changed");return Map.of();
            }
            if(!input.readUTF().equals(environment)) {
                RecursiveCraftMod.LOGGER.info("Recipe preload cache miss: mods, packs or tags changed");return Map.of();
            }
            if(!input.readUTF().equals(fingerprint)) {
                RecursiveCraftMod.LOGGER.info("Recipe preload cache miss: recipe scripts or server config changed");return Map.of();
            }
            int count=input.readInt();if(count<0||count>1_000_000)throw new IOException("Invalid entry count");
            Map<String,Entry> entries=new HashMap<>();long total=0;
            if(version==FORMAT)return readBlocks(input,count);
            for(int i=0;i<count;i++) {
                String id=input.readUTF(),hash=input.readUTF();int size=input.readInt();total+=size;
                if(size<0||size>32*1024*1024||total>512L*1024*1024)throw new IOException("Invalid cache size");
                byte[] bytes=input.readNBytes(size);if(bytes.length!=size)throw new EOFException();
                entries.put(id,new Entry(hash,bytes));
            }
            RecursiveCraftMod.LOGGER.info("Recipe preload cache read: {} holders",entries.size());
            return Map.copyOf(entries);
        } catch(IOException|RuntimeException failure) {
            RecursiveCraftMod.LOGGER.warn("Ignoring invalid recipe preload cache",failure);return Map.of();
        }
    }

    // L5: independently compressed blocks, bounded expansion and a checksum
    // over all row identities, hashes and payloads. Legacy v4 is read-only.
    private static final int BLOCK_LIMIT=34*1024*1024;
    static Map<String,Entry> readBlocks(DataInputStream input,int count)throws IOException {
        Map<String,Entry> entries=new LinkedHashMap<>();
        long total=0;
        while(entries.size()<count){
            int rows=input.readInt(),length=input.readInt(),compressed=input.readInt();
            long checksum=input.readLong();
            if(rows<1||rows>256||rows>count-entries.size()||length<=0||length>BLOCK_LIMIT
                    ||compressed<=0||compressed>BLOCK_LIMIT || (total+=length)>512L*1024*1024)throw new IOException("Invalid preload block");
            var bytes=input.readNBytes(compressed);if(bytes.length!=compressed)throw new EOFException();
            byte[] raw;
            try(var zip=new java.util.zip.InflaterInputStream(new ByteArrayInputStream(bytes))) {
                raw=zip.readNBytes(length);
                if(raw.length!=length || zip.read()!=-1)throw new IOException("Invalid preload length");
            }
            var crc=new java.util.zip.CRC32();crc.update(raw);
            if(crc.getValue()!=checksum)throw new IOException("Invalid preload checksum");
            try(var block=new DataInputStream(new ByteArrayInputStream(raw))){
                for(int i=0;i<rows;i++){
                    String id=block.readUTF(),content=block.readUTF();int size=block.readInt();
                    if(size<4||size>32*1024*1024||size>block.available()
                            ||entries.put(id,new Entry(content,block.readNBytes(size)))!=null)throw new IOException("Invalid preload entry");
                }
                if(block.available()!=0)throw new IOException("Trailing preload data");
            }
        }
        if(input.read()!=-1)throw new IOException("Trailing blocks");
        RecursiveCraftMod.LOGGER.info("Recipe preload cache read: {} holders (v5)",entries.size());
        return Collections.unmodifiableMap(entries);
    }
    static void writeBlocks(DataOutputStream out,Map<String,Saved> source) throws IOException {
        var it=source.entrySet().iterator();
        while(it.hasNext()){
            var raw=new ByteArrayOutputStream();int rows=0;
            try(var block=new DataOutputStream(raw)){
                while(it.hasNext() && rows<256 && raw.size()<524288){
                    var item=it.next();var value=item.getValue();
                    block.writeUTF(item.getKey());block.writeUTF(value.content());
                    var bytes=new ByteArrayOutputStream();
                    try(var encoded=new DataOutputStream(bytes)){
                        encoded.writeInt(value.specs().size());
                        for(var spec:value.specs())PersistentRecipeCatalog.writeSpec(encoded,spec);
                    }
                    if(bytes.size()>32*1024*1024)throw new IOException("Preload row too large");
                    block.writeInt(bytes.size());bytes.writeTo(block);rows++;
                }
            }
            var bytes=raw.toByteArray();var crc=new java.util.zip.CRC32();crc.update(bytes);
            var compressed=new ByteArrayOutputStream();
            var deflater=new java.util.zip.Deflater(java.util.zip.Deflater.BEST_SPEED);
            try(var zip=new java.util.zip.DeflaterOutputStream(compressed,deflater)){zip.write(bytes);}
            finally {deflater.end();}
            out.writeInt(rows);out.writeInt(bytes.length);out.writeInt(compressed.size());
            out.writeLong(crc.getValue());compressed.writeTo(out);
        }
    }
    static boolean needsMigration(){return !Files.isRegularFile(file());}

    /** Thread-confined, generation-local decoder; no world access. */
    static final class Decoder {
        private static final int MAX_RESOURCES = 65_536;
        private final Map<String, CraftResource> resources = new HashMap<>();
        private CraftResource resource(String wire) {
            CraftResource cached = resources.get(wire);
            if (cached != null) return cached;
            CraftResource parsed = CraftResource.parse(wire);
            if (parsed != null && resources.size() < MAX_RESOURCES) resources.put(wire, parsed);
            return parsed;
        }
        List<RecipeSpec<CraftResource>> decode(Entry entry) throws IOException {
            return RecipePreloadCache.decode(entry, this::resource);
        }
        void clear() { resources.clear(); }
        int resourceCount() { return resources.size(); }
    }

    static List<RecipeSpec<CraftResource>> decode(Entry entry) throws IOException {
        return decode(entry, CraftResource::parse);
    }
    private static List<RecipeSpec<CraftResource>> decode(Entry entry,
            java.util.function.Function<String, CraftResource> resources) throws IOException {
        try(var input=new DataInputStream(new ByteArrayInputStream(entry.specs()))) {
            int count=input.readInt();if(count<0||count>16384)throw new IOException("Invalid spec count");
            List<RecipeSpec<CraftResource>> specs=new ArrayList<>();
            for(int i=0;i<count;i++)specs.add(PersistentRecipeCatalog.readSpec(input, resources));
            if(input.available()!=0)throw new IOException("Trailing cache data");
            return List.copyOf(specs);
        }
    }

    static void save(Loaded loaded,Map<String,Saved> source) {
        if (loaded.generation() <= 0) return; // An unverifiable cold fallback must never overwrite disk.
        Map<String,Saved> snapshot=new LinkedHashMap<>(source);
        IO.execute(()-> {
            if(GENERATION.get()!=loaded.generation())return;
            Path file=file();
            Path temporary=file.resolveSibling(file.getFileName()+".tmp");
            try {
                Files.createDirectories(file.getParent());
                try(var output=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temporary)))) {
                    output.writeInt(MAGIC);output.writeInt(FORMAT);output.writeUTF(loaded.environment());
                    output.writeUTF(loaded.fingerprint());output.writeInt(snapshot.size());
                    writeBlocks(output,snapshot);
                }
                if(GENERATION.get()!=loaded.generation()){Files.deleteIfExists(temporary);return;}
                try {Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
                catch(AtomicMoveNotSupportedException ignored){Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING);}
                RecursiveCraftMod.LOGGER.info("Recipe preload cache saved: {} holders",snapshot.size());
            } catch(IOException|RuntimeException failure){RecursiveCraftMod.LOGGER.warn("Could not save recipe preload cache",failure);}
        });
    }
}
