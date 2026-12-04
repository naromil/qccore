package com.qccore.world;

import com.qccore.core.QcResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.state.BlockState;

/**
 * World undo and redo for applied plans, legacy builds and {@code /qc forget}, per player and in memory only (it does not survive a
 * restart).
 *
 * <p>Each entry holds the block states a change overwrote, first state per position, and the index
 * records it replaced. Undoing an entry swaps it with the world: the states and records standing
 * there right before the undo become a redo entry, and redoing swaps that one back onto the undo
 * stack. A new apply drops the redo stack. At most {@link #MAX_ENTRIES} entries and
 * {@link #MAX_BLOCKS} recorded positions are kept per player and per stack; the oldest entries are
 * dropped first. Block entity contents (chest inventories, signs) are not recorded, so an undo
 * restores the block but not what was in it.
 *
 * <p><b>Survival undo</b> (review #80, option 2): an apply made in survival also remembers what it placed
 * ({@code placed}: the state it left at every position it changed) and the items it took ({@code paid}). A
 * survival player may undo it only while every one of those positions still holds what the apply left there
 * ({@link #standsAsPlaced}: the same block in any state, or after a natural change like dirt to grass), so
 * blocks mined since can't be paid back a second time; the undo then restores the old blocks
 * and gives the items back (what doesn't fit is dropped at the player's feet). Applies made in creative,
 * {@code /qc forget} and redo stay creative-only.
 */
public final class QcUndoService {

    private static final Logger LOGGER = LoggerFactory.getLogger("qccore");

    static final int MAX_ENTRIES = 10;
    static final int MAX_BLOCKS = 1_500_000;

    private static final Map<UUID, Deque<Entry>> HISTORY = new HashMap<>();
    private static final Map<UUID, Deque<Entry>> REDO = new HashMap<>();

    private QcUndoService() {
    }

    /**
     * One applied plan: the dimension, the overwritten states and the replaced index records; for a survival
     * apply also the states it left ({@code placed}) and the items it took ({@code paid}, item id -> count),
     * both {@code null} otherwise.
     */
    record Entry(ResourceLocation dimension, Map<BlockPos, BlockState> blocks, Map<BlockPos, QcUnitRecord> records,
            Map<BlockPos, BlockState> placed, Map<String, Integer> paid) {

        Entry(ResourceLocation dimension, Map<BlockPos, BlockState> blocks, Map<BlockPos, QcUnitRecord> records) {
            this(dimension, blocks, records, null, null);
        }
    }

    /** Records a fresh apply; it becomes the newest undo step and drops everything redoable. */
    static void push(ServerPlayer player, Entry entry) {
        REDO.remove(player.getUUID());
        pushTrimmed(HISTORY, player.getUUID(), entry);
    }

    /**
     * Records a {@code /qc forget}: only the dropped index records, no blocks, so {@code /qc undo}
     * puts them back (with their design signatures and road styles) and {@code /qc redo} forgets
     * them again. Like an apply, it drops everything redoable.
     */
    public static void pushForgotten(ServerPlayer player, ResourceLocation dimension, Map<BlockPos, QcUnitRecord> records) {
        if (!records.isEmpty()) {
            push(player, new Entry(dimension, Map.of(), new LinkedHashMap<>(records)));
        }
    }

