package com.qccore.client;

import com.qccore.core.plan.BuildShape;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.PartDesign;
import com.qccore.core.plan.Modifiers;
import com.qccore.core.plan.QcPlan;
import com.qccore.client.QcUi.Chip;
import com.qccore.client.QcUi.Stepper;
import com.qccore.net.QcPackets.QcRedoC2S;
import com.qccore.net.QcPackets.QcUndoC2S;
import com.qccore.platform.QcPlatform;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * The hub of the planning tools (key B), in the spirit of Effortless Building's radial menu: the
 * tool and the build shape, the settings card of the current tool (top right, titled after the tool, T33:
 * Building for the building, assign and erase tools, Road, Clear terrain, Tweak, Template), the mirror and
 * array modifiers, the plan's undo/redo, the outline and ghost switches, copy layer up and the anchor (the keys O M H
 * Y, so no editor key lacks a button), and the two ways to finish a plan: apply it to the world or export
 * it as a structure {@code .nbt}.
 *
 * <p>Two columns of panels, every choice visible at once as a chip that lights up when selected,
 * numbers as {@link Stepper}s, a tooltip on every control. Keys while no text field is focused:
 * 1-7 pick a tool (one digit per tool), Ctrl+Z / Ctrl+Y undo and redo plan edits, Enter applies the plan.
 */
public class QcToolsScreen extends Screen {
	private static final int COLUMN = 206;
	private static final int GAP = 6;
	private static final int ROW = 15;
	private static final int CHIP_H = 13;
	private static final int TILE = 18;
	private static final int CONTENT_HEIGHT = 199;

	private static final int CARD_HEIGHT = 65;

	private EditBox ground;
	private QcToolCards.Card card;
	private int margin;
	private Cell cursorCell;
	/** The planned unit under the crosshair when the screen opened, ghosts included (for Pick aimed). */
	private Cell aimedUnit;
	/** The planned road cell under the crosshair when the screen opened (for the Road card's Pick aimed). */
	private Cell aimedRoad;
	/** A built building cell under the crosshair when the screen opened and no planned unit was (T41). */
	private Cell aimedBuilt;
	/** A built road cell under the crosshair when the screen opened and no planned road was (T41 pick 4). */
	private Cell aimedBuiltRoad;
	/** What the last Pick aimed on a built unit did; the HUD is hidden behind the screen. */
	private String pickNote;
	/** A word the Road card shows on its status line after a click (the HUD is hidden behind the screen). */
	private String roadNote;
	/** What the last Copy layer press did ("Layer 3 ✓", "Layer 2 empty"); the HUD is hidden behind the screen. */
	private String layerNote;
	/** Anchor here was pressed once over a non-empty plan; the next press moves it. */
	private boolean anchorArmed;
	private int left;
	private int right;
	private int top;
	private int shapeTop;
	private int planTop;
	private int modTop;
	private int libTop;

