package com.qccore.client;

import com.qccore.core.QcUnit;
import com.qccore.core.UnitPos;
import com.qccore.core.UnitSide;
import com.qccore.core.plan.BuildingSpec;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.Flags;
import com.qccore.core.plan.QcPlan;
import com.qccore.client.QcUi.Chip;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The tweak tool's screen for one planned unit (T26, step 1): per side, the partition it shares with
 * a unit of the same building (wall, gate, open, or the design's) and, on an outside ground-storey
 * face, the door (here, never, or auto: the design places the doors). Then the unit's room (qckit's
 * bigger rooms: an ordinary unit, floorless, hollow, or hollow and open to the roof). Below, the bulk
 * partition the tweak tool sets with a shape of two or more units. Every change is one undoable plan edit.
 */
public class QcTweakScreen extends Screen {
	private static final int WIDTH = 304;
	private static final int ROW = 16;
	private static final int CHIP_H = 13;
	private static final int SIDE_W = 34;
	private static final int PART_X = 44;
	private static final int PART_W = 34;
	// a row holds partition chips (to x 186) or door chips, never both, so the door chips may start before 186
	private static final int DOOR_X = 182;
	private static final int DOOR_W = 38;
	private static final UnitSide[] SIDES = {UnitSide.NORTH, UnitSide.EAST, UnitSide.SOUTH, UnitSide.WEST};
	static final QcPlan.Partition[] PARTITIONS = {QcPlan.Partition.WALL, QcPlan.Partition.GATE,
			QcPlan.Partition.OPEN, QcPlan.Partition.DESIGN};

	private final Cell cell;
	private int left;
	private int top;
	private int roomTop;
	private int bulkTop;
	private static final String[] ROOMS = {null, QcPlan.FLOORLESS, QcPlan.HOLLOW, QcPlan.HOLLOW_ROOF};

	public QcTweakScreen(Cell cell) {
		super(Component.literal("Tweak unit"));
		this.cell = cell;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		this.left = this.width / 2 - WIDTH / 2;
		int content = 28 + 4 * ROW + 14 + 6 + 34 + 6 + 34;
		this.top = 18 + Math.max(0, (this.height - 18 - 24 - content) / 2);
		this.roomTop = this.top + 28 + 4 * ROW + 14 + 6;
		this.bulkTop = this.roomTop + 34 + 6;
		int y = this.top + 28;
		for (UnitSide side : SIDES) {
			Cell other = neighbour(side);
			if (sameBuilding(other)) {
				for (int i = 0; i < PARTITIONS.length; i++) {
					QcPlan.Partition partition = PARTITIONS[i];
					this.addRenderableWidget(new Chip(this.left + PART_X + i * (PART_W + 2), y, PART_W, CHIP_H,
							label(partition), () -> QcInteraction.editFromScreen(() ->
									QcClientState.plan.partition(Set.of(this.cell, other), partition) > 0))
							.selected(() -> partition == partitionOf(side)).accent(QcUi.color(QcTool.TWEAK))
							.tip(partitionTip(partition)));
				}
			} else if (ground()) {
				String[] modes = {QcPlan.DOOR_HERE, QcPlan.DOOR_NEVER, null};
				for (int i = 0; i < modes.length; i++) {
					String mode = modes[i];
					this.addRenderableWidget(new Chip(this.left + DOOR_X + i * (DOOR_W + 2), y, DOOR_W, CHIP_H,
							mode == null ? "auto" : mode, () -> QcInteraction.editFromScreen(() ->
									QcClientState.plan.setDoor(this.cell, side, mode)))
							.selected(() -> java.util.Objects.equals(mode, QcClientState.plan.door(this.cell, side)))
							.accent(QcUi.OK).tip(doorTip(mode)));
				}
			}
			y += ROW;
		}

		int inner = WIDTH - 8;
		int quarter = (inner - 6) / 4;
		y = this.roomTop + QcUi.HEADER_HEIGHT + 4;
		for (int i = 0; i < ROOMS.length; i++) {
			String room = ROOMS[i];
			this.addRenderableWidget(new Chip(this.left + 4 + i * (quarter + 2), y, quarter, CHIP_H,
					roomName(room), () -> QcInteraction.editFromScreen(() ->
							QcClientState.plan.setRoom(this.cell, room)))
					.selected(() -> java.util.Objects.equals(room, QcClientState.plan.room(this.cell)))
					.accent(QcUi.color(QcTool.TWEAK)).tip(roomTip(room)));
		}

		y = this.bulkTop + QcUi.HEADER_HEIGHT + 4;
		for (int i = 0; i < PARTITIONS.length; i++) {
			QcPlan.Partition partition = PARTITIONS[i];
			this.addRenderableWidget(new Chip(this.left + 4 + i * (quarter + 2), y, quarter, CHIP_H,
					QcUi.partitionName(partition), () -> {
						QcClientState.tweakPartition = partition;
						QcClientState.tweakRoomBulk = false;
					})
					.selected(() -> !QcClientState.tweakRoomBulk && QcClientState.tweakPartition == partition)
					.accent(QcUi.color(QcTool.TWEAK))
					.tip("With a floor, line or box shape, the tweak tool sets every shared side inside it to: "
							+ partitionTip(partition).toLowerCase(java.util.Locale.ROOT)));
		}

		this.addRenderableWidget(new Chip(this.width / 2 - 35, this.height - 20, 70, 17, "Done", this::onClose)
				.tip("Close (Esc)"));
	}

