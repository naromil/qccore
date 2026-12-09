package com.qccore.client;

import com.qccore.core.plan.BlockIds;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The shared look of the QC screens and the HUD: one flat dark theme with an accent colour per
 * tool, framed panels with a title strip, {@link Chip} buttons that show their selected state, the
 * {@link Stepper} number widget (click the arrows, scroll, Shift for steps of 8) and a status pill.
 */
public final class QcUi {
	public static final int PANEL = 0xD0101318;
	public static final int PANEL_BORDER = 0xFF2B323D;
	public static final int HEADER = 0xF01A202A;
	public static final int ACCENT = 0xFF5FB4FF;
	public static final int TEXT = 0xFFF2F4F7;
	public static final int MUTED = 0xFF9AA4B2;
	public static final int DIM = 0xFF667080;
	public static final int OK = 0xFF6BE38A;
	public static final int ERROR = 0xFFFF6B6B;
	public static final int WARN = 0xFFFFD166;
	public static final int APPLY = 0xFF3FBF6A;
	private static final int CHIP = 0xFF1E252F;
	private static final int CHIP_HOVER = 0xFF2C3644;
	private static final int CHIP_BORDER = 0xFF323B48;
	private static final int CHIP_DISABLED = 0xFF161A20;
	/** Height of the title strip of a {@link #panel}; the content starts below it. */
	public static final int HEADER_HEIGHT = 13;

	private QcUi() {
	}

	/** A framed panel with an optional title strip whose left edge carries {@code accent}. */
	public static void panel(GuiGraphics g, Font font, int x, int y, int w, int h, String title, int accent) {
		g.fill(x, y, x + w, y + h, PANEL);
		g.renderOutline(x, y, w, h, PANEL_BORDER);
		if (title != null && !title.isEmpty()) {
			g.fill(x + 1, y + 1, x + w - 1, y + HEADER_HEIGHT, HEADER);
			g.fill(x + 1, y + 1, x + 3, y + HEADER_HEIGHT, accent);
			g.drawString(font, fit(font, title, w - 10), x + 7, y + 3, TEXT, false);
		}
	}

	/** {@link #panel} whose title, when cut, shows whole as a tooltip on {@code screen} while the pointer is on it. */
	public static void panel(GuiGraphics g, Font font, Screen screen, int x, int y, int w, int h, String title, int accent,
			int mouseX, int mouseY) {
		panel(g, font, x, y, w, h, null, accent);
		if (title != null && !title.isEmpty()) {
			g.fill(x + 1, y + 1, x + w - 1, y + HEADER_HEIGHT, HEADER);
			g.fill(x + 1, y + 1, x + 3, y + HEADER_HEIGHT, accent);
			fitted(g, font, screen, title, x + 7, y + 3, w - 10, TEXT, mouseX, mouseY);
		}
	}

	/** The screen title as a bar across the top. */
	public static void titleBar(GuiGraphics g, Font font, Screen screen, String hint) {
		g.fillGradient(0, 0, screen.width, 14, 0xE0141A22, 0xC0141A22);
		g.fill(0, 14, screen.width, 15, ACCENT);
		g.drawCenteredString(font, screen.getTitle(), screen.width / 2, 3, TEXT);
		if (hint != null && screen.width - font.width(hint) - 6 > (screen.width + font.width(screen.getTitle())) / 2 + 8) {
			g.drawString(font, hint, screen.width - font.width(hint) - 6, 3, DIM, false);
		}
	}

	/** A one-line message in a rounded-looking pill centred on {@code centerX}. */
	public static void status(GuiGraphics g, Font font, String text, int color, int centerX, int y) {
		if (text == null || text.isEmpty()) {
			return;
		}
		int w = font.width(text) + 12;
		int x = centerX - w / 2;
		g.fill(x + 1, y, x + w - 1, y + 13, 0xE0101318);
		g.fill(x, y + 1, x + w, y + 12, 0xE0101318);
		g.fill(x + 1, y + 12, x + w - 1, y + 13, color);
		g.drawString(font, text, x + 6, y + 3, color, false);
	}

