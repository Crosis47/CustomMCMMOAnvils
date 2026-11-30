package crosis47.minecraft.custommcmmoanvils;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.LinkedHashMap;
import java.util.Map;

/** The section format used by Java 26.3. Biomes and section counts are copied verbatim. */
final class JavaAnvilChunkSections {
    private static final int BLOCK_COUNT = 4096;
    private static final int BIOME_COUNT = 64;
    private static final int MAX_LOCAL_BLOCK_BITS = 8;
    private static final int MAX_LOCAL_BIOME_BITS = 3;
    private static final int COUNTS_LENGTH = 4;

    private JavaAnvilChunkSections() {
    }

    static int index(int x, int y, int z) {
        return (y & 15) << 8 | (z & 15) << 4 | (x & 15);
    }

    static byte[] rewrite(byte[] sections, int firstY, Map<Integer, Map<Integer, AnvilType>> stations,
                          JavaAnvilStates states) {
        var input = Unpooled.wrappedBuffer(sections);
        ByteBuf output = null;
        try {
            int copied = 0;
            for (int sectionY = firstY; input.isReadable(); sectionY++) {
                int start = input.readerIndex();
                input.skipBytes(COUNTS_LENGTH);
                var blocks = readPalette(input, BLOCK_COUNT, MAX_LOCAL_BLOCK_BITS);
                int biomes = input.readerIndex();
                skipPalette(input, BIOME_COUNT, MAX_LOCAL_BIOME_BITS);
                var placed = stations.get(sectionY);
                int[] changed = blocks.rewrite(input, placed == null ? Map.of() : placed, states);
                if (changed != null) {
                    if (output == null) output = Unpooled.buffer(sections.length);
                    output.writeBytes(sections, copied, start + COUNTS_LENGTH - copied);
                    writeBlocks(output, changed, blocks.bits());
                    copied = biomes;
                }
            }
            if (output == null) return sections;
            output.writeBytes(sections, copied, sections.length - copied);
            var result = new byte[output.readableBytes()];
            output.readBytes(result);
            return result;
        } finally {
            input.release();
            if (output != null) output.release();
        }
    }

    private static Palette readPalette(ByteBuf in, int size, int maxLocalBits) {
        int bits = in.readUnsignedByte();
        int[] entries = null;
        if (bits <= maxLocalBits) {
            int count = bits == 0 ? 1 : readVarInt(in);
            if (count < 1 || count > 1 << bits) throw new IllegalArgumentException("Invalid chunk palette size " + count);
            entries = new int[count];
            for (int i = 0; i < count; i++) entries[i] = readVarInt(in);
        }
        int packed = in.readerIndex();
        in.skipBytes(wordCount(size, bits) * Long.BYTES);
        return new Palette(bits, entries, packed);
    }

    private static void skipPalette(ByteBuf in, int size, int maxLocalBits) {
        int bits = in.readUnsignedByte();
        if (bits <= maxLocalBits) {
            int count = bits == 0 ? 1 : readVarInt(in);
            if (count < 1 || count > 1 << bits) throw new IllegalArgumentException("Invalid biome palette size " + count);
            for (int i = 0; i < count; i++) readVarInt(in);
        }
        in.skipBytes(wordCount(size, bits) * Long.BYTES);
    }

    private static int wordCount(int size, int bits) {
        if (bits == 0) return 0;
        int perWord = Long.SIZE / bits;
        return (size + perWord - 1) / perWord;
    }

    private static void writeBlocks(ByteBuf output, int[] blocks, int sourceBits) {
        var palette = new LinkedHashMap<Integer, Integer>();
        if (sourceBits <= MAX_LOCAL_BLOCK_BITS) {
            for (int id : blocks) palette.computeIfAbsent(id, key -> palette.size());
        }
        if (palette.size() == 1) {
            output.writeByte(0);
            writeVarInt(output, blocks[0]);
            return;
        }

        boolean local = !palette.isEmpty() && palette.size() <= 1 << MAX_LOCAL_BLOCK_BITS;
        int bits = local ? Math.max(4, Integer.SIZE - Integer.numberOfLeadingZeros(palette.size() - 1))
                : sourceBits > MAX_LOCAL_BLOCK_BITS ? sourceBits : 16;
        output.writeByte(bits);
        if (local) {
            writeVarInt(output, palette.size());
            for (int id : palette.keySet()) writeVarInt(output, id);
        }

        int entriesPerWord = Long.SIZE / bits;
        for (int offset = 0; offset < BLOCK_COUNT; offset += entriesPerWord) {
            long word = 0L;
            for (int i = 0; i < entriesPerWord && offset + i < BLOCK_COUNT; i++) {
                int id = blocks[offset + i];
                word |= (long) (local ? palette.get(id) : id) << (i * bits);
            }
            output.writeLong(word);
        }
    }

    private static int readVarInt(ByteBuf buf) {
        int result = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int next = buf.readUnsignedByte();
            result |= (next & 127) << shift;
            if ((next & 128) == 0) return result;
        }
        throw new IllegalArgumentException("Oversized chunk palette VarInt");
    }

    private static void writeVarInt(ByteBuf buf, int value) {
        while ((value & ~127) != 0) {
            buf.writeByte((value & 127) | 128);
            value >>>= 7;
        }
        buf.writeByte(value);
    }

    private record Palette(int bits, int[] entries, int packed) {
        int[] rewrite(ByteBuf in, Map<Integer, AnvilType> placed, JavaAnvilStates states) {
            if (entries != null) {
                boolean relevant = false;
                for (int state : entries) relevant |= states.mayChange(state, !placed.isEmpty());
                if (!relevant) return null;
            }

            int[] changed = null;
            for (int i = 0; i < BLOCK_COUNT; i++) {
                int from = state(in, i);
                int to = states.render(from, !placed.isEmpty() && states.isUndamaged(from) ? placed.get(i) : null);
                if (changed == null && from != to) {
                    changed = new int[BLOCK_COUNT];
                    for (int j = 0; j < i; j++) changed[j] = state(in, j);
                }
                if (changed != null) changed[i] = to;
            }
            return changed;
        }

        private int state(ByteBuf in, int index) {
            if (bits == 0) return entries[0];
            int perWord = Long.SIZE / bits;
            long word = in.getLong(packed + index / perWord * Long.BYTES);
            int value = (int) (word >>> ((index % perWord) * bits)) & ((1 << bits) - 1);
            return entries == null ? value : entries[value];
        }
    }
}
