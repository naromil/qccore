package com.qccore.client;

import com.qccore.core.plan.BuildShape;
import com.qccore.core.plan.BuildingSpec;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.Modifiers;
import com.qccore.core.plan.QcPlan;
import com.qccore.core.qc.BlockChoice;
import com.qccore.core.palette.BlockPalette;
import com.qccore.core.palette.Defaults;
import com.qccore.world.QcUnitRecord;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * The client-side editor session: the plan being edited (its buildings, roads and the blocks chosen
 * for its styles), the active building and road style, the lattice setting, the legacy QCSimple
 * palette and the units the server reported around the player.
 *
 * <p>Single instance of mutable static state, the client-side counterpart of QCSimple's
 * {@code EditorState} singleton.
 */
public final class QcClientState {
	/** Whether the in-world editor is active (crosshair captures the mouse, overlay renders). */
	public static boolean active;
	/** Whether the unit outlines are drawn while the editor is active. */
	public static boolean overlayVisible = true;

	/** Origin of the session lattice: unit {@code (dx, dy, dz)} starts at {@code anchor + 8 * (dx, dy, dz)}. */
	public static BlockPos anchor;
	/** Requested lattice residues {@code (8x + a, 8y + b, 8z + c)}; {@code null} means a free lattice. */
	public static Integer alignA;
	public static Integer alignB;
	public static Integer alignC;

	/** The plan being edited: units and their buildings, styles, roads, cleared cells. */
	public static QcPlan plan = new QcPlan();
	/** Bumped on every plan or palette change; the block preview recompiles when it moves. */
	public static int planVersion;
	/** Undo/redo of plan edits (not of the world: that is the server's {@code /qc undo}). */
	public static final QcHistory history = new QcHistory();
	/** The requests sent to the server whose result has not come back yet, oldest first. */
	public static final QcRequests requests = new QcRequests();

	/** What a right click does, and the shape it does it over. */
	public static QcTool tool = QcTool.UNITS;
	public static BuildShape shape = BuildShape.SINGLE;
	/** The points of the shape in progress (empty when no shape is started). */
	public static final List<Cell> points = new ArrayList<>();
	/** Mirror and array modifiers applied to every shape. */
	public static final Modifiers modifiers = new Modifiers();
	/**
	 * The building the units tool adds to (a key of the plan's buildings); {@code null} or a key the
	 * plan no longer has means the next unit starts a new building with {@link #design}.
	 */
	public static String building;
	/** The design a new building starts from: template, style name and overrides. */
	public static BuildingSpec design = new BuildingSpec("house", "house");
	/** The road style the road tool lays (a key of the plan's styles). */
	public static String roadStyle = "street";
	/** What the tweak tool sets on the shared sides inside a shape of two or more units. */
	public static com.qccore.core.plan.QcPlan.Partition tweakPartition = com.qccore.core.plan.QcPlan.Partition.WALL;
	/**
	 * Whether a tweak shape of two or more units sets the units' room ({@link #tweakRoom}) instead of the
	 * partition (review #106).
	 */
	public static boolean tweakRoomBulk;
	/** The room a bulk room tweak gives every unit of the shape; {@code null} = an ordinary unit. */
	public static String tweakRoom = com.qccore.core.plan.QcPlan.HOLLOW;
	/** The style the block chooser shows first. */
	public static String chooserStyle;
	/** The template the template tool stamps (normalised), its name, and its rotation in quarter turns. */
	public static QcPlan template;
	public static String templateName = "";
	public static int templateRotation;
	/** Whether the compiled blocks of the plan are drawn as ghost blocks. */
	public static boolean blockPreview = true;
	/** Legacy: QCSimple's nine components, used only by {@code qcsimple} buildings and old layouts. */
	public static final BlockPalette palette = defaultPalette();
	/** The placed units the server reported, keyed by their origin corner. */
	public static final Map<BlockPos, QcUnitRecord> nearbyUnits = new HashMap<>();

	/** The dimension the reported units and the session belong to. */
	public static ResourceLocation dimension;

	/** Plans left in other dimensions of the current world, restored on return ({@link #switchDimension}). */
	static final QcParkedPlans parked = new QcParkedPlans();

	/** The pending HUD message and the ticks it stays on screen. */
	public static String message;
	public static int messageTicks;

	private QcClientState() {
	}

	/** Shows {@code text} on the HUD for three seconds. */
	public static void say(String text) {
		message = text;
		messageTicks = 60;
	}

	/** Drops the whole session, as on a world or dimension change. The chosen styles and the palette survive. */
	public static void reset() {
		active = false;
		overlayVisible = true;
		anchor = null;
		alignA = null;
		alignB = null;
		alignC = null;
		QcPlan fresh = new QcPlan();
		fresh.styles().putAll(plan.styles());
		plan = fresh;
		building = null;
		history.clear();
		requests.clear();
		points.clear();
		planVersion++;
		nearbyUnits.clear();
		dimension = null;
		message = null;
		messageTicks = 0;
	}

	/**
	 * Moves the session from dimension {@code from} to {@code to} (either may be {@code null}: no
	 * world). A plan with anything in it waits in {@code from} for the player's return, the session
	 * is reset, and a plan waiting in {@code to} comes back, inactive (G edits it, kept in place).
	 * Styles chosen meanwhile stay, as on any reset. Plan undo history is not kept. Leaving the
	 * world forgets every waiting plan, since the next world may have the same dimensions.
	 *
	 * @return the HUD message to show, or {@code null}
	 */
	static String switchDimension(ResourceLocation from, ResourceLocation to) {
		String left = from != null && to != null
				? parked.park(from, new QcParkedPlans.Session(anchor, alignA, alignB, alignC, plan, building))
				: null;
		boolean hadSession = from != null;
		reset();
		dimension = to;
		if (to == null) {
			parked.clear();
			return null;
		}
		QcParkedPlans.Session back = parked.take(to);
		if (back != null) {
			QcPlan restored = back.plan();
			restored.styles().putAll(plan.styles());
			plan = restored;
			anchor = back.anchor();
			alignA = back.alignA();
			alignB = back.alignB();
			alignC = back.alignC();
			building = back.building();
			changed();
		}
		return QcParkedPlans.message(left, back, hadSession);
	}

	/** Records the plan before an edit so it can be undone; call before every mutation. */
	public static void checkpoint() {
		history.push(plan);
	}

	/** Marks the plan (or the palette) as changed. */
	public static void changed() {
		planVersion++;
	}

	/** The active building's spec, or {@code null} when the next unit starts a new building. */
	public static BuildingSpec activeBuilding() {
		return building == null ? null : plan.buildings().get(building);
	}

	/** The spec the design screen edits: the active building's, else the one new buildings start from. */
	public static BuildingSpec editedDesign() {
		BuildingSpec active = activeBuilding();
		return active != null ? active : design;
	}

	/** The block the active design's style chose for a role (its fallbacks included), or {@code null}. */
	public static String activeStyleBlock(String role) {
		BlockChoice style = plan.styles().get(editedDesign().style);
		return style == null ? null : style.resolve(role);
	}

	private static BlockPalette defaultPalette() {
		BlockPalette palette = new BlockPalette();
		Defaults.applyTo(palette);
		return palette;
	}
}