	/**
	 * A one-line message pill starting at {@code x} and never wider than {@code maxWidth}: a longer text is cut and
	 * ends in "…". For footers that share a row with buttons, so the pill can't run under them.
	 */
	public static void status(GuiGraphics g, Font font, String text, int color, int x, int y, int maxWidth) {
		if (text == null || text.isEmpty() || maxWidth <= 20) {
			return;
		}
		String shown = fit(font, text, maxWidth - 12);
		int w = font.width(shown) + 12;
		g.fill(x + 1, y, x + w - 1, y + 13, 0xE0101318);
		g.fill(x, y + 1, x + w, y + 12, 0xE0101318);
		g.fill(x + 1, y + 12, x + w - 1, y + 13, color);
		g.drawString(font, shown, x + 6, y + 3, color, false);
	}

	/**
	 * {@link #status(GuiGraphics, Font, String, int, int, int, int)} (a pill from {@code x}, never wider than
	 * {@code maxWidth}); while the pointer is on a pill whose text was cut, {@code screen} shows the whole text.
	 */
	public static void statusFrom(GuiGraphics g, Font font, Screen screen, String text, int color, int x, int y,
			int maxWidth, int mouseX, int mouseY) {
		if (text == null || text.isEmpty() || maxWidth <= 20) {
			return;
		}
		status(g, font, text, color, x, y, maxWidth);
		String shown = fit(font, text, maxWidth - 12);
		int w = font.width(shown) + 12;
		if (!shown.equals(text) && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 13) {
			screen.setTooltipForNextRenderPass(font.split(Component.literal(text), 240));
		}
	}

	/**
	 * The notes pill, where a problem pill would show when there is none: "note: first (+N more)" in
	 * {@link #WARN}; while the pointer is on it, {@code screen} lists every note (or the whole cut text).
	 */
	public static void notes(GuiGraphics g, Font font, Screen screen, java.util.List<String> notes, int centerX, int y,
			int maxWidth, int mouseX, int mouseY) {
		if (notes.isEmpty()) {
			return;
		}
		String text = "note: " + notes.get(0) + (notes.size() > 1 ? " (+" + (notes.size() - 1) + " more)" : "");
		status(g, font, screen, text, WARN, centerX, y, maxWidth, mouseX, mouseY);
		int w = font.width(fit(font, text, maxWidth)) + 12;
		if (notes.size() > 1 && Math.abs(mouseX - centerX) < w / 2 && mouseY >= y && mouseY < y + 13) {
			screen.setTooltipForNextRenderPass(font.split(Component.literal(String.join("\n", notes)), 240));
		}
	}

	/**
	 * A centred status pill cut to {@code maxWidth} by {@link #fit}; while the pointer is on a pill whose text was
	 * cut, {@code screen} shows the whole text as a tooltip.
	 */
	public static void status(GuiGraphics g, Font font, Screen screen, String text, int color, int centerX, int y,
			int maxWidth, int mouseX, int mouseY) {
		String shown = fit(font, text, maxWidth);
		if (shown == null || shown.isEmpty()) {
			return;
		}
		status(g, font, shown, color, centerX, y);
		int w = font.width(shown) + 12;
		if (!shown.equals(text) && Math.abs(mouseX - centerX) < w / 2 && mouseY >= y && mouseY < y + 13) {
			screen.setTooltipForNextRenderPass(font.split(Component.literal(text), 240));
		}
	}

	/**
	 * {@link com.qccore.core.plan.QcPlan#summary()} shortened for narrow panels: "3 units in 1 bldg · 2 road". Road
	 * and cleared counts appear only when there are some, so the panel heading that carries it fits at 427x240.
	 */
	public static String planSummary() {
		com.qccore.core.plan.QcPlan plan = QcClientState.plan;
		int units = plan.units().unitCount();
		if (plan.isEmpty()) {
			return "empty";
		}
		java.util.List<String> parts = new java.util.ArrayList<>();
		if (units > 0) {
			parts.add(units + (units == 1 ? " unit" : " units") + " in " + plan.buildings().size() + " bldg");
		}
		if (!plan.roads().isEmpty()) {
			parts.add(plan.roads().size() + " road");
		}
		if (!plan.clears().isEmpty()) {
			parts.add(plan.clears().size() + " cleared");
		}
		return String.join(" · ", parts);
	}

	/**
	 * {@code text} cut to {@code width} px. A cut text ends in "…", as chip labels and footer pills do, so a
	 * shortened name or path never reads as if it were whole.
	 */
	public static String fit(Font font, String text, int width) {
		if (text == null || font.width(text) <= width) {
			return text;
		}
		return font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
	}

