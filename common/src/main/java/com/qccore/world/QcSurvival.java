package com.qccore.world;

import com.qccore.core.plan.BlockBill;
import com.qccore.core.plan.PlanCompiler;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * Applying a plan outside creative (T40, the user: "qccore can apply build in survival if the player
 * has the necessary blocks. if not, output what is lacking."). The plan's blocks are paid for from
 * the player's inventory, all or nothing: {@link #bill} counts what the apply would place, {@link
 * #have} what the inventory holds, {@link #take} removes it once every check has passed.
 *
 * <p>Counting: a position that already holds exactly the planned state costs nothing; ground fill
 * costs only where it would be placed (air or replaceable). One item per block, except the upper
 * half of a door or tall plant and the head of a bed (the other half pays), a double slab (two),
 * candles, sea pickles, turtle eggs and snow layers (their count). A potted plant costs a flower pot
 * and the plant. Water is free (any two buckets make an endless source); a block with no item
 * (lava, fire) cannot be paid for and is named instead. Blocks the apply takes down are not given
 * back, and nothing that survival cannot break (bedrock, barriers) may be replaced.
 */
public final class QcSurvival {

    private QcSurvival() {
    }

    /** Whether this player may apply at all: creative, or a game mode that can build (not adventure or spectator). */
    public static boolean mayApply(ServerPlayer player) {
        return player.isCreative() || player.getAbilities().mayBuild;
    }

    /**
     * What applying {@code compiled} at its positions would cost in {@code world}. {@code cleared}
     * are the unit origins whose whole 9x9x9 cell the apply clears first (their unbreakable blocks
     * count as well). The server's apply passes its level; the editor HUD passes the client's, to show
     * the shortfall before K is pressed.
     */
    public static BlockBill bill(BlockGetter world, PlanCompiler.Compiled compiled, Collection<BlockPos> cleared) {
        BlockBill bill = new BlockBill();
        for (Map.Entry<BlockPos, BlockState> entry : compiled.blocks().entrySet()) {
            BlockState now = world.getBlockState(entry.getKey());
            if (now.equals(entry.getValue())) {
                continue;
            }
            breaks(world, entry.getKey(), now, bill);
            pay(world, entry.getKey(), entry.getValue(), bill);
        }
        for (Map.Entry<BlockPos, BlockState> entry : compiled.ground().entrySet()) {
            BlockState now = world.getBlockState(entry.getKey());
            if (now.canBeReplaced() && !now.equals(entry.getValue())) {
                pay(world, entry.getKey(), entry.getValue(), bill);
            }
        }
        for (BlockPos pos : compiled.air()) {
            breaks(world, pos, world.getBlockState(pos), bill);
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (BlockPos origin : cleared) {
            for (int x = 0; x <= 8; x++) {
                for (int y = 0; y <= 8; y++) {
                    for (int z = 0; z <= 8; z++) {
                        pos.set(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
                        breaks(world, pos, world.getBlockState(pos), bill);
                    }
                }
            }
        }
        return bill;
    }

    /**
     * Item id -> count over the slots an apply may pay from: the main inventory (hotbar included) and
     * the off-hand. What the player wears is never counted or taken: a carved pumpkin or a head on
     * the head slot is a block, and losing it to a K would be a surprise.
     */
    public static Map<String, Integer> have(Player player) {
        Map<String, Integer> out = new HashMap<>();
        for (ItemStack stack : payable(player.getInventory())) {
            if (!stack.isEmpty()) {
                out.merge(id(stack.getItem()), stack.getCount(), Integer::sum);
            }
        }
        return out;
    }

    /** The main inventory, then the off-hand; never the armour slots. */
    private static List<ItemStack> payable(Inventory inventory) {
        List<ItemStack> out = new ArrayList<>(inventory.items);
        out.addAll(inventory.offhand);
        return out;
    }

    /** Removes what {@code bill} needs from the inventory; call only after {@link BlockBill#missing} came back empty. */
    public static void take(ServerPlayer player, BlockBill bill) {
        Inventory inventory = player.getInventory();
        for (Map.Entry<String, Integer> entry : bill.need().entrySet()) {
            Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(entry.getKey()));
            int left = entry.getValue();
            for (ItemStack stack : payable(inventory)) {
                if (left <= 0) {
                    break;
                }
                if (stack.is(item)) {
                    int used = Math.min(left, stack.getCount());
                    stack.shrink(used);
                    left -= used;
                }
            }
        }
        inventory.setChanged();
        player.containerMenu.broadcastChanges();
    }

    /**
     * Gives back what an apply took (survival undo, review #80): item id -> count into the inventory, the
     * rest dropped at the player's feet. Returns how many items that was.
     */
    public static int give(ServerPlayer player, Map<String, Integer> items) {
        int total = 0;
        for (Map.Entry<String, Integer> entry : items.entrySet()) {
            Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(entry.getKey()));
            int left = entry.getValue();
            total += left;
            while (left > 0) {
                int count = Math.min(left, item.getMaxStackSize());
                left -= count;
                ItemStack stack = new ItemStack(item, count);
                if (!player.getInventory().add(stack) && !stack.isEmpty()) {
                    player.drop(stack, false);
                }
            }
        }
        player.getInventory().setChanged();
        player.containerMenu.broadcastChanges();
        return total;
    }

    /** The item's display name ("Spruce Planks"), for the shortfall list. */
    public static String name(String itemId) {
        Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(itemId));
        return new ItemStack(item).getHoverName().getString();
    }

    /** The block's display name ("Lava"), for blocks that have no item. */
    public static String blockName(String blockId) {
        return BuiltInRegistries.BLOCK.get(new ResourceLocation(blockId)).getName().getString();
    }

    /** The whole shortfall, one chat line per kind, most missing first. */
    public static void tell(ServerPlayer player, Map<String, Integer> missing) {
        player.sendSystemMessage(Component.literal("QCCore: blocks missing for this plan (" + missing.size() + " kind"
                + (missing.size() == 1 ? "" : "s") + "):"));
        for (Map.Entry<String, Integer> entry : missing.entrySet()) {
            player.sendSystemMessage(Component.literal("  " + entry.getValue() + " × " + name(entry.getKey())));
        }
    }

    private static void breaks(BlockGetter world, BlockPos pos, BlockState now, BlockBill bill) {
        if (!now.isAir() && now.getDestroySpeed(world, pos) < 0) {
            bill.unbreakable(BuiltInRegistries.BLOCK.getKey(now.getBlock()).toString());
        }
    }

    private static void pay(BlockGetter world, BlockPos pos, BlockState state, BlockBill bill) {
        if (state.isAir() || state.is(Blocks.WATER) || state.is(Blocks.BUBBLE_COLUMN)) {
            return;
        }
        int count = count(state);
        if (count == 0) {
            return;
        }
        Block block = state.getBlock();
        if (block instanceof FlowerPotBlock pot && pot.getContent() != Blocks.AIR) {
            bill.add(id(Items.FLOWER_POT), 1);
            item(world, pos, pot.getContent().defaultBlockState(), bill, 1);
            return;
        }
        item(world, pos, state, bill, count);
    }

    private static void item(BlockGetter world, BlockPos pos, BlockState state, BlockBill bill, int count) {
        Item item = state.getBlock().asItem();
        if (item == Items.AIR) {
            // blocks without an item of their own (water cauldron, wall variants of mods) pick as one
            ItemStack picked = state.getBlock().getCloneItemStack(world, pos, state);
            item = picked.isEmpty() ? Items.AIR : picked.getItem();
        }
        if (item == Items.AIR) {
            bill.noItem(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        } else {
            bill.add(id(item), count);
        }
    }

    /** How many items one placed state stands for. */
    static int count(BlockState state) {
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            return 0;
        }
        if (state.hasProperty(BlockStateProperties.BED_PART) && state.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD) {
            return 0;
        }
        if (state.hasProperty(BlockStateProperties.SLAB_TYPE) && state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE) {
            return 2;
        }
        if (state.hasProperty(BlockStateProperties.CANDLES)) {
            return state.getValue(BlockStateProperties.CANDLES);
        }
        if (state.hasProperty(BlockStateProperties.PICKLES)) {
            return state.getValue(BlockStateProperties.PICKLES);
        }
        if (state.hasProperty(BlockStateProperties.EGGS)) {
            return state.getValue(BlockStateProperties.EGGS);
        }
        if (state.is(Blocks.SNOW) && state.hasProperty(BlockStateProperties.LAYERS)) {
            return state.getValue(BlockStateProperties.LAYERS);
        }
        return 1;
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }
}
