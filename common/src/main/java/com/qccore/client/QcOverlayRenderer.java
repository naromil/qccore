package com.qccore.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.qccore.client.QcInteraction.Cursor;
import com.qccore.core.QcUnit;
import com.qccore.core.UnitLayers;
import com.qccore.core.UnitPos;
import com.qccore.core.UnitSide;
import com.qccore.core.plan.Cell;
import com.qccore.core.qc.District;
import com.qccore.core.plan.Modifiers;
import com.qccore.world.QcUnitRecord;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.util.Map;
import java.util.Set;

/**
 * Draws the plan in the world: ghost blocks of what it would place ({@link QcBlockPreview}), the
 * unit cells of every layer as a wireframe (partial-component units in purple), the wall and gate
 * plates, cleared cells, road plates, the shape in progress in the tool's colour, the mirror planes,
 * the cursor cell and the markers for reported units and the anchor.
 */
public final class QcOverlayRenderer {

	private static final float CURSOR_LAYER_RED = 0.98F;
	private static final float CURSOR_LAYER_GREEN = 0.86F;
	private static final float CURSOR_LAYER_BLUE = 0.30F;
	private static final float LAYER_RED = 0.35F;
	private static final float LAYER_GREEN = 0.65F;
	private static final float LAYER_BLUE = 0.95F;
	private static final float LAYER_ALPHA = 0.30F;
	private static final float LAYER_OPAQUE_ALPHA = 0.9F;
	private static final float WALL_RED = 0.29F;
	private static final float WALL_GREEN = 0.66F;
	private static final float WALL_BLUE = 1.0F;
	private static final float GATE_RED = 0.27F;
	private static final float GATE_GREEN = 0.88F;
	private static final float GATE_BLUE = 0.48F;
	private static final float MARKER_RED = 0.95F;
	private static final float MARKER_GREEN = 0.75F;
	private static final float MARKER_BLUE = 0.20F;
	private static final float ANCHOR_RED = 0.20F;
	private static final float ANCHOR_GREEN = 0.95F;
	private static final float ANCHOR_BLUE = 0.55F;
	private static final float PARTIAL_RED = 0.75F;
	private static final float PARTIAL_GREEN = 0.45F;
	private static final float PARTIAL_BLUE = 0.95F;
	private static final float MIRROR_RED = 0.95F;
	private static final float MIRROR_GREEN = 0.3F;
	private static final float MIRROR_BLUE = 0.85F;
	/** Half the length of a drawn mirror plane, in blocks. */
	private static final double MIRROR_REACH = 48.0;

	/** Cells further than this from the camera are not drawn. */
	private static final double VIEW_RANGE = 128.0;
	/** Hard cap on the cell boxes of one frame. */
	private static final int CELL_LIMIT = 2048;
	/** Outward offset of a wall plate from the shared unit face. */
	private static final double PLATE_OFFSET = 0.02;
	/** How far the beams of a preview frame sit inside their block, so shared edges stay apart. */
	private static final double FRAME_INSET = 0.06;
	/** Above this many preview cells the frames are simplified to one box per cell. */
	private static final int FRAME_LIMIT = 256;
	/** Edge length of the anchor and reported-unit markers. */
	private static final double MARKER_SIZE = 0.15;

	private QcOverlayRenderer() {
	}

	/**
	 * Draws one frame. The loader glue calls it right after the translucent terrain pass (Fabric
	 * {@code WorldRenderEvents.AFTER_TRANSLUCENT}, Forge {@code RenderLevelStageEvent} at
	 * {@code AFTER_TRANSLUCENT_BLOCKS}) with the world pose stack and the camera; the lines are drawn
	 * into the shared buffer source and flushed before returning.
	 */
	public static void render(PoseStack matrices, Camera camera) {
		Minecraft client = Minecraft.getInstance();
		if (!QcClientState.active || !QcClientState.overlayVisible || client.level == null
				|| QcClientState.anchor == null) {
			return;
		}
		Vec3 cameraPos = camera.getPosition();
		Cursor cursor = QcInteraction.cursor(client);
		matrices.pushPose();
		try {
			matrices.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
			QcBlockPreview.render(client, matrices, cameraPos);
			MultiBufferSource.BufferSource consumers = client.renderBuffers().bufferSource();
			VertexConsumer vertices = consumers.getBuffer(RenderType.lines());
			drawCells(matrices, vertices, cameraPos, cursor);
			drawWalls(matrices, vertices);
			drawPlanExtras(matrices, vertices, cameraPos);
			Set<Cell> preview = QcInteraction.previewCells(client);
			drawShape(client, matrices, vertices, preview);
			drawCursor(matrices, vertices, cursor, preview);
			drawMarkers(matrices, vertices);
			consumers.endBatch(RenderType.lines());
		} finally {
			matrices.popPose();
		}
	}

