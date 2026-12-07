package com.qccore.client;

import com.qccore.core.QcStructure;
import com.qccore.core.plan.Cell;
import com.qccore.core.plan.ComponentMask;
import com.qccore.core.plan.QcPlan;
import com.qccore.core.palette.BlockPalette;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Load layout… step changes the plan and the palette; undo and redo must hand back both. */
class QcHistoryPaletteTest {

    private static final Cell A = new Cell(0, 1, 0);

    /** A configured palette without the registry (the defaults look blocks up, which JUnit can't). */
    private static BlockPalette configured() {
        BlockPalette palette = new BlockPalette();
        palette.frameworkBlock().setId("minecraft:deepslate_tiles");
        palette.gate().restore("gate.nbt", new QcStructure(7, 7, 3, List.of()));
        return palette;
    }

    @Test
    void aPaletteStepGivesBackThePaletteOnUndoAndRedo() {
        QcHistory history = new QcHistory();
        BlockPalette palette = configured();
        BlockPalette.Snapshot before = palette.snapshot();
        String defaultFrame = palette.frameworkBlock().getRawId();

        // what loadLayout does: the import adopts the file's blocks, then one step records both
        QcPlan plan = new QcPlan();
        palette.frameworkBlock().setId("minecraft:stone_bricks");
        palette.gate().restore("[Not Configured]", null);
        history.push(plan, before, palette.snapshot());
        plan.addUnit(A, ComponentMask.ALL);

        plan = history.undo(plan);
        assertFalse(plan.hasUnit(A));
        palette.restore(history.paletteToRestore());
        assertEquals(defaultFrame, palette.frameworkBlock().getRawId());
        assertFalse(palette.gate().isEmpty());
        assertEquals(before, palette.snapshot());

        plan = history.redo(plan);
        assertTrue(plan.hasUnit(A));
        palette.restore(history.paletteToRestore());
        assertEquals("minecraft:stone_bricks", palette.frameworkBlock().getRawId());
        assertTrue(palette.gate().isEmpty());
    }

    @Test
    void aPlanOnlyStepLeavesThePaletteAlone() {
        QcHistory history = new QcHistory();
        QcPlan plan = new QcPlan();
        history.push(plan);
        plan.addUnit(A, ComponentMask.ALL);
        plan = history.undo(plan);
        assertNull(history.paletteToRestore());
        history.redo(plan);
        assertNull(history.paletteToRestore());
    }

    @Test
    void nothingToUndoClearsTheLastPalette() {
        QcHistory history = new QcHistory();
        BlockPalette palette = configured();
        QcPlan plan = new QcPlan();
        history.push(plan, palette.snapshot(), palette.snapshot());
        plan = history.undo(plan);
        assertTrue(history.paletteToRestore() != null);
        assertNull(history.undo(plan));
        assertNull(history.paletteToRestore());
    }
}