	/**
	 * Draws {@code text} at {@code x, y} cut to {@code width} px by {@link #fit}. While the pointer rests on a
	 * text that was cut, {@code screen} shows the whole text as a tooltip, as a chip shows its tip; a text that
	 * fits gets none. Returns the drawn width.
	 */
	public static int fitted(GuiGraphics g, Font font, Screen screen, String text, int x, int y, int width, int color,
			int mouseX, int mouseY) {
		String shown = fit(font, text, width);
		if (shown == null) {
			return 0;
		}
		int drawn = font.width(shown);
		g.drawString(font, shown, x, y, color, false);
		if (!shown.equals(text) && mouseX >= x && mouseX < x + drawn && mouseY >= y - 1 && mouseY < y + 9) {
			screen.setTooltipForNextRenderPass(font.split(Component.literal(text), 240));
		}
		return drawn;
	}

	/** {@link #fitted} centred on {@code centerX}. */
	public static void fittedCentered(GuiGraphics g, Font font, Screen screen, String text, int centerX, int y, int width,
			int color, int mouseX, int mouseY) {
		String shown = fit(font, text, width);
		if (shown != null) {
			fitted(g, font, screen, text, centerX - font.width(shown) / 2, y, width, color, mouseX, mouseY);
		}
	}

	public static Tooltip tip(String text) {
		return Tooltip.create(Component.literal(text));
	}

	/** Opaque ARGB colour of a tool (the colour its wireframes are drawn in). */
	public static int color(QcTool tool) {
		return 0xFF000000 | (int) (tool.red * 255) << 16 | (int) (tool.green * 255) << 8 | (int) (tool.blue * 255);
	}

	/** A short label for the tool tiles. */
	/** A block id for a small label: no namespace, no states, underscores as spaces ("oak stairs"). */
	public static String shortId(String id) {
		String base = id;
		int bracket = base.indexOf('[');
		if (bracket >= 0) {
			base = base.substring(0, bracket);
		}
		int colon = base.indexOf(':');
		return base.substring(colon + 1).replace('_', ' ');
	}

	public static String shortName(QcTool tool) {
		return switch (tool) {
			case UNITS -> "building";
			case ERASE -> "erase";
			case ASSIGN -> "assign";
			case TWEAK -> "tweak";
			case CLEAR -> "clear";
			case ROAD -> "road";
			case TEMPLATE -> "template";
		};
	}

	/** What a tool does, for its tooltip. */
	public static String describe(QcTool tool) {
		return switch (tool) {
			case UNITS -> "Building: add QC units to the active building (a new one if none is active)";
			case ERASE -> "Erase: remove planned units, roads and cleared cells";
			case ASSIGN -> "Assign: move planned units into the active building";
			case TWEAK -> "Tweak: click a planned or built unit to set each side's partition, door and room,\n"
					+ "or a planned road cell for its stair (never, side, straight or switchback)\n"
					+ "(a built building comes back into the plan whole; " + QcKeys.nameOr(QcKeys.build, "Apply plan") + " rebuilds it);\n"
					+ "with a shape of 2+ units, set the bulk partition (" + partitionName(QcClientState.tweakPartition) + ") inside it";
			case CLEAR -> "Clear terrain: carve the cells, level the floor if a ground block is set";
			case ROAD -> "Road: lay a QC road in the active road style (blocks in the block chooser)";
			case TEMPLATE -> "Template: stamp the chosen template; " + QcKeys.nameOr(QcKeys.rotate, "Turn ↻") + " turns it";
		};
	}

	/** The item drawn on a tool's tile and in the HUD. */
	public static ItemStack icon(QcTool tool) {
		return switch (tool) {
			case UNITS -> blockIcon(QcClientState.activeStyleBlock("frame"), Items.BRICKS);
			case ERASE -> new ItemStack(Items.BARRIER);
			case ASSIGN -> new ItemStack(Items.BRUSH);
			case TWEAK -> new ItemStack(Items.DEBUG_STICK);
			case CLEAR -> new ItemStack(Items.IRON_SHOVEL);
			case ROAD -> new ItemStack(Items.DIRT_PATH);
			case TEMPLATE -> new ItemStack(Items.STRUCTURE_BLOCK);
		};
	}

	/** A partition in words: walls, gates, open, design. */
	public static String partitionName(com.qccore.core.plan.QcPlan.Partition partition) {
		return switch (partition) {
			case WALL -> "walls";
			case GATE -> "gates";
			case OPEN -> "open";
			case DESIGN -> "design";
		};
	}

