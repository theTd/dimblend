# Parameter Tuning

Open the live panel with `/dbx tune` or the unbound **Parameter Tuning** key in
Controls. Anyone may open it and edit: the panel is a shared server control
surface, not an operator tool, so there is no permission-level gate (the
Performance checklist keeps its own level-2 check). The screen does not pause the
game. Labels, descriptions, validation and status messages ship in English
(`en_us`), Simplified Chinese (`zh_cn`) and Traditional Chinese (`zh_tw`)
through Minecraft's language selection.

Every edit is a local draft. **Confirm** sends one batch that the server applies
as a single transaction (bounded values are validated, every owner's config is
saved once, and a failure rolls the whole batch back); **Cancel** or a second
Esc discards the drafts. The status line counts unconfirmed changes. Missing
optional mods leave their controls disabled.

There are now 59 server-owned options (the bulk on the main page, the rest on
carwash, dragon chase, spyglass and Sable sub-pages) plus two client-only
switches that never leave this machine: **sky time trace** and **band rift
visuals** (`bandRiftVisual`, default on; the latter also lives in
`config/dimblend-bandrift.toml`).

| Setting | Default | Valid values | Owner |
| --- | --- | --- | --- |
| Train shaking draw interval | 1.0 seconds | 0 = disabled; 0.2-32.0, step 0.1 (picks one random bogey per Sable) | experience |
| Train additional lateral force | 100 pN | 0-1000, step 1 | experience |
| Bogie redstone signal cap | 1 | 1-15, step 1; signals above the cap are clamped to it, 15 restores vanilla scaling | experience |
| Unattended brake grace | 8.0 seconds | 0.0-30.0, step 0.1; rotating only: a moving consist (>4 m/s on any bogie) with no living, non-spectator player Sable-mounted on any of its carriages must stay unattended for this long before the whole consist force-brakes. Completely silent; getting back on board, dropping to ≤4 m/s or any raw redstone level change on any bogie resets it; a freshly coupled carriage takes the group's latest start (max), never braked on hooking. 0 = brake on the first scan. The Dragon Chase ender latch ignores it. Applies live | experience |
| Bogie roll torque cap | 5000 | 0-10000000, step 1; 0 = no roll spring (cars rest on the 15° roll stop) | simurail |
| Dirtiness probability multiplier | 0.5 | 0.00-1.00, step 0.01; 0 = no soiling draws | carwash |
| Allow coupler redstone activation | true | Checkbox; the panel shows the positive "allow" meaning, so the config key `couplerRedstone` is inverted (default false) | experience |
| Allow Survival right-click on couplers | false | Checkbox | experience |
| Limited-water checks | true | Checkbox | experience |
| Structure-void fitting on vehicles | true | Checkbox | experience |
| Lava melting vehicle blocks | true | Checkbox | experience |
| Lava melt speed multiplier | 4.0 | 0.5-64.0, step 0.1; relative to bare-hand breaking, applies on the fly without clearing accumulated melt progress | experience |
| Void-fit vehicles per scan | 2 | 1-64, step 1; vehicles refit per fitting scan, overflow goes first next round; raise when one dimension hosts dozens of vehicles to relieve scan starvation | experience |
| Lava melt vehicles per scan | 2 | 1-64, step 1; vehicles scanned per 5-tick melt round (round-robin); raise when one dimension hosts dozens of vehicles to relieve scan starvation | experience |
| Portable Engine quantity limit | true | Checkbox | experience |
| Steam Engine overload penalty | true | Checkbox | experience |
| Small/Modular/Large Diesel Engine overload penalty | true | Checkbox | experience |
| Electric Motor overload penalty | true | Checkbox | experience |
| Radio reception noise volume | 0.50 | 0.00-2.00, step 0.01; 0 = every radio clean, 0.50 = former on level | radio |
| Radio End voice frequency multiplier | 2.0 | 0.0-4.0, step 0.1; 1.0 = original cadence, 0 = no new voices | radio |
| Radio End voice volume | 0.75 | 0.00-2.00, step 0.01; 0.5 = former hard-coded loudness, 0 = no voices (music not ducked) | radio |
| Radio acoustic simulation intensity | 1.00 | 0.00-2.00, step 0.01; 0 = no simulated echo | radio |
| Experience clear ratio on respawn | 1.00 | 0.00-1.00, step 0.01; rotating dimension only, ignores keepInventory, no experience orb drops | experience |
| Keep inventory on death | on | Checkbox; the server mirrors this value into the vanilla `keepInventory` game rule for every dimension. The config key `keepInventory` is the single source of truth | experience |
| Shear pin / overstress clutch / centrifugal clutch / freewheel clutch / kinetic bridge recipes | off | Checkbox; on keeps all five recipes: `create:cutting/shaft` (shear pin), `create_connected:crafting/kinetics/overstress_clutch` (overstress clutch), `create_connected:crafting/kinetics/centrifugal_clutch` (centrifugal clutch), `create_connected:crafting/kinetics/freewheel_clutch` (freewheel clutch) and `create_connected:crafting/kinetics/kinetic_bridge` (kinetic bridge); off removes all five from the recipe table and none of the five items has any other source. Needs `dimblend_craft`. The recipe table is rebuilt only on a datapack reload, so **this needs `/reload` (or a world reopen) to take effect** — the panel never hot-swaps recipes | experience |
| Rotating monster density (% of vanilla) | 50 | 0-100, step 1; 100 = vanilla density, 0 = no covered monster spawns; natural spawns scale the global cap and keep each spawn with probability p, spawner/trial spawner/structure/chunk generation/patrol/reinforcement cancel with 1-p; bosses and player-caused spawns are never suppressed; other dimensions unaffected | experience |
| Item drain growth boost water cost | 20 mB | 0-1500, step 1; drained per successful boost, 0 = free | experience |
| Connectable carriages a surface station may generate | 6 | 3-11, step 1; R6 gate. Counts force-loaded Sable structures containing chassis-frame blocks (`dimblend_blocks:creative_copycat_panel` / `creative_copycat_slab` / `creative_clean_copycat_slab`), across every level of the save, this mod's own pre-placed cars included. At or above the limit the surface station skips its free carriage chassis; the new-world power chassis at X=32 is not limited | experience |
| Dragon Chase: 2 m/s speed floor | on | Checkbox; keeps force-loaded cars moving forward at 2 m/s or more until the dragon nest is gone. Spare depot cars with no coupled partner are exempt | dimblend_dragonchase |
| Dragon Chase: min speed step per generation | 1 m/s | 0-8, step 0.5; nest minimum speed = 10 + (generation - 1) x this | dimblend_dragonchase |
| Dragon Chase: health multiplier | 1.0 | 0.2-5.0, step 0.2; health = (400 + 200 x (online players - 1)) x this, fixed at spawn | dimblend_dragonchase |
| Dragon Chase: lose distance | 512 blocks | 256-1024, step 16; no force-loaded car this far behind the nest loses the chase | dimblend_dragonchase |
| Dragon Chase: min speed growth distance | 1024 blocks | 256-4096, step 16; +0.5 m/s of nest minimum speed per this distance travelled | dimblend_dragonchase |
| Dragon Chase: min speed cap | 32 m/s | 16-64, step 1; the train's real speed is unaffected | dimblend_dragonchase |
| Dragon Chase: breath damage threshold | 32 | 4-64, step 4; damage taken by the dragon that triggers one breath shot, then an 8-second cooldown | dimblend_dragonchase |
| Dragon Chase: max damage per second | 2.0% | 0.5-10.0, step 0.5; share of the dragon's maximum health it can lose per second, the rest is discarded | dimblend_dragonchase |
| Dragon Chase: nest minimum keep-away distance | 96 blocks | 32-256, step 8; minimum distance the nest car keeps ahead of the player train during a chase | dimblend_dragonchase |
| Dragon Chase: reveal ahead End region | on | Checkbox; names a randomly drawn End region ahead as "End" on the HUD instead of "Unknown"; the fixed 32-33 scripted End regions and a chase-forced barren End are always named either way | dimblend_dragonchase |
| Fishing water abundance | on | Checkbox; on shows the cross-chunk abundance percentage on the action bar when the bobber lands and after each fish caught, and blocks all bites when the landing chunk plus its 4 cardinal neighbors reach 20 points (each chunk caps at 4, filled center-first then a random non-full neighbor). Cross sums 0-3 / 4-7 / 8-11 / 12-15 / 16-19 / >=20 map to 100% / 80% / 60% / 40% / 20% / 0%. Off hides the message and stops blocking bites, but catches still record abundance. Sable plot grids are exempt | experience |
| Global kill feed | on | Checkbox; needs TaCZ (`tacz`); client-side rendering uses `tacz_kill_feed` when present. On broadcasts every gun kill (from TaCZ's `EntityKillByGunEvent`, SERVER side) to all players on the server through `dimblend_experience:kill_feed_broadcast` and suppresses the upstream local-only line on each client, so each player sees the line exactly once at any distance. Off restores `tacz_kill_feed`'s original tracking-range display. The broadcast keeps the upstream formatting and `FeedConfig` filters (`enabled`, `showMobKills`, `showPlayerKills`, `showWeapon`, `showDistance`, `showHeadshots`). The client switch state arrives via the tuning snapshot (protocol v40) | experience |
| Fuel Cell extra efficiency factor | 0.8 | 0.2-1.0, step 0.1; multiplied onto the live Fuel Cell (`createpropulsion:coral_generator`) FE/s formula on top of the CCA/CDG values; the JEI category and goggle tooltip show the resulting FE/s. `docs/parameter-tuning.md` protocol v40 appended this option at the tail | experience |
| Alternator self-discharge rate (FE/s) | 100 FE/s | 0-10000, integer step 1 (directly editable in the input box); rate at which an Alternator's stored FE drains while idle or overstress-latched (0 disables self-discharge), converted per tick via an exact remainder accumulator so any integer FE/s matches over 20 ticks. Alternators expose a strict extract-only `IEnergyStorage` facade (`canReceive=false`, `receiveEnergy=0`) so external cables/connectors cannot inject FE. Appended at the tail in protocol v41 | experience |
| TaCZ gunshot loudness multiplier (%) | 50% | 0-200, integer step 1 (directly editable in the input box); needs `tacz`. Applied onto recipe-derived raw ammo loudness (`ceil(raw * percent / 100)`) before open-air silencer halving and the 128-block radius cap; synced to clients so ammo item tooltips show the live scaled loudness. Does not affect close-range 2-block neutral aggro or Sculk `GameEvent.EXPLODE`. Appended at the tail in protocol v42 | experience |

### Dragon Chase page

The ten `Dragon Chase:` rows are the **末影龙追逐 / Dragon Chase** page
(requirements.md §3.1 of `dimblend-dragonchase`). The page's navigation button and
the ten rows exist only while `dimblend_dragonchase` is installed: the rows are
always in the snapshot, and without that mod their availability bit is clear, so
they stay disabled and carry the usual "missing mod" note. Every edit is routed
through `dimblend.dragonchase.api.DragonChaseTuning` into that mod's own
`serverconfig/dimblend_dragonchase-server.toml`; experience stores no copy and
never writes the values itself. Defaults, ranges and steps are the same on both
sides, and `TuningOptionTest` pins the panel's side with literal values (the
experience test runtime has no dragonchase jar).

