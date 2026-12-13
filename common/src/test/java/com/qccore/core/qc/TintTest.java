package com.qccore.core.qc;

import com.qccore.core.nbt.PlanCodec;
import com.qccore.core.plan.BuildingSpec;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.QcPlan;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Colour by region (T71): worldedit's qctint over a plan's buildings. */
class TintTest {

    @Test
    void aSwapKeepsTheBlockStateAndForm() {
        assertEquals("minecraft:andesite_stairs[facing=north,half=top]",
                Tint.swap("minecraft:stone_brick_stairs[facing=north,half=top]", "andesite"));
        assertEquals("minecraft:spruce_planks", Tint.swap("oak_planks", "spruce_planks"));
        assertEquals("minecraft:exposed_copper", Tint.swap("minecraft:copper_block", "exposed_copper"));
        assertNull(Tint.family("minecraft:glass"));
        assertNull(Tint.family("minecraft:oak_log[axis=y]"));
    }

    @Test
    void aVariantHasEveryFormTheBuildingUses() {
        java.util.Random rng = new java.util.Random(1);
        for (int i = 0; i < 20; i++) {
            String to = Tint.variantFor("stone_bricks", Set.of("full", "wall"), rng);
            assertTrue(Set.of("mossy_stone_bricks", "andesite").contains(to), to); // polished andesite and tuff have no wall
        }
        assertNull(Tint.variantFor("granite", Set.of("full", "wall"), rng)); // polished granite has no wall
        assertNull(Tint.variantFor("mud_bricks", Set.of("stairs"), rng));
        assertEquals("stone_bricks", Tint.variantFor("mossy_stone_bricks", Set.of("full", "stairs", "slab", "wall"), rng));
    }

    @Test
    void theFrameworkIsTheTwelveEdgesOfEachCell() {
        assertTrue(Tint.onFrame(new BlockPos(0, 8, 3)));
        assertTrue(Tint.onFrame(new BlockPos(16, 3, -8)));
        assertTrue(Tint.onFrame(new BlockPos(8, 8, 8)));
        assertFalse(Tint.onFrame(new BlockPos(8, 3, 5)));
        assertFalse(Tint.onFrame(new BlockPos(1, 2, 3)));
    }

    /** {@code n} regions of 7x7 stone-brick wall (x = 1..7) with glass in the middle and a framework post. */
    private static Map<BlockPos, String> regions(int n, Map<BlockPos, String> owner) {
        Map<BlockPos, String> blocks = new LinkedHashMap<>();
        for (int r = 0; r < n; r++) {
            String key = String.valueOf((char) ('a' + r));
            for (int x = 1; x <= 7; x++) {
                for (int y = 1; y <= 7; y++) {
                    BlockPos p = new BlockPos(16 * r + x, y, 0);
                    blocks.put(p, x == 4 && y == 4 ? "minecraft:glass" : "minecraft:stone_bricks");
                    owner.put(p, key);
                }
            }
            for (int y = 0; y <= 8; y++) {
                BlockPos post = new BlockPos(16 * r, y, 0);
                blocks.put(post, "minecraft:stone_bricks");
                owner.put(post, key);
            }
        }
        BlockPos road = new BlockPos(3, 0, 3);
        blocks.put(road, "minecraft:stone_bricks");
        owner.put(road, "road");
        return blocks;
    }

    private static Set<String> keys(int n) {
        Set<String> keys = new LinkedHashSet<>();
        for (int r = 0; r < n; r++) {
            keys.add(String.valueOf((char) ('a' + r)));
        }
        return keys;
    }

    @Test
    void aboutAThirdOfTheBuildingsTurnAndOnlyTheirMainFill() {
        Map<BlockPos, String> owner = new HashMap<>();
        Map<BlockPos, String> blocks = regions(6, owner);
        Map<BlockPos, String> before = new HashMap<>(blocks);
        List<Tint.Choice> chosen = Tint.apply(blocks, owner, keys(6), 0);
        assertEquals(2, chosen.size());
        Set<String> turned = new LinkedHashSet<>();
        for (Map.Entry<BlockPos, String> entry : blocks.entrySet()) {
            BlockPos p = entry.getKey();
            String was = before.get(p);
            if (!was.equals(entry.getValue())) {
                turned.add(owner.get(p));
                assertFalse(Tint.onFrame(p), "a framework block turned at " + p);
                assertTrue(Tint.NEAR.get("stone_bricks").contains(Tint.family(entry.getValue())[0]), entry.getValue());
            }
        }
        assertEquals(chosen.stream().map(Tint.Choice::key).collect(java.util.stream.Collectors.toSet()), turned);
        assertEquals("minecraft:glass", blocks.get(new BlockPos(4, 4, 0)));
        assertEquals("minecraft:stone_bricks", blocks.get(new BlockPos(3, 0, 3)), "a road block turned");
    }

