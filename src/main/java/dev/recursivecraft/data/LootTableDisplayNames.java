package dev.recursivecraft.data;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/** Stable bilingual names for vanilla structure loot tables with a readable modded fallback. */
public final class LootTableDisplayNames {
    private static final Map<String, Name> VANILLA = vanillaNames();

    private LootTableDisplayNames() { }

    public static String bilingual(ResourceLocation table, String sourceName) {
        Name known = table.getNamespace().equals("minecraft") ? VANILLA.get(table.getPath()) : null;
        if (known != null) return known.chinese() + " (" + known.english() + ")";

        String english = humanize(table.getPath());
        String source = sourceName == null || sourceName.isBlank() ? "战利品容器" : sourceName;
        if (table.getNamespace().equals("minecraft")) {
            return source + " (" + english + ")";
        }
        return source + " (" + title(table.getNamespace()) + " · " + english + ")";
    }

    private static String humanize(String path) {
        String value = path;
        int slash = value.lastIndexOf('/');
        if (slash >= 0 && slash + 1 < value.length()) value = value.substring(slash + 1);
        return title(value.replace('_', ' ').replace('-', ' '));
    }

    private static String title(String value) {
        StringBuilder result = new StringBuilder(value.length());
        boolean capitalize = true;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (Character.isWhitespace(character)) {
                result.append(character);
                capitalize = true;
            } else {
                result.append(capitalize ? Character.toUpperCase(character)
                        : Character.toLowerCase(character));
                capitalize = false;
            }
        }
        return result.toString();
    }

    private static Map<String, Name> vanillaNames() {
        LinkedHashMap<String, Name> values = new LinkedHashMap<>();
        add(values, "chests/abandoned_mineshaft", "废弃矿井宝箱", "Abandoned Mineshaft Chest");
        add(values, "chests/ancient_city", "远古城市宝箱", "Ancient City Chest");
        add(values, "chests/ancient_city_ice_box", "远古城市冰窖箱", "Ancient City Ice Box");
        add(values, "chests/bastion_bridge", "堡垒遗迹桥梁宝箱", "Bastion Bridge Chest");
        add(values, "chests/bastion_hoglin_stable", "堡垒遗迹疣猪兽棚宝箱", "Bastion Hoglin Stable Chest");
        add(values, "chests/bastion_other", "堡垒遗迹普通宝箱", "Bastion Other Chest");
        add(values, "chests/bastion_treasure", "堡垒遗迹藏宝室宝箱", "Bastion Treasure Chest");
        add(values, "chests/buried_treasure", "埋藏的宝藏", "Buried Treasure Chest");
        add(values, "chests/desert_pyramid", "沙漠神殿宝箱", "Desert Pyramid Chest");
        add(values, "chests/end_city_treasure", "末地城宝藏箱", "End City Treasure Chest");
        add(values, "chests/igloo_chest", "雪屋地下室宝箱", "Igloo Basement Chest");
        add(values, "chests/jungle_temple", "丛林神庙宝箱", "Jungle Temple Chest");
        add(values, "chests/jungle_temple_dispenser", "丛林神庙发射器", "Jungle Temple Dispenser");
        add(values, "chests/nether_bridge", "下界要塞宝箱", "Nether Fortress Chest");
        add(values, "chests/pillager_outpost", "掠夺者前哨站宝箱", "Pillager Outpost Chest");
        add(values, "chests/ruined_portal", "废弃传送门宝箱", "Ruined Portal Chest");
        add(values, "chests/shipwreck_map", "沉船地图箱", "Shipwreck Map Chest");
        add(values, "chests/shipwreck_supply", "沉船补给箱", "Shipwreck Supply Chest");
        add(values, "chests/shipwreck_treasure", "沉船宝藏箱", "Shipwreck Treasure Chest");
        add(values, "chests/simple_dungeon", "地牢宝箱", "Dungeon Chest");
        add(values, "chests/spawn_bonus_chest", "奖励箱", "Bonus Chest");
        add(values, "chests/stronghold_corridor", "要塞走廊宝箱", "Stronghold Corridor Chest");
        add(values, "chests/stronghold_crossing", "要塞交叉口宝箱", "Stronghold Crossing Chest");
        add(values, "chests/stronghold_library", "要塞图书馆宝箱", "Stronghold Library Chest");
        add(values, "chests/underwater_ruin_big", "大型海底废墟宝箱", "Large Underwater Ruin Chest");
        add(values, "chests/underwater_ruin_small", "小型海底废墟宝箱", "Small Underwater Ruin Chest");
        add(values, "chests/woodland_mansion", "林地府邸宝箱", "Woodland Mansion Chest");
        add(values, "chests/village/village_armorer", "村庄盔甲匠宝箱", "Village Armorer Chest");
        add(values, "chests/village/village_butcher", "村庄屠夫宝箱", "Village Butcher Chest");
        add(values, "chests/village/village_cartographer", "村庄制图师宝箱", "Village Cartographer Chest");
        add(values, "chests/village/village_desert_house", "沙漠村庄房屋宝箱", "Desert Village House Chest");
        add(values, "chests/village/village_fisher", "村庄渔夫宝箱", "Village Fisher Chest");
        add(values, "chests/village/village_fletcher", "村庄制箭师宝箱", "Village Fletcher Chest");
        add(values, "chests/village/village_mason", "村庄石匠宝箱", "Village Mason Chest");
        add(values, "chests/village/village_plains_house", "平原村庄房屋宝箱", "Plains Village House Chest");
        add(values, "chests/village/village_savanna_house", "热带草原村庄房屋宝箱", "Savanna Village House Chest");
        add(values, "chests/village/village_shepherd", "村庄牧羊人宝箱", "Village Shepherd Chest");
        add(values, "chests/village/village_snowy_house", "雪原村庄房屋宝箱", "Snowy Village House Chest");
        add(values, "chests/village/village_taiga_house", "针叶林村庄房屋宝箱", "Taiga Village House Chest");
        add(values, "chests/village/village_tannery", "村庄制革厂宝箱", "Village Tannery Chest");
        add(values, "chests/village/village_temple", "村庄教堂宝箱", "Village Temple Chest");
        add(values, "chests/village/village_toolsmith", "村庄工具匠宝箱", "Village Toolsmith Chest");
        add(values, "chests/village/village_weaponsmith", "村庄武器匠宝箱", "Village Weaponsmith Chest");
        add(values, "chests/trial_chambers/reward", "试炼密室奖励箱", "Trial Chamber Reward Chest");
        add(values, "chests/trial_chambers/reward_ominous", "不祥试炼奖励箱", "Ominous Trial Reward Chest");
        return Map.copyOf(values);
    }

    private static void add(Map<String, Name> values, String path, String chinese, String english) {
        values.put(path.toLowerCase(Locale.ROOT), new Name(chinese, english));
    }

    private record Name(String chinese, String english) { }
}