## Vehicle headlights (surface and volumetric haze)

DnDecor frontlights are renamed to "<Material> Train Searchlight" and carry two
always-visible gray tooltip lines describing searchlight mode and marked-lava
detection (the nine-lamp list below is unaffected; the English rename is a lang key
that DnDecor also defines, so its namespace may win -- accepted). A blaze burner's
item shows the two observer-blaze lines instead.

DnDecor frontlights start with the spotlight disabled. Right-click a placed lamp
with an amethyst shard to enable it (survival consumes one shard, creative does
not; breaking the lamp does not refund it). Activation plays
the end portal frame eye-insertion sound and one burst of redstone particles.
The spotlight works in the world and on Sable vehicles whenever the lamp is lit.
Breaking or wrenching the lamp yields an ordinary item that needs activation again;
chunk reloads and vehicle assembly retain activation. Iris still disables this renderer.

The Sable page includes ten **experience-owned, server-authoritative** options.
Edits persist in `serverconfig/dimblend_experience-server.toml` and broadcast to
all clients through the tuning snapshot (protocol 38, 64-bit availability mask).
Option identifiers and snapshot acknowledgements use a shared UTF-8 wire limit of
`TuningOption.MAX_ID_LENGTH = 64` characters.

| `/dbx` option | Config key | Default | Range / step |
|---|---|---|---|
| `sable_headlight` | `sableHeadlight` | on | boolean |
| `sable_headlight_range` | `sableHeadlightRange` | 24 blocks | 4–64 / 0.5 |
| `sable_headlight_angle` | `sableHeadlightAngle` | 50 degrees (full cone) | 10–120 / 1 |
| `sable_headlight_intensity` | `sableHeadlightIntensity` | 1.00 | 0–3 / 0.05 |
| `sable_headlight_fog` | `sableHeadlightFog` | on | boolean |
| `sable_headlight_fog_density` | `sableHeadlightFogDensity` | 0.35 | 0–2 / 0.01 |
| `sable_headlight_fog_samples` | `sableHeadlightFogSamples` | 8 | 4–24 / 1 |
| `sable_headlight_occlusion` | `sableHeadlightOcclusion` | on | boolean |
| `sable_headlight_lava_highlight` | `sableHeadlightLavaHighlight` | on | boolean |
| `observer_blaze_radius` | `observerBlazeRadius` | 32 blocks | 16–64 / 1 |