	public QcToolsScreen() {
		super(Component.translatable("qccore.screen.tools"));
		// B can come before the first G after a launch: bring back the saved styles here too, so the
		// block chooser shows them and its save on close doesn't start from an empty set
		QcSavedStyles.restoreOnceAndSay(QcClientState.plan.styles());
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		// a re-init (window resize) rebuilds the ground field: keep what was typed into it
		commit();
		this.ground = null;
		this.card = QcToolCards.Card.of(QcClientState.tool);
		this.cursorCell = this.minecraft == null ? null : QcInteraction.target(this.minecraft);
		this.aimedUnit = this.minecraft == null ? null : QcInteraction.aimedPlanUnit(this.minecraft);
		this.aimedRoad = this.minecraft == null ? null : QcInteraction.aimedPlanRoad(this.minecraft);
		this.aimedBuilt = this.minecraft == null || this.aimedUnit != null ? null : QcInteraction.aimedBuilt(this.minecraft);
		this.aimedBuiltRoad = this.minecraft == null || this.aimedRoad != null ? null : QcInteraction.aimedBuiltRoad(this.minecraft);
		this.margin = QcClientState.plan.clearMargin;
		this.left = this.width / 2 - COLUMN - GAP / 2;
		this.right = this.width / 2 + GAP / 2;
		this.top = 17 + Math.max(0, (this.height - 22 - 17 - CONTENT_HEIGHT) / 2);
		this.shapeTop = this.top + 37 + 3;
		this.planTop = this.shapeTop + 48 + 3;
		this.modTop = this.top + CARD_HEIGHT + 3;
		this.libTop = this.modTop + 80 + 3;
		int inner = COLUMN - 8;
		int half = (inner - 2) / 2;
		int third = (inner - 4) / 3;
		int body = QcUi.HEADER_HEIGHT + 3;

		// 1. Tools: one icon tile each, in key order 1..9
		int y = this.top + body;
		QcTool[] tools = QcTool.values();
		int tileStep = (inner - TILE) / (tools.length - 1);
		for (int i = 0; i < tools.length; i++) {
			QcTool tool = tools[i];
			this.addRenderableWidget(new Chip(this.left + 4 + i * tileStep, y, TILE, TILE, QcUi.shortName(tool), () -> setTool(tool)).selected(() -> QcClientState.tool == tool).accent(QcUi.color(tool))
					.icon(() -> QcUi.icon(tool), true).tip(QcUi.describe(tool) + "\nkey " + (i + 1)));
		}

		// 2. Shapes
		y = this.shapeTop + body;
		BuildShape[] shapes = BuildShape.values();
		for (int i = 0; i < shapes.length; i++) {
			BuildShape shape = shapes[i];
			this.addRenderableWidget(new Chip(this.left + 4 + (i % 3) * (third + 2), y + (i / 3) * ROW, third, CHIP_H,
					shape.label(), () -> {
				QcClientState.shape = shape;
				QcClientState.points.clear();
			}).selected(() -> QcClientState.shape == shape)
					.tip(shape.label() + ": " + shape.points() + " click" + (shape.points() == 1 ? "" : "s")
							+ (shape.points() == 3 ? " (the third sets the height)" : "")));
		}

		// 3. Plan history and the world undo
		y = this.planTop + body;
		this.addRenderableWidget(new Chip(this.left + 4, y, half, CHIP_H, "", this::undo)
				.label(() -> "↶ Undo edit (" + QcClientState.history.undoDepth() + ")")
				.tip("Undo the last plan edit\nCtrl+Z here" + inWorld(QcKeys.name(QcKeys.undo))));
		this.addRenderableWidget(new Chip(this.left + 6 + half, y, half, CHIP_H, "", this::redo)
				.label(() -> "↷ Redo edit (" + QcClientState.history.redoDepth() + ")")
				.tip("Redo a plan edit\nCtrl+Y here" + inWorld(QcKeys.name(QcKeys.undo) == null ? null : "Shift+" + QcKeys.name(QcKeys.undo))));
		y += ROW;
		this.addRenderableWidget(new Chip(this.left + 4, y, third, CHIP_H, "Clear plan", QcInteraction::clearPlan)
				.accent(QcUi.ERROR).tip("Empty the plan (undoable)"));
		this.addRenderableWidget(new Chip(this.left + 6 + third, y, third, CHIP_H, "Undo apply", () -> {
			QcClientState.requests.expect(QcRequests.Kind.UNDO, QcClientState.history.revision());
			QcPlatform.sendToServer(new QcUndoC2S());
			onClose();
		}).tip("Undo the last apply in the world (/qc undo)"));
		this.addRenderableWidget(new Chip(this.left + 8 + 2 * third, y, third, CHIP_H, "Redo apply", () -> {
			QcClientState.requests.expect(QcRequests.Kind.REDO, QcClientState.history.revision());
			QcPlatform.sendToServer(new QcRedoC2S());
			onClose();
		}).tip("Re-apply what the last world undo removed (/qc redo)"));
		y += ROW;
		initViewRows(y, half);

		// 4. The current tool's settings card (T33)
		switch (this.card) {
			case BUILDING -> initBuildingCard(inner, third);
			case ROAD -> initRoadCard(inner, third);
			case CLEAR -> initClearCard(inner);
			case TWEAK -> initTweakCard(inner);
			case TEMPLATE -> initTemplateCard(inner);
		}

		// 6. Modifiers
		Modifiers modifiers = QcClientState.modifiers;
		y = this.modTop + body;
		this.addRenderableWidget(new Chip(this.right + 4, y, half, CHIP_H, "Mirror E-W",
				() -> modifiers.mirrorX = !modifiers.mirrorX).selected(() -> modifiers.mirrorX).accent(QcUi.WARN)
				.tip("Mirror every shape across the east-west mirror cell"));
		this.addRenderableWidget(new Chip(this.right + 6 + half, y, half, CHIP_H, "Mirror N-S",
				() -> modifiers.mirrorZ = !modifiers.mirrorZ).selected(() -> modifiers.mirrorZ).accent(QcUi.WARN)
				.tip("Mirror every shape across the north-south mirror cell"));
		y += ROW;
		this.addRenderableWidget(new Chip(this.right + 4, y, inner, CHIP_H, "", () -> {
			if (this.cursorCell != null) {
				modifiers.mirrorCellX = this.cursorCell.x();
				modifiers.mirrorCellZ = this.cursorCell.z();
			}
		}).label(() -> "Mirror cell " + modifiers.mirrorCellX + ", " + modifiers.mirrorCellZ
				+ (this.cursorCell == null ? "" : "  → set to cursor"))
				.tip(this.cursorCell == null ? "Aim at a cell before opening this screen to move the mirror there"
						: "Move the mirror to the cell under the crosshair (" + this.cursorCell.x() + ", " + this.cursorCell.z() + ")"));
		y += ROW + 2;
		this.addRenderableWidget(new Stepper(this.right + 4 + inner - 48, y, 48, CHIP_H, "copies", 1, 64,
				() -> modifiers.arrayCount, value -> modifiers.arrayCount = value)
				.tip("Array: how many copies of every shape (1 = off)"));
		y += ROW;
		int stepW = 46;
		int stepX = this.right + 4 + inner - 3 * stepW - 4;
		this.addRenderableWidget(new Stepper(stepX, y, stepW, CHIP_H, "step x", -64, 64,
				() -> modifiers.arrayStepX, value -> modifiers.arrayStepX = value).tip("Array step east (+) / west (-) in cells"));
		this.addRenderableWidget(new Stepper(stepX + stepW + 2, y, stepW, CHIP_H, "step layer", -64, 64,
				() -> modifiers.arrayStepLayer, value -> modifiers.arrayStepLayer = value).tip("Array step up (+) / down (-) in layers"));
		this.addRenderableWidget(new Stepper(stepX + 2 * stepW + 4, y, stepW, CHIP_H, "step z", -64, 64,
				() -> modifiers.arrayStepZ, value -> modifiers.arrayStepZ = value).tip("Array step south (+) / north (-) in cells"));

		// 7. Library
		y = this.libTop + body;
		this.addRenderableWidget(new Chip(this.right + 4, y, third, CHIP_H, "Templates", () -> {
			commit();
			this.minecraft.setScreen(new QcTemplateScreen(this));
		}).tip("Pick, save or delete plan templates"));
		this.addRenderableWidget(new Chip(this.right + 6 + third, y, third, CHIP_H, "Blocks & kits", () -> {
			commit();
			this.minecraft.setScreen(new QcBlockChooserScreen(this));
		}).tip("Block choices per style, saved and loaded as kits"));
		this.addRenderableWidget(new Chip(this.right + 8 + 2 * third, y, third, CHIP_H, "Lattice", () -> {
			commit();
			this.minecraft.setScreen(new QcConfigScreen(this));
		}).tip("The lattice, layouts and the legacy QCSimple palette" + QcKeys.paren(QcKeys.config)));

		// 8. Footer
		int bottom = this.height - 20;
		// G's button (the one key that had none): out of the editor the Plan panel's view chips are off and
		// say to open it, so the way in sits here; in a session the same chip leaves it
		boolean editing = QcClientState.active;
		this.addRenderableWidget(new Chip(this.left + 72, bottom, 80, 17, editing ? "Leave editor" : "Enter editor", () -> {
			commit();
			QcInteraction.toggleEditor(this.minecraft);
			this.rebuildWidgets();
		}).accent(editing ? QcUi.MUTED : QcUi.ACCENT).tip((editing ? "Leave the editor: the plan stays and comes back when you enter again"
				: "Enter the editor here: the plan is drawn and the tools work") + QcKeys.paren(QcKeys.editor)));
		this.addRenderableWidget(new Chip(this.left, bottom, 70, 17, "Done", this::onClose).tip("Close (Esc" + (QcKeys.name(QcKeys.tools) == null ? "" : " or " + QcKeys.name(QcKeys.tools)) + ")"));
		this.addRenderableWidget(new Chip(this.right + COLUMN - 196, bottom, 94, 17, "Export .nbt…", () -> {
			commit();
			this.minecraft.setScreen(new QcSaveScreen(this));
		}).tip("Save the plan as a structure file" + QcKeys.paren(QcKeys.save)));
		this.addRenderableWidget(new Chip(this.right + COLUMN - 98, bottom, 98, 17, "Apply plan ▶", () -> {
			commit();
			onClose();
			QcInteraction.apply();
		}).accent(QcUi.APPLY).primary().tip("Build the plan in the world (" + (QcKeys.name(QcKeys.build) == null ? "" : QcKeys.name(QcKeys.build) + " or ") + "Enter); in survival it takes the blocks from your inventory, and /qc undo gives them back while nothing of it was changed"));
	}

