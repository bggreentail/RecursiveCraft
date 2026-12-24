package dev.recursivecraft.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.Map;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;

public final class ChineseConfigMigration {
    public static final Map<String,String> KEYS=Map.ofEntries(
        Map.entry("projection.blocksPerTick","投影.每刻投影方块数"),
        Map.entry("projection.airReplacementDropsToAe","投影.清空方块掉落物存入AE"),
        Map.entry("performance.orderWorkMicros","性能.合成工作预算微秒"),
        Map.entry("performance.craftOperationsPerTick","性能.调试基准每刻合成次数"),
        Map.entry("performance.parallelOrderSteps","性能.调试基准并行步骤"),
        Map.entry("performance.adaptiveMachineBudget","性能.自适应机器预算"),
        Map.entry("performance.machineWorkMicros","性能.机器工作预算微秒"),
        Map.entry("performance.machineQuantaPerTick","性能.每刻机器批次数"),
        Map.entry("performance.minerScanQuantum","性能.采矿扫描批量"),
        Map.entry("performance.spawnerQuantum","性能.刷怪尝试批量"),
        Map.entry("performance.recipesIndexedPerTick","性能.每刻索引配方数"),
        Map.entry("compatibility.timeBottleConversionMultiplier","兼容.时间之瓶存时倍率"));
    public static void migrate(Path path) {
        if(!Files.isRegularFile(path))return;
        try(var config=CommentedFileConfig.builder(path).sync().build()) {
            config.load();boolean changed=false;
            for(var key:KEYS.entrySet())if(config.contains(key.getKey())) {
                if(!changed) {
                    Path backup=path.resolveSibling(path.getFileName()+".before-chinese.bak");
                    if(!Files.exists(backup))Files.copy(path,backup);
                }
                if(!config.contains(key.getValue()))config.set(key.getValue(),config.get(key.getKey()));
                config.remove(key.getKey());changed=true;
            }
            if(changed){config.remove("projection");config.remove("performance");config.remove("compatibility");config.save();}
        }catch(IOException|RuntimeException e){dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("迁移中文配置失败，保留原文件：{}",path,e);}
    }
}
