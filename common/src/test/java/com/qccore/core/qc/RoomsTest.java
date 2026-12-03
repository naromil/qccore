package com.qccore.core.qc;

import com.qccore.core.nbt.PlanCodec;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.QcPlan;
import java.util.Map;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bigger rooms, ported from qckit's {@code test_rooms.py} (T60/T61): floorless units (a room 2+
 * storeys high, framework kept), hollow cells (no unit, so no post in the middle of a big room) and a
 * hollow opening straight up into its roof. The hall is 5 x 5 cells on layers 1-3 with a road south,
 * so qckit's coordinates shift by one cell: its (28, y, 28) is (20, y, 20) here.
 */
class RoomsTest {

    private static final String FLOOR = "minecraft:floor_block";
    private static final String FRAME = "minecraft:frame_block";

    private static QcPlan hall(String roof) {
        QcPlan plan = DistrictTest.house("hall", 5, 5, 3);
        plan.buildings().get("A").options.put("roof", roof);
        return plan;
    }

    /** The middle 3 x 3 of the hall on layers {@code lo..hi}. */
    private static void middle(QcPlan plan, int lo, int hi, String kind) {
        for (int x = 1; x <= 3; x++) {
            for (int z = 1; z <= 3; z++) {
                for (int s = lo; s <= hi; s++) {
                    assertTrue(plan.setRoom(new Cell(x, s, z), kind));
                }
            }
        }
    }

    private static District.Result clean(QcPlan plan) {
        District.Result result = District.build(plan);
        assertTrue(result.problems().isEmpty(), result.problems().toString());
        assertTrue(result.notes().stream().noneMatch(n -> n.contains("not reachable") || n.contains("hollow")
                || n.contains("floorless") || n.contains("no stair up")), result.notes().toString());
        return result;
    }

    private static String at(Map<BlockPos, String> b, int x, int y, int z) {
        String s = b.get(new BlockPos(x, y, z));
        return s == null ? "" : s;
    }

    @Test
    void floorlessUnitsDropTheFloorAndKeepTheFramework() {
        QcPlan plan = hall("hip");
        middle(plan, 2, 3, QcPlan.FLOORLESS);
        Map<BlockPos, String> b = clean(plan).blocks();
        for (int y : new int[]{16, 24}) {
            assertNotEquals(FLOOR, at(b, 20, y, 20), "no floor between storeys in the middle at y " + y);
        }
        assertEquals(FLOOR, at(b, 20, 8, 20), "the room's floor stays");
        assertEquals(FLOOR, at(b, 20, 32, 20), "the room's ceiling stays");
        assertEquals(FLOOR, at(b, 4, 16, 4), "the ring keeps its floors");
        for (int y = 9; y < 32; y++) {
            assertEquals(FRAME, BlockStr.base(at(b, 16, y, 16)), "every post still stands, y " + y);
        }
        assertTrue(at(b, 8, 17, 20).contains("oak_fence"), "the gallery's rail: " + at(b, 8, 17, 20));
    }

    @Test
    void aBulkHollowRoofBoxEqualsTheHollowsUnderAHollowRoofTop() {
        // #106: one box over the middle 3x3 of layers 2..3 with "hollow · roof" = hollow on 2, hollow_roof on 3
        QcPlan bulk = hall("hip");
        java.util.Set<Cell> box = new java.util.LinkedHashSet<>();
        for (int x = 1; x <= 3; x++) {
            for (int z = 1; z <= 3; z++) {
                for (int s = 2; s <= 3; s++) {
                    box.add(new Cell(x, s, z));
                }
            }
        }
        assertEquals(18, bulk.setRooms(box, QcPlan.HOLLOW_ROOF));
        assertEquals(QcPlan.HOLLOW, bulk.room(new Cell(2, 2, 2)));
        assertEquals(QcPlan.HOLLOW_ROOF, bulk.room(new Cell(2, 3, 2)));
        QcPlan byHand = hall("hip");
        middle(byHand, 2, 2, QcPlan.HOLLOW);
        middle(byHand, 3, 3, QcPlan.HOLLOW_ROOF);
        assertEquals(clean(byHand).blocks(), clean(bulk).blocks());
        assertEquals(0, bulk.setRooms(box, QcPlan.HOLLOW_ROOF), "nothing changes the second time");
        assertEquals(18, bulk.setRooms(box, null), "and back to units");
    }

