package com.qccore.gametest;

import com.qccore.core.QcResult;
import com.qccore.core.palette.BlockPalette;
import com.qccore.core.palette.Defaults;
import com.qccore.core.plan.BlockBill;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.ComponentMask;
import com.qccore.core.plan.PlanCompiler;
import com.qccore.core.plan.QcPlan;
import com.qccore.core.plan.BuildingSpec;
import com.qccore.core.qc.BlockChoice;
import com.qccore.core.qc.Roles;
import com.qccore.world.QcBuildService;
import com.qccore.world.QcPlanService;
import com.qccore.world.QcSurvival;
import com.qccore.world.QcUndoService;
import com.qccore.world.QcScanService;
import com.qccore.world.QcUnitIndex;
import com.qccore.world.QcUnitRecord;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The planning pipeline in a real world: a plan with a full unit, a framework-only unit, a cleared
 * cell and a road is applied in one step, the world undo puts every block and record back, and the
 * world redo re-applies it.
 */
public class QcPlanGameTests implements FabricGameTest {

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void applyPlanThenUndo(GameTestHelper ctx) {
        ServerLevel world = ctx.getLevel();
        BlockPos anchor = ctx.absolutePos(BlockPos.ZERO).offset(0, 40, 80);
        ResourceLocation dimension = world.dimension().location();
        clearIndex(world, anchor.offset(0, 8, 0));

        // terrain in the cell to clear, and below the road
        BlockPos rock = anchor.offset(8 * 3 + 4, 8 + 4, 4);
        world.setBlockAndUpdate(rock, Blocks.STONE.defaultBlockState());
        BlockPos roadFloor = anchor.offset(8 * 5 + 4, 8, 4);
        world.setBlockAndUpdate(roadFloor, Blocks.DIRT.defaultBlockState());

        QcPlan plan = new QcPlan();
        plan.addUnit(new Cell(0, 1, 0), ComponentMask.ALL);
        plan.addUnit(new Cell(1, 1, 0), ComponentMask.FRAMEWORK);
        plan.clears().add(new Cell(3, 1, 0));
        plan.clearMargin = 1;
        BlockChoice style = new BlockChoice(Roles.ROAD);
        style.set("floor1", "minecraft:smooth_stone");
        style.set("floor2", "minecraft:stone_bricks");
        style.set("floor3", "minecraft:stone_bricks");
        style.set("floor4", "minecraft:polished_andesite");
        style.set("joint1", "minecraft:sea_lantern");
        plan.styles().put("street", style);
        plan.roads().put(new Cell(5, 1, 0), "street");
        plan.roads().put(new Cell(5, 1, 1), "street");

        BlockPalette palette = new BlockPalette();
        Defaults.applyTo(palette);
        ServerPlayer player = ctx.makeMockServerPlayerInLevel();
        Map<BlockPos, BlockState> before = new java.util.HashMap<>();
        for (BlockPos pos : PlanCompiler.compile(plan, palette, anchor).blocks().keySet()) {
            before.put(pos, world.getBlockState(pos));
        }

        QcResult result = QcPlanService.apply(player, anchor, plan, palette);
        if (!result.ok()) {
            throw new AssertionError("apply was refused: " + result.message());
        }
        BlockPos full = anchor.offset(0, 8, 0);
        expect(world, full, Blocks.POLISHED_DEEPSLATE, "framework of the full unit");
        expect(world, full.offset(4, 0, 4), Blocks.SPRUCE_PLANKS, "floor of the full unit");
        BlockPos frameOnly = anchor.offset(8, 8, 0);
        expect(world, frameOnly.offset(8, 0, 0), Blocks.POLISHED_DEEPSLATE, "framework of the framework-only unit");
        if (world.getBlockState(frameOnly.offset(4, 0, 4)).is(Blocks.SPRUCE_PLANKS)) {
            throw new AssertionError("the framework-only unit laid a floor");
        }
        if (!world.getBlockState(rock).isAir()) {
            throw new AssertionError("the cleared cell still holds terrain at " + rock.toShortString());
        }
        expect(world, roadFloor, Blocks.POLISHED_ANDESITE, "road axis lane");
        expect(world, anchor.offset(8 * 5 + 1, 8, 8), Blocks.SEA_LANTERN, "road joint light");
        if (!world.getBlockState(anchor.offset(8 * 5, 8, 0)).isAir()) {
            throw new AssertionError("the road wrote its corner post");
        }
        Map<BlockPos, ?> records = QcUnitIndex.get(world).units(dimension);
        if (!records.containsKey(full) || !records.containsKey(frameOnly)) {
            throw new AssertionError("the applied units were not registered");
        }
        BlockPos roadCell = anchor.offset(8 * 5, 8, 0);
        for (BlockPos cell : List.of(roadCell, roadCell.offset(0, 0, 8))) {
            QcUnitRecord roadRecord = QcUnitIndex.get(world).units(dimension).get(cell);
            if (roadRecord == null || roadRecord.kind() != QcUnitRecord.ROAD) {
                throw new AssertionError("the applied road cell at " + cell.toShortString() + " was not recorded as a road");
            }
        }
        if (QcUndoService.depth(player) != 1) {
            throw new AssertionError("expected one undo step, found " + QcUndoService.depth(player));
        }

        QcResult undo = QcUndoService.undo(player);
        if (!undo.ok()) {
            throw new AssertionError("undo was refused: " + undo.message());
        }
        expect(world, rock, Blocks.STONE, "restored terrain");
        expect(world, roadFloor, Blocks.DIRT, "restored ground under the road");
        for (Map.Entry<BlockPos, BlockState> entry : before.entrySet()) {
            if (!world.getBlockState(entry.getKey()).equals(entry.getValue())) {
                throw new AssertionError("undo left " + world.getBlockState(entry.getKey()) + " at "
                        + entry.getKey().toShortString() + " instead of " + entry.getValue());
            }
        }
        Map<BlockPos, ?> after = QcUnitIndex.get(world).units(dimension);
        if (after.containsKey(full) || after.containsKey(frameOnly) || after.containsKey(roadCell)) {
            throw new AssertionError("undo left the unit or road records behind");
        }

        // redo puts the apply back, and undoing again restores the world once more
        if (QcUndoService.redoDepth(player) != 1) {
            throw new AssertionError("expected one redo step, found " + QcUndoService.redoDepth(player));
        }
        QcResult redo = QcUndoService.redo(player);
        if (!redo.ok()) {
            throw new AssertionError("redo was refused: " + redo.message());
        }
        expect(world, full, Blocks.POLISHED_DEEPSLATE, "framework of the full unit after redo");
        expect(world, roadFloor, Blocks.POLISHED_ANDESITE, "road axis lane after redo");
        if (!world.getBlockState(rock).isAir()) {
            throw new AssertionError("redo did not clear the terrain at " + rock.toShortString());
        }
        Map<BlockPos, ?> redone = QcUnitIndex.get(world).units(dimension);
        if (!redone.containsKey(full) || !redone.containsKey(frameOnly)) {
            throw new AssertionError("redo did not register the units again");
        }
        if (QcUndoService.depth(player) != 1 || QcUndoService.redoDepth(player) != 0) {
            throw new AssertionError("after redo expected 1 undo / 0 redo, found " + QcUndoService.depth(player)
                    + " / " + QcUndoService.redoDepth(player));
        }
        QcResult again = QcUndoService.undo(player);
        if (!again.ok()) {
            throw new AssertionError("second undo was refused: " + again.message());
        }
        expect(world, rock, Blocks.STONE, "terrain restored by the second undo");
        for (Map.Entry<BlockPos, BlockState> entry : before.entrySet()) {
            if (!world.getBlockState(entry.getKey()).equals(entry.getValue())) {
                throw new AssertionError("the second undo left " + world.getBlockState(entry.getKey()) + " at "
                        + entry.getKey().toShortString() + " instead of " + entry.getValue());
            }
        }

        // a fresh apply drops what could be redone
        QcPlan small = new QcPlan();
        small.addUnit(new Cell(0, 1, 0), ComponentMask.FRAMEWORK);
        QcResult reapply = QcPlanService.apply(player, anchor, small, palette);
        if (!reapply.ok()) {
            throw new AssertionError("the second apply was refused: " + reapply.message());
        }
        if (QcUndoService.redoDepth(player) != 0) {
            throw new AssertionError("a new apply kept " + QcUndoService.redoDepth(player) + " redo step(s)");
        }
        assertRefused(QcUndoService.redo(player), "nothing to redo");
        if (!QcUndoService.undo(player).ok()) {
            throw new AssertionError("could not undo the second apply");
        }
        world.setBlockAndUpdate(rock, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(roadFloor, Blocks.AIR.defaultBlockState());
        ctx.succeed();
    }

    /**
     * A new unit's clear: the 2-block shell sits just outside the west/north faces as well as the
     * east/south ones, takes only natural terrain, never reaches under the floor or into a cell that
     * holds a standing record, and leaves the old (wrong) spot 9 blocks out alone.
     */
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void newUnitShellSparesNeighbours(GameTestHelper ctx) {
        ServerLevel world = ctx.getLevel();
        BlockPos anchor = ctx.absolutePos(BlockPos.ZERO).offset(0, 40, 320);
        ResourceLocation dimension = world.dimension().location();
        clearIndex(world, anchor.offset(8, 8, 8));
        BlockPos origin = anchor.offset(8, 8, 8);

        BlockPos west = origin.offset(-1, 4, 4);
        BlockPos westBuilt = origin.offset(-2, 4, 5);
        BlockPos oldSpot = origin.offset(-9, 4, 4);
        BlockPos below = origin.offset(4, -1, 4);
        BlockPos east = origin.offset(9, 4, 4);
        BlockPos northRoad = origin.offset(4, 4, -1);
        world.setBlockAndUpdate(west, Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(westBuilt, Blocks.OAK_PLANKS.defaultBlockState());
        world.setBlockAndUpdate(oldSpot, Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(below, Blocks.DIRT.defaultBlockState());
        world.setBlockAndUpdate(east, Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(northRoad, Blocks.STONE.defaultBlockState());
        BlockPos roadOrigin = origin.offset(0, 0, -8);
        QcUnitIndex.get(world).put(dimension, roadOrigin, new QcUnitRecord(roadOrigin, 0, 0, QcUnitRecord.ROAD, 0));

        QcPlan plan = new QcPlan();
        plan.addUnit(new Cell(1, 1, 1), ComponentMask.ALL);
        BlockPalette palette = new BlockPalette();
        Defaults.applyTo(palette);
        ServerPlayer player = ctx.makeMockServerPlayerInLevel();
        QcResult result = QcPlanService.apply(player, anchor, plan, palette);
        if (!result.ok()) {
            throw new AssertionError("apply was refused: " + result.message());
        }
        if (!world.getBlockState(west).isAir()) {
            throw new AssertionError("the west shell kept its terrain at " + west.toShortString());
        }
        if (!world.getBlockState(east).isAir()) {
            throw new AssertionError("the east shell kept its terrain at " + east.toShortString());
        }
        expect(world, westBuilt, Blocks.OAK_PLANKS, "a built block in the shell");
        expect(world, oldSpot, Blocks.STONE, "terrain 9 blocks west, outside the shell");
        expect(world, below, Blocks.DIRT, "ground under the floor");
        expect(world, northRoad, Blocks.STONE, "a standing road cell next to the unit");

        QcUndoService.undo(player);
        clearIndex(world, origin);
        for (BlockPos pos : List.of(west, westBuilt, oldSpot, below, east, northRoad)) {
            world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
        ctx.succeed();
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void planChecksAreUserVisible(GameTestHelper ctx) {
        BlockPalette palette = new BlockPalette();
        Defaults.applyTo(palette);
        BlockPos anchor = ctx.absolutePos(BlockPos.ZERO).offset(0, 40, 120);
        ServerPlayer player = ctx.makeMockServerPlayerInLevel();

        assertRefused(QcPlanService.apply(player, anchor, new QcPlan(), palette), "the plan is empty");

        // layers are offsets from the anchor, so a plan may reach below layer 1 (T16)
        QcPlan below = new QcPlan();
        below.clears().add(new Cell(0, 0, 0));
        below.addUnit(new Cell(0, -2, 0), ComponentMask.FLOOR);
        QcResult belowResult = QcPlanService.validate(below, palette);
        if (belowResult != null) {
            throw new AssertionError("a plan below layer 1 was refused: " + belowResult.message());
        }

        QcPlan road = new QcPlan();
        road.roads().put(new Cell(0, 1, 0), "nowhere");
        assertRefused(QcPlanService.apply(player, anchor, road, palette),
                "road style 'nowhere' does not exist");

        QcPlan noFrame = new QcPlan();
        noFrame.addUnit(new Cell(0, 1, 0), ComponentMask.FLOOR);
        BlockPalette blank = new BlockPalette();
        Defaults.applyTo(blank);
        blank.frameworkBlock().setId("");
        QcResult floorOnly = QcPlanService.validate(noFrame, blank);
        if (floorOnly != null) {
            throw new AssertionError("a floor-only plan needs no framework, but got: " + floorOnly.message());
        }
        noFrame.setMask(new Cell(0, 1, 0), ComponentMask.ALL);
        assertRefused(QcPlanService.apply(player, anchor, noFrame, blank), "framework block id '<empty>' is not a block");

        // past the world border (vanilla's default reaches x 29,999,984; spawnable bounds go to 30,000,000)
        // a player may not build, so neither may an apply, in creative or survival
        QcPlan beyond = new QcPlan();
        beyond.addUnit(new Cell(0, 1, 0), ComponentMask.ALL);
        BlockPos edge = new BlockPos(29_999_975, anchor.getY(), anchor.getZ());
        QcResult border = QcPlanService.apply(player, edge, beyond, palette);
        if (border.ok() || !border.message().startsWith("the plan reaches outside the world border")
                || !border.message().endsWith("; nothing was built")) {
            throw new AssertionError("a plan past the world border was not refused: " + border.message());
        }
        QcResult legacy = QcBuildService.build(player, edge, beyond.units(), palette);
        if (legacy.ok() || !legacy.message().startsWith("the plan reaches outside the world border")) {
            throw new AssertionError("a /qc build past the world border was not refused: " + legacy.message());
        }

        Set<BlockPos> untouched = PlanCompiler.compile(noFrame, palette, anchor).blocks().keySet();
        for (BlockPos pos : untouched) {
            if (!ctx.getLevel().getBlockState(pos).isAir()) {
                throw new AssertionError("a refused plan wrote " + pos.toShortString());
            }
        }
        ctx.succeed();
    }

    /** A qckit house with real blocks: oriented logs, stairs, a door, the roof; then a style left empty is refused. */
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void qckitHouseAppliesWithRealBlocks(GameTestHelper ctx) {
        ServerLevel world = ctx.getLevel();
        BlockPos anchor = ctx.absolutePos(BlockPos.ZERO).offset(0, 40, 200);
        QcPlan plan = new QcPlan();
        plan.buildings().put("A", new BuildingSpec("house", "brick"));
        BlockChoice brick = new BlockChoice(Roles.BUILDING);
        brick.set("frame", "spruce_log");
        brick.set("floor", "spruce_planks");
        brick.set("wall", "bricks");
        brick.set("glass", "glass");
        brick.set("row", "stone_brick_stairs");
        brick.set("coping", "stone_brick_stairs");
        brick.set("roof", "dark_oak_stairs");
        brick.set("roof_slab", "dark_oak_slab");
        brick.set("roof_full", "dark_oak_planks");
        brick.set("sill", "stone_brick_slab");
        brick.set("light", "lantern");
        brick.set("door", "spruce_door");
        plan.styles().put("brick", brick);
        BlockChoice street = new BlockChoice(Roles.ROAD);
        for (int lane = 1; lane <= 4; lane++) {
            street.set("floor" + lane, "stone_bricks");
        }
        plan.styles().put("street", street);
        plan.addUnit(new Cell(0, 1, 0), "A");
        plan.addUnit(new Cell(1, 1, 0), "A");
        plan.addUnit(new Cell(0, 2, 0), "A");
        plan.addUnit(new Cell(1, 2, 0), "A");
        plan.roads().put(new Cell(0, 1, 1), "street");
        plan.roads().put(new Cell(1, 1, 1), "street");
        BlockChoice props = new BlockChoice(Roles.DECOR);
        props.set("pot", "potted_fern");
        props.set("seat", "spruce_stairs");
        props.set("goods", "barrel,hay_block");
        props.set("post", "spruce_fence");
        props.set("lamp", "lantern");
        props.set("awning", "red_wool");
        props.set("planter", "moss_block");
        props.set("flower", "poppy");
        props.set("basin", "stone_brick_wall");
        plan.styles().put("props", props);
        plan.decorStyle = "props";
        plan.decorDensity = 100;
        BlockPalette palette = new BlockPalette();
        Defaults.applyTo(palette);
        ServerPlayer player = ctx.makeMockServerPlayerInLevel();

        PlanCompiler.Compiled compiled = PlanCompiler.compile(plan, palette, anchor);
        if (!compiled.problems().isEmpty()) {
            throw new AssertionError("the house did not compile: " + compiled.problems());
        }
        QcResult result = QcPlanService.apply(player, anchor, plan, palette);
        if (!result.ok()) {
            throw new AssertionError("apply was refused: " + result.message());
        }
        BlockPos origin = anchor.offset(0, 8, 0);
        BlockState post = world.getBlockState(origin.offset(0, 4, 0));
        if (!post.is(Blocks.SPRUCE_LOG) || post.getValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS)
                != net.minecraft.core.Direction.Axis.Y) {
            throw new AssertionError("the corner post is not an upright spruce log: " + post);
        }
        BlockState beam = world.getBlockState(origin.offset(4, 0, 0));
        if (!beam.is(Blocks.SPRUCE_LOG) || beam.getValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS)
                != net.minecraft.core.Direction.Axis.X) {
            throw new AssertionError("the beam along x does not lie along x: " + beam);
        }
        expect(world, origin.offset(4, 0, 4), Blocks.SPRUCE_PLANKS, "floor");
        boolean roof = false;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-2, 17, -2), origin.offset(18, 24, 10))) {
            roof |= world.getBlockState(pos).is(Blocks.DARK_OAK_STAIRS);
        }
        if (!roof) {
            throw new AssertionError("no hip roof above the top storey");
        }
        boolean door = false;
        for (int x = 0; x <= 16; x++) {
            door |= world.getBlockState(origin.offset(x, 1, 8)).is(Blocks.SPRUCE_DOOR);
        }
        if (!door) {
            throw new AssertionError("no door on the road face");
        }
        // the apply records the door's side (south, bit 2), so later plans keep the cell in front free (T22)
        java.util.Map<BlockPos, QcUnitRecord> records = QcUnitIndex.get(world).units(world.dimension().location());
        int recordedDoors = 0;
        for (int x = 0; x <= 1; x++) {
            QcUnitRecord record = records.get(origin.offset(x * 8, 0, 0));
            if (record == null) {
                throw new AssertionError("no record for the ground unit " + x);
            }
            recordedDoors |= record.doors();
        }
        if (recordedDoors != 0b0100) {
            throw new AssertionError("expected the ground floor to record a south door, got doors " + recordedDoors);
        }
        expect(world, anchor.offset(4, 8, 12), Blocks.STONE_BRICKS, "road in front of the house");
        boolean decor = false;
        for (BlockPos pos : BlockPos.betweenClosed(anchor.offset(-1, 9, 9), anchor.offset(17, 12, 16))) {
            net.minecraft.world.level.block.state.BlockState state = world.getBlockState(pos);
            decor |= state.is(Blocks.POTTED_FERN) || state.is(Blocks.BARREL) || state.is(Blocks.HAY_BLOCK)
                    || state.is(Blocks.SPRUCE_STAIRS) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.SPRUCE_FENCE);
        }
        if (!decor) {
            throw new AssertionError("no street decor in front of the house");
        }
        scanFindsTheHouse(world, anchor);
        if (!QcUndoService.undo(player).ok()) {
            throw new AssertionError("could not undo the house");
        }

        plan.styles().put("brick", new BlockChoice(Roles.BUILDING));
        QcResult refused = QcPlanService.apply(player, anchor, plan, palette);
        if (refused.ok() || !refused.message().startsWith("style 'brick' has no block for frame, beam, floor, wall")) {
            throw new AssertionError("an empty style was not refused as expected: " + refused.message());
        }
        ctx.succeed();
    }

