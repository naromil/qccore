package com.qccore.core.plan;

import com.qccore.core.qc.BlockChoice;
import com.qccore.core.qc.District;
import com.qccore.core.qc.Roles;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Road level changes (T35 picks 4 and 5): a street climbs to the street one layer up. */
class RoadStairsTest {

    static BlockChoice street(boolean flight) {
        BlockChoice road = new BlockChoice(Roles.ROAD);
        for (int lane = 1; lane <= 4; lane++) {
            road.set("floor" + lane, "minecraft:lane" + lane);
        }
        road.set("over1", "minecraft:hedge");
        if (flight) {
            road.set("flight", "minecraft:road_stairs");
        }
        return road;
    }

    @SuppressWarnings("unchecked")
    static Set<BlockPos> walk(Map<BlockPos, String> b, BlockPos start, int maxY) throws Exception {
        Class<?> test = Class.forName("com.qccore.core.qc.StairsTest");
        Method walk = test.getDeclaredMethod("walk", Map.class, BlockPos.class, int.class);
        walk.setAccessible(true);
        return (Set<BlockPos>) walk.invoke(null, b, start, maxY);
    }

    private static long steps(Map<BlockPos, String> b) {
        return b.values().stream().filter(s -> s.startsWith("minecraft:road_stairs") && s.contains("half=bottom")).count();
    }

    @Test
    void aStreetClimbsToTheStreetAheadOneLayerUpAndRunsOnUnderIt() throws Exception {
        QcPlan plan = new QcPlan();
        plan.styles().put("street", street(true));
        for (int x = 0; x <= 3; x++) {
            plan.roads().put(new Cell(x, 1, 0), "street");
        }
        for (int x = 3; x <= 5; x++) {
            plan.roads().put(new Cell(x, 2, 0), "street");
        }
        District.Result result = District.build(plan);
        assertTrue(result.problems().isEmpty(), result.problems().toString());
        Map<BlockPos, String> b = result.blocks();
        assertEquals(24, steps(b), "one stair cell: eight steps, 3 wide");
        // cell (2, 1, 0) climbs east in lanes 5-7 (z 5..7): the first step on the mouth behind (x 16), the
        // eighth at x 23 leaning on the upper street's mouth paving at x 24, y 16
        for (int z = 5; z <= 7; z++) {
            assertTrue(b.get(new BlockPos(16, 9, z)).startsWith("minecraft:road_stairs[facing=east,half=bottom"));
            assertTrue(b.get(new BlockPos(23, 16, z)).startsWith("minecraft:road_stairs[facing=east,half=bottom"));
            assertTrue(b.get(new BlockPos(24, 16, z)).startsWith("minecraft:lane"), "the upper street opens its mouth");
        }
        Set<BlockPos> reach = walk(b, new BlockPos(4, 9, 4), 40);
        assertTrue(reach.stream().anyMatch(p -> p.getY() == 17 && p.getX() >= 32), "the upper street is reachable");
        assertTrue(reach.contains(new BlockPos(30, 9, 2)), "lanes 1-4 run on level under the upper street");
        assertTrue(result.notes().stream().noneMatch(n -> n.contains("no stair")), result.notes().toString());
        // the top steps climb into the cell over the stair cell (y 16..), which no road headroom reaches:
        // their headroom and the exit are cleared in the world too (a hillside would wall them in)
        for (int z = 5; z <= 7; z++) {
            for (int y = 17; y <= 19; y++) {
                assertTrue(result.cleared().contains(new BlockPos(23, y, z)), "headroom over the top step at y " + y);
            }
            assertTrue(result.cleared().contains(new BlockPos(20, 16, z)), "the plane over step 5, under steps 6-8");
            assertFalse(result.cleared().contains(new BlockPos(23, 16, z)), "the top step itself is placed");
        }
    }

    private static QcPlan climb() {
        QcPlan plan = new QcPlan();
        plan.styles().put("street", street(true));
        for (int x = 0; x <= 3; x++) {
            plan.roads().put(new Cell(x, 1, 0), "street");
        }
        for (int x = 3; x <= 5; x++) {
            plan.roads().put(new Cell(x, 2, 0), "street");
        }
        return plan;
    }

