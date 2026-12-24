package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import net.minecraft.network.chat.Component;

/** Live AE crafting structure translated into order slots, lanes and storage. */
public final class AeCraftingCapacity {
    public static final long BASE_STORAGE = 4L * 1024L;
    private AeCraftingCapacity() { }

    public record Cpu(ICraftingCPU nativeCpu, String id, String name, long storage, int coprocessors,
            boolean busy) {
        public Cpu(ICraftingCPU nativeCpu, String name, long storage, int coprocessors, boolean busy) {
            this(nativeCpu, "", name, storage, coprocessors, busy);
        }
        public int machineLanes() { return coprocessors == Integer.MAX_VALUE ? Integer.MAX_VALUE : coprocessors + 1; }
    }

    public static List<Cpu> cpus(IGrid grid) {
        var sorted = grid.getCraftingService().getCpus().stream()
                .map(cpu -> new Cpu(cpu, cpuName(cpu),
                        Math.max(0, cpu.getAvailableStorage()), Math.max(0, cpu.getCoProcessors()), cpu.isBusy()))
                .sorted(Comparator.comparing(Cpu::name).thenComparingLong(Cpu::storage)
                        .thenComparingInt(Cpu::coprocessors)).toList();
        var counts = new HashMap<String, Integer>();
        return sorted.stream().map(cpu -> {
            String key = cpu.name() + "\u0000" + cpu.storage() + "\u0000" + cpu.coprocessors();
            int ordinal = counts.merge(key, 1, Integer::sum);
            String id = UUID.nameUUIDFromBytes((key + "\u0000" + ordinal)
                    .getBytes(StandardCharsets.UTF_8)).toString();
            if (NativeCpuAccess.supported(cpu.nativeCpu())) {
                String identity = NativeCpuAccess.identity(cpu.nativeCpu());
                if (!identity.isEmpty()) id = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
            }
            return new Cpu(cpu.nativeCpu(), id, cpu.name(), cpu.storage(), cpu.coprocessors(), cpu.busy());
        }).toList();
    }

    private static String cpuName(ICraftingCPU cpu) {
        Component name = cpu.getName();
        if (name == null && NativeCpuAccess.split(cpu)) return cpu.getClass().getName().equals(NativeCpuAccess.ECO) ? "Neo ECO 计算机" : "Advanced AE 量子计算机";
        if (name == null) return "未命名 CPU";
        String value = name.getString();
        return value.isBlank() ? "未命名 CPU" : value;
    }

    public static boolean fits(List<Cpu> cpus, long requiredBytes) {
        if (requiredBytes <= BASE_STORAGE) return true;
        return best(cpus) != null && best(cpus).storage() >= requiredBytes;
    }

    /** Preferred CPU for the UI; scheduling can use another free CPU when it is occupied. */
    public static Cpu selected(List<Cpu> cpus, boolean manual, String selectedId) {
        if (!manual) return best(cpus);
        if (selectedId == null || selectedId.isEmpty()) return null;
        return cpus.stream().filter(cpu -> cpu.id().equals(selectedId)).findFirst().orElse(null);
    }

    public static boolean fits(List<Cpu> cpus, long requiredBytes, boolean manual, String selectedId) {
        return fits(cpus, requiredBytes);
    }

    /** One effective AE CPU: highest storage, then most coprocessors. */
    public static Cpu best(List<Cpu> cpus) {
        return cpus.stream().max(Comparator.comparingLong(Cpu::storage)
                .thenComparingInt(Cpu::coprocessors)).orElse(null);
    }

    /** AE charges 8 bytes for a plan node. Count produced units as the
     * working-storage payload; fluids use buckets as one stored unit. This is
     * a deterministic equivalent for mod-owned jobs, which have no AE plan. */
    public static long requiredBytes(List<OrderStep> steps) {
        return requiredBytes(steps, Map.of());
    }

    public static long requiredBytes(List<OrderStep> steps, Map<CraftResource, Long> lockedInputs) {
        long bytes = 0;
        for (var step : steps) {
            long units = saturatedMultiply(step.operations(), step.outputPerCraft());
            if (step.output().kind() == CraftResource.Kind.FLUID)
                units = units / 1_000L + (units % 1_000L == 0 ? 0 : 1);
            bytes = saturatedAdd(bytes, saturatedAdd(8, units));
        }
        for (var input : lockedInputs.entrySet()) {
            long units = Math.max(0, input.getValue());
            if (input.getKey().kind() == CraftResource.Kind.FLUID)
                units = units / 1_000L + (units % 1_000L == 0 ? 0 : 1);
            bytes = saturatedAdd(bytes, units);
        }
        return Math.max(1, bytes);
    }

    private static long saturatedMultiply(long a, long b) {
        if (a <= 0 || b <= 0) return 0;
        return a > Long.MAX_VALUE / b ? Long.MAX_VALUE : a * b;
    }
    private static long saturatedAdd(long a, long b) {
        return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b;
    }
}
