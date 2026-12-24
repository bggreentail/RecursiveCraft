package dev.recursivecraft.content;

import net.minecraft.nbt.CompoundTag;

/** Route-aware footer shared with offline checks. */
public final class PowerNodeStatus {
    private PowerNodeStatus(){}
    public static String label(CompoundTag state){
        if(!state.getBoolean("connected"))return state.getBoolean("wireless")?"绑定网络不可用":"未连接 AE 网络";
        if(!state.getBoolean("enabled"))return "AE 在线 · 已暂停";
        if(state.getBoolean("protecting"))return "AE 预留保护中";
        boolean nativeFallback=state.getBoolean("convert")&&(state.getBoolean("input")||state.getInt("mode")!=1);
        if(!state.getBoolean("disk")&&!nativeFallback)return "未联通存电磁盘";
        if(!state.getBoolean("disk"))return "AE 在线 · 无 FE 磁盘";
        return "AE 在线 · 运行中";
    }
}