	/** Every unit cell of every layer; the cursor layer is highlighted. */
	private static void drawCells(PoseStack matrices, VertexConsumer vertices, Vec3 camera, Cursor cursor) {
		UnitLayers layers = QcClientState.plan.units();
		int drawn = 0;
		for (int layer : layers.layerKeys()) {
			Map<UnitPos, QcUnit> units = layers.peekLayer(layer);
			if (units == null) {
				continue;
			}
			for (UnitPos cell : units.keySet()) {
				BlockPos origin = QcInteraction.cellOrigin(cell, layer);
				if (camera.distanceToSqr(origin.getX() + 4.0, origin.getY() + 4.0, origin.getZ() + 4.0)
						> VIEW_RANGE * VIEW_RANGE) {
					continue;
				}
				if (drawn >= CELL_LIMIT) {
					return;
				}
				boolean current = cursor != null && cursor.layer() == layer;
				String room = QcClientState.plan.room(Cell.of(cell, layer));
				if (com.qccore.core.plan.QcPlan.HOLLOW.equals(room) || com.qccore.core.plan.QcPlan.HOLLOW_ROOF.equals(room)) {
					// #106: a hollow cell is no unit (no posts or beams in the room): an inset box, open to the
					// roof drawn with its top edges raised to the next floor
					drawHollow(matrices, vertices, origin, com.qccore.core.plan.QcPlan.HOLLOW_ROOF.equals(room),
							current ? LAYER_OPAQUE_ALPHA : LAYER_ALPHA);
					drawn++;
					continue;
				}
				boolean partial = !District.generates(QcClientState.plan, Cell.of(cell, layer));
				drawBox(matrices, vertices, origin, 8.0,
						current ? CURSOR_LAYER_RED : partial ? PARTIAL_RED : LAYER_RED,
						current ? CURSOR_LAYER_GREEN : partial ? PARTIAL_GREEN : LAYER_GREEN,
						current ? CURSOR_LAYER_BLUE : partial ? PARTIAL_BLUE : LAYER_BLUE,
						current ? LAYER_OPAQUE_ALPHA : LAYER_ALPHA);
				drawn++;
			}
		}
	}

	/**
	 * One plate per unit and horizontal side whose wall flag is set; the gate flag only changes its
	 * colour, exactly as QCSimple draws a dashed gate line instead of a solid wall line.
	 */
	private static void drawWalls(PoseStack matrices, VertexConsumer vertices) {
		UnitLayers layers = QcClientState.plan.units();
		for (int layer : layers.layerKeys()) {
			Map<UnitPos, QcUnit> units = layers.peekLayer(layer);
			if (units == null) {
				continue;
			}
			for (Map.Entry<UnitPos, QcUnit> entry : units.entrySet()) {
				UnitPos cell = entry.getKey();
				QcUnit unit = entry.getValue();
				BlockPos origin = QcInteraction.cellOrigin(cell, layer);
				for (UnitSide side : UnitSide.values()) {
					if (!units.containsKey(QcInteraction.neighbour(cell, side))) {
						continue;
					}
					if (QcInteraction.hasWallFlag(unit, side)) {
						drawPlate(matrices, vertices, origin, side, QcInteraction.isGateFlag(unit, side));
					}
				}
			}
		}
	}