    @Test
    void hollowCellsLeaveNoPostInsideTheRoom() {
        QcPlan plan = hall("hip");
        middle(plan, 1, 3, QcPlan.HOLLOW);
        Map<BlockPos, String> b = clean(plan).blocks();
        for (int[] c : new int[][]{{16, 16}, {16, 24}, {24, 16}, {24, 24}}) {
            for (int y = 9; y < 32; y++) {
                assertFalse(b.containsKey(new BlockPos(c[0], y, c[1])), "nothing at " + c[0] + "," + y + "," + c[1]);
            }
            assertEquals(FLOOR, at(b, c[0], 8, c[1]), "the floor runs over the joints");
            assertEquals(FLOOR, at(b, c[0], 32, c[1]), "the ceiling runs over the joints");
        }
        for (int y = 9; y < 32; y++) {
            assertEquals(FRAME, BlockStr.base(at(b, 8, y, 8)), "the ring's inner posts stand, y " + y);
        }
        assertTrue(at(b, 8, 17, 20).contains("oak_fence"), "the gallery's rail: " + at(b, 8, 17, 20));
        assertTrue(at(b, 20, 31, 20).contains("lantern"), "a light hangs under the room's ceiling");
    }

    @Test
    void aLanternOverAHollowOpensOntoItAndIsReached() {
        QcPlan plan = hall("hip");
        middle(plan, 1, 3, QcPlan.HOLLOW);
        for (int s = 4; s <= 5; s++) {
            plan.addUnit(new Cell(2, s, 2), "A");
            plan.setRoom(new Cell(2, s, 2), QcPlan.FLOORLESS);
        }
        Map<BlockPos, String> b = clean(plan).blocks();
        for (int y : new int[]{32, 40}) {
            assertNotEquals(FLOOR, at(b, 20, y, 20), "open through the lantern at y " + y);
        }
        assertEquals(FLOOR, at(b, 20, 48, 20), "the lantern's ceiling");
        assertEquals("minecraft:beam_block", BlockStr.base(at(b, 20, 32, 16)), "the beams round the opening");
        assertFalse(at(b, 20, 31, 20).contains("lantern"), "nothing hangs from the open plane");
    }

    @Test
    void aHollowOpenToTheOutsideOrAFloorlessGroundUnitStaysAUnit() {
        QcPlan open = hall("hip");
        open.setRoom(new Cell(2, 1, 0), QcPlan.HOLLOW);
        District.Result result = District.build(open);
        assertTrue(result.notes().stream().anyMatch(n -> n.contains("open to the")), result.notes().toString());
        assertEquals(District.build(hall("hip")).blocks(), result.blocks(), "kept as an ordinary unit");

        QcPlan ground = hall("hip");
        ground.setRoom(new Cell(2, 1, 2), QcPlan.FLOORLESS);
        District.Result g = District.build(ground);
        assertTrue(g.notes().stream().anyMatch(n -> n.contains("nothing under") || n.contains("no unit or hollow under")),
                g.notes().toString());
        assertEquals(District.build(hall("hip")).blocks(), g.blocks());
    }

    // -- the roof straight over a hollow (T61) ------------------------------------------------

