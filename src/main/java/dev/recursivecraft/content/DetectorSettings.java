package dev.recursivecraft.content;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Terminal-owned detector settings. Existing custom-data keys remain compatible. */
public final class DetectorSettings {
    private DetectorSettings() { }
    private static final String ENABLED="detector_enabled", TARGETS="detector_targets", RANGE="detector_range";
    public static final int MIN_RANGE=8, MAX_RANGE=256, DEFAULT_RANGE=32;
    public static int clampRange(int range) { return Math.clamp(range,MIN_RANGE,MAX_RANGE); }
    public static int range(ItemStack stack) {
        var tag=PoweredUtilityData.customTag(stack);
        return tag.contains(RANGE,Tag.TAG_INT)?clampRange(tag.getInt(RANGE)):DEFAULT_RANGE;
    }
    public static boolean enabled(ItemStack stack) {
        CustomData data=stack.get(DataComponents.CUSTOM_DATA);
        return data!=null&&data.copyTag().getBoolean(ENABLED);
    }
    public static List<String> targets(ItemStack stack) { return targetSettings(stack).stream().map(TargetSetting::key).toList(); }
    public static List<TargetSetting> targetSettings(ItemStack stack) {
        CustomData data=stack.get(DataComponents.CUSTOM_DATA);
        if(data==null)return List.of();
        ListTag values=data.copyTag().getList(TARGETS,Tag.TAG_STRING);
        List<TargetSetting> result=new ArrayList<>();
        for(int index=0;index<values.size()&&result.size()<64;index++) {
            TargetSetting parsed=TargetSetting.parse(values.getString(index));
            if(parsed!=null)result.add(parsed);
        }
        return List.copyOf(result);
    }
    public static void configure(ItemStack stack,boolean enabled,List<String> requested) {
        configure(stack,enabled,requested,range(stack));
    }
    public static void configure(ItemStack stack,boolean enabled,List<String> requested,int range) {
        CompoundTag tag=PoweredUtilityData.customTag(stack);
        tag.putBoolean(ENABLED,enabled);tag.putInt(RANGE,clampRange(range));
        ListTag values=new ListTag();
        new LinkedHashSet<>(requested).stream().map(TargetSetting::parse).filter(value->value!=null).limit(64)
                .forEach(value->values.add(StringTag.valueOf(value.serialized())));
        tag.put(TARGETS,values);PoweredUtilityData.customTag(stack,tag);
    }
    public record TargetSetting(String key,int color,boolean enabled) {
        public TargetSetting(String key,int color) { this(key,color,true); }
        public TargetSetting { color&=0xFFFFFF; }
        public String serialized() {
            return key+"|"+String.format(Locale.ROOT,"%06X",color)+(enabled?"":"|0");
        }
        public static TargetSetting parse(String value) {
            if(value==null||value.length()<3||value.length()>176)return null;
            boolean enabled=!(value.endsWith("|0")&&value.indexOf('|')!=value.lastIndexOf('|'));
            if(!enabled)value=value.substring(0,value.length()-2);
            int split=value.lastIndexOf('|');String key=split>2?value.substring(0,split):value;
            if(!(key.startsWith("B:")||key.startsWith("E:")))return null;
            int fallback=key.startsWith("B:")?0xFFB51C:0x55FFFF,color=fallback;
            if(split>2&&split+1<value.length()) {
                try { color=Integer.parseInt(value.substring(split+1),16)&0xFFFFFF; }
                catch(NumberFormatException ignored) { color=fallback; }
            }
            return new TargetSetting(key,color,enabled);
        }
    }
}