	/** The shared face plane between two units, pushed outwards so it does not z-fight. */
	private static void drawPlate(PoseStack matrices, VertexConsumer vertices, BlockPos origin, UnitSide side, boolean gate) {
		float red = gate ? GATE_RED : WALL_RED;
		float green = gate ? GATE_GREEN : WALL_GREEN;
		float blue = gate ? GATE_BLUE : WALL_BLUE;
		double lowX = origin.getX() + 1.0;
		double lowY = origin.getY() + 1.0;
		double lowZ = origin.getZ() + 1.0;
		double highX = origin.getX() + 7.0;
		double highY = origin.getY() + 7.0;
		double highZ = origin.getZ() + 7.0;
		switch (side) {
			case NORTH -> LevelRenderer.renderLineBox(matrices, vertices, lowX, lowY, origin.getZ() - PLATE_OFFSET,
					highX, highY, origin.getZ() - PLATE_OFFSET, red, green, blue, LAYER_OPAQUE_ALPHA);
			case SOUTH -> LevelRenderer.renderLineBox(matrices, vertices, lowX, lowY, origin.getZ() + 8.0 + PLATE_OFFSET,
					highX, highY, origin.getZ() + 8.0 + PLATE_OFFSET, red, green, blue, LAYER_OPAQUE_ALPHA);
			case WEST -> LevelRenderer.renderLineBox(matrices, vertices, origin.getX() - PLATE_OFFSET, lowY, lowZ,
					origin.getX() - PLATE_OFFSET, highY, highZ, red, green, blue, LAYER_OPAQUE_ALPHA);
			case EAST -> LevelRenderer.renderLineBox(matrices, vertices, origin.getX() + 8.0 + PLATE_OFFSET, lowY, lowZ,
					origin.getX() + 8.0 + PLATE_OFFSET, highY, highZ, red, green, blue, LAYER_OPAQUE_ALPHA);
		}
	}

	/** Cleared cells (an orange inner box) and road cells (a grey plate on the floor plane, 7 wide). */
	private static void drawPlanExtras(PoseStack matrices, VertexConsumer vertices, Vec3 camera) {
		int drawn = 0;
		for (Cell cell : QcClientState.plan.clears()) {
			BlockPos origin = QcInteraction.cellOrigin(cell.pos(), cell.layer());
			if (far(camera, origin) || drawn++ >= CELL_LIMIT) {
				continue;
			}
			LevelRenderer.renderLineBox(matrices, vertices, origin.getX() + 0.3, origin.getY() + 1.0, origin.getZ() + 0.3,
					origin.getX() + 8.7, origin.getY() + 8.7, origin.getZ() + 8.7,
					QcTool.CLEAR.red, QcTool.CLEAR.green, QcTool.CLEAR.blue, LAYER_OPAQUE_ALPHA);
		}
		for (Cell cell : QcClientState.plan.roads().keySet()) {
			BlockPos origin = QcInteraction.cellOrigin(cell.pos(), cell.layer());
			if (far(camera, origin) || drawn++ >= CELL_LIMIT) {
				continue;
			}
			LevelRenderer.renderLineBox(matrices, vertices, origin.getX() + 1.0, origin.getY() + 1.02, origin.getZ() + 1.0,
					origin.getX() + 8.0, origin.getY() + 1.02, origin.getZ() + 8.0,
					QcTool.ROAD.red, QcTool.ROAD.green, QcTool.ROAD.blue, LAYER_OPAQUE_ALPHA);
		}
		// T43 #83 pick 1: a road stair cell gets its own outline and an arrow up the way it climbs
		for (Map.Entry<Cell, UnitSide> stair : QcBlockPreview.stairs().entrySet()) {
			BlockPos origin = QcInteraction.cellOrigin(stair.getKey().pos(), stair.getKey().layer());
			if (far(camera, origin)) {
				continue;
			}
			drawStair(matrices, vertices, origin, stair.getValue());
		}
	}

	private static final float HOLLOW_RED = 0.45F;
	private static final float HOLLOW_GREEN = 0.85F;
	private static final float HOLLOW_BLUE = 1.0F;

	/** A hollow cell: a sky-blue box inset 1.5 blocks; open to the roof, a second box over it to its top plane. */
	private static void drawHollow(PoseStack matrices, VertexConsumer vertices, BlockPos origin, boolean roof, float alpha) {
		double x = origin.getX(), y = origin.getY(), z = origin.getZ();
		LevelRenderer.renderLineBox(matrices, vertices, x + 1.5, y + 1.5, z + 1.5, x + 7.5, y + 7.5, z + 7.5,
				HOLLOW_RED, HOLLOW_GREEN, HOLLOW_BLUE, alpha);
		if (roof) {
			LevelRenderer.renderLineBox(matrices, vertices, x + 3.0, y + 7.5, z + 3.0, x + 6.0, y + 9.5, z + 6.0,
					HOLLOW_RED, HOLLOW_GREEN, HOLLOW_BLUE, alpha);
		}
	}