Only lit `dndecor:*_frontlight` blocks participate: lamps on Sable sublevels
and lamps placed in the world, exactly as the collector indexes both. The lens
is at block center, shifted 0.25 blocks opposite facing for `no_base`. Interpolated
render poses transform both the lens and facing of a vehicle lamp; a world lamp
keeps its own block center and facing. The nearest eight eligible lamps are used,
with conservative frustum/range culling. Veil and Sable are required; Iris
disables this renderer. No Create Dynamic Lights, Sodium Dynamic Lights, or Veil
area lights are used.

The surface pass runs after block entities, before translucency. Veil's dynamic
albedo and view-space normal buffers are sampled through shader texture sources
`veil:dynamic_buffer/albedo` and `veil:dynamic_buffer/normal`. The main depth is
reconstructed using the render event's inverse projection/view matrices, in
camera-relative world axes. Empty albedo falls back to a clamped copy of scene
color; missing normals use depth derivatives. Light uses a warm cone with a soft
shoulder over the outer radius and a gently brighter centre (no crisp rim),
exponential and squared-distance attenuation (`exp(-d/range) / (1 + (d / 0.6range)^2)`),
a soft exposure knee, wrapped Lambert, range fade and vanilla fog. Multiple lamps
still add together. Shadows come from block-grid occlusion (below).

Volumetric haze runs at `AFTER_TRANSLUCENT_BLOCKS`, so it composites in front of
water and stained glass instead of being painted over by them. Right after the
surface pass a tiny half-resolution pass captures the opaque scene distance; the
march runs to that opaque surface and samples behind the front-most (translucent)
depth count at 60%, so a beam seen through a window or under water is dimmed, not
dropped. (Fabulous graphics draws translucency into its own target; there the haze
behaves as before and is covered by translucent surfaces.) A half-width ×
half-height RGBA16F target stores warm in-scatter in RGB and the front-most scene
distance in alpha. Each ray is clipped to the opaque distance, the lamps' range
spheres and forward cones, then sampled equi-angularly about its closest approach
to the lens (samples crowd where in-scatter peaks; a static per-pixel offset, since
nothing accumulates frames). The haze model is art-directed and mirrored by
`HeadlightVolumeMath`: exponential falloff along the beam (`exp(-2d/range)`, soft
end at range) with a near-lens boost (`1 + 2 / (1 + (d/1.25)^2)`) so the shaft
visibly leaves the lamp and thins out along its length (from the driver's seat it
reads as a beam going forward, not a disc floating ahead), a cross-section
feathered over the whole cone radius and weighted towards the axis (bright core),
phase = 70% isotropic + 30% Henyey–Greenstein lobe (g = 0.85) so side views keep a
visible shaft while looking into a lamp gives a concentrated glow, in-scatter faded
out within 4 blocks of the camera only while the camera stands in the (slightly
widened) cone (standing in a beam must not veil the whole screen and sky; behind or
beside the lamp nothing is faded), sample-position vanilla fog fading, and a
Reinhard-style soft cap (exposure 0.65, cap 0.5) that keeps gradation in long paths
down the beam and keeps overlaps from blowing out. The cone clip uses plain
quadratic roots: the `-(b + sign(b)·sqrt(d))` form collapsed on the GPU for rays
through the apex and left a black spot at the lamp. Each sample is multiplied by the
occlusion `visibility(position, lamp)` (below), so shafts end at walls and pillars
cast dark shafts through the haze. A four-tap joint bilateral upsample weights low-resolution
distances against full-resolution depth (falling back to the texel with the most
similar distance at thin silhouettes instead of leaving a black hole), then adds
RGB onto a color-only main-target view without changing alpha. The same
full-resolution composite draws a subtle lens glow: a lens-sized core plus a soft
halo (measured in blocks at the lens, with an angular floor so distant lamps keep
a few pixels), only towards the lamp's front, and hidden per pixel where the scene
lies more than ~0.7 blocks in front of the lens (an occluded lens shows no glow).
The glow needs the haze option on. Fog off, zero density, or no eligible beams
frees the fog targets and skips all fog draws. Resize, disconnect and dimension
unload release/recreate targets.