    private static void pushTrimmed(Map<UUID, Deque<Entry>> stacks, UUID player, Entry entry) {
        Deque<Entry> stack = stacks.computeIfAbsent(player, k -> new ArrayDeque<>());
        stack.push(entry);
        long total = 0;
        int kept = 0;
        Iterator<Entry> it = stack.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            total += e.blocks().size();
            kept++;
            if (kept > MAX_ENTRIES || total > MAX_BLOCKS && kept > 1) {
                it.remove();
            }
        }
    }

    /** How many applies the player can still undo. */
    public static int depth(ServerPlayer player) {
        Deque<Entry> history = HISTORY.get(player.getUUID());
        return history == null ? 0 : history.size();
    }

    /** How many undone applies the player can redo. */
    public static int redoDepth(ServerPlayer player) {
        Deque<Entry> redo = REDO.get(player.getUUID());
        return redo == null ? 0 : redo.size();
    }

    public static void forget(UUID player) {
        HISTORY.remove(player);
        REDO.remove(player);
    }

    /** Reverts the player's most recent apply in the dimension the player is in. */
    public static QcResult undo(ServerPlayer player) {
        if (!QcSurvival.mayApply(player)) {
            return new QcResult(false, "undo needs creative or survival mode");
        }
        Deque<Entry> history = HISTORY.get(player.getUUID());
        if (history == null || history.isEmpty()) {
            return new QcResult(false, "nothing to undo");
        }
        ServerLevel world = player.serverLevel();
        ResourceLocation dimension = world.dimension().location();
        Entry entry = history.peek();
        if (!entry.dimension().equals(dimension)) {
            return new QcResult(false, "the last apply was in " + entry.dimension());
        }
        if (!player.isCreative()) {
            QcResult refused = survivalRefusal(world, entry);
            if (refused != null) {
                return refused;
            }
            history.pop();
            pushTrimmed(REDO, player.getUUID(), swap(world, entry));
            int items = QcSurvival.give(player, entry.paid());
            LOGGER.info("qccore: {} undid a survival apply of {} block(s), {} item(s) given back in {}", player.getName().getString(),
                    entry.blocks().size(), items, dimension);
            return new QcResult(true, "undid the last apply (" + entry.blocks().size() + " block(s) restored, " + items
                    + " block item(s) given back; " + history.size() + " more to undo)");
        }
        history.pop();
        pushTrimmed(REDO, player.getUUID(), swap(world, entry));
        LOGGER.info("qccore: {} undid a change of {} block(s), {} record(s) in {}", player.getName().getString(), entry.blocks().size(), entry.records().size(), dimension);
        if (entry.blocks().isEmpty()) {
            return new QcResult(true, "undid the last forget (" + entry.records().size() + " unit record(s) back, "
                    + history.size() + " more to undo; /qc redo forgets them again)");
        }
        return new QcResult(true, "undid the last apply (" + entry.blocks().size() + " block(s) restored, "
                + history.size() + " more to undo; /qc redo puts it back)");
    }

    /** Re-applies the player's most recently undone apply in the dimension the player is in. */
    public static QcResult redo(ServerPlayer player) {
        if (!player.isCreative()) {
            return new QcResult(false, "creative mode is required to redo a build");
        }
        Deque<Entry> redo = REDO.get(player.getUUID());
        if (redo == null || redo.isEmpty()) {
            return new QcResult(false, "nothing to redo");
        }
        ServerLevel world = player.serverLevel();
        ResourceLocation dimension = world.dimension().location();
        Entry entry = redo.peek();
        if (!entry.dimension().equals(dimension)) {
            return new QcResult(false, "the last undo was in " + entry.dimension());
        }
        redo.pop();
        pushTrimmed(HISTORY, player.getUUID(), swap(world, entry));
        LOGGER.info("qccore: {} redid a change of {} block(s), {} record(s) in {}", player.getName().getString(), entry.blocks().size(), entry.records().size(), dimension);
        if (entry.blocks().isEmpty()) {
            return new QcResult(true, "forgot the " + entry.records().size() + " unit record(s) again ("
                    + redo.size() + " more to redo)");
        }
        return new QcResult(true, "redid the last undone apply (" + entry.blocks().size() + " block(s) written, "
                + redo.size() + " more to redo)");
    }

    /**
     * Why a survival player may not undo {@code entry}, or {@code null} when they may: only a survival
     * apply, and only while every block it changed still holds what it left there.
     */
    static QcResult survivalRefusal(net.minecraft.world.level.BlockGetter world, Entry entry) {
        if (entry.paid() == null || entry.placed() == null) {
            return new QcResult(false, entry.blocks().isEmpty() ? "creative mode is required to undo a forget"
                    : "that apply was made in creative mode; undo it in creative");
        }
        int changed = 0;
        BlockPos first = null;
        BlockState firstNow = null;
        for (Map.Entry<BlockPos, BlockState> placed : entry.placed().entrySet()) {
            BlockState now = world.getBlockState(placed.getKey());
            if (!standsAsPlaced(now, placed.getValue())) {
                changed++;
                if (first == null) {
                    first = placed.getKey();
                    firstNow = now;
                }
            }
        }
        if (changed > 0) {
            return new QcResult(false, "can't undo in survival: " + changed + " block(s) of that apply changed since (first at "
                    + first.toShortString() + ", now " + BuiltInRegistries.BLOCK.getKey(firstNow.getBlock()).getPath()
                    + "), and its blocks would be paid back twice");
        }
        return null;
    }

    /**
     * Whether {@code now} still counts as the block a survival apply left there ({@code placed}), so undoing it can't pay
     * an item back twice: the same block in any state (a door the player opened, leaves whose distance changed, a fence
     * or pane joined to a new neighbour, a stair reshaped, snowy grass), or the same block after a change the world or
     * the player makes without taking it out: dirt, grass, mycelium, podzol, farmland and paths turning into each
     * other, and copper weathering or being waxed. A mined block, a different block put in its place, or anything
     * standing where the apply cleared to air still counts as changed.
     */
    public static boolean standsAsPlaced(BlockState now, BlockState placed) {
        if (now.equals(placed)) {
            return true;
        }
        Block a = now.getBlock();
        Block b = placed.getBlock();
        if (now.isAir() || placed.isAir()) {
            return now.isAir() && placed.isAir();
        }
        if (a == b) {
            return true;
        }
        if (SOIL.contains(a) && SOIL.contains(b)) {
            return true;
        }
        Block copperA = copperFirst(a);
        Block copperB = copperFirst(b);
        return copperA != null && copperA == copperB;
    }

    /** Soil blocks that grass spreading, covering, hoes and shovels turn into each other. */
    private static final Set<Block> SOIL = Set.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.MYCELIUM, Blocks.PODZOL,
            Blocks.FARMLAND, Blocks.DIRT_PATH);

    /** The unwaxed, unweathered copper block {@code block} is a stage of, or {@code null} when it isn't copper. */
    private static Block copperFirst(Block block) {
        Block unwaxed = HoneycombItem.WAX_OFF_BY_BLOCK.get().getOrDefault(block, block);
        if (!(unwaxed instanceof WeatheringCopper)) {
            return null;
        }
        return WeatheringCopper.getFirst(unwaxed);
    }

    /**
     * Writes {@code entry} back into the world and the index, and returns its inverse: the states and
     * records that stood at the same positions right before.
     */
    private static Entry swap(ServerLevel world, Entry entry) {
        ResourceLocation dimension = entry.dimension();
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        for (BlockPos pos : entry.blocks().keySet()) {
            blocks.put(pos, world.getBlockState(pos));
        }
        QcUnitIndex index = QcUnitIndex.get(world);
        Map<BlockPos, QcUnitRecord> records = new LinkedHashMap<>();
        for (BlockPos origin : entry.records().keySet()) {
            records.put(origin, index.units(dimension).get(origin));
        }

        QcWorldOps.restore(world, entry.blocks());
        for (Map.Entry<BlockPos, QcUnitRecord> record : entry.records().entrySet()) {
            if (record.getValue() == null) {
                index.remove(dimension, record.getKey());
            } else {
                index.put(dimension, record.getKey(), record.getValue());
            }
        }
        return new Entry(dimension, blocks, records);
    }
}
