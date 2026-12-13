package com.qccore.core.plan;

import com.qccore.core.QcUnit;
import com.qccore.core.UnitLayers;
import com.qccore.core.UnitPos;
import com.qccore.core.UnitSide;
import com.qccore.core.qc.BlockChoice;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A plan: the modifications a player queues up before deciding to apply them to the world or to
 * export them as a structure {@code .nbt}.
 *
 * <ul>
 *   <li>{@link #units()}: the QC units to build, with their partition flags (the layer model): on a
 *       shared side, wall = a party wall, wall + gate = a gate, gate alone = open; no flag leaves the
 *       side to the building's design;</li>
 *   <li>{@link #unitBuildings()} and {@link #buildings()}: which building every unit belongs to, and
 *       each building's template, style name and design overrides (qckit's {@code Plan.building});</li>
 *   <li>{@link #styles()}: the blocks chosen per style, role by role ({@link BlockChoice}), shared by
 *       buildings and roads; a template keeps the style names but strips the blocks;</li>
 *   <li>{@link #doors()}: per unit side, a door forced there ({@code here}) or kept out ({@code never});
 *       absent = the design places the doors;</li>
 *   <li>{@link #rooms()}: bigger rooms (qckit T60/T61), per unit: {@code floorless} (no floor of its own,
 *       one room with the unit below, framework kept), {@code hollow} (no unit at all: no post or beam
 *       in the middle of a big room, its ring of units round it) or {@code hollow_roof} (a hollow that,
 *       with nothing over it, opens straight up into the roof); absent = an ordinary unit;</li>
 *   <li>{@link #masks()}: legacy only - per unit of a {@code qcsimple} building, which of QCSimple's
 *       nine components it builds (absent = all);</li>
 *   <li>{@link #clears()}: unit cells whose terrain is cleared to air (local y 1..8, plus
 *       {@link #clearMargin} blocks outside every exposed side and above), optionally levelled by
 *       filling the air of the floor plane with {@link #ground};</li>
 *   <li>{@link #roads()}: QC road cells (qckit's 7-wide road), by layer, each naming a road style
 *       from {@link #styles()}.</li>
 * </ul>
 *
 * <p>Registry-free, so it is covered by plain JUnit; {@link PlanCompiler} turns it into blocks.
 */
public final class QcPlan {

    public static final int MAX_CLEAR_MARGIN = 4;

    private UnitLayers units = new UnitLayers();
    private final Map<Cell, Integer> masks = new LinkedHashMap<>();
    /** Door overrides per unit: bit {@code side} = a door here, bit {@code side + 4} = never a door here. */
    private final Map<Cell, Integer> doors = new LinkedHashMap<>();
    /** Bigger rooms per unit: {@link #FLOORLESS}, {@link #HOLLOW} or {@link #HOLLOW_ROOF}. */
    private final Map<Cell, String> rooms = new LinkedHashMap<>();
    /** Road cell -> its stair setting ({@link RoadStair}); a cell without one is automatic. */
    private final Map<Cell, Integer> roadStairs = new LinkedHashMap<>();
    private final Set<Cell> clears = new LinkedHashSet<>();
    private final Map<Cell, String> roads = new LinkedHashMap<>();
    private final Map<Cell, String> unitBuildings = new LinkedHashMap<>();
    private final Map<String, BuildingSpec> buildings = new LinkedHashMap<>();
    private final Map<String, BlockChoice> styles = new LinkedHashMap<>();
    /** Extra blocks cleared outside the exposed sides and above every cleared cell, 0..4. */
    public int clearMargin = 2;
    /** The decor style (kind decor) the roads are dressed with; blank = no decor. */
    public String decorStyle = "";
    /** How much decor, 0..100 (qckit's density 0..1). */
    public int decorDensity = 60;
    /** The decor seed: the same plan and seed dress the same streets (and, with {@link #tintRegions}, tint the same buildings). */
    public int decorSeed;
    /**
     * Colour by region (T71): about a third of the buildings are built in a near colour of their main
     * fill ({@link com.qccore.core.qc.Tint}); the styles keep the player's blocks. Off by default.
     */
    public boolean tintRegions;
    /** Block id filled into the air of a cleared cell's floor plane; blank = no levelling. */
    public String ground = "";

    public UnitLayers units() {
        return units;
    }

    public void setUnits(UnitLayers units) {
        this.units = units;
        masks.keySet().removeIf(cell -> !hasUnit(cell));
        doors.keySet().removeIf(cell -> !hasUnit(cell));
        rooms.keySet().removeIf(cell -> !hasUnit(cell));
        unitBuildings.keySet().removeIf(cell -> !hasUnit(cell));
    }

    public Map<Cell, Integer> masks() {
        return masks;
    }

    public static final String DOOR_HERE = "here";
    public static final String DOOR_NEVER = "never";

    /** Unit cell -> door override bits (see {@link #door}); the codec's view, use {@link #setDoor} to edit. */
    public Map<Cell, Integer> doors() {
        return doors;
    }

    /** The door override of one side of a unit: {@code "here"}, {@code "never"}, or {@code null} (the design decides). */
    public String door(Cell cell, UnitSide side) {
        int bits = doors.getOrDefault(cell, 0);
        return (bits & 1 << side.ordinal()) != 0 ? DOOR_HERE
                : (bits & 1 << side.ordinal() + 4) != 0 ? DOOR_NEVER : null;
    }

    /**
     * Sets the door override of one side of a planned unit ({@code "here"}, {@code "never"}, or
     * {@code null} for the design's choice). Returns whether anything changed; a cell without a unit
     * is left alone.
     */
    public boolean setDoor(Cell cell, UnitSide side, String mode) {
        if (!hasUnit(cell)) {
            return false;
        }
        int old = doors.getOrDefault(cell, 0);
        int bits = old & ~(1 << side.ordinal() | 1 << side.ordinal() + 4);
        if (DOOR_HERE.equals(mode)) {
            bits |= 1 << side.ordinal();
        } else if (DOOR_NEVER.equals(mode)) {
            bits |= 1 << side.ordinal() + 4;
        }
        if (bits == 0) {
            doors.remove(cell);
        } else {
            doors.put(cell, bits);
        }
        return bits != old;
    }

    public static final String FLOORLESS = "floorless";
    public static final String HOLLOW = "hollow";
    public static final String HOLLOW_ROOF = "hollow_roof";
    /** The room kinds {@link #setRoom} takes, in the order the tweak screen cycles them ({@code null} first). */
    public static final List<String> ROOM_KINDS = List.of(FLOORLESS, HOLLOW, HOLLOW_ROOF);

    /** Unit cell -> its room kind; the codec's view, use {@link #setRoom} to edit. */
    public Map<Cell, String> rooms() {
        return rooms;
    }

    /** The room kind of a unit ({@link #FLOORLESS}, {@link #HOLLOW}, {@link #HOLLOW_ROOF}), or {@code null}: an ordinary unit. */
    public String room(Cell cell) {
        return rooms.get(cell);
    }

    /**
     * Sets the room kind of a planned unit ({@code null}: an ordinary unit). Returns whether anything
     * changed; a cell without a unit, or an unknown kind, is left alone.
     */
    public boolean setRoom(Cell cell, String kind) {
        if (!hasUnit(cell) || kind != null && !ROOM_KINDS.contains(kind)) {
            return false;
        }
        String old = kind == null ? rooms.remove(cell) : rooms.put(cell, kind);
        return !java.util.Objects.equals(old, kind);
    }

    /**
     * Sets the room of every planned unit in {@code cells} (the tweak tool's bulk room, review #106).
     * {@link #HOLLOW_ROOF} goes only on the cells with nothing of {@code cells} over them; the ones under
     * them become {@link #HOLLOW}, so a box makes one room open up to the roof. Returns how many changed.
     */
    public int setRooms(Set<Cell> cells, String kind) {
        int changed = 0;
        for (Cell cell : cells) {
            String own = HOLLOW_ROOF.equals(kind) && cells.contains(new Cell(cell.x(), cell.layer() + 1, cell.z())) ? HOLLOW : kind;
            if (setRoom(cell, own)) {
                changed++;
            }
        }
        return changed;
    }

    /** Road cell -> {@link RoadStair} setting; the codec's view, use {@link #setRoadStair} to edit. */
    public Map<Cell, Integer> roadStairs() {
        return roadStairs;
    }

    /** The stair setting of a road cell ({@link RoadStair}); 0 = automatic. */
    public int roadStair(Cell cell) {
        return roads.containsKey(cell) ? roadStairs.getOrDefault(cell, 0) : 0;
    }

    /**
     * Takes the road off a cell with its stair setting, so a road laid there later starts automatic again
     * (a hidden "never" or side would otherwise come back with it). Returns the road's style, or {@code null}.
     */
    public String removeRoad(Cell cell) {
        roadStairs.remove(cell);
        return roads.remove(cell);
    }

    /** Sets a road cell's stair setting (0 = automatic). Returns whether anything changed; a cell with no road is left alone. */
    public boolean setRoadStair(Cell cell, int value) {
        if (!roads.containsKey(cell)) {
            return false;
        }
        Integer old = value == 0 ? roadStairs.remove(cell) : roadStairs.put(cell, value);
        return (old == null ? 0 : old) != value;
    }

    public Set<Cell> clears() {
        return clears;
    }

    public Map<Cell, String> roads() {
        return roads;
    }

    /** Unit cell -> the key of the building it belongs to. */
    public Map<Cell, String> unitBuildings() {
        return unitBuildings;
    }

    /** Building key -> its template, style and design overrides. */
    public Map<String, BuildingSpec> buildings() {
        return buildings;
    }

    /** Style name -> the blocks chosen for it (buildings and roads). */
    public Map<String, BlockChoice> styles() {
        return styles;
    }

    /** The building a unit belongs to, or {@code null}. */
    public String building(Cell cell) {
        return unitBuildings.get(cell);
    }

    /** The first free building key: A..Z, then AA, AB, ... */
    public String nextBuildingKey() {
        for (int i = 0; ; i++) {
            String key = keyName(i);
            if (!buildings.containsKey(key)) {
                return key;
            }
        }
    }

    private static String keyName(int i) {
        StringBuilder name = new StringBuilder();
        int n = i;
        do {
            name.insert(0, (char) ('A' + n % 26));
            n = n / 26 - 1;
        } while (n >= 0);
        return name.toString();
    }

    /** Drops buildings no unit belongs to. */
    public void pruneBuildings() {
        buildings.keySet().removeIf(key -> !unitBuildings.containsValue(key));
    }

    public boolean isEmpty() {
        return units.unitCount() == 0 && clears.isEmpty() && roads.isEmpty();
    }

    public boolean hasUnit(Cell cell) {
        return units.contains(cell.x(), cell.layer(), cell.z());
    }

    public int mask(Cell cell) {
        Integer mask = masks.get(cell);
        return mask == null ? ComponentMask.ALL : mask;
    }

    public void setMask(Cell cell, int mask) {
        if ((mask & ComponentMask.ALL) == ComponentMask.ALL) {
            masks.remove(cell);
        } else {
            masks.put(cell, mask & ComponentMask.ALL);
        }
    }

    /** Adds a unit (keeping an existing one and its flags) to a building. */
    public void addUnit(Cell cell, String building) {
        units.layer(cell.layer()).putIfAbsent(cell.pos(), new QcUnit());
        unitBuildings.put(cell, building);
    }

    /** Adds a legacy QCSimple unit with the given component mask. */
    public void addUnit(Cell cell, int mask) {
        units.layer(cell.layer()).putIfAbsent(cell.pos(), new QcUnit());
        setMask(cell, mask);
    }

    /** Removes a unit and the flags its neighbours pointed at it, like the editor's erase. */
    public void removeUnit(Cell cell) {
        Map<UnitPos, QcUnit> layer = units.peekLayer(cell.layer());
        if (layer == null) {
            return;
        }
        for (UnitSide side : UnitSide.values()) {
            QcUnit neighbour = layer.get(Flags.neighbour(cell.pos(), side));
            if (neighbour != null) {
                Flags.setWall(neighbour, Flags.opposite(side), false);
                Flags.setGate(neighbour, Flags.opposite(side), false);
            }
        }
        layer.remove(cell.pos());
        masks.remove(cell);
        doors.remove(cell);
        rooms.remove(cell);
        unitBuildings.remove(cell);
        if (layer.isEmpty()) {
            dropEmptyLayer(cell.layer());
        }
    }

    /**
     * Sets the partition on every shared side between two units of {@code cells}: {@code wall}
     * without a gate, {@code gate} (a wall with a passage), {@code open} (no wall at all, stored as
     * the gate flag alone) or {@code design} (no flag: the building's partition decides). Returns how
     * many shared sides changed.
     */
    public int partition(Set<Cell> cells, Partition partition) {
        int changed = 0;
        for (Cell cell : cells) {
            Map<UnitPos, QcUnit> layer = units.peekLayer(cell.layer());
            QcUnit unit = layer == null ? null : layer.get(cell.pos());
            if (unit == null) {
                continue;
            }
            for (UnitSide side : new UnitSide[]{UnitSide.EAST, UnitSide.SOUTH}) {
                UnitPos other = Flags.neighbour(cell.pos(), side);
                QcUnit neighbour = layer.get(other);
                if (neighbour == null || !cells.contains(Cell.of(other, cell.layer()))) {
                    continue;
                }
                boolean wall = partition == Partition.WALL || partition == Partition.GATE;
                boolean gate = partition == Partition.GATE || partition == Partition.OPEN;
                if (Flags.hasWall(unit, side) != wall || Flags.isGate(unit, side) != gate
                        || Flags.hasWall(neighbour, Flags.opposite(side)) != wall
                        || Flags.isGate(neighbour, Flags.opposite(side)) != gate) {
                    changed++;
                }
                Flags.setWall(unit, side, wall);
                Flags.setGate(unit, side, gate);
                Flags.setWall(neighbour, Flags.opposite(side), wall);
                Flags.setGate(neighbour, Flags.opposite(side), gate);
            }
        }
        return changed;
    }

    /**
     * The partition override of a shared side: {@code wall}, {@code gate}, {@code open}, or
     * {@code null} when the side follows the building's design.
     */
    public static String partyOverride(QcUnit unit, UnitSide side) {
        boolean wall = Flags.hasWall(unit, side);
        boolean gate = Flags.isGate(unit, side);
        return wall ? (gate ? "gate" : "wall") : gate ? "open" : null;
    }

    /** A deep copy (units, flags, door overrides, rooms, buildings, masks, clears, roads and styles). */
    public QcPlan copy() {
        QcPlan copy = new QcPlan();
        copy.units = units.copy();
        copy.masks.putAll(masks);
        copy.doors.putAll(doors);
        copy.rooms.putAll(rooms);
        copy.roadStairs.putAll(roadStairs);
        copy.unitBuildings.putAll(unitBuildings);
        buildings.forEach((k, v) -> copy.buildings.put(k, v.copy()));
        copy.clears.addAll(clears);
        copy.roads.putAll(roads);
        styles.forEach((k, v) -> copy.styles.put(k, v.copy()));
        copy.decorStyle = decorStyle;
        copy.decorDensity = decorDensity;
        copy.decorSeed = decorSeed;
        copy.tintRegions = tintRegions;
        copy.clearMargin = clearMargin;
        copy.ground = ground;
        return copy;
    }

    /**
     * An empty plan with this plan's settings: styles, decor, clear margin and ground. What
     * "Clear plan" and a successful apply leave behind.
     */
    public QcPlan emptied() {
        QcPlan out = new QcPlan();
        styles.forEach((k, v) -> out.styles.put(k, v.copy()));
        out.decorStyle = decorStyle;
        out.decorDensity = decorDensity;
        out.decorSeed = decorSeed;
        out.tintRegions = tintRegions;
        out.clearMargin = clearMargin;
        out.ground = ground;
        return out;
    }

    /** Every cell the plan touches (units, clears and roads). */
    public Set<Cell> cells() {
        Set<Cell> cells = new LinkedHashSet<>();
        for (int layer : units.layerKeys()) {
            for (UnitPos pos : units.peekLayer(layer).keySet()) {
                cells.add(Cell.of(pos, layer));
            }
        }
        cells.addAll(clears);
        cells.addAll(roads.keySet());
        return cells;
    }

    /**
     * The plan moved so that its minimum cell is {@code (0, 1, 0)}: the normal form of a template.
     * An empty plan comes back as a plain copy.
     */
    public QcPlan normalized() {
        Set<Cell> cells = cells();
        if (cells.isEmpty()) {
            return copy();
        }
        int minX = Integer.MAX_VALUE;
        int minLayer = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        for (Cell cell : cells) {
            minX = Math.min(minX, cell.x());
            minLayer = Math.min(minLayer, cell.layer());
            minZ = Math.min(minZ, cell.z());
        }
        return transformed(0, false, false, -minX, 1 - minLayer, -minZ);
    }

    /**
     * A transformed copy: first {@code quarterTurns} clockwise turns about the cell origin (seen from
     * above, north -> east), then the mirrors ({@code mirrorX}: x -> -x, east <-> west;
     * {@code mirrorZ}: z -> -z, north <-> south), then the offset. Wall and gate flags (and a fixed {@code roof_axis}) turn with
     * their units, so a template keeps its partitions in any orientation.
     */
    public QcPlan transformed(int quarterTurns, boolean mirrorX, boolean mirrorZ, int dx, int dLayer, int dz) {
        CellTransform transform = new CellTransform(Math.floorMod(quarterTurns, 4), mirrorX, mirrorZ, dx, dLayer, dz);
        QcPlan out = new QcPlan();
        for (int layer : units.layerKeys()) {
            for (Map.Entry<UnitPos, QcUnit> entry : units.peekLayer(layer).entrySet()) {
                Cell moved = transform.apply(Cell.of(entry.getKey(), layer));
                QcUnit unit = new QcUnit();
                for (UnitSide side : UnitSide.values()) {
                    UnitSide target = transform.apply(side);
                    Flags.setWall(unit, target, Flags.hasWall(entry.getValue(), side));
                    Flags.setGate(unit, target, Flags.isGate(entry.getValue(), side));
                }
                out.units.layer(moved.layer()).put(moved.pos(), unit);
            }
        }
        for (Map.Entry<Cell, Integer> entry : masks.entrySet()) {
            out.masks.put(transform.apply(entry.getKey()), entry.getValue());
        }
        for (Map.Entry<Cell, Integer> entry : doors.entrySet()) {
            int bits = 0;
            for (UnitSide side : UnitSide.values()) {
                int target = transform.apply(side).ordinal();
                bits |= (entry.getValue() >> side.ordinal() & 1) << target;
                bits |= (entry.getValue() >> side.ordinal() + 4 & 1) << target + 4;
            }
            out.doors.put(transform.apply(entry.getKey()), bits);
        }
        for (Map.Entry<Cell, String> entry : rooms.entrySet()) {
            out.rooms.put(transform.apply(entry.getKey()), entry.getValue());
        }
        for (Map.Entry<Cell, String> entry : unitBuildings.entrySet()) {
            out.unitBuildings.put(transform.apply(entry.getKey()), entry.getValue());
        }
        buildings.forEach((k, v) -> {
            BuildingSpec spec = v.copy();
            // a fixed ridge axis turns with the building; mirrors keep it
            if (transform.turns() % 2 == 1) {
                spec.options.computeIfPresent("roof_axis", (key, axis) -> switch (axis.trim()) {
                    case "x" -> "z";
                    case "z" -> "x";
                    default -> axis;
                });
            }
            out.buildings.put(k, spec);
        });
        for (Cell cell : clears) {
            out.clears.add(transform.apply(cell));
        }
        for (Map.Entry<Cell, String> entry : roads.entrySet()) {
            out.roads.put(transform.apply(entry.getKey()), entry.getValue());
        }
        // a stair's side is relative to its climb, so only a mirror changes it
        boolean mirror = transform.mirrorX() ^ transform.mirrorZ();
        for (Map.Entry<Cell, Integer> entry : roadStairs.entrySet()) {
            out.roadStairs.put(transform.apply(entry.getKey()), mirror ? RoadStair.mirrored(entry.getValue()) : entry.getValue());
        }
        styles.forEach((k, v) -> out.styles.put(k, v.copy()));
        out.decorStyle = decorStyle;
        out.decorDensity = decorDensity;
        out.decorSeed = decorSeed;
        out.tintRegions = tintRegions;
        out.clearMargin = clearMargin;
        out.ground = ground;
        return out;
    }

    /**
     * Merges another plan into this one: its units overwrite units and roads in the same cell (with
     * their flags, masks and building tags), its roads overwrite units and roads in the same cell,
     * its clears are added; its buildings and styles are added unless one of that name exists (so
     * blocks already chosen win over a template's empty slots). A cell is a unit or a road, never
     * both. Units placed next to existing ones keep the existing partitions.
     */
    public void merge(QcPlan other) {
        for (int layer : other.units.layerKeys()) {
            for (Map.Entry<UnitPos, QcUnit> entry : other.units.peekLayer(layer).entrySet()) {
                Cell cell = Cell.of(entry.getKey(), layer);
                units.layer(layer).put(entry.getKey(), new QcUnit(entry.getValue()));
                setMask(cell, other.mask(cell));
                Integer door = other.doors.get(cell);
                if (door == null) {
                    doors.remove(cell);
                } else {
                    doors.put(cell, door);
                }
                String room = other.rooms.get(cell);
                if (room == null) {
                    rooms.remove(cell);
                } else {
                    rooms.put(cell, room);
                }
                String building = other.unitBuildings.get(cell);
                if (building == null) {
                    unitBuildings.remove(cell);
                } else {
                    unitBuildings.put(cell, building);
                }
                removeRoad(cell);
            }
        }
        other.buildings.forEach((k, v) -> buildings.putIfAbsent(k, v.copy()));
        clears.addAll(other.clears);
        for (Map.Entry<Cell, String> entry : other.roads.entrySet()) {
            if (hasUnit(entry.getKey()) && !other.hasUnit(entry.getKey())) {
                removeUnit(entry.getKey());
            }
            roads.put(entry.getKey(), entry.getValue());
            Integer stair = other.roadStairs.get(entry.getKey());
            if (stair == null) {
                roadStairs.remove(entry.getKey());
            } else {
                roadStairs.put(entry.getKey(), stair);
            }
        }
        other.styles.forEach((k, v) -> styles.putIfAbsent(k, v.copy()));
        if ((decorStyle == null || decorStyle.isBlank()) && other.decorStyle != null && !other.decorStyle.isBlank()) {
            decorStyle = other.decorStyle;
            decorDensity = other.decorDensity;
            decorSeed = other.decorSeed;
        }
    }

    /**
     * Copies one layer into the layer above it (H): its units with their flags, masks, door
     * overrides, rooms and building tags, its roads with their stair settings and its clears,
     * merged as {@link #merge} does.
     * Returns false, changing nothing, when the layer is empty or the layer above already holds
     * exactly that copy, so a repeated copy is not a new edit.
     */
    public boolean copyLayerUp(int layer) {
        QcPlan slice = new QcPlan();
        Map<UnitPos, QcUnit> layerUnits = units.peekLayer(layer);
        if (layerUnits != null) {
            for (Map.Entry<UnitPos, QcUnit> entry : layerUnits.entrySet()) {
                Cell cell = Cell.of(entry.getKey(), layer);
                slice.units.layer(layer).put(entry.getKey(), new QcUnit(entry.getValue()));
                slice.setMask(cell, mask(cell));
                if (doors.containsKey(cell)) {
                    slice.doors.put(cell, doors.get(cell));
                }
                if (rooms.containsKey(cell)) {
                    slice.rooms.put(cell, rooms.get(cell));
                }
                if (unitBuildings.containsKey(cell)) {
                    slice.unitBuildings.put(cell, unitBuildings.get(cell));
                }
            }
        }
        roads.forEach((cell, style) -> {
            if (cell.layer() == layer) {
                slice.roads.put(cell, style);
                if (roadStairs.containsKey(cell)) {
                    slice.roadStairs.put(cell, roadStairs.get(cell));
                }
            }
        });
        for (Cell cell : clears) {
            if (cell.layer() == layer) {
                slice.clears.add(cell);
            }
        }
        if (slice.isEmpty()) {
            return false;
        }
        QcPlan up = slice.transformed(0, false, false, 0, 1, 0);
        if (holds(up)) {
            return false;
        }
        merge(up);
        return true;
    }

    /** Whether merging {@code other}'s cells (units, roads, clears; not its buildings or styles) would change nothing. */
    private boolean holds(QcPlan other) {
        for (int layer : other.units.layerKeys()) {
            for (Map.Entry<UnitPos, QcUnit> entry : other.units.peekLayer(layer).entrySet()) {
                Cell cell = Cell.of(entry.getKey(), layer);
                Map<UnitPos, QcUnit> here = units.peekLayer(layer);
                QcUnit unit = here == null ? null : here.get(entry.getKey());
                if (unit == null || roads.containsKey(cell) || mask(cell) != other.mask(cell)
                        || !Objects.equals(doors.get(cell), other.doors.get(cell))
                        || !Objects.equals(rooms.get(cell), other.rooms.get(cell))
                        || !Objects.equals(unitBuildings.get(cell), other.unitBuildings.get(cell))) {
                    return false;
                }
                for (UnitSide side : UnitSide.values()) {
                    if (Flags.hasWall(unit, side) != Flags.hasWall(entry.getValue(), side)
                            || Flags.isGate(unit, side) != Flags.isGate(entry.getValue(), side)) {
                        return false;
                    }
                }
            }
        }
        for (Map.Entry<Cell, String> entry : other.roads.entrySet()) {
            if (!entry.getValue().equals(roads.get(entry.getKey())) || hasUnit(entry.getKey())
                    || !Objects.equals(roadStairs.get(entry.getKey()), other.roadStairs.get(entry.getKey()))) {
                return false;
            }
        }
        return clears.containsAll(other.clears);
    }

    /**
     * A copy whose buildings are renamed to keys free in {@code target}, so stamping a template
     * twice makes two buildings, not one building in two places.
     */
    public QcPlan withFreshBuildings(QcPlan target) {
        QcPlan out = copy();
        out.buildings.clear();
        out.unitBuildings.clear();
        QcPlan taken = new QcPlan();
        taken.buildings.putAll(target.buildings);
        Map<String, String> renamed = new HashMap<>();
        for (Map.Entry<String, BuildingSpec> entry : buildings.entrySet()) {
            String key = taken.nextBuildingKey();
            taken.buildings.put(key, entry.getValue());
            renamed.put(entry.getKey(), key);
            out.buildings.put(key, entry.getValue().copy());
        }
        for (Map.Entry<Cell, String> entry : unitBuildings.entrySet()) {
            out.unitBuildings.put(entry.getKey(), renamed.getOrDefault(entry.getValue(), entry.getValue()));
        }
        return out;
    }

    /**
     * A copy whose styles with blocks are renamed where {@code target} already has a style of that
     * name with other blocks ({@code road_23} becomes {@code road_23_2}), its buildings, roads and decor
     * following. Plan files keep their blocks, and qckit names styles the same way in every file (every
     * one has a {@code road_23}), so a second plan file stamped into the plan would otherwise be built
     * in the first one's blocks. The target's styles are never changed; an empty style (a template's)
     * still shares the name and is filled once, in the block chooser.
     */
    public QcPlan withFreshStyles(QcPlan target) {
        Map<String, String> renamed = new HashMap<>();
        Set<String> taken = new HashSet<>(target.styles.keySet());
        taken.addAll(styles.keySet());
        for (Map.Entry<String, BlockChoice> entry : styles.entrySet()) {
            BlockChoice theirs = target.styles.get(entry.getKey());
            if (theirs == null || entry.getValue().isEmpty() || theirs.equals(entry.getValue())) {
                continue;
            }
            String fresh = null;
            for (int n = 2; fresh == null; n++) {
                String candidate = entry.getKey() + "_" + n;
                BlockChoice existing = target.styles.get(candidate);
                if (existing != null && existing.equals(entry.getValue()) && !styles.containsKey(candidate)) {
                    fresh = candidate; // stamped before: share the earlier copy
                } else if (!taken.contains(candidate)) {
                    fresh = candidate;
                }
            }
            taken.add(fresh);
            renamed.put(entry.getKey(), fresh);
        }
        if (renamed.isEmpty()) {
            return copy();
        }
        QcPlan out = copy();
        out.styles.clear();
        styles.forEach((k, v) -> out.styles.put(renamed.getOrDefault(k, k), v.copy()));
        out.buildings.values().forEach(spec -> spec.style = renamed.getOrDefault(spec.style, spec.style));
        out.roads.replaceAll((cell, style) -> renamed.getOrDefault(style, style));
        out.decorStyle = renamed.getOrDefault(decorStyle, decorStyle);
        return out;
    }

    /** A copy with every style's blocks removed: the form a template is saved in. */
    public QcPlan stripped() {
        QcPlan out = copy();
        out.styles.replaceAll((k, v) -> v.stripped());
        out.ground = "";
        return out;
    }

    /** Road cells grouped by layer, in insertion order. */
    public Map<Integer, Map<UnitPos, String>> roadLayers() {
        Map<Integer, Map<UnitPos, String>> out = new HashMap<>();
        for (Map.Entry<Cell, String> entry : roads.entrySet()) {
            out.computeIfAbsent(entry.getKey().layer(), k -> new LinkedHashMap<>())
                    .put(entry.getKey().pos(), entry.getValue());
        }
        return out;
    }

    /** One-line summary for the HUD and the tools screen. */
    public String summary() {
        return units.unitCount() + " unit(s) in " + buildings.size() + " building(s), " + roads.size() + " road cell(s), "
                + clears.size() + " cleared cell(s)";
    }

    private void dropEmptyLayer(int layer) {
        UnitLayers rebuilt = new UnitLayers();
        for (int key : units.layerKeys()) {
            Map<UnitPos, QcUnit> map = units.peekLayer(key);
            if (key != layer || !map.isEmpty()) {
                rebuilt.setLayer(key, map);
            }
        }
        units = rebuilt;
    }

    /** How {@link #partition} sets a shared side. */
    public enum Partition {
        WALL, GATE, OPEN, DESIGN
    }

    /** Rotation/mirror/offset of one cell, and of the side a flag points at. */
    record CellTransform(int turns, boolean mirrorX, boolean mirrorZ, int dx, int dLayer, int dz) {

        Cell apply(Cell cell) {
            int x = cell.x();
            int z = cell.z();
            for (int i = 0; i < turns; i++) {
                int nx = -z;
                z = x;
                x = nx;
            }
            if (mirrorX) {
                x = -x;
            }
            if (mirrorZ) {
                z = -z;
            }
            return new Cell(x + dx, cell.layer() + dLayer, z + dz);
        }

        UnitSide apply(UnitSide side) {
            UnitSide out = side;
            for (int i = 0; i < turns; i++) {
                out = switch (out) {
                    case NORTH -> UnitSide.EAST;
                    case EAST -> UnitSide.SOUTH;
                    case SOUTH -> UnitSide.WEST;
                    case WEST -> UnitSide.NORTH;
                };
            }
            if (mirrorX && (out == UnitSide.EAST || out == UnitSide.WEST)) {
                out = Flags.opposite(out);
            }
            if (mirrorZ && (out == UnitSide.NORTH || out == UnitSide.SOUTH)) {
                out = Flags.opposite(out);
            }
            return out;
        }
    }
}
