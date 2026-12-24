package dev.recursivecraft.search;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import static dev.recursivecraft.search.SearchMappings.*;

/** Server-authoritative pack rules; personal client metadata is handled separately. */
public final class SearchMappingFiles {
    private SearchMappingFiles(){}
    public static Map<String,String> mods(){var result=new TreeMap<String,String>();ModList.get().getMods().forEach(m->result.put(m.getModId(),m.getVersion().toString()));return Map.copyOf(result);}
    public static Document builtin(){
        try(var in=SearchMappingFiles.class.getResourceAsStream("/assets/recursivecraft/search/aliases.json");var r=new InputStreamReader(Objects.requireNonNull(in),java.nio.charset.StandardCharsets.UTF_8)){
            return new Document("builtin",0,JsonParser.parseReader(r).getAsJsonObject());
        }catch(Exception e){throw new IllegalStateException("Missing builtin search dictionary",e);}
    }
    public static List<Document> load(ResourceManager resources){
        var documents=new ArrayList<Document>();documents.add(builtin());
        // getResourceStack includes all contributors so collisions cannot depend on file ordering.
        for(var entry:resources.listResourceStacks("search_mappings",id->id.getPath().endsWith(".json")).entrySet()){
            for(var resource:entry.getValue())try(var reader=resource.openAsReader()){
                var root=JsonParser.parseReader(reader).getAsJsonObject();int priority=str(root,"layer","pack").equals("compatibility")?1:2;
                documents.add(new Document(resource.sourcePackId()+":"+entry.getKey(),priority,root));
            }catch(Exception e){documents.add(invalid("resource "+entry.getKey(),e));}
        }
        Path config=FMLPaths.CONFIGDIR.get().resolve("recursivecraft-search.json");
        if(Files.exists(config))try(var reader=Files.newBufferedReader(config)){documents.add(new Document(config.toString(),2,JsonParser.parseReader(reader).getAsJsonObject()));}
        catch(Exception e){documents.add(invalid(config.toString(),e));}
        Path compatibility=FMLPaths.CONFIGDIR.get().resolve("recursivecraft-search-compat");
        if(Files.isDirectory(compatibility))try(var files=Files.list(compatibility)){
            for(Path path:files.filter(p->p.toString().endsWith(".json")).sorted().toList())try(var reader=Files.newBufferedReader(path)){
                documents.add(new Document(path.toString(),1,JsonParser.parseReader(reader).getAsJsonObject()));
            }catch(Exception e){documents.add(invalid(path.toString(),e));}
        }catch(Exception e){documents.add(invalid(compatibility.toString(),e));}
        return List.copyOf(documents);
    }
    private static Document invalid(String source,Exception exception){
        var data=new JsonObject();data.addProperty("loadError",exception.toString());return new Document(source,2,data);
    }
    public static JsonObject encode(List<Document> documents,Map<String,String> mods){
        var root=new JsonObject();var list=new JsonArray();for(var d:documents){var o=new JsonObject();o.addProperty("source",d.source());o.addProperty("priority",d.priority());o.add("data",d.data());list.add(o);}root.add("documents",list);
        var versions=new JsonObject();mods.forEach(versions::addProperty);root.add("mods",versions);return root;
    }
    public static List<Document> decodeDocuments(JsonObject root){var documents=new ArrayList<Document>();for(var v:root.getAsJsonArray("documents")){var o=v.getAsJsonObject();documents.add(new Document(str(o,"source","server"),o.get("priority").getAsInt(),o.getAsJsonObject("data")));}return List.copyOf(documents);}
    public static Map<String,String> decodeMods(JsonObject root){var result=new TreeMap<String,String>();for(var e:root.getAsJsonObject("mods").entrySet())result.put(e.getKey(),e.getValue().getAsString());return Map.copyOf(result);}
}
