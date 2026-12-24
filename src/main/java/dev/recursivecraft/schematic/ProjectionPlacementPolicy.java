package dev.recursivecraft.schematic;

/** Air replacement is meaningful only when existing-block replacement is enabled. */
public record ProjectionPlacementPolicy(boolean replaceBlocks, boolean replaceAir) {
    public static final ProjectionPlacementPolicy LEGACY = new ProjectionPlacementPolicy(true,true);
    public ProjectionPlacementPolicy { replaceAir &= replaceBlocks; }
    public boolean allows(boolean existingAir, boolean blueprintAir) {
        return blueprintAir ? replaceAir && !existingAir : existingAir || replaceBlocks;
    }
}
