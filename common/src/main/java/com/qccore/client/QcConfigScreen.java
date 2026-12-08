package com.qccore.client;

import com.qccore.core.UnitBlockConverter;
import com.qccore.core.UnitLayers;
import com.qccore.core.nbt.StructureNbt;
import com.qccore.core.palette.BlockComponent;
import com.qccore.core.palette.BlockPalette;
import com.qccore.core.palette.Defaults;
import com.qccore.core.palette.QcComponent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The Lattice screen ("QC Lattice & Layouts"): the session's lattice setting, Load layout… (a QC building from a
 * {@code .nbt}), and the legacy {@code qcsimple} palette it reads and builds with: five block ids and four uploaded
 * structures. Ids are shown without the {@code minecraft:} namespace, as in the block chooser and the picker.
 */
public class QcConfigScreen extends Screen {
	private static final int COLUMN = 204;
	private static final int TOP = 22;
	private static final int ID_STEP = 20;
	private static final int STRUCTURE_STEP = 26;
	private static final int FIELD_X = 84;
	private static final int FIELD_WIDTH = 114;
	private static final int ROW_HEIGHT = 16;
	private static final int RESIDUE_WIDTH = 18;

	/** The footer while Apply defaults waits for its second press. */
	private static final String ARM_DEFAULTS = "click Apply defaults again to reset all nine for good";

	private final Screen parent;
	private final List<IdRow> idRows = new ArrayList<>();
	private final List<ComponentRow> componentRows = new ArrayList<>();
	private EditBox residueA;
	private EditBox residueB;
	private EditBox residueC;
	private boolean latticeSet;
	private final QcConfirm confirm = new QcConfirm();
	private String footer = "";
	private boolean footerError;
	private int left;
	private int right;

	public QcConfigScreen() {
		this(null);
	}

	/** @param parent the screen Done and Esc return to, or {@code null} for the world */
	public QcConfigScreen(Screen parent) {
		super(Component.translatable("qccore.screen.components"));
		this.parent = parent;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		// a re-init (back from Choose…/Load layout…, window resize) rebuilds the fields: keep what was typed
		List<String> typedIds = new ArrayList<>();
		for (IdRow row : this.idRows) {
			typedIds.add(row.field().getValue());
		}
		String[] typedResidues = this.residueA == null ? null
				: new String[]{this.residueA.getValue(), this.residueB.getValue(), this.residueC.getValue()};
		this.idRows.clear();
		this.componentRows.clear();
		// back from Choose…/Load layout… or a resize: a reset armed before it must be armed again
		this.confirm.reset();
		if (ARM_DEFAULTS.equals(this.footer)) {
			this.footer = "";
		}
		this.left = this.width / 2 - COLUMN - 3;
		this.right = this.width / 2 + 3;
		BlockPalette palette = QcClientState.palette;
		addIdRow("framework", palette.frameworkBlock(), 0, "The 9x9x9 shell edges: corners and beams");
		addIdRow("row", palette.rowBlock(), 1, "Horizontal beams between the frame corners");
		addIdRow("column", palette.columnBlock(), 2, "Vertical posts on the unit edges");
		addIdRow("wall", palette.wallBlock(), 3, "Infill of the exposed outer faces");
		addIdRow("floor", palette.floorBlock(), 4, "The floor plane of every unit");

		this.latticeSet = QcClientState.alignA != null || QcClientState.alignB != null || QcClientState.alignC != null;
		int latticeY = latticeY();
		this.addRenderableWidget(new QcUi.Chip(this.left + FIELD_X, latticeY, 44, ROW_HEIGHT, "", this::toggleLattice)
				.label(() -> this.latticeSet ? "fixed" : "free").selected(() -> this.latticeSet)
				.tip("free: units go where you aim\nfixed: unit origins snap to (8x+a, 8y+b, 8z+c)"));
		this.residueA = residueField(this.left + FIELD_X + 50, QcClientState.alignA, "a: x residue (0-7)");
		this.residueB = residueField(this.left + FIELD_X + 74, QcClientState.alignB, "b: y residue (0-7)");
		this.residueC = residueField(this.left + FIELD_X + 98, QcClientState.alignC, "c: z residue (0-7)");
		if (typedResidues != null && this.latticeSet) {
			this.residueA.setValue(typedResidues[0]);
			this.residueB.setValue(typedResidues[1]);
			this.residueC.setValue(typedResidues[2]);
		}
		updateResidueVisibility();
		for (int i = 0; i < typedIds.size() && i < this.idRows.size(); i++) {
			this.idRows.get(i).field().setValue(typedIds.get(i));
			this.idRows.get(i).field().moveCursorToStart();
		}

		addComponentRow("inner wall", palette.innerWall(), 0);
		addComponentRow("gate", palette.gate(), 1);
		addComponentRow("outer wall", palette.outerWall(), 2);
		addComponentRow("inner column", palette.innerColumn(), 3);

		int bottom = this.height - 22;
		this.addRenderableWidget(new QcUi.Chip(this.left, bottom, 100, 18, "Apply defaults", this::applyDefaults)
				.tip("Reset the five block ids and the four structures to the built-in deepslate/spruce set;"
						+ " not undoable, so it takes a second press"));
		this.addRenderableWidget(new QcUi.Chip(this.left + 104, bottom, 100, 18, "Load layout…",
				() -> this.minecraft.setScreen(new QcFileBrowserScreen(this, QcFileBrowserScreen.Mode.LOAD_LAYOUT, null)))
				.tip("Replace the plan's units and these blocks with a QC building from a .nbt (undoable: Ctrl+Z here)"));
		this.addRenderableWidget(new QcUi.Chip(this.right + COLUMN - 100, bottom, 100, 18, "Done", this::done)
				.accent(QcUi.APPLY).primary().tip("Keep these components (Enter)"));
		if (!this.idRows.isEmpty()) {
			this.setInitialFocus(this.idRows.get(0).field());
		}
	}

