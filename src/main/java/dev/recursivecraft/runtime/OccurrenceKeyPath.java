package dev.recursivecraft.runtime;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.UUID;

/** Immutable prefix of the existing occurrence UUID input, scoped to one recursion path.
 * Contains no choices, stock or feasibility result. Never changes the persisted key format. */
final class OccurrenceKeyPath {
    private final String ancestry;
    private final boolean hasFrames;
    private final MessageDigest prefix;

    private OccurrenceKeyPath(String ancestry, boolean hasFrames, MessageDigest prefix) {
        this.ancestry=ancestry;this.hasFrames=hasFrames;this.prefix=prefix;
    }
    static OccurrenceKeyPath of(List<String> frames) {
        String text=String.join("\u001f",frames);
        MessageDigest digest=md5();digest.update(text.getBytes(StandardCharsets.UTF_8));
        return new OccurrenceKeyPath(text,!frames.isEmpty(),digest);
    }
    OccurrenceKeyPath child(String frame) {
        MessageDigest digest=copyPrefix();
        if(hasFrames)digest.update((byte)0x1f);
        digest.update(frame.getBytes(StandardCharsets.UTF_8));
        return new OccurrenceKeyPath(hasFrames?ancestry+"\u001f"+frame:frame,true,digest);
    }
    String key(String kind,String leaf) {
        MessageDigest digest=copyPrefix();digest.update((byte)0x1e);
        byte[] bytes=digest.digest(leaf.getBytes(StandardCharsets.UTF_8));
        // UUID.nameUUIDFromBytes is MD5 with RFC 4122 version 3 / variant 2 bits.
        bytes[6]=(byte)((bytes[6]&0x0f)|0x30);bytes[8]=(byte)((bytes[8]&0x3f)|0x80);
        var buffer=ByteBuffer.wrap(bytes);
        return kind+new UUID(buffer.getLong(),buffer.getLong());
    }
    private MessageDigest copyPrefix() {
        try {return (MessageDigest)prefix.clone();}
        catch(CloneNotSupportedException unavailable) {
            MessageDigest digest=md5();digest.update(ancestry.getBytes(StandardCharsets.UTF_8));return digest;
        }
    }
    private static MessageDigest md5() {
        try {return MessageDigest.getInstance("MD5");}
        catch(NoSuchAlgorithmException unavailable) {throw new IllegalStateException("MD5 required for occurrence UUIDs",unavailable);}
    }
}
