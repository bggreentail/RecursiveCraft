package dev.recursivecraft.client;

import com.google.gson.*;
import dev.recursivecraft.search.*;
import dev.recursivecraft.search.EnhancedSearchIndex.*;
import dev.recursivecraft.search.SearchMappings.*;
import dev.recursivecraft.network.SearchPayloads;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.*;
import net.neoforged.fml.loading.FMLPaths;

/** Definitions, typed memberships and diagnostics swap as a complete immutable publication. */
public final class EnhancedSearchCatalog {
    private EnhancedSearchCatalog(){}
    private record Publication(Result result,List<Condition> conditions,Map<String,Set<String>> itemTags,JsonObject report){}
    private static Publication publication;
    private static Universe previous;
    private static boolean baselineLoaded;
    private static Map<String,String> modNames;
    static String modName(String id){
        if(modNames==null){var names=new HashMap<String,String>();for(var mod:net.neoforged.fml.ModList.get().getMods())names.put(mod.getModId(),mod.getDisplayName());modNames=Map.copyOf(names);}
        if(MOD_ALIASES.containsKey(id))return MOD_ALIASES.get(id).getFirst();
        return modNames.getOrDefault(id,id.equals("minecraft")?"Minecraft":id);
    }
    private static final Map<String,List<String>> MOD_ALIASES=Map.ofEntries(
        Map.entry("create",List.of("机械动力")),
        Map.entry("mekanism",List.of("通用机械")),
        Map.entry("mekanismtools",List.of("通用机械工具")),
        Map.entry("mekanismgenerators",List.of("通用机械发电机")),
        Map.entry("immersiveengineering",List.of("沉浸工程")),
        Map.entry("enderio",List.of("末影接口")),
        Map.entry("thermal",List.of("热力系列")),
        Map.entry("botania",List.of("植物魔法")),
        Map.entry("ars_nouveau",List.of("新生魔艺")),
        Map.entry("bloodmagic",List.of("血魔法")),
        Map.entry("twilightforest",List.of("暮色森林")),
        Map.entry("mysticalagriculture",List.of("神秘农业")),
        Map.entry("productivebees",List.of("高产蜜蜂")),
        Map.entry("industrialforegoing",List.of("工业先锋")),
        Map.entry("pneumaticcraft",List.of("气动工艺")),
        Map.entry("powah",List.of("能量之花")),
        Map.entry("justdirethings",List.of("机械奇想","Just Dire Things")),
        Map.entry("draconicevolution",List.of("龙之研究")),
        Map.entry("functionalstorage",List.of("功能性存储")),
        Map.entry("sophisticatedbackpacks",List.of("精妙背包")),
        Map.entry("sophisticatedstorage",List.of("精妙存储")),
        Map.entry("ironchest",List.of("铁箱子")),
        Map.entry("ironfurnaces",List.of("更多熔炉")),
        Map.entry("toms_storage",List.of("汤姆的简易存储")),
        Map.entry("appliedenergistics2",List.of("应用能源")),
        Map.entry("ae2",List.of("应用能源","应用能源2")),
        Map.entry("ae2wtlib",List.of("无线终端")),
        Map.entry("ae2cs",List.of("应用能源水晶")),
        Map.entry("minecraft",List.of("原版","我的世界")),
        Map.entry("recursivecraft",List.of("递归工艺")),
        Map.entry("actuallyadditions",List.of("实用拓展")),
        Map.entry("sophisticatedcore",List.of("精妙核心")),
        Map.entry("waystones",List.of("传送石碑")),
        Map.entry("projecte",List.of("等价交换")),
        Map.entry("cookingforblockheads",List.of("懒人厨房")),
        Map.entry("farmingforblockheads",List.of("懒人农场")),
        Map.entry("farmersdelight",List.of("农夫乐事")),
        Map.entry("croptopia",List.of("丰饶乐事")),
        Map.entry("pipez",List.of("通用管道")),
        Map.entry("fluxnetworks",List.of("通量网络")),
        Map.entry("entangled",List.of("纠缠")),
        Map.entry("elevatorid",List.of("电梯")),
        Map.entry("ad_astra",List.of("群星")),
        Map.entry("rftoolsbase",List.of("射频工具")),
        Map.entry("rftoolsutility",List.of("射频工具实用设备")),
        Map.entry("rftoolsbuilder",List.of("射频工具建造器")),
        Map.entry("rfpower",List.of("射频电力")),
        Map.entry("computercraft",List.of("电脑工艺")),
        Map.entry("cc_tweaked",List.of("电脑工艺")),
        Map.entry("occultism",List.of("神秘学")),
        Map.entry("evilcraft",List.of("邪恶工艺")),
        Map.entry("reliquary",List.of("圣遗物")),
        Map.entry("forbidden_arcanus",List.of("禁忌与奥秘")),
        Map.entry("allthemodium",List.of("ATM矿物")),
        Map.entry("alchemistry",List.of("炼金化学")),
        Map.entry("chemlib",List.of("化学库")),
        Map.entry("minecolonies",List.of("模拟殖民地")),
        Map.entry("morered",List.of("更多红石")),
        Map.entry("buildinggadgets2",List.of("建筑小工具")),
        Map.entry("constructionwand",List.of("建筑魔杖")),
        Map.entry("chipped",List.of("雕琢")),
        Map.entry("rechiseled",List.of("重新雕凿")),
        Map.entry("quark",List.of("夸克")),
        Map.entry("supplementaries",List.of("锦致装饰")),
        Map.entry("spectrum",List.of("光谱世界")),
        Map.entry("ae2_inscriber",List.of("应用能源压印")),
        Map.entry("appmek",List.of("应用通用机械")),
        Map.entry("extendedae",List.of("应用能源扩展")),
        Map.entry("megacells",List.of("超级存储元件")),
        Map.entry("extrastorage",List.of("额外存储"))
    );
    private record Authority(List<Document> documents,Map<String,String> mods,Set<TagId> loadedKeys){}
    private static final SearchMappingPublication<Authority> authority=new SearchMappingPublication<>();
    private static Universe finalUniverse;
    private static final SearchMappingTransfer transfer=new SearchMappingTransfer();
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger("RecursiveCraftSearch");
    static long generation;
    static int delay=100;
    public static void invalidate(){if(publication!=null)previous=publication.result.universe();publication=null;generation++;}
    public static void disconnected(){
        EnhancedSearchSnapshots.CACHE.clear();
        transfer.clear();authority.clear();finalUniverse=null;publication=null;previous=null;baselineLoaded=false;generation++;
        EnhancedJeiSearch.SESSION.reset();EnhancedAeSearch.reset();
    }
    public static void receive(SearchPayloads.Mappings payload){
        String json=transfer.accept(payload.version(),payload.index(),payload.total(),payload.json());if(json==null)return;
        try{
            var root=JsonParser.parseString(json).getAsJsonObject();
            var documents=SearchMappingFiles.decodeDocuments(root);var mods=SearchMappingFiles.decodeMods(root);
            var keys=new TreeSet<TagId>();for(var v:root.getAsJsonArray("loadedTags"))keys.add(SearchMappings.tag(v.getAsJsonObject()));
            authority.stage(new Authority(documents,mods,Set.copyOf(keys)));
        }catch(Exception e){LOG.error("Rejected invalid search mapping publication",e);}
    }
    public static void tagsUpdated(){
        authority.tagsUpdated();var value=authority.current();
        // Client tag binding is complete here. Language/alias reloads reuse this safe immutable data.
        finalUniverse=SearchRegistrySnapshot.capture(value==null?null:value.loadedKeys());invalidate();warmup();
    }
    private static Publication current(){
        if(publication!=null)return publication;
        var server=authority.current();var documents=server==null?List.of(SearchMappingFiles.builtin()):server.documents();
        var compiled=SearchMappings.compile(documents,server==null?SearchMappingFiles.mods():server.mods());
        var universe=finalUniverse==null?SearchRegistrySnapshot.capture(server==null?null:server.loadedKeys()):finalUniverse;
        var result=SearchMappings.resolve(compiled,universe);
        var definitions=new LinkedHashMap<String,Condition>();result.conditions().forEach(c->definitions.put(c.id(),c));
        var namespaces=new TreeSet<String>();for(String item:universe.items())namespaces.add(item.substring(0,item.indexOf(':')));
        for(String namespace:namespaces){var aliases=new ArrayList<String>();aliases.add(namespace);
            aliases.addAll(MOD_ALIASES.getOrDefault(namespace,List.of()));modName(namespace);
            aliases.add(modNames.getOrDefault(namespace,namespace));
            definitions.put("mod:"+namespace,new Condition("mod:"+namespace,modName(namespace),"模组","按物品注册命名空间筛选："+namespace,aliases,Set.of(),Set.of(),false,"注册表命名空间 / 模组元数据","mod:"+namespace));}
        var problems=new ArrayList<>(result.issues());
        delay=100;
        // Personal metadata can rename/alias a known condition, but cannot alter server membership.
        Path config=FMLPaths.CONFIGDIR.get().resolve("recursivecraft-search-personal.json");
        if(Files.exists(config))try(var reader=Files.newBufferedReader(config)){
            var root=JsonParser.parseReader(reader).getAsJsonObject();if(root.has("inputDelayMs"))delay=Math.clamp(root.get("inputDelayMs").getAsInt(),0,1000);
            if(root.has("dictionary"))for(var value:root.getAsJsonArray("dictionary")){
                var o=value.getAsJsonObject();String id=SearchMappings.str(o,"id","");var c=definitions.get(id);
                if(c==null){problems.add(new Issue("warning","PERSONAL_UNKNOWN_ID",id,"server condition unavailable"));continue;}
                var allowed=Set.of("id","name","aliases","description","pinyin");
                if(o.keySet().stream().anyMatch(k->!allowed.contains(k))){problems.add(new Issue("error","PERSONAL_MEMBERSHIP_OVERRIDE",id,"only name, aliases, description may change"));continue;}
                var aliases=new LinkedHashSet<>(c.aliases());aliases.add(c.name());aliases.addAll(SearchMappings.strings(o,"aliases"));
                definitions.put(id,new Condition(c.id(),SearchMappings.str(o,"name",c.name()),c.category(),SearchMappings.str(o,"description",c.description()),List.copyOf(aliases),c.items(),c.tags(),c.blocks(),c.source(),c.predicate(),c.roots(),o.has("pinyin")?SearchMappings.strings(o,"pinyin"):c.pinyin(),c.excluded()));
            }
        }catch(Exception e){problems.add(new Issue("error","INVALID_PERSONAL_DICTIONARY",config.toString(),e.toString()));}
        var words=new TreeMap<String,Set<String>>();for(var c:definitions.values()){
            var aliases=new ArrayList<>(c.aliases());aliases.add(c.name());for(String alias:aliases)words.computeIfAbsent(alias,k->new TreeSet<>()).add(c.id());
        }
        words.forEach((alias,ids)->{if(ids.size()>1&&problems.stream().noneMatch(i->i.code().equals("ALIAS_CONFLICT")&&i.rule().equals(alias)))problems.add(new Issue("warning","ALIAS_CONFLICT",alias,ids.toString()));});
        result=new Result(result.conditions(),result.members(),result.reasons(),problems,universe);
        var itemTags=new HashMap<String,Set<String>>();for(var tag:universe.tags().keySet())for(String item:universe.projected(tag))itemTags.computeIfAbsent(item,k->new TreeSet<>()).add(tag.key());
        var immutable=new HashMap<String,Set<String>>();itemTags.forEach((id,tags)->immutable.put(id,Set.copyOf(tags)));
        if(!baselineLoaded){baselineLoaded=true;if(previous==null)previous=loadBaseline();}
        var report=SearchMappings.report(result,previous);report.addProperty("generation",generation);report.addProperty("authority",server==null?"builtin; waiting for server mappings":"server");
        var sources=new JsonArray();for(var d:documents){var o=new JsonObject();o.addProperty("source",d.source());o.addProperty("priority",d.priority());sources.add(o);}report.add("sources",sources);
        var effective=new JsonObject();compiled.rules().forEach((id,rule)->effective.add(id,rule.deepCopy()));report.add("effectiveRules",effective);
        var origins=new JsonObject();compiled.sources().forEach(origins::addProperty);report.add("ruleSources",origins);
        var next=new Publication(result,List.copyOf(definitions.values()),Map.copyOf(immutable),report);
        publication=next;
        try{writeReport();}catch(Exception e){LOG.warn("Could not write search diagnostics",e);}
        long errors=problems.stream().filter(i->i.severity().equals("error")).count();LOG.info("Search snapshot {}: {} typed tags, {} conditions, {} diagnostic errors",generation,universe.tags().size(),definitions.size(),errors);
        return next;
    }
    static List<Condition> definitions(){return current().conditions;}
    /** The already captured client registry publication; bus screens must not rescan/copy every ItemStack. */
    static List<Fact> registryFacts(){return List.copyOf(current().result.universe().properties().values());}
    public static void warmup(){if(Minecraft.getInstance().level!=null)current();}
    static Fact fact(ItemStack stack){var key=BuiltInRegistries.ITEM.getKey(stack.getItem());String id=key.toString();
        return new Fact(id,stack.getHoverName().getString(),stack.getItem() instanceof BlockItem,current().itemTags.getOrDefault(id,Set.of()),
            stack.getMaxStackSize(),stack.getMaxDamage(),stack.has(DataComponents.FOOD),stack.has(DataComponents.TOOL)||stack.getItem() instanceof TieredItem,modName(key.getNamespace()),"item",stack.getDamageValue());}
    public static JsonObject diagnostics(){return current().report.deepCopy();}
    public static List<String> why(String rule,String item){return current().result.why(rule,item);}
    public static Path reportPath(){
        var mc=Minecraft.getInstance();String context=mc.getCurrentServer()!=null?mc.getCurrentServer().ip:
            mc.getSingleplayerServer()!=null?"local:"+mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize():"menu";
        String key=com.google.common.hash.Hashing.sha256().hashString(context,java.nio.charset.StandardCharsets.UTF_8).toString();
        return mc.gameDirectory.toPath().resolve("recursivecraft/search").resolve(key+"-diagnostics.json");
    }
    public static Path writeReport()throws java.io.IOException{
        var data=current().report;Path path=reportPath();Files.createDirectories(path.getParent());Path temp=path.resolveSibling(path.getFileName()+".tmp");
        Files.writeString(temp,new GsonBuilder().setPrettyPrinting().create().toJson(data));Files.move(temp,path,StandardCopyOption.REPLACE_EXISTING);return path;
    }
    private static Universe loadBaseline(){
        // Persisted data is ONLY for a diagnostic diff, never for filtering/membership.
        Path path=reportPath();if(!Files.exists(path))return null;
        try(var reader=Files.newBufferedReader(path)){
            var data=JsonParser.parseReader(reader).getAsJsonObject();var tags=new TreeMap<TagId,Set<String>>();
            for(var value:data.getAsJsonArray("tags")){var o=value.getAsJsonObject();tags.put(new TagId(o.get("registry").getAsString(),o.get("id").getAsString()),Set.copyOf(SearchMappings.strings(o,"members")));}
            return new Universe(tags,Set.of(),Map.of());
        }catch(Exception e){LOG.warn("Could not read previous search tag diagnostic baseline",e);return null;}
    }
}
