package dev.recursivecraft.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A missing ray is still a usable preview endpoint; preview never commits either corner. */
final class SelectionPreview {
    private SelectionPreview() {}
    static BlockPos cursor(HitResult hit, Vec3 rayEnd) {
        return hit instanceof BlockHitResult block ? block.getBlockPos() : BlockPos.containing(rayEnd);
    }
    static BlockPos[] corners(BlockPos a, BlockPos b, BlockPos live) {
        if(a==null && b==null)return null;
        BlockPos first=a==null?live:a, second=b==null?live:b;
        return first==null || second==null?null:new BlockPos[]{first,second};
    }
}