	/** The item of the block {@code id} names (states allowed), or {@code fallback} when it names none. */
	public static ItemStack blockIcon(String id, net.minecraft.world.item.Item fallback) {
		ItemStack stack = blockIcon(id);
		return stack.isEmpty() && fallback != null ? new ItemStack(fallback) : stack;
	}

	/** The item of the block {@code id} names, or {@link ItemStack#EMPTY}. */
	public static ItemStack blockIcon(String id) {
		if (id == null || id.isBlank()) {
			return ItemStack.EMPTY;
		}
		try {
			BlockState state = BlockIds.parse(id);
			return state == null ? ItemStack.EMPTY : new ItemStack(state.getBlock().asItem());
		} catch (RuntimeException e) {
			return ItemStack.EMPTY;
		}
	}

	/** A small block-id validity mark: a green dot for a block, red for anything else, nothing when blank. */
	public static void idMark(GuiGraphics g, int x, int y, String id) {
		if (id == null || id.isBlank()) {
			return;
		}
		boolean valid;
		try {
			valid = BlockIds.parse(id) != null;
		} catch (RuntimeException e) {
			valid = false;
		}
		g.fill(x, y, x + 4, y + 4, valid ? OK : ERROR);
	}

	/**
	 * A flat button with a hover state, an optional icon and a "selected" state (accent bar plus a
	 * tinted face) read from a supplier every frame, so a group of chips works as a radio group.
	 */
	public static class Chip extends AbstractButton {
		private final Runnable action;
		private BooleanSupplier selected = () -> false;
		private Supplier<ItemStack> icon;
		private Supplier<String> label;
		private int accent = ACCENT;
		private boolean iconOnly;
		private boolean filled;

		public Chip(int x, int y, int w, int h, String label, Runnable action) {
			super(x, y, w, h, Component.literal(label));
			this.action = action;
		}

		public Chip selected(BooleanSupplier selected) {
			this.selected = selected;
			return this;
		}

		public Chip accent(int accent) {
			this.accent = accent;
			return this;
		}

		/** A solid accent-coloured face: the primary action of a screen. */
		public Chip primary() {
			this.filled = true;
			return this;
		}

		public Chip icon(Supplier<ItemStack> icon, boolean iconOnly) {
			this.icon = icon;
			this.iconOnly = iconOnly;
			return this;
		}

		public Chip label(Supplier<String> label) {
			this.label = label;
			return this;
		}

		public Chip tip(String text) {
			this.setTooltip(QcUi.tip(text));
			return this;
		}

		@Override
		public void onPress() {
			this.action.run();
		}

