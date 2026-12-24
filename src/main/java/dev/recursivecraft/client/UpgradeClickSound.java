package dev.recursivecraft.client;
public final class UpgradeClickSound {
    private static long last;
    public static void play(){
        // Ignore duplicate listeners within one input dispatch, but never swallow
        // a deliberate second click on an action/submit button.
        long now=System.nanoTime();if(now-last<5_000_000L)return;last=now;
        net.minecraft.client.Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK,1));
    }
}