	/**
	 * The keys that had no button (O M H Y), so everything the editor keys do can be done here too: the
	 * outline and ghost switches, copying the cursor layer up and moving the anchor to the crosshair.
	 * Like the keys they do nothing out of the editor (the plan isn't drawn then), so the chips are off
	 * and say so. Moving the anchor carries the whole plan along and has no undo, so with a plan it takes
	 * a second press.
	 */
	private void initViewRows(int y, int half) {
		boolean editing = QcClientState.active;
		String closed = "Open the editor" + QcKeys.paren(QcKeys.editor) + " first: out of it the plan is hidden";
		Chip outlines = new Chip(this.left + 4, y, half, CHIP_H, "Outlines",
				() -> QcClientState.overlayVisible = !QcClientState.overlayVisible)
				.selected(() -> editing && QcClientState.overlayVisible)
				.tip(editing ? "Wireframes of the plan, the cursor and the shape" + QcKeys.paren(QcKeys.overlay) : closed);
		Chip ghosts = new Chip(this.left + 6 + half, y, half, CHIP_H, "Ghost blocks",
				() -> QcClientState.blockPreview = !QcClientState.blockPreview)
				.selected(() -> editing && QcClientState.blockPreview)
				.tip(editing ? "The plan's blocks drawn see-through in the world" + QcKeys.paren(QcKeys.preview) : closed);
		y += ROW;
		// the layer H copies is the plain cursor's, not the placing target's (which a smart ground aim or a
		// box's height point can move to another layer), so the label names the layer that is copied
		QcInteraction.Cursor cursor = this.minecraft == null ? null : QcInteraction.cursor(this.minecraft);
		Integer layer = cursor == null ? null : cursor.layer();
		Chip copy = new Chip(this.left + 4, y, half, CHIP_H, "", () -> {
			this.layerNote = QcInteraction.copyLayerUp(this.minecraft) ? "Layer " + (layer + 1) + " ✓"
					: QcClientState.plan.cells().stream().anyMatch(c -> c.layer() == layer) ? "Already copied"
					: "Layer " + layer + " empty";
		}).label(() -> this.layerNote != null ? this.layerNote
				: layer == null ? "Copy layer ↑" : "Copy layer " + layer + " ↑")
				.tip(!editing ? closed : layer == null ? "Aim at a cell before opening this screen"
						: "Copy layer " + layer + " (units with their doors and rooms, roads, clears) into layer " + (layer + 1) + ", undoable" + QcKeys.paren(QcKeys.duplicateLayer));
		Chip anchor = new Chip(this.left + 6 + half, y, half, CHIP_H, "", () -> {
			if (!QcClientState.plan.isEmpty() && !this.anchorArmed) {
				this.anchorArmed = true;
				return;
			}
			this.anchorArmed = false;
			this.layerNote = null;
			QcInteraction.reanchor(this.minecraft);
			this.rebuildWidgets();
		}).label(() -> this.anchorArmed ? "Again: move plan" : "Anchor here")
				.accent(QcUi.WARN)
				.tip(editing ? "Move the anchor, and the plan with it, to the crosshair" + QcKeys.paren(QcKeys.reanchor) + "; not undoable,"
						+ " so with a plan it takes a second press" : closed);
		outlines.active = editing;
		ghosts.active = editing;
		copy.active = editing && layer != null;
		anchor.active = editing && this.minecraft != null && this.minecraft.hitResult != null;
		this.addRenderableWidget(outlines);
		this.addRenderableWidget(ghosts);
		this.addRenderableWidget(copy);
		this.addRenderableWidget(anchor);
	}

