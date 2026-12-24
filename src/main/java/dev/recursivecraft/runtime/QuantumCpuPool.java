package dev.recursivecraft.runtime;
import appeng.api.networking.crafting.ICraftingCPU;
/** The live remaining-capacity facade of a supported splitting machine. */
final class QuantumCpuPool {
    private QuantumCpuPool() { }
    static Object mother(ICraftingCPU cpu) {
        return NativeCpuAccess.split(cpu) && NativeCpuAccess.pool(cpu) ? NativeCpuAccess.cluster(cpu) : null;
    }
}
