package crosis47.minecraft.custommcmmoanvils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class JavaAnvilChunkSectionsTest {
    private static final JavaAnvilStates STATES = new JavaAnvilStates(
            new int[] {10, 11, 12, 13}, new int[] {20, 21, 22, 23}, new int[] {30, 31, 32, 33});

    @Test
    void usesFourStatesAndKeepsOrdinaryDamage() {
        for (int direction = 0; direction < 4; direction++) {
            int axis = direction % 2;
            assertEquals(10 + direction, STATES.render(10 + direction, null));
            assertEquals(20 + axis, STATES.render(20 + direction, null));
            assertEquals(30 + axis, STATES.render(30 + direction, null));
            assertEquals(22 + axis, STATES.render(10 + direction, AnvilType.REPAIR));
            assertEquals(32 + axis, STATES.render(10 + direction, AnvilType.SALVAGE));
            assertEquals(30 + axis, STATES.render(30 + direction, AnvilType.SALVAGE));
        }
        assertEquals(0, STATES.render(0, AnvilType.REPAIR));
    }

    @Test
    void promotesUniformSectionOnlyAtRegisteredPosition() {
        var source = Unpooled.buffer();
        var index = JavaAnvilChunkSections.index(5, -12, 7);
        try {
            uniform(source, 10, 3);
            uniform(source, 0, 8);
            byte[] original = bytes(source);
            assertSame(original, JavaAnvilChunkSections.rewrite(original, -1, Map.of(), STATES));
            byte[] changed = JavaAnvilChunkSections.rewrite(original, -1,
                    Map.of(-1, Map.of(index, AnvilType.SALVAGE)), STATES);
            var decoded = Unpooled.wrappedBuffer(changed);
            try {
                decoded.skipBytes(4);
                assertEquals(4, decoded.readUnsignedByte());
                assertEquals(2, decoded.readUnsignedByte());
                assertEquals(10, decoded.readUnsignedByte());
                assertEquals(32, decoded.readUnsignedByte());
                for (int word = 0; word < 256; word++) {
                    long expected = word == index / 16 ? 1L << ((index % 16) * 4) : 0;
                    assertEquals(expected, decoded.readLong());
                }
                assertEquals(0, decoded.readUnsignedByte());
                assertEquals(3, decoded.readUnsignedByte());
                decoded.skipBytes(4);
                assertEquals(0, decoded.readUnsignedByte());
                assertEquals(0, decoded.readUnsignedByte());
                assertEquals(0, decoded.readUnsignedByte());
                assertEquals(8, decoded.readUnsignedByte());
                assertEquals(0, decoded.readableBytes());
            } finally {
                decoded.release();
            }
        } finally {
            source.release();
        }
    }

    @Test
    void canonicalizesAnEntireOrdinarySectionWithoutInventingStations() {
        var source = Unpooled.buffer();
        try {
            uniform(source, 33, 1);
            var decoded = Unpooled.wrappedBuffer(JavaAnvilChunkSections.rewrite(bytes(source), 0, Map.of(), STATES));
            try {
                decoded.skipBytes(4);
                assertEquals(0, decoded.readUnsignedByte());
                assertEquals(31, decoded.readUnsignedByte());
                assertEquals(0, decoded.readUnsignedByte());
                assertEquals(1, decoded.readUnsignedByte());
                assertEquals(0, decoded.readableBytes());
            } finally {
                decoded.release();
            }
        } finally {
            source.release();
        }
    }

    @Test
    void rewritesIndirectPaletteWithoutConvertingAnOrdinaryAnvilToAStation() {
        var source = Unpooled.buffer();
        try {
            source.writeShort(3).writeShort(0).writeByte(4);
            source.writeByte(3).writeByte(0).writeByte(10).writeByte(33);
            source.writeLong(1L | 1L << 4 | 2L << 8);
            for (int i = 1; i < 256; i++) source.writeLong(0);
            source.writeByte(0).writeByte(7);

            var rewritten = JavaAnvilChunkSections.rewrite(bytes(source), 4,
                    Map.of(4, Map.of(0, AnvilType.REPAIR)), STATES);
            var decoded = Unpooled.wrappedBuffer(rewritten);
            try {
                decoded.skipBytes(4);
                assertEquals(4, decoded.readUnsignedByte());
                assertEquals(4, decoded.readUnsignedByte());
                assertEquals(22, decoded.readUnsignedByte());
                assertEquals(10, decoded.readUnsignedByte());
                assertEquals(31, decoded.readUnsignedByte());
                assertEquals(0, decoded.readUnsignedByte());
                assertEquals(0x210L | 0x3333333333333000L, decoded.readLong());
                decoded.skipBytes(255 * Long.BYTES);
                assertEquals(0, decoded.readUnsignedByte());
                assertEquals(7, decoded.readUnsignedByte());
                assertEquals(0, decoded.readableBytes());
            } finally {
                decoded.release();
            }
        } finally {
            source.release();
        }
    }

    @Test
    void rewritesDirectPaletteStatesByPosition() {
        var source = Unpooled.buffer();
        try {
            source.writeShort(4096).writeShort(0).writeByte(16);
            source.writeLong(13L | 32L << 16 | 10L << 32 | 45L << 48);
            for (int i = 1; i < 1024; i++) source.writeLong(0);
            source.writeByte(0).writeByte(7);
            var rewritten = JavaAnvilChunkSections.rewrite(bytes(source), 4,
                    Map.of(4, Map.of(0, AnvilType.REPAIR)), STATES);
            var decoded = Unpooled.wrappedBuffer(rewritten);
            try {
                decoded.skipBytes(4);
                assertEquals(16, decoded.readUnsignedByte());
                assertEquals(23L | 30L << 16 | 10L << 32 | 45L << 48, decoded.readLong());
                decoded.skipBytes(1023 * Long.BYTES);
                assertEquals(0, decoded.readUnsignedByte());
                assertEquals(7, decoded.readUnsignedByte());
            } finally {
                decoded.release();
            }
        } finally {
            source.release();
        }
    }

    private static void uniform(ByteBuf target, int block, int biome) {
        target.writeShort(4096).writeShort(0);
        target.writeByte(0).writeByte(block);
        target.writeByte(0).writeByte(biome);
    }

    private static byte[] bytes(ByteBuf buf) {
        byte[] result = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), result);
        return result;
    }
}
