package com.qccore.client;

import com.qccore.core.palette.BlockPalette;
import com.qccore.core.plan.QcPlan;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Undo/redo of plan edits: whole-plan snapshots, at most {@link #LIMIT} deep. Every edit pushes the
 * plan as it was before; undo swaps the current plan with the newest snapshot.
 *
 * <p>A step that also changed the block palette (Load layout… adopts the imported file's blocks)
 * carries the palette before and after it, and {@link #paletteToRestore()} hands the right one to
 * the caller after an undo or redo of that step. Other steps leave the palette alone, so undoing
 * them never takes back block ids typed in the lattice screen meanwhile.
 */
public final class QcHistory {
	private static final int LIMIT = 100;

	private final Deque<Step> undo = new ArrayDeque<>();
	private final Deque<Step> redo = new ArrayDeque<>();
	private int revision;
	private BlockPalette.Snapshot paletteToRestore;

	/** Records {@code before} as an undo step and drops the redo branch. */
	public void push(QcPlan before) {
		push(before, null, null);
	}

	/**
	 * Records {@code before} as an undo step that also changed the palette from {@code paletteBefore}
	 * to {@code paletteAfter} (both {@code null} for a plan-only step), and drops the redo branch.
	 */
	public void push(QcPlan before, BlockPalette.Snapshot paletteBefore, BlockPalette.Snapshot paletteAfter) {
		this.undo.push(new Step(before.copy(), paletteBefore == null ? null : new PaletteChange(paletteBefore, paletteAfter)));
		while (this.undo.size() > LIMIT) {
			this.undo.removeLast();
		}
		this.redo.clear();
		this.revision++;
	}

	/** The plan before the last edit, or {@code null}; {@code current} becomes redoable. */
	public QcPlan undo(QcPlan current) {
		this.paletteToRestore = null;
		if (this.undo.isEmpty()) {
			return null;
		}
		Step step = this.undo.pop();
		this.redo.push(new Step(current.copy(), step.palette()));
		this.revision++;
		this.paletteToRestore = step.palette() == null ? null : step.palette().before();
		return step.plan();
	}

	/** The plan the last undo left, or {@code null}; {@code current} becomes undoable again. */
	public QcPlan redo(QcPlan current) {
		this.paletteToRestore = null;
		if (this.redo.isEmpty()) {
			return null;
		}
		Step step = this.redo.pop();
		this.undo.push(new Step(current.copy(), step.palette()));
		this.revision++;
		this.paletteToRestore = step.palette() == null ? null : step.palette().after();
		return step.plan();
	}

	/**
	 * The palette the last {@link #undo} or {@link #redo} has to put back, or {@code null} when that
	 * step left the palette alone (or there was nothing to undo or redo).
	 */
	public BlockPalette.Snapshot paletteToRestore() {
		return this.paletteToRestore;
	}

	public int undoDepth() {
		return this.undo.size();
	}

	public int redoDepth() {
		return this.redo.size();
	}

	public void clear() {
		this.undo.clear();
		this.redo.clear();
		this.paletteToRestore = null;
		this.revision++;
	}

	/**
	 * Moves on every push, undo, redo and clear, so it tells whether the plan was edited since a
	 * moment (every plan edit goes through this history).
	 */
	public int revision() {
		return this.revision;
	}

	private record PaletteChange(BlockPalette.Snapshot before, BlockPalette.Snapshot after) {
	}

	private record Step(QcPlan plan, PaletteChange palette) {
	}
}
