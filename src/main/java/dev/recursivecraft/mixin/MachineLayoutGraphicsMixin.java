package dev.recursivecraft.mixin;

import dev.recursivecraft.client.MachineLayoutCapture;
import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(GuiGraphics.class)
public abstract class MachineLayoutGraphicsMixin {
    @Unique private final Deque<MachineLayoutCapture.Scope> recursivecraft$layoutScopes=new ArrayDeque<>();
    @Inject(method="fill(Lnet/minecraft/client/renderer/RenderType;IIIIII)V",at=@At("HEAD"),require=1)
    private void recursivecraft$fillStart(RenderType type,int x,int y,int right,int bottom,int z,int color,CallbackInfo ci){
        if(!MachineLayoutCapture.active())return;
        recursivecraft$layoutScopes.push(MachineLayoutCapture.part((GuiGraphics)(Object)this,"rectangle","矩形",Math.min(x,right),Math.min(y,bottom),Math.abs(right-x),Math.abs(bottom-y)));
    }
    @Inject(method="fill(Lnet/minecraft/client/renderer/RenderType;IIIIII)V",at=@At("RETURN"),require=1)
    private void recursivecraft$fillEnd(RenderType type,int x,int y,int right,int bottom,int z,int color,CallbackInfo ci){if(MachineLayoutCapture.active())recursivecraft$layoutScopes.pop().close();}
    @ModifyVariable(method="fill(Lnet/minecraft/client/renderer/RenderType;IIIIII)V",at=@At(value="LOAD",ordinal=0),argsOnly=true,ordinal=5,require=1)
    private int recursivecraft$fillColor(int color){return MachineLayoutCapture.color(color);}
    @Inject(method="drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;FFIZ)I",at=@At("HEAD"),require=1)
    private void recursivecraft$textStart(Font font,String text,float x,float y,int color,boolean shadow,CallbackInfoReturnable<Integer> ci){
        if(!MachineLayoutCapture.active())return;
        recursivecraft$layoutScopes.push(MachineLayoutCapture.part((GuiGraphics)(Object)this,"text",text==null?"":text,(int)x,(int)y,text==null?0:font.width(text),9));
    }
    @Inject(method="drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;FFIZ)I",at=@At("RETURN"),require=1)
    private void recursivecraft$textEnd(Font font,String text,float x,float y,int color,boolean shadow,CallbackInfoReturnable<Integer> ci){if(MachineLayoutCapture.active())recursivecraft$layoutScopes.pop().close();}
    @Inject(method="drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;FFIZ)I",at=@At("HEAD"),require=1)
    private void recursivecraft$formattedStart(Font font,FormattedCharSequence text,float x,float y,int color,boolean shadow,CallbackInfoReturnable<Integer> ci){
        if(!MachineLayoutCapture.active())return;
        StringBuilder label=new StringBuilder();text.accept((index,style,cp)->{label.appendCodePoint(cp);return true;});
        recursivecraft$layoutScopes.push(MachineLayoutCapture.part((GuiGraphics)(Object)this,"text",label.toString(),(int)x,(int)y,font.width(text),9));
    }
    @Inject(method="drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;FFIZ)I",at=@At("RETURN"),require=1)
    private void recursivecraft$formattedEnd(Font font,FormattedCharSequence text,float x,float y,int color,boolean shadow,CallbackInfoReturnable<Integer> ci){if(MachineLayoutCapture.active())recursivecraft$layoutScopes.pop().close();}
    @ModifyVariable(method={"drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;FFIZ)I","drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;FFIZ)I"},at=@At(value="LOAD",ordinal=0),argsOnly=true,ordinal=0,require=1)
    private int recursivecraft$textColor(int color){return MachineLayoutCapture.color(color);}
    @Inject(method="renderItem(Lnet/minecraft/world/item/ItemStack;II)V",at=@At("HEAD"),require=1)
    private void recursivecraft$itemStart(ItemStack item,int x,int y,CallbackInfo ci){if(MachineLayoutCapture.active())recursivecraft$layoutScopes.push(MachineLayoutCapture.part((GuiGraphics)(Object)this,"item",item.getHoverName().getString(),x,y,16,16));}
    @Inject(method="renderItem(Lnet/minecraft/world/item/ItemStack;II)V",at=@At("RETURN"),require=1)
    private void recursivecraft$itemEnd(ItemStack item,int x,int y,CallbackInfo ci){if(MachineLayoutCapture.active())recursivecraft$layoutScopes.pop().close();}
    @ModifyVariable(method="enableScissor",at=@At("HEAD"),argsOnly=true,ordinal=0,require=1)
    private int recursivecraft$clipLeft(int x){return MachineLayoutCapture.clipX(x);}
    @ModifyVariable(method="enableScissor",at=@At("HEAD"),argsOnly=true,ordinal=1,require=1)
    private int recursivecraft$clipTop(int y){return MachineLayoutCapture.clipY(y);}
    @ModifyVariable(method="enableScissor",at=@At("HEAD"),argsOnly=true,ordinal=2,require=1)
    private int recursivecraft$clipRight(int x){return MachineLayoutCapture.clipX(x);}
    @ModifyVariable(method="enableScissor",at=@At("HEAD"),argsOnly=true,ordinal=3,require=1)
    private int recursivecraft$clipBottom(int y){return MachineLayoutCapture.clipY(y);}
}
