package dev.recursivecraft.runtime;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import dev.recursivecraft.content.AccelerationLabelEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3f;

/**
 * 加速状态的显示层：每一台在跑的加速机器挂一个 {@link AccelerationLabelEntity}，
 * 由客户端 {@code AccelerationLabelRenderer} 把「加速 ×N / 剩余 N 秒」画在方块六个面上。
 *
 * <p>以前这里挂的是原版盔甲架名牌 —— 那是世界渲染事件在带光影的整合包里失效后的退路，
 * 名牌只能浮在机器上方、走不了方块表面。现在照无用之物（useless_mod）那条路换成实体渲染器，
 * 文案、触发时机（每 5 tick 一次）、粒子、收口（{@link #retain}）都保持原样。
 *
 * <p>这一层<b>不参与加速</b>：推进与计费仍在 {@link ExperienceAccelerationService} 里。
 */
final class AccelerationMarker {
    private static final Map<GlobalPos,AccelerationLabelEntity> LABELS=new HashMap<>();
    static void show(ServerLevel level,GlobalPos key,BlockPos display,int factor,long millis) {
        AccelerationLabelEntity label=LABELS.get(key);
        if(label==null||label.isRemoved()||label.level()!=level) {
            label=new AccelerationLabelEntity(level,display);
            if(!level.addFreshEntity(label))return;
            LABELS.put(key,label);
        }
        label.setAnchor(display);
        label.setFactor(factor);
        label.setSeconds(AccelerationTimeText.remainingSeconds(millis));
        if(level.getGameTime()%5==0) {
            double phase=level.getGameTime()*.14,y=display.getY()+.15+(Math.sin(phase*.7)+1)*.45;
            var particle=new DustParticleOptions(new Vector3f(.15f,1f,.38f),.85f);
            for(int i=0;i<4;i++){double angle=phase+i*Math.PI/2;
                level.sendParticles(particle,display.getX()+.5+Math.cos(angle)*.65,y,display.getZ()+.5+Math.sin(angle)*.65,1,0,0,0,0);
            }
        }
    }
    static void retain(Set<GlobalPos> active){LABELS.entrySet().removeIf(entry->{if(active.contains(entry.getKey()))return false;entry.getValue().discard();return true;});}
    static void clear(){for(var label:LABELS.values())label.discard();LABELS.clear();}
}
