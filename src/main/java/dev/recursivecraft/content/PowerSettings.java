package dev.recursivecraft.content;

import net.minecraft.nbt.CompoundTag;

/** Persisted choices; live fractional credit is energy already withdrawn from the source. */
public final class PowerSettings {
    public boolean inventory=true, armor=true, offhand=true, curios=true, nearby=false, convert=true, unlimited=false;
    public int mode=2, speed=4096;
    public double credit;
    public CompoundTag save() {
        var t=new CompoundTag();t.putBoolean("inventory",inventory);t.putBoolean("armor",armor);
        t.putBoolean("offhand",offhand);t.putBoolean("curios",curios);t.putBoolean("nearby",nearby);
        t.putBoolean("convert",convert);t.putBoolean("unlimited",unlimited);t.putInt("mode",mode);t.putInt("speed",speed);t.putDouble("credit",credit);return t;
    }
    public static PowerSettings load(CompoundTag t) {
        var s=new PowerSettings();if(t.isEmpty())return s;
        s.inventory=t.getBoolean("inventory");s.armor=t.getBoolean("armor");s.offhand=t.getBoolean("offhand");s.curios=t.getBoolean("curios");
        s.nearby=t.getBoolean("nearby");s.convert=t.getBoolean("convert");s.mode=Math.clamp(t.getInt("mode"),0,2);
        s.unlimited=t.getBoolean("unlimited");s.speed=Math.clamp(t.getInt("speed"),1,1_000_000);double c=t.getDouble("credit");s.credit=Double.isFinite(c)?Math.clamp(c,0,(double)Integer.MAX_VALUE+1):0;return s;
    }
    public void configure(String action,int value) {
        switch(action){case "inventory"->inventory=value!=0;case "armor"->armor=value!=0;case "offhand"->offhand=value!=0;
            case "curios"->curios=value!=0;case "nearby"->nearby=value!=0;case "convert"->convert=value!=0;
            case "unlimited"->unlimited=value!=0;case "mode"->mode=Math.clamp(value,0,2);case "speed"->speed=Math.clamp(value,1,1_000_000);default->{}}
    }
}
