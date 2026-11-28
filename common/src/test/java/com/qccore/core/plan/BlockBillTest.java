package com.qccore.core.plan;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The survival bill: counts add up, the shortfall leads with what is most missing, the summary stays one line. */
class BlockBillTest {

    @Test
    void countsOfTheSameItemAddUpAndZeroIsIgnored() {
        BlockBill bill = new BlockBill();
        bill.add("minecraft:bricks", 3);
        bill.add("minecraft:bricks", 2);
        bill.add("minecraft:glass", 0);
        assertEquals(Map.of("minecraft:bricks", 5), bill.need());
        assertEquals(5, bill.total());
    }

    @Test
    void missingIsWhatTheInventoryLacksMostMissingFirst() {
        BlockBill bill = new BlockBill();
        bill.add("minecraft:bricks", 40);
        bill.add("minecraft:glass", 6);
        bill.add("minecraft:oak_door", 2);
        bill.add("minecraft:lantern", 6);
        Map<String, Integer> missing = bill.missing(Map.of("minecraft:bricks", 10, "minecraft:oak_door", 2, "minecraft:lantern", 1));
        assertEquals(List.of("minecraft:bricks", "minecraft:glass", "minecraft:lantern"), List.copyOf(missing.keySet()));
        assertEquals(30, missing.get("minecraft:bricks"));
        assertEquals(6, missing.get("minecraft:glass"));
        assertEquals(5, missing.get("minecraft:lantern"));
    }

    @Test
    void enoughOfEverythingMissesNothing() {
        BlockBill bill = new BlockBill();
        bill.add("minecraft:bricks", 4);
        assertTrue(bill.missing(Map.of("minecraft:bricks", 64)).isEmpty());
    }

    @Test
    void theSummaryNamesTheFirstFewAndCountsTheRest() {
        BlockBill bill = new BlockBill();
        for (int i = 1; i <= 6; i++) {
            bill.add("minecraft:b" + i, 10 * i);
        }
        Map<String, Integer> missing = bill.missing(Map.of());
        String line = BlockBill.summary(missing, BlockBill.SHOWN, id -> id.substring("minecraft:".length()));
        assertEquals("60 b6, 50 b5, 40 b4, 30 b3 (+2 more kinds)", line);
        assertEquals("60 b6 (+5 more kinds)", BlockBill.summary(missing, 1, id -> id.substring(10)));
        bill = new BlockBill();
        bill.add("minecraft:x", 1);
        bill.add("minecraft:y", 1);
        assertEquals("1 x (+1 more kind)", BlockBill.summary(bill.missing(Map.of()), 1, id -> id.substring(10)));
    }
}
