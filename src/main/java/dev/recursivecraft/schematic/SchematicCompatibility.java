package dev.recursivecraft.schematic;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/** Inspects original palette names before unknown states become preview placeholders. */
public final class SchematicCompatibility {
    private SchematicCompatibility() { }

    public record Report(int sourceDataVersion, int currentDataVersion, List<String> missingBlocks) {
        public Report { missingBlocks = List.copyOf(missingBlocks); }
        public boolean crossVersion() { return sourceDataVersion > 0 && sourceDataVersion != currentDataVersion; }
        public boolean warns() { return crossVersion() || !missingBlocks.isEmpty(); }
        public String summary() {
            List<String> issues = new ArrayList<>();
            if (crossVersion()) issues.add("跨版本 " + sourceDataVersion + " → " + currentDataVersion);
            if (!missingBlocks.isEmpty()) issues.add("缺失 " + missingBlocks.size() + " 种方块");
            return String.join("；", issues);
        }
    }

    public static Report inspect(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            CompoundTag root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            int version = root.getInt("MinecraftDataVersion");
            if (version <= 0) version = root.getInt("DataVersion");
            if (version <= 0 && root.contains("Metadata", Tag.TAG_COMPOUND))
                version = root.getCompound("Metadata").getInt("MinecraftDataVersion");
            CompoundTag source = root.contains("Schematic", Tag.TAG_COMPOUND)
                    ? root.getCompound("Schematic") : root;
            if (version <= 0) version = source.getInt("DataVersion");
            Set<String> missing = new LinkedHashSet<>();
            if (root.contains("Regions", Tag.TAG_COMPOUND)) {
                CompoundTag regions = root.getCompound("Regions");
                for (String name : regions.getAllKeys())
                    collectPalette(regions.getCompound(name).getList("BlockStatePalette", Tag.TAG_COMPOUND), missing);
            } else if (root.contains("palette", Tag.TAG_LIST) || root.contains("palettes", Tag.TAG_LIST)) {
                ListTag palette = root.getList("palette", Tag.TAG_COMPOUND);
                if (palette.isEmpty()) {
                    ListTag alternatives = root.getList("palettes", Tag.TAG_LIST);
                    if (!alternatives.isEmpty() && alternatives.get(0) instanceof ListTag first) palette = first;
                }
                collectPalette(palette, missing);
            } else {
                CompoundTag palette = (source.contains("Blocks", Tag.TAG_COMPOUND)
                        ? source.getCompound("Blocks") : source).getCompound("Palette");
                for (String name : palette.getAllKeys()) collectId(name, missing);
            }
            return new Report(version, SharedConstants.getCurrentVersion().getDataVersion().getVersion(),
                    List.copyOf(missing));
        }
    }

    private static void collectPalette(ListTag palette, Set<String> missing) {
        for (int i = 0; i < palette.size(); i++) collectId(palette.getCompound(i).getString("Name"), missing);
    }

    private static void collectId(String state, Set<String> missing) {
        String name = state.contains("[") ? state.substring(0, state.indexOf('[')) : state;
        ResourceLocation id = ResourceLocation.tryParse(name);
        if (id != null && !BuiltInRegistries.BLOCK.containsKey(id)) missing.add(id.toString());
    }
}
