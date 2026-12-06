package com.qccore.client;

import com.qccore.client.QcUi.Chip;
import com.qccore.core.UnitSide;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.RoadStair;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The tweak tool's screen for one planned road cell (T43, review #83 pick 3): whether a stair may go here
 * (auto or never), which side of the 7 lanes its flight takes (lanes 5-7 or 1-3), and which kind (the
 * straight stair cell or the switchback under a stacked street). Saved per cell in the plan
 * ({@code QcPlan.roadStairs}) and read by {@code RoadStairs}. Every change is one undoable plan edit.
 */
public class QcRoadTweakScreen extends Screen {
	private static final int WIDTH = 260;
	private static final int ROW = 16;
	private static final int CHIP_H = 13;
	private static final int LABEL_W = 62;

	private final Cell cell;
	private int left;
	private int top;

	public QcRoadTweakScreen(Cell cell) {
		super(Component.literal("Tweak road"));
		this.cell = cell;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		this.left = this.width / 2 - WIDTH / 2;
		int content = QcUi.HEADER_HEIGHT + 4 + 3 * ROW + 2 * ROW;
		this.top = 18 + Math.max(0, (this.height - 18 - 24 - content) / 2);
		int y = this.top + QcUi.HEADER_HEIGHT + 4;
		int chipW = (WIDTH - LABEL_W - 8 - 4) / 3;
		int x = this.left + LABEL_W;

		String[] here = {"auto", "never"};
		for (int i = 0; i < here.length; i++) {
			boolean never = i == 1;
			this.addRenderableWidget(new Chip(x + i * (chipW + 2), y, chipW, CHIP_H, here[i], () -> set(never, side(), kind()))
					.selected(() -> RoadStair.never(value()) == never).accent(QcUi.color(QcTool.ROAD))
					.tip(never ? "Keep this cell level: no stair here (the two streets may still meet by a stair in another cell)"
							: "A stair goes here when the streets call for one"));
		}
		y += ROW;
		String[] sides = {"auto", "lanes 5-7", "lanes 1-3"};
		for (int i = 0; i < sides.length; i++) {
			int side = i;
			this.addRenderableWidget(new Chip(x + i * (chipW + 2), y, chipW, CHIP_H, sides[i], () -> set(false, side, kind()))
					.selected(() -> !RoadStair.never(value()) && RoadStair.side(value()) == side).accent(QcUi.color(QcTool.ROAD))
					.tip(side == 0 ? "Whichever side is free of side streets and doors (lanes 5-7 first)"
							: side == RoadStair.SIDE_HIGH ? "The flight takes lanes 5-7, right of the climb; lanes 1-4 stay level"
							: "The flight takes lanes 1-3, left of the climb; lanes 4-7 stay level"));
		}
		y += ROW;
		String[] kinds = {"auto", "straight", "switchback"};
		for (int i = 0; i < kinds.length; i++) {
			int kind = i;
			this.addRenderableWidget(new Chip(x + i * (chipW + 2), y, chipW, CHIP_H, kinds[i], () -> set(false, side(), kind))
					.selected(() -> !RoadStair.never(value()) && RoadStair.kind(value()) == kind).accent(QcUi.color(QcTool.ROAD))
					.tip(kind == 0 ? "The stair the streets call for here"
							: kind == RoadStair.STRAIGHT ? "Only a straight stair cell (to a street one layer up and one cell ahead)"
							: "Only a switchback (to a street stacked right over this cell)"));
		}

		this.addRenderableWidget(new Chip(this.width / 2 - 35, this.height - 20, 70, 17, "Done", this::onClose)
				.tip("Close (Esc)"));
	}

	private int value() {
		return QcClientState.plan.roadStair(this.cell);
	}

	private int side() {
		return RoadStair.side(value());
	}

	private int kind() {
		return RoadStair.kind(value());
	}

	private void set(boolean never, int side, int kind) {
		int next = never ? RoadStair.of(true, 0, 0) : RoadStair.of(false, side, kind);
		QcInteraction.editFromScreen(() -> QcClientState.plan.setRoadStair(this.cell, next));
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		return QcInteraction.undoKeys(keyCode) || super.keyPressed(keyCode, scanCode, modifiers);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		this.renderBackground(g);
		QcUi.titleBar(g, this.font, this, "each change is one undo step · Ctrl+Z/Y");
		if (!QcClientState.plan.roads().containsKey(this.cell)) {
			// erased behind the screen (an undo): nothing left to tweak
			this.onClose();
			return;
		}
		String style = QcClientState.plan.roads().get(this.cell);
		QcUi.panel(g, this.font, this.left, this.top, WIDTH, QcUi.HEADER_HEIGHT + 4 + 3 * ROW + 2 * ROW,
				this.font.plainSubstrByWidth("road " + this.cell.x() + ", " + this.cell.layer() + ", " + this.cell.z()
						+ " · " + style + " · stair", WIDTH - 12), QcUi.color(QcTool.ROAD));
		int y = this.top + QcUi.HEADER_HEIGHT + 4;
		g.drawString(this.font, "stair here", this.left + 6, y + 3, QcUi.TEXT, false);
		g.drawString(this.font, "side", this.left + 6, y + ROW + 3, QcUi.TEXT, false);
		g.drawString(this.font, "kind", this.left + 6, y + 2 * ROW + 3, QcUi.TEXT, false);
		UnitSide climb = QcBlockPreview.stairs().get(this.cell);
		String now = climb != null ? "now: a stair climbing " + climb.name().toLowerCase(java.util.Locale.ROOT)
				: "now: level (no street one layer up meets it here)";
		g.drawString(this.font, this.font.plainSubstrByWidth(now, WIDTH - 12), this.left + 6, y + 3 * ROW + 4,
				climb != null ? QcUi.OK : QcUi.MUTED, false);
		g.drawString(this.font, this.font.plainSubstrByWidth("a stair cell climbs to a street one layer up ahead; "
				+ "a switchback to one right over it", WIDTH - 12), this.left + 6, y + 4 * ROW + 2, QcUi.DIM, false);
		super.render(g, mouseX, mouseY, delta);
	}
}
