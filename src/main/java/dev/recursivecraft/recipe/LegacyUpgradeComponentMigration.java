package dev.recursivecraft.recipe;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Retire only exact former defaults. Disabled and intentionally edited recipes remain untouched. */
public final class LegacyUpgradeComponentMigration {
    private LegacyUpgradeComponentMigration() {}
    private static Map<String,JsonObject> legacy(){
        try(var in=LegacyUpgradeComponentMigration.class.getResourceAsStream("/assets/recursivecraft/recipe_defaults/legacy_component_upgrades.json")){
            if(in==null)throw new IOException("Missing legacy upgrade defaults");
            var root=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            var result=new LinkedHashMap<String,JsonObject>();root.entrySet().forEach(e->result.put(e.getKey(),e.getValue().getAsJsonObject()));return result;
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    public static WorldRecipeStore.Document migrate(Path file,WorldRecipeStore.Document saved)throws IOException{
        var old=legacy();var overrides=new LinkedHashMap<>(saved.overrides());
        overrides.entrySet().removeIf(e->{
            var value=e.getValue().deepCopy();
            if(value.has("disabled")){
                if(!value.get("disabled").equals(new JsonPrimitive(false)))return false;
                value.remove("disabled");
            }
            return value.equals(old.get(e.getKey()));
        });
        if(overrides.size()==saved.overrides().size())return saved;
        var archive=file.resolveSibling(file.getFileName()+".before-upgrade-components-r"+saved.revision()+".json");
        if(!Files.exists(archive))Files.copy(file,archive);
        else if(!Arrays.equals(Files.readAllBytes(file),Files.readAllBytes(archive)))throw new IOException("Upgrade recipe backup conflict: "+archive);
        var result=new WorldRecipeStore.Document(Math.addExact(saved.revision(),1),overrides,saved.defaults());
        WorldRecipeStore.write(file,result);return result;
    }
}
