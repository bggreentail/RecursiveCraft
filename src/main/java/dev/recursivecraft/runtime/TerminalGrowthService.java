package dev.recursivecraft.runtime;

import java.math.BigInteger;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.regex.Pattern;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.data.TerminalProgressionData;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

public final class TerminalGrowthService {
    private static final ResourceLocation QUANTUM_CORE = ResourceLocation.parse("advanced_ae:quantum_core");
    private static final Pattern CAPACITY=Pattern.compile("(\\d+)([kmgtpe])_crafting_storage");
    public static BigInteger processorValue(String namespace,String path) {
        if (!(namespace.equals("ae2") || namespace.equals("megacells") || namespace.equals("appmek") || namespace.equals("advanced_ae"))) return BigInteger.ZERO;
        if(path.equals("crafting_unit") || path.equals("crafting_accelerator"))return BigInteger.ONE;
        var match=CAPACITY.matcher(path);
        if(!match.matches())return BigInteger.ZERO;
        return new BigInteger(match.group(1)).multiply(BigInteger.valueOf(1024).pow("kmgtpe".indexOf(match.group(2))));
    }
    public static CompoundTag act(ServerPlayer player,AeNetworkLink.ResolvedNetwork network,String action,String raw,int number) {
        AeCpuAssignments.reconcile(network.grid());
        var saved=TerminalProgressionData.get(player.server);var profile=saved.profile(player.getUUID(),network.anchor());
        int applied=0;
        if(action.equals("add")) {
            var id=ResourceLocation.tryParse(raw);
            if(id!=null) {
                Item item=BuiltInRegistries.ITEM.get(id);
                boolean matrix=item==ModContent.LOGIC_MATRIX.get();
                if(matrix) {
                    long count=AeStorageAccess.extractUnpowered(network.grid(),AEItemKey.of(item),Math.clamp(number,1,64),false,IActionSource.ofPlayer(player));
                    if(count>0) {
                        applied=(int)count;
                        profile.matrices=profile.matrices.add(BigInteger.valueOf(count));
                        saved.setDirty();
                    }
                }
            }
        }
        if (action.equals("auto")) {
            profile.manualCpu = false;
            profile.selectedCpuId = "";
            saved.setDirty();
        } else if (action.equals("select")) {
            var availableCpus = AeCraftingCapacity.cpus(network.grid());
            if (raw.equals("alpha") || availableCpus.stream().anyMatch(cpu -> cpu.id().equals(raw)
                    && NativeCpuAccess.supported(cpu.nativeCpu()) && (!NativeCpuAccess.split(cpu.nativeCpu()) || NativeCpuAccess.pool(cpu.nativeCpu())))) {
                profile.manualCpu = true;
                profile.selectedCpuId = raw.equals("alpha") ? "" : raw;
                saved.setDirty();
            }
        }
        // Old paid unlocks become a one-time refund. Live machine capability is authoritative.
        if (profile.quantumCpuUpgrade) {
            Item core = BuiltInRegistries.ITEM.get(QUANTUM_CORE);
            if (BuiltInRegistries.ITEM.containsKey(QUANTUM_CORE)
                    && AeStorageAccess.insertUnpowered(network.grid(), AEItemKey.of(core), 1, false,
                            IActionSource.ofPlayer(player)) == 1) {
                profile.quantumCpuUpgrade = false;
                saved.setDirty();
            }
        }
        var result=profile.save();var entries=new ListTag();
        var available=network.grid().getStorageService().getInventory().getAvailableStacks();
        Item matrixItem = ModContent.LOGIC_MATRIX.get();
        var row = new CompoundTag();
        row.putString("item", BuiltInRegistries.ITEM.getKey(matrixItem).toString());
        row.putString("points", "0");
        row.putLong("count", available.get(AEItemKey.of(matrixItem)));
        entries.add(row);
        var quantumRow = new CompoundTag();
        quantumRow.putString("item", QUANTUM_CORE.toString());
        quantumRow.putLong("count", BuiltInRegistries.ITEM.containsKey(QUANTUM_CORE)
                ? available.get(AEItemKey.of(BuiltInRegistries.ITEM.get(QUANTUM_CORE))) : 0);
        entries.add(quantumRow);
        result.put("materials",entries);
        if(action.equals("add") || action.equals("add_quantum")) {
            result.putInt("applied", applied);
            result.putString("upgrade_kind", action.equals("add_quantum") ? "quantum" : "matrix");
        }
        result.putBoolean("quantum_cpu_upgrade", profile.quantumCpuUpgrade);
        result.putBoolean("debug",dev.recursivecraft.schematic.ProjectionBuildService.isDebug(player));
        result.putString("parallel",profile.parallel().toString());result.putString("operations",profile.operations().toString());
        var cpus = AeCraftingCapacity.cpus(network.grid());
        var bestCpu = AeCraftingCapacity.selected(cpus, profile.manualCpu, profile.selectedCpuId);
        var cpuRows = new ListTag();
        Map<UUID, CraftOrder> orders = dev.recursivecraft.data.CraftlineSavedData.get(player.server)
                .activeOrders().stream().collect(Collectors.toMap(CraftOrder::id, order -> order));
        result.put("alpha_task", task(AeCpuAssignments.claimedBaseOrder(network.grid()), orders));
        long maxStorage = AeCraftingCapacity.BASE_STORAGE;
        int freeCpus = 0;
        int maxLanes = 1;
        boolean quantumAvailable = false;
        for (var cpu : cpus) {
            var cpuRow = new CompoundTag();
            cpuRow.putString("name", cpu.name());
            cpuRow.putString("id", cpu.id());
            cpuRow.putLong("storage", cpu.storage());
            cpuRow.putInt("coprocessors", cpu.coprocessors());
            cpuRow.putInt("lanes", cpu.machineLanes());
            cpuRow.putBoolean("ae_busy", cpu.busy());
            cpuRow.putBoolean("order_busy", AeCpuAssignments.claimed(cpu.nativeCpu()));
            boolean quantumMother = QuantumCpuPool.mother(cpu.nativeCpu()) != null;
            if (quantumMother) quantumAvailable = true;
            cpuRow.putBoolean("supported", NativeCpuAccess.supported(cpu.nativeCpu()));
            cpuRow.putBoolean("split", NativeCpuAccess.split(cpu.nativeCpu()));
            cpuRow.putBoolean("quantum_mother", quantumMother);
            cpuRow.putInt("quantum_children", AeCpuAssignments.quantumChildren(network.grid(), cpu.nativeCpu()));
            cpuRow.putLongArray("quantum_child_bytes", AeCpuAssignments.quantumChildBytes(network.grid(), cpu.nativeCpu()));
            var childTasks = new ListTag();
            for (UUID orderId : AeCpuAssignments.quantumChildOrders(network.grid(), cpu.nativeCpu()))
                childTasks.add(task(orderId, orders));
            cpuRow.put("quantum_child_tasks", childTasks);
            cpuRow.put("task", task(AeCpuAssignments.claimedOrder(network.grid(), cpu.nativeCpu()), orders));
            cpuRow.putLong("quantum_free", Math.max(0, cpu.storage()
                    - AeCpuAssignments.quantumReserved(network.grid(), cpu.nativeCpu())));
            cpuRow.putBoolean("selected", cpu.nativeCpu() == (bestCpu == null ? null : bestCpu.nativeCpu()));
            cpuRows.add(cpuRow);
            maxStorage = Math.max(maxStorage, cpu.storage());
            maxLanes = Math.max(maxLanes, cpu.machineLanes());
            if (!cpu.busy() && !AeCpuAssignments.claimed(cpu.nativeCpu())) freeCpus++;
        }
        result.put("ae_cpus", cpuRows);
        result.putBoolean("quantum_available", quantumAvailable);
        result.putBoolean("manual_cpu", profile.manualCpu);
        result.putString("selected_cpu_id", profile.selectedCpuId);
        result.putString("effective_cpu_id", bestCpu == null ? "" : bestCpu.id());
        result.putBoolean("selected_cpu_missing", profile.manualCpu && !profile.selectedCpuId.isEmpty() && bestCpu == null);
        result.putInt("order_slots", 1 + (int)cpus.stream().filter(c -> !NativeCpuAccess.split(c.nativeCpu())).count());
        result.putInt("available_slots", freeCpus
                + (AeCpuAssignments.claimedBase(network.grid()) ? 0 : 1));
        result.putInt("max_lanes", maxLanes);
        result.putLong("base_storage", AeCraftingCapacity.BASE_STORAGE);
        result.putLong("max_storage", maxStorage);
        result.putInt("active_orders", AeCpuAssignments.claimedOrders(network.grid()));
        result.putLong("effective_operations", profile.operationsLimit(result.getBoolean("debug")));
        result.putInt("debug_lanes", profile.baselineParallel);
        result.putInt("debug_operations", profile.baselineOperations);
        result.putLong("return_limit", MatrixSpeed.scale(dev.recursivecraft.config.RecursiveCraftConfig.orderMachineReturnBase(),
                MatrixSpeed.multiplier(player.server, player.getUUID(), network.anchor())));
        return result;
    }

    private static CompoundTag task(UUID id, Map<UUID, CraftOrder> orders) {
        var result = new CompoundTag();
        if (id == null) return result;
        CraftOrder order = orders.get(id);
        if (order == null) return result;
        result.putString("id", id.toString());
        result.putString("target", order.target().id().toString());
        result.putString("kind", order.target().kind().name());
        result.putInt("completed", order.completedSteps());
        result.putInt("total", order.steps().size());
        return result;
    }
}