### Occlusion (`sable_headlight_occlusion`)

Block-grid (voxel) shadows, independent of which renderer drew the terrain
(Sodium, Sable, Flywheel); no shadow-map re-rendering of geometry.

- **Occluders**: cached per `BlockState`: `canOcclude()` and an occlusion shape
  covering at least 75% of the cell (full cubes, stairs). Glass/panes, leaves,
  fluids, plants, slabs, air and the frontlights themselves let light through.
- **World clipmap**: one camera-centred 128×64×128 R8 3D texture shared by all lamps,
  addressed toroidally (world coordinate mod size) in 16³ bricks = chunk sections. The
  window recentres per brick; a slot whose brick changed is zeroed at once
  (unoccluded, never stale) and refilled nearest-first under a 32,768-voxel-read budget
  per frame (palette-pruned air/transparent sections cost almost nothing). Client block
  writes patch single texels (through the existing `FrontlightBlockChangeMixin` hook);
  chunk load/unload refills the column; level change clears everything. Sable plot
  chunks are never written; outside the window counts as unoccluded.
- **Vehicle grids**: the lamps' own sub-levels first, then other sub-levels whose bounds
  touch a lamp's range sphere (at most four), each in a 64³ slot of a 64×64×256 R8
  texture, in plot space: the occluding sections of the loaded plot chunks, clamped to
  64 blocks per axis around the lamp. Rebuilt only when the vehicle changes outside the
  covered box (in-box writes patch one texel). Per frame a camera-relative world→plot
  matrix comes from the interpolated render pose.
- **Distance maps**: per lamp and frame a 256×256 R32F tile (atlas 256×2048) maps
  directions in the lamp's cone (tangent-plane projection, cone + 2°) to the distance
  of the first occluder, found by a 3D DDA from the lens through the world grid and
  each vehicle grid (lens cell skipped; ≤ 192 steps; mirrored and unit-tested by
  `HeadlightOcclusionMath`). Surface and haze test `distance <= map + 0.06` with a 2×2
  percentage-closer filter; the surface lifts the lookup 0.08 blocks along its normal
  so a lit face never shadows itself. This replaces a per-pixel/per-sample march: the
  trace costs ~65k short DDAs per lamp, and each haze sample costs four texel fetches.
- **Off**: no grids, textures or map are allocated or filled; visibility is 1.
- Limits: block resolution (partial blocks are all-or-nothing); entities and
  block-entity models do not cast shadows; lamps whose cone leaves the ±64/±32-block
  window (camera-centred) are unoccluded there; vehicles larger than 64 blocks are
  clipped around the lamp.

### Lava highlight (`sable_headlight_lava_highlight`)

A glowing orange outline marks the lava the headlight actually lights. Pure client
drawing; it follows the same registration as the beams (Sable + Veil present, no
Iris) and the same on/off and intensity switches, and it needs no extra mixin.

- **Lit test**: a lava block (source or flowing, `FluidTags.LAVA`) counts when its
  top face is exposed (no same fluid above, no full solid block above,
  `BlockBehaviour.isSolidRender`) and the beam strength at the top-face centre is
  above **0.04** of full intensity. A falling column is the exception (2026-10-31):
  when the cell's own fluid is `FALLING` and the same fluid sits above, the cell is
  still reported, so a lavafall is lit along its whole height instead of not at all
  (`HeadlightLavaColumn`). Strength is the shader's own
  `cone × attenuation(distance)` (`HeadlightMath`), so the outline covers exactly
  the pool the surface light reaches: at the defaults (range 24, angle 50,
  intensity 1) the axial reach is 22.1 blocks (92% of the range), and the soft
  shoulder trims the lit width to 84–91% of the cone radius off axis. With the
  occlusion option on, the block must also pass a block-grid raycast from the lens
  that uses the same occluder predicate as the shadow grids, so a wall or a car
  body keeps the lava out of the lit set wherever it keeps the light out. The
  outline itself is no longer hidden by occluders once a face is lit; see Stage.
- **Outline**: each lit block is wrapped in a **2×2×2 box** (the block grown by half a
  block on every side); boxes of touching or overlapping blocks merge into one
  volume and only that volume's outline is drawn — a lone block is a 12-edge box, a
  pool one shell around the whole pool, a lavafall the fused stepped shape. Every
  box face lies on a half-integer plane, so nothing z-fights with the terrain.
  Colour is orange `0xFFB040` with a gentle 1 Hz alpha pulse between 0.35 and 0.75.
  Every segment is drawn twice: a see-through under-pass at **40%** of the pulse
  alpha (`HIDDEN_ALPHA_FACTOR = 0.4`) with the depth test and depth write off, then
  the depth-tested pass at the full pulse alpha. Visible parts read at the full
  pulse; parts behind the cab, terrain or a wall keep a dim 40% outline instead of
  disappearing. (The older "perimeter edges of the top face + 0.01 lift" scheme was
  removed in `8ae568d`; this paragraph describes the current code.)
- **Recompute**: client tick, at most every 2 ticks (10 Hz) and only when a beam
  pose actually changed (lens quantized to 0.5 blocks, axis to 1/64); stationary
  lamps refresh once per 20 ticks to pick up placed/removed lava, world edits and
  chunks arriving. A train at 20 m/s moves 2 blocks between updates, so a moving
  beam's lit edge never lags more than that. Hard cap: 1024 highlighted blocks
  (nearest to the camera first) and 65,536 section voxel reads per recompute,
  nearest section first.