	/** Building card (building, assign and erase tools): the building the building tool adds to, its design and blocks. */
	private void initBuildingCard(int inner, int third) {
		int y = this.top + QcUi.HEADER_HEIGHT + 3;
		int arrow = 11;
		int newW = 26;
		int labelW = inner - 2 * arrow - newW - 6;
		this.addRenderableWidget(new Chip(this.right + 4, y, arrow, CHIP_H, "‹", () -> stepBuilding(-1))
				.tip("Previous building of the plan"));
		this.addRenderableWidget(new Chip(this.right + 6 + arrow, y, labelW, CHIP_H, "", () -> stepBuilding(1))
				.label(QcToolsScreen::buildingLabel).accent(QcUi.color(QcTool.UNITS))
				.tip("The building the building tool adds to; click or ‹ › to step through the plan's buildings"));
		this.addRenderableWidget(new Chip(this.right + 8 + arrow + labelW, y, arrow, CHIP_H, "›", () -> stepBuilding(1))
				.tip("Next building of the plan"));
		this.addRenderableWidget(new Chip(this.right + 4 + inner - newW, y, newW, CHIP_H, "New", () -> {
			QcClientState.building = null;
			QcClientState.tool = QcTool.UNITS;
		}).selected(() -> QcClientState.activeBuilding() == null)
				.tip("The next unit starts a new building with the current design"));
		y += ROW;
		this.addRenderableWidget(new Chip(this.right + 4, y, third, CHIP_H, "Design…", () -> {
			commit();
			this.minecraft.setScreen(new QcDesignScreen(this));
		}).tip("Template, roof, facades, piers and partitions of the active building"));
		this.addRenderableWidget(new Chip(this.right + 6 + third, y, third, CHIP_H, "Blocks…", () -> {
			commit();
			this.minecraft.setScreen(new QcBlockChooserScreen(this, ensureDesignStyle()));
		}).accent(QcUi.OK).tip("Choose the blocks of this building's style (and of every other style), and save or load kits"));
		PartDesign built = QcInteraction.builtDesign(this.aimedBuilt);
		this.addRenderableWidget(new Chip(this.right + 8 + 2 * third, y, third, CHIP_H, "Pick aimed", () -> {
			String key = this.aimedUnit == null ? null : QcClientState.plan.building(this.aimedUnit);
			if (key != null) {
				QcClientState.building = key;
				QcClientState.design = QcClientState.plan.buildings().get(key).copy();
			} else if (built != null) {
				// T41: a built unit's recorded design becomes the design of the next new building
				String[] style = {null};
				QcInteraction.editFromScreen(() -> {
					int before = QcClientState.plan.styles().hashCode();
					style[0] = built.adoptStyle(QcClientState.plan);
					return QcClientState.plan.styles().hashCode() != before;
				});
				QcClientState.building = null;
				QcClientState.design = built.specFor(style[0]);
				this.pickNote = "next unit: a new " + built.spec().template + " in '" + style[0] + "'";
			} else if (this.aimedBuilt != null) {
				this.pickNote = QcInteraction.NO_DESIGN;
			}
		}).selected(() -> this.aimedUnit != null
				&& QcClientState.activeBuilding() != null
				&& java.util.Objects.equals(QcClientState.building, QcClientState.plan.building(this.aimedUnit)))
				.tip(this.aimedUnit != null ? "Make building " + QcClientState.plan.building(this.aimedUnit)
						+ " (the aimed unit's) the active one"
						: built != null ? "Start a new building with the aimed built " + built.spec().template
								+ "'s design and blocks (style '" + built.spec().style + "')"
						: this.aimedBuilt != null ? "The aimed building has " + QcInteraction.NO_DESIGN
						: "Aim at a planned or built unit before opening this screen"));
	}