	private static final float STAIR_RED = 1.0F;
	private static final float STAIR_GREEN = 0.72F;
	private static final float STAIR_BLUE = 0.18F;

	/** A stair cell: an amber box round the cell and a ramp arrow from the floor behind to the floor above ahead. */
	private static void drawStair(PoseStack matrices, VertexConsumer vertices, BlockPos origin, UnitSide climb) {
		double x0 = origin.getX(), y0 = origin.getY(), z0 = origin.getZ();
		LevelRenderer.renderLineBox(matrices, vertices, x0 + 0.6, y0 + 1.04, z0 + 0.6, x0 + 8.4, y0 + 8.4, z0 + 8.4,
				STAIR_RED, STAIR_GREEN, STAIR_BLUE, LAYER_OPAQUE_ALPHA);
		// the ramp, in the cell's middle, from along 1 (y 1) to along 8 (y 8), then the head
		double[] from = at(origin, climb, 1.0, 4.5);
		double[] to = at(origin, climb, 8.0, 4.5);
		double[] left = at(origin, climb, 6.5, 3.0);
		double[] right = at(origin, climb, 6.5, 6.0);
		line(matrices, vertices, from[0], y0 + 1.2, from[1], to[0], y0 + 8.6, to[1]);
		line(matrices, vertices, left[0], y0 + 7.1, left[1], to[0], y0 + 8.6, to[1]);
		line(matrices, vertices, right[0], y0 + 7.1, right[1], to[0], y0 + 8.6, to[1]);
	}

	/** (x, z) of a point {@code along} the climb from the plane behind and {@code across} it, in world blocks. */
	private static double[] at(BlockPos origin, UnitSide climb, double along, double across) {
		double x = origin.getX(), z = origin.getZ();
		return switch (climb) {
			case EAST -> new double[]{x + along, z + across};
			case WEST -> new double[]{x + 9.0 - along, z + 9.0 - across};
			case SOUTH -> new double[]{x + 9.0 - across, z + along};
			case NORTH -> new double[]{x + across, z + 9.0 - along};
		};
	}

	/** One line segment in stair colour: a vertex pair in the lines render type, its normal along the segment. */
	private static void line(PoseStack matrices, VertexConsumer vertices, double ax, double ay, double az,
			double bx, double by, double bz) {
		com.mojang.blaze3d.vertex.PoseStack.Pose pose = matrices.last();
		float dx = (float) (bx - ax), dy = (float) (by - ay), dz = (float) (bz - az);
		float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (len < 1.0E-4F) {
			return;
		}
		dx /= len;
		dy /= len;
		dz /= len;
		vertices.vertex(pose.pose(), (float) ax, (float) ay, (float) az).color(STAIR_RED, STAIR_GREEN, STAIR_BLUE, LAYER_OPAQUE_ALPHA)
				.normal(pose.normal(), dx, dy, dz).endVertex();
		vertices.vertex(pose.pose(), (float) bx, (float) by, (float) bz).color(STAIR_RED, STAIR_GREEN, STAIR_BLUE, LAYER_OPAQUE_ALPHA)
				.normal(pose.normal(), dx, dy, dz).endVertex();
	}