- **Cost**: with the default beam the cone's box is ~12k blocks, but sections
  beyond the beam's reach and sections whose palette contains no lava are skipped
  before a single voxel is read (one lava sea costs ~3k voxel reads); with shadows
  on, one voxel DDA per lit block adds ~25 cached state lookups. Estimated
  ~0.1–0.3 ms per lamp at the defaults, i.e. below the 0.5 ms budget, and only
  every other tick while moving. `-Ddimblend.headlight.diag=true` logs the measured
  scan cost next to the existing GPU timings.
- **Stage**: two line passes over the same edge list at `AFTER_TRANSLUCENT_BLOCKS`.
  The lava top face is opaque terrain written in the solid chunk layer, so the
  outline must come after it; waiting for the translucent layer means water and
  stained glass already hold depth, so the depth-tested pass still treats them as
  nearer than the outline. The under-pass is a custom line RenderType with the same
  shader, line width, blend and `POSITION_COLOR_NORMAL`/`LINES` format as
  `RenderType.lines()`, but `NO_DEPTH_TEST` and `COLOR_WRITE` (no depth write).
  Vanilla's `NO_DEPTH_TEST` shard is a no-op for `GL_ALWAYS` (it assumes the test is
  already off), while this stage still has the translucent layer's LEQUAL enabled, so
  a custom depth shard explicitly disables the test and restores the previous enabled
  state on clear. It writes to the **main** target, not `ITEM_ENTITY_TARGET`: under
  Fabulous the vanilla line type's item-entity target is composited by the transparency chain,
  which blends `dst * (1 - a) + rgb` (no alpha scaling of the colour), so a 40%
  line would not read as 40%. Vanilla's `MAIN_TARGET` shard cannot be used verbatim
  because its setup and clear are no-ops and this stage runs inside the translucent
  chunk layer, before that layer's state is cleared, with the translucent target
  bound; a custom output shard binds main for the pass and restores the translucent
  target afterwards. Under Fabulous, main colour is the base layer that
  `transparency.fsh` composites the translucent/particle/cloud/weather layers
  over, so the dim line survives every later opaque pass (a nearer translucent or
  particle layer still tints it, as it tints the world behind it). The full-alpha
  pass remains the ordinary LEQUAL depth-tested `RenderType.lines()`, so visible
  parts stay at the current brightness and, under Fabulous, the chain composites
  them at their own depth on top of the dim base. Under Fancy and Fast there is no
  chain and main is already bound, so the extra bind is a no-op. Both batches are
  ended inside the event; the existing `sable_headlight_lava_highlight` switch
  turns both passes off and there is no new option.

### Observer blaze detection (`observer_blaze_radius`)

An **observer blaze** (`dimblend_experience:observer_blaze`, no item) is a blaze
burner cage holding a stock-keeper blaze and a floating spyglass. It has no fuel
slot and gives no heat: it is in no `BoilerHeater` registration, no
`create:passive_boiler_heaters` tag, and has no heat property, so a boiler above it
reads `findHeat == -1` and a basin `HeatLevel.NONE`. Right-click a burner that sits
on a Sable vehicle with a spyglass to swap it in (one spyglass, not in creative);
sneak-right-click it with an empty main hand to get the burner back with its fuel,
remaining burn time and goggles intact. Breaking it drops the burner and the
spyglass.

While a searchlight marks lava near it the block emits **redstone strength 15 on
all six sides** (weak power, like a redstone block) and burns with flame particles.
"Marked lava" is exactly what the client outlines (the same shared lit test, the
same 0.04 threshold, the same voxel budget and face cap), so:

- it needs both `sable_headlight` and `sable_headlight_lava_highlight` on, plus the
  range / angle / intensity / occlusion values above;
- only lava lit by an **enabled and lit** lamp counts, whether the lamp sits on a
  vehicle or is placed in the world -- the client emits a beam for both;
- the new row is the Euclidean radius, measured from a lava **top-face centre** to
  the observer's projected world position. Default 32 blocks covers the default
  beam's whole reach (22.1 blocks axial) with room to spare, so lava anywhere in a
  default beam trips an observer on the same train; 16 is a tight yard guard, 64 a
  long-range searchlight.

Cost and cadence: one full lava scan is shared by the whole tracker and run at most
every 2 ticks (10 Hz, the client outline's own rate); each observer queries every tick and answers with a distance test against that one
list, so more observers never mean more scans. Vehicle and world-chunk lamp lists
are each cached at most 40 ticks (world lamps are enumerated in the already-loaded
chunks within radius + range of an observer), while lamp position, direction and
lit state are read fresh on every recompute; nothing runs while no observer blaze
is loaded. No chunk is ever loaded or generated by the scan: a cell in an unloaded
chunk is treated as unknown (no block, no occluder), the same answer the client gets
for a chunk it does not have. Accepted divergences from the client are on record:
vehicle blocks are not occluders server-side (only world blocks are traced), the
client's eight-nearest-lamp render cap does not apply (there is no camera; the
per-scan voxel budget bounds the work instead), and the 1024-face cut keeps the
first faces in scan order rather than the nearest to a camera.

Radial streaks seen around the glow from the driver's seat in the 2026-10-19
captures were scene geometry, not sampling noise: the stepped walls of a tunnel
along the beam axis converge on the vanishing point (`/dbxheadlight debug albedo`
shows the steps; `debug fog` shows a smooth haze there).

