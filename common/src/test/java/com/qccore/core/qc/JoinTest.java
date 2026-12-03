package com.qccore.core.qc;

import com.qccore.core.plan.Cell;
import com.qccore.core.plan.Join;
import com.qccore.core.plan.QcPlan;
import com.qccore.core.plan.Surroundings;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A new part of a building rebuilds the standing parts of the same design it touches (T17). */
class JoinTest {

    /** The 3x1 house of {@link DistrictTest#house} with its east column of cells left out. */
    private static QcPlan westPart() {
        QcPlan plan = DistrictTest.house("house", 3, 1, 2);
        plan.removeUnit(new Cell(2, 1, 0));
        plan.removeUnit(new Cell(2, 2, 0));
        plan.pruneBuildings();
        return plan;
    }

    private static Surroundings standing(int signature, Cell... cells) {
        Map<Cell, Surroundings.Part> parts = new java.util.LinkedHashMap<>();
        for (Cell cell : cells) {
            parts.put(cell, new Surroundings.Part(signature, 0, 0));
        }
        return new Surroundings(Set.of(), Map.of(), Set.of(cells), parts);
    }

    @Test
    void theSignatureFollowsTheDesignAndItsBlocks() {
        QcPlan a = DistrictTest.house("house", 2, 1, 1);
        QcPlan b = DistrictTest.house("house", 3, 1, 2);
        int sig = Join.signature(a, "A");
        assertNotEquals(0, sig);
        assertEquals(sig, Join.signature(b, "A"), "the cells don't count, only the design");
        b.styles().get("s").set("wall", "minecraft:stone");
        assertNotEquals(sig, Join.signature(b, "A"), "another wall block is another design");
        assertEquals(0, Join.signature(a, "Z"));
    }

    @Test
    void aNewPartBuildsAsIfBothWereBuiltTogether() {
        QcPlan west = westPart();
        QcPlan whole = DistrictTest.house("house", 3, 1, 2);
        Surroundings around = standing(Join.signature(west, "A"), new Cell(2, 1, 0), new Cell(2, 2, 0));

        QcPlan joined = Join.join(west, around);
        assertEquals(Set.of(new Cell(2, 1, 0), new Cell(2, 2, 0)), Join.joined(west, joined));
        assertEquals("A", joined.building(new Cell(2, 2, 0)));
        assertEquals(District.build(whole).blocks(), District.build(joined, around).blocks());
        assertTrue(west.unitBuildings().size() == 4, "the player's plan itself is left as it was");
    }

    @Test
    void aJoinedPartKeepsItsRecordedDoorsAndRoom() {
        QcPlan west = westPart();
        int sig = Join.signature(west, "A");
        Map<Cell, Surroundings.Part> parts = new java.util.LinkedHashMap<>();
        parts.put(new Cell(2, 1, 0), new Surroundings.Part(sig, 0, 0, com.qccore.core.plan.PartDesign.of(west, "A"), 0b0100, null));
        parts.put(new Cell(2, 2, 0), new Surroundings.Part(sig, 0, 0, com.qccore.core.plan.PartDesign.of(west, "A"), 0, QcPlan.FLOORLESS));
        Surroundings around = new Surroundings(Set.of(), Map.of(), parts.keySet(), parts);
        QcPlan joined = Join.join(west, around);
        assertEquals(0b0100, joined.doors().get(new Cell(2, 1, 0)));
        assertEquals(QcPlan.FLOORLESS, joined.room(new Cell(2, 2, 0)));
    }

    @Test
    void aBuildingTakenBackAndRedesignedIsTakenDownAsItStood() {
        // the whole house stands with its design recorded; the plan holds the same cells as another design
        QcPlan stood = DistrictTest.house("house", 3, 1, 2);
        int sig = Join.signature(stood, "A");
        Map<Cell, Surroundings.Part> parts = new java.util.LinkedHashMap<>();
        for (Cell cell : stood.unitBuildings().keySet()) {
            parts.put(cell, new Surroundings.Part(sig, 0, 0, com.qccore.core.plan.PartDesign.of(stood, "A"), 0, null));
        }
        Surroundings around = new Surroundings(Set.of(), Map.of(), parts.keySet(), parts);
        QcPlan changed = stood.copy();
        changed.styles().get("s").set("wall", "minecraft:stone");
        Set<Cell> rebuilt = Join.rebuilt(changed, Join.join(changed, around), around);
        assertEquals(stood.unitBuildings().keySet(), rebuilt);
        // alone = what stands, i.e. the recorded design, not the plan's changed one
        assertEquals(District.build(Join.alone(stood, rebuilt)).blocks(),
                District.build(Join.alone(changed, rebuilt, around)).blocks());
        assertNotEquals(District.build(Join.alone(changed, rebuilt)).blocks(),
                District.build(Join.alone(changed, rebuilt, around)).blocks(), "not the plan's new design");
    }