    @Test
    void aHollowOpensIntoAPitchedRoof() {
        QcPlan plan = hall("hip");
        middle(plan, 1, 2, QcPlan.HOLLOW);
        middle(plan, 3, 3, QcPlan.HOLLOW_ROOF);
        Map<BlockPos, String> b = clean(plan).blocks();
        for (int[] c : new int[][]{{20, 20}, {16, 16}, {12, 20}}) {
            assertNotEquals(FLOOR, at(b, c[0], 32, c[1]), "no ceiling of its own at " + c[0] + "," + c[1]);
        }
        assertEquals("minecraft:beam_block", BlockStr.base(at(b, 8, 32, 20)), "the ring's beam frames the opening");
        assertEquals(FLOOR, at(b, 4, 32, 4), "the ring keeps its own ceilings");
        int roof = Integer.MAX_VALUE;
        for (int y = 32; y < 60; y++) {
            String s = at(b, 20, y, 20);
            if (!s.isEmpty() && !s.contains("chain")) {
                roof = y;
                break;
            }
        }
        assertTrue(roof > 34 && roof < 60, "the roof is the room's top: " + roof);
        assertTrue(at(b, 20, roof - 1, 20).contains("chain"), "a chain hangs from the roof");
        assertTrue(at(b, 20, 31, 20).contains("lantern"), "where a ceiling light would hang");
    }

    @Test
    void aFlatRoofsDeckIsTheHollowsOneCeiling() {
        QcPlan plan = hall("flat");
        middle(plan, 1, 2, QcPlan.HOLLOW);
        middle(plan, 3, 3, QcPlan.HOLLOW_ROOF);
        Map<BlockPos, String> b = clean(plan).blocks();
        for (int[] c : new int[][]{{20, 20}, {16, 16}, {16, 20}}) {
            assertEquals("minecraft:deck_block", at(b, c[0], 32, c[1]), "the deck, over the joints too");
        }
        assertFalse(b.values().stream().anyMatch(s -> s.contains("chain")));
    }

    @Test
    void hollowRoofPerCellAndNoRoofKeepTheCeiling() {
        QcPlan plan = hall("hip");
        middle(plan, 1, 3, QcPlan.HOLLOW);
        plan.setRoom(new Cell(2, 3, 2), QcPlan.HOLLOW_ROOF);
        Map<BlockPos, String> b = clean(plan).blocks();
        assertNotEquals(FLOOR, at(b, 20, 32, 20));
        assertEquals(FLOOR, at(b, 12, 32, 12));

        QcPlan none = hall("none");
        middle(none, 1, 2, QcPlan.HOLLOW);
        middle(none, 3, 3, QcPlan.HOLLOW_ROOF);
        assertEquals(FLOOR, at(District.build(none).blocks(), 20, 32, 20));
    }

    @Test
    void roomsTravelWithThePlan() {
        QcPlan plan = hall("hip");
        assertTrue(plan.setRoom(new Cell(2, 2, 2), QcPlan.FLOORLESS));
        assertFalse(plan.setRoom(new Cell(2, 2, 2), QcPlan.FLOORLESS), "no change");
        assertFalse(plan.setRoom(new Cell(2, 2, 2), "sky"), "unknown kinds are refused");
        assertFalse(plan.setRoom(new Cell(9, 1, 9), QcPlan.HOLLOW), "no unit there");
        plan.setRoom(new Cell(1, 1, 1), QcPlan.HOLLOW_ROOF);

        QcPlan back = PlanCodec.fromNbt(PlanCodec.toNbt(plan));
        assertEquals(plan.rooms(), back.rooms());
        assertEquals(QcPlan.FLOORLESS, plan.copy().room(new Cell(2, 2, 2)));
        assertEquals(QcPlan.HOLLOW_ROOF, plan.transformed(1, false, false, 0, 0, 0).rooms().values().stream()
                .filter(QcPlan.HOLLOW_ROOF::equals).findFirst().orElse(null));
        QcPlan merged = new QcPlan();
        merged.merge(plan);
        assertEquals(plan.rooms(), merged.rooms());

        plan.removeUnit(new Cell(2, 2, 2));
        assertNull(plan.room(new Cell(2, 2, 2)));
        assertTrue(plan.setRoom(new Cell(1, 1, 1), null));
        assertTrue(plan.rooms().isEmpty());
    }
}
