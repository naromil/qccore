package com.qccore.client;

import com.qccore.client.QcUi.Chip;
import com.qccore.core.QcResult;
import com.qccore.core.plan.QcPlan;
import com.qccore.core.qc.Preview;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * QC unit templates: pick one to stamp with the template tool, save the current plan as a template
 * (geometry and style names only: the chosen blocks are stripped), export it as a plan file (blocks kept,
 * {@link QcTemplates#PLAN_SUFFIX}, the file qckit writes for every Short), or delete one. A stamped
 * template's styles are filled in the block chooser. The templates are a clickable
 * list (scroll with the wheel, double-click to use at once); the actions act on the selected one.
 * The selected template is previewed in 3D, built with default blocks wherever its styles are
 * empty ({@link Preview#withDefaults}); the defaults stay in the preview, the stamped template still
 * brings empty styles for the player to fill.
 */
public class QcTemplateScreen extends Screen {
	private static final int COLUMN = 204;
	private static final int TOP = 22;
	private static final int ROW = 16;

	private final Screen parent;
	private final List<Chip> rows = new ArrayList<>();
	private List<String> names = List.of();
	private int selected;
	private int scroll;
	/** Whether the next layout scrolls the selected row into view (not after a wheel scroll). */
	private boolean reveal = true;
	private int visibleRows;
	private EditBox nameField;
	private String typedName;
	private String footer = "";
	private boolean footerError;
	private long lastClick;
	private int lastClicked = -1;
	private int left;
	private int right;
	private final QcConfirm confirm = new QcConfirm();
	private final QcSceneView view = new QcSceneView();
	private String viewName;
	private int[] viewRect;
	private String viewStatus;
	/** Templates touching more cells than this are not previewed. */
	private static final int PREVIEW_CELLS = 256;

	public QcTemplateScreen(Screen parent) {
		super(Component.translatable("qccore.screen.templates"));
		this.parent = parent;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		this.names = QcTemplates.list();
		if (this.typedName == null) {
			int index = this.names.indexOf(QcClientState.templateName);
			this.selected = Math.max(0, index);
		}
		this.selected = Math.max(0, Math.min(this.selected, this.names.size() - 1));
		this.left = this.width / 2 - COLUMN - 3;
		this.right = this.width / 2 + 3;
		int listTop = TOP + QcUi.HEADER_HEIGHT + 4;
		this.visibleRows = Math.max(1, (this.height - 30 - listTop - 4) / ROW);
		if (this.reveal) {
			if (this.selected < this.scroll) {
				this.scroll = this.selected;
			} else if (this.selected >= this.scroll + this.visibleRows) {
				this.scroll = this.selected - this.visibleRows + 1;
			}
			this.reveal = false;
		}
		this.scroll = Math.max(0, Math.min(this.scroll, this.names.size() - this.visibleRows));
		this.rows.clear();
		for (int i = 0; i < Math.min(this.visibleRows, this.names.size() - this.scroll); i++) {
			int index = this.scroll + i;
			String name = this.names.get(index);
			Chip row = new Chip(this.left + 4, listTop + i * ROW, COLUMN - 14, ROW - 2, name, () -> click(index))
					.selected(() -> this.selected == index).accent(QcUi.color(QcTool.TEMPLATE))
					.label(() -> name + (name.equals(QcClientState.templateName) ? "  ✔" : ""));
			this.rows.add(this.addRenderableWidget(row));
		}

		int y = TOP + QcUi.HEADER_HEIGHT + 18;
		int inner = COLUMN - 8;
		int half = (inner - 2) / 2;
		this.addRenderableWidget(new Chip(this.right + 4, y, inner, 18, "Use for the template tool", () -> use(false))
				.icon(() -> new ItemStack(Items.STRUCTURE_BLOCK), false).accent(QcUi.color(QcTool.TEMPLATE))
				.tip("Switch to the template tool with this template (double-click a row does the same)."
						+ " " + QcKeys.nameOr(QcKeys.rotate, "Turn ↻") + " turns a template a quarter; array and mirror repeat it"));
		y += 20;
		this.addRenderableWidget(new Chip(this.right + 4, y, half, ROW - 2, "Choose blocks…",
				() -> this.minecraft.setScreen(new QcBlockChooserScreen(this)))
				.tip("Fill in the blocks of the plan's styles (a stamped template brings empty ones)"));
		this.addRenderableWidget(new Chip(this.right + 6 + half, y, half, ROW - 2, "Delete", this::delete)
				.accent(QcUi.ERROR).tip("Delete the template file"));

		int saveTop = TOP + 70;
		y = saveTop + QcUi.HEADER_HEIGHT + 4;
		this.nameField = new EditBox(this.font, this.right + 4, y, inner, ROW, Component.literal("name"));
		this.nameField.setMaxLength(64);
		this.nameField.setValue(this.typedName != null ? this.typedName
				: QcClientState.templateName.isEmpty() ? "qc_template" : QcClientState.templateName);
		this.nameField.setResponder(text -> this.typedName = text);
		this.addRenderableWidget(this.nameField);
		y += ROW + 2;
		this.addRenderableWidget(new Chip(this.right + 4, y, half, ROW, "Save as template", this::save)
				.accent(QcUi.APPLY).tip("Saves buildings, partitions, roads and clears; the chosen blocks are stripped.\n"
						+ QcTemplates.dir().toAbsolutePath()));
		this.addRenderableWidget(new Chip(this.right + 6 + half, y, half, ROW, "Export plan file", this::export)
				.tip("Writes the plan with its blocks as <name>" + QcTemplates.PLAN_SUFFIX + ", the plan file qckit"
						+ " (worldedit) writes for every QC Short: it opens here like a template and keeps its blocks.\n"
						+ QcTemplates.dir().toAbsolutePath()));

		this.addRenderableWidget(new Chip(this.right + COLUMN - 100, this.height - 22, 100, 18, "Done", this::onClose)
				.tip("Back to the tools (Esc)"));
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		this.renderBackground(g);
		QcUi.titleBar(g, this.font, this, null);
		int listHeight = QcUi.HEADER_HEIGHT + 8 + this.visibleRows * ROW;
		QcUi.panel(g, this.font, this.left, TOP, COLUMN, listHeight, "Templates · " + this.names.size(),
				QcUi.color(QcTool.TEMPLATE));
		if (this.names.isEmpty()) {
			g.drawString(this.font, "no templates yet", this.left + 8, TOP + QcUi.HEADER_HEIGHT + 6, QcUi.DIM, false);
			g.drawString(this.font, "plan something, then save it →", this.left + 8, TOP + QcUi.HEADER_HEIGHT + 18, QcUi.DIM, false);
		} else if (this.names.size() > this.visibleRows) {
			int trackTop = TOP + QcUi.HEADER_HEIGHT + 4;
			int trackHeight = this.visibleRows * ROW - 2;
			int thumb = Math.max(8, trackHeight * this.visibleRows / this.names.size());
			int thumbTop = trackTop + (trackHeight - thumb) * this.scroll / Math.max(1, this.names.size() - this.visibleRows);
			g.fill(this.left + COLUMN - 7, trackTop, this.left + COLUMN - 4, trackTop + trackHeight, 0xFF1E252F);
			g.fill(this.left + COLUMN - 7, thumbTop, this.left + COLUMN - 4, thumbTop + thumb, QcUi.MUTED);
		}

		QcUi.panel(g, this.font, this.right, TOP, COLUMN, 66, "Selected", QcUi.ACCENT);
		String current = this.names.isEmpty() ? "—" : this.names.get(this.selected);
		QcUi.fitted(g, this.font, this, current, this.right + 6, TOP + QcUi.HEADER_HEIGHT + 4, COLUMN - 12, QcUi.TEXT,
				mouseX, mouseY);
		int saveTop = TOP + 70;
		QcUi.panel(g, this.font, this.right, saveTop, COLUMN, 58, "Save the current plan", QcUi.APPLY);
		int hintY = saveTop + 62;
		QcUi.fitted(g, this.font, this, QcClientState.plan.isEmpty() ? "the plan is empty" : "plan: " + QcUi.planSummary(),
				this.right + 2, hintY, COLUMN - 4, QcUi.DIM, mouseX, mouseY);
		int viewTop = hintY + 12;
		int viewH = this.height - 26 - viewTop;
		this.viewRect = null;
		if (viewH >= 40 && !this.names.isEmpty()) {
			QcUi.panel(g, this.font, this.right, viewTop, COLUMN, viewH,
					QcTemplates.isPlanFile(current) ? "Preview · its blocks" : "Preview · default blocks",
					QcUi.color(QcTool.TEMPLATE));
			refreshView(current);
			int innerTop = viewTop + QcUi.HEADER_HEIGHT + 3;
			int innerH = viewH - QcUi.HEADER_HEIGHT - 6;
			if (this.view.isEmpty()) {
				String why = this.viewStatus != null ? this.viewStatus
						: this.view.status().isEmpty() ? "nothing to draw (old qcsimple units are not previewed)" : this.view.status();
				QcUi.fitted(g, this.font, this, why, this.right + 5, innerTop + 2, COLUMN - 10, QcUi.DIM, mouseX, mouseY);
			} else {
				this.view.render(g, this.right + 3, innerTop, COLUMN - 6, innerH);
				this.viewRect = new int[] {this.right + 3, innerTop, COLUMN - 6, innerH};
			}
		}
		if (!this.footer.isEmpty()) {
			// the bottom strip left of Done, clear of the preview panel (T24)
			QcUi.statusFrom(g, this.font, this, this.footer, this.footerError ? QcUi.ERROR : QcUi.OK, this.left, this.height - 20,
					this.right + COLUMN - 104 - this.left, mouseX, mouseY);
		}
		super.render(g, mouseX, mouseY, delta);
	}

	/** Builds the selected template for the preview when the selection changed. */
	private void refreshView(String name) {
		if (name.equals(this.viewName)) {
			return;
		}
		this.viewName = name;
		try {
			QcPlan plan = QcTemplates.load(name).plan();
			if (plan.cells().size() > PREVIEW_CELLS) {
				this.view.show(null);
				this.viewStatus = "too big to preview (" + plan.cells().size() + " cells)";
				return;
			}
			this.view.show(Preview.withDefaults(plan));
			this.viewStatus = null;
		} catch (RuntimeException e) {
			this.view.show(null);
			this.viewStatus = "could not read " + name;
		}
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
		int[] r = this.viewRect;
		if (r != null && mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3]) {
			this.view.drag(dx);
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, dx, dy);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
		if (mouseX < this.width / 2 && this.names.size() > this.visibleRows) {
			int next = Math.max(0, Math.min(this.names.size() - this.visibleRows, this.scroll - (int) Math.signum(delta)));
			if (next != this.scroll) {
				this.scroll = next;
				rebuild();
			}
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, delta);
	}

	/** Esc returns to the tools screen, like Done (Screen's default would close to the world). */
	@Override
	public void onClose() {
		this.minecraft.setScreen(this.parent);
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (!this.nameField.isFocused() && !this.names.isEmpty()) {
			if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_UP) {
				int step = keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN ? 1 : -1;
				this.selected = Math.floorMod(this.selected + step, this.names.size());
				this.confirm.reset();
				this.reveal = true;
				rebuild();
				return true;
			}
			if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
				use(false);
				return true;
			}
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	private void click(int index) {
		long now = System.currentTimeMillis();
		boolean doubleClick = index == this.lastClicked && now - this.lastClick < 350;
		this.lastClick = now;
		this.lastClicked = index;
		if (index != this.selected) {
			this.confirm.reset();
		}
		this.selected = index;
		if (doubleClick) {
			use(false);
		}
	}

	/** Re-lays the widgets (the list rows depend on the scroll position), keeping the typed name. */
	private void rebuild() {
		if (this.nameField != null) {
			this.typedName = this.nameField.getValue();
		}
		this.rebuildWidgets();
	}

	private void use(boolean unused) {
		if (this.names.isEmpty()) {
			return;
		}
		String name = this.names.get(this.selected);
		try {
			QcTemplates.Template template = QcTemplates.load(name);
			QcClientState.template = template.plan();
			QcClientState.templateName = name;
			QcClientState.templateRotation = 0;
			QcClientState.tool = QcTool.TEMPLATE;
			QcClientState.points.clear();
			String lost = QcResult.first(template.unsupported());
			this.footer = "template tool: " + name + " (" + template.plan().summary() + ")"
					+ (lost == null ? "" : " · left out: " + lost);
			this.footerError = false;
		} catch (RuntimeException e) {
			this.footer = "could not load " + name + ": " + e.getMessage();
			this.footerError = true;
		}
	}

	private void delete() {
		if (this.names.isEmpty()) {
			return;
		}
		String name = this.names.get(this.selected);
		if (!this.confirm.confirm("delete:" + name)) {
			this.footer = "click Delete again to delete " + name + " for good";
			this.footerError = true;
			return;
		}
		try {
			QcTemplates.delete(name);
			if (name.equals(QcClientState.templateName)) {
				QcClientState.template = null;
				QcClientState.templateName = "";
			}
			this.footer = "deleted " + name;
			this.footerError = false;
		} catch (RuntimeException e) {
			this.footer = "could not delete " + name + ": " + e.getMessage();
			this.footerError = true;
		}
		this.names = QcTemplates.list();
		this.selected = Math.min(this.selected, Math.max(0, this.names.size() - 1));
		this.reveal = true;
		rebuild();
	}

	/** Writes the current plan as a plan file (blocks kept), asking a second click before replacing one. */
	private void export() {
		if (QcClientState.plan.isEmpty()) {
			this.footer = "the plan is empty";
			this.footerError = true;
			return;
		}
		String raw = this.nameField.getValue();
		String file = QcTemplates.planFileName(raw);
		if (QcTemplates.planExists(raw) && !this.confirm.confirm("export:" + file)) {
			this.footer = file + " exists: click Export again to replace it with this plan";
			this.footerError = true;
			return;
		}
		try {
			QcTemplates.export(raw, QcClientState.plan);
			this.footer = "exported " + file;
			this.footerError = false;
			this.viewName = null;
			this.names = QcTemplates.list();
			this.selected = Math.max(0, this.names.indexOf(file));
			this.reveal = true;
			rebuild();
		} catch (RuntimeException e) {
			this.footer = "could not export: " + e.getMessage();
			this.footerError = true;
		}
	}

	private void save() {
		if (QcClientState.plan.isEmpty()) {
			this.footer = "the plan is empty";
			this.footerError = true;
			return;
		}
		String raw = this.nameField.getValue();
		String saved = QcSchematics.normaliseName(raw);
		if (QcTemplates.exists(raw) && !this.confirm.confirm("save:" + saved)) {
			this.footer = "template " + saved + " exists: click Save again to replace it with this plan";
			this.footerError = true;
			return;
		}
		try {
			Path file = QcTemplates.save(raw, QcClientState.plan);
			this.footer = "saved " + file.getFileName();
			this.footerError = false;
			// the preview is cached by name, and a replaced template keeps its name
			this.viewName = null;
			this.names = QcTemplates.list();
			this.selected = Math.max(0, this.names.indexOf(saved));
			this.reveal = true;
			rebuild();
		} catch (RuntimeException e) {
			this.footer = "could not save: " + e.getMessage();
			this.footerError = true;
		}
	}
}