Buffers are requested before world rendering while eligible lit lamps exist,
and released when none remain or the setting/intensity disables lighting. A
color-only framebuffer view composites onto main, with a separate scene snapshot
to avoid feedback; no depth/stencil texture is allocated by this pass. A gated
Veil compatibility mixin resolves wrapped depth formats before stencil detection
and supplies packed depth-stencil allocation arguments for Veil's first-person
target. This fixes its invalid depth-only texture clear when main uses stencil,
without changing the `veil:light` framebuffer definition. Veil may
compile shader variants when the buffer mask changes. First activation and
resource reload behavior still require runtime verification.

Client-only diagnostics: `/dbxheadlight debug off|albedo|normal|depth|light|fog|occlusion`;
`/dbxheadlight list` prints active beams' world lens positions and axes plus the
current count of highlighted lava faces (chat and log), `/dbxheadlight reload`
reloads resource packs (shader iteration via a pack).
`off` restores additive lighting; the other modes replace the opaque scene with
the selected data while an eligible lamp is active. Normal colors show view-space
normals; depth shows reconstructed distance divided by headlight range. `light`
shows only the added, fog-faded surface light; `fog` shows only the upsampled haze
and lens glow on black (black if fog is disabled); `occlusion` paints the cones'
surfaces white where lit and red where shadowed, over a dimmed scene. Later translucent geometry may
still draw over the diagnostic view.

Runtime checks: verify moving/rotating vehicles and all six facings, `no_base`,
placement/removal/redstone changes, chunk replacement, disconnect and dimension
changes, nearest-eight selection, fog, resize and F3+T. Use albedo/normal modes to
check Sable blocks and Create/Flywheel visuals; their actual coverage cannot be
proven by unit tests. Check Iris and missing optional dependencies as well.

## Ownership and Persistence

The panel and its network protocol live in experience. Carwash registers its own
SERVER config and exposes `dimblend.carwash.api.CarwashTuning`; experience has a
compile-only project dependency and an optional runtime dependency. The bridge
is loaded only when carwash is present. Carwash can run without experience, and
experience can run without carwash.

Settings persist in the world's `serverconfig/dimblend_experience-server.toml`
and `serverconfig/dimblend_carwash-server.toml`. Carwash remains the only source
of truth for its multiplier. Its next one-second settlement uses the new value:
`min(1, speed / 12 * multiplier)` above 4 m/s. Rain and other washing continue
when the multiplier is zero.

Radio follows the same pattern through `dimblend.radio.api.RadioTuning` and its
own `serverconfig/dimblend_radio-server.toml`. Its settings are heard on each
client, so remote clients also apply the broadcast radio values in memory
(NeoForge already sends the config at login). The snapshot carries one value
per option, so each added or removed option bumps the protocol version (now `39`;
the option and acknowledgement UTF-8 wire limit is 64 characters; see the
performance checklist below). v35 removes the retired **Brake sound speed threshold**:
batch 1204 replaced the one-shot speed gate with the consist-level 4 m/s start / 2 m/s
fade state machine (`TrainBrakeSoundState`), so the rule is a constant and no longer
tunable; the old `trainBrakeSoundSpeedThreshold` key is dropped from the server
config on load like every removed key. v36 added the draft/confirm batch transaction.
v37 (batch 1205) drops **Deadman brake radius** — it never had a reader, because
attendance is a pure Sable mount (a player standing or riding on the consist) — and
appends **Unattended brake grace** and **Shear pin recipes** at the tail. New options
may only be appended: the snapshot carries one value per ordinal, so inserting one in
the middle would shift every older option on the wire. v38 (batch 1218) appends
**Fishing water abundance** at the tail. v39 (batch 1219) appends **Global kill feed**
at the tail; unlike `FISHING_ABUNDANCE`, its value is also applied to the synced
in-memory server config on remote clients (see `TuningSettings#hasClientRuntimeValue`),
because the client-side local-copy suppression mixin and the global kill-feed receiver
both have to know the server's live switch.

### When a change takes effect

Almost every option is read at the moment it is used, so it applies live: the
capture samples for shake/force, the per-physics-step reads for roll torque, the
next one-second carwash settlement, the next spawn/structure generation for the
monster density and station limit, the next block tick for flags, the next
frame/level tick for headlights and void fit, and the next tick for overload and
portable-engine limits. Dragon Chase values are read live through its `api`.
Two exceptions:

- **Health multiplier** is fixed at spawn; existing generations keep their health.
- **Shear pin / overstress clutch / kinetic bridge recipes** needs `/reload` (or a world reopen):
  the recipe table only exists per datapack reload and the panel deliberately
  does not hot-swap it or broadcast a recipe payload.

Dragon Chase follows the same pattern through
`dimblend.dragonchase.api.DragonChaseTuning` and its own
`serverconfig/dimblend_dragonchase-server.toml`. The dependency is compile-only
and limited to that mod's `api` package, so experience neither needs it at
runtime nor loads any of its classes without the `ModList` presence check.

The existing `couplerRedstone` config uses the inverse meaning: true blocks
redstone effects. The panel displays the positive **allow** meaning. Survival
right-click permission affects couplers only; breaking and explosion protection
remain independent.

Diesel and motor penalty switches are separate from their existing behavior
switches, preserving RPM, redstone and energy rules. Disabling penalties clears
loaded engines' active warning/fuse/latch state on their next tick. Disabling
the train interval clears its countdown and active push; changing a nonzero
interval restarts the countdown. Changing force affects subsequent physics steps.
Disabling a rule cannot undo damage that has already occurred. Re-enabling the
Portable Engine limit resumes the existing enforcement on tracked networks.

The bogie redstone signal cap clamps any stronger signal to the cap; brake
strength and kinetic network stress follow the adjusted signal. 1 keeps every
signal at level one (the former fixed behavior); 15 is a no-op.

