package dev.recursivecraft.schematic;

import java.io.ByteArrayOutputStream;

/** Pure-Java LSB-first bit unpacking for the Sponge schematic v3 palette index stream. */
public final class SchematicBitPacking {
    private SchematicBitPacking() {
    }

    public static int[] unpack(byte[] data, int total, int paletteMax) {
        int bits = Math.max(2, Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(1, paletteMax - 1)));
        int mask = (1 << bits) - 1;
        int[] blocks = new int[total];
        int bitOffset = 0;
        for (int i = 0; i < total; i++) {
            int value = 0;
            for (int shift = 0; shift < bits; shift++) {
                int byteIndex = bitOffset >>> 3;
                int bitIndex = bitOffset & 7;
                if (byteIndex < data.length && (data[byteIndex] & (1 << bitIndex)) != 0) {
                    value |= 1 << shift;
                }
                bitOffset++;
            }
            blocks[i] = value & mask;
        }
        return blocks;
    }

    public static int[] unpackLong(long[] data, int total, int paletteMax) {
        int bits = Math.max(2, Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(1, paletteMax - 1)));
        int mask = (1 << bits) - 1;
        int[] blocks = new int[total];
        int bitOffset = 0;
        for (int i = 0; i < total; i++) {
            int value = 0;
            for (int shift = 0; shift < bits; shift++) {
                int longIndex = bitOffset >>> 6;
                int bitIndex = bitOffset & 63;
                if (longIndex < data.length && (data[longIndex] & (1L << bitIndex)) != 0) {
                    value |= 1 << shift;
                }
                bitOffset++;
            }
            blocks[i] = value & mask;
        }
        return blocks;
    }

    /** Decodes the unsigned VarInt stream used by Sponge schematic versions 2 and 3. */
    public static int[] unpackVarInts(byte[] data, int total) {
        int[] values = new int[total];
        int offset = 0;
        for (int index = 0; index < total; index++) {
            int value = 0;
            int shift = 0;
            while (true) {
                if (offset >= data.length || shift >= 35) {
                    throw new IllegalArgumentException("截断或无效的 Sponge VarInt 数据");
                }
                int current = data[offset++] & 0xFF;
                value |= (current & 0x7F) << shift;
                if ((current & 0x80) == 0) break;
                shift += 7;
            }
            values[index] = value;
        }
        return values;
    }

    /** Encodes palette indices as the canonical Sponge unsigned VarInt stream. */
    public static byte[] packVarInts(int[] values) {
        ByteArrayOutputStream output = new ByteArrayOutputStream(values.length);
        for (int value : values) {
            if (value < 0) throw new IllegalArgumentException("调色板索引不能为负数");
            int remaining = value;
            do {
                int current = remaining & 0x7F;
                remaining >>>= 7;
                if (remaining != 0) current |= 0x80;
                output.write(current);
            } while (remaining != 0);
        }
        return output.toByteArray();
    }
}
