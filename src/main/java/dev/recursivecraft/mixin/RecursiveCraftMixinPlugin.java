package dev.recursivecraft.mixin;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Applies the FTB submit hook only when it is both useful and safe to do so. */
public final class RecursiveCraftMixinPlugin implements IMixinConfigPlugin {
    private static final String FTB_ITEM_TASK =
            "dev.ftb.mods.ftbquests.quest.task.ItemTask";
    private static final String OTHER_AE_DETECTOR =
            "io.github.qihua233.ae2_ftbquest_detector.Ae2_ftbquest_detector";
    private static final String TIAB_ITEM = "org.mangorage.tiab.common.items.TiabItem";

    @Override public void onLoad(String mixinPackage) { }
    @Override public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.contains(".EnhancedJei")) return classPresent(targetClassName);
        if (mixinClassName.contains("JeiBookmarkSelection")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("PunchyMimeticEquipMixin")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("NeoEcoReceiptMixin")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("MekExtrasFactoryInputGroupsMixin")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("MekExtrasDissolutionBudgetMixin")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("AECSItemsAccessor")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("Ae2LtOrderLightningMixin")) return classPresent(targetClassName);
        if (mixinClassName.contains(".Native") && mixinClassName.endsWith("PowerMixin")) return classPresent(targetClassName);
        if (mixinClassName.contains(".Occultism")) return classPresent(targetClassName);
        if (mixinClassName.contains(".EvilCraft")) return classPresent(targetClassName);
        if (mixinClassName.contains(".ForbiddenArcanus")) return classPresent(targetClassName);
        if (mixinClassName.contains(".Food")) return classPresent(targetClassName);
        if (mixinClassName.contains(".Touhou")&&!mixinClassName.endsWith("TouhouAltarWorldSpawnMixin")) return classPresent(targetClassName);
        if (mixinClassName.contains(".NaturesAura")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("EnderIoSagTaskAccessor")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("EnderIoMimeticTravelMixin")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("FtbUltimineCostsMixin")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("JeiGhostDragLayerMixin")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("JeiGhostTargetRefreshMixin")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("JeiCraftingFirstMixin")) return classPresent(targetClassName);
        if (mixinClassName.endsWith("TiabItemMixin")) return classPresent(TIAB_ITEM);
        if (!mixinClassName.endsWith("FtbItemTaskMixin")) return true;
        return classPresent(FTB_ITEM_TASK) && !classPresent(OTHER_AE_DETECTOR);
    }

    private static boolean classPresent(String name) {
        // Never use Class.forName from a mixin config plugin. Even with initialization
        // disabled it defines the class and resolves its super types. For item classes
        // this can load vanilla Item before every mixin config has been applied, leaving
        // interface methods injected by libraries such as owo absent for the whole run.
        return ClassResourceProbe.present(RecursiveCraftMixinPlugin.class.getClassLoader(), name);
    }

    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(
            String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
    @Override public void postApply(
            String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
}
