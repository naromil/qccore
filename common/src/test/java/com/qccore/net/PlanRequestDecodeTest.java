package com.qccore.net;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The reassembled plan request is inflated under a size budget: a real request reads back intact,
 * a small gzip stream that inflates far past the budget is refused instead of filling the heap.
 */
class PlanRequestDecodeTest {

    @Test
    void ordinaryRequestRoundTrips() throws IOException {
        CompoundTag request = new CompoundTag();
        request.putString("action", "apply");
        request.putIntArray("anchor", new int[] {1, 64, -3});
        request.put("plan", new CompoundTag());

        CompoundTag decoded = QcServerNetworking.decode(gzip(request));

        assertEquals("apply", decoded.getString("action"));
        assertArrayEquals(new int[] {1, 64, -3}, decoded.getIntArray("anchor"));
    }

    @Test
    void inflationBombIsRefused() throws IOException {
        // 64 MiB of zeros compresses to well under a single 30000-byte chunk
        CompoundTag bomb = new CompoundTag();
        bomb.putByteArray("payload", new byte[64 * 1024 * 1024]);
        byte[] compressed = gzip(bomb);

        assertEquals(true, compressed.length < 256 * 30000, "the bomb must fit in a legal transfer");
        assertThrows(RuntimeException.class, () -> QcServerNetworking.decode(compressed));
    }

    private static byte[] gzip(CompoundTag tag) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag, out);
        return out.toByteArray();
    }

    @Test
    void requestFromAnotherDimensionIsRefused() {
        ResourceLocation nether = new ResourceLocation("minecraft", "the_nether");
        CompoundTag request = new CompoundTag();
        request.putString("action", "apply");
        assertNull(QcServerNetworking.elsewhere(request, nether), "a request without a dimension is not checked");

        request.putString("dimension", "minecraft:the_nether");
        assertNull(QcServerNetworking.elsewhere(request, nether));

        request.putString("dimension", "minecraft:overworld");
        String refused = QcServerNetworking.elsewhere(request, nether);
        assertTrue(refused != null && refused.contains("minecraft:overworld"), String.valueOf(refused));
    }
}
