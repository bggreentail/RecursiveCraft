package dev.recursivecraft.client;

import dev.recursivecraft.runtime.CraftResource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;

/** 把一条 wire（物品 / 流体 / 化学品）画成 16×16 图标；升级页与名单标记屏共用。 */
final class UpgradeResourceIcons {
    private UpgradeResourceIcons() {
    }

    static void draw(GuiGraphics g, String wire, int x, int y) {
        CraftResource resource = CraftResource.parse(wire);
        Minecraft minecraft = Minecraft.getInstance();
        if (resource == null || minecraft.level == null) return;
        if(resource.kind()==CraftResource.Kind.LIGHTNING) {
            var key=dev.recursivecraft.integration.ae2.AeLightningBridge.key(resource);
            if(key!=null)appeng.api.client.AEKeyRendering.drawInGui(minecraft,g,x,y,key);
            return;
        }
        if (resource.kind() == CraftResource.Kind.ITEM) {
            ItemStack stack = resource.itemStack(minecraft.level.registryAccess());
            if (!stack.isEmpty()) g.renderItem(stack, x, y);
            return;
        }
        net.minecraft.resources.ResourceLocation texture = null;
        int color = 0xFFFFFFFF;
        if (resource.kind() == CraftResource.Kind.FLUID) {
            var fluid = BuiltInRegistries.FLUID.get(resource.id());
            FluidStack stack = new FluidStack(fluid, 1_000);
            IClientFluidTypeExtensions visual = IClientFluidTypeExtensions.of(fluid);
            texture = visual.getStillTexture(stack);
            color = visual.getTintColor(stack);
        } else if (resource.kind() == CraftResource.Kind.CHEMICAL && ModList.get().isLoaded("mekanism")) {
            MekanismClientVisual.Data visual = MekanismClientVisual.resolve(resource);
            if (visual != null) {
                texture = visual.texture();
                color = visual.color();
            }
        }
        if (texture == null) return;
        var sprite = minecraft.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(texture);
        g.setColor((color >>> 16 & 0xFF) / 255.0F, (color >>> 8 & 0xFF) / 255.0F,
                (color & 0xFF) / 255.0F, (color >>> 24 & 0xFF) / 255.0F);
        g.blit(x, y, 0, 16, 16, sprite);
        g.setColor(1, 1, 1, 1);
    }
}