The bogie roll torque cap is Simurail's own `bogeyAngularSpringMaxTorque` in
`simurail-server.toml`; Simurail stays the only source of truth and experience
reads and writes it through a bridge loaded only when Simurail is present.
Each bogie with yaw and pitch offsets enabled and both axles on track runs a
roll spring that pushes the car body back upright with a torque proportional to
its lean (plus Simurail's curve compensation), clipped to this cap; other
bogies either lock roll with their joint or, while half-derailed, swing freely
to the stop, and ignore the cap. The pivot joint still
stops the body at 15° of roll (shifted by up to 10° of curve tilt), so at 0
cars sag onto that stop instead of being held upright. Once gravity's tip
torque, roughly `mass × 11 (Sable's default gravity) × (height of the centre of
mass above the bogie pivots) × sin(lean)`, exceeds the cap times the car's
number of sprung bogies, the springs can no longer bring the car back; raise the
cap above that for cars that lean over. Simurail reads it on every physics
step, so changes apply at once without re-placing bogies (typing slowly can
briefly apply a partial number). The spring's stiffness and damping are
unchanged.

The roll spring is explicit: at Simurail's defaults (frequency 15, damping rate
1.2) it is only stable for physics steps under about 0.048 s. A step of 0.05 s
or more — one Sable sub-step per tick, or a physics tick interval at least as
large as the sub-step count — is past that limit, and the spring then shudders,
flipping direction every step and growing until the cap bounds it (with a much
higher cap, only the 15° roll stop does). When raising the cap, keep the step
under 0.05 s, e.g. 2 sub-steps at tick interval 1.

## Sable Page

The **Sable ▸** row at the bottom of the main page switches to a second page of
Sable physics settings; **◂ Back** returns to the main page. Every row requires
Sable; otherwise the rows stay disabled.

| Setting | Default | Valid values | Recommended |
| --- | --- | --- | --- |
| Sub-steps per tick | 2 | 1-10, step 1 | 1; with Simurail trains prefer 2 — at 1 their roll spring shudders (see the bogie roll torque cap above) |
| Solver iterations | 18 | 1-64, step 1 | 6 |
| PGS iterations | 2 | 1-8, step 1 | 2 |
| Stabilization iterations | 2 | 1-8, step 1 | 2 |
| Physics tick interval | 1 | 1-10, step 1 | 1; 2 is an experimental half-rate mode |
| Sleep skip | true | Checkbox | on |
| Contact force events | true | Checkbox | off — vehicles lose collision sounds and particles |
| Biome projection fast path | true | Checkbox | on |
| Empty-container fast path | true | Checkbox | on |

All Sable rows persist in Sable's own
`serverconfig/sable-server.toml`; each save is re-applied to every loaded
level's physics system immediately through
`dev.ryanhcode.sable.api.physics.SablePhysicsTuning.applyToAllLevels`.
Sable rows are in-memory no-ops on remote clients: the
physics settings are enforced by the server only.

## Performance Checklist

The **Performance checklist ▸** button on the main page opens a step-by-step
wizard (one page per step, then a summary whose rows jump back to their step).
Each step shows its status, the current value, what to do and why. The order is
largest tick stall first, from the 2026-10 TrainTripWorld spark captures.

