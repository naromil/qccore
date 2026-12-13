# QCCore

Minecraft 1.20.1 mod for **Fabric** and **Forge**, built from one shared code base.

## Planning QC buildings in the world

QCCore is an Effortless-Building-style tool for **QC Units** (9x9x9 cells on an 8-block pitch that
share their boundary planes). You queue up modifications as a **plan**, see them as wireframes and
ghost blocks, and only then **apply** the whole plan to the world in one step (undoable; in survival only when your inventory holds the blocks, which it uses up)
or **export** it as a vanilla structure `.nbt`.

The QC rules are those of **qckit** (`naromil/worldedit`: `quarterchunk/qckit/`, and `builds/QCSYSTEM.md` for the road's geometry), ported
into the mod: a plan is made of **buildings** (units tagged with a building, each built from a qckit
template - house, shop, hall, office, warehouse, tower, academy, townhouse, villa, chapel, manor, cottage,
workshop, library, loft, qc_raw - with its own roof, facades, piers, partition, doors and lights) and
**roads** (qckit's 7-wide road). The geometry never names a block: every building and road reads its blocks
from a **style**, the blocks chosen role by role (frame, beam, floor, wall, glass, row, roof, ...) in the
**block chooser**. Nothing is ever filled in for you: a role nobody chose stops the apply and is listed by name.
The block chooser shows a live 3D sample of the selected building or road style (beside the roles on a wide
screen, behind the **3D** chip on a narrow one; drag to turn it), built from exactly the blocks you chose. On a wide screen,
hover over a role's row to light up where that role's blocks sit (the rest dims, and the count shows under it).
The design screen, when there is room, previews the design as a small building in your style's blocks, with
default blocks only in the picture where a role is still unset.
QCSimple's nine components (column, row, inner column...) are outdated rules and only survive as the
`qcsimple` template, so plans and layouts made before still build; Design… offers it only to a building that
already uses it.

1. Press **G** to enter the editor: the lattice is anchored at your feet (layer 1 = your cell), or
   on the lattice of a nearby QC building. **Anchor here** (tools screen) re-anchors at the crosshair. Leaving and re-entering
   the editor keeps a non-empty plan where it was; only Anchor here moves it. Out of the editor the plan is
   hidden and the keys that edit it (**Z N V**, and any you bound below) do nothing; **B** and **K** still work.

   Only the keys you press while aiming are bound by default: **G** editor, **B** tools, **K** apply,
   **Z** undo, **V** shape, **N** tool. Anchor here, Copy layer, Export, Lattice, Outlines, Ghost blocks
   and Turn have buttons in the tools screen and no key until you give them one in Controls (QCCore).
   Hold Left Alt in the editor to see which are bound; an unbound one names its button.
2. Pick a **tool** (**N** cycles, or **B** for the tools screen, where **1-7** pick a tool directly) and a
   **shape** (**V** cycles). The HUD panel in the top-left corner shows the tool, shape progress, plan and
   cursor; **hold Left Alt** to see every control with your current key bindings. Every control in the
   screens has a tooltip; number fields are steppers (click the arrows or scroll, Shift steps by 8).

   | Tool | Right click over the shape |
   |---|---|
   | building | adds QC units to the active building (a new building with the current design if none is active) |
   | erase | removes planned units, roads and cleared cells |
   | assign | moves planned units into the active building |
   | tweak | with the single shape, a click on a planned unit opens its tweak screen: per side, the partition shared with its own building (wall, gate, open, or the design's) and, on an outside ground-storey face, the door (**here** replaces the design's door, **never** keeps one off, **auto** lets the design choose); with a floor, line or box shape, sets the screen's bulk partition (walls, gates, open, design) on every shared side inside the shape |
   | clear terrain | clears the cells (local y 1..8, plus a 0-4 block margin outside the exposed sides and above) and optionally levels the floor plane with a ground block; it never takes down a standing QC building or road: their cells are left out, and next to a standing building (its outward decoration, piers, roof) only natural terrain is cleared |
   | road | lays a QC road: qckit's 7-wide negative space, lanes 1-4, joint lights every 8 blocks, a medallion at bends/tees/crossings |
   | template | stamps a saved template at the crosshair; **Turn ↻** turns it a quarter |

   | Shape | Clicks |
   |---|---|
   | single | 1 (hold to paint) |
   | line | 2 (dominant horizontal axis) |
   | floor / ring | 2 corners (filled rectangle / its outline) |
   | box / hollow box | 2 corners, then aim up or down for the height |

   The shape under the crosshair is outlined in the tool's colour as what the tool would make: a unit's
   framework (corner posts and beams) for building, template, assign and erase, the shared sides (with a
   doorway for gates) for the tweak tool's bulk partition, the 7-wide floor for a road, the emptied volume for a clear. The
   white box marks the aimed cell only where the preview lands elsewhere (beside the aimed face, a
   template, the height point of a box).

   The building and template tools look round the aim: aimed near one end of a unit's side, they take the
   cell round that corner when it closes a gap to another unit or fronts a road (the straight cell
   otherwise); aimed down at the ground, they take the layer of a unit up to two cells away when it is
   the same or one lower (never one higher, which would leave the new unit floating over the ground); and they never pick a cell in front of a door over one that isn't. **Hold Shift**
   for exactly the aimed cell.

   **LMB** cancels a shape in progress, otherwise erases the aimed cell. Walls, gates and open sides
   between units are set with the **Tweak** tool (there are no Shift/Ctrl wall clicks). Tweak on a *built*
   unit takes its whole building back into the plan with the design, walls, doors and rooms it was built
   with; change it there (Tweak, Design…, Blocks…) and **K** rebuilds it. Buildings found by `/qc scan` or
   built before 2026-12-02 have no recorded design and can't be taken back or picked.
3. **Buildings and blocks** (tools screen): the top-right card holds the settings of the current tool and is
   titled after it. **Building** (building, assign and erase tools): the top row says which building the building tool
   adds to ("adding to: house B · 6 units", or "next unit: a new house"); **‹ ›** steps through the plan's
   buildings, **New** makes the next unit start a new one, **Pick aimed** takes the building of the aimed unit;
   aimed at a *built* unit, the next unit starts a new building with that building's design and blocks.
   The line under the buttons says whether the active style still lacks blocks. **Road**: "‹ street · 12 cells ›"
   steps through the plan's road styles, **New** starts another ("street 2"), **Blocks…** opens the chooser on
   that road style, **flight** shows (and opens) the block of its stairs, **Pick aimed** takes the style of the
   aimed road (planned or built), and the status line names the lanes still without a block, or how many level
   changes get stairs. A street meeting a road one layer up and one cell ahead (or stacked right over it) climbs
   to it by a stair; stair cells are outlined in amber with an arrow up. **Tweak** on a planned road cell sets
   its stair: auto or never, lanes 5-7 or 1-3, straight or switchback. **Clear terrain**: the clear margin and the ground block. **Tweak**: the partition
   (walls, gates, open, design) a shape of two or more units sets inside it, or (second row) the room every unit
   of the shape becomes: unit, floorless, hollow, or hollow · roof (the top units open to the roof, the ones
   under them hollow), so a 3x3 hall is one box. Hollow cells are outlined as a sky-blue inner box. **Template**: **Templates…**,
   the turn, and the template being stamped. **Design…** sets the
   template and its overrides: roof (hip, gable, gambrel, mansard, flat, garden, none; rise and ridge),
   facades per storey (a mask or a qckit piece such as framed, arched, twin, bay, balcony, timber, arcade;
   `bay|balcony` is a rhythm along the run; each template has its own ground storey and run ends, so no plain
   building is one facade all over), run ends and blind faces, piers (normal, dense, 2x2, thick),
   partition, doors, lights, and row / sills / plinth / stairs / portal. **Blocks…** opens the block
   chooser: the plan's styles on the left, the roles the plan actually reaches on the right, the ones still
   missing in red. Type an id (states allowed, `oak_log[axis=x]`), **⌕** search every block (the
   role's current block is outlined; Enter picks a whole id or the only match), **✋** take the held block. An empty optional role leaves its part out; an empty role with a fallback repeats it
   (beam = frame, wall_upper = wall, ...). Doors face the roads, so lay the roads before or after the
   building, the generator sees them either way. Every unit of a qckit building clears its footprint
   (cell + 2-block shell) when applied.

   **Stairs.** A building climbs a 2+2 dog-leg with a half landing in a corner (a 3-wide lane stays free
   beside it); a hall with open sides at both ends climbs a 3-wide flight up its middle instead. A street
   that meets a street one layer up climbs to it by itself: a 3-wide flight when the upper street is one cell
   ahead (the other lanes run on under it), a switchback beside a level lane when it is stacked right over
   it. Give the road style a **flight** block (a stair) for that.
4. **Modifiers** (tools screen): mirror east-west and/or north-south through a mirror cell, and an array
   (copies + a step in cells along x / layer / z). They apply to every shape and to templates.
5. **Undo/redo** plan edits with **Z** / **Shift+Z** (100 steps). **Copy layer ↑** copies the aimed layer one up, doors and rooms included.
   The tools screen's Plan panel has a button for each of these and for Outlines, Ghost blocks
   and Anchor here, so every editor key can also be clicked. Anchor
   here moves the whole plan and has no undo, so with a plan it takes a second press, on its key too. Ctrl+Z / Ctrl+Y
   also work inside the design, block chooser, tweak and lattice screens.
6. **K** applies the plan to the world. Outside creative, the HUD's **bill** row says beforehand what K would
   take from your inventory, or which blocks are still missing (most missing first), and updates as you gather them (a plan over 1024 cells is too big to preview, so only K counts it). **/qc undo** (or "Undo apply" in the tools screen)
   reverts the last 10 applies (in memory; block-entity contents are not restored), and **/qc redo**
   (or "Redo apply") puts an undone apply back until the next apply. In survival, undo works on an apply you
   made in survival while every block it placed still stands (opened doors, grass spreading onto dirt, leaves,
   fences joining and weathered copper are fine; a mined block or something new in a cleared space is not): it
   restores what was there and gives back the blocks it took. Redo needs creative.
   **Export .nbt…** (tools screen) exports the plan as `.nbt` to the schematics folder, sparse by default, or with the clearing
   written as air. Saving over an existing file takes a second press.
7. **Ghost blocks** toggles the ghost-block preview, **Outlines** the wireframes, and **Lattice** opens the lattice, layout import
   and the legacy QCSimple palette (all three in the tools screen; bind a key to any of them in Controls).
8. **/qc scan [radius]** (default 32, up to 64) finds QC buildings that already stand round you, built by
   hand, by worldedit's qckit or before the mod was installed, and adds them to the mod's unit memory: the
   grid they sit on, every unit whose twelve framework edges are built, wall/gate/open between neighbours,
   doors on the ground floor and the road cells in front (a laid 7x7 floor, never plain terrain). Units the
   mod built itself keep their record. It only reads the world. **/qc forget [radius]** (default 64) drops every record round you, scanned or
   built by the mod (a plan-built part then no longer joins its next part); **/qc undo** brings them back.
   **/qc info [radius]** (default 64) counts the records the same forget would drop (building units, how many
   built from plans, road cells) and says how many steps **/qc undo** and **/qc redo** hold.
   New plans then use what it found: with nothing planned yet the editor settles on the scanned grid, a road
   you plan next to a scanned street runs into it (the mouth between them is paved and the lanes carry on,
   nothing is written over the old street), road furniture stays out of a scanned door's approach, and the
   unit and template tools won't plan a unit in the cell in front of a scanned door.

**Street decor** (qckit's `decor.py`): add a decor style in the block chooser (**+ decor**) and choose its
roles (pot, planter, flower, seat, goods, logs, bush, post, lamp, awning, trunk, crown, basin; `a,b,c` picks one
per prop). The plan's streets then get props on the ground round the buildings: planters and benches in front of
houses, stalls and crates by shops, lamps and benches by halls, potted plants beside doors, trees and flowers in
grass yards, a fountain or tree at some crossings, never in a doorway, and never the same prop twice running
along a street side. A prop whose roles are not all chosen is
left out. **decor on/off**, **density** and **seed** sit under the decor style's roles.

**Colour by region** (off by default; **tint on/off** under a building style's roles, for the whole plan): about a
third of the plan's buildings are built in a near colour of their main blocks, as in the tinted QC Shorts: stone
bricks to polished andesite, tuff or mossy bricks, oak planks to spruce or birch, a terracotta or concrete to the
next shade, copper to the next weathering. Frameworks, glass, trim, roads and decor keep their blocks, stairs and
slabs keep their shape, and your styles keep the blocks you chose; the decor seed picks which buildings turn. In
survival the apply takes the tinted blocks.

**Templates** (tools screen → Templates; double-click a template to use it) save the plan's geometry —
buildings with their designs and style names, partitions, roads, cleared cells — to
`<gameDir>/qccore/templates/<name>.qct.nbt`, **with every block choice stripped**. Stamping a template makes
new buildings and adds its styles empty (a style of the same name you already filled is used as it is);
fill them in the block chooser, then apply. Replacing a saved template or deleting one takes a second click.
**Plan files** (`<name>.qcplan.json`) are listed there too: qckit writes one next to every QC Shorts build, so
copy one into the templates folder to open that build's lot here, blocks included (everything stays yours to
change; what qckit built that QCCore cannot, such as a build's own Python touch-ups, is named when you use it).
*Export plan file* writes your plan, blocks kept, in the same form. The block chooser's **☰** opens every preset
(one per style of every QC Shorts build) on one screen: search by build, style or block, see it built, load it.
The template screen previews the selected template in 3D, built
with default blocks (the brick-and-spruce house and high street of the QC Shorts brickworks build) where its
styles are empty; the defaults are only for that picture and never go into your plan. **Kits** (block chooser → Kits) save one style's blocks as
editable JSON in `<gameDir>/qccore/kits/<name>.json` (`{"kind": "building" | "road", "blocks": {role: id}}`)
and load them into any style of the same kind; saving over an existing kit takes a second press, and so does deleting one (**✕** beside a kit you saved; presets can't be deleted). The plan's styles themselves are also kept in `<gameDir>/qccore/styles.nbt` whenever the block chooser closes, so a restart or a crash doesn't lose the blocks you chose: the first time you press **G** after a launch they come back (a style the plan already has blocks for is left as it is). The kit cycler also offers **presets**: the building and street
blocks of eight QC Shorts batches (brickworks, alpine village, sandstone bazaar, deepslate foundry, cherry gardens,
white citadel, canal harbour, college quads). Loading one copies its blocks into the selected style as a starting
point; every role stays yours to change, and roles the batch left unset stay open (Create's framed glass is
vanilla glass here).

## Requirements

- JDK 21 (the build targets Java 17 bytecode, which is what Minecraft 1.20.1 runs on)

## Build

```bash
./gradlew build
```

One build produces both mods:

| Loader | Jar | Install alongside |
|---|---|---|
| Fabric | `fabric/build/libs/qccore-fabric-<version>.jar` | [Fabric Loader](https://fabricmc.net/use/installer/) and [Fabric API](https://modrinth.com/mod/fabric-api) |
| Forge | `forge/build/libs/qccore-forge-<version>.jar` | [Forge](https://files.minecraftforge.net/) 47.x for 1.20.1 |

Client and server must run the same loader's jar; the two network protocols are not compatible with each other.

## Develop

```bash
./gradlew :fabric:runClient   # dev Fabric client with the mod loaded
./gradlew :forge:runClient    # dev Forge client
./gradlew :fabric:runServer   # dev Fabric dedicated server (working dir fabric/run)
./gradlew :forge:runServer    # dev Forge dedicated server (working dir forge/run)
./gradlew :common:test        # plain JUnit tests (logic without a running game)
./gradlew :fabric:runGameTest # in-game tests: world mutation and the golden structure baselines
./gradlew genSources          # decompile Minecraft for IDE navigation
```

For IDE setup, open the folder as a Gradle project (IntelliJ IDEA).

## Layout

```
common/   the mod itself, loader-neutral: core logic, world services, packets, client screens/renderer/HUD
          src/main/java, src/main/resources (assets), src/test/java (JUnit)
fabric/   Fabric glue: entry points, Fabric API networking and events, the input mixin, fabric.mod.json
          src/gametest: the "qccore-gametest" test mod and the golden baselines
forge/    Forge glue: @Mod entry point, a SimpleChannel for the packets, Forge events, META-INF/mods.toml
```

All code uses Mojang's official names. `common` must not import a loader API: it reaches the loader through
`com.qccore.platform.QcPlatform` (game directory, sending packets), and the loader glue calls plain hook
methods for everything incoming (packets, ticks, join/leave, commands, keybindings, world and HUD rendering,
mouse input). Each loader's jar bundles the `common` classes, remapped to that loader's runtime names.

Anything that touches the block registry needs a running game, because Minecraft's registries cannot be
bootstrapped in a plain JUnit JVM: those tests belong in `fabric/src/gametest/java`. The golden baselines live
with that test mod, so they never reach a shipped jar. The gametests exercise the shared `common` code, so they
cover both loaders' building logic; the Forge glue itself is checked by hand (see `AGENTS.md`).

## Versions

Set in `gradle.properties`: Minecraft `1.20.1`, Mojang mappings, Architectury Loom `1.17.487`
(the Loom fork that builds both loaders), Fabric Loader `0.19.5`, Fabric API `0.92.12+1.20.1`,
Forge `47.4.29`.

## Icon

`common/src/main/resources/assets/qccore/icon.png` is the placeholder from the Fabric example mod (CC0) -
replace it with your own before publishing.

## License

MIT - see [LICENSE](LICENSE).
