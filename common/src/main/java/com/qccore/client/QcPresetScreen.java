package com.qccore.client;

import com.qccore.client.QcUi.Chip;
import com.qccore.core.qc.Presets;
import com.qccore.core.qc.Preview;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * All presets of one kind of style on one screen (review #130, the user: "have a fullscreen or larger view of the
 * presets since there will be many"): every QC Shorts build's styles, generated from the builds
 * ({@link Presets}), in a searchable list with a live 3D sample of the selected one, shown on the template its
 * build used it on. Load (or a double-click) hands the preset to the block chooser, which copies it into the
 * selected style; every role stays the player's to change. Esc goes back without loading.
 */
public class QcPresetScreen extends Screen {
	private static final int TOP = 22;
	private static final int ROW = 15;

	private final Screen parent;
	private final String kind;
	private final String style;
	private final Consumer<String> load;
	private final List<String> all;
	private final QcSceneView view = new QcSceneView();
	private List<String> shown = List.of();
	private String query = "";
	private String selected;
	private int scroll;
	private int visibleRows;
	private int listW;
	private EditBox search;
	private int[] viewRect;
	private String viewName;
	private long lastClick;
	private String lastClicked;

	/** {@code load} receives the chosen preset's name; the screen returns to {@code parent} first. */
	public QcPresetScreen(Screen parent, String kind, String style, String current, Consumer<String> load) {
		super(Component.literal("QC Presets · " + kind));
		this.parent = parent;
		this.kind = kind;
		this.style = style;
		this.load = load;
		this.all = Presets.names(kind);
		this.selected = current != null && this.all.contains(current) ? current : this.all.isEmpty() ? null : this.all.get(0);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** The list label: {@code brickworks · house}, the build and the style it named. */
	static String label(String name) {
		Presets.Preset preset = Presets.get(name);
		String source = preset == null ? "" : preset.source();
		int dot = source.indexOf(".py");
		String build = dot > 3 && source.startsWith("qc_") ? source.substring(3, dot) : "";
		if (!build.isEmpty() && name.startsWith(build + "_")) {
			return build.replace('_', ' ') + " · " + name.substring(build.length() + 1).replace('_', ' ');
		}
		return name.replace('_', ' ');
	}

	private List<String> filter() {
		String q = this.query.trim().toLowerCase(Locale.ROOT);
		if (q.isEmpty()) {
			return this.all;
		}
		List<String> out = new ArrayList<>();
		for (String name : this.all) {
			Presets.Preset preset = Presets.get(name);
			String hay = (label(name) + " " + name + " " + preset.source() + " " + String.join(" ", preset.blocks().values()))
					.toLowerCase(Locale.ROOT);
			boolean every = true;
			for (String word : q.split("\\s+")) {
				every &= hay.contains(word);
			}
			if (every) {
				out.add(name);
			}
		}
		return out;
	}

	@Override
	protected void init() {
		this.shown = filter();
		if (!this.shown.isEmpty() && !this.shown.contains(this.selected)) {
			this.selected = this.shown.get(0);           // what the right side shows is always in the list
		}
		this.listW = Math.max(160, this.width * 11 / 20);
		int listTop = TOP + QcUi.HEADER_HEIGHT + 4;
		this.search = new EditBox(this.font, 6, listTop, this.listW - 12, ROW - 2, Component.literal("search"));
		this.search.setMaxLength(64);
		this.search.setValue(this.query);
		this.search.setHint(Component.literal("search: build, style or block").withStyle(st -> st.withColor(0x667080)));
		this.search.setResponder(text -> {
			if (!text.equals(this.query)) {
				this.query = text;
				this.scroll = 0;
				rebuild();
			}
		});
		this.addRenderableWidget(this.search);
		int rowsTop = listTop + ROW + 2;
		this.visibleRows = Math.max(1, (this.height - 30 - rowsTop) / ROW);
		this.scroll = Math.max(0, Math.min(this.scroll, this.shown.size() - this.visibleRows));
		for (int i = 0; i < Math.min(this.visibleRows, this.shown.size() - this.scroll); i++) {
			String name = this.shown.get(this.scroll + i);
			this.addRenderableWidget(new Chip(6, rowsTop + i * ROW, this.listW - 18, ROW - 2, label(name), () -> click(name))
					.selected(() -> name.equals(this.selected)));
		}
		int right = this.listW + 4;
		int rightW = this.width - right - 6;
		this.addRenderableWidget(new Chip(right, this.height - 22, (rightW - 4) / 2, 18, "Load", this::loadSelected)
				.accent(QcUi.APPLY).tip("Copy this preset's blocks into the style " + this.style
						+ " (double-click a row does the same); every role stays yours to change"));
		this.addRenderableWidget(new Chip(right + (rightW + 4) / 2, this.height - 22, (rightW - 4) / 2, 18, "Back", this::onClose)
				.tip("Back to the block chooser without loading (Esc)"));
		this.setInitialFocus(this.search);
	}

	private void rebuild() {
		boolean focused = this.search != null && this.search.isFocused();
		this.rebuildWidgets();
		if (focused) {
			this.setFocused(this.search);
			this.search.setFocused(true);
		}
	}

	private void click(String name) {
		long now = System.currentTimeMillis();
		boolean doubleClick = name.equals(this.lastClicked) && now - this.lastClick < 350;
		this.lastClick = now;
		this.lastClicked = name;
		this.selected = name;
		if (doubleClick) {
			loadSelected();
		}
	}

	private void loadSelected() {
		if (this.selected == null) {
			return;
		}
		this.minecraft.setScreen(this.parent);
		this.load.accept(this.selected);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		this.renderBackground(g);
		QcUi.titleBar(g, this.font, this, "↑↓ select · Enter load");
		int listH = this.height - 26 - TOP;
		QcUi.panel(g, this.font, 2, TOP, this.listW - 4, listH,
				"Presets · " + this.shown.size() + (this.shown.size() == this.all.size() ? "" : " of " + this.all.size()),
				QcUi.ACCENT);
		int rowsTop = TOP + QcUi.HEADER_HEIGHT + 4 + ROW + 2;
		if (this.shown.isEmpty()) {
			g.drawString(this.font, this.all.isEmpty() ? "no presets of this kind" : "nothing matches", 10, rowsTop + 2, QcUi.DIM, false);
		} else if (this.shown.size() > this.visibleRows) {
			int trackH = this.visibleRows * ROW - 2;
			int thumb = Math.max(8, trackH * this.visibleRows / this.shown.size());
			int thumbTop = rowsTop + (trackH - thumb) * this.scroll / Math.max(1, this.shown.size() - this.visibleRows);
			g.fill(this.listW - 10, rowsTop, this.listW - 7, rowsTop + trackH, 0xFF1E252F);
			g.fill(this.listW - 10, thumbTop, this.listW - 7, thumbTop + thumb, QcUi.MUTED);
		}
		int right = this.listW + 4;
		int rightW = this.width - right - 6;
		Presets.Preset preset = this.selected == null ? null : Presets.get(this.selected);
		QcUi.panel(g, this.font, this, right, TOP, rightW, 40, preset == null ? "—" : label(this.selected), QcUi.APPLY,
				mouseX, mouseY);
		if (preset != null) {
			String template = Presets.template(this.selected);
			QcUi.fitted(g, this.font, this, preset.source(), right + 5, TOP + QcUi.HEADER_HEIGHT + 4, rightW - 10, QcUi.DIM,
					mouseX, mouseY);
			QcUi.fitted(g, this.font, this, preset.blocks().size() + " roles" + (template == null ? "" : " · shown as a " + template),
					right + 5, TOP + QcUi.HEADER_HEIGHT + 15, rightW - 10, QcUi.TEXT, mouseX, mouseY);
		}
		int viewTop = TOP + 44;
		int viewH = this.height - 28 - viewTop;
		this.viewRect = null;
		if (preset != null && viewH >= 40) {
			QcUi.panel(g, this.font, right, viewTop, rightW, viewH, "Sample · drag to turn", QcUi.ACCENT);
			refreshView(preset);
			int innerTop = viewTop + QcUi.HEADER_HEIGHT + 3;
			int innerH = viewH - QcUi.HEADER_HEIGHT - 6;
			if (this.view.isEmpty()) {
				QcUi.fitted(g, this.font, this, this.view.status(), right + 5, innerTop + 2, rightW - 10, QcUi.DIM, mouseX, mouseY);
			} else {
				this.view.render(g, right + 3, innerTop, rightW - 6, innerH);
				this.viewRect = new int[] {right + 3, innerTop, rightW - 6, innerH};
			}
		}
		super.render(g, mouseX, mouseY, delta);
	}

	private void refreshView(Presets.Preset preset) {
		if (preset.name().equals(this.viewName)) {
			return;
		}
		this.viewName = preset.name();
		this.view.show(Preview.sample(preset.choice(), Presets.template(preset.name()), Map.of()));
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
		if (mouseX < this.listW && this.shown.size() > this.visibleRows) {
			int next = Math.max(0, Math.min(this.shown.size() - this.visibleRows, this.scroll - (int) Math.signum(delta) * 3));
			if (next != this.scroll) {
				this.scroll = next;
				rebuild();
			}
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, delta);
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if ((keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_UP) && !this.shown.isEmpty()) {
			int at = Math.max(0, this.shown.indexOf(this.selected));
			at = Math.floorMod(at + (keyCode == GLFW.GLFW_KEY_DOWN ? 1 : -1), this.shown.size());
			this.selected = this.shown.get(at);
			if (at < this.scroll) {
				this.scroll = at;
			} else if (at >= this.scroll + this.visibleRows) {
				this.scroll = at - this.visibleRows + 1;
			}
			rebuild();
			return true;
		}
		if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && this.selected != null) {
			if (!this.shown.contains(this.selected) && !this.shown.isEmpty()) {
				this.selected = this.shown.get(0);
			}
			loadSelected();
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	/** Esc returns to the block chooser, like Back (Screen's default would close to the world). */
	@Override
	public void onClose() {
		this.minecraft.setScreen(this.parent);
	}
}
