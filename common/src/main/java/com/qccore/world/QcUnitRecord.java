package com.qccore.world;

import com.qccore.core.QcUnit;
import com.qccore.core.nbt.LayersCodec;
import com.qccore.core.plan.PartDesign;
import com.qccore.core.qc.BlockChoice;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * One placed QC Unit as the world index remembers it: the origin corner of its 9x9x9 cell, the
 * wall/gate flags, its kind and its door sides.
 *
 * <p>Bit layout (identical to the layer wire format): <b>bit0 = NORTH, bit1 = EAST, bit2 = SOUTH,
 * bit3 = WEST</b>. {@code kind} is {@link #BUILDING} for every unit the mod applied and {@link #ROAD}
 * for road cells, recorded by a plan's apply or found by {@code /qc scan}; {@code doors} (same bits) is filled in by the scan and,
 * for the qckit buildings it generates, by an apply, so a later plan knows where an existing building opens onto
 * the street (and keeps the cell in front free). Both are left out of the NBT when
 * zero, so records written before them read back unchanged. {@code part} is the
 * {@link com.qccore.core.plan.Join#signature design signature} of the qckit building an apply built
 * the cell as (0 for scanned, legacy and road cells), so a later part of the same building joins it.
 * {@code road} is the road style (its blocks, role by role) an apply laid a road cell with, so a later
 * road that meets the cell rebuilds it in its own style and only changes how it connects; {@code null}
 * for building cells and for road cells scanned or applied before road styles were recorded.
 * {@code design} is the design itself behind {@code part} (template, options, style name and blocks; T41),
 * {@code doorSet} the cell's door overrides ({@link com.qccore.core.plan.QcPlan#doors()} bits) and
 * {@code room} its room kind ({@code floorless}, {@code hollow}, {@code hollow_roof} or {@code null}), so a
 * later plan can copy the building or take it back into the plan and rebuild it as it was; all three are
 * {@code null}/0 for cells applied before 2026-12-02, scanned cells and roads.
 */
public record QcUnitRecord(BlockPos origin, int walls, int gates, int kind, int doors, int part, BlockChoice road,
        PartDesign design, int doorSet, String room) {

    public static final int BUILDING = 0;
    public static final int ROAD = 1;

    public QcUnitRecord(BlockPos origin, int walls, int gates) {
        this(origin, walls, gates, BUILDING, 0);
    }

    public QcUnitRecord(BlockPos origin, int walls, int gates, int kind, int doors) {
        this(origin, walls, gates, kind, doors, 0);
    }

    public QcUnitRecord(BlockPos origin, int walls, int gates, int kind, int doors, int part) {
        this(origin, walls, gates, kind, doors, part, null);
    }

    public QcUnitRecord(BlockPos origin, int walls, int gates, int kind, int doors, int part, BlockChoice road) {
        this(origin, walls, gates, kind, doors, part, road, null, 0, null);
    }

    /** A road cell an apply laid with the road style {@code style} (copied; {@code null} = not known). */
    public static QcUnitRecord road(BlockPos origin, BlockChoice style) {
        return new QcUnitRecord(origin, 0, 0, ROAD, 0, 0, style == null ? null : style.copy());
    }

    public boolean isBuilding() {
        return kind == BUILDING;
    }

    public QcUnit toUnit() {
        QcUnit unit = new QcUnit();
        LayersCodec.apply(unit, walls, gates);
        return unit;
    }

    public static QcUnitRecord of(BlockPos origin, QcUnit unit) {
        return of(origin, unit, 0);
    }

    /** An applied building cell, built as part of the building whose design signature is {@code part}. */
    public static QcUnitRecord of(BlockPos origin, QcUnit unit, int part) {
        return of(origin, unit, part, 0);
    }

    /** As {@link #of(BlockPos, QcUnit, int)}, with the door sides the generator gave the cell. */
    public static QcUnitRecord of(BlockPos origin, QcUnit unit, int part, int doors) {
        return new QcUnitRecord(origin, LayersCodec.bits(unit, false), LayersCodec.bits(unit, true), BUILDING, doors & 0xF, part);
    }

    /**
     * As {@link #of(BlockPos, QcUnit, int, int)}, with the building's design and the cell's own door
     * overrides and room kind (T41/T42), so the building can be copied or rebuilt from its records.
     */
    public static QcUnitRecord of(BlockPos origin, QcUnit unit, int part, int doors, PartDesign design, int doorSet, String room) {
        return new QcUnitRecord(origin, LayersCodec.bits(unit, false), LayersCodec.bits(unit, true), BUILDING, doors & 0xF,
                part, null, design, doorSet & 0xFF, room);
    }

    public CompoundTag toNbt() {
        CompoundTag tag = new CompoundTag();
        tag.putIntArray("pos", new int[]{origin.getX(), origin.getY(), origin.getZ()});
        tag.putByte("w", (byte) walls);
        tag.putByte("g", (byte) gates);
        if (kind != BUILDING) tag.putByte("k", (byte) kind);
        if (doors != 0) tag.putByte("d", (byte) doors);
        if (part != 0) tag.putInt("p", part);
        if (road != null) tag.put("r", road.toNbt());
        if (design != null) tag.put("b", design.toNbt());
        if (doorSet != 0) tag.putByte("o", (byte) doorSet);
        if (room != null) tag.putString("m", room);
        return tag;
    }

    /** Reads a record back; a malformed position falls back to the origin instead of failing. */
    public static QcUnitRecord fromNbt(CompoundTag tag) {
        int[] pos = tag.getIntArray("pos");
        BlockPos origin = pos.length == 3 ? new BlockPos(pos[0], pos[1], pos[2]) : BlockPos.ZERO;
        BlockChoice road = tag.contains("r", Tag.TAG_COMPOUND) ? BlockChoice.fromNbt(tag.getCompound("r")) : null;
        PartDesign design = tag.contains("b", Tag.TAG_COMPOUND) ? PartDesign.fromNbt(tag.getCompound("b")) : null;
        String room = tag.contains("m", Tag.TAG_STRING) ? tag.getString("m") : null;
        return new QcUnitRecord(origin, tag.getByte("w"), tag.getByte("g"), tag.getByte("k"), tag.getByte("d"), tag.getInt("p"), road,
                design, tag.getByte("o") & 0xFF, room);
    }

    /**
     * Many records in one tag for the client push. A street repeats one road style in every cell, so
     * each distinct style is written once under {@code styles} and a record names it by index
     * ({@code ri}), which keeps the packet small. Building designs the same way: a building repeats its
     * design in every cell, so each is written once under {@code designs} and named by {@code bi}.
     */
    public static CompoundTag writeAll(List<QcUnitRecord> records) {
        Map<BlockChoice, Integer> table = new LinkedHashMap<>();
        Map<PartDesign, Integer> designTable = new LinkedHashMap<>();
        ListTag units = new ListTag();
        for (QcUnitRecord record : records) {
            CompoundTag tag = record.toNbt();
            if (record.road != null) {
                tag.remove("r");
                tag.putInt("ri", table.computeIfAbsent(record.road, style -> table.size()));
            }
            if (record.design != null) {
                tag.remove("b");
                tag.putInt("bi", designTable.computeIfAbsent(record.design, design -> designTable.size()));
            }
            units.add(tag);
        }
        ListTag styles = new ListTag();
        table.keySet().forEach(style -> styles.add(style.toNbt()));
        ListTag designs = new ListTag();
        designTable.keySet().forEach(design -> designs.add(design.toNbt()));
        CompoundTag out = new CompoundTag();
        out.put("units", units);
        out.put("styles", styles);
        if (!designs.isEmpty()) {
            out.put("designs", designs);
        }
        return out;
    }

    /** Reads what {@link #writeAll} wrote. */
    public static List<QcUnitRecord> readAll(CompoundTag tag) {
        ListTag styles = tag.getList("styles", Tag.TAG_COMPOUND);
        ListTag designs = tag.getList("designs", Tag.TAG_COMPOUND);
        ListTag units = tag.getList("units", Tag.TAG_COMPOUND);
        List<QcUnitRecord> out = new ArrayList<>();
        for (int i = 0; i < units.size(); i++) {
            CompoundTag unit = units.getCompound(i);
            if (unit.contains("ri") && unit.getInt("ri") < styles.size()) {
                unit = unit.copy();
                unit.put("r", styles.getCompound(unit.getInt("ri")));
            }
            if (unit.contains("bi") && unit.getInt("bi") < designs.size()) {
                unit = unit.copy();
                unit.put("b", designs.getCompound(unit.getInt("bi")));
            }
            out.add(fromNbt(unit));
        }
        return out;
    }
}
