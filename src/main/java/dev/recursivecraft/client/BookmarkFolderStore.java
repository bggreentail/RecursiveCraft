package dev.recursivecraft.client;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Per-world folders. Saves each successful edit atomically, not at shutdown. No game state is serialized. */
public final class BookmarkFolderStore {
    public record Folder(String id,String name,String query,Map<String,String> bindings,List<String> items,int columns,int rows,List<String> excluded) {
        public Folder(String id,String name,String query,Map<String,String> bindings,List<String> items,int columns,int rows){this(id,name,query,bindings,items,columns,rows,List.of());}
        public Folder(String id,String name,String query,Map<String,String> bindings,List<String> items){this(id,name,query,bindings,items,0,0);}
        public Folder {bindings=Map.copyOf(bindings);items=List.copyOf(items);excluded=excluded==null?List.of():List.copyOf(excluded);}
        public String unit(){return "folder:"+id;}
    }
    private static final Gson JSON=new GsonBuilder().setPrettyPrinting().create();
    private record State(int version,List<Folder> folders,List<String> order) { }
    private final Path file;
    private List<Folder> folders=List.of();
    private List<String> order=List.of();
    public BookmarkFolderStore(Path file)throws IOException {
        this.file=file;
        if(Files.exists(file))try {
            State state=JSON.fromJson(Files.readString(file,StandardCharsets.UTF_8),State.class);
            if(state==null||state.version!=1||state.folders==null||state.order==null)throw new IOException("Unsupported favorites data");
            var unique=new HashSet<String>();
            for(var folder:state.folders)if(folder.id==null||!unique.add(folder.id)||folder.name==null||folder.query==null)throw new IOException("Invalid favorites data");
            folders=List.copyOf(state.folders);order=List.copyOf(state.order);
        }catch(RuntimeException failure){throw new IOException("Cannot read favorites",failure);}
    }
    public List<Folder> folders(){return folders;}
    public Folder get(String id){return folders.stream().filter(f->f.id.equals(id)).findFirst().orElse(null);}
    private void commit(List<Folder> next,List<String> arrangement)throws IOException {
        Files.createDirectories(file.getParent());Path temp=Files.createTempFile(file.getParent(),"favorites-",".tmp");
        try {
            Files.writeString(temp,JSON.toJson(new State(1,next,arrangement)),StandardCharsets.UTF_8);
            try{Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException unsupported){Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);}
            folders=List.copyOf(next);order=List.copyOf(arrangement);
        }finally{Files.deleteIfExists(temp);}
    }
    public Folder create(String name,String query,Map<String,String> bindings)throws IOException {
        if(folders.size()>=256)throw new IOException("收藏夹最多 256 个");
        var folder=new Folder(UUID.randomUUID().toString(),name,query,bindings,List.of());
        var next=new ArrayList<>(folders);next.add(folder);commit(next,order);return folder;
    }
    public void rename(String id,String name)throws IOException {
        var old=get(id);if(old==null)return;String label=name.strip();if(label.isEmpty()||label.length()>80)throw new IOException("收藏夹名称应为 1–80 个字符");
        replace(new Folder(id,label,old.query,old.bindings,old.items,old.columns,old.rows,old.excluded));
    }
    public void add(String id,String item)throws IOException {
        var old=get(id);if(old==null||old.items.contains(item))return;
        if(old.items.size()>=8192)throw new IOException("单个收藏夹最多 8192 项");
        var items=new ArrayList<>(old.items);items.add(item);var excluded=new ArrayList<>(old.excluded);excluded.remove(item);replace(new Folder(id,old.name,old.query,old.bindings,items,old.columns,old.rows,excluded));
    }
    public void removeItem(String id,String item)throws IOException {
        var old=get(id);if(old==null)return;var items=new ArrayList<>(old.items);items.remove(item);var excluded=new ArrayList<>(old.excluded);if(!old.query.isEmpty()&&!excluded.contains(item))excluded.add(item);replace(new Folder(id,old.name,old.query,old.bindings,items,old.columns,old.rows,excluded));
    }
    /** Destination must accept the exact reference before the source is removed. */
    public boolean moveToNative(String id,String item,java.util.function.BooleanSupplier ensureDestination)throws IOException {
        var folder=get(id);
        if(folder==null||(folder.query.isEmpty()&&!folder.items.contains(item)))return false;
        if(!ensureDestination.getAsBoolean())return false;
        removeItem(id,item);return true;
    }
    public void resize(String id,int columns,int rows)throws IOException {
        var old=get(id);if(old==null)return;
        int width=Math.clamp(columns,1,64),height=Math.clamp(rows,1,64);if(width*height<2)height=2;
        replace(new Folder(id,old.name,old.query,old.bindings,old.items,width,height,old.excluded));
    }
    private void replace(Folder value)throws IOException {
        var next=new ArrayList<>(folders);next.replaceAll(f->f.id.equals(value.id)?value:f);commit(next,order);
    }
    public void delete(String id)throws IOException {
        var next=new ArrayList<>(folders);next.removeIf(f->f.id.equals(id));var arrangement=new ArrayList<>(order);arrangement.remove("folder:"+id);commit(next,arrangement);
    }
    public List<String> arrange(Collection<String> current){
        var remaining=new LinkedHashSet<>(current);var result=new ArrayList<String>();
        for(String key:order)if(remaining.remove(key))result.add(key);
        result.addAll(remaining);return List.copyOf(result);
    }
    public void moveBefore(String moving,String target,List<String> current)throws IOException {
        if(moving.equals(target)||!current.contains(moving))return;
        var next=new ArrayList<>(current);next.remove(moving);int index=target==null?-1:next.indexOf(target);
        next.add(index<0?next.size():index,moving);commit(folders,next);
    }
}
