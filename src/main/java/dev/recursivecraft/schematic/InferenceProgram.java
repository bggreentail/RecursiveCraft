package dev.recursivecraft.schematic;

import java.nio.file.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;

/** A counted structure, independent of the source file after selection and safe to resume after reload. */
public record InferenceProgram(String name,List<Material> materials,List<ResourceLocation> chests,CompoundTag preview) {
    public record Material(Item item,long amount) { }
    public InferenceProgram {materials=List.copyOf(materials);chests=List.copyOf(chests);preview=preview.copy();}
    public static List<String> available() {
        Path dir=ProjectionStructureService.structureDirectory();
        if(!Files.isDirectory(dir))return List.of();
        try(var files=Files.list(dir)) {return files.filter(Files::isRegularFile).map(p->p.getFileName().toString())
                .filter(n->n.endsWith(".schem")||n.endsWith(".nbt")).sorted().limit(4096).toList();}
        catch(java.io.IOException ignored){return List.of();}
    }
    public static InferenceProgram read(String name,HolderLookup.Provider registries) throws java.io.IOException {
        Path dir=ProjectionStructureService.structureDirectory(),path=dir.resolve(name).normalize();
        if(!path.getParent().equals(dir)||!Files.isRegularFile(path))throw new IllegalArgumentException("结构记录不存在");
        var schematic=SchematicReader.readAny(path,registries);
        if(schematic==null)throw new IllegalArgumentException("结构格式无法读取");
        return of(name,schematic);
    }
    public static InferenceProgram of(String name,Schematic schematic) {
        var materials=schematic.materials().entrySet().stream().filter(e->e.getKey()!=Items.AIR&&e.getValue()>0)
                .sorted(Comparator.comparing(e->BuiltInRegistries.ITEM.getKey(e.getKey()).toString()))
                .map(e->new Material(e.getKey(),e.getValue())).toList();
        var loot=new ArrayList<ResourceLocation>();
        // Keep one entry per container, even if several containers use the same table.
        for(var be:schematic.blockEntities()) {
            var id=ResourceLocation.tryParse(be.nbt().getString("LootTable"));
            if(id!=null)loot.add(id);
        }
        // A bounded preview for remote clients; statistics still count every
        // source block, never the reduced preview or the material item mapping.
        int longest=Math.max(schematic.width(),Math.max(schematic.height(),schematic.length()));
        double scale=Math.max(1,longest/32.0);int w=(int)Math.ceil(schematic.width()/scale),h=(int)Math.ceil(schematic.height()/scale),d=(int)Math.ceil(schematic.length()/scale);
        int[] points=new int[w*h*d];var palette=new ArrayList<net.minecraft.world.level.block.state.BlockState>();palette.add(Blocks.AIR.defaultBlockState());
        var indices=new HashMap<net.minecraft.world.level.block.state.BlockState,Integer>();indices.put(palette.getFirst(),0);
        var blockCounts=new TreeMap<String,Long>();long totalBlocks=0;
        for(int y=0;y<schematic.height();y++)for(int z=0;z<schematic.length();z++)for(int x=0;x<schematic.width();x++) {
            var state=schematic.palette().get(schematic.blockAt(x,y,z));if(state.isAir()||state.is(Blocks.STRUCTURE_VOID))continue;
            totalBlocks++;blockCounts.merge(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),1L,Long::sum);
            int cell=((int)(y/scale)*d+(int)(z/scale))*w+(int)(x/scale);
            points[cell]=indices.computeIfAbsent(state,s->{palette.add(s);return palette.size()-1;});
        }
        var preview=new CompoundTag();preview.putInt("w",w);preview.putInt("h",h);preview.putInt("d",d);preview.putIntArray("blocks",points);
        var colors=new ListTag();palette.forEach(s->colors.add(NbtUtils.writeBlockState(s)));preview.put("palette",colors);
        preview.putInt("source_w",schematic.width());preview.putInt("source_h",schematic.height());preview.putInt("source_d",schematic.length());
        preview.putLong("total_blocks",totalBlocks);
        var counted=new ListTag();blockCounts.forEach((id,count)->{var tag=new CompoundTag();tag.putString("id",id);tag.putLong("count",count);counted.add(tag);});preview.put("block_counts",counted);
        var containers=new ListTag();
        for(var entry:schematic.blockEntities()) {
            var pos=entry.pos();if(pos.getX()<0||pos.getY()<0||pos.getZ()<0||pos.getX()>=schematic.width()||pos.getY()>=schematic.height()||pos.getZ()>=schematic.length())continue;
            var block=schematic.palette().get(schematic.blockAt(pos.getX(),pos.getY(),pos.getZ())).getBlock();
            String table=entry.nbt().getString("LootTable");
            if(table.isEmpty()&&!entry.nbt().contains("Items")&&!(block instanceof net.minecraft.world.level.block.ChestBlock)
                    &&!(block instanceof net.minecraft.world.level.block.BarrelBlock)&&!(block instanceof net.minecraft.world.level.block.ShulkerBoxBlock))continue;
            var tag=new CompoundTag();tag.putString("id",BuiltInRegistries.BLOCK.getKey(block).toString());tag.putString("table",table);tag.putLong("pos",pos.asLong());containers.add(tag);
        }
        preview.put("containers",containers);
        return new InferenceProgram(name,materials,loot,preview);
    }
    public CompoundTag save() {
        var tag=new CompoundTag();tag.putString("name",name);tag.put("preview",preview.copy());
        var entries=new ListTag();for(var m:materials){var e=new CompoundTag();e.putString("id",BuiltInRegistries.ITEM.getKey(m.item).toString());e.putLong("count",m.amount);entries.add(e);}tag.put("materials",entries);
        var tables=new ListTag();chests.forEach(id->tables.add(StringTag.valueOf(id.toString())));tag.put("chests",tables);return tag;
    }
    public static InferenceProgram load(CompoundTag tag) {
        var materials=new ArrayList<Material>();for(var value:tag.getList("materials",Tag.TAG_COMPOUND)) {
            var e=(CompoundTag)value;var id=ResourceLocation.tryParse(e.getString("id"));if(id==null)continue;
            var item=BuiltInRegistries.ITEM.get(id);if(item!=Items.AIR&&e.getLong("count")>0)materials.add(new Material(item,e.getLong("count")));
        }
        var tables=new ArrayList<ResourceLocation>();for(var value:tag.getList("chests",Tag.TAG_STRING)){var id=ResourceLocation.tryParse(value.getAsString());if(id!=null)tables.add(id);}
        return new InferenceProgram(tag.getString("name"),materials,tables,tag.getCompound("preview"));
    }
    public long itemCount(){return materials.stream().mapToLong(Material::amount).sum();}
}