    @Test
    void aStairCellCanTakeLanesOneToThreeOrBeKeptLevel() throws Exception {
        // #83 pick 3: lanes 1-3 instead of 5-7
        QcPlan low = climb();
        assertTrue(low.setRoadStair(new Cell(2, 1, 0), RoadStair.of(false, RoadStair.SIDE_LOW, 0)));
        Map<BlockPos, String> b = District.build(low).blocks();
        assertEquals(24, steps(b));
        for (int z = 1; z <= 3; z++) {
            assertTrue(b.get(new BlockPos(16, 9, z)).startsWith("minecraft:road_stairs[facing=east,half=bottom"), "z " + z);
        }
        assertFalse(b.getOrDefault(new BlockPos(16, 9, 6), "").startsWith("minecraft:road_stairs"));
        Set<BlockPos> reach = walk(b, new BlockPos(4, 9, 6), 40);
        assertTrue(reach.stream().anyMatch(p -> p.getY() == 17 && p.getX() >= 32), "the upper street is reachable");

        // never on the stair cell: the pair is linked by the next cell instead, a switchback under the upper street
        QcPlan never = climb();
        never.setRoadStair(new Cell(2, 1, 0), RoadStair.of(true, 0, 0));
        Map<BlockPos, String> moved = District.build(never).blocks();
        assertEquals(12, steps(moved), "a switchback instead");
        assertTrue(moved.keySet().stream().noneMatch(p -> p.getX() > 16 && p.getX() < 24 && p.getY() > 8
                && moved.get(p).startsWith("minecraft:road_stairs")), "nothing climbs in the cell set to never");
        // never on both: no stair, and the note says why
        never.setRoadStair(new Cell(3, 1, 0), RoadStair.of(true, 0, 0));
        District.Result result = District.build(never);
        assertEquals(0, steps(result.blocks()));
        assertTrue(result.notes().stream().anyMatch(n -> n.contains("set to never")), result.notes().toString());

        // only a straight stair wanted under the stacked cell, only a switchback on the stair cell: none
        QcPlan kind = climb();
        kind.setRoadStair(new Cell(2, 1, 0), RoadStair.of(false, 0, RoadStair.SWITCHBACK));
        kind.setRoadStair(new Cell(3, 1, 0), RoadStair.of(false, 0, RoadStair.STRAIGHT));
        District.Result kinds = District.build(kind);
        assertEquals(0, steps(kinds.blocks()));
        assertTrue(kinds.notes().stream().anyMatch(n -> n.contains("gets no stair here (set to switchback;")
                || n.contains("gets no stair here (set to straight;")), "the note says the kind is why: " + kinds.notes());
        // straight alone under a stacked street (no stair cell ahead to fall back on): the note names the kind
        QcPlan straight = new QcPlan();
        straight.styles().put("street", street(true));
        for (int x = 0; x <= 2; x++) {
            straight.roads().put(new Cell(x, 1, 0), "street");
            straight.roads().put(new Cell(x, 2, 0), "street");
            straight.setRoadStair(new Cell(x, 1, 0), RoadStair.of(false, 0, RoadStair.STRAIGHT));
        }
        District.Result stacked = District.build(straight);
        assertEquals(0, steps(stacked.blocks()));
        assertTrue(stacked.notes().stream().anyMatch(n -> n.contains("set to straight; a street right above needs a switchback")),
                stacked.notes().toString());
        // the same stacked streets left automatic get their switchback and no note
        for (int x = 0; x <= 2; x++) {
            straight.setRoadStair(new Cell(x, 1, 0), RoadStair.of(false, 0, 0));
        }
        District.Result auto = District.build(straight);
        assertTrue(steps(auto.blocks()) > 0, "a switchback under the stacked street");
        assertTrue(auto.notes().stream().noneMatch(n -> n.contains("no stair")), auto.notes().toString());
    }