	/**
	 * Road card: the road style the road tool lays (‹ name · N cells › New), its blocks, the style of the
	 * aimed road, and on the status line what the style still lacks.
	 */
	private void initRoadCard(int inner, int third) {
		int y = this.top + QcUi.HEADER_HEIGHT + 3;
		int arrow = 11;
		int newW = 26;
		int labelW = inner - 2 * arrow - newW - 6;
		this.addRenderableWidget(new Chip(this.right + 4, y, arrow, CHIP_H, "‹", () -> stepRoadStyle(-1))
				.tip("Previous road style of the plan"));
		this.addRenderableWidget(new Chip(this.right + 6 + arrow, y, labelW, CHIP_H, "", () -> stepRoadStyle(1))
				.label(QcToolsScreen::roadLabel).accent(QcUi.color(QcTool.ROAD))
				.tip("The style the road tool lays; click or ‹ › to step through the plan's road styles"));
		this.addRenderableWidget(new Chip(this.right + 8 + arrow + labelW, y, arrow, CHIP_H, "›", () -> stepRoadStyle(1))
				.tip("Next road style of the plan"));
		this.addRenderableWidget(new Chip(this.right + 4 + inner - newW, y, newW, CHIP_H, "New", this::newRoadStyle)
				.tip("Start a new road style (no blocks yet) for the next roads"));
		y += ROW;
		this.addRenderableWidget(new Chip(this.right + 4, y, third, CHIP_H, "Blocks…", () -> {
			commit();
			if (ensureRoadStyle()) {
				this.minecraft.setScreen(new QcBlockChooserScreen(this, QcClientState.roadStyle));
			}
		}).accent(QcUi.OK).tip("Choose the blocks of this road style's lanes"));
		// T43 #83 pick 2: the flight block is always in view, with how a stair comes about
		this.addRenderableWidget(new Chip(this.right + 6 + third, y, third, CHIP_H, "", () -> {
			commit();
			if (ensureRoadStyle()) {
				this.minecraft.setScreen(new QcBlockChooserScreen(this, QcClientState.roadStyle));
			}
		}).label(QcToolsScreen::flightLabel).accent(QcUi.color(QcTool.ROAD))
				.tip("The steps of a road stair (the road style's flight role). A street meeting a road one layer up "
						+ "and one cell ahead, or stacked right over it, gets a stair; Tweak on a road cell sets "
						+ "never / side / straight or switchback"));
		int half = third;
		com.qccore.core.qc.BlockChoice builtRoad = this.aimedBuiltRoad == null ? null
				: com.qccore.world.QcSurroundings.of(QcClientState.nearbyUnits.values(), QcClientState.anchor)
						.roadStyles().get(this.aimedBuiltRoad);
		this.addRenderableWidget(new Chip(this.right + 8 + 2 * third, y, half, CHIP_H, "Pick aimed", () -> {
			String style = this.aimedRoad == null ? null : QcClientState.plan.roads().get(this.aimedRoad);
			if (style != null) {
				QcClientState.roadStyle = style;
				this.roadNote = null;
			} else if (builtRoad != null) {
				// T41 pick 4: a built road's record keeps its style; lay it (a plan style with the same blocks, or a copy)
				String[] name = {null};
				QcInteraction.editFromScreen(() -> {
					int before = QcClientState.plan.styles().size();
					name[0] = com.qccore.core.plan.RoadJoin.styleName(QcClientState.plan, builtRoad);
					return QcClientState.plan.styles().size() != before;
				});
				QcClientState.roadStyle = name[0];
				this.roadNote = "laying the built road's style '" + name[0] + "'";
			} else if (this.aimedBuiltRoad != null) {
				this.roadNote = "no style recorded for this road (found by /qc scan or laid before 2026-11-22)";
			}
		}).selected(() -> this.aimedRoad != null
				&& QcClientState.roadStyle.equals(QcClientState.plan.roads().get(this.aimedRoad)))
				.tip(this.aimedRoad != null ? "Lay the style of the aimed road (" + QcClientState.plan.roads().get(this.aimedRoad) + ")"
						: builtRoad != null ? "Lay the style the aimed built road was laid with"
						: this.aimedBuiltRoad != null ? "The aimed road has no recorded style (scanned or laid before 2026-11-22)"
						: "Aim at a planned or built road before opening this screen"));
	}

	/** Clear terrain card: the clear margin and the ground block (moved here from the old Terrain panel). */
	private void initClearCard(int inner) {
		int y = this.top + QcUi.HEADER_HEIGHT + 3;
		this.addRenderableWidget(new Stepper(this.right + 4 + inner - 48, y, 48, CHIP_H, "clear margin",
				0, QcPlan.MAX_CLEAR_MARGIN, () -> this.margin, value -> this.margin = value)
				.tip("Blocks cleared around every planned cell (0-" + QcPlan.MAX_CLEAR_MARGIN + ")"));
		y += ROW;
		this.ground = new EditBox(this.font, this.right + 45, y, inner - 41, CHIP_H, Component.literal("ground"));
		this.ground.setMaxLength(128);
		this.ground.setValue(QcClientState.plan.ground);
		this.ground.setHint(Component.literal("block id, e.g. grass_block").withStyle(st -> st.withColor(0x667080)));
		this.ground.setTooltip(QcUi.tip("Fills the floor plane of cleared cells; leave empty for none"));
		this.addRenderableWidget(this.ground);
	}

	/** Tweak card: the partition a floor, line or box shape sets on every shared side inside it. */
	private void initTweakCard(int inner) {
		int y = this.top + QcUi.HEADER_HEIGHT + 3;
		int quarter = (inner - 6) / 4;
		QcPlan.Partition[] partitions = QcTweakScreen.PARTITIONS;
		for (int i = 0; i < partitions.length; i++) {
			QcPlan.Partition partition = partitions[i];
			this.addRenderableWidget(new Chip(this.right + 4 + i * (quarter + 2), y, quarter, CHIP_H,
					QcUi.partitionName(partition), () -> {
						QcClientState.tweakPartition = partition;
						QcClientState.tweakRoomBulk = false;
					})
					.selected(() -> !QcClientState.tweakRoomBulk && QcClientState.tweakPartition == partition)
					.accent(QcUi.color(QcTool.TWEAK))
					.tip("With a floor, line or box shape, the tweak tool sets every shared side inside it to: "
							+ QcTweakScreen.partitionTip(partition).toLowerCase(java.util.Locale.ROOT)));
		}
		// #106: or the room of every unit in the shape (a 3x3 hollow in one go)
		y += ROW;
		String[] rooms = {null, QcPlan.FLOORLESS, QcPlan.HOLLOW, QcPlan.HOLLOW_ROOF};
		for (int i = 0; i < rooms.length; i++) {
			String room = rooms[i];
			this.addRenderableWidget(new Chip(this.right + 4 + i * (quarter + 2), y, quarter, CHIP_H,
					room == null ? "unit" : QcPlan.FLOORLESS.equals(room) ? "no floor" : QcPlan.HOLLOW.equals(room) ? "hollow" : "to roof", () -> {
						QcClientState.tweakRoom = room;
						QcClientState.tweakRoomBulk = true;
					})
					.selected(() -> QcClientState.tweakRoomBulk && java.util.Objects.equals(QcClientState.tweakRoom, room))
					.accent(QcUi.OK)
					.tip("With a floor, line or box shape, every unit inside it becomes: " + QcTweakScreen.roomName(room)
							+ (QcPlan.HOLLOW_ROOF.equals(room) ? " (only the top units of the shape; those under them hollow)" : "")));
		}
	}