	/**
	 * Ctrl+Z/Y. An undo can reach past this screen's own edits (the neighbour unit, a storey below), and the
	 * side rows' partition and door chips are laid out from those in {@link #init}, so they are rebuilt.
	 */
	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (QcInteraction.undoKeys(keyCode)) {
			this.rebuildWidgets();
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		this.renderBackground(g);
		QcUi.titleBar(g, this.font, this, "each change is one undo step · Ctrl+Z/Y");
		QcPlan plan = QcClientState.plan;
		if (!plan.hasUnit(this.cell)) {
			// erased behind the screen (an undo): nothing left to tweak
			this.onClose();
			return;
		}
		QcUi.panel(g, this.font, this.left, this.top, WIDTH, 28 + 4 * ROW + 14,
				this.font.plainSubstrByWidth(heading(), WIDTH - 12), QcUi.color(QcTool.TWEAK));
		int head = this.top + QcUi.HEADER_HEIGHT + 3;
		g.drawString(this.font, "side", this.left + 6, head, QcUi.DIM, false);
		g.drawString(this.font, "partition, same building", this.left + PART_X, head, QcUi.DIM, false);
		g.drawString(this.font, "door", this.left + DOOR_X, head, QcUi.DIM, false);
		int y = this.top + 28;
		for (UnitSide side : SIDES) {
			g.drawString(this.font, side.name().toLowerCase(java.util.Locale.ROOT), this.left + 6, y + 3, QcUi.TEXT, false);
			Cell other = neighbour(side);
			if (!sameBuilding(other)) {
				g.drawString(this.font, plan.hasUnit(other) ? "another building" : plan.roads().containsKey(other)
						? "outside · road" : "outside", this.left + PART_X + 2, y + 3, QcUi.MUTED, false);
				if (!ground()) {
					g.drawString(this.font, "upper storey", this.left + DOOR_X + 2, y + 3, QcUi.MUTED, false);
				}
			} else {
				g.drawString(this.font, "inside", this.left + DOOR_X + 2, y + 3, QcUi.MUTED, false);
			}
			y += ROW;
		}
		g.drawString(this.font, this.font.plainSubstrByWidth("ground storey only · \"here\" replaces the design's door",
				WIDTH - 12), this.left + 6, y + 2, QcUi.DIM, false);

		QcUi.panel(g, this.font, this.left, this.roomTop, WIDTH, 34, "Room: a bigger room through this unit",
				QcUi.color(QcTool.TWEAK));
		QcUi.panel(g, this.font, this.left, this.bulkTop, WIDTH, 34, "Bulk partition: floor, line or box shape",
				QcUi.color(QcTool.TWEAK));
		super.render(g, mouseX, mouseY, delta);
	}

	private String heading() {
		QcPlan plan = QcClientState.plan;
		String key = plan.building(this.cell);
		BuildingSpec spec = key == null ? null : plan.buildings().get(key);
		String where = "unit " + this.cell.x() + ", " + this.cell.layer() + ", " + this.cell.z();
		if (spec == null) {
			return where;
		}
		int built = builtUnits(plan, key);
		return built > 0 ? "built building · " + QcKeys.nameOr(QcKeys.build, "Apply plan") + " rebuilds " + built + " unit" + (built == 1 ? "" : "s") + " · " + spec.template + " " + key
				: where + " · " + spec.template + " " + key + " (" + QcToolsScreen.units(plan, key) + ")";
	}