	/**
	 * The cells the shape in progress (or the template under the crosshair) covers, drawn as what the
	 * tool would make of them, plus the mirror planes. Units (building, template, assign, erase) show
	 * the unit's framework: four posts and eight beams, each one block thick over the full 9-block
	 * unit; partition tools show the shared sides they would set; a road shows its 7-wide floor; a
	 * clear shows the volume it empties.
	 */
	private static void drawShape(Minecraft client, PoseStack matrices, VertexConsumer vertices, Set<Cell> preview) {
		QcTool tool = QcClientState.tool;
		boolean frames = preview.size() <= FRAME_LIMIT;
		int drawn = 0;
		for (Cell cell : preview) {
			if (drawn++ >= CELL_LIMIT) {
				break;
			}
			BlockPos origin = QcInteraction.cellOrigin(cell.pos(), cell.layer());
			switch (tool) {
				case TWEAK -> {
					if (preview.size() > 1 && QcClientState.tweakRoomBulk) {
						drawHollow(matrices, vertices, origin, false, LAYER_OPAQUE_ALPHA);
					} else if (preview.size() > 1) {
						drawPartitionPreview(matrices, vertices, cell, origin, preview, tool);
					} else {
						drawFrame(matrices, vertices, origin, tool.red, tool.green, tool.blue);
					}
				}
				case ROAD -> LevelRenderer.renderLineBox(matrices, vertices,
						origin.getX() + 1.0, origin.getY() + FRAME_INSET, origin.getZ() + 1.0,
						origin.getX() + 8.0, origin.getY() + 1.0 - FRAME_INSET, origin.getZ() + 8.0,
						tool.red, tool.green, tool.blue, LAYER_OPAQUE_ALPHA);
				case CLEAR -> LevelRenderer.renderLineBox(matrices, vertices,
						origin.getX() + 1.0, origin.getY() + 1.0, origin.getZ() + 1.0,
						origin.getX() + 8.0, origin.getY() + 8.0, origin.getZ() + 8.0,
						tool.red, tool.green, tool.blue, LAYER_OPAQUE_ALPHA);
				default -> {
					if (frames) {
						drawFrame(matrices, vertices, origin, tool.red, tool.green, tool.blue);
					} else {
						drawBox(matrices, vertices, origin, 9.0, tool.red, tool.green, tool.blue, LAYER_OPAQUE_ALPHA);
					}
				}
			}
		}
		Modifiers modifiers = QcClientState.modifiers;
		BlockPos anchor = QcClientState.anchor;
		if (anchor == null || !(modifiers.mirrorX || modifiers.mirrorZ)) {
			return;
		}
		Cursor cursor = QcInteraction.cursor(client);
		int layer = cursor == null ? 1 : cursor.layer();
		double y0 = anchor.getY() + layer * 8.0;
		double y1 = y0 + 9.0;
		double centreX = anchor.getX() + modifiers.mirrorCellX * 8 + 4.5;
		double centreZ = anchor.getZ() + modifiers.mirrorCellZ * 8 + 4.5;
		if (modifiers.mirrorX) {
			LevelRenderer.renderLineBox(matrices, vertices, centreX, y0, centreZ - MIRROR_REACH, centreX, y1, centreZ + MIRROR_REACH,
					MIRROR_RED, MIRROR_GREEN, MIRROR_BLUE, LAYER_OPAQUE_ALPHA);
		}
		if (modifiers.mirrorZ) {
			LevelRenderer.renderLineBox(matrices, vertices, centreX - MIRROR_REACH, y0, centreZ, centreX + MIRROR_REACH, y1, centreZ,
					MIRROR_RED, MIRROR_GREEN, MIRROR_BLUE, LAYER_OPAQUE_ALPHA);
		}
	}

	/**
	 * A unit's framework: the four corner posts (9 tall) and the eight beams between them along the
	 * bottom and top edges, each a one-block bar drawn slightly inside its blocks.
	 */
	private static void drawFrame(PoseStack matrices, VertexConsumer vertices, BlockPos origin,
			float red, float green, float blue) {
		double x = origin.getX();
		double y = origin.getY();
		double z = origin.getZ();
		double e = FRAME_INSET;
		for (int px = 0; px <= 8; px += 8) {
			for (int pz = 0; pz <= 8; pz += 8) {
				LevelRenderer.renderLineBox(matrices, vertices, x + px + e, y + e, z + pz + e,
						x + px + 1 - e, y + 9 - e, z + pz + 1 - e, red, green, blue, LAYER_OPAQUE_ALPHA);
			}
		}
		for (int py = 0; py <= 8; py += 8) {
			for (int edge = 0; edge <= 8; edge += 8) {
				LevelRenderer.renderLineBox(matrices, vertices, x + 1, y + py + e, z + edge + e,
						x + 8, y + py + 1 - e, z + edge + 1 - e, red, green, blue, LAYER_OPAQUE_ALPHA);
				LevelRenderer.renderLineBox(matrices, vertices, x + edge + e, y + py + e, z + 1,
						x + edge + 1 - e, y + py + 1 - e, z + 8, red, green, blue, LAYER_OPAQUE_ALPHA);
			}
		}
	}