	/** Template card: the template the tool stamps and its turn; the template screen picks another. */
	private void initTemplateCard(int inner) {
		int y = this.top + QcUi.HEADER_HEIGHT + 3;
		int half = (inner - 2) / 2;
		this.addRenderableWidget(new Chip(this.right + 4, y, half, CHIP_H, "Templates…", () -> {
			commit();
			this.minecraft.setScreen(new QcTemplateScreen(this));
		}).accent(QcUi.color(QcTool.TEMPLATE)).tip("Pick, save or delete plan templates"));
		this.addRenderableWidget(new Chip(this.right + 6 + half, y, half, CHIP_H, "", () ->
				QcClientState.templateRotation = (QcClientState.templateRotation + 1) % 4)
				.label(() -> "Turn ↻ " + QcClientState.templateRotation * 90 + "°")
				.tip("Turn the template a quarter" + (QcKeys.name(QcKeys.rotate) == null ? "" : " (" + QcKeys.name(QcKeys.rotate) + " in the world)")));
	}

	/** Switches the tool; a tool with another settings card rebuilds the screen so the card follows it. */
	private void setTool(QcTool tool) {
		QcClientState.tool = tool;
		QcClientState.points.clear();
		if (QcToolCards.Card.of(tool) != this.card) {
			this.roadNote = null;
			this.rebuildWidgets();
		}
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		this.renderBackground(g);
		QcUi.titleBar(g, this.font, this, "1-" + QcTool.values().length + " tool · Ctrl+Z/Y · Enter apply");
		QcTool tool = QcClientState.tool;
		QcUi.panel(g, this.font, this.left, this.top, COLUMN, 37, "Tool · " + tool.label(), QcUi.color(tool));
		QcUi.panel(g, this.font, this.left, this.shapeTop, COLUMN, 48, "Shape", QcUi.ACCENT);
		QcUi.panel(g, this.font, this, this.left, this.planTop, COLUMN, 78, "Plan · " + QcUi.planSummary(), QcUi.ACCENT,
				mouseX, mouseY);
		int body = QcUi.HEADER_HEIGHT + 3;
		renderCard(g, body, mouseX, mouseY);
		QcUi.panel(g, this.font, this.right, this.modTop, COLUMN, 80, "Modifiers"
				+ (QcClientState.modifiers.isActive() ? " · on" : ""), QcUi.WARN);
		int y = this.modTop + body + 2 * ROW + 2;
		g.drawString(this.font, "array copies", this.right + 6, y + 3, QcUi.MUTED, false);
		g.drawString(this.font, "step x·y·z", this.right + 6, y + ROW + 3, QcUi.MUTED, false);
		QcUi.panel(g, this.font, this.right, this.libTop, COLUMN, 33, "Library & setup", QcUi.ACCENT);

		String problem = QcBlockPreview.problem();
		if (problem != null) {
			QcUi.status(g, this.font, this, "⚠ " + problem, QcUi.ERROR,
					this.width / 2, this.height - 36, this.width - 24, mouseX, mouseY);
		} else {
			// the plan's notes before Enter applies it (the apply message names only the first, afterwards)
			QcUi.notes(g, this.font, this, QcBlockPreview.notes(), this.width / 2, this.height - 36, this.width - 24,
					mouseX, mouseY);
		}
		super.render(g, mouseX, mouseY, delta);
	}

	/** The settings card's panel, labels and status line (its widgets come from init). */
	private void renderCard(GuiGraphics g, int body, int mouseX, int mouseY) {
		QcTool tool = this.card == QcToolCards.Card.BUILDING ? QcTool.UNITS : QcClientState.tool;
		QcUi.panel(g, this.font, this.right, this.top, COLUMN, CARD_HEIGHT, this.card.title, QcUi.color(tool));
		int x = this.right + 6;
		int width = COLUMN - 12;
		String status;
		int colour = QcUi.MUTED;
		int statusY = this.top + body + 2 * ROW + 3;
		switch (this.card) {
			case BUILDING -> {
				status = this.pickNote != null ? this.pickNote : styleStatus();
				colour = this.pickNote != null || missingRoles() > 0 ? QcUi.WARN : QcUi.MUTED;
			}
			case ROAD -> {
				status = this.roadNote != null ? this.roadNote : roadStatus();
				colour = this.roadNote != null || !roadMissing().isEmpty() ? QcUi.WARN : QcUi.MUTED;
			}
			case CLEAR -> {
				g.drawString(this.font, "clear margin", x, this.top + body + 3, QcUi.MUTED, false);
				g.drawString(this.font, "ground", x, this.top + body + ROW + 3, QcUi.MUTED, false);
				status = "carves cells; ground fills their floor";
			}
			case TWEAK -> status = QcClientState.tweakRoomBulk
					? "2+ units: makes them " + QcTweakScreen.roomName(QcClientState.tweakRoom) + "; 1: opens it"
					: "2+ units: sets " + QcUi.partitionName(QcClientState.tweakPartition) + " inside; 1: opens it";
			case TEMPLATE -> {
				String name = QcClientState.template == null || QcClientState.templateName.isEmpty()
						? "no template picked → Templates…" : "stamps: " + QcClientState.templateName;
				QcUi.fitted(g, this.font, this, name, x, this.top + body + ROW + 3, width,
						QcClientState.template == null ? QcUi.WARN : QcUi.TEXT, mouseX, mouseY);
				status = "array and mirror repeat it; " + QcKeys.nameOr(QcKeys.rotate, "Turn ↻") + " turns it"
						+ (QcKeys.name(QcKeys.rotate) == null ? "" : " in the world");
			}
			default -> status = "";
		}
		QcUi.fitted(g, this.font, this, status, x, statusY, width, colour, mouseX, mouseY);
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (!(this.getFocused() instanceof EditBox box && box.isFocused())) {
			if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_9) {
				int index = keyCode - GLFW.GLFW_KEY_1;
				if (index < QcTool.values().length) {
					setTool(QcTool.values()[index]);
					return true;
				}
			}
			if (hasControlDown() && keyCode == GLFW.GLFW_KEY_Z) {
				if (hasShiftDown()) {
					redo();
				} else {
					undo();
				}
				return true;
			}
			if (hasControlDown() && keyCode == GLFW.GLFW_KEY_Y) {
				redo();
				return true;
			}
			if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
				commit();
				onClose();
				QcInteraction.apply();
				return true;
			}
			if (QcKeys.tools != null && QcKeys.tools.matches(keyCode, scanCode)) {
				onClose();
				return true;
			}
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	@Override
	public void onClose() {
		commit();
		super.onClose();
	}