| Step | Checked on | Flags when | One-click fix |
| --- | --- | --- | --- |
| spark background profiler | server | `backgroundProfiler` is not `false` in `config/spark/config.json` (spark's Java sampler freezes all threads ~100×/s) | writes `false`; takes effect on restart |
| Garbage collector | server, remote client | not generational ZGC | — (launcher: `-XX:+UseZGC -XX:+ZGenerational`) |
| Heap headroom | server, remote client | heap still used after the last collection > 60 % (> 75 % = problem) of `-Xmx`; suggests the `-Xmx` that restores 60 % | — (launcher) |
| Machine memory | server, remote client | free physical memory < 15 % (< 5 % = problem) | — |
| Background autosave writes | server | `dimblend_asyncsave` missing, or loaded without its mixins | — |
| FiniteWater mod | server | `finite_water` installed | — (remove the jar) |
| Overworld can unload | server | game rule `spawnChunkRadius` > 0 (the spawn-chunk ticket keeps a 7×7 full area plus a partly loaded ring in memory all session), or chunks force-loaded with `/forceload` | sets `spawnChunkRadius` to 0 (the rule callback drops the ticket at once); force-loaded chunks: guidance only |
| Simulation distance | singleplayer client; dedicated server | > 8 | singleplayer: sets the option to 8 (the integrated server follows it live); dedicated: guidance for `server.properties` |
| Mob spawn caps | server | a live per-chunk `MobCategory` cap still keeps the spawner retrying every chunk: monsters > 40, ambient > 6, water ambient > 8 (vanilla is 70 / 15 / 20), and `easy_mob_spawn_control` is loaded | lowers monster / creature / ambient / axolotls / underground_water_creature / water_creature / water_ambient through that mod's own config; it applies to `MobCategory.max` in memory at once, so no restart is needed (without the mod the step is `INFO` and only explains how to install it) |
| Random tick speed | server | game rule `randomTickSpeed` > 3 (vanilla) | sets the rule to 3 |
| Ticking Create chutes | server | `create` and `create_connected` are loaded and more than 16 `create:chute` / `create:smart_chute` block entities are ticking (each asks create_connected for its inventories every tick) | — (guidance: replace chained chutes with a funnel or vault, and do not keep empty bases loaded with `/forceload`) |
| Render distance | client | > 12 | sets the option to 12 |
| Sable physics settings | server | informational: shows sub-steps / iterations / interval versus Sable's defaults; the 30-minute capture put the defaults at ~13.5 % of server tick time (~3.0 ms/tick), and `1` sub-step + `12` solver iterations cuts about half of it | opens the Sable page |
| Sable smoothing buffer | client | `sub_level_snapshot_interpolation_delay_ticks` < 3 | sets 3 (applies immediately) |
| ImmediatelyFast | client | `immediatelyfast` missing (`INFO`, so it never counts as a warning) | — (install the client-side batching mod) |

The JVM steps run in the process they describe: in singleplayer only the
server's results are shown (same JVM); a client connected to a remote server
also lists its own collector, heap and memory. The checklist keeps its own
permission gate (level 2, independent of the now-open tuning panel) and travels
on two extra payloads (`perf_check_request`, `perf_check_report`), which also
bumped the tuning protocol version (now `39`, see above). The thresholds live in `PerfRules` and are unit-tested;
`PerfChecklistTranslationsTest` checks both languages cover every step, advice
and fix label.

The three server steps added in the 2026-11 batch come from spark profile
`i708Ci2hF3` (30-minute TrainTripWorld travel): `NaturalSpawner.spawnForChunk`
was 26.2 % of server tick time (5.74 ms/tick) because the vanilla per-chunk caps
rarely fill across several biome mods, `ChuteBlockEntity.tick` plus
create_connected's `InventoryAccessHandler` cost 15.56 s (0.47 ms/tick), and
Sable physics took ~13.5 % (~3.0 ms/tick) at its defaults. `MOB_SPAWN_CAPS` and
`RANDOM_TICK_SPEED` carry one-click fixes; `CHUTE_CONTRAPTION_SCAN` is guidance
only. The chute count reads `Level.blockEntityTickers` (its Mojmap runtime field
name) and only accepts `create:chute` / `create:smart_chute` ticker types, so it
loads no chunks and references no Create class; when the field cannot be read the
step reports itself as not applicable for the rest of the session.

The mob-cap fix (`EasyMobSpawnControlBridge`) calls the mod's
`CommonConfig.saveSpawnCaps` and `reload`, then
`HandleServerAboutToStart.onServerAboutToStart(null)`, which re-applies
`MobCategory.max` in memory — the handler never dereferences its event. Each
category keeps `min(existing, target)` (a `-1` entry is treated as "unset", so it
takes the target), and `misc` stays `-1`. The mod's `spawnRates` path is
deliberately not used: cancelling `FinalizeSpawnEvent` keeps the caps from
filling and makes the spawner work harder. Without the mod the step is `INFO`
with installation guidance rather than a fixable warning.
`PerfChecklistTranslationsTest` also requires the newest steps' keys in `zh_tw`.

## Verification

Run `gradlew.bat :dimblend-experience:build :dimblend-carwash:build` with JDK 21.
Tests cover numeric bounds and precision, translations, configurable grime and
force math, and clearing diesel overload state without changing its RPM state.

In game, check all three languages and GUI scales, persistence after reconnect,
the confirm/cancel draft flow (including a failed batch's rollback), each rule's
live effect, the checklist's level-2 rejection, and the disabled carwash row when
carwash is absent. Test worlds should enable cheats for permission level 2.

## TaCZ compatibility (batch 1219)

**Global kill feed.** With TaCZ (`tacz`) installed and **Global kill feed** on
(default), the server listens to TaCZ's `EntityKillByGunEvent` (`LogicalSide.SERVER`
only) and broadcasts a `dimblend_experience:kill_feed_broadcast` payload to every
player; when the optional `tacz_kill_feed` mod is present, the client re-renders the
line with the upstream `tacz_kill_feed` formatting and `FeedConfig` filters, and a
client-side mixin cancels the upstream local `TaczKillFeed#onKill` so nobody sees the
line twice (without `tacz_kill_feed` the client receiver silently drops the payload).
TaCZ's own `ServerMessageGunKill` (hit marker, kill counter) is never touched. Turning
the switch off restores the upstream tracking-range display unchanged. No TaCZ
compile-time dependency: the event and upstream classes are reached by reflection /
string mixin targets, and the option is unavailable (disabled with the "missing mod"
note) only when `tacz` is absent.

**Gunshot mob attraction.** Always on (no `/dbx` toggle). TaCZ's third-person gun sound
is only a network packet to nearby players and never a vanilla `SoundEvent` or
`GameEvent`, so vanilla mobs cannot hear guns at all. A server-side listener on
TaCZ's `GunFireEvent` (`LogicalSide.SERVER`; creative and spectator shooters excluded)
therefore drives the mob AI directly, using TaCZ's own `soundDistance`
(`AttachmentCacheProperty#getCache(SilenceModifier.ID)`; default 64, silenced ~16;
clamped to 8-96) as the hearing radius:

- Inner ring `min(radius × 0.40, 24)` with `mob.hasLineOfSight(shooter)` → the mob
  targets the shooter; outer ring → idle `PathfinderMob` enemies walk to the sound
  origin at 1.15× path speed.
- Candidates must be `Enemy`, alive, not removed, not NoAI, not babies, not bosses
  (`neoforge:bosses`, wither, warden) and not the shooter. Mobs already targeting the
  shooter are skipped; a mob already targeting a closer player is never stolen, and a
  mob busy with another target is left alone.
- Brain-driven mobs (piglin, piglin brute, hoglin, zoglin, breeze) never get
  `setTarget` (their `getTarget` reads brain memory, not `Mob.target`) — they only
  investigate.
- TPS guards: 10-tick per-shooter cooldown, at most 4 scans per server tick, nearest
  16 mobs per scan, one `GameEvent.EXPLODE` vibration per shooter per 20 ticks so
  wardens and sculk sensors also "hear" gunshots; state is cleared on server stop.
- Sable aware: the world sound origin is `projectOutOfSubLevel(shooter.position())`.
  World-space mobs are scanned around that world origin and navigate there in world
  coordinates; mobs inside the shooter's sub-level are scanned around
  `shooter.position()` in plot coordinates. A mob in the other coordinate space can
  investigate the world sound origin but is never aggro'd or LOS-checked cross-space.