	/**
	 * A partition tool's preview of one cell: a plate on each east or south side it shares with
	 * another preview cell of its layer (so every shared side is drawn once), with a doorway in it
	 * for gates; a cell that shares no side shows only its floor outline.
	 */
	private static void drawPartitionPreview(PoseStack matrices, VertexConsumer vertices, Cell cell, BlockPos origin,
			Set<Cell> preview, QcTool tool) {
		boolean east = preview.contains(new Cell(cell.x() + 1, cell.layer(), cell.z()));
		boolean south = preview.contains(new Cell(cell.x(), cell.layer(), cell.z() + 1));
		boolean west = preview.contains(new Cell(cell.x() - 1, cell.layer(), cell.z()));
		boolean north = preview.contains(new Cell(cell.x(), cell.layer(), cell.z() - 1));
		double x = origin.getX();
		double y = origin.getY();
		double z = origin.getZ();
		if (!(east || south || west || north)) {
			LevelRenderer.renderLineBox(matrices, vertices, x + 1, y + 1, z + 1, x + 8, y + 1, z + 8,
					tool.red, tool.green, tool.blue, LAYER_OPAQUE_ALPHA);
			return;
		}
		if (east) {
			LevelRenderer.renderLineBox(matrices, vertices, x + 8 + FRAME_INSET, y + 1, z + 1,
					x + 9 - FRAME_INSET, y + 8, z + 8, tool.red, tool.green, tool.blue, LAYER_OPAQUE_ALPHA);
			if (QcClientState.tweakPartition == com.qccore.core.plan.QcPlan.Partition.GATE) {
				LevelRenderer.renderLineBox(matrices, vertices, x + 8.5, y + 1, z + 3, x + 8.5, y + 4, z + 6,
						tool.red, tool.green, tool.blue, LAYER_OPAQUE_ALPHA);
			}
		}
		if (south) {
			LevelRenderer.renderLineBox(matrices, vertices, x + 1, y + 1, z + 8 + FRAME_INSET,
					x + 8, y + 8, z + 9 - FRAME_INSET, tool.red, tool.green, tool.blue, LAYER_OPAQUE_ALPHA);
			if (QcClientState.tweakPartition == com.qccore.core.plan.QcPlan.Partition.GATE) {
				LevelRenderer.renderLineBox(matrices, vertices, x + 3, y + 1, z + 8.5, x + 6, y + 4, z + 8.5,
						tool.red, tool.green, tool.blue, LAYER_OPAQUE_ALPHA);
			}
		}
	}

	private static boolean far(Vec3 camera, BlockPos origin) {
		return camera.distanceToSqr(origin.getX() + 4.0, origin.getY() + 4.0, origin.getZ() + 4.0) > VIEW_RANGE * VIEW_RANGE;
	}

	/**
	 * The white cursor cell. It is left out while the preview already draws that very cell, so the
	 * two outlines never sit on top of each other; it shows where the preview lands elsewhere (a
	 * face-offset placement, a template, the height point of a box).
	 */
	private static void drawCursor(PoseStack matrices, VertexConsumer vertices, Cursor cursor, Set<Cell> preview) {
		if (cursor == null || preview.contains(Cell.of(cursor.cell(), cursor.layer()))) {
			return;
		}
		drawBox(matrices, vertices, QcInteraction.cellOrigin(cursor.cell(), cursor.layer()), 8.0,
				1.0F, 1.0F, 1.0F, LAYER_OPAQUE_ALPHA);
	}

	/** A small cube at the anchor and at every building unit the server reported (road records get none). */
	private static void drawMarkers(PoseStack matrices, VertexConsumer vertices) {
		for (QcUnitRecord record : QcClientState.nearbyUnits.values()) {
			if (!record.isBuilding()) {
				continue;
			}
			drawBox(matrices, vertices, record.origin(), MARKER_SIZE,
					MARKER_RED, MARKER_GREEN, MARKER_BLUE, LAYER_OPAQUE_ALPHA);
		}
		drawBox(matrices, vertices, QcClientState.anchor, MARKER_SIZE,
				ANCHOR_RED, ANCHOR_GREEN, ANCHOR_BLUE, LAYER_OPAQUE_ALPHA);
	}

	private static void drawBox(PoseStack matrices, VertexConsumer vertices, BlockPos origin, double size,
			float red, float green, float blue, float alpha) {
		LevelRenderer.renderLineBox(matrices, vertices,
				origin.getX(), origin.getY(), origin.getZ(),
				origin.getX() + size, origin.getY() + size, origin.getZ() + size,
				red, green, blue, alpha);
	}
}
