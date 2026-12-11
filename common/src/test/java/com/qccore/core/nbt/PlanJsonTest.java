package com.qccore.core.nbt;

import com.qccore.core.UnitSide;
import com.qccore.core.plan.BuildingSpec;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.QcPlan;
import com.qccore.core.plan.RoadStair;
import com.qccore.core.qc.BlockChoice;
import com.qccore.core.qc.Roles;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shared plan file (review #130): PlanCodec as JSON, versioned, read back the same. */
class PlanJsonTest {

    static QcPlan sample() {
        QcPlan plan = new QcPlan();
        plan.buildings().put("b", new BuildingSpec("hall", "stone"));
        plan.buildings().put("a", new BuildingSpec("house", "brick"));
        plan.buildings().get("a").options.put("roof", "gable");
        for (int x = 0; x < 3; x++) {
            plan.addUnit(new Cell(x, 1, 0), x < 2 ? "a" : "b");
        }
        plan.addUnit(new Cell(0, 2, 0), "a");
        plan.partition(java.util.Set.of(new Cell(0, 1, 0), new Cell(1, 1, 0)), QcPlan.Partition.OPEN);
        plan.setDoor(new Cell(0, 1, 0), UnitSide.NORTH, QcPlan.DOOR_HERE);
        plan.setRoom(new Cell(0, 2, 0), QcPlan.FLOORLESS);
        BlockChoice brick = new BlockChoice(Roles.BUILDING);
        brick.set("wall", "minecraft:bricks");
        brick.set("wall_mix", "minecraft:cracked_stone_bricks=0.15");
        plan.styles().put("brick", brick);
        plan.styles().put("stone", new BlockChoice(Roles.BUILDING));
        BlockChoice street = new BlockChoice(Roles.ROAD);
        street.set("floor1", "minecraft:stone");
        street.set("post1", "minecraft:stone_brick_wall,minecraft:lantern");
        plan.styles().put("street", street);
        plan.roads().put(new Cell(0, 1, 1), "street");
        plan.setRoadStair(new Cell(0, 1, 1), RoadStair.of(true, 0, 0));
        plan.decorStyle = "street";
        plan.decorDensity = 35;
        plan.decorSeed = -12345;
        return plan;
    }

    @Test
    void aPlanReadsBackTheSame() {
        QcPlan plan = sample();
        String json = PlanJson.write(plan);
        assertTrue(json.contains("\"qcplan\": 1"), json);
        PlanJson.Read read = PlanJson.read(json);
        assertEquals("qccore", read.tool());
        assertEquals(List.of(), read.unsupported());
        assertEquals(PlanCodec.toNbt(plan), PlanCodec.toNbt(read.plan()));
        assertEquals(List.of("b", "a"), List.copyOf(read.plan().buildings().keySet()), "the file's building order is kept");
    }

    @Test
    void aQckitFileWithWhatItLeavesOut() {
        String json = """
                {"qcplan": 1, "source": {"tool": "qckit", "plan": "t"},
                 "unsupported": ["A:hall: finish=COLUMNS (a Python touch-up after the template)"],
                 "units": {"layers": [{"y": 1, "units": [{"x": 0, "z": 0, "w": 0, "g": 2}, {"x": 1, "z": 0, "w": 0, "g": 8}]}]},
                 "unitBuildings": [{"x": 0, "y": 1, "z": 0, "b": "a"}, {"x": 1, "y": 1, "z": 0, "b": "a"}],
                 "buildings": {"a": {"template": "hall", "style": "A_hall", "options": {"roof": "gable"}}},
                 "styles": {"A_hall": {"kind": "building", "blocks": {"wall": "minecraft:bricks"}}},
                 "roads": [], "masks": [], "clears": [], "clearMargin": 2, "ground": "",
                 "decorStyle": "", "decorDensity": 60, "decorSeed": 0}
                """;
        PlanJson.Read read = PlanJson.read(json);
        assertEquals("qckit", read.tool());
        assertEquals(1, read.unsupported().size());
        QcPlan plan = read.plan();
        assertEquals("a", plan.building(new Cell(1, 1, 0)));
        assertEquals("open", QcPlan.partyOverride(plan.units().peekLayer(1).get(new com.qccore.core.UnitPos(0, 0)), UnitSide.EAST));
        assertEquals("minecraft:bricks", plan.styles().get("A_hall").get("wall"));
    }

    @Test
    void aNewerOrForeignFileIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> PlanJson.read("{\"qcplan\": 2}"));
        assertThrows(IllegalArgumentException.class, () -> PlanJson.read("{\"units\": {}}"));
        assertThrows(IllegalArgumentException.class, () -> PlanJson.read("[1, 2]"));
    }
}