	private int latticeY() {
		return TOP + QcUi.HEADER_HEIGHT + 4 + 5 * ID_STEP + 6;
	}

	@Override
	public void render(GuiGraphics context, int mouseX, int mouseY, float delta) {
		this.renderBackground(context);
		QcUi.titleBar(context, this.font, this, null);
		int latticeY = latticeY();
		QcUi.panel(context, this.font, this.left, TOP, COLUMN, latticeY + ROW_HEIGHT + 5 - TOP, "Blocks", QcUi.ACCENT);
		context.fill(this.left + 4, latticeY - 4, this.left + COLUMN - 4, latticeY - 3, 0xFF2B323D);
		for (IdRow row : this.idRows) {
			String value = row.field().getValue();
			boolean valid = isBlockId(value);
			row.field().setTextColor(valid ? QcUi.TEXT : QcUi.ERROR);
			int y = row.field().getY();
			context.fill(this.left + 4, y - 1, this.left + 22, y + 17, valid ? 0xFF1E252F : 0x60FF4040);
			if (valid) {
				context.renderItem(QcUi.blockIcon(value), this.left + 5, y);
			} else {
				context.drawString(this.font, "?", this.left + 11, y + 4, QcUi.ERROR, false);
			}
			context.drawString(this.font, row.label(), this.left + 26, y + 4, QcUi.MUTED, false);
		}
		context.drawString(this.font, "lattice", this.left + 26, latticeY + 4, QcUi.MUTED, false);

		int structuresHeight = QcUi.HEADER_HEIGHT + 4 + this.componentRows.size() * STRUCTURE_STEP + 2;
		QcUi.panel(context, this.font, this.right, TOP, COLUMN, structuresHeight, "Structures", QcUi.WARN);
		for (ComponentRow row : this.componentRows) {
			QcComponent component = row.component();
			int y = row.button().getY() - 1;
			context.drawString(this.font, row.label(), this.right + 6, y, QcUi.TEXT, false);
			if (component.isEmpty()) {
				context.drawString(this.font, "not configured", this.right + 6, y + 10, QcUi.ERROR, false);
			} else {
				String size = component.getSizeX() + "×" + component.getSizeY() + "×" + component.getSizeZ();
				context.drawString(this.font, size, this.right + 6 + this.font.width(row.label()) + 6, y, QcUi.OK, false);
				QcUi.fitted(context, this.font, this, String.valueOf(component.getPath()), this.right + 6, y + 10, COLUMN - 70,
						QcUi.DIM, mouseX, mouseY);
			}
		}
		if (!this.footer.isEmpty()) {
			QcUi.status(context, this.font, this, this.footer, this.footerError ? QcUi.ERROR : QcUi.OK, this.width / 2,
					this.height - 40, this.width - 24, mouseX, mouseY);
		}
		super.render(context, mouseX, mouseY, delta);
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
			done();
			return true;
		}
		// Ctrl+Z/Y undo and redo plan edits here too, as in the other screens that edit the plan (Load layout… is one);
		// the HUD that says what happened is hidden behind the screen, so the footer says it
		BlockPalette.Snapshot blocks = QcClientState.palette.snapshot();
		if (!(this.getFocused() instanceof EditBox box && box.isFocused()) && QcInteraction.undoKeys(keyCode)) {
			if (!QcClientState.palette.snapshot().equals(blocks)) {
				// undoing a Load layout… put its blocks back: show them instead of what the import had set
				for (IdRow row : this.idRows) {
					row.field().setValue(shown(row.component().getRawId()));
					row.field().moveCursorToStart();
				}
			}
			String said = QcClientState.message == null ? "" : QcClientState.message;
			// the footer no longer says a second click resets: disarm, as the block chooser's Ctrl+Z does
			this.confirm.reset();
			this.footer = said.startsWith("QC: ") ? said.substring(4) : said;
			this.footerError = false;
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	private void addIdRow(String label, BlockComponent component, int index, String tip) {
		EditBox field = new EditBox(this.font, this.left + FIELD_X, TOP + QcUi.HEADER_HEIGHT + 4 + index * ID_STEP,
				FIELD_WIDTH, ROW_HEIGHT, Component.literal(label));
		field.setMaxLength(128);
		field.setValue(shown(component.getRawId()));
		field.moveCursorToStart();
		field.setHint(Component.literal("block id").withStyle(s -> s.withColor(0x667080)));
		field.setTooltip(QcUi.tip(tip + "\nany block id, namespace optional"));
		this.addRenderableWidget(field);
		this.idRows.add(new IdRow(label, component, field));
	}

	private void addComponentRow(String label, QcComponent component, int index) {
		QcUi.Chip button = new QcUi.Chip(this.right + COLUMN - 58, TOP + QcUi.HEADER_HEIGHT + 6 + index * STRUCTURE_STEP,
				52, ROW_HEIGHT, "Choose…", () -> this.minecraft
				.setScreen(new QcFileBrowserScreen(this, QcFileBrowserScreen.Mode.PICK_COMPONENT, component)))
				.tip("Pick a .nbt structure for the " + label);
		this.addRenderableWidget(button);
		this.componentRows.add(new ComponentRow(label, component, button));
	}

	private EditBox residueField(int x, Integer value, String tip) {
		EditBox field = new EditBox(this.font, x, latticeY(), RESIDUE_WIDTH, ROW_HEIGHT, Component.literal("residue"));
		field.setMaxLength(1);
		field.setFilter(text -> text.matches("[0-7]?"));
		field.setValue(value == null ? "" : value.toString());
		field.setTooltip(QcUi.tip(tip));
		field.setHint(Component.literal(tip.substring(0, 1)).withStyle(s -> s.withColor(0x667080)));
		this.addRenderableWidget(field);
		return field;
	}

	private void updateResidueVisibility() {
		this.residueA.setVisible(this.latticeSet);
		this.residueB.setVisible(this.latticeSet);
		this.residueC.setVisible(this.latticeSet);
	}

	private void toggleLattice() {
		this.confirm.reset();
		if (ARM_DEFAULTS.equals(this.footer)) {
			this.footer = "";
		}
		this.latticeSet = !this.latticeSet;
		updateResidueVisibility();
		applyLatticeSetting();
	}

	/** Stores the typed residues while the lattice is on, and clears them while it is free. */
	private void applyLatticeSetting() {
		if (this.latticeSet) {
			QcClientState.alignA = residue(this.residueA);
			QcClientState.alignB = residue(this.residueB);
			QcClientState.alignC = residue(this.residueC);
		} else {
			QcClientState.alignA = null;
			QcClientState.alignB = null;
			QcClientState.alignC = null;
		}
	}

	private void applyDefaults() {
		// it replaces nine choices at once and has no undo step: a second press, like the other resets with no undo
		if (!this.confirm.confirm("defaults")) {
			this.footer = ARM_DEFAULTS;
			this.footerError = true;
			return;
		}
		Defaults.applyTo(QcClientState.palette);
		for (IdRow row : this.idRows) {
			row.field().setValue(shown(row.component().getRawId()));
			row.field().moveCursorToStart();
		}
		this.footer = "defaults restored";
		this.footerError = false;
	}

	private void done() {
		for (IdRow row : this.idRows) {
			if (!isBlockId(row.field().getValue())) {
				this.confirm.reset();
				this.footer = "fix the highlighted block ids";
				this.footerError = true;
				return;
			}
		}
		for (IdRow row : this.idRows) {
			String typed = row.field().getValue();
			// the field shows the id without "minecraft:": keep the stored id when the block is the same
			if (!java.util.Objects.equals(BlockComponent.normalise(typed), BlockComponent.normalise(row.component().getRawId()))) {
				row.component().setId(typed);
			}
		}
		applyLatticeSetting();
		QcClientState.changed();
		onClose();
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(this.parent);
	}

	/** Replaces the plan's units with {@code file} (an undoable step) and adopts the palette the import configured. */
	public void loadLayout(Path file) {
		String name = file.getFileName().toString();
		try {
			CompoundTag tag = QcSchematics.load(file);
			BlockPalette palette = QcClientState.palette;
			BlockPalette.Snapshot before = palette.snapshot();
			UnitLayers imported;
			try {
				imported = UnitBlockConverter.convertBlockMapToLayers(StructureNbt.read(tag), palette);
			} catch (RuntimeException e) {
				// the import adopts blocks as it goes: a file it gives up on must not leave half of them behind
				palette.restore(before);
				throw e;
			}
			// one undo step for both: Ctrl+Z puts back the units and the blocks the import adopted
			QcClientState.history.push(QcClientState.plan, before, palette.snapshot());
			QcClientState.plan.setUnits(imported);
			QcClientState.changed();
			if (!QcClientState.active) {
				// a freshly loaded layout lands at the player, not at a previous session's anchor
				QcClientState.anchor = null;
				QcInteraction.enterEditorMode(this.minecraft);
			}
			for (IdRow row : this.idRows) {
				row.field().setValue(shown(row.component().getRawId()));
				row.field().moveCursorToStart();
			}
			this.footer = "loaded " + name + ": " + imported.unitCount() + " unit(s) on "
					+ imported.layerKeys().size() + " layer(s)";
			this.footerError = false;
		} catch (IllegalStateException e) {
			this.footer = name + " contains no QC framework shell";
			this.footerError = true;
		} catch (RuntimeException e) {
			this.footer = e.getMessage() == null ? "could not load " + name : e.getMessage();
			this.footerError = true;
		}
	}

	/**
	 * The id as the block chooser and the picker show it: without the {@code minecraft:} namespace, so the 114-px
	 * field shows the block's name rather than a cut-off "minecraft:polished_d".
	 */
	static String shown(String raw) {
		return raw != null && raw.startsWith("minecraft:") ? raw.substring("minecraft:".length()) : raw;
	}

	/** Whether {@code raw} names a block, accepting ids without a namespace. */
	private static boolean isBlockId(String raw) {
		String id = BlockComponent.normalise(raw);
		if (id == null) {
			return false;
		}
		ResourceLocation identifier = ResourceLocation.tryParse(id);
		return identifier != null && BuiltInRegistries.BLOCK.getOptional(identifier).isPresent();
	}

	private static int residue(EditBox field) {
		String text = field.getValue();
		return text.isEmpty() ? 0 : Integer.parseInt(text);
	}

	private record IdRow(String label, BlockComponent component, EditBox field) {
	}

	private record ComponentRow(String label, QcComponent component, QcUi.Chip button) {
	}
}