    /**
     * T40: outside creative an apply pays for its blocks from the inventory, all or nothing. With an
     * empty inventory it is refused with what is missing and nothing is written; given exactly the
     * bill (plus five spare bricks) it builds, uses up the bill and leaves the spares. Adventure
     * players may not apply at all.
     */
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void survivalApplyPaysFromTheInventory(GameTestHelper ctx) {
        ServerLevel world = ctx.getLevel();
        BlockPos anchor = ctx.absolutePos(BlockPos.ZERO).offset(0, 40, 1300);
        clearIndex(world, anchor.offset(8, 8, 8));
        QcPlan plan = twoStoreyHouse("bricks", 0, 1);
        BlockPalette palette = new BlockPalette();
        Defaults.applyTo(palette);
        ServerPlayer player = survivalPlayer(ctx);
        BlockPos post = anchor.offset(0, 8 + 4, 0);
        BlockState before = world.getBlockState(post);

        QcResult refused = QcPlanService.apply(player, anchor, plan, palette);
        if (refused.ok() || !refused.message().startsWith("not enough blocks, missing ")) {
            throw new AssertionError("an empty inventory was not refused as expected: " + refused.message());
        }
        if (!world.getBlockState(post).equals(before)) {
            throw new AssertionError("a refused survival apply changed the world at " + post.toShortString());
        }

        // bedrock in the 2-block terrain shell beside the house: the shell only tidies natural terrain,
        // and never takes down what survival cannot break (a hole in the world floor or the Nether roof)
        PlanCompiler.Compiled compiled = PlanCompiler.compile(plan, palette, anchor);
        BlockPos bedrock = null;
        for (int y = 9; y <= 15 && bedrock == null; y++) {
            for (int z = 0; z <= 8 && bedrock == null; z++) {
                BlockPos p = anchor.offset(-2, y, z);
                if (!compiled.blocks().containsKey(p) && !compiled.air().contains(p)) {
                    bedrock = p;
                }
            }
        }
        if (bedrock == null) {
            throw new AssertionError("no free shell position west of the house");
        }
        world.setBlock(bedrock, Blocks.BEDROCK.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
        BlockBill bill = QcSurvival.bill(world, compiled, QcPlanService.fullOrigins(plan, anchor));
        if (bill.need().isEmpty() || !bill.noItem().isEmpty() || !bill.unbreakable().isEmpty()) {
            throw new AssertionError("unexpected bill for the house: " + bill.need() + " / " + bill.noItem() + " / " + bill.unbreakable());
        }
        if (bill.need().getOrDefault("minecraft:spruce_door", 0) < 1) {
            throw new AssertionError("the bill has no door: " + bill.need());
        }
        net.minecraft.world.entity.player.Inventory inventory = player.getInventory();
        for (java.util.Map.Entry<String, Integer> entry : bill.need().entrySet()) {
            net.minecraft.world.item.Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(new ResourceLocation(entry.getKey()));
            int left = entry.getValue();
            while (left > 0) {
                int n = Math.min(left, item.getMaxStackSize());
                if (!inventory.add(new net.minecraft.world.item.ItemStack(item, n))) {
                    throw new AssertionError("the bill does not fit an inventory: " + bill.need());
                }
                left -= n;
            }
        }
        inventory.add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BRICKS, 5));
        // what the player wears is never counted or taken (a block on the head slot, like a carved pumpkin)
        inventory.armor.set(3, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BRICKS, 7));
        int spare = QcSurvival.have(player).getOrDefault("minecraft:bricks", 0) - bill.need().getOrDefault("minecraft:bricks", 0);

        QcResult result = QcPlanService.apply(player, anchor, plan, palette);
        if (!result.ok() || !result.message().contains("block(s) from your inventory")) {
            throw new AssertionError("a paid survival apply was refused: " + result.message());
        }
        expect(world, post, Blocks.SPRUCE_LOG, "corner post of the survival house");
        expect(world, bedrock, Blocks.BEDROCK, "bedrock in the terrain shell");
        world.setBlock(bedrock, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
        if (!inventory.armor.get(3).is(net.minecraft.world.item.Items.BRICKS) || inventory.armor.get(3).getCount() != 7) {
            throw new AssertionError("the apply took from the head slot: " + inventory.armor.get(3));
        }
        java.util.Map<String, Integer> left = QcSurvival.have(player);
        for (String item : bill.need().keySet()) {
            int expected = item.equals("minecraft:bricks") ? spare : 0;
            if (left.getOrDefault(item, 0) != expected) {
                throw new AssertionError(item + ": expected " + expected + " left after the apply, found " + left.getOrDefault(item, 0));
            }
        }

        // #80: a survival undo gives the blocks back, but only while the build stands exactly as placed
        BlockState postState = world.getBlockState(post);
        world.setBlock(post, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
        QcResult mined = com.qccore.world.QcUndoService.undo(player);
        if (mined.ok() || !mined.message().contains("changed since")) {
            throw new AssertionError("a survival undo over a mined block was not refused: " + mined.message());
        }
        world.setBlock(post, postState, net.minecraft.world.level.block.Block.UPDATE_ALL);
        // the same block in another state still stands as placed: a door the player opened doesn't block the undo
        BlockPos door = null;
        for (java.util.Map.Entry<BlockPos, BlockState> placed : compiled.blocks().entrySet()) {
            if (placed.getValue().getBlock() instanceof net.minecraft.world.level.block.DoorBlock && door == null) {
                door = placed.getKey();
            }
        }
        if (door == null) {
            throw new AssertionError("the survival house has no door to open");
        }
        BlockState shut = world.getBlockState(door);
        world.setBlock(door, shut.setValue(net.minecraft.world.level.block.DoorBlock.OPEN, !shut.getValue(
                net.minecraft.world.level.block.DoorBlock.OPEN)), net.minecraft.world.level.block.Block.UPDATE_ALL);
        if (world.getBlockState(door).equals(shut)) {
            throw new AssertionError("the door at " + door.toShortString() + " did not open");
        }
        QcResult undone = com.qccore.world.QcUndoService.undo(player);
        if (!undone.ok() || !undone.message().contains("given back")) {
            throw new AssertionError("a survival undo of an untouched build was refused: " + undone.message());
        }
        if (!world.getBlockState(post).equals(before)) {
            throw new AssertionError("the survival undo did not restore " + post.toShortString());
        }
        java.util.Map<String, Integer> back = QcSurvival.have(player);
        for (java.util.Map.Entry<String, Integer> entry : bill.need().entrySet()) {
            int expected = entry.getValue() + (entry.getKey().equals("minecraft:bricks") ? spare : 0);
            if (back.getOrDefault(entry.getKey(), 0) != expected) {
                throw new AssertionError(entry.getKey() + ": expected " + expected + " back after the undo, found "
                        + back.getOrDefault(entry.getKey(), 0));
            }
        }
        QcResult redo = com.qccore.world.QcUndoService.redo(player);
        if (redo.ok()) {
            throw new AssertionError("redo in survival would build for free: " + redo.message());
        }

        ServerPlayer adventurer = survivalPlayer(ctx);
        adventurer.getAbilities().mayBuild = false;
        assertRefused(QcPlanService.apply(adventurer, anchor.offset(0, 0, 40), plan, palette), QcPlanService.NO_BUILDING);
        clearIndex(world, anchor.offset(8, 8, 8));
        ctx.succeed();
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void survivalUndoToleratesNaturalChanges(GameTestHelper ctx) {
        BlockState fence = Blocks.OAK_FENCE.defaultBlockState();
        checkStands(true, fence.setValue(net.minecraft.world.level.block.FenceBlock.EAST, true), fence, "a fence joined to a neighbour");
        checkStands(true, Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE, 3),
                Blocks.OAK_LEAVES.defaultBlockState(), "leaves with a new distance");
        checkStands(true, Blocks.GRASS_BLOCK.defaultBlockState(), Blocks.DIRT.defaultBlockState(), "grass spread onto placed dirt");
        checkStands(true, Blocks.DIRT.defaultBlockState(), Blocks.GRASS_BLOCK.defaultBlockState(), "placed grass covered into dirt");
        checkStands(true, Blocks.FARMLAND.defaultBlockState(), Blocks.DIRT.defaultBlockState(), "placed dirt tilled");
        checkStands(true, Blocks.WEATHERED_CUT_COPPER.defaultBlockState(), Blocks.CUT_COPPER.defaultBlockState(), "weathered cut copper");
        checkStands(true, Blocks.WAXED_EXPOSED_COPPER.defaultBlockState(), Blocks.COPPER_BLOCK.defaultBlockState(), "waxed exposed copper");
        checkStands(true, Blocks.CAVE_AIR.defaultBlockState(), Blocks.AIR.defaultBlockState(), "cave air in a cleared cell");
        checkStands(false, Blocks.AIR.defaultBlockState(), Blocks.OAK_PLANKS.defaultBlockState(), "a mined block");
        checkStands(false, Blocks.DIRT.defaultBlockState(), Blocks.OAK_PLANKS.defaultBlockState(), "a different block in its place");
        checkStands(false, Blocks.TORCH.defaultBlockState(), Blocks.AIR.defaultBlockState(), "a torch in a cleared cell");
        checkStands(false, Blocks.CUT_COPPER.defaultBlockState(), Blocks.COPPER_BLOCK.defaultBlockState(), "cut copper for a copper block");
        checkStands(false, Blocks.STONE.defaultBlockState(), Blocks.DIRT.defaultBlockState(), "stone for placed dirt");
        ctx.succeed();
    }

    private static void checkStands(boolean expected, BlockState now, BlockState placed, String what) {
        if (com.qccore.world.QcUndoService.standsAsPlaced(now, placed) != expected) {
            throw new AssertionError(what + ": expected " + (expected ? "to stand as placed" : "to count as changed"));
        }
    }

    /** A survival player with a real (embedded) connection, so chat messages to it go somewhere. */
    private static ServerPlayer survivalPlayer(GameTestHelper ctx) {
        ServerPlayer player = new ServerPlayer(ctx.getLevel().getServer(), ctx.getLevel(),
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "test-survival-player")) {
            @Override
            public boolean isCreative() {
                return false;
            }

            @Override
            public boolean isSpectator() {
                return false;
            }
        };
        net.minecraft.network.Connection connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        ctx.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player);
        return player;
    }

    private static void expect(ServerLevel world, BlockPos pos, net.minecraft.world.level.block.Block block, String what) {
        BlockState state = world.getBlockState(pos);
        if (!state.is(block)) {
            throw new AssertionError(what + ": expected " + block + " at " + pos.toShortString() + " but found " + state);
        }
    }

    private static void assertRefused(QcResult result, String message) {
        if (result.ok()) {
            throw new AssertionError("the plan was accepted: " + result.message());
        }
        if (!result.message().equals(message)) {
            throw new AssertionError("expected \"" + message + "\" but got \"" + result.message() + "\"");
        }
    }

    /**
     * T17: a house applied in two parts ends up block for block like the same house applied at once.
     * The second apply rebuilds the standing west half (same design), so the shared plane, the roof
     * and the facade join; a house of another design next to it is left standing as it was.
     */
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void aNewPartJoinsTheStandingPartOfItsBuilding(GameTestHelper ctx) {
        ServerLevel world = ctx.getLevel();
        BlockPos split = ctx.absolutePos(BlockPos.ZERO).offset(0, 40, 440);
        BlockPos whole = split.offset(0, 0, 64);
        clearIndex(world, split);
        clearIndex(world, whole);
        BlockPalette palette = new BlockPalette();
        Defaults.applyTo(palette);
        ServerPlayer player = ctx.makeMockServerPlayerInLevel();

        QcResult once = QcPlanService.apply(player, whole, twoStoreyHouse("bricks", 0, 2), palette);
        QcResult first = QcPlanService.apply(player, split, twoStoreyHouse("bricks", 0, 1), palette);
        QcResult second = QcPlanService.apply(player, split, twoStoreyHouse("bricks", 1, 2), palette);
        for (QcResult r : List.of(once, first, second)) {
            if (!r.ok()) {
                throw new AssertionError("apply was refused: " + r.message());
            }
        }
        if (!second.message().contains("rebuilt 2 standing unit(s)")) {
            throw new AssertionError("the second part did not rebuild the first: " + second.message());
        }
        for (BlockPos p : BlockPos.betweenClosed(split.offset(-3, 5, -3), split.offset(8 * 2 + 3, 8 * 3 + 6, 8 + 3))) {
            BlockState got = world.getBlockState(p);
            BlockState want = world.getBlockState(p.offset(0, 0, 64));
            if (!got.equals(want)) {
                throw new AssertionError("two parts differ from one build at +" + p.subtract(split).toShortString()
                        + ": " + got + " vs " + want);
            }
        }
        QcUnitRecord record = QcUnitIndex.get(world).units(world.dimension().location()).get(split.offset(0, 8, 0));
        if (record == null || record.part() == 0) {
            throw new AssertionError("the standing part lost its design signature: " + record);
        }

        // another design east of the joined house is not rebuilt, and nothing is written into it
        BlockPos stoneCell = split.offset(8 + 1, 8 + 1, 1);
        Map<BlockPos, BlockState> before = new java.util.HashMap<>();
        for (BlockPos p : BlockPos.betweenClosed(split.offset(0, 8, 0), split.offset(8 * 2, 8 * 3, 8))) {
            before.put(p.immutable(), world.getBlockState(p));
        }
        QcResult other = QcPlanService.apply(player, split, twoStoreyHouse("stone_bricks", 2, 3), palette);
        if (!other.ok() || other.message().contains("rebuilt")) {
            throw new AssertionError("another design joined or failed: " + other.message());
        }
        before.forEach((p, state) -> {
            if (!world.getBlockState(p).equals(state)) {
                throw new AssertionError("the other design changed the standing house at +" + p.subtract(split).toShortString());
            }
        });
        if (world.getBlockState(stoneCell).is(Blocks.STONE_BRICKS)) {
            throw new AssertionError("stone written inside the standing house");
        }
        ctx.succeed();
    }

    /**
     * T41/T42: an apply records each cell's design; a plan that takes the built house back from its
     * records (Join.takeBack, the tweak tool's path) and changes its wall block rebuilds it, block for
     * block, like the house built fresh with that wall, and the records then name the new design.
     */
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void aBuiltHouseTakenBackFromItsRecordsIsRebuilt(GameTestHelper ctx) {
        ServerLevel world = ctx.getLevel();
        BlockPos built = ctx.absolutePos(BlockPos.ZERO).offset(0, 40, 1700);
        BlockPos fresh = built.offset(0, 0, 64);
        clearIndex(world, built);
        clearIndex(world, fresh);
        BlockPalette palette = new BlockPalette();
        Defaults.applyTo(palette);
        ServerPlayer player = ctx.makeMockServerPlayerInLevel();
        ResourceLocation dimension = world.dimension().location();

        QcResult first = QcPlanService.apply(player, built, twoStoreyHouse("bricks", 0, 2), palette);
        QcResult reference = QcPlanService.apply(player, fresh, twoStoreyHouse("stone_bricks", 0, 2), palette);
        if (!first.ok() || !reference.ok()) {
            throw new AssertionError("apply was refused: " + first.message() + " / " + reference.message());
        }
        QcUnitRecord record = QcUnitIndex.get(world).units(dimension).get(built.offset(0, 8, 0));
        if (record == null || record.design() == null || !"bricks".equals(BlockStrip.id(record.design().style().get("wall")))) {
            throw new AssertionError("the record kept no design: " + record);
        }

        com.qccore.core.plan.Surroundings around = com.qccore.world.QcSurroundings.of(
                QcUnitIndex.get(world).units(dimension).values(), built);
        QcPlan plan = new QcPlan();
        String key = com.qccore.core.plan.Join.takeBack(plan, around, new Cell(1, 2, 0));
        if (key == null || plan.unitBuildings().size() != 4) {
            throw new AssertionError("takeBack did not bring the whole house: " + plan.unitBuildings());
        }
        plan.styles().get(plan.buildings().get(key).style).set("wall", "stone_bricks");
        QcResult again = QcPlanService.apply(player, built, plan, palette);
        if (!again.ok() || !again.message().contains("rebuilt 4 standing unit(s)")) {
            throw new AssertionError("the taken-back house was not rebuilt: " + again.message());
        }
        for (BlockPos p : BlockPos.betweenClosed(built.offset(-3, 5, -3), built.offset(8 * 2 + 3, 8 * 3 + 6, 8 + 3))) {
            BlockState got = world.getBlockState(p);
            BlockState want = world.getBlockState(p.offset(0, 0, 64));
            if (!got.equals(want)) {
                throw new AssertionError("the rebuilt house differs from a fresh one at +" + p.subtract(built).toShortString()
                        + ": " + got + " vs " + want);
            }
        }
        QcUnitRecord after = QcUnitIndex.get(world).units(dimension).get(built.offset(0, 8, 0));
        if (after == null || after.design() == null || !"stone_bricks".equals(BlockStrip.id(after.design().style().get("wall")))) {
            throw new AssertionError("the record still names the old design: " + after);
        }
        ctx.succeed();
    }

    /** Block ids as styles hold them, without the namespace. */
    private static final class BlockStrip {
        static String id(String id) {
            return id == null ? null : id.startsWith("minecraft:") ? id.substring(10) : id;
        }
    }

    /** A two-storey qckit house over cells x0..x1-1 (layers 1 and 2), no road, no decor. */
    private static QcPlan twoStoreyHouse(String wall, int x0, int x1) {
        QcPlan plan = new QcPlan();
        plan.buildings().put("A", new BuildingSpec("house", "s"));
        BlockChoice style = new BlockChoice(Roles.BUILDING);
        style.set("frame", "spruce_log");
        style.set("floor", "spruce_planks");
        style.set("wall", wall);
        style.set("glass", "glass");
        style.set("coping", "stone_brick_stairs");
        style.set("roof", "dark_oak_stairs");
        style.set("roof_slab", "dark_oak_slab");
        style.set("roof_full", "dark_oak_planks");
        style.set("sill", "stone_brick_slab");
        style.set("light", "lantern");
        style.set("door", "spruce_door");
        plan.styles().put("s", style);
        for (int x = x0; x < x1; x++) {
            plan.addUnit(new Cell(x, 1, 0), "A");
            plan.addUnit(new Cell(x, 2, 0), "A");
        }
        return plan;
    }

    /** /qc scan on the applied house, with the index emptied first: it finds the four units, the door and the road. */
    private static void scanFindsTheHouse(ServerLevel world, BlockPos anchor) {
        ResourceLocation dimension = world.dimension().location();
        Map<BlockPos, QcUnitRecord> before = new java.util.LinkedHashMap<>(QcUnitIndex.get(world).units(dimension));
        clearIndex(world, anchor);
        QcResult scanned = QcScanService.scan(world, anchor.offset(8, 12, 8), 32);
        if (!scanned.ok()) {
            throw new AssertionError("scan found nothing: " + scanned.message());
        }
        Map<BlockPos, QcUnitRecord> units = QcUnitIndex.get(world).units(dimension);
        int[][] cells = {{0, 8, 0}, {8, 8, 0}, {0, 16, 0}, {8, 16, 0}};
        int doors = 0;
        for (int[] c : cells) {
            QcUnitRecord record = units.get(anchor.offset(c[0], c[1], c[2]));
            if (record == null || !record.isBuilding()) {
                throw new AssertionError("scan missed the unit at +" + c[0] + "," + c[1] + "," + c[2] + ": " + scanned.message());
            }
            doors |= record.doors();
        }
        QcUnitRecord west = units.get(anchor.offset(0, 8, 0));
        if (((west.walls() | west.gates()) & 2) == 0) {
            throw new AssertionError("no partition flag on the shared east side: " + west);
        }
        if ((doors & 4) == 0) {
            throw new AssertionError("no door found on the south (road) face: " + scanned.message());
        }
        QcUnitRecord road = units.get(anchor.offset(0, 8, 8));
        if (road == null || road.kind() != QcUnitRecord.ROAD) {
            throw new AssertionError("road cell in front not found: " + scanned.message());
        }
        clearIndex(world, anchor);
        before.forEach((origin, record) -> QcUnitIndex.get(world).put(dimension, origin, record));
    }

    /**
     * {@code /qc forget} drops index records only; the player's forget goes on the undo stack, so
     * {@code /qc undo} puts the records back unchanged (design signature included) and
     * {@code /qc redo} forgets them again. A record outside the radius is never touched.
     */
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void forgetIsUndoable(GameTestHelper ctx) {
        ServerLevel world = ctx.getLevel();
        ResourceLocation dimension = world.dimension().location();
        BlockPos center = ctx.absolutePos(BlockPos.ZERO).offset(0, 40, 900);
        clearIndex(world, center);
        QcUnitIndex index = QcUnitIndex.get(world);
        QcUnitRecord house = new QcUnitRecord(center, 3, 0, QcUnitRecord.BUILDING, 1, 4242);
        QcUnitRecord road = new QcUnitRecord(center.offset(8, 0, 0), 0, 0, QcUnitRecord.ROAD, 0);
        QcUnitRecord far = new QcUnitRecord(center.offset(0, 0, 40), 0, 0, QcUnitRecord.BUILDING, 0, 7);
        for (QcUnitRecord r : List.of(house, road, far)) {
            index.put(dimension, r.origin(), r);
        }
        ServerPlayer player = ctx.makeMockServerPlayerInLevel();

        Map<BlockPos, QcUnitRecord> forgotten = index.removeWithin(dimension, center, 20);
        if (!forgotten.keySet().equals(Set.of(house.origin(), road.origin()))) {
            throw new AssertionError("forget took " + forgotten.keySet());
        }
        QcUndoService.pushForgotten(player, dimension, forgotten);
        if (index.units(dimension).containsKey(house.origin()) || !far.equals(index.units(dimension).get(far.origin()))) {
            throw new AssertionError("forget left the near records or dropped the far one");
        }

        QcResult undo = QcUndoService.undo(player);
        if (!undo.ok() || !undo.message().startsWith("undid the last forget (2 unit record(s) back")) {
            throw new AssertionError("undo of a forget: " + undo.message());
        }
        if (!house.equals(index.units(dimension).get(house.origin())) || !road.equals(index.units(dimension).get(road.origin()))) {
            throw new AssertionError("undo did not restore the forgotten records as they were");
        }

        QcResult redo = QcUndoService.redo(player);
        if (!redo.ok() || index.units(dimension).containsKey(house.origin()) || index.units(dimension).containsKey(road.origin())) {
            throw new AssertionError("redo did not forget the records again: " + redo.message());
        }
        if (!far.equals(index.units(dimension).get(far.origin()))) {
            throw new AssertionError("undo/redo touched the record outside the radius");
        }
        clearIndex(world, center);
        ctx.succeed();
    }

    /**
     * T32 (user: "the clear terrain tool should avoid destroying qc units themselves"): a cleared cell beside a
     * standing building and a standing road clears the terrain in it, natural terrain next to the building
     * too, but never the building's wall, its outward sill, its roof over the cell's margin, or the road's
     * lamp; undo puts the terrain back.
     */
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void aClearNeverTakesDownStandingUnits(GameTestHelper ctx) {
        ServerLevel world = ctx.getLevel();
        ResourceLocation dimension = world.dimension().location();
        BlockPos anchor = ctx.absolutePos(BlockPos.ZERO).offset(0, 40, 1100);
        clearIndex(world, anchor.offset(8, 8, 8));
        QcUnitIndex index = QcUnitIndex.get(world);
        // a standing house in cell (1, 1, 0) east of the cleared cell (0, 1, 0), a standing road south of it
        BlockPos house = anchor.offset(8, 8, 0);
        BlockPos road = anchor.offset(0, 8, 8);
        index.put(dimension, house, new QcUnitRecord(house, 3, 0, QcUnitRecord.BUILDING, 1, 4242));
        index.put(dimension, road, new QcUnitRecord(road, 0, 0, QcUnitRecord.ROAD, 0));
        BlockPos cell = anchor.offset(0, 8, 0);
        BlockPos rock = cell.offset(2, 4, 4);
        BlockPos rockByHouse = cell.offset(7, 3, 4);
        BlockPos sill = cell.offset(7, 2, 5);
        BlockPos wall = cell.offset(8, 3, 4);
        BlockPos roof = cell.offset(9, 9, 4);
        BlockPos lamp = cell.offset(4, 1, 9);
        world.setBlockAndUpdate(rock, Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(rockByHouse, Blocks.DIRT.defaultBlockState());
        world.setBlockAndUpdate(sill, Blocks.STONE_BRICK_SLAB.defaultBlockState());
        world.setBlockAndUpdate(wall, Blocks.BRICKS.defaultBlockState());
        world.setBlockAndUpdate(roof, Blocks.DARK_OAK_STAIRS.defaultBlockState());
        world.setBlockAndUpdate(lamp.below(), Blocks.STONE_BRICKS.defaultBlockState());
        world.setBlockAndUpdate(lamp, Blocks.LANTERN.defaultBlockState());

        QcPlan plan = new QcPlan();
        plan.clears().add(new Cell(0, 1, 0));
        plan.clearMargin = 2;
        BlockPalette palette = new BlockPalette();
        Defaults.applyTo(palette);
        ServerPlayer player = ctx.makeMockServerPlayerInLevel();
        QcResult result = QcPlanService.apply(player, anchor, plan, palette);
        if (!result.ok()) {
            throw new AssertionError("the clear was refused: " + result.message());
        }
        if (!world.getBlockState(rock).isAir() || !world.getBlockState(rockByHouse).isAir()) {
            throw new AssertionError("the clear left terrain in the cell");
        }
        expect(world, wall, Blocks.BRICKS, "the standing house's wall on the shared plane");
        expect(world, sill, Blocks.STONE_BRICK_SLAB, "the standing house's outward sill");
        expect(world, roof, Blocks.DARK_OAK_STAIRS, "the standing house's roof over the clear's margin");
        expect(world, lamp, Blocks.LANTERN, "the standing road's lamp");

        QcResult undo = QcUndoService.undo(player);
        if (!undo.ok()) {
            throw new AssertionError("undo was refused: " + undo.message());
        }
        expect(world, rock, Blocks.STONE, "restored terrain");
        expect(world, rockByHouse, Blocks.DIRT, "restored terrain next to the house");
        clearIndex(world, anchor.offset(8, 8, 8));
        ctx.succeed();
    }

    private static void clearIndex(ServerLevel world, BlockPos center) {
        QcUnitIndex index = QcUnitIndex.get(world);
        ResourceLocation dimension = world.dimension().location();
        for (BlockPos origin : List.copyOf(index.units(dimension).keySet())) {
            if (origin.closerThan(center, 64)) {
                index.remove(dimension, origin);
            }
        }
    }
}
