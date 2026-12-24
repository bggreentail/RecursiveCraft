package dev.recursivecraft.content;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Consent is bound to the whole saved expression and resolved membership, not a global bypass switch. */
public final class MossInterfaceRuleApproval {
    private String accepted="";
    public boolean accepts(String current){return !current.isEmpty()&&current.equals(accepted);}
    public boolean confirm(String expected,String current){if(current.isEmpty()||!current.equals(expected))return false;accepted=current;return true;}
    public void revoke(){accepted="";}
    public void reconcile(String current){if(!accepted.isEmpty()&&!accepts(current))revoke();}
    public String saved(){return accepted;}
    public void restore(String value){accepted=value!=null&&value.matches("[0-9a-f]{64}")?value:"";}
    public static String fingerprint(String configuration,Set<String> items,String warning){
        try{var digest=MessageDigest.getInstance("SHA-256");update(digest,configuration);update(digest,warning);for(var item:new TreeSet<>(items))update(digest,item);return HexFormat.of().formatHex(digest.digest());}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    private static void update(MessageDigest digest,String value){digest.update(value.getBytes(StandardCharsets.UTF_8));digest.update((byte)0);}
}
