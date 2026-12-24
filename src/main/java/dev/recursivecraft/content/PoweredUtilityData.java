package dev.recursivecraft.content;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.energy.IEnergyStorage;

/** Component-backed FE storage shared by portable utility items. */
final class PoweredUtilityData {
    private static final String ENERGY = "recursivecraft_fe";

    private PoweredUtilityData() { }

    static int energy(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? 0 : Math.max(0, data.copyTag().getInt(ENERGY));
    }

    static void energy(ItemStack stack, int value, int capacity) {
        CompoundTag tag = customTag(stack);
        tag.putInt(ENERGY, Math.max(0, Math.min(capacity, value)));
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    static CompoundTag customTag(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    static void customTag(ItemStack stack, CompoundTag tag) {
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    static final class EnergyCapability implements IEnergyStorage {
        private final ItemStack stack;
        private final int capacity;
        private final int receiveRate;

        EnergyCapability(ItemStack stack, int capacity, int receiveRate) {
            this.stack = stack;
            this.capacity = capacity;
            this.receiveRate = receiveRate;
        }

        @Override public int receiveEnergy(int requested, boolean simulate) {
            int accepted = Math.min(Math.max(0, requested),
                    Math.min(receiveRate, capacity - getEnergyStored()));
            if (!simulate && accepted > 0) energy(stack, getEnergyStored() + accepted, capacity);
            return accepted;
        }

        @Override public int extractEnergy(int requested, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return energy(stack); }
        @Override public int getMaxEnergyStored() { return capacity; }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return true; }
    }
}