	@Override
	public void removed() {
		commit();
	}

	/**
	 * Plan undo from the screen. Pending margin/ground changes are committed first (so the undo
	 * reverts them), and the fields are reloaded afterwards: otherwise closing the screen would
	 * write the stale field values back over the restored plan and drop the redo stack.
	 */
	/** {@code ", Z in the world"} for a tooltip, or {@code ""} when the world key is unbound. */
	private static String inWorld(String key) {
		return key == null ? "" : ", " + key + " in the world";
	}

	private void undo() {
		commit();
		QcInteraction.undo();
		reload();
	}

	private void redo() {
		commit();
		QcInteraction.redo();
		reload();
	}

	/** The building the building tool adds to, in words: "adding to: house B · 6 units" or "next unit: a new house". */
	private static String buildingLabel() {
		com.qccore.core.plan.BuildingSpec active = QcClientState.activeBuilding();
		if (active == null) {
			return "next unit: a new " + QcClientState.design.template;
		}
		return "adding to: " + active.template + " " + QcClientState.building + " · "
				+ units(QcClientState.plan, QcClientState.building);
	}

	/** "1 unit" / "N units" of one building of the plan. */
	static String units(QcPlan plan, String key) {
		long count = plan.unitBuildings().values().stream().filter(key::equals).count();
		return count + (count == 1 ? " unit" : " units");
	}

	/**
	 * How many reached roles of the edited design's style still need a block; for a style no planned unit
	 * reaches yet (the next new building), 1 when the style has no block at all, since nothing is checked
	 * until a unit is placed.
	 */
	private static int missingRoles() {
		String style = QcClientState.editedDesign().style;
		java.util.Set<String> missing = QcBlockPreview.missing().get(style);
		if (missing != null) {
			return missing.size();
		}
		return unchosen(style) ? 1 : 0;
	}

	/** A building style of that name is missing from the plan or has no block chosen yet. */
	private static boolean unchosen(String style) {
		if (style == null || style.isEmpty() || com.qccore.core.qc.Templates.LEGACY.equals(QcClientState.editedDesign().template)) {
			return false;
		}
		com.qccore.core.qc.BlockChoice choice = QcClientState.plan.styles().get(style);
		return choice == null || choice.blocks().isEmpty();
	}

	/** What the edited design's style still lacks, in plain words. */
	private static String styleStatus() {
		String style = QcClientState.editedDesign().style;
		java.util.Set<String> missing = QcBlockPreview.missing().get(style);
		if (missing == null && unchosen(style)) {
			// not reached by any planned unit, so "complete" would only mean "not checked yet"
			return "style " + style + ": no blocks yet → Blocks…";
		}
		int count = missing == null ? 0 : missing.size();
		if (count == 0) {
			return "blocks complete · style " + style;
		}
		return count + (count == 1 ? " role" : " roles") + " without a block → Blocks…";
	}

	/**
	 * Makes sure the edited design's style is in the plan (as one undoable edit, as the first unit would),
	 * so Blocks… for the next new building opens on it instead of an empty chooser. Returns its name.
	 */
	static String ensureDesignStyle() {
		com.qccore.core.plan.BuildingSpec spec = QcClientState.editedDesign();
		String name = spec.style;
		if (name != null && !name.isEmpty() && !com.qccore.core.qc.Templates.LEGACY.equals(spec.template)
				&& !QcClientState.plan.styles().containsKey(name)) {
			QcInteraction.editFromScreen(() -> QcClientState.plan.styles()
					.putIfAbsent(name, new com.qccore.core.qc.BlockChoice(com.qccore.core.qc.Roles.BUILDING)) == null);
		}
		return name;
	}

	/** Cycles the active building through "new" and the plan's buildings. */
	private void stepBuilding(int delta) {
		java.util.List<String> keys = new java.util.ArrayList<>();
		keys.add(null);
		keys.addAll(QcClientState.plan.buildings().keySet());
		int index = keys.indexOf(QcClientState.activeBuilding() == null ? null : QcClientState.building);
		String next = keys.get(Math.floorMod(index + delta, keys.size()));
		QcClientState.building = next;
		if (next != null) {
			QcClientState.design = QcClientState.plan.buildings().get(next).copy();
		}
	}

	/** The plan's road styles, in order. */
	private static java.util.List<String> roadStyles() {
		java.util.List<String> names = new java.util.ArrayList<>();
		QcClientState.plan.styles().forEach((name, style) -> {
			if (style.kind().equals(com.qccore.core.qc.Roles.ROAD)) {
				names.add(name);
			}
		});
		return names;
	}

