package dev.recursivecraft.replenishment;

import java.util.UUID;
import net.minecraft.world.item.ItemStack;

/** Independent fixed-slot delivery settings; never reinterpret historical crafting/escrow rules. */
public final class SupplyRule {
    public UUID id=UUID.randomUUID(),owner,network;
    public int slot,destination=-1,target=64;
    public boolean enabled,retiring;
    public long revision=1,escrowRevision;
    public ItemStack sample=ItemStack.EMPTY,escrow=ItemStack.EMPTY;
    public String state="waiting_destination";
}