    @Test
    void oneBuildingStillTurnsAndTheSameSeedGivesTheSameTint() {
        Map<BlockPos, String> owner = new HashMap<>();
        Map<BlockPos, String> one = regions(1, owner);
        assertEquals(1, Tint.apply(one, owner, keys(1), 0).size());

        Map<BlockPos, String> a = regions(6, new HashMap<>());
        Map<BlockPos, String> b = regions(6, owner);
        Tint.apply(a, owner, keys(6), 5);
        Tint.apply(b, owner, keys(6), 5);
        assertEquals(a, b);
    }

    @Test
    void aBuildingOfUntintableBlocksIsLeftAlone() {
        Map<BlockPos, String> blocks = new LinkedHashMap<>();
        Map<BlockPos, String> owner = new HashMap<>();
        for (int x = 1; x <= 7; x++) {
            BlockPos p = new BlockPos(x, 3, 3);
            blocks.put(p, "minecraft:white_wool");
            owner.put(p, "a");
        }
        Map<BlockPos, String> before = new HashMap<>(blocks);
        assertTrue(Tint.apply(blocks, owner, Set.of("a"), 0).isEmpty());
        assertEquals(before, blocks);
    }

    /** A plan of {@code n} 2x2 houses with real fill blocks, a street south of them. */
    private static QcPlan street(int n) {
        QcPlan plan = DistrictTest.house("house", 2, 2, 2);
        plan.buildings().clear();
        plan.unitBuildings().clear();
        BlockChoice style = DistrictTest.fullStyle();
        style.set("wall", "minecraft:stone_bricks");
        style.set("wall_upper", "minecraft:stone_bricks");
        style.set("wall_mix", null);
        style.set("floor", "minecraft:oak_planks");
        plan.styles().put("s", style);
        for (int b = 0; b < n; b++) {
            String key = String.valueOf((char) ('a' + b));
            plan.buildings().put(key, new BuildingSpec("house", "s"));
            for (int x = 0; x < 2; x++) {
                for (int z = 0; z < 2; z++) {
                    for (int s = 1; s <= 2; s++) {
                        plan.addUnit(new Cell(3 * b + x, s, z), key);
                    }
                }
            }
        }
        for (int x = -1; x <= 3 * n; x++) {
            plan.roads().put(new Cell(x, 1, 2), "street");
        }
        return plan;
    }

    @Test
    void offByDefaultAndOnTintsSomeBuildingsOnly() {
        QcPlan plan = street(3);
        assertFalse(plan.tintRegions);
        District.Result plain = District.build(plan);
        assertTrue(plain.problems().isEmpty(), plain.problems().toString());
        plan.tintRegions = true;
        District.Result tinted = District.build(plan);
        assertEquals(plain.blocks().keySet(), tinted.blocks().keySet());
        Set<Integer> columns = new LinkedHashSet<>();
        int changed = 0;
        for (Map.Entry<BlockPos, String> entry : plain.blocks().entrySet()) {
            String was = entry.getValue();
            String now = tinted.blocks().get(entry.getKey());
            if (!was.equals(now)) {
                changed++;
                assertFalse(Tint.onFrame(entry.getKey()), "a framework block turned at " + entry.getKey());
                String[] from = Tint.family(was);
                assertNotNull(from, was);
                assertTrue(Tint.NEAR.get(from[0]).contains(Tint.family(now)[0]), was + " -> " + now);
                int bracket = was.indexOf('[');
                assertEquals(bracket < 0 ? "" : was.substring(bracket), now.indexOf('[') < 0 ? "" : now.substring(now.indexOf('[')));
                columns.add(Math.floorDiv(entry.getKey().getX() + 4, 24)); // building b spans x 24b .. 24b + 16, its relief a little more
            }
        }
        assertTrue(changed > 0);
        assertEquals(1, columns.size(), "one of three buildings turns: " + columns);
        assertEquals(plan.styles().get("s").get("wall"), "minecraft:stone_bricks", "the style keeps the player's block");
    }

    @Test
    void theSettingTravelsWithThePlan() {
        QcPlan plan = street(1);
        assertFalse(PlanCodec.toNbt(plan).contains("tintRegions"));
        plan.tintRegions = true;
        CompoundTag tag = PlanCodec.toNbt(plan);
        assertTrue(PlanCodec.fromNbt(tag).tintRegions);
        assertTrue(plan.copy().tintRegions);
        assertTrue(plan.emptied().tintRegions);
    }
}
