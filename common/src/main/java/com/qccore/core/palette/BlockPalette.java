package com.qccore.core.palette;

import com.qccore.core.QcStructure;

/**
 * The nine components a QC Unit is assembled from, in one place.
 *
 * <p>One palette instance belongs to one session or one server build request; it is deliberately
 * not a singleton, so a build never inherits block configuration from an unrelated editor session.
 */
public final class BlockPalette {

    private final FrameworkBlock frameworkBlock = new FrameworkBlock();
    private final RowBlock rowBlock = new RowBlock();
    private final ColumnBlock columnBlock = new ColumnBlock();
    private final WallBlock wallBlock = new WallBlock();
    private final FloorBlock floorBlock = new FloorBlock();

    private final InnerWall innerWall = new InnerWall();
    private final Gate gate = new Gate();
    private final OuterWall outerWall = new OuterWall();
    private final InnerColumn innerColumn = new InnerColumn();

    public BlockPalette() {
    }

    public FrameworkBlock frameworkBlock() {
        return frameworkBlock;
    }

    public RowBlock rowBlock() {
        return rowBlock;
    }

    public ColumnBlock columnBlock() {
        return columnBlock;
    }

    public WallBlock wallBlock() {
        return wallBlock;
    }

    public FloorBlock floorBlock() {
        return floorBlock;
    }

    public InnerWall innerWall() {
        return innerWall;
    }

    public Gate gate() {
        return gate;
    }

    public OuterWall outerWall() {
        return outerWall;
    }

    public InnerColumn innerColumn() {
        return innerColumn;
    }

    /** The palette's nine components as they are now, to put back later with {@link #restore(Snapshot)}. */
    public Snapshot snapshot() {
        return new Snapshot(frameworkBlock.getRawId(), rowBlock.getRawId(), columnBlock.getRawId(),
                wallBlock.getRawId(), floorBlock.getRawId(), Structure.of(innerWall), Structure.of(gate),
                Structure.of(outerWall), Structure.of(innerColumn));
    }

    /** Puts every component back as {@code snapshot} recorded it. */
    public void restore(Snapshot snapshot) {
        frameworkBlock.setId(snapshot.framework());
        rowBlock.setId(snapshot.row());
        columnBlock.setId(snapshot.column());
        wallBlock.setId(snapshot.wall());
        floorBlock.setId(snapshot.floor());
        snapshot.innerWall().into(innerWall);
        snapshot.gate().into(gate);
        snapshot.outerWall().into(outerWall);
        snapshot.innerColumn().into(innerColumn);
    }

    /** The five block ids and four structures of a palette at one moment (structures are immutable records). */
    public record Snapshot(String framework, String row, String column, String wall, String floor,
                           Structure innerWall, Structure gate, Structure outerWall, Structure innerColumn) {
    }

    /** One structure component's file path and structure, or its empty state. */
    public record Structure(String path, QcStructure structure) {
        static Structure of(QcComponent component) {
            return new Structure(component.getPath(), component.getStructure());
        }

        void into(QcComponent component) {
            component.restore(path, structure);
        }
    }

    /** Whether the palette can export at all: without a framework id nothing can be built. */
    public boolean isConfigured() {
        return frameworkBlock.isConfigured();
    }

    /** Applies the built-in defaults: balanced between deepslate and spruce. */
    public void applyDefaultConfig() {
        frameworkBlock.applyDefaultConfig();
        rowBlock.applyDefaultConfig();
        columnBlock.applyDefaultConfig();
        floorBlock.applyDefaultConfig();
        wallBlock.applyDefaultConfig();

        innerWall.applyDefaultConfig();
        gate.applyDefaultConfig();
        outerWall.applyDefaultConfig();
        innerColumn.applyDefaultConfig();
    }
}
