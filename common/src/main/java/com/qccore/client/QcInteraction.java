package com.qccore.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.qccore.core.Alignment;
import com.qccore.core.QcUnit;
import com.qccore.core.UnitPos;
import com.qccore.core.UnitSide;
import com.qccore.core.plan.BuildShape;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.Flags;
import com.qccore.core.plan.Join;
import com.qccore.core.plan.Modifiers;
import com.qccore.core.plan.PartDesign;
import com.qccore.core.plan.BuildingSpec;
import com.qccore.core.plan.QcPlan;
import com.qccore.core.plan.SmartCursor;
import com.qccore.core.plan.Surroundings;
import com.qccore.core.qc.BlockChoice;
import com.qccore.core.qc.Roles;
import com.qccore.core.qc.Templates;
import com.qccore.world.QcSurroundings;
import com.qccore.world.QcUnitRecord;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Everything the in-world editor does with the crosshair: entering the mode, deriving the cursor
 * cell from the crosshair, the build shapes and tools, and the mouse actions the input mixin
 * forwards here. Rendering lives in {@link QcOverlayRenderer}.
 *
 * <p>Every action edits the plan in {@link QcClientState#plan}, never the world: the plan is applied
 * with the build key (or exported with the save key) once the player is happy with it, and each
 * edit is a step of {@link QcClientState#history}.
 */
public final class QcInteraction {

	/** How close a reported unit has to be before the anchor adopts its lattice. */
	private static final double LATTICE_RANGE = 48.0;

	/** Multi-point shapes take one point per fresh press (see {@link QcUseGate}). */
	private static final QcUseGate USE_GATE = new QcUseGate();

	/**
	 * Where the crosshair points, in session unit coordinates. {@code layer} is the layer the editor
	 * works on: for a placing tool aimed at a block's top face, the layer whose floor plane is nearest
	 * that block ({@link Alignment#nearestLayer}), otherwise the aimed block's own layer.
	 */
	public record Cursor(UnitPos cell, int layer, @Nullable Direction face, boolean blockHit) {
	}

	private QcInteraction() {
	}

	/** The editor key (G) and the tools screen's Enter / Leave editor chip: leave a session, or enter one. */
	public static void toggleEditor(Minecraft client) {
		if (QcClientState.active) {
			QcClientState.active = false;
			QcClientState.points.clear();
		} else {
			enterEditorMode(client);
		}
	}

	/**
	 * Enters the editor with the anchor at the player, so layer 1 is the player's own cell. While a
	 * plan exists the anchor is kept instead: plan cells are relative to it, so moving it would drag
	 * the planned units along with the player ({@code Y} still re-anchors on purpose).
	 */
	public static void enterEditorMode(Minecraft client) {
		if (client.player == null || client.level == null) {
			return;
		}
		QcSavedStyles.restoreOnceAndSay(QcClientState.plan.styles());
		if (QcClientState.anchor != null && !QcClientState.plan.isEmpty()) {
			QcClientState.active = true;
			QcClientState.dimension = client.level.dimension().location();
			QcClientState.say("plan kept in place; " + QcKeys.nameOr(QcKeys.reanchor, "Anchor here") + " moves it to the crosshair");
			QcClientState.changed();
			return;
		}
		int x = Mth.floor(client.player.getX());
		int y = Mth.floor(client.player.getY());
		int z = Mth.floor(client.player.getZ());
		QcClientState.anchor = new BlockPos(x, Math.floorDiv(y, 8) * 8 - 8, z);
		QcClientState.active = true;
		QcClientState.dimension = client.level.dimension().location();
		adoptNearbyLattice();
		QcClientState.changed();
	}

	/**
	 * The anchor key's two presses over a non-empty plan, within as long as the HUD shows the prompt
	 * (60 ticks). Holding the key is one press: its key-repeat clicks never confirm.
	 */
	private static final QcArmedKey ANCHOR_KEY = new QcArmedKey(60);

	/**
	 * The anchor key, as the tools screen's Anchor here button: moving the anchor carries the whole
	 * plan along and has no undo, so over a non-empty plan the first press only arms it and says so,
	 * and a second press (after a release) within the message's time moves it. Either way the HUD
	 * says what happened.
	 */
	static void reanchorKey(Minecraft client) {
		if (!ANCHOR_KEY.fresh() || client.hitResult == null) {
			return;
		}
		boolean plan = !QcClientState.plan.isEmpty();
		if (plan && !ANCHOR_KEY.confirm()) {
			QcClientState.say("QC: press " + QcKeys.nameOr(QcKeys.reanchor, "Anchor here")
					+ " again to move the anchor and the plan with it to the crosshair (not undoable)");
			return;
		}
		ANCHOR_KEY.disarm();
		reanchor(client);
		QcClientState.say(plan ? "QC: anchor and plan moved to the crosshair" : "QC: anchor moved to the crosshair");
	}

	/** Moves the session anchor to the crosshair; works for block hits and misses alike. */
	public static void reanchor(Minecraft client) {
		HitResult target = client.hitResult;
		if (target == null) {
			return;
		}
		Vec3 reference = target.getLocation();
		QcClientState.anchor = new BlockPos(Mth.floor(reference.x),
				Mth.floor(reference.y) - 8, Mth.floor(reference.z));
		adoptNearbyLattice();
		QcClientState.points.clear();
		QcClientState.changed();
	}

	/**
	 * Snaps the anchor onto the configured lattice, or onto the lattice of the nearest reported
	 * unit. With neither, the anchor stays free and units can be placed anywhere.
	 */
	public static void adoptNearbyLattice() {
		BlockPos anchor = QcClientState.anchor;
		if (anchor == null) {
			return;
		}
		Integer a = QcClientState.alignA;
		Integer b = QcClientState.alignB;
		Integer c = QcClientState.alignC;
		if (a != null || b != null || c != null) {
			QcClientState.anchor = new BlockPos(
					a == null ? anchor.getX() : Alignment.snap(anchor.getX(), a),
					b == null ? anchor.getY() : Alignment.snap(anchor.getY(), b),
					c == null ? anchor.getZ() : Alignment.snap(anchor.getZ(), c));
			return;
		}
		QcUnitRecord nearest = null;
		double closest = LATTICE_RANGE * LATTICE_RANGE;
		for (QcUnitRecord record : QcClientState.nearbyUnits.values()) {
			double distance = record.origin().distSqr(anchor);
			if (distance <= closest) {
				closest = distance;
				nearest = record;
			}
		}
		if (nearest == null) {
			return;
		}
		BlockPos residues = Alignment.residues(nearest.origin());
		QcClientState.anchor = new BlockPos(
				Alignment.snap(anchor.getX(), residues.getX()),
				Alignment.snap(anchor.getY(), residues.getY()),
				Alignment.snap(anchor.getZ(), residues.getZ()));
	}

	/** The unit cell, layer and hit face under the crosshair, or {@code null} outside a session. */
	@Nullable
	public static Cursor cursor(Minecraft client) {
		if (!QcClientState.active || client.hitResult == null || QcClientState.anchor == null) {
			return null;
		}
		HitResult target = client.hitResult;
		Direction face = null;
		BlockPos reference;
		// a miss is a BlockHitResult too (type MISS, its "face" the look direction): only a real hit has a face
		boolean blockHit = target.getType() == HitResult.Type.BLOCK && target instanceof BlockHitResult;
		if (blockHit) {
			BlockHitResult hit = (BlockHitResult) target;
			reference = hit.getBlockPos();
			face = hit.getDirection();
		} else {
			reference = BlockPos.containing(target.getLocation());
		}
		BlockPos anchor = QcClientState.anchor;
		UnitPos cell = new UnitPos(Math.floorDiv(reference.getX() - anchor.getX(), 8),
				Math.floorDiv(reference.getZ() - anchor.getZ(), 8));
		int hitLayer = Math.floorDiv(reference.getY() - anchor.getY(), 8);
		// ground or a roof aimed from above: place on the nearest floor plane, so ground at local y 5..7
		// takes the layer above instead of refusing (layer 0) or burying the unit
		int layer = blockHit && face == Direction.UP && isPlacingTool(QcClientState.tool)
				? Alignment.nearestLayer(reference.getY(), anchor.getY())
				: hitLayer;
		return new Cursor(cell, layer, face, blockHit);
	}

	/**
	 * The cell the next shape point lands in: for a placing tool the hit block offset by the hit
	 * face (so aiming at a unit's side places next to it), otherwise the aimed cell; the layer is
	 * the cursor's (the nearest floor plane for a placing tool on a top face). The third point of a box picks its height along the vertical line
	 * of the second point, wherever the crosshair ray passes closest to it.
	 */
	@Nullable
	public static Cell target(Minecraft client) {
		Cursor cursor = cursor(client);
		if (cursor == null) {
			return null;
		}
		List<Cell> points = QcClientState.points;
		BuildShape shape = activeShape();
		if (points.size() == 2 && shape.points() == 3) {
			return new Cell(points.get(1).x(), heightLayer(client, points.get(1)), points.get(1).z());
		}
		UnitPos cell = cursor.cell();
		int layer = cursor.layer();
		if (isPlacingTool(QcClientState.tool) && cursor.blockHit() && client.hitResult instanceof BlockHitResult hit) {
			BlockPos reference = hit.getBlockPos().relative(cursor.face());
			BlockPos anchor = QcClientState.anchor;
			cell = new UnitPos(Math.floorDiv(reference.getX() - anchor.getX(), 8),
					Math.floorDiv(reference.getZ() - anchor.getZ(), 8));
			// T29: unless Shift is held (exactly the aimed cell), let the units and roads round the aim decide
			if (!modifierDown(client, GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT)) {
				Cell smart = smartTarget(cursor, hit, Cell.of(cell, layer));
				cell = smart.pos();
				layer = smart.layer();
			}
		}
		return Cell.of(cell, layer);
	}

	/**
	 * A placing tool's target adjusted by {@link SmartCursor}: beside a planned or standing unit, the cell
	 * round the corner when it fits the neighbours better; on the ground, the layer of the units nearby;
	 * never a door's front cell over one that isn't.
	 */
	private static Cell smartTarget(Cursor cursor, BlockHitResult hit, Cell plain) {
		SmartCursor.Around around = around();
		BlockPos anchor = QcClientState.anchor;
		UnitSide side = UnitSide.of(cursor.face());
		if (side != null) {
			BlockPos block = hit.getBlockPos();
			Cell aimed = SmartCursor.aimedUnit(block.getX() - anchor.getX(), block.getZ() - anchor.getZ(),
					cursor.layer(), side);
			if (!around.unit(aimed)) {
				return plain;
			}
			Vec3 at = hit.getLocation();
			double along = side == UnitSide.NORTH || side == UnitSide.SOUTH
					? at.x - (anchor.getX() + aimed.x() * 8)
					: at.z - (anchor.getZ() + aimed.z() * 8);
			return SmartCursor.beside(aimed, side, Mth.clamp(along, 0.0, 8.0), around);
		}
		if (cursor.face() == Direction.UP) {
			int blockLayer = Math.floorDiv(hit.getBlockPos().getY() - anchor.getY(), 8);
			if (!around.unit(Cell.of(cursor.cell(), blockLayer))) {
				return new Cell(plain.x(), SmartCursor.groundLayer(plain, around), plain.z());
			}
		}
		return plain;
	}

	private static SmartCursor.Around aroundCache;
	private static long aroundTick = Long.MIN_VALUE;
	private static int aroundVersion = -1;
	private static BlockPos aroundAnchor;
	private static QcTool aroundTool;

	/**
	 * The planned and standing units, roads and door fronts the smart cursor looks at. Rebuilt when the
	 * plan, anchor or tool changes and at most every 10 ticks otherwise (the index arrives from the server).
	 */
	static SmartCursor.Around around() {
		Minecraft client = Minecraft.getInstance();
		long tick = client.level == null ? 0 : client.level.getGameTime();
		if (aroundCache != null && aroundVersion == QcClientState.planVersion && Objects.equals(aroundAnchor, QcClientState.anchor)
				&& aroundTool == QcClientState.tool && tick >= aroundTick && tick - aroundTick < 10) {
			return aroundCache;
		}
		aroundTick = tick;
		aroundVersion = QcClientState.planVersion;
		aroundAnchor = QcClientState.anchor;
		aroundTool = QcClientState.tool;
		QcPlan plan = QcClientState.plan;
		Surroundings standing = QcSurroundings.of(QcClientState.nearbyUnits.values(), QcClientState.anchor);
		// the template tool makes fresh buildings: every standing door counts (as stampTemplate checks)
		boolean template = QcClientState.tool == QcTool.TEMPLATE;
		String active = template || QcClientState.activeBuilding() == null ? null : QcClientState.building;
		Set<Cell> fronts = new java.util.HashSet<>(standing.doorFronts(active == null ? 0 : Join.signature(plan, active)));
		// planned doors of the other buildings (a unit added to the active one just moves its door)
		for (Map.Entry<Cell, Integer> door : QcBlockPreview.doors().entrySet()) {
			if (active != null && active.equals(plan.building(door.getKey()))) {
				continue;
			}
			for (UnitSide side : UnitSide.values()) {
				if ((door.getValue() & 1 << side.ordinal()) != 0) {
					UnitPos front = neighbour(door.getKey().pos(), side);
					fronts.add(Cell.of(front, door.getKey().layer()));
				}
			}
		}
		aroundCache = new SmartCursor.Around() {
			@Override
			public boolean unit(Cell cell) {
				return plan.hasUnit(cell) || standing.buildings().contains(cell);
			}

			@Override
			public boolean road(Cell cell) {
				return plan.roads().containsKey(cell) || standing.roads().contains(cell);
			}

			@Override
			public boolean doorFront(Cell cell) {
				return fronts.contains(cell);
			}
		};
		return aroundCache;
	}

	/** The shape the current tool uses: a template is always stamped with one click. */
	public static BuildShape activeShape() {
		return QcClientState.tool == QcTool.TEMPLATE ? BuildShape.SINGLE : QcClientState.shape;
	}

	/** The cells the shape in progress would cover if the crosshair point were the next click. */
	public static Set<Cell> previewCells(Minecraft client) {
		Cell next = target(client);
		List<Cell> points = new java.util.ArrayList<>(QcClientState.points);
		if (next != null) {
			points.add(next);
		}
		if (points.isEmpty()) {
			return Set.of();
		}
		if (QcClientState.tool == QcTool.TEMPLATE) {
			return templateCells(points.get(0));
		}
		return QcClientState.modifiers.apply(activeShape().cells(points));
	}

	/**
	 * Runs one mouse button press. A single-cell shape repeats while the button is held, which is
	 * what makes drag-painting work; a multi-point shape takes one point per fresh press.
	 */
	public static void click(boolean useKey) {
		Minecraft client = Minecraft.getInstance();
		Cursor cursor = cursor(client);
		if (cursor == null) {
			return;
		}
		// T36: no Shift/Ctrl wall or gate clicks any more (partitions are set with the Tweak tool); Shift only
		// makes a placing tool take exactly the aimed cell, which target() reads
		if (!useKey) {
			if (!QcClientState.points.isEmpty()) {
				QcClientState.points.clear();
				QcClientState.say("QC: shape cancelled");
				return;
			}
			Set<Cell> cells = Set.of(Cell.of(cursor.cell(), cursor.layer()));
			edit(() -> erase(cells));
			return;
		}
		BuildShape shape = activeShape();
		Cell point = target(client);
		if (point == null || !USE_GATE.accept(shape.points() > 1)) {
			return;
		}
		QcClientState.points.add(point);
		if (QcClientState.points.size() < shape.points()) {
			QcClientState.say("QC: " + shape.label() + " point " + QcClientState.points.size() + "/" + shape.points()
					+ (QcClientState.points.size() == 2 ? " - aim up or down for the height" : "") + " (" + QcKeys.nameOr(client.options.keyAttack, "Attack") + " cancels)");
			return;
		}
		List<Cell> points = List.copyOf(QcClientState.points);
		QcClientState.points.clear();
		if (QcClientState.tool == QcTool.TWEAK && shape == BuildShape.SINGLE) {
			openTweak(client, points.get(0));
			return;
		}
		if (QcClientState.tool == QcTool.TEMPLATE) {
			edit(() -> stampTemplate(points.get(0)));
			return;
		}
		Set<Cell> cells = QcClientState.modifiers.apply(shape.cells(points));
		edit(() -> runTool(QcClientState.tool, cells));
	}

	/** The tweak tool's single click: the tweak screen of a planned unit, or a word on what can't be tweaked. */
	private static void openTweak(Minecraft client, Cell cell) {
		QcPlan plan = QcClientState.plan;
		if (plan.hasUnit(cell)) {
			client.setScreen(new QcTweakScreen(cell));
			return;
		}
		if (plan.roads().containsKey(cell)) {
			// T43 #83 pick 3: a planned road cell's stair settings
			client.setScreen(new QcRoadTweakScreen(cell));
			return;
		}
		// T42: a built building is taken back into the plan, whole, and K rebuilds it
		Cell built = aimedBuilt(client);
		if (built != null) {
			if (builtDesign(built) == null) {
				QcClientState.say("QC: can't tweak it: " + NO_DESIGN);
				return;
			}
			Surroundings standing = QcSurroundings.of(QcClientState.nearbyUnits.values(), QcClientState.anchor);
			String[] key = {null};
			edit(() -> (key[0] = Join.takeBack(QcClientState.plan, standing, built)) != null);
			if (key[0] != null && QcClientState.plan.hasUnit(built)) {
				QcClientState.building = key[0];
				QcClientState.design = QcClientState.plan.buildings().get(key[0]).copy();
				client.setScreen(new QcTweakScreen(built));
			}
			return;
		}
		QcClientState.say("QC: aim at a planned or built unit, or a planned road, to tweak it (a floor or line shape sets the bulk partition)");
	}

	/** Runs a plan edit; when it changed something, the plan before it becomes an undo step. */
	private static void edit(java.util.function.BooleanSupplier action) {
		QcPlan before = QcClientState.plan.copy();
		if (action.getAsBoolean()) {
			QcClientState.history.push(before);
			QcClientState.changed();
		}
	}

	/** Applies a tool to a set of cells; returns whether the plan changed. */
	static boolean runTool(QcTool tool, Set<Cell> cells) {
		QcPlan plan = QcClientState.plan;
		// any layer, below the anchor too: layers are only offsets from it (the world height limit is the server's)
		Set<Cell> valid = new LinkedHashSet<>(cells);
		switch (tool) {
			case UNITS -> {
				if (valid.isEmpty()) {
					return false;
				}
				Set<Cell> fronts = standingDoorFronts();
				int kept = 0;
				for (java.util.Iterator<Cell> it = valid.iterator(); it.hasNext(); ) {
					if (fronts.contains(it.next())) {
						it.remove();
						kept++;
					}
				}
				if (kept > 0) {
					QcClientState.say("QC: kept " + kept + " cell(s) free in front of a standing door");
				}
				if (valid.isEmpty()) {
					return false;
				}
				String building = ensureBuilding();
				boolean changed = false;
				for (Cell cell : valid) {
					if (!plan.hasUnit(cell)) {
						plan.removeRoad(cell);
						plan.addUnit(cell, building);
						changed = true;
					}
				}
				return changed;
			}
			case ERASE -> {
				return erase(cells);
			}
			case ASSIGN -> {
				boolean changed = false;
				String building = null;
				for (Cell cell : valid) {
					if (plan.hasUnit(cell)) {
						if (building == null) {
							building = ensureBuilding();
						}
						changed |= !building.equals(plan.unitBuildings().put(cell, building));
					}
				}
				plan.pruneBuildings();
				return changed;
			}
			case TWEAK -> {
				if (valid.size() < 2) {
					QcClientState.say("QC: the bulk " + (QcClientState.tweakRoomBulk ? "room" : "partition")
							+ " needs a shape of two or more units");
					return false;
				}
				if (QcClientState.tweakRoomBulk) {
					// #106: every unit of the shape gets the room; "hollow · roof" only where nothing of the
					// shape is over it, the cells under those become plain hollow (one room up to the roof)
					String room = QcClientState.tweakRoom;
					int changed = plan.setRooms(valid, room);
					QcClientState.say("QC: " + changed + " unit(s) set to " + QcTweakScreen.roomName(room)
							+ (QcPlan.HOLLOW.equals(room) || QcPlan.HOLLOW_ROOF.equals(room)
									? " (a hollow must be closed in by units on every side; see the notes)" : ""));
					return changed > 0;
				}
				QcPlan.Partition partition = QcClientState.tweakPartition;
				int changed = plan.partition(valid, partition);
				QcClientState.say("QC: " + changed + " shared side(s) set to " + QcUi.partitionName(partition));
				return changed > 0;
			}
			case CLEAR -> {
				// T32: a standing building or road is never cleared; its cells are left out of the clear
				Surroundings standing = QcSurroundings.of(QcClientState.nearbyUnits.values(), QcClientState.anchor);
				Set<Cell> clear = new java.util.LinkedHashSet<>();
				int skipped = 0;
				for (Cell cell : valid) {
					if (standing.buildings().contains(cell) || standing.roads().contains(cell)) {
						skipped++;
					} else {
						clear.add(cell);
					}
				}
				if (skipped > 0) {
					QcClientState.say("QC: " + skipped + " cell(s) left out: they hold a standing building or road,"
							+ " which a clear never takes down");
				}
				return plan.clears().addAll(clear);
			}
			case ROAD -> {
				BlockChoice style = plan.styles().get(QcClientState.roadStyle);
				if (style != null && !style.kind().equals(Roles.ROAD)) {
					QcClientState.say("QC: '" + QcClientState.roadStyle + "' is a building style; pick a road style (" + QcKeys.nameOr(QcKeys.tools, "tools") + " -> Blocks)");
					return false;
				}
				plan.styles().putIfAbsent(QcClientState.roadStyle, new BlockChoice(Roles.ROAD));
				boolean changed = false;
				for (Cell cell : valid) {
					if (plan.hasUnit(cell)) {
						plan.removeUnit(cell);
					}
					changed |= !QcClientState.roadStyle.equals(plan.roads().put(cell, QcClientState.roadStyle));
				}
				// as erase and assign do: a building whose last unit became road is gone, not an empty entry
				plan.pruneBuildings();
				return changed;
			}
			case TEMPLATE -> {
				return false;
			}
		}
		return false;
	}

	/** Removes units, roads and cleared cells from the cells. */
	private static boolean erase(Set<Cell> cells) {
		QcPlan plan = QcClientState.plan;
		boolean changed = false;
		for (Cell cell : cells) {
			if (plan.hasUnit(cell)) {
				plan.removeUnit(cell);
				changed = true;
			}
			changed |= plan.removeRoad(cell) != null;
			changed |= plan.clears().remove(cell);
		}
		plan.pruneBuildings();
		return changed;
	}

	/**
	 * The key of the building the units tool adds to: the active one, or a new building with the
	 * current design (its style created empty when the plan has none of that name).
	 */
	static String ensureBuilding() {
		QcPlan plan = QcClientState.plan;
		if (QcClientState.activeBuilding() != null) {
			return QcClientState.building;
		}
		String key = plan.nextBuildingKey();
		BuildingSpec spec = QcClientState.design.copy();
		plan.buildings().put(key, spec);
		if (!Templates.LEGACY.equals(spec.template)) {
			plan.styles().putIfAbsent(spec.style, new BlockChoice(Roles.BUILDING));
		}
		QcClientState.building = key;
		return key;
	}

	/** Every placement of the template at {@code at}, with the modifiers applied. */
	private static boolean stampTemplate(Cell at) {
		QcPlan template = QcClientState.template;
		if (template == null) {
			QcClientState.say("QC: choose a template first (" + QcKeys.nameOr(QcKeys.tools, "tools") + " -> Templates)");
			return false;
		}
		List<QcPlan> placements = templatePlacements(at);
		// every standing door counts: the stamped buildings are new ones, not the active building
		Set<Cell> fronts = standingDoorFronts(0);
		if (!fronts.isEmpty()) {
			int blocked = 0;
			for (QcPlan placed : placements) {
				for (Cell cell : placed.cells()) {
					if (placed.hasUnit(cell) && fronts.contains(cell)) {
						blocked++;
					}
				}
			}
			if (blocked > 0) {
				QcClientState.say("QC: the template would wall up " + blocked + " standing door(s); move or turn it");
				return false;
			}
		}
		for (QcPlan placed : placements) {
			QcClientState.plan.merge(placed.withFreshBuildings(QcClientState.plan).withFreshStyles(QcClientState.plan));
		}
		int unset = 0;
		for (BlockChoice style : QcClientState.plan.styles().values()) {
			unset += style.isEmpty() ? 1 : 0;
		}
		QcClientState.say("QC: stamped template " + QcClientState.templateName
				+ (unset == 0 ? "" : "; " + unset + " style(s) need blocks (" + QcKeys.nameOr(QcKeys.tools, "tools") + " -> Blocks)"));
		return true;
	}

	/** The template turned by the current rotation and moved so its minimum cell is {@code at}, once per modifier placement. */
	static List<QcPlan> templatePlacements(Cell at) {
		QcPlan template = QcClientState.template;
		if (template == null) {
			return List.of();
		}
		QcPlan turned = template.transformed(QcClientState.templateRotation, false, false, 0, 0, 0).normalized();
		Modifiers modifiers = QcClientState.modifiers;
		List<QcPlan> out = new java.util.ArrayList<>();
		for (Modifiers.Placement placement : modifiers.placements()) {
			int dx = at.x() + placement.dx();
			int dLayer = at.layer() - 1 + placement.dLayer();
			int dz = at.z() + placement.dz();
			QcPlan moved = turned.transformed(0, false, false, dx, dLayer, dz);
			if (placement.flipX() || placement.flipZ()) {
				moved = moved.transformed(0, placement.flipX(), placement.flipZ(),
						placement.flipX() ? 2 * modifiers.mirrorCellX : 0, 0,
						placement.flipZ() ? 2 * modifiers.mirrorCellZ : 0);
			}
			out.add(moved);
		}
		return out;
	}

	private static Set<Cell> templateCells(Cell at) {
		Set<Cell> cells = new LinkedHashSet<>();
		for (QcPlan placed : templatePlacements(at)) {
			cells.addAll(placed.cells());
		}
		if (cells.isEmpty()) {
			cells.add(at);
		}
		return cells;
	}

	/** The layer the crosshair ray passes closest to on the vertical line through a cell's centre. */
	private static int heightLayer(Minecraft client, Cell base) {
		Entity camera = client.getCameraEntity();
		BlockPos anchor = QcClientState.anchor;
		if (camera == null || anchor == null) {
			return base.layer();
		}
		Vec3 eye = camera.getEyePosition(1.0F);
		Vec3 look = camera.getViewVector(1.0F);
		double cx = anchor.getX() + base.x() * 8 + 4.5;
		double cz = anchor.getZ() + base.z() * 8 + 4.5;
		double horizontal = look.x * look.x + look.z * look.z;
		double t = horizontal < 1.0E-6 ? 0.0 : ((cx - eye.x) * look.x + (cz - eye.z) * look.z) / horizontal;
		double y = eye.y + Math.max(0.0, t) * look.y;
		return Math.floorDiv(Mth.floor(y) - anchor.getY(), 8);
	}

	/** How far {@link #aimedPlanUnit} looks along the crosshair, in blocks. */
	private static final double PLAN_RAY_RANGE = 128.0;

	/**
	 * The first planned unit that holds a building along the crosshair ray, or {@code null}. Planned units are
	 * only ghosts, so the vanilla hit passes through them to the ground or wall behind; this walks the ray
	 * through the plan's cells instead, up to the first real block (a cell that block belongs to still counts)
	 * or {@link #PLAN_RAY_RANGE}. On a shared plane (local 0 = the neighbour's local 8) both cells are tried.
	 */
	@Nullable
	public static Cell aimedPlanUnit(Minecraft client) {
		return aimedPlanCell(client, cell -> QcClientState.plan.building(cell) != null);
	}

	/** The first planned road cell along the crosshair ray, or {@code null} (same ray as {@link #aimedPlanUnit}). */
	@Nullable
	public static Cell aimedPlanRoad(Minecraft client) {
		return aimedPlanCell(client, cell -> QcClientState.plan.roads().containsKey(cell));
	}

	/**
	 * The first standing (built) building cell along the crosshair ray that no plan unit covers, or
	 * {@code null}: the cell Pick aimed and Tweak take a built building from (T41/T42). Whether its record
	 * keeps a design is for the caller to check ({@code Surroundings.parts()}).
	 */
	@Nullable
	public static Cell aimedBuilt(Minecraft client) {
		Surroundings standing = QcSurroundings.of(QcClientState.nearbyUnits.values(), QcClientState.anchor);
		return aimedPlanCell(client, cell -> standing.buildings().contains(cell) && !QcClientState.plan.hasUnit(cell));
	}

	/** The first standing road cell along the crosshair ray that the plan doesn't use, or {@code null}. */
	@Nullable
	public static Cell aimedBuiltRoad(Minecraft client) {
		Surroundings standing = QcSurroundings.of(QcClientState.nearbyUnits.values(), QcClientState.anchor);
		return aimedPlanCell(client, cell -> standing.roads().contains(cell) && !QcClientState.plan.roads().containsKey(cell));
	}

	/** The design recorded on a standing building cell, or {@code null} (scanned, or built before designs were recorded). */
	@Nullable
	public static PartDesign builtDesign(Cell cell) {
		if (cell == null) {
			return null;
		}
		Surroundings.Part part = QcSurroundings.of(QcClientState.nearbyUnits.values(), QcClientState.anchor).parts().get(cell);
		return part == null ? null : part.design();
	}

	/** What a built cell without a recorded design can't do, in one line. */
	public static final String NO_DESIGN = "no design recorded for this building (found by /qc scan or built before 2026-12-02)";

	@Nullable
	private static Cell aimedPlanCell(Minecraft client, java.util.function.Predicate<Cell> wanted) {
		Entity camera = client.getCameraEntity();
		BlockPos anchor = QcClientState.anchor;
		if (!QcClientState.active || camera == null || anchor == null || client.level == null) {
			return null;
		}
		Vec3 eye = camera.getEyePosition(1.0F);
		Vec3 look = camera.getViewVector(1.0F);
		double range = PLAN_RAY_RANGE;
		HitResult wall = client.level.clip(new ClipContext(eye,
				eye.add(look.scale(range)), ClipContext.Block.OUTLINE,
				ClipContext.Fluid.NONE, camera));
		if (wall.getType() == HitResult.Type.BLOCK) {
			range = Math.min(range, wall.getLocation().distanceTo(eye) + 0.5);
		}
		for (double t = 0.0; t <= range; t += 0.2) {
			Vec3 at = eye.add(look.scale(t));
			int bx = Mth.floor(at.x) - anchor.getX();
			int by = Mth.floor(at.y) - anchor.getY();
			int bz = Mth.floor(at.z) - anchor.getZ();
			int cx = Math.floorDiv(bx, 8);
			int cy = Math.floorDiv(by, 8);
			int cz = Math.floorDiv(bz, 8);
			int ox = Math.floorMod(bx, 8) == 0 ? 1 : 0;
			int oy = Math.floorMod(by, 8) == 0 ? 1 : 0;
			int oz = Math.floorMod(bz, 8) == 0 ? 1 : 0;
			for (int dx = 0; dx <= ox; dx++) {
				for (int dy = 0; dy <= oy; dy++) {
					for (int dz = 0; dz <= oz; dz++) {
						Cell cell = new Cell(cx - dx, cy - dy, cz - dz);
						if (wanted.test(cell)) {
							return cell;
						}
					}
				}
			}
		}
		return null;
	}

	/**
	 * The keybind pump: world guard, keybinds and the HUD message lifetime. Out of the editor the plan
	 * is not drawn, so the keys that edit it or change its tools (Y, H, Z, N, V, R, M, O) are drained
	 * and do nothing; G, B, J, I and K still answer (K says to enter the editor first).
	 */
	public static void onClientTick(Minecraft client) {
		syncDimension(client);
		USE_GATE.endTick(client.options.keyUse.isDown());
		// a line said as the level changes (a portal trip) waits out the "Loading terrain" screen,
		// which covers the HUD and can stay up for seconds while the new chunks arrive
		if (!(client.screen instanceof ReceivingLevelScreen)
				&& QcClientState.messageTicks > 0 && --QcClientState.messageTicks == 0) {
			QcClientState.message = null;
		}
		while (QcKeys.editor.consumeClick()) {
			toggleEditor(client);
		}
		while (QcKeys.reanchor.consumeClick()) {
			if (QcClientState.active) {
				reanchorKey(client);
			}
		}
		ANCHOR_KEY.endTick(QcKeys.reanchor.isDown());
		while (QcKeys.duplicateLayer.consumeClick()) {
			if (QcClientState.active) {
				QcClientState.say(copyLayerAndSay(client));
			}
		}
		while (QcKeys.save.consumeClick()) {
			client.setScreen(new QcSaveScreen());
		}
		while (QcKeys.build.consumeClick()) {
			apply();
		}
		while (QcKeys.config.consumeClick()) {
			client.setScreen(new QcConfigScreen());
		}
		while (QcKeys.overlay.consumeClick()) {
			if (QcClientState.active) {
				QcClientState.overlayVisible = !QcClientState.overlayVisible;
				QcClientState.say("QC: outlines " + (QcClientState.overlayVisible ? "on" : "off"));
			}
		}
		while (QcKeys.tools.consumeClick()) {
			client.setScreen(new QcToolsScreen());
		}
		while (QcKeys.shape.consumeClick()) {
			if (!QcClientState.active) {
				continue;
			}
			QcClientState.shape = QcClientState.shape.next();
			QcClientState.points.clear();
			QcClientState.say("QC: shape " + QcClientState.shape.label());
		}
		while (QcKeys.tool.consumeClick()) {
			if (!QcClientState.active) {
				continue;
			}
			QcClientState.tool = QcClientState.tool.next();
			QcClientState.points.clear();
			QcClientState.say("QC: tool " + QcClientState.tool.label());
		}
		while (QcKeys.undo.consumeClick()) {
			if (!QcClientState.active) {
				continue;
			}
			if (modifierDown(client, GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT)) {
				redo();
			} else {
				undo();
			}
		}
		while (QcKeys.rotate.consumeClick()) {
			if (!QcClientState.active) {
				continue;
			}
			QcClientState.templateRotation = (QcClientState.templateRotation + 1) % 4;
			QcClientState.say("QC: turn ↻ " + QcClientState.templateRotation * 90 + "°"
					+ (QcClientState.tool == QcTool.TEMPLATE ? "" : " (the template tool's)"));
		}
		while (QcKeys.preview.consumeClick()) {
			if (!QcClientState.active) {
				continue;
			}
			QcClientState.blockPreview = !QcClientState.blockPreview;
			QcClientState.say("QC: ghost blocks " + (QcClientState.blockPreview ? "on" : "off"));
		}
	}

	/**
	 * Moves the session when the client's level is no longer the one the session belongs to: a plan
	 * waits in its dimension for the player's return ({@link QcClientState#switchDimension}). Runs
	 * every tick and before a unit index is stored, so an index of the new dimension that arrives
	 * before the next tick cannot keep the old dimension's plan alive.
	 */
	static void syncDimension(Minecraft client) {
		ResourceLocation current = client.level == null ? null : client.level.dimension().location();
		if (!Objects.equals(current, QcClientState.dimension)) {
			String message = QcClientState.switchDimension(QcClientState.dimension, current);
			if (message != null) {
				QcClientState.say(message);
			}
		}
	}

	/** Undoes the last plan edit. */
	public static void undo() {
		QcPlan previous = QcClientState.history.undo(QcClientState.plan);
		if (previous == null) {
			QcClientState.say("QC: nothing to undo in the plan");
			return;
		}
		QcClientState.plan = previous;
		QcClientState.points.clear();
		boolean blocks = restorePalette();
		QcClientState.changed();
		QcClientState.say("QC: undo edit (" + QcClientState.history.undoDepth() + " more)"
				+ (blocks ? " · lattice blocks too" : ""));
	}

	/** Puts back the palette the last undo/redo step carried (Load layout…); whether there was one. */
	private static boolean restorePalette() {
		com.qccore.core.palette.BlockPalette.Snapshot palette = QcClientState.history.paletteToRestore();
		if (palette == null) {
			return false;
		}
		QcClientState.palette.restore(palette);
		return true;
	}

	/** Redoes the last undone plan edit. */
	public static void redo() {
		QcPlan next = QcClientState.history.redo(QcClientState.plan);
		if (next == null) {
			QcClientState.say("QC: nothing to redo in the plan");
			return;
		}
		QcClientState.plan = next;
		QcClientState.points.clear();
		boolean blocks = restorePalette();
		QcClientState.changed();
		QcClientState.say("QC: redo edit (" + QcClientState.history.redoDepth() + " more)"
				+ (blocks ? " · lattice blocks too" : ""));
	}

	/** Replaces the plan with an empty one, as one undoable step. */
	public static void clearPlan() {
		edit(() -> {
			if (QcClientState.plan.isEmpty()) {
				return false;
			}
			QcClientState.plan = QcClientState.plan.emptied();
			return true;
		});
	}

	/**
	 * Called when the server applied the plan that was sent at history revision {@code revision}.
	 * If the plan is still that one, it is emptied as one undoable step (Z brings it back), since
	 * its units and roads now stand in the world and a second K would build them again. A plan
	 * edited while the apply was on its way is kept, since it is no longer what was applied.
	 * Returns a note for the result message.
	 */
	static String planApplied(int revision) {
		if (QcClientState.history.revision() != revision) {
			return "; the plan changed meanwhile and was kept (Clear plan empties it)";
		}
		if (QcClientState.plan.isEmpty()) {
			return "";
		}
		QcClientState.history.push(QcClientState.plan);
		QcClientState.plan = QcClientState.plan.emptied();
		QcClientState.points.clear();
		QcClientState.changed();
		return "; plan cleared (" + QcKeys.nameOr(QcKeys.undo, "Undo edit") + " brings it back)";
	}

	/**
	 * Ctrl+Z (Shift: redo) and Ctrl+Y in a planning screen whose changes are plan edits: undoes or redoes
	 * one step and returns true, else false. The caller skips it while a text field has focus.
	 */
	public static boolean undoKeys(int keyCode) {
		if (!net.minecraft.client.gui.screens.Screen.hasControlDown()) {
			return false;
		}
		if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_Z) {
			if (net.minecraft.client.gui.screens.Screen.hasShiftDown()) {
				redo();
			} else {
				undo();
			}
			return true;
		}
		if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_Y) {
			redo();
			return true;
		}
		return false;
	}

	/** Runs an arbitrary plan edit from a screen, as one undoable step. */
	public static void editFromScreen(java.util.function.BooleanSupplier action) {
		edit(action);
	}

	/** H from a screen: copies the cursor layer into the layer above as one undoable edit; false if nothing changed. */
	public static boolean copyLayerUp(Minecraft client) {
		boolean[] changed = {false};
		edit(() -> changed[0] = duplicateLayer(client));
		return changed[0];
	}

	/** H in the world: copies the cursor layer up as one undoable edit and returns what happened, for the HUD. */
	private static String copyLayerAndSay(Minecraft client) {
		Cursor cursor = cursor(client);
		if (cursor == null) {
			return "QC: aim at a cell to copy its layer";
		}
		int layer = cursor.layer();
		if (copyLayerUp(client)) {
			return "QC: layer " + layer + " copied into layer " + (layer + 1);
		}
		return QcClientState.plan.cells().stream().anyMatch(cell -> cell.layer() == layer)
				? "QC: layer " + (layer + 1) + " already holds a copy of layer " + layer
				: "QC: layer " + layer + " is empty; nothing to copy";
	}

	/**
	 * Copies the cursor layer (units with their flags, masks, doors and rooms; roads; clears) into
	 * the layer above it; false when there is nothing to copy or the layer above already holds it.
	 */
	private static boolean duplicateLayer(Minecraft client) {
		Cursor cursor = cursor(client);
		return cursor != null && QcClientState.plan.copyLayerUp(cursor.layer());
	}

	/** Sends the whole plan to the server to be built into the world. */
	public static void apply() {
		if (!QcClientState.active || QcClientState.anchor == null) {
			QcClientState.say("QC: enter the editor" + QcKeys.paren(QcKeys.editor) + " before applying a plan");
			return;
		}
		if (QcClientState.plan.isEmpty()) {
			QcClientState.say("QC: the plan is empty");
			return;
		}
		if (QcClientState.requests.waiting(QcRequests.Kind.APPLY, QcClientState.history.revision())) {
			// the same plan is on its way already; an edit (a new revision) may be applied again
			QcClientState.say("QC: this plan is already being applied");
			return;
		}
		QcPlanTransfer.sendApply(QcClientState.anchor, QcClientState.plan, QcClientState.palette);
		QcClientState.say("QC: applying plan (" + QcClientState.plan.summary() + ")...");
	}

	private static boolean isPlacingTool(QcTool tool) {
		return tool == QcTool.UNITS || tool == QcTool.TEMPLATE;
	}

	private static boolean modifierDown(Minecraft client, int left, int right) {
		long handle = client.getWindow().getWindow();
		return InputConstants.isKeyDown(handle, left) || InputConstants.isKeyDown(handle, right);
	}

	static UnitPos neighbour(UnitPos cell, UnitSide side) {
		return Flags.neighbour(cell, side);
	}

	static UnitSide opposite(UnitSide side) {
		return Flags.opposite(side);
	}

	static boolean hasWallFlag(QcUnit unit, UnitSide side) {
		return Flags.hasWall(unit, side);
	}

	static boolean isGateFlag(QcUnit unit, UnitSide side) {
		return Flags.isGate(unit, side);
	}

	/**
	 * The session cells right in front of a door the server reported ({@code /qc scan} or an earlier
	 * apply); the units and template tools never plan a unit there, so a new plan cannot wall up a
	 * standing building. A door of a standing part of the active building's own design doesn't count:
	 * the new unit joins that part and the rebuilt building places its doors anew.
	 */
	static Set<Cell> standingDoorFronts() {
		String active = QcClientState.activeBuilding() == null ? null : QcClientState.building;
		return standingDoorFronts(active == null ? 0 : Join.signature(QcClientState.plan, active));
	}

	/**
	 * As {@link #standingDoorFronts()}, leaving out only the doors of standing parts of design
	 * {@code ownSignature} (0: every door counts). The template tool passes 0: a stamp makes fresh
	 * buildings of the template's own design, which don't join a part of the active building's design.
	 */
	static Set<Cell> standingDoorFronts(int ownSignature) {
		return QcSurroundings.of(QcClientState.nearbyUnits.values(), QcClientState.anchor).doorFronts(ownSignature);
	}

	/** The world-space origin of a session cell: {@code anchor + 8 * (dx, dy, dz)}. */
	static BlockPos cellOrigin(UnitPos cell, int layer) {
		BlockPos anchor = QcClientState.anchor;
		return anchor.offset(cell.x() * 8, layer * 8, cell.z() * 8);
	}
}
