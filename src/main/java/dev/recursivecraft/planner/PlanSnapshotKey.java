package dev.recursivecraft.planner;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** A route may stop at stock, so its validity depends on quantities as well as recipes. */
public final class PlanSnapshotKey {
    private PlanSnapshotKey() { }

    public static String create(String target, long count, long epoch, int depth,
            Map<String, Long> stock, List<String> recipes, List<String> choices) {
        return createWithFingerprint(target,count,epoch,depth,stock,recipeFingerprint(recipes),choices);
    }

    public static String recipeFingerprint(List<String> recipes) {
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            recipes.stream().sorted().forEach(value->add(digest,value));
            return HexFormat.of().formatHex(digest.digest());
        } catch(NoSuchAlgorithmException impossible) {throw new IllegalStateException(impossible);}
    }

    public static String createWithFingerprint(String target,long count,long epoch,int depth,
            Map<String,Long> stock,String fingerprint,List<String> choices) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            add(digest, target);
            add(digest, count + "|" + epoch + "|" + depth);
            stock.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
                add(digest, entry.getKey());
                add(digest, Long.toString(entry.getValue()));
            });
            add(digest, "recipes");
            add(digest,fingerprint);
            add(digest, "choices");
            choices.stream().sorted().forEach(value -> add(digest, value));
            return "snapshot-v5:" + HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static void add(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(Integer.toString(bytes.length).getBytes(StandardCharsets.US_ASCII));
        digest.update((byte) ':');
        digest.update(bytes);
    }
}