		@Override
		protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
			int x = this.getX();
			int y = this.getY();
			int w = this.getWidth();
			int h = this.getHeight();
			boolean on = this.selected.getAsBoolean();
			boolean hover = this.active && this.isHoveredOrFocused();
			int face;
			if (!this.active) {
				face = CHIP_DISABLED;
			} else if (this.filled) {
				face = hover ? brighten(this.accent) : darken(this.accent);
			} else if (on) {
				face = blend(CHIP, this.accent, hover ? 0.42F : 0.30F);
			} else {
				face = hover ? CHIP_HOVER : CHIP;
			}
			g.fill(x, y, x + w, y + h, face);
			g.renderOutline(x, y, w, h, on || (hover && !this.filled) ? this.accent : CHIP_BORDER);
			if (on) {
				g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, this.accent);
			}
			Font font = net.minecraft.client.Minecraft.getInstance().font;
			int textX = x + 4;
			if (this.icon != null) {
				ItemStack stack = this.icon.get();
				if (!stack.isEmpty()) {
					int iconX = this.iconOnly ? x + (w - 16) / 2 : x + 2;
					g.renderItem(stack, iconX, y + (h - 16) / 2);
					textX = x + 20;
				}
			}
			if (this.iconOnly) {
				return;
			}
			String text;
			if (this.label != null) {
				text = this.label.get();
				this.setMessage(Component.literal(text));
			} else {
				text = this.getMessage().getString();
			}
			int color = !this.active ? DIM : this.filled ? 0xFFFFFFFF : on ? TEXT : hover ? TEXT : MUTED;
			int available = x + w - 3 - textX;
			text = fit(font, text, available);
			int textWidth = font.width(text);
			int drawX = this.icon == null ? x + (w - textWidth) / 2 : textX;
			g.drawString(font, text, drawX, y + (h - 8) / 2, color, this.filled);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}
	}

	/**
	 * An integer field without typing: {@code ‹ value ›}. The arrows step by one (eight with Shift),
	 * the mouse wheel steps while hovered, and the value is written through at once.
	 */
	public static class Stepper extends AbstractWidget {
		private static final int ARROW = 11;
		private final IntSupplier getter;
		private final IntConsumer setter;
		private final int min;
		private final int max;

		public Stepper(int x, int y, int w, int h, String name, int min, int max, IntSupplier getter, IntConsumer setter) {
			super(x, y, w, h, Component.literal(name));
			this.min = min;
			this.max = max;
			this.getter = getter;
			this.setter = setter;
		}

		public Stepper tip(String text) {
			this.setTooltip(QcUi.tip(text + "\nclick the arrows or scroll; Shift steps by 8"));
			return this;
		}

		private void step(int direction) {
			int amount = Screen.hasShiftDown() ? 8 : 1;
			int value = Math.max(this.min, Math.min(this.max, this.getter.getAsInt() + direction * amount));
			this.setter.accept(value);
		}

		@Override
		public void onClick(double mouseX, double mouseY) {
			if (mouseX < this.getX() + ARROW) {
				step(-1);
			} else if (mouseX >= this.getX() + this.getWidth() - ARROW) {
				step(1);
			}
		}

		@Override
		public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
			if (!this.active || !this.visible || !this.isMouseOver(mouseX, mouseY) || delta == 0) {
				return false;
			}
			step(delta > 0 ? 1 : -1);
			return true;
		}

		@Override
		public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
			if (!this.isFocused()) {
				return false;
			}
			if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN) {
				step(-1);
				return true;
			}
			if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_UP) {
				step(1);
				return true;
			}
			return false;
		}

		@Override
		protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
			int x = this.getX();
			int y = this.getY();
			int w = this.getWidth();
			int h = this.getHeight();
			boolean hover = this.isHoveredOrFocused();
			g.fill(x, y, x + w, y + h, 0xFF0C0F13);
			g.renderOutline(x, y, w, h, hover ? ACCENT : CHIP_BORDER);
			boolean overLeft = this.isHovered() && mouseX < x + ARROW;
			boolean overRight = this.isHovered() && mouseX >= x + w - ARROW;
			g.fill(x + 1, y + 1, x + ARROW, y + h - 1, overLeft ? CHIP_HOVER : CHIP);
			g.fill(x + w - ARROW, y + 1, x + w - 1, y + h - 1, overRight ? CHIP_HOVER : CHIP);
			Font font = net.minecraft.client.Minecraft.getInstance().font;
			int textY = y + (h - 8) / 2;
			int value = this.getter.getAsInt();
			g.drawString(font, "‹", x + 4, textY, value > this.min ? TEXT : DIM, false);
			g.drawString(font, "›", x + w - ARROW + 4, textY, value < this.max ? TEXT : DIM, false);
			String text = Integer.toString(value);
			g.drawString(font, text, x + (w - font.width(text)) / 2, textY, TEXT, false);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(net.minecraft.client.gui.narration.NarratedElementType.TITLE,
					Component.literal(this.getMessage().getString() + " " + this.getter.getAsInt()));
		}
	}

	static int blend(int a, int b, float t) {
		int ar = a >> 16 & 0xFF;
		int ag = a >> 8 & 0xFF;
		int ab = a & 0xFF;
		int br = b >> 16 & 0xFF;
		int bg = b >> 8 & 0xFF;
		int bb = b & 0xFF;
		int r = (int) (ar + (br - ar) * t);
		int gr = (int) (ag + (bg - ag) * t);
		int bl = (int) (ab + (bb - ab) * t);
		return 0xFF000000 | r << 16 | gr << 8 | bl;
	}

	static int darken(int color) {
		return blend(color, 0xFF000000, 0.25F);
	}

	static int brighten(int color) {
		return blend(color, 0xFFFFFFFF, 0.15F);
	}

	/** {@code color} with its alpha replaced by {@code alpha} (0..1). */
	public static int withAlpha(int color, float alpha) {
		int a = Math.max(0, Math.min(255, (int) (alpha * 255)));
		return a << 24 | color & 0xFFFFFF;
	}
}
