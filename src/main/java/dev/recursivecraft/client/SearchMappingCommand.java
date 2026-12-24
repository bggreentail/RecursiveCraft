package dev.recursivecraft.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/** Read-only local diagnostics; no operator permission or inventory actions. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class SearchMappingCommand {
    private SearchMappingCommand(){}
    @SubscribeEvent public static void register(RegisterClientCommandsEvent event){
        var root=Commands.literal("rcsearch").executes(c->report(c.getSource()));
        for(String name:java.util.List.of("diagnose","tags","roots","diff"))root.then(Commands.literal(name).executes(c->report(c.getSource())));
        root.then(Commands.literal("reload").executes(c->{EnhancedSearchCatalog.invalidate();return report(c.getSource());}));
        root.then(Commands.literal("why").then(Commands.argument("rule_and_item",StringArgumentType.greedyString()).executes(c->{
            String[] args=StringArgumentType.getString(c,"rule_and_item").strip().split("\\s+",3);
            if(args.length!=2){c.getSource().sendFailure(Component.literal("格式：/rcsearch why use:lighting minecraft:torch"));return 0;}
            String id=args[0],item=args[1];var paths=EnhancedSearchCatalog.why(id,item);
            c.getSource().sendSuccess(()->Component.literal(paths.isEmpty()?id+" 未收录 "+item:id+" 收录 "+item+"："+String.join("；",paths)),false);return 1;
        })));
        event.getDispatcher().register(root);
    }
    private static int report(CommandSourceStack source){
        try{
            var data=EnhancedSearchCatalog.diagnostics();var path=EnhancedSearchCatalog.writeReport();int tags=data.getAsJsonArray("tags").size(),issues=data.getAsJsonArray("issues").size();
            int roots=data.getAsJsonObject("tagRootStatistics").get("rootCount").getAsInt();
            source.sendSuccess(()->Component.literal("搜索映射："+tags+" 个标签，"+roots+" 种词根，"+issues+" 条诊断；报告："+path),false);return 1;
        }catch(Exception e){source.sendFailure(Component.literal("搜索映射报告失败："+e.getMessage()));return 0;}
    }
}
