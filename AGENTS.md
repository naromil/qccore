# Repository Guidelines

QCCore is a **Minecraft 1.20.1 mod for Fabric and Forge** (mod id `qccore`, package root `com.qccore`), built
from one loader-neutral code base in Mojang's names (see *Multi-loader layout* below). It is an in-world editor for QC
buildings: players build a multi-layer **plan** with the crosshair (Effortless-Building-style tools and shapes,
keybinds, wireframes and ghost blocks) out of **buildings** and **roads**, choose the blocks of every role in a block
chooser, then export it as a vanilla structure `.nbt` or apply it to the world in one step (undoable in creative; in
survival only when the player's inventory holds every block, which the apply takes, T40).

**The QC rules come from qckit, not QCSimple.** The newest rules live in the user's `naromil/worldedit` repo
(`~/Tools/worldedit`: `builds/QCSYSTEM.md` for the road's geometry only (see its status note), the `quarterchunk-buildings` skill, `quarterchunk/qckit/` - `building.py`,
`facades.py`, `styles.py`, `road.py`, `plan.py`); `core/qc` is a port of them. QCSimple's nine-component model
(column, row, inner column, ...) is outdated and survives only as the **legacy** `qcsimple` template, so old plans,
layouts and the golden parity tests keep working (Design… offers it only to a building already using it, #111). When the rules change, port the change from qckit; do not invent
rules here, and never let a default block decide anything for the player (the user's rule and its reason: "I want
user to always have freedom over their block choice so they have the fun of customizing. it's okay as long as this
goal is not hindered"; defaults may appear in previews and as presets the player starts from and edits, never as a
stand-in for a role left unset). Players use qckit's templates
or save their own: a saved template is geometry only, its block choices stripped, and is filled in with the block
chooser when it is applied.

**Modularity is a requirement** (the user: "it should be highly modular in any case"): templates (`Templates`),
facade masks and pieces (`Facades`), roofs (`Roofs`) and role sets (`Roles`) are registries; a new one is a
`register` call, never a change to the generator or the screens, which list whatever is registered.

`README.md` is the short user-facing version; the class-level Javadoc on the `core`, `core/qc`, `world`, `net` and
`client` types is the second source. Read both before changing behaviour. (`QCCORE_IN_WORLD_QC_UNIT_EDITOR_PLAN.md`,
the original QCSimple-port spec, is no longer in the repo.)

## Project Overview

- **Purpose:** crosshair editing of qckit buildings and roads. There is no 2D editor screen; the GUI is
  the IO/config screens (`QcConfigScreen` = lattice + layouts + legacy palette, `QcFileBrowserScreen`, `QcSaveScreen`)
  plus the planning screens (`QcToolsScreen` hub on B whose top-right card is the current tool's settings, T33:
  Building / Road / Clear terrain / Tweak / Template from `QcToolCards.Card.of(tool)`, rebuilt when the tool changes; feedback
  from its chips goes on the card, since the HUD that `say()` writes to is hidden behind a screen; `QcDesignScreen`
  template/roof/facades/piers/partition/doors/lights of the active building, `QcBlockChooserScreen` styles x roles with
  kits, batch presets (`core/qc/Presets`) and a live 3D sample of the style (hovering a role row lights that role's blocks), `QcBlockPickerScreen` searchable block grid, `QcTemplateScreen` with a
  3D preview in default blocks; both previews are `QcSceneView`). All of them and `QcHud` share the flat
  dark look of `client/QcUi` (panels, `Chip` buttons with a live selected state, `Stepper` number widgets,
  status pill, tool colours/icons); the tools screen lays out all choices at once and must fit a 427x240 GUI.
- **Plan model (`core/plan/`):** `QcPlan` = units (`UnitLayers`, flags = partition overrides: wall = party wall,
  wall+gate = gate, gate alone = open, none = the design's partition) + door overrides (`doors`: per unit, bit
  side = a door here, bit side + 4 = never a door here; `Building.Party.door`, set from `QcTweakScreen`) +
  `unitBuildings` (cell -> building key) +
  `buildings` (key -> `BuildingSpec`: template, style name, design overrides) + `styles` (name -> `core/qc/BlockChoice`:
  kind `building`|`road` and role -> block id, shared by buildings and roads) + road cells naming a road style +
  cleared cells (`clearMargin` 0..4, optional `ground`) + legacy per-unit `ComponentMask` (only for `qcsimple` units).
  `BuildShape` and `Modifiers` produce `Cell(x, layer, z)` sets; `QcPlan.transformed/normalized/merge` move plans
  with their flags and tags, `withFreshBuildings` renames a template's buildings before a stamp, `stripped()` empties
  every style (the template form). `PlanCompiler` is the one plan -> blocks conversion (server apply, client ghost
  preview, `.nbt` export): `core/qc/District` for every qckit building and road (parsed with
  `BlockIds.parseLenient`, which drops properties a block does not have), then the masked legacy `UnitExporter.export`
  for `qcsimple` units (`putIfAbsent`), then clears + 7 blocks of road headroom as air (a clear skips the boxes of
  standing building/road cells, and within `STANDING_REACH` = 2 blocks of a standing building's box or in the cell
  over it goes to `Compiled.gentle`, cleared on apply only where the world is natural terrain, T32), then ground. Unchosen required
  roles are compile problems ("style 'x' has no block for frame, ..."); doors onto nothing, unreachable units, road
  collisions and one non-blind facade on every face (qckit c708f09) are notes; every template brings its own ground storey and end bays (`Templates.pieces`, qckit `TEMPLATE_PIECES`, #150), dropped when a building sets its own `facade` (the design screen then keeps the pieces it shows). `PlanCodec` is the wire/file format and loads pre-rework plans (units -> one `qcsimple`
  building, lane-list `roadStyles` -> road styles). Everything in `core/plan` and `core/qc` except
  `BlockIds`/`PlanCompiler` is registry-free and JUnit-tested.
- **qckit port (`core/qc/`):** `Building` (building.py: floor, faces, framework, capitals, doors, portal, stairs,
  lights, rows, piers dense/2x2/thick, plinth, roofs, crown), `Facades` (the flat masks and the 14 depth pieces of
  facades.py, relief kept or dropped whole), `Roofs` (hip, gable, gambrel, mansard, flat, garden, none), `Templates`
  (the 16 qckit templates as option maps, plus `qcsimple`), `Design` (template + overrides, validated), `Roles`
  (building and road role sets, optionality, fallbacks), `BlockChoice` (a style), `Preview` (default
  blocks for the 3D previews only, and the block chooser's sample plans), `StyleReader` (records reached and
  missing roles), `BlockStr` (blocks.py: stair/slab/door/cornice states, `oriented`, the connection pass),
  `District` (plan.py's build: generation, road layout round doors and thick columns, the outward-decoration
  merge, checks), `Decor` (decor.py: street props per building character on frontages, street edges, yards and
  nodes, never the same kind at two neighbouring frontages of one street line (`Front.line`/`place`; door pots excepted), from the plan's decor style; seeded by `QcPlan.decorSeed`, `decorDensity` 0..100; characters per template
  are a registry). The ground storey of a building is its lowest layer; a column whose lowest unit stands higher is a
  span. **Bigger rooms** (qckit T60/T61, T62 here): `QcPlan.rooms` (cell -> `floorless | hollow | hollow_roof`,
  PlanCodec key `"rooms"`, optional; set per unit in the tweak screen's Room row) reach `Building` through
  `Party.room`. A hollow is a building cell with no unit (`Building.voids`): `nb` sees it, `partyKind` is open
  next to it, no capital stands where all four cells round a crossing are hollow, and `roomPlanes` lays its floor
  and ceiling over the joints; `hollow_roof` drops the top ceiling under a pitched roof (`roofLights`: a chain from
  the roof) or makes a flat/garden roof's deck the ceiling. A hollow open to the outside or in a span, and a
  floorless unit with nothing under it, stay ordinary units with a note (qckit raises). **Bulk rooms** (#106): the
  Tweak card's second row (unit / floorless / hollow / hollow · roof) makes a shape of 2+ units set rooms instead of
  partitions (`QcClientState.tweakRoomBulk`/`tweakRoom`, `QcPlan.setRooms`: hollow · roof only on the shape's top
  cells, hollow under them). Hollow cells are drawn as a sky-blue inset box (plus a stub up for hollow · roof)
  instead of the unit outline (`QcOverlayRenderer.drawHollow`). Roles read only where a
  block is placed (`hang`, `rail`), so plans without rooms compile exactly as before. qckit's probe.py (render probes) is not ported; Java's random means decor is deterministic but not qckit's
  exact arrangement.
- **Colour by region (T71, #126):** `core/qc/Tint`, a port of worldedit's `blender/qctint.py` (the Shorts' `--tint
  regions`, not a qckit rule), run by `District` between the merge and the decor when `QcPlan.tintRegions` (PlanCodec
  `"tintRegions": true`, written only when on; off by default; the chooser's **tint** chip). A region is a plan
  building (the Shorts use puzzle shapes): about a third of them (at least one) swap their one or two main
  families (>= 25% of the tintable blocks) for a near family that has every form they use, state kept; frameworks
  (`Tint.onFrame`, blocks on a cell's 12 edges), glass, trim, roads and decor never change. Which buildings turn is
  ranked by a hash of the key and `decorSeed`, so adding a building rarely changes the others. Styles are not
  touched, so a plan file or preset keeps the player's blocks. Keep the tables in step with qctint.py.
- **Stairs (T35, the user's rules):** flights are 2 wide at least, may take a unit but leave a walkable
  pass-through beside them, have three free blocks over every step and two free blocks before the first step and
  after the last (never ending against a wall). `Building.dogLeg` is the default (a 2+2 dog-leg with a half landing
  in a corner against a walled side, a 3-wide lane left through; stacks into a stair tower); `Building.centreFlight`
  is chosen by itself where a hall fits it (open side behind on this storey, open side ahead on the next): 3 wide up
  the middle, the first step on the framework in the shared plane, the eighth set into the floor above and leaning on
  the framework ahead. `Building.stairRoom` is the reserved air (lights keep out). Mirrors qckit `building.py`.
- **Road level changes (T35 picks 4, 5):** `core/plan/RoadStairs` runs in `District` before the roads are laid. A
  street cell whose neighbour one layer up and one cell ahead is a road (and the cell over it empty) becomes a
  **stair cell**: a 3-wide straight flight in the side of the 7 with no side street or door approach (lanes 5-7
  first), first step on the mouth behind, eighth leaning on the upper street's mouth, which opens because the cell
  over the stair is added to that layer's `joined` set; the other four lanes run on level. A street stacked right
  over a cell gets a **switchback** (2+2 runs, 4-wide landing, a well in the upper paving) beside a 3-wide level
  lane. One stair per pair of connected streets; the steps are the road style's optional `flight` role, reported
  missing only when a plan has a level change; decor keeps out of `RoadStairs.Result.columns`. qckit's road.py
  has no layers, so this one is QCCore-only for now. **Stair controls** (T43, review #83 picks 1 2 3): per road cell
  `QcPlan.roadStairs` (`core/plan/RoadStair` bits: never, side 5-7/1-3, kind straight/switchback; PlanCodec key
  `"roadStairs"`, optional; copied, merged, and mirrored with its side swapped) is read by `RoadStairs.plan(...,
  settings)`: a never cell gets no stair (the pair may still be linked by another cell; the note says "set to
  never"), a side or kind limits the choice. `District.Result.stairs` (= `RoadStairs.Result.climbs`, cell -> way
  up) feeds the overlay (amber box + ramp arrow per stair cell, `QcOverlayRenderer.drawStair`) and the Road card
  ("2 level changes → stairs (flight: …)", else the hint, and an always-visible **flight** chip). Tweak on a
  planned road cell opens `QcRoadTweakScreen`.
- **Domain:** a **QC Unit** is a 9x9x9 block cell with a 7x7x7 interior. Units are spaced **8 blocks apart** on every
  axis, so neighbours *share* the boundary plane (local `0` of one unit is local `8` of the next); unit origins
  satisfy `x = 8*dx + anchorX` (same for `y`, `z`) and unit-local `(x, y, z)` lands at `absX = dx*8 + x`,
  `absY = dy*8 + y`, `absZ = dz*8 + z`. Layer `dy` is the row based at `anchor + 8*dy`, and layer 1 is the
  player's own cell when the editor is entered. **Layers are only offsets from the anchor**: a plan may use any layer,
  0 and below included (T16, user: "the selection can't go down below the level where I open the editor interface");
  the world height limit is the only floor (`QcWorldOps` skips blocks outside it). The legacy `/qc build` path
  (`QcBuildService`, `UnitLayers` keyed `dy + 1` on import) still refuses layers below 1. A placing tool (units, template) aimed at a block's
  **top face** works on the layer whose floor plane is nearest that block (`Alignment.nearestLayer`: local y 0..4 →
  that layer, 5..7 → the one above; user's rule, review #14); side faces and misses use the aimed block's layer, and
  the lattice itself never moves for terrain. Unless Shift is held, `QcInteraction.target` then lets
  `core/plan/SmartCursor` adjust a placing tool's cell (T29, review #52 rules 1 3 4): near either end (2.5
  blocks) of a unit's side face the cell round the corner wins when it touches more other units or fronts a road
  (ties keep the straight cell; never onto a unit, road or door front); on the ground the layer of the nearest
  unit within 2 cells on the same or the layer below (the layer above only when the aimed cell holds a unit, so
  nothing floats in mid-air, T31); standing door fronts and other buildings' planned door fronts are avoided.
  Shift + RMB with a placing tool is that exact-cell override. There are no Shift/Ctrl wall or gate clicks
  (T36): partitions are set with the Tweak tool.
- **Legacy nine components** (QCSimple, `qcsimple` template only) in `core/palette/`, fixed order `frameworkBlock, rowBlock, columnBlock, wallBlock,
  floorBlock` (block ids, seeded by `Defaults.applyTo` with `polished_deepslate`, `chiseled_deepslate`, `spruce_log`,
  `deepslate_tiles`, `spruce_planks`) then `innerWall, gate, outerWall` (all `deepslate_bricks`) and `innerColumn`
  (`stripped_spruce_log`). Seeded sizes `7x7x3`/`7x7x3`/`7x7x3`/`3x7x3`; `isValidSize` accepts inner wall/gate
  `7x7x1` or `7x7x3`, outer wall `7x7x1..7x7x3`, inner column `3x7x3`.
- **Vanilla `.nbt` only** - component files and saved layouts are regular structure files
  (`{DataVersion, size, palette, blocks, entities}`); there is no `.litematic` or `.schem` reader.
- **Byte-for-byte parity with QCSimple** is the acceptance criterion of the *legacy* pipeline only: the export and
  import dumps are pinned against QCSimple's golden baselines, copied verbatim into
  `fabric/src/gametest/resources/golden/`. The qckit generator is measured against qckit's behaviour, not QCSimple's.

## Architecture & Data Flow

Two representations, converted by the two entry points of `core/UnitBlockConverter`: the **layer model**
(`UnitLayers` = `TreeMap<Integer, LinkedHashMap<UnitPos, QcUnit>>`, ascending layer -> ordered unit position -> the
eight wall/gate flags) and the **block map** (`Map<BlockPos, BlockState>`, where gaps are *absent entries*, never air
blocks).

**Export** (layers -> components -> `.nbt`):

```
QcClientState.layers (client) / UnitLayers built by QcBuildService (server)
  -> UnitBlockConverter.convertLayersToBlockMap(layers, palette, origin)
       -> UnitExporter.export(...)                    // walks layers x units
            ctx.beginUnit(dx, dy, dz, layerMap)
            for every 0..8 voxel: framework/row/column/wall/floor .exportVoxel(ctx, x, y, z, boundaryCount)
            then per unit:        innerColumn -> innerWall -> gate -> outerWall .exportUnit(ctx)
  -> StructureNbt.write(blockMap)                     // {DataVersion:3465, size, palette, blocks, entities:[]}
  -> StructureNbt.writeFile(tag, file)                // NbtIo.writeCompressed, GZIP root name ""
```

**Import** (`.nbt` -> block map -> layers, re-detecting the grid and the components):

```
QcSchematics.load(file) -> StructureNbt.readFile(file) -> StructureNbt.read(root) : Map<BlockPos, BlockState>
  -> UnitBlockConverter.convertBlockMapToLayers(blockMap, palette)
       -> UnitImporter.importLayers(blockMap, palette, UnitGrid.CENTER_X, UnitGrid.CENTER_Z)
            palette.frameworkBlock().detectGrid(blockMap)  // 9x9x9 shell scan -> GridOrigin
            scanUnits(ctx)                                 // UnitGridStats + one QcUnit per unit, layers keyed dy + 1
            columnBlock/rowBlock/floorBlock/wallBlock/outerWall .extract(ctx)
            InnerStructure.scanSides(ctx, handler)          // discovers walls + gates, then innerWall/gate extract
            innerColumn.extract(ctx)
            centerLayers(ctx, 16, 16)
  -> QcConfigScreen "Load layout…" replaces QcClientState.layers, adopting the palette the import detected
     (one plan undo step that also carries the palette before/after, `QcHistory.paletteToRestore`; a failed
     import puts the palette back, since the import adopts blocks as it goes)
```

### Multi-loader layout

Three Gradle projects, all built with Architectury Loom (`dev.architectury.loom`, the Loom fork that builds Fabric
and Forge) and **Mojang's official mappings** (`loom.officialMojangMappings()`; the Yarn names of the original
Fabric-only code were migrated with Loom's `migrateMappings`):

| Project | Contents |
|---|---|
| `common/` | the whole mod except the loader glue: `core`, `world`, `net`, `client`, `platform`, the assets, the JUnit tests. **Must not import `net.fabricmc.*` or `net.minecraftforge.*`.** Not shipped on its own (`remapJar` disabled). |
| `fabric/` | `com.qccore.fabric`: `QCCoreFabric` (`ModInitializer`), `QCCoreFabricClient`, `mixin/MinecraftClientMixin`; `fabric.mod.json`, `qccore.client.mixins.json`; the gametest mod under `src/gametest`. |
| `forge/` | `com.qccore.forge`: `QCCoreForge` (`@Mod("qccore")`), `QCCoreForgeClient`, `QcForgeNetwork`; `META-INF/mods.toml`, `pack.mcmeta`. `forge/gradle.properties` sets `loom.platform=forge`. |

The root `build.gradle` wires the loader projects the same way: `implementation project(path: ':common',
configuration: 'namedElements')`, a `loom.mods.qccore` group holding their own `main` plus `common`'s `main` (one mod in
dev runs), and `jar { from(common output) }`, so each `remapJar` ships one self-contained mod remapped to its
loader's runtime names (intermediary for Fabric, SRG for Forge).

Seams, in both directions:

- **common -> loader:** `com.qccore.platform.QcPlatform` (`gameDir()`, `sendToServer(packet)`,
  `sendToPlayer(player, packet)`), whose `Services` each loader entry point installs first thing.
- **loader -> common:** plain hooks. Server: `QcServerNetworking.handle(player, packet)` (game thread),
  `onJoin`, `onLeave`, `onServerTick(server)`; `QcCommands.register(dispatcher)`. Client: `QCCoreClient.handle(packet)`
  (client thread), `QcKeys.create()` (the thirteen `KeyMapping`s to register), `QcInteraction.onClientTick(client)`,
  `QcOverlayRenderer.render(poseStack, camera)` after the translucent terrain, `QcHud.render(graphics, partialTick)`,
  `QcInteraction.click(useKey)` for mouse input.

| Concern | Fabric (`fabric/`) | Forge (`forge/`) |
|---|---|---|
| packets | one raw play channel per packet id (`ServerPlayNetworking`/`ClientPlayNetworking` with `PacketByteBufs`), payload = the record's `write`, so the wire format is the pre-port one | one `SimpleChannel` `qccore:main`, protocol `"3"` (`QcForgeNetwork.PROTOCOL`), discriminators in `QcPackets.C2S` then `S2C` order, `consumerMainThread` |
| join / leave / tick | `ServerPlayConnectionEvents.JOIN/DISCONNECT`, `ServerTickEvents.END_SERVER_TICK` | `PlayerLoggedInEvent`/`PlayerLoggedOutEvent`, `TickEvent.ServerTickEvent` (`END`) |
| commands | `CommandRegistrationCallback` | `RegisterCommandsEvent` |
| keys / tick | `KeyBindingHelper`, `ClientTickEvents.END_CLIENT_TICK` | `RegisterKeyMappingsEvent` (mod bus), `TickEvent.ClientTickEvent` (`END`) |
| world overlay / HUD | `WorldRenderEvents.AFTER_TRANSLUCENT`, `HudRenderCallback` | `RenderLevelStageEvent` at `AFTER_TRANSLUCENT_BLOCKS`, `RegisterGuiOverlaysEvent.registerAboveAll("qccore_hud")` |
| mouse input | `MinecraftClientMixin` cancels `startAttack`/`startUseItem` at `HEAD` | no mixin: attack presses are drained from `keyAttack.consumeClick()` at `ClientTickEvent` `START` (one click per press), `InputEvent.InteractionKeyMappingTriggered` turns use (main hand) into `click(true)` and cancels every use/attack event (held attack never mines) |
| game dir | `FabricLoader.getGameDir()` | `FMLPaths.GAMEDIR` |

Known behavioural difference: holding RMB repeats `click(true)` every tick on Fabric (the mixin cancels before
vanilla sets `rightClickDelay`) but every 4 ticks on Forge (Forge fires the event after setting it). Shapes with more
than one point take one point per fresh press either way (`client/QcUseGate`): vanilla's `handleKeybinds` calls
`startUseItem` twice for one fresh press (the queued click, then the held-key branch while `rightClickDelay` is 0),
and on Fabric both reach `click(true)` in the same tick, so the gate closes after a taken point and reopens only when
the use key is up at the end of a tick (T13: a line finished as one cell on its first click).

Server/client split:

- The loader entry points (`QCCoreFabric`/`QCCoreForge`, `QCCoreFabricClient`/`QCCoreForgeClient`) register the
  hooks above; `QCCore` (common) only holds `MOD_ID`, `LOGGER`, `id(String)`.
- `QcBuildService.build` validates, then clears the footprint, writes the layout and registers one `QcUnitIndex`
  record per unit. It records its blocks and records in `QcUndoService` like a plan apply, so `/qc undo` reverts a
  legacy build. It returns `QcResult(ok, message)` and runs on the server thread - the loader glue hops onto it
  (`server.execute(...)` on Fabric, `consumerMainThread` on Forge), and onto the client thread for S2C packets.
- `QcWorldOps` is the **only world-write seam**: `clearFootprint` (9x9x9 cell plus a 2-block shell outside every
  exposed side and top face, never below the floor; the shell clears only natural terrain (`QcWorldOps.natural`) and
  stays out of other planned cells and cells with a standing index record, whose shared planes the cell clear also
  keeps), `placeBlocks`, `clearBlocks`, `fillAir` (only replaceable blocks), `restore`, `fits`, writing with
  `Block.UPDATE_ALL | Block.UPDATE_KNOWN_SHAPE` and skipping positions outside `Level.isInWorldBounds`/the height limits. Every
  write method has an overload taking an undo map (first previous state per position). Before writing, the apply and
  the legacy build call `QcWorldOps.forbidden(world, player, origins, positions)`: one position per x/z column through
  `ServerLevel.mayInteract` (vanilla spawn protection for non-op players on a dedicated server, and the world border;
  both ignore height), and refuse the whole request if one fails. A new write path must call it too.
- `QcPlanService.apply` (creative or survival, never adventure/spectator: `QcSurvival.mayApply`; `validate`, compile,
  fit check, spawn protection / world border (`forbidden`); outside creative `QcSurvival.bill` counts the plan's blocks against the inventory, all or nothing, see
  below) writes clears -> footprint of **full-mask units
  only** (partial units add to what stands) -> blocks -> ground, registers index records and pushes a
  `QcUndoService` entry (per player, in memory, 10 entries / 1.5M blocks, block-entity contents not restored;
  `/qc undo` or `QcUndoC2S`). Undo swaps an entry with the world, so its inverse lands on a per-player redo stack
  (`/qc redo` or `QcRedoC2S`, same limits); a new apply drops the redo stack. Plans travel as gzip NBT split into
  `QcPlanC2S` chunks of 30000 bytes (vanilla caps a C2S payload at 32767), reassembled per player in
  `QcServerNetworking`: the first chunk fixes the transfer's total (<= 256 chunks) and is refused for players who
  may not build (adventure, spectator) before anything is buffered, and the reassembled bytes are inflated under a 32 MiB `NbtAccounter` budget
  (`QcServerNetworking.decode`), never with the unbounded `NbtIo.readCompressed`.
- **Survival apply (T40, the user: "qccore can apply build in survival if the player has the necessary blocks. if
  not, output what is lacking.")**: `world/QcSurvival` + registry-free `core/plan/BlockBill`. A position already
  holding exactly the planned state is free; ground fill costs only where it is placed. One item per block, except
  upper halves of doors/tall plants and bed heads (0), double slabs (2), candles/pickles/eggs/snow layers (their
  count), potted plants (flower pot + plant); items come from `Block.asItem`, else the pick-block stack. Water is
  free; items are paid from the main inventory and the off-hand, never from the armour slots (a worn carved pumpkin
  stays on); a block with no item (lava, fire) refuses the apply by name, as does replacing anything survival cannot
  break (`getDestroySpeed < 0`, checked over placed, cleared and whole-cell positions). A shortfall places nothing:
  the result names the four most missing kinds ("not enough blocks, missing 40 Bricks, ... (+N more kinds); full
  list in chat") and chat gets one line per kind. Blocks the apply takes down are not given back (#79: no). **Survival
  undo** (#80, option 2): a survival apply's undo entry also keeps `placed` (the state it left at every changed
  position) and `paid` (the bill); `/qc undo` in survival works only for such an entry and only while every
  position still holds what the apply left (`QcUndoService.survivalRefusal`; so mined blocks are never paid back
  twice; `standsAsPlaced` accepts the same block in any state (opened doors, leaf distance, fence/pane joins) and
  natural same-item changes (dirt/grass/mycelium/podzol/farmland/path, copper weathering and wax), never a mined block
  or anything standing where the apply left air), then restores the old blocks and gives the items back (`QcSurvival.give`, overflow dropped). Undo of a
  creative apply or a forget, and every redo, stay creative-only. The legacy
  `/qc build` (`QcBuildService`) is still creative-only. Before K, the editor HUD's **bill** row (survival only,
  hidden while roles are unset) runs the same `QcSurvival.bill` on the client's level over the ghost preview's
  compile (`QcBlockPreview.bill`, recounted on a plan change and every 100 ticks; the inventory side every frame):
  "missing 40 Bricks, 12 Spruce Planks (+N more kinds)" in yellow, "N block(s), all in your inventory" in green,
  or the creative-only refusal in red. `QcSurvival.bill/have` take a `BlockGetter`/`Player` for that; the server
  stays the authority (chunks the client hasn't loaded read as air there, so the HUD may count a little more).
- `QcUnitIndex extends SavedData`, state id `qccore_units`, holding
  `Map<ResourceLocation dimension, LinkedHashMap<BlockPos origin, QcUnitRecord>>`. `QcServerNetworking` pushes every unit
  within 128 blocks of a player (nearest first, capped 4096) on join, after a successful build or apply, and every 40
  ticks once the player moved 16 blocks. A `QcUnitRecord` also has a `kind` (`BUILDING`, or `ROAD` for road
  cells a plan's apply laid or `/qc scan` found; apply keeps a building record standing at a road cell) and `doors` (side bits: `/qc scan` finds them, and an apply records the sides `District.Result.doors` gave each generated cell, T22), stored as `k`/`d` only when non-zero so older records read
  back as door-less buildings. Road records are pushed (the block preview needs them) but never pruned,
  or drawn as units: client code that wants building units checks `isBuilding()`.
- Plans read the index through `core/plan/Surroundings` (registry-free: standing road cells, standing building
  cells + door sides in plan cells), built from records on the plan's lattice by `world/QcSurroundings.of(records, anchor)`: the
  server's apply uses the dimension's whole index, the client's block preview the pushed records, the `.nbt`
  export none. `RoadKit.build/networkArea(cells, joined, ...)` open the arms towards joined cells, measure lanes
  across both and pave the mouths and plaza posts, never inside a joined cell; `District.build(plan, around)`
  also keeps scanned doors' 3x3 approaches free of road furniture. The units/template tools refuse cells in
  `doorFronts(signature)` (a door of a standing part of the active building's own design doesn't count: the new unit
  joins it), `District.build` ignores the recorded doors of cells the plan itself rebuilds (`withoutDoorsIn`), and an index push with an empty plan re-snaps the anchor (`adoptNearbyLattice`, roads included).
  New roads change the standing roads they meet (user rule, 2026-11-21: "newly built parts are allowed to change
  previously built parts"): `PlanCompiler.compile` first runs `core/plan/RoadJoin.join`, which adds every standing road
  cell next to a planned road cell to the plan, so it is rebuilt with its new arm (lanes, furniture, medallion, headroom
  clear) and two applies give the same blocks as one (`RoadJoinTest`). A rebuilt cell keeps its **own** road style;
  only how it connects changes, like a Minecraft fence (user, review #37, 2026-11-22). An apply records each road cell's
  style (role -> block, `QcUnitRecord.road`, NBT key `r`), `Surroundings.roadStyles` carries it, and `RoadJoin.join`
  rebuilds the cell with a plan style of the same blocks or adds one named `standing road N`. Only a cell with no
  recorded style (laid before 2026-11-22 or found by `/qc scan`) takes the style of the planned cell it touches; the
  apply then records that style for it. The client push writes each distinct road style once (`QcUnitRecord.writeAll`,
  `styles` + per-record `ri`). Cells further away are untouched (their arms don't change).
- **What stands beats what is new** (review #30/#31, 2026-11-21). In `District.build(plan, around)`: no block of
  the plan (building or road) is written inside a standing building cell's 9x9x9 box, shared planes included
  (`Surroundings.standingBuildings` leaves out cells the plan itself rebuilds); standing road cells join the
  road-floor columns, so outward decoration yields over them below head height as over a planned road; and
  `District.doorZones` keeps every door step free of outward pieces: the whole 3-wide approach (a 3..5, y 1..2,
  one block out) of every door, standing or planned, for everyone, the door's own building included (T34: a
  tweak-tool door on a windowed face kept its window sills at a 3/a 5; the portal stays in the wall plane and its
  canopy at y 5). A relief group that touches any of these goes whole.
- **New parts join their own building** (T17, user 2026-11-21: "newly built parts are allowed to change previously
  built parts to work with them, because we want them to look like as if they are built at the same time"). This
  narrows the rule above to standing buildings of *another* design. An apply stores with each qckit building cell
  the design signature `core/plan/Join.signature` (template, options, style name, chosen blocks; record key `p`,
  0 = none, so scanned and legacy cells never join). Since T41 (2026-12-02) the record also keeps the design itself,
  `core/plan/PartDesign` (spec + style blocks, key `b`; the client push writes each design once, `designs` + `bi`),
  and the cell's door overrides (`o`) and room (`m`); `Surroundings.Part` carries them, `Join.join` restores them
  on a joined part, and `Join.alone(plan, cells, around)` builds a rebuilt cell from what its record says stands.
  **Built buildings back into the plan** (T41/T42): Pick aimed on a built unit sets the next new building's
  design from the record (`PartDesign.adoptStyle`: the recorded style name if free or equal, else a style
  with equal blocks, else a numbered copy, so an unchanged design keeps its signature and still joins); the
  Road card's Pick aimed on a built road adds its recorded style (`RoadJoin.styleName`). Tweak on a built
  unit runs `Join.takeBack` (the connected cells of that signature, `Surroundings.building`, become one plan
  building with their flags, doors and rooms) and opens the tweak screen ("built building · K rebuilds N
  units"). `Join.rebuilt` = joined cells + planned cells whose record keeps a design: their stale outside
  blocks are taken down (`QcPlanService.stale`) and the preview draws them red. Cells without a recorded
  design (scanned, older applies) say so and are left alone. `Join.join(plan, around)` adds every standing cell of the
  same signature that touches (6 faces) a plan building, and those connected to it, as units of that building
  with their recorded flags; apply (`QcPlanService`) and the block preview both compile the joined plan, so the
  standing part is cleared and rebuilt with the new one. Apply also takes back what the standing part wrote
  outside the cells when built alone (`Join.alone`) and the joined build no longer writes, only where the
  block is still exactly that. Gametest `aNewPartJoinsTheStandingPartOfItsBuilding`: a house applied in two
  halves equals the house applied at once, and a house of another design next door is untouched.
  The block preview shows that rebuild (T28): a ghost replacing a standing block is drawn a hair larger so it
  shows over it, and what the apply takes down from rebuilt parts (`QcBlockPreview.takenDown`: the cell clear, the
  `QcPlanService.stale` left-overs, old furniture in a rebuilt road's headroom) is drawn red, counted on the HUD.
  The ghost and red blocks are baked into one translucent `VertexBuffer` (`RenderType.translucent()`, BLOCK format,
  positions relative to the camera block at bake time) and redrawn as is each frame; it is rebuilt when the plan or
  anchor changes, the camera moves 16 blocks, or every 100 ticks (blocks set by hand). Faces are sorted once per
  bake, so translucency may glitch a little between bakes (T27, user's pick #51 b). Non-model ghosts (chests,
  signs) are drawn each frame. `QcBlockPreviewMeshTest` pins the vertex path (ghost tint into BLOCK format).
- `/qc scan [radius]` = `QcScanService` (server, read-only towards the world) over the registry-free
  `core/scan/QcScanner`: it reads the box (radius 8..64, 16 below to 40 above) once, picks the one of the 512
  grid offsets that explains the most building units (all 12 framework edges built, terrain blocks counting as
  gaps, interior at least a quarter air, origin corner not air since `QcUnitIndex.prune` drops such records;
  a framed cell refused for its origin is no road either), then classifies shared sides (wall / gate = 3x3 passage at floor
  level / open, mapped onto the partition flags), doors (door blocks at a 4, y 1-2, or qckit's 3x3 archway) and
  floods road cells from the ground units (laid 7x7 floor, terrain excluded, at most 1/6 of the space above
  filled). It only adds origins the index doesn't know.
- `QcClientState` is the static single-session state (`active`, `overlayVisible`, `anchor`, `alignA/B/C`, `layers`,
  `palette`, `nearbyUnits`, `dimension`, `message`) plus the planning state (`plan`, `planVersion`, `history`, `tool`,
  `shape`, `points`, `componentMask`, `modifiers`, `roadStyle(s)`, `template*`, `blockPreview`), read by the renderer,
  HUD, screens and keybinds. A dimension change (`QcInteraction.syncDimension` -> `QcClientState.switchDimension`)
  resets the session but parks a non-empty plan with its anchor, lattice and active building in `QcParkedPlans`,
  keyed by dimension, and brings it back (inactive, styles chosen meanwhile kept, no plan undo history) when the
  player returns, so a portal trip for blocks does not lose the plan; leaving the world forgets every parked plan.
  Every plan edit goes through `QcInteraction.edit` (snapshot, run, push to `QcHistory`
  only if it changed, bump `planVersion`). A successful apply empties the plan (`QcInteraction.planApplied`, one
  undoable step, settings kept via `QcPlan.emptied`), since its units and roads now stand in the world and a second K
  would build them again; a plan edited while the apply was on its way (`QcHistory.revision` moved) is kept, and K
  refuses to send the same revision again while its apply is still waiting (`QcRequests.waiting`). The result
  packet doesn't say what it answers, so `QcRequests` queues every apply/undo/redo request sent and the server
  answers each with exactly one result, in order: keep it that way, or tag the result packet. `QcKeys` holds thirteen keybinds in category `key.categories.qccore`; only the keys pressed while aiming have a default (G editor, K apply, B tools, V shape, N tool, Z undo/Shift redo; #110, the user's direction "reduce the number of shortcut keys by default, and let the user assign them"). Anchor here, copy layer up, export, lattice & layouts, outlines, turn template and ghosts start unbound (`QcKeys.UNBOUND`); the Left-Alt HUD lists an unbound one as "unbound → its button". Don't give them a default back. Out of a session the plan is not drawn, so
  `QcInteraction.onClientTick` drains anchor, copy layer, Z, N, V, turn, ghosts and outlines without acting (no hidden plan edit, no toast); G, B, export, lattice
  and K answer any time. Every key's action also has a button, and its Controls name and Left-Alt HUD line use the button's words (the user's direction: everything the keys do should
  be doable through the GUI): the tools screen's Plan panel holds Outlines, Ghost blocks, Copy layer (
  `QcInteraction.copyLayerUp`) and Anchor here (a second press over a non-empty plan since the anchor has no
  undo; the anchor key too, `QcInteraction.reanchorKey`, within the 3 s its HUD prompt shows; a held key is one press, since vanilla turns key-repeat events into clicks, `QcArmedKey`), off out of a session like the keys; the footer's Enter / Leave editor chip is G's (`QcInteraction.toggleEditor`). A new key gets a button too. Screens whose changes are plan edits (tools, design, block chooser, tweak, road tweak) take Ctrl+Z / Ctrl+Y (`QcInteraction.undoKeys`, not while a text field has focus; the chooser commits its working copy first); every sub-screen's Esc goes back to the screen that opened it, like its Done/Cancel (Export too when the tools screen opened it). Every editor key says on the HUD what it did, in its button's words.
  Text never names a default key letter: messages and tooltips name keys through `QcKeys.name` / `nameOr` / `paren`, which read the live binding (a key changed in Controls is named right; an unbound one is left out or replaced by its button). The HUD toast's countdown waits while `ReceivingLevelScreen` covers it (portal trips). Input arrives through the loader glue (Fabric `MinecraftClientMixin`,
  Forge input events, see the table above) while a session is active and no screen is open, forwarding to
  `QcInteraction.click(...)`.

Six packets in `net/QcPackets`, all loader-neutral `QcPacket` records (`write(FriendlyByteBuf)` plus a static
`Type` = channel id, class, reader), listed in `QcPackets.C2S`/`S2C` for the loader glue to register:
`QcBuildC2S` (`qccore:build`, kept for compatibility; the K key now sends a plan),
`QcPlanC2S` (`qccore:plan`), `QcUndoC2S` (`qccore:undo`), `QcRedoC2S` (`qccore:redo`), `QcIndexS2C` (`qccore:index`) and
`QcResultS2C` (`qccore:result`). Wire formats:

| Codec | Shape |
|---|---|
| `core/nbt/LayersCodec` | `{"layers":[{"y":<int>,"units":[{"x":<int>,"z":<int>,"w":<byte>,"g":<byte>},…]},…]}`, layers ascending |
| `core/nbt/PaletteCodec` | `{"framework","row","column","wall","floor":<String id>, "innerWall"\|"gate"\|"outerWall"\|"innerColumn":<structure tag, omitted when empty>}` |
| `world/QcUnitRecord` | `{"pos":[x,y,z],"w":<byte>,"g":<byte>}`; `QcIndexS2C` wraps a list of them as `{"units":[record, …]}` |
| `core/nbt/PlanCodec` | `{"units":LayersCodec,"masks":[{x,y,z,m}],"clears":[{x,y,z}],"clearMargin","ground","roads":[{x,y,z,s}],"roadStyles":{name:style}}`, `y` = layer |
| `QcPlanC2S` request | gzip of `{"action":"apply","anchor":[x,y,z],"dimension":"minecraft:overworld","plan":PlanCodec,"palette":PaletteCodec}`; the server refuses a request whose `dimension` is not the player's (a K pressed as a portal carries them away); a request without one is not checked |
| templates / kits | `<gameDir>/qccore/templates/<name>.qct.nbt` = gzip `{"qcTemplate":1,"plan","palette"}` (plan normalised to min cell `(0,1,0)`); plan files `<name>.qcplan.json` in the same folder (`PlanJson`, blocks kept); `<gameDir>/qccore/kits/<name>.json` = palette ids + structure file names, road styles, ground |
| saved styles | `<gameDir>/qccore/styles.nbt` = gzip `{name: BlockChoice nbt}` of the plan's non-empty styles, written by `QcSavedStyles.save` when the block chooser is removed, read once per launch on the first G (`restoreOnce`, fills only missing/empty styles) |
| `core/nbt/StructureNbt` | `{DataVersion,size,palette,blocks,entities}`; `size` and each `pos` are int **lists**, both list and int-array form are read |

Bit layout of `w`/`g`, identical in `LayersCodec`, `QcUnitRecord` and `QcOverlayRenderer`:
**bit0 = NORTH, bit1 = EAST, bit2 = SOUTH, bit3 = WEST** (`LayersCodecTest#bitLayoutIsNorthEastSouthWest` pins it).

## Key Directories

| Path | Purpose |
|---|---|
| `common/src/main/java/com/qccore/QCCore.java` | shared constants: `MOD_ID`, `LOGGER`, `id(String)` |
| `common/src/main/java/com/qccore/platform/` | `QcPlatform`: the services the loaders install |
| `common/src/main/java/com/qccore/core/` | algorithm layer: `UnitLayers`/`QcUnit`/`UnitPos`/`UnitSide`, `SpatialUtils`, `Alignment`, converter/exporter/importer, both contexts |
| `common/src/main/java/com/qccore/core/nbt/` | `StructureNbt`, `LayersCodec`, `PaletteCodec` |
| `common/src/main/java/com/qccore/core/palette/` | the nine components, `UnitComponent`/`QcComponent`/`BlockComponent`, `BlockPalette`, `Defaults`, `InnerStructure` |
| `common/src/main/java/com/qccore/world/` | `QcPlanService` (apply), `QcUndoService`, `QcSurvival`, `QcScanService`, `QcSurroundings`, `QcWorldOps`, `QcUnitIndex`, `QcUnitRecord`, legacy `QcBuildService` |
| `common/src/main/java/com/qccore/net/` | `QcPackets`, `QcServerNetworking`, `QcCommands` |
| `common/src/main/resources/` | `assets/qccore/{icon.png,lang/en_us.json}` |
| `fabric/src/main/` | `com.qccore.fabric` glue + `fabric.mod.json`, `qccore.client.mixins.json` |
| `forge/src/main/` | `com.qccore.forge` glue + `META-INF/mods.toml`, `pack.mcmeta` |
| `common/src/main/java/com/qccore/client/` | session, keybinds, crosshair interaction, overlay, HUD, the screens, `QcSchematics` |
| `common/src/main/java/com/qccore/core/qc/` | the qckit port: `Building`, `Facades`, `Roofs`, `Templates`, `Design`, `Roles`/`Role`, `BlockChoice`, `Presets`, `StyleReader`, `BlockStr`, `District` (registries for templates, facades, roofs, role sets and batch presets) |
| `common/src/main/java/com/qccore/core/plan/` | the plan model: `QcPlan`, `Cell`, `BuildShape`, `Modifiers`, `ComponentMask` (legacy), `Flags`, `BuildingSpec`, `RoadKit`, `RoadJoin`, `RoadStairs`, `Join`, `Surroundings`, `SmartCursor`, `BlockBill`, `BlockIds`, `PlanCompiler` |
| `common/src/test/java/com/qccore/core/` | JUnit tests over registry-free logic (`plan/` holds the shape, plan and road tests) |
| `common/src/test/java/com/qccore/net/` | `PlanRequestDecodeTest`: the bounded inflate of a plan request, and the refusal of one made in another dimension |
| `common/src/test/java/com/qccore/client/` | `QcHistoryTest`: the registry-free plan undo/redo history; `QcRequestsTest`: results matched to requests, history revision, `QcPlan.emptied` |
| `fabric/src/gametest/java/com/qccore/gametest/` | 16 gametests plus `TestFixtures` (fixtures + golden plumbing) |
| `fabric/src/gametest/resources/` | the `qccore-gametest` mod metadata and `golden/unit-{export,import}-baseline.txt` |

There is no separate client source set any more: client classes live in `common` next to the server code and are
simply never loaded on a dedicated server (nothing server-side references `com.qccore.client`; the Forge glue reaches
it only behind `FMLEnvironment.dist == Dist.CLIENT` / `DistExecutor`, the Fabric glue only from the client entry point).

## Development Commands

```bash
./gradlew build                 # all projects: :common:test, :fabric:runGameTest (through check), both remapJars
./gradlew :common:test          # the JUnit tests (213 in 37 classes, v1.3.2, 2026-12-23): no game, no block registry
./gradlew :fabric:runGameTest   # the gametests in a real dev server world, ending "All 16 required tests passed :)" (`next`, 2026-12-03)
./gradlew :fabric:runClient     # dev Fabric client (needs a display); :forge:runClient for Forge
./gradlew :fabric:runServer     # dev dedicated server; /qc works from its console; :forge:runServer for Forge
./gradlew :forge:compileJava    # compile the Forge glue (and common) only
./gradlew genSources            # decompile Minecraft for IDE navigation
./gradlew :common:cleanTest :common:test  # force test re-execution after a caching hit
```

The shippable jars are the `remapJar` outputs `fabric/build/libs/qccore-fabric-<version>.jar` and
`forge/build/libs/qccore-forge-<version>.jar` (+ `-sources.jar`, which include `common`'s sources); the plain `jar` tasks
write the un-remapped dev jars under `<project>/build/devlibs/`. `fabric/run/` and `forge/run/` are the client/server
working directories (`eula.txt`, `schematics/`, `world` or `saves`); `fabric/build/run/gameTest/` is the gametest
working directory (`world/`, `logs/`, `qccore-golden/` with the
dumps of a failing golden test). Loom's wiring adds `acceptGameTestEula`/`deleteGameTestRunDir`, but
`clearRunDirectory` does **not** recreate the game-test world between runs. CI (`.github/workflows/build.yml`) runs
`./gradlew build` on `ubuntu-24.04` with JDK 21 (Microsoft) and uploads `fabric/build/libs/` and `forge/build/libs/`.

## Code Conventions & Common Patterns

- **Indentation is not uniform - match the file you touch.** `common/.../com/qccore/client/**`,
  `common/.../com/qccore/QCCore.java`, `fabric/src/main/**` and `forge/src/main/**` are **tab**-indented;
  `common/.../com/qccore/{core,net,world,platform}/**`, `common/src/test/java/**` and `fabric/src/gametest/java/**` are
  **4-space**-indented. No `.editorconfig`, checkstyle or spotless.
- **Naming:** `Qc` prefix on every domain type; `XxxCodec` for wire formats, `XxxService` for server mutations,
  `XxxOps` for world access, `XxxScreen` for GUI, components named after the building part. Getters are `getXxx`,
  records use accessor form, booleans mix `hasXxx` (walls, structures) and `isXxx` (`isGateN`, `isConfigured`);
  constants are `UPPER_SNAKE_CASE`.
- **Value types are records** (`UnitPos`, `QcStructure` + `QcStructure.Entry`, `QcResult`, `QcUnitRecord`,
  `GridOrigin`, `UnitGridStats`); mutable domain objects are plain classes (`QcUnit`, `UnitLayers`, both contexts,
  `BlockPalette`). `UnitComponent` is the extension seam: implement it, wire it into `BlockPalette`, call it from
  `UnitExporter`/`UnitImporter`.
- **Utility classes** are `public final class` + private constructor + `static` methods (`UnitExporter`,
  `UnitImporter`, `UnitBlockConverter`, `SpatialUtils`, `Alignment`, `StructureNbt`, `LayersCodec`, `PaletteCodec`,
  `QcWorldOps`, `QcBuildService`, `QcCommands`). `QcUnitIndex` is the one final class that is instantiated (it is a
  `SavedData`), and `BlockPalette` is deliberately **not** a singleton - one instance per session or build.
- **Logging:** SLF4J only, `private static final Logger LOGGER = LoggerFactory.getLogger("qccore")` in the
  `core`/`world`/`net` classes (`QCCore` uses `getLogger(MOD_ID)`, the client `"qccore/client"`); messages start with
  `qccore: `, use `{}` placeholders, and a refusal is `warn` while a mutation is `info`.
- **Error handling has three deliberate kinds.** `QcResult(false, message)` for anything a player can trigger
  (creative checks, empty layout, the 4096-unit cap, `layer 0`, an unconfigured framework, a wrong component size);
  that wording is user-visible contract. `IllegalStateException`/`IllegalArgumentException` for programming errors
  (`"No framework block found"` in `FrameworkBlock.detectGrid`, `"missing 'size'"` in `StructureNbt.parseStructure`).
  `UncheckedIOException` for file IO. No exception crosses the network boundary: both server receivers catch
  `RuntimeException` and reply `QcResultS2C(false, "the build request was malformed")`.
- **Javadoc:** class-level Javadoc with `<p>` paragraphs and `{@link}` on every non-trivial type, short `/** … */` on
  public methods carrying a contract, numbered step comments inside long methods (`// 1. Guessing the framework block
  and the grid origin`). The bit layout and the `boundaryCount` contract live in the Javadoc they belong to.
- **Java style:** `options.release = 17`; records, `switch` expressions with `->`, pattern-matching `instanceof` and
  text blocks are the modern features used. No `var`, no `Optional`, no nullability framework beyond
  `org.jetbrains.annotations.Nullable` in the client source set.
- **No defensive copies, single-threaded by construction.** `UnitLayers.layer(dy)` and the contexts'
  `blockMap()`/`layerMap()` hand out the live collections, and mutating what a context exposed is how components
  write blocks. No locks, executors or concurrent collections; mutable static state is confined to `QcClientState`
  (client session) and `QcServerNetworking.LAST_PUSH`/`tick`.

### Non-obvious invariants (respect these when editing)

- **Geometry:** a cell is 9 blocks (`0..8`) per axis but units are spaced 8 apart, so the `8` plane of one unit is
  the `0` plane of its neighbour. `SpatialUtils.boundaryCount(x, y, z)` counts how many coordinates sit on `0`/`8`
  (3 = corner, 2 = shell face, <=1 = interior) out of a precomputed `int[9][9][9]`; components branch on it.
- **Layer indices:** the legacy `/qc build` requires every layer key `>= 1` (plans may use any layer, T16), the importer writes layers as `dy + 1`, and the overlay
  and HUD report the same indices the player sees.
- **Iteration order is part of the output.** `UnitLayers` uses `TreeMap` + `LinkedHashMap` so layers ascend and units
  keep insertion order - the importer was ported off QCSimple's `HashMap` edition on purpose. The per-unit component
  call order (`framework -> row -> column -> wall -> floor` per voxel, then `innerColumn -> innerWall -> gate ->
  outerWall`) is the export contract the golden baselines pin.
- **`put` overwrites, `putIfAbsent` keeps.** The split decides which component wins a contested voxel; turning a
  ported `putIfAbsent` into `put` silently changes the output.
- **Component masks must not change the plain export.** `UnitExporter.export(layers, palette, origin)` delegates to
  the masked overload with `ComponentMask.ALL`, which calls every component in the same order; the golden tests pin it.
- **qckit is the source of truth for the generator.** `core/qc` mirrors qckit function by function (method names
  and order follow `building.py`/`facades.py`/`plan.py`); keep it a faithful port and port qckit changes rather
  than diverging. Plan-local storeys are absolute layers: qckit's `s == 0` is `s == groundLayer`.
- **No default block ever stands in for the player's choice.** A role resolves to its own block, else its fallback
  role, else nothing; required roles that a design reaches unset are a refusal that names them. The reason is the
  player's freedom over every block (user, 2026-11-19: "it's okay as long as this goal is not hindered"), so default
  blocks are allowed only where they cannot take that away: `core/qc/Preview` (the template screen's 3D preview,
  never written into a plan) and presets the player picks and can change role by role (`core/qc/Presets`, the QC
  Shorts batches' `blocks={...}` dicts, loaded into a style only when the player picks one; a role the batch left
  unset stays unset). Never fill a plan's unset role silently.
- **Templates carry no blocks.** `QcTemplates.save` writes `plan.stripped().normalized()`; stamping merges styles
  with `putIfAbsent`, so blocks the player already chose for a style name win over a template's empty slot.
  The exception is a **plan file** (`<name>.qcplan.json`, `core/nbt/PlanJson`, review #130): PlanCodec as JSON with
  `"qcplan": 1` (refuse newer versions; only qckit adds fields), `source` and `unsupported` (what its maker built
  that QCCore leaves out, shown when it is used). qckit's `Plan.save()` writes one next to every Short's `.schem`;
  they sit in the templates folder and list, keep their blocks (a preset-like starting point: same `putIfAbsent`
  merge), and *Export plan file* writes the player's plan. JSON whole numbers load as ints (LayersCodec checks
  `TAG_INT`); NBT forgets key order, so `PlanJson` keeps the file's building order itself.
- **Parity with qckit is a test.** `qc/QcParityTest` builds every plan in `src/test/resources/qcparity` (written by
  worldedit `quarterchunk/qcparity.py`: sample plans built by qckit, the reference) and compares block for block,
  decor left out. After porting a qckit rule, re-run that script and make this pass; never edit the fixtures by
  hand. Coordinates: qckit storey s = layer s + 1, qckit y = QCCore plan y - 8 (wall mixes hash at qckit's y).
  Buildings generate in key order (`District` sorts them) and the first keeps a shared plane, so qckit's exporter
  names them a, b, c in its own order.
- **Presets are generated.** `core/qc/Presets` loads `src/main/resources/qccore/presets.json`, written by worldedit
  `quarterchunk/qcpresets.py` from every `builds/qc_*.py` (one per building/road style, `<build>_<dict name>`,
  `create:framed_glass` -> `minecraft:glass`, other non-vanilla ids left unset, the build's template for the
  preview). Re-run it after new builds; don't hand-edit the JSON. `QcPresetScreen` (the chooser's ☰) lists them all,
  searchable, with a 3D sample.
- **Partition flags are tri-state overrides**: wall = party wall, wall+gate = gate, gate alone = open, none = the
  building design's partition. The legacy exporter needs the wall bit for anything, so "open" exports nothing there.
- **Roads own only the 7-wide interior plus arm mouths** (QCSYSTEM.md): never the four corner posts or a closed
  plane, and they give way to unit blocks. Keep `RoadKit` a faithful port of qckit `road.py`; road presets exist only as
  `Presets` entries the player loads and edits, never as a stand-in road style.
- **Never re-pin a golden baseline to make a test pass.** A mismatch means the port diverged; fix the port. The
  baselines are byte-identical to QCSimple's (md5 `da86e79397e1162f8a5b4455d8cd1ef6` export,
  `6dfe109a2dd0e028f24b64134a906a86` import).
- **Wall/gate bit layout** is `bit0 NORTH, bit1 EAST, bit2 SOUTH, bit3 WEST` in `LayersCodec.bits/apply`,
  `QcUnitRecord.toNbt/fromNbt` and the renderer; the flags are persisted, so changing it corrupts saved worlds.
- **No `minecraft:stone` fallback**, deliberately diverging from QCSimple: `BlockComponent.state()` returns `null`
  for a blank or unknown id, that component exports nothing, `QcConfigScreen` paints the field red, and
  `QcBuildService` refuses with `framework block id '<id>' is not a block` (`<empty>` when blank).
- **`QcWorldOps` is the only class that calls `level.setBlock`.** Writing blocks elsewhere breaks the "nothing is
  written before validation passes" guarantee and the shell logic that leaves neighbouring cells alone.
- **Loader rules.** Nothing in `common` imports a loader API; a new loader service goes into `QcPlatform.Services`
  and both implementations. The only mixin is Fabric's `MinecraftClientMixin` in `qccore.client.mixins.json`
  (`"environment": "client"`); Loom remaps its targets in place, so there is no refmap. Forge uses events instead -
  keep it mixin-free. A packet added to `QcPackets` must be appended to `C2S`/`S2C` (Forge discriminators follow
  that order; bump `QcForgeNetwork.PROTOCOL` when it changes).
- **`fabric-gametest` entrypoint rules.** The gametests live in a separate dev-only mod (`qccore-gametest`, own
  `fabric/src/gametest/resources/fabric.mod.json`), configured by `fabricApi.configureTests` in `fabric/build.gradle`. Do not set `modId = "qccore"` in `fabricApi.configureTests` (it collides
  with the `loom { mods { "qccore" } }` block), and never declare `fabric-gametest` in
  `fabric/src/main/resources/fabric.mod.json`: loom then puts `fabric-gametest-api-v1` on the dev `runClient`/`runServer`
  classpaths, where the test classes do not exist, and the run dies with
  `ClassNotFoundException: com.qccore.gametest.QcGameTests`. The published `fabric-api` jar ships no
  `fabric-gametest-api-v1`, so nothing resolves that entrypoint in production; the shipped
  `fabric/build/libs/qccore-fabric-<version>.jar` contains neither the test classes, nor the baselines, nor the entrypoint.

## Important Files

Paths are relative to `common/src/main/java/com/qccore/`, except where a project is named.

| File | Role |
|---|---|
| `world/QcBuildService.java` | validates a build (creative, non-empty, <= 4096 units, `layer >= 1`, framework configured, component sizes, height fit) then applies it |
| `world/QcWorldOps.java` | the only world-write seam: `clearFootprint` (cell + 2-block natural-terrain shell, sides and top), `placeBlocks`, `fits`, with `Block.UPDATE_ALL \| Block.UPDATE_KNOWN_SHAPE` |
| `world/QcUnitIndex.java` | the `qccore_units` `SavedData`: per-dimension `BlockPos -> QcUnitRecord`; `prune` drops records whose origin block is air |
| `core/UnitExporter.java` | the export walk; owns the component call order and the `LinkedHashMap` block map |
| `core/UnitImporter.java` | grid detection, unit scan, the five single-block extractions, `scanSides`, re-centring on `UnitGrid.CENTER_X/CENTER_Z` |
| `core/UnitBlockConverter.java` | the two-line facade between the layer model and the block map |
| `core/nbt/StructureNbt.java` | structure tag read/write, `parseStructure`, `validateComponentFile`, `readFile`/`writeFile` (`UncheckedIOException`) |
| `core/palette/Defaults.java` + `InnerStructure.java` | built-in ids plus the four seeded structures (`simple`); the shared anchor/probe/rotation logic of inner wall and gate |
| `core/palette/BlockPalette.java` | the nine components in the exported order, `isConfigured()`, `applyDefaultConfig()` |
| `client/QcInteraction.java` | crosshair logic: `enterEditorMode`, `reanchor`, `adoptNearbyLattice`, `cursor`, `click`, keybind pump `onClientTick` |
| `client/QcClientState.java` | the static client session (layers, palette, anchor, lattice, `nearbyUnits`, HUD message) and `reset()` |
| `client/QcParkedPlans.java` | plans parked in other dimensions of the current world until the player returns (`switchDimension`) |
| `client/QcUi.java` | the shared screen/HUD toolkit: theme colours, `panel`, `titleBar`, `status`, `Chip`, `Stepper`, tool colours, icons, tooltips; `fit`/`fitted` for any text that may not fit (a cut ends in …, and the whole text shows on hover), never a bare `plainSubstrByWidth`; screen pills use the width-capped hover `status(…, screen, …, maxWidth, mouseX, mouseY)` (centred) or `statusFrom` (from x); `notes` is the plan-notes pill (`QcBlockPreview.notes()`) the tools and design screens show where the ⚠ problem pill goes when there is none, so notes are seen before the apply |
| `client/QcHud.java` | the editor HUD panel (Left Alt swaps it for the controls list read from the live key bindings) and the fading message toast above the hotbar |
| `client/QcOverlayRenderer.java` | the overlay after the translucent pass via `getBuffer(RenderType.lines())` + `LevelRenderer.renderLineBox`, flushed by itself; cells, plates, cursor, markers |
| `platform/QcPlatform.java` | the common -> loader services (game dir, send packet) |
| `fabric/.../fabric/mixin/MinecraftClientMixin.java` | cancels `startAttack`/`startUseItem` at `HEAD` while a session is active - without it RMB/LMB still edit the world |
| `forge/.../forge/QCCoreForgeClient.java` | the Forge equivalent without a mixin (attack drain at tick start + `InteractionKeyMappingTriggered`), keys, overlay, HUD |
| `forge/.../forge/QcForgeNetwork.java` | the `SimpleChannel` carrying `QcPackets` |
| `build.gradle` (root) | Architectury Loom + Mojang mappings for every project; bundles `common` into the `fabric`/`forge` jars |
| `common/build.gradle`, `fabric/build.gradle`, `forge/build.gradle` | JUnit (`test { useJUnitPlatform() }` + BOM); `fabricApi { configureTests { modId = "qccore-gametest" … } }` + Fabric API; the Forge dependency |
| both `fabric.mod.json` | the shipped Fabric mod (main/client entrypoints, the client mixin config) versus the dev-only test mod with the four `fabric-gametest` entrypoints |
| `forge/src/main/resources/META-INF/mods.toml` | the Forge mod metadata (`${version}` expanded by `processResources`) |
| `fabric/src/gametest/resources/golden/*.txt` | the export (7254 lines) and import (25 lines) baselines copied verbatim from QCSimple; parity is measured against these |

## Testing & QA

Two suites, split by whether the code needs the block registry: a plain JUnit JVM cannot bootstrap the registries
here (under Yarn this was an `IllegalAccessError` from a split package inside the registry classes; not re-checked under
Mojang names), so anything touching `BuiltInRegistries.BLOCK` is a gametest instead.

| Suite | Files | Covers |
|---|---|---|
| JUnit, 213 tests (main, 2026-12-13, incl. `qc/TintTest`; incl. `QcParityTest`'s 7 qckit samples (the 7th, `softened_columns`, checks the `column_base` / `column_cap` ends of thick piers, #161) and `nbt/PlanJsonTest`; the file list is the original set, see `common/src/test` for all 33) | `AlignmentTest`, `IndexNbtTest`, `LayersCodecTest`, `plan/BuildShapeTest`, `plan/QcPlanTest`, `plan/RoadKitTest`, `plan/RoadJoinTest`, `qc/DistrictTest`, `net/PlanRequestDecodeTest`, `client/QcHistoryTest`, `client/QcRequestsTest`, `client/QcUseGateTest` | the qckit port: a house's frame/floor/door/road/roof, every template x roof x pier kind builds with no missing role, unchosen roles reported together, fallbacks and optional roles, partition overrides (open = gate flag alone), shared planes between buildings, stripped templates and fresh building keys on stamping, pre-rework plans loading as one legacy building, decor on the road and never in a doorway, seeded, an empty decor style placing nothing; lattice math and residues; the index NBT round trip plus malformed state, a road record's style and the push writing each style once; the `w`/`g` bit layout and a playlist round trip; shapes and modifiers; partitions, rotation/mirror of flags, normalise/merge, `PlanCodec` round trip; the road contract (7 wide, lanes, joints, corner posts, medallion, plaza post, give-way); a road built in two applies equals one built at once, and a standing road keeps its own style; a plan request round-trips through the bounded inflate and a gzip bomb is refused; plan undo/redo depth, redo drop and the 100-step cap; a result is matched to the oldest pending request, the same plan is not sent twice while its apply waits, and an applied plan empties to its settings; one fresh press is one shape point |
| Gametests, 16 tests (`next`, 2026-12-03) | `QcGameTests`, `QcPlanGameTests`, `StructureExportGoldenTest`, `StructureImportGoldenTest`, `PaletteCodecTest` | golden export/import parity; a build registers records, layer 0 and non-creative are refused; a plan (full unit, framework-only unit, cleared cell, road) applies and records its road cells as roads, `/qc undo` restores every block and record, redo re-applies it, a second undo restores it again and a new apply drops the redo stack; plan refusals are user-visible; a qckit house applies with real block states (upright log posts, beams along their axis, a door on the road face, a hip roof, the road, street decor) and an empty style is refused naming its roles |

Golden mechanics: baselines are **classpath resources** (`/golden/unit-export-baseline.txt`) inside the test mod,
so they never reach the shipped jar; comparison is exact, order-sensitive line equality after CRLF/CR -> LF
normalisation; a failing run leaves the dump at `fabric/build/run/gameTest/qccore-golden/export-actual.txt` (and
`import-actual.txt`) for a plain shell `diff`; there is **no regenerate/update flag**; the export dump is sorted
explicitly and the import dump renders extracted structures as size + path only, because the palette ordering inside
an extracted tag is not deterministic. The game-test world is not recreated between runs, so
`QcGameTests.clearIndexArea` clears the test area's index records first. A JUnit XML report comes from
`-Dfabric-api.gametest.report-file=<file>`.

**Not covered:** the Forge glue (no Forge gametests; the gametests run on Fabric and exercise the shared code), the screens, `QcInteraction` (tools, shapes, the box height ray), `QcOverlayRenderer`,
`QcBlockPreview`, `QcHud`, `QcSchematics`, `QcTemplates`, `QcKits`, the chunked transfer, the push loop, the `/qc`
output and the input mixin have no automated tests, and `QcGameTests` does not cover erase or wall-flag editing.

**Verified project state (evidence behind this file):** export and import dumps byte-identical to the baselines,
`./gradlew test` 14/14, `./gradlew runGameTest` 7/7, plus a client smoke in a creative world (editor HUD verbatim,
place/erase, the component screen rejecting `not_a_block`, `J` producing a valid tag - `DataVersion 3465`, size
`13x13x13`, 750 blocks, 6 palette entries - and `K` reporting `built 1 QC unit(s) on 1 layer(s) at -2, 112, -4`) and a
headless dedicated-server smoke (`qc info` -> `0 QC unit(s) in minecraft:overworld` on a fresh world, and
`1 QC unit(s)` after loading a world the client had built into, proving the index survives a restart.
The test/gametest counts and the `All 7 required tests passed :)` line were re-checked against `build/test-results/`
and `build/run/gameTest/logs/latest.log` while writing this file; the two smoke transcripts themselves were not
re-executed. `[INFERENCE from the code; not executed]`

**Planning tools client smoke (2026-11-17, Xvfb + xdotool, creative superflat world via
`runClient --args="--quickPlaySingleplayer qc"`):** a floor shape planned 2 units with translucent ghost blocks; K was
refused on bedrock ("the plan does not fit inside this world's height"), then after Y applied 2 units / 1150 blocks
through the chunked packet; "Undo last apply" restored all 1150; the kit screen validated ids green and the road tool
with a 3-copy array applied 3 units + 3 road cells (1686 blocks); J exported a sparse `.nbt` with the road blocks;
a template saved to `run/qccore/templates/` and stamped rotated 90 deg with the array (10 units, 9 road cells). The
xdotool mouse cannot turn the camera (raw input), so shapes were only exercised from one aim; the box height ray,
mirrors and partition tools are unexercised in a client.

**Forge port smoke (2026-11-17):** after the Yarn -> Mojang migration `./gradlew build` passed 29/29 JUnit and
`All 9 required tests passed :)` (golden export/import parity unchanged). `:forge:runServer` and `:fabric:runServer`
loaded the mod and answered `qc info` -> `0 QC unit(s) in minecraft:overworld` and `qc forget 64` -> `forgot 0 QC
unit(s)`. `:forge:runClient --args="--quickPlaySingleplayer qc"` (creative superflat, Xvfb + xdotool): G showed the
editor HUD, RMB planned a unit with ghost blocks, K was refused "does not fit inside this world's height" (result
packet back), after Y it applied 1 unit / 750 blocks through the chunked plan packet; holding LMB on a placed block did
not mine it, RMB then LMB on an empty cell planned and erased a unit. Forge undo, align, the screens and templates
were not exercised in a client. The jars were checked to carry SRG (`m_…`) resp. intermediary (`method_…`) names.

**Manual checklist (human required):** wall and gate plates on a shared face set with the Tweak tool, a second
layer placed 8 blocks up, `H` duplicating a layer, `Y` re-anchoring,
`O` toggling the overlay, and the config screen's `Choose…` / `Load layout…` flows including a size-mismatch
rejection.

**Reproducible smoke recipes:** for the server, put `eula=true` in `<loader>/run/eula.txt`, start `./gradlew :<loader>:runServer` as a
background service (ready when the log contains `Done (`) and drive its stdin through a FIFO with `qc info`,
`qc forget 64` and `stop` (`/qc` needs permission level 2, which the console has). For the client, start `Xvfb :99`, launch
`DISPLAY=:99 ./gradlew :<loader>:runClient --args="--quickPlaySingleplayer qc"` (a world in `<loader>/run/saves/qc`; a
creative superflat one can be made by running the dedicated server with `gamemode=creative` and
`level-type=minecraft:flat` and copying `run/world`), drive it with `xdotool` and keep a screenshot as visual proof.
`xdotool` may need `apt-get install -y xdotool`.

## Runtime/Tooling Preferences

- **JDK 21 is the build machine, Java 17 is the target bytecode.** `gradle.properties` holds every version
  (`minecraft_version=1.20.1`, `loom_version=1.17.487` (Architectury Loom), `loader_version=0.19.5`,
  `fabric_api_version=0.92.12+1.20.1`, `forge_version=47.4.29`, `version=1.3.2` (the jar version; keep it equal to the newest `v*` tag when tagging), `group=com.qccore`,
  `archives_base_name=qccore`) and is the single source of truth; the build files only read `rootProject.*`.
  `forge/gradle.properties` holds only `loom.platform=forge`. There is **no `toolchain` block** - the bytecode
  level comes from `tasks.withType(JavaCompile) { it.options.release = 17 }`.
- **Build with the wrapper:** `./gradlew` (Gradle **9.5.1**, `-bin` distribution, wrapper jar committed,
  `distributionSha256Sum` pinned). `org.gradle.jvmargs=-Xmx2G`, `org.gradle.parallel=true` and
  `org.gradle.configuration-cache=false` (loom is not configuration-cache clean).
- **Loom essentials:** Architectury Loom in every project with `mappings loom.officialMojangMappings()`; the loader
  projects declare `loom { mods { "qccore" { sourceSet sourceSets.main; sourceSet 'main', ':common' } } }`;
  `fabricApi { configureTests { … } }` (fabric) creates the `gametest` source set and the `runGameTest` task;
  `withSourcesJar()` explains the `-sources.jar`. Remapped dependency artifacts land in `.gradle/loom-cache/`.
  Plugin and Forge artifacts come from `maven.architectury.dev` and `maven.minecraftforge.net` (both must be reachable);
  Maven Central sometimes answers 429 on a cold cache - retry, `--max-workers=2` helps.
- **Display:** `DISPLAY=:1` is exported in this environment and `xvfb-run`/`xdotool` are on `PATH`, so `runClient` can
  be launched and driven headlessly; no Xvfb process runs by default, so a display has to be started for a client
  smoke.
- **Gitignored/disposable:** `build/`, `run/` (any depth, so `fabric/run`, `forge/run`), `logs/`, `.gradle/`, `out/`, `classes/`, `.codebase-index/`, IDE
  files (`*.ipr`, `*.iws`), `hs_err_*.log`, `*.hprof`, `*.jfr`. Never edit anything under `build/`;
  `fabric/src/gametest/resources/golden/` is the opposite and is checked in on purpose.