	/** "street · 12 cells", or "street · new" for a style no road uses (or that doesn't exist yet). */
	static String roadLabel() {
		String name = QcClientState.roadStyle;
		long cells = QcClientState.plan.roads().values().stream().filter(name::equals).count();
		return name + " · " + (cells == 0 ? "new" : cells + (cells == 1 ? " cell" : " cells"));
	}

	/** The required road roles of the active road style without a block (all of them when it doesn't exist yet). */
	private static java.util.Set<String> roadMissing() {
		com.qccore.core.qc.BlockChoice style = QcClientState.plan.styles().get(QcClientState.roadStyle);
		if (style == null) {
			return new com.qccore.core.qc.BlockChoice(com.qccore.core.qc.Roles.ROAD).missing();
		}
		if (!style.kind().equals(com.qccore.core.qc.Roles.ROAD)) {
			return java.util.Set.of();
		}
		java.util.Set<String> missing = new java.util.LinkedHashSet<>(style.missing());
		// roles only some plans need (the flight of a level change) come from the compiled plan
		java.util.Set<String> needed = QcBlockPreview.missing().get(QcClientState.roadStyle);
		if (needed != null) {
			missing.addAll(needed);
		}
		return missing;
	}

	/** What the road style still lacks, in plain words: "blocks complete" or "lanes 2, 3 without a block → Blocks…". */
	static String roadStatus() {
		com.qccore.core.qc.BlockChoice style = QcClientState.plan.styles().get(QcClientState.roadStyle);
		if (style != null && !style.kind().equals(com.qccore.core.qc.Roles.ROAD)) {
			return "'" + QcClientState.roadStyle + "' is a " + style.kind() + " style → New";
		}
		java.util.Set<String> missing = roadMissing();
		int stairs = QcBlockPreview.stairs().size();
		if (missing.isEmpty() && stairs > 0) {
			String flight = style == null ? null : style.get("flight");
			return stairs + " level change" + (stairs == 1 ? "" : "s") + " → stair" + (stairs == 1 ? "" : "s")
					+ " (flight: " + (flight == null ? "none" : QcUi.shortId(flight)) + ")";
		}
		if (missing.isEmpty() && !QcClientState.plan.roads().isEmpty()) {
			return "a road one layer up beside a street makes a stair";
		}
		return QcToolCards.roadStatus(missing);
	}

	/** The Road card's flight chip: "flight: oak stairs" or "flight: —". */
	private static String flightLabel() {
		com.qccore.core.qc.BlockChoice style = QcClientState.plan.styles().get(QcClientState.roadStyle);
		String flight = style == null ? null : style.get("flight");
		return "flight: " + (flight == null ? "—" : QcUi.shortId(flight));
	}

	/** Steps the road tool's style through the plan's road styles; with one or none it says so on the card. */
	private void stepRoadStyle(int delta) {
		java.util.List<String> names = roadStyles();
		if (names.isEmpty() || names.size() == 1 && names.get(0).equals(QcClientState.roadStyle)) {
			// in-screen word: the HUD that say() writes to is hidden behind this screen (T33)
			this.roadNote = names.isEmpty() ? "no road style yet: the first road makes '" + QcClientState.roadStyle + "'"
					: "the plan has one road style; New starts another";
			return;
		}
		this.roadNote = null;
		int index = names.indexOf(QcClientState.roadStyle);
		QcClientState.roadStyle = index < 0 ? names.get(delta > 0 ? 0 : names.size() - 1)
				: names.get(Math.floorMod(index + delta, names.size()));
	}

	/** A new, empty road style named after the active one ("street 2", "street 3", ...), as one undoable edit. */
	private void newRoadStyle() {
		String name = QcToolCards.nextRoadName(QcClientState.roadStyle, QcClientState.plan.styles().keySet());
		QcInteraction.editFromScreen(() -> QcClientState.plan.styles()
				.putIfAbsent(name, new com.qccore.core.qc.BlockChoice(com.qccore.core.qc.Roles.ROAD)) == null);
		QcClientState.roadStyle = name;
		this.roadNote = null;
	}

	/** Makes sure the active road style exists (as the road tool would on its first road); false if a building style holds the name. */
	private boolean ensureRoadStyle() {
		com.qccore.core.qc.BlockChoice style = QcClientState.plan.styles().get(QcClientState.roadStyle);
		if (style != null) {
			if (!style.kind().equals(com.qccore.core.qc.Roles.ROAD)) {
				this.roadNote = "'" + QcClientState.roadStyle + "' is a " + style.kind() + " style → New";
				return false;
			}
			return true;
		}
		String name = QcClientState.roadStyle;
		QcInteraction.editFromScreen(() -> QcClientState.plan.styles()
				.putIfAbsent(name, new com.qccore.core.qc.BlockChoice(com.qccore.core.qc.Roles.ROAD)) == null);
		return true;
	}

	/** Shows the plan's clear margin and ground block in the fields. */
	private void reload() {
		this.margin = QcClientState.plan.clearMargin;
		if (this.ground != null) {
			this.ground.setValue(QcClientState.plan.ground);
		}
	}

	/** Copies the clear margin and the ground block into the plan, as one undoable edit. */
	private void commit() {
		if (this.ground == null) {
			return;
		}
		int newMargin = this.margin;
		String newGround = this.ground.getValue().trim();
		if (newMargin != QcClientState.plan.clearMargin || !newGround.equals(QcClientState.plan.ground)) {
			QcInteraction.editFromScreen(() -> {
				QcClientState.plan.clearMargin = newMargin;
				QcClientState.plan.ground = newGround;
				return true;
			});
		}
	}
}