    @Test
    void takeBackBringsTheWholeConnectedBuildingWithItsTweaks() {
        QcPlan stood = DistrictTest.house("house", 3, 1, 2);
        int sig = Join.signature(stood, "A");
        com.qccore.core.plan.PartDesign design = com.qccore.core.plan.PartDesign.of(stood, "A");
        Map<Cell, Surroundings.Part> parts = new java.util.LinkedHashMap<>();
        for (Cell cell : stood.unitBuildings().keySet()) {
            parts.put(cell, new Surroundings.Part(sig, 0b0010, 0, design, 0, cell.x() == 1 && cell.layer() == 1 ? QcPlan.FLOORLESS : null));
        }
        parts.put(new Cell(9, 1, 0), new Surroundings.Part(sig, 0, 0, design, 0, null)); // same design, not connected
        Surroundings around = new Surroundings(Set.of(), Map.of(), parts.keySet(), parts);

        QcPlan plan = new QcPlan();
        String key = Join.takeBack(plan, around, new Cell(2, 2, 0));
        assertEquals("A", key);
        assertEquals(stood.unitBuildings().keySet(), plan.unitBuildings().keySet());
        assertEquals(QcPlan.FLOORLESS, plan.room(new Cell(1, 1, 0)));
        assertEquals(sig, Join.signature(plan, key), "same style name and blocks: the design (and its joins) unchanged");

        // a plan whose style of that name holds other blocks gets a numbered copy
        QcPlan other = new QcPlan();
        other.styles().put("s", new BlockChoice(Roles.BUILDING));
        String key2 = Join.takeBack(other, around, new Cell(0, 1, 0));
        assertEquals("s 2", other.buildings().get(key2).style);
        assertEquals(design.style(), other.styles().get("s 2"));

        assertEquals(null, Join.takeBack(new QcPlan(), standing(sig, new Cell(0, 1, 0)), new Cell(0, 1, 0)),
                "no recorded design, nothing to take back");
    }

    @Test
    void anotherDesignStillStands() {
        QcPlan west = westPart();
        Surroundings around = standing(Join.signature(west, "A") + 1, new Cell(2, 1, 0), new Cell(2, 2, 0));
        assertSame(west, Join.join(west, around));
    }

    @Test
    void onlyTouchingPartsJoinButAWholeConnectedPartDoes() {
        QcPlan west = westPart();
        int sig = Join.signature(west, "A");
        // (5,1,0) is cells away: not touching. (2,1,0) touches and (3,1,0) hangs off it.
        Surroundings around = standing(sig, new Cell(5, 1, 0), new Cell(2, 1, 0), new Cell(3, 1, 0));
        Set<Cell> joined = Join.joined(west, Join.join(west, around));
        assertEquals(Set.of(new Cell(2, 1, 0), new Cell(3, 1, 0)), joined);
    }

    @Test
    void aPartAboveJoinsAndAPlannedRoadCellIsNeverTaken() {
        QcPlan low = DistrictTest.house("house", 2, 1, 1);
        int sig = Join.signature(low, "A");
        // the house plan has its street at z = 1
        Surroundings around = standing(sig, new Cell(0, 2, 0), new Cell(0, 1, 1));
        assertEquals(Set.of(new Cell(0, 2, 0)), Join.joined(low, Join.join(low, around)));
    }

    @Test
    void scannedBuildingsWithoutADesignNeverJoin() {
        QcPlan west = westPart();
        Surroundings around = new Surroundings(Set.of(), Map.of(), Set.of(new Cell(2, 1, 0)));
        assertSame(west, Join.join(west, around));
    }
}