	/** Units of building {@code key} that stand built with a recorded design (taken back by the tweak tool, T42). */
	private static int builtUnits(QcPlan plan, String key) {
		Map<Cell, com.qccore.core.plan.Surroundings.Part> parts = com.qccore.world.QcSurroundings
				.of(QcClientState.nearbyUnits.values(), QcClientState.anchor).parts();
		int n = 0;
		for (Map.Entry<Cell, String> entry : plan.unitBuildings().entrySet()) {
			com.qccore.core.plan.Surroundings.Part part = parts.get(entry.getKey());
			if (key.equals(entry.getValue()) && part != null && part.design() != null) {
				n++;
			}
		}
		return n;
	}

	private Cell neighbour(UnitSide side) {
		UnitPos pos = Flags.neighbour(this.cell.pos(), side);
		return Cell.of(pos, this.cell.layer());
	}

	/** A planned unit of this unit's building in {@code other}: the side between them is a partition. */
	private boolean sameBuilding(Cell other) {
		QcPlan plan = QcClientState.plan;
		String key = plan.building(this.cell);
		return plan.hasUnit(other) && key != null && key.equals(plan.building(other));
	}

	/**
	 * This unit is on its building's ground storey: the building's lowest layer, as {@code Building} counts
	 * it. A unit with nothing of its building below it but standing higher (a span) gets no door there.
	 */
	private boolean ground() {
		QcPlan plan = QcClientState.plan;
		String key = plan.building(this.cell);
		if (key == null) {
			return true;
		}
		for (Cell other : plan.cells()) {
			if (other.layer() < this.cell.layer() && key.equals(plan.building(other))) {
				return false;
			}
		}
		return true;
	}

	private QcPlan.Partition partitionOf(UnitSide side) {
		Map<UnitPos, QcUnit> layer = QcClientState.plan.units().peekLayer(this.cell.layer());
		QcUnit unit = layer == null ? null : layer.get(this.cell.pos());
		String override = unit == null ? null : QcPlan.partyOverride(unit, side);
		if (override == null) {
			return QcPlan.Partition.DESIGN;
		}
		return switch (override) {
			case "wall" -> QcPlan.Partition.WALL;
			case "gate" -> QcPlan.Partition.GATE;
			default -> QcPlan.Partition.OPEN;
		};
	}

	private static String label(QcPlan.Partition partition) {
		return switch (partition) {
			case WALL -> "wall";
			case GATE -> "gate";
			case OPEN -> "open";
			case DESIGN -> "design";
		};
	}

	static String partitionTip(QcPlan.Partition partition) {
		return switch (partition) {
			case WALL -> "A party wall";
			case GATE -> "A wall with a gate (rooms)";
			case OPEN -> "No wall (a hall)";
			case DESIGN -> "The building design's partition";
		};
	}

	static String roomName(String room) {
		if (room == null) {
			return "unit";
		}
		return switch (room) {
			case QcPlan.FLOORLESS -> "floorless";
			case QcPlan.HOLLOW -> "hollow";
			default -> "hollow · roof";
		};
	}

	private static String roomTip(String room) {
		if (room == null) {
			return "An ordinary unit: its own floor, posts and beams";
		}
		return switch (room) {
			case QcPlan.FLOORLESS -> "No floor of its own: one room with the unit below; the framework stays and shows";
			case QcPlan.HOLLOW -> "No unit at all, so no post or beam in the room: the units round it make the room "
					+ "(they must close it in on every side)";
			default -> "Hollow, and with nothing over it the room opens straight up into the roof "
					+ "(a flat roof's deck is its ceiling)";
		};
	}

	private static String doorTip(String mode) {
		if (QcPlan.DOOR_HERE.equals(mode)) {
			return "A door on this face; it replaces the door the design would place";
		}
		if (QcPlan.DOOR_NEVER.equals(mode)) {
			return "Never a door on this face";
		}
		return "The design places the doors (facing the roads)";
	}
}
