package com.qccore.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.qccore.core.QcResult;
import com.qccore.core.plan.BlockBill;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.Join;
import com.qccore.core.plan.PlanCompiler;
import com.qccore.core.plan.QcPlan;
import com.qccore.core.plan.RoadJoin;
import com.qccore.core.plan.Surroundings;
import com.qccore.world.QcPlanService;
import com.qccore.world.QcSurroundings;
import com.qccore.world.QcSurvival;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Ghost blocks of the plan: the compiled blocks (units with their masks, roads, ground fill) drawn
 * translucent in place, the way Effortless Building previews a placement. Only positions whose world block
 * differs are drawn, within {@link #RANGE} blocks of the camera and at most {@link #LIMIT}. The
 * compilation is cached until the plan, the palette or the anchor changes, and the drawn blocks are
 * baked into a vertex buffer that is reused frame to frame (see {@link #render}).
 *
 * <p>When the plan rebuilds standing parts (a new part of the same building, {@link Join}; a road it
 * meets, {@link RoadJoin}), the ghost shows how they change, as the apply will (T28): a ghost that
 * replaces a standing block is drawn a hair larger, so it shows over that block instead of hiding inside
 * it, and the standing blocks the apply takes down (cleared from a rebuilt cell, left-over eaves or roof
 * ends outside it, old road furniture in a rebuilt road's headroom) are drawn red.
 */
public final class QcBlockPreview {
	private static final double RANGE = 64.0;
	/** Opacity of a ghost block, 0..255. */
	private static final int ALPHA = 110;
	/** Opacity of the red tint over a standing block the apply takes down. */
	private static final int REMOVED_ALPHA = 150;
	/** Scale of a ghost drawn over a standing block, so it isn't hidden inside it. */
	private static final float OVER = 1.004F;
	private static final int LIMIT = 20000;
	/** Plans touching more cells than this are not compiled for the preview (a 1024-unit plan is ~700k blocks). */
	private static final int CELL_LIMIT = 1024;

	private static int version = -1;
	private static BlockPos anchor;
	private static Map<BlockPos, BlockState> blocks = Map.of();
	/** Standing blocks the apply takes down from the parts it rebuilds, with their state when compiled. */
	private static Map<BlockPos, BlockState> removed = Map.of();
	private static String problem;
	/** The last compile and the unit origins whose cells its apply clears, for {@link #bill}. */
	private static PlanCompiler.Compiled compiled;
	private static List<BlockPos> cleared = List.of();

	/** Camera travel, in blocks, before the baked ghost mesh is rebuilt round the new position. */
	private static final double REBUILD_MOVE = 16.0;
	/** Ticks before the mesh is rebuilt anyway, so blocks set by hand (ghosts now equal to them) drop out. */
	private static final int REBUILD_TICKS = 100;
	private static VertexBuffer mesh;
	private static BufferBuilder builder;
	private static boolean meshFilled;
	private static BlockPos meshOrigin = BlockPos.ZERO;
	private static BlockPos meshAnchor;
	private static Vec3 meshCamera;
	private static int meshVersion = -1;
	private static long meshTick;
	/** Ghosts that aren't plain block models, drawn each frame. */
	private static List<Map.Entry<BlockPos, BlockState>> special = List.of();

	private QcBlockPreview() {
	}

	/** The first compile problem of the current plan (an unknown road block...), or {@code null}. */
	public static String problem() {
		return problem;
	}

	/**
	 * The notes of the current plan's compile (doors onto nothing, unreachable units, one facade on every
	 * face...), the ones the apply message would name only after K; empty without a compiled plan.
	 */
	public static List<String> notes() {
		refresh();
		return compiled == null ? List.of() : compiled.notes();
	}

	private static int rolesVersion = -1;
	private static com.qccore.core.qc.District.Result roles;

	/** Per style, the required roles the plan's buildings and roads reach without a block. */
	public static Map<String, java.util.Set<String>> missing() {
		ensureRoles();
		return roles == null ? Map.of() : roles.missing();
	}

	/** The door sides (bit = side ordinal, N E S W) of the plan's buildings, as the generator places them. */
	public static Map<Cell, Integer> doors() {
		ensureRoles();
		return roles == null ? Map.of() : roles.doors();
	}

	/** The plan's road stair cells and the way each climbs (T43 #83 pick 1); empty when too big to compile. */
	public static Map<Cell, com.qccore.core.UnitSide> stairs() {
		ensureRoles();
		return roles == null ? Map.of() : roles.stairs();
	}

	/** Per style, every role the plan's buildings and roads reach. */
	public static Map<String, java.util.Set<String>> reached() {
		ensureRoles();
		return roles == null ? Map.of() : roles.reached();
	}

	private static void ensureRoles() {
		if (rolesVersion == QcClientState.planVersion) {
			return;
		}
		rolesVersion = QcClientState.planVersion;
		if (QcClientState.plan.cells().size() > CELL_LIMIT) {
			roles = null;
			return;
		}
		try {
			roles = com.qccore.core.qc.District.build(QcClientState.plan);
		} catch (RuntimeException e) {
			roles = null;
		}
	}

	/**
	 * Whether the plan touches too many cells to be compiled on the client: no ghosts, block count,
	 * bill or unset roles then, and only K counts it.
	 */
	public static boolean tooBig() {
		return QcClientState.plan.cells().size() > CELL_LIMIT;
	}

	/** How many cells a plan may touch and still be previewed. */
	public static int cellLimit() {
		return CELL_LIMIT;
	}

	/** How many blocks the plan places, as last compiled. */
	public static int size() {
		return blocks.size();
	}

	/** How many standing blocks the apply takes down from the parts it rebuilds, as last compiled. */
	public static int removedCount() {
		return removed.size();
	}

	static void refresh() {
		if (version == QcClientState.planVersion && QcClientState.anchor != null && QcClientState.anchor.equals(anchor)) {
			return;
		}
		version = QcClientState.planVersion;
		anchor = QcClientState.anchor;
		removed = Map.of();
		compiled = null;
		cleared = List.of();
		if (anchor == null || QcClientState.plan.isEmpty()) {
			blocks = Map.of();
			problem = null;
			return;
		}
		if (QcClientState.plan.cells().size() > CELL_LIMIT) {
			blocks = Map.of();
			problem = null;
			return;
		}
		try {
			Surroundings around = QcSurroundings.of(QcClientState.nearbyUnits.values(), anchor);
			// the same join the server's apply makes, so the ghost shows the standing part it rebuilds
			QcPlan joined = Join.join(QcClientState.plan, around);
			PlanCompiler.Compiled compiled = PlanCompiler.compile(joined, QcClientState.palette, anchor, around);
			blocks = compiled.forExport(false);
			problem = QcResult.first(compiled.problems());
			BlockGetter level = Minecraft.getInstance().level;
			if (level != null) {
				removed = takenDown(level, QcClientState.plan, joined, around, compiled);
			}
			QcBlockPreview.compiled = compiled;
			cleared = QcPlanService.fullOrigins(joined, anchor);
		} catch (RuntimeException e) {
			blocks = Map.of();
			removed = Map.of();
			compiled = null;
			cleared = List.of();
			problem = "preview failed: " + e.getMessage();
		}
	}

	/**
	 * Ticks between two bills of an unchanged plan, so blocks placed or mined by hand show up (as the
	 * ghost mesh does). The inventory side is compared every frame by the HUD, so gathered blocks
	 * count at once.
	 */
	private static final int BILL_TICKS = REBUILD_TICKS;
	private static BlockBill bill;
	private static int billVersion = -1;
	private static BlockPos billAnchor;
	private static long billTick;

	/**
	 * What K would cost a survival player right now ({@link QcSurvival#bill}, as the server counts it),
	 * against the client's view of the world: {@code null} without a compiled plan or while it has a
	 * problem (K would refuse it for that first). Recounted when the plan changes and every
	 * {@link #BILL_TICKS}; a full count reads every planned position and cleared cell, too much for
	 * every frame of a big plan. Blocks in chunks the client hasn't
	 * loaded count as missing from the world, so far away the server may find a little less to pay.
	 */
	public static BlockBill bill(BlockGetter level, long gameTime) {
		refresh();
		if (compiled == null || problem != null || !compiled.problems().isEmpty()) {
			return null;
		}
		if (bill == null || billVersion != version || !java.util.Objects.equals(billAnchor, anchor)
				|| gameTime - billTick >= BILL_TICKS || gameTime < billTick) {
			bill = QcSurvival.bill(level, compiled, cleared);
			billVersion = version;
			billAnchor = anchor;
			billTick = gameTime;
		}
		return bill;
	}

	/**
	 * The standing blocks the apply takes down from the parts it rebuilds: in a rebuilt building cell
	 * whatever the joined build doesn't place there (the footprint clear, which keeps the shared planes of
	 * a standing neighbour), outside it the old part's left-overs ({@link QcPlanService#stale}), and in the
	 * headroom of a rebuilt road cell its old furniture. Empty when the plan rebuilds nothing.
	 */
	private static Map<BlockPos, BlockState> takenDown(BlockGetter level, QcPlan planned, QcPlan joined,
			Surroundings around, PlanCompiler.Compiled compiled) {
		Set<Cell> rebuilt = Join.rebuilt(planned, joined, around);
		Set<Cell> roads = new HashSet<>(RoadJoin.join(joined, around).roads().keySet());
		roads.removeAll(joined.roads().keySet());
		if (rebuilt.isEmpty() && roads.isEmpty()) {
			return Map.of();
		}
		Map<BlockPos, BlockState> out = new LinkedHashMap<>();
		if (!rebuilt.isEmpty()) {
			for (BlockPos pos : QcPlanService.stale(level, joined, rebuilt, QcClientState.palette, anchor, around, compiled)) {
				out.put(pos, level.getBlockState(pos));
			}
			// the cells whose planes the footprint clear keeps: every standing record (buildings and roads)
			// the plan doesn't clear itself, as QcPlanService.apply passes them to QcWorldOps.clearFootprint
			Set<BlockPos> neighbours = new HashSet<>(QcClientState.nearbyUnits.keySet());
			neighbours.removeAll(QcPlanService.fullOrigins(joined, anchor));
			for (Cell cell : rebuilt) {
				BlockPos origin = PlanCompiler.origin(anchor, cell);
				for (BlockPos p : BlockPos.betweenClosed(origin, origin.offset(8, 8, 8))) {
					if (compiled.blocks().containsKey(p) || QcPlanService.insideCells(neighbours, p, anchor)) {
						continue;
					}
					BlockState state = level.getBlockState(p);
					if (!state.isAir()) {
						out.put(p.immutable(), state);
					}
				}
			}
		}
		for (BlockPos p : compiled.air()) {
			Cell cell = new Cell(Math.floorDiv(p.getX() - anchor.getX(), 8), Math.floorDiv(p.getY() - anchor.getY(), 8),
					Math.floorDiv(p.getZ() - anchor.getZ(), 8));
			if (roads.contains(cell)) {
				BlockState state = level.getBlockState(p);
				if (!state.isAir()) {
					out.put(p, state);
				}
			}
		}
		return out;
	}

	/**
	 * Draws the ghost blocks; {@code matrices} is already translated by minus the camera position. The
	 * ghost and red blocks are baked into one translucent vertex buffer ({@link #mesh}) and only rebuilt
	 * when the plan or anchor changes, the camera moves {@link #REBUILD_MOVE} blocks from where it was
	 * built, or {@link #REBUILD_TICKS} have passed (so blocks placed by hand show up); every other frame
	 * just draws that buffer (T27, user: "it was the bigger the more laggy"). Its faces are sorted for
	 * the camera position it was built at, so translucency can glitch a little until the next rebuild.
	 * Blocks that aren't plain models (chests, signs, ...) are few and still drawn each frame.
	 */
	static void render(Minecraft client, PoseStack matrices, Vec3 camera) {
		refresh();
		if (!QcClientState.blockPreview || blocks.isEmpty() && removed.isEmpty() || client.level == null) {
			return;
		}
		long now = client.level.getGameTime();
		if (meshVersion != version || !java.util.Objects.equals(meshAnchor, anchor) || meshCamera == null
				|| camera.distanceToSqr(meshCamera) > REBUILD_MOVE * REBUILD_MOVE
				|| now - meshTick >= REBUILD_TICKS || now < meshTick) {
			build(client, camera, now);
		}
		if (meshFilled) {
			RenderType type = RenderType.translucent();
			type.setupRenderState();
			matrices.pushPose();
			matrices.translate(meshOrigin.getX(), meshOrigin.getY(), meshOrigin.getZ());
			mesh.bind();
			mesh.drawWithShader(matrices.last().pose(), RenderSystem.getProjectionMatrix(), RenderSystem.getShader());
			VertexBuffer.unbind();
			matrices.popPose();
			type.clearRenderState();
		}
		if (!special.isEmpty()) {
			BlockRenderDispatcher renderer = client.getBlockRenderer();
			MultiBufferSource.BufferSource consumers = client.renderBuffers().bufferSource();
			for (Map.Entry<BlockPos, BlockState> entry : special) {
				BlockPos pos = entry.getKey();
				matrices.pushPose();
				matrices.translate(pos.getX(), pos.getY(), pos.getZ());
				renderer.renderSingleBlock(entry.getValue(), matrices, consumers,
						LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
				matrices.popPose();
			}
			consumers.endBatch();
		}
	}

	/**
	 * Bakes the ghost and red blocks within reach of {@code camera} ({@link #RANGE} plus the
	 * {@link #REBUILD_MOVE} the camera may wander before the next rebuild) into {@link #mesh}, block
	 * positions relative to {@link #meshOrigin} so the floats stay exact far from the world origin.
	 */
	private static void build(Minecraft client, Vec3 camera, long now) {
		meshVersion = version;
		meshAnchor = anchor;
		meshCamera = camera;
		meshTick = now;
		meshOrigin = BlockPos.containing(camera);
		List<Map.Entry<BlockPos, BlockState>> specials = new ArrayList<>();
		double reach = (RANGE + REBUILD_MOVE) * (RANGE + REBUILD_MOVE);
		BlockRenderDispatcher renderer = client.getBlockRenderer();
		if (builder == null) {
			builder = new BufferBuilder(1 << 16);
		}
		builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
		PoseStack local = new PoseStack();
		int drawn = 0;
		for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
			BlockPos pos = entry.getKey();
			if (camera.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > reach) {
				continue;
			}
			BlockState standing = client.level.getBlockState(pos);
			BlockState state = entry.getValue();
			if (standing.equals(state)) {
				continue;
			}
			if (state.getRenderShape() != RenderShape.MODEL) {
				specials.add(entry);
			} else {
				local.pushPose();
				local.translate(pos.getX() - meshOrigin.getX(), pos.getY() - meshOrigin.getY(), pos.getZ() - meshOrigin.getZ());
				if (!standing.isAir()) {
					// replaces a standing block: a hair larger, or the ghost hides inside it
					grow(local, OVER);
				}
				int color = client.getBlockColors().getColor(state, null, null, 0);
				renderer.getModelRenderer().renderModel(local.last(), new AlphaConsumer(builder, ALPHA, 1F, 1F, 1F), state,
						renderer.getBlockModel(state),
						(color >> 16 & 255) / 255.0F, (color >> 8 & 255) / 255.0F, (color & 255) / 255.0F,
						LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
				local.popPose();
			}
			if (++drawn >= LIMIT) {
				break;
			}
		}
		// what the apply takes down from the standing parts it rebuilds: the standing block, tinted red
		for (Map.Entry<BlockPos, BlockState> entry : removed.entrySet()) {
			if (drawn >= LIMIT) {
				break;
			}
			BlockPos pos = entry.getKey();
			if (camera.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > reach) {
				continue;
			}
			BlockState state = client.level.getBlockState(pos);
			if (state.isAir() || state.getRenderShape() != RenderShape.MODEL) {
				continue;
			}
			local.pushPose();
			local.translate(pos.getX() - meshOrigin.getX(), pos.getY() - meshOrigin.getY(), pos.getZ() - meshOrigin.getZ());
			grow(local, OVER * OVER);
			int color = client.getBlockColors().getColor(state, client.level, pos, 0);
			renderer.getModelRenderer().renderModel(local.last(), new AlphaConsumer(builder, REMOVED_ALPHA, 1F, 0.25F, 0.25F),
					state, renderer.getBlockModel(state),
					(color >> 16 & 255) / 255.0F, (color >> 8 & 255) / 255.0F, (color & 255) / 255.0F,
					LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
			local.popPose();
			drawn++;
		}
		special = specials;
		builder.setQuadSorting(VertexSorting.byDistance((float) (camera.x - meshOrigin.getX()),
				(float) (camera.y - meshOrigin.getY()), (float) (camera.z - meshOrigin.getZ())));
		BufferBuilder.RenderedBuffer baked = builder.endOrDiscardIfEmpty();
		meshFilled = baked != null;
		if (baked != null) {
			if (mesh == null) {
				mesh = new VertexBuffer(VertexBuffer.Usage.STATIC);
			}
			mesh.bind();
			mesh.upload(baked);
			VertexBuffer.unbind();
		}
	}

	/** Scales the unit block at the pose's origin by {@code scale} round its centre. */
	private static void grow(PoseStack matrices, float scale) {
		matrices.translate(0.5, 0.5, 0.5);
		matrices.scale(scale, scale, scale);
		matrices.translate(-0.5, -0.5, -0.5);
	}

	/**
	 * Passes every vertex through, with a fixed alpha and the colour multiplied by a tint: the ghost look
	 * (white tint) and the red of a block the apply takes down, on the translucent block-atlas layer.
	 */
	static final class AlphaConsumer implements VertexConsumer {
		private final VertexConsumer delegate;
		private final int alpha;
		private final float red;
		private final float green;
		private final float blue;

		AlphaConsumer(VertexConsumer delegate, int alpha, float red, float green, float blue) {
			this.delegate = delegate;
			this.alpha = alpha;
			this.red = red;
			this.green = green;
			this.blue = blue;
		}

		@Override
		public VertexConsumer vertex(double x, double y, double z) {
			this.delegate.vertex(x, y, z);
			return this;
		}

		@Override
		public VertexConsumer color(int red, int green, int blue, int ignored) {
			this.delegate.color((int) (red * this.red), (int) (green * this.green), (int) (blue * this.blue), this.alpha);
			return this;
		}

		@Override
		public VertexConsumer uv(float u, float v) {
			this.delegate.uv(u, v);
			return this;
		}

		@Override
		public VertexConsumer overlayCoords(int u, int v) {
			this.delegate.overlayCoords(u, v);
			return this;
		}

		@Override
		public VertexConsumer uv2(int u, int v) {
			this.delegate.uv2(u, v);
			return this;
		}

		@Override
		public VertexConsumer normal(float x, float y, float z) {
			this.delegate.normal(x, y, z);
			return this;
		}

		@Override
		public void endVertex() {
			this.delegate.endVertex();
		}

		@Override
		public void defaultColor(int red, int green, int blue, int ignored) {
			this.delegate.defaultColor((int) (red * this.red), (int) (green * this.green), (int) (blue * this.blue), this.alpha);
		}

		@Override
		public void unsetDefaultColor() {
			this.delegate.unsetDefaultColor();
		}
	}
}