    @Test
    void stairSettingsTravelWithThePlan() {
        QcPlan plan = climb();
        Cell cell = new Cell(2, 1, 0);
        int value = RoadStair.of(false, RoadStair.SIDE_LOW, RoadStair.STRAIGHT);
        plan.setRoadStair(cell, value);
        assertFalse(plan.setRoadStair(new Cell(9, 1, 9), value), "no road there");
        assertEquals(value, com.qccore.core.nbt.PlanCodec.fromNbt(com.qccore.core.nbt.PlanCodec.toNbt(plan)).roadStair(cell));
        assertEquals(value, plan.copy().roadStair(cell));
        assertEquals(value, plan.transformed(1, false, false, 0, 0, 0).roadStairs().values().iterator().next(), "a turn keeps the side");
        assertEquals(RoadStair.of(false, RoadStair.SIDE_HIGH, RoadStair.STRAIGHT),
                plan.transformed(0, true, false, 0, 0, 0).roadStairs().values().iterator().next(), "a mirror swaps it");
        assertEquals("lanes 1-3 · straight", RoadStair.describe(value));
    }

    @Test
    void anErasedRoadTakesItsStairSettingWithIt() {
        QcPlan plan = climb();
        Cell cell = new Cell(2, 1, 0);
        plan.setRoadStair(cell, RoadStair.of(true, 0, 0));
        String style = plan.roads().get(cell);
        assertEquals(style, plan.removeRoad(cell));
        assertTrue(plan.roadStairs().isEmpty());
        plan.roads().put(cell, style);
        assertEquals(0, plan.roadStair(cell), "a road laid again starts automatic");

        // a merged unit over a road cell drops the road and its setting too
        plan.setRoadStair(cell, RoadStair.of(true, 0, 0));
        QcPlan unit = new QcPlan();
        unit.addUnit(cell, "a");
        plan.merge(unit);
        assertTrue(plan.roadStairs().isEmpty());
    }

    @Test
    void aStreetStackedOverAnotherIsReachedByASwitchbackBesideALevelLane() throws Exception {
        QcPlan plan = new QcPlan();
        plan.styles().put("street", street(true));
        for (int x = 0; x <= 2; x++) {
            plan.roads().put(new Cell(x, 1, 0), "street");
            plan.roads().put(new Cell(x, 2, 0), "street");
        }
        District.Result result = District.build(plan);
        assertTrue(result.problems().isEmpty(), result.problems().toString());
        Map<BlockPos, String> b = result.blocks();
        assertEquals(12, steps(b), "two runs of three steps, 2 wide: one switchback for the pair of streets");
        // the well in the upper paving over the second run
        for (int x = 3; x <= 5; x++) {
            for (int z = 4; z <= 5; z++) {
                assertFalse(b.containsKey(new BlockPos(x, 16, z)), "well at " + x + ", " + z);
                assertTrue(result.cleared().contains(new BlockPos(x, 16, z)), "the well is cleared in the world at " + x + ", " + z);
            }
        }
        // the 3-wide level lane beside it (z 1..3) stays open at walk height through the cell
        for (int x = 1; x <= 7; x++) {
            for (int z = 1; z <= 3; z++) {
                assertFalse(b.containsKey(new BlockPos(x, 9, z)) && !b.get(new BlockPos(x, 9, z)).contains("hedge"),
                        "lane at " + x + ", " + z);
            }
        }
        Set<BlockPos> reach = walk(b, new BlockPos(12, 9, 4), 40);
        assertTrue(reach.stream().anyMatch(p -> p.getY() == 17), "the stacked street is reachable");
    }

    @Test
    void aLevelChangeWithoutAFlightBlockAsksForIt() {
        QcPlan plan = new QcPlan();
        plan.styles().put("street", street(false));
        for (int x = 0; x <= 2; x++) {
            plan.roads().put(new Cell(x, 1, 0), "street");
            plan.roads().put(new Cell(x, 2, 0), "street");
        }
        District.Result result = District.build(plan);
        assertTrue(result.missing().getOrDefault("street", Set.of()).contains("flight"), result.missing().toString());
        // a level street alone needs no flight
        QcPlan flat = new QcPlan();
        flat.styles().put("street", street(false));
        flat.roads().put(new Cell(0, 1, 0), "street");
        flat.roads().put(new Cell(1, 1, 0), "street");
        assertFalse(District.build(flat).missing().getOrDefault("street", Set.of()).contains("flight"));
    }
}
