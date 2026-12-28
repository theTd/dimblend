# DimBlend Experience — Batch Decisions (2026-11-12)

Recorded from `dimblend-batch-confirm-20261112-decisions.json` (9 locked decisions, 3 explicit user overrides over defaults).

1. **`bogey-interaction` [OVERRIDE]**: **连创造模式的潜行+扳手也禁用（扳手永远只开菜单）**
   - On `simurail:physics_bogey` (normal & inverted), ONLY an empty hand or wrench (`create:wrench` / `#c:tools/wrench`) opens `PhysicsBogeyMenu` (both standing and sneaking, in both Survival and Creative).
   - Wrench never rotates (`onWrenched`) and never dismantles (`onSneakWrenched`) a physics bogey, even when sneaking in Creative mode.
   - All other held items (bricks, slabs, copycats, axial shafts, steering connectors, wire spools — standing or sneaking) bypass `PhysicsBogeyMenu` and execute normal item/block placement (`stack.useOn`), with server inventory resync on cancelled interactions so client stack counts never desync.

2. **`bogey-support-mode` [OVERRIDE]**: **方案 B：旋转维度硬锁车底 Y=66 与俯仰翻滚（放开 X/Z/偏航）**
   - In `dimblend:rotating`, lock carriage deck elevation (`Y = 66.0` / `entry.nominalHeight()`) and pitch/roll (`{LINEAR_Y, ANGULAR_X, ANGULAR_Z}`), while keeping `LINEAR_X`, `LINEAR_Z`, and `ANGULAR_Y` (yaw) FREE across straight rails, switches, Bezier curves, and `ZO` sidings.
   - Rigid-body `MassData` is untouched so mass-dependent traction/acceleration/braking dynamics remain unchanged.
   - Zero dependency on `RailJointLocks` (compatible with runtime `simurail-1.21.1-0.0.0-a+ecd2dd3.jar`).

3. **`loot-journal-icon` [DEFAULT]**: **局部兼容：仅在 Loot Journal 绘制时冲刷批处理并恢复深度**
   - Scoped client compatibility around `dev.obscuria.lootjournal.client.renderer.PickupComponent#render` flushing ImmediatelyFast's HUD batch and rendering Loot Journal's pickup layer on vanilla's `RenderBuffers#bufferSource`, preserving global `hud_batching: true` for all other HUD layers.

4. **`millstone-particle-target` [OVERRIDE]**: **仅部署列车子层级粒子修正（直播指的是机械动力石磨/粉碎轮）**
   - Target is Create's `create:millstone` and `create:crushing_wheel` on moving/turning Sable train sublevels (do not alter `kaleidoscope_cookery:millstone`).
   - Aligns both newly spawned (`Tick 0`) and already ticked (`Tick 1+`) sublevel-tracked particles to `ClientSubLevel#renderPose(partialTick)`.

5. **`animated-blocks-scope` [DEFAULT]**: **全量补齐 4 类缺口（流动流体 + 伪装块 + 单格子层级 + 重载刷新）**
   - Marks animated atlas sprites active under Sodium's `animate_only_visible_textures` for flowing water/lava & modded fluids, Copycats+ `ModelData` material quads, `VanillaSingleSubLevelRenderData` single-block sublevels, and post-`F3+T` resource reloads.

6. **`door-geometry-span` [DEFAULT]**: **方案 A：逻辑占 1 格，平移后居中跨 2 格 [-0.5, +1.5]**
   - Applies to `create:andesite_door`, `create:brass_door`, `create:copper_door`, `create:train_door`.
   - Paired door occupies 1 logical cell `[0, 1]` (`DIMBLEND_PAIRED = true`, no adjacent block placed) and renders two full 1-block leaves shifted `±0.5` (`[-0.5, +1.5]` centered span), with matching `[-0.5, +1.5]` closed collision/outline box and client overhang raycast picking.

7. **`door-open-collision-wrench` [DEFAULT]**: **开门清空物理阻挡（留点选框）；全面禁用普通扳手旋转、保留潜行拆**
   - Open paired doors return `Shapes.empty()` from `getCollisionShape` while keeping shifted outer-leaf `getShape`/`getInteractionShape` for clicking/breaking.
   - Non-sneak wrench adjustment (`onWrenched`) is disabled on all 4 target Create doors (both single and paired); sneak-wrench dismantle remains active.

8. **`door-train-casing-recovery` [DEFAULT]**: **对开列车门任何位置均掉 2 个列车门；未配对单门在 |Z|>32 仍掉机壳**
   - Paired `create:train_door` drops 2 `create:train_door` everywhere (including `|Z| > 32` in `dimblend:rotating`, via tool break or sneak-wrench); unpaired `create:train_door` at `|Z| > 32` continues recovering as 1 `create:railway_casing`.

9. **`door-tooltip-location` [DEFAULT]**: **仅在四种门的物品栏悬浮提示（Tooltip）添加该描述行**
   - Adds `"手持再次右键可变为单格对开"` (`zh_cn`) / `"Right-click again with the same door in hand to form a single-block double door"` (`en_us`) to hover tooltips of the 4 target Create door items.

---

# DimBlend Experience — Seven-Fixes Batch Decisions (2026-11-13)

Recorded from `dimblend-seven-fixes` (`generated: 2026-11-12T16:27:26.321Z`, 5 locked decisions: 4 defaults kept, 1 explicit user override).

1. **`advancement-action-dims` [DEFAULT] (`include_action_6`)**: **连同带维度限制的动作类进度一并改写为群系判定**
   - Converts all 15 pure dimension-entry advancements plus the 5 runtime-active dimension-gated action advancements (`aether:aether_sleep`, `twilightforest:twilight_hunter`, `voidscape:psychosis`, `minecraft:nether/ride_strider_in_overworld_lava`, `minecraft:nether/uneasy_alliance`) to `#dimblend_experience:orig_dim/<dim>` biome-tag checks while preserving original triggers and entity/vehicle/distance conditions (`ColdSweat`'s unloaded legacy `advancements/lava_sea.json` is left untouched to avoid orphan-parent errors).

2. **`advancement-bumblezone` [DEFAULT] (`hide_if_mod_missing`)**: **为这 5 个蜜蜂支线补上模组存在条件自动隐藏**
   - Adds `neoforge:mod_loaded` conditions for both `kaleidoscope_dim_wine` and `the_bumblezone` on `kaleidoscope_dim_wine:the_bumblezone_*` (5 nodes) so they stay hidden when `the_bumblezone` is absent and remain biome-mapped if later installed.

3. **`cdg-oil-peak-and-scanner` [DEFAULT] (`finite_10pct_with_scanner`)**: **峰值区块折算为 10% 有限油田，并同步缩放新区块探测器阈值**
   - Only chunks newly promoted to `FULL` (`ChunkEvent.Load#isNewChunk() == true`, tracked in `CdgNewOilChunksSavedData`) suppress `OIL_CHUNK_INFINITE_THRESHOLD` promotion to `Integer.MAX_VALUE`, scale positive finite oil reserves by `ceil(amount * 0.10)`, and scale `OilScannerItem` low/high thresholds by `0.10` on those new chunks; already-generated chunks keep 100% original CDG behavior.

4. **`warpgate-push-and-hold` [DEFAULT] (`push_any_hold_when_zero`)**: **任意 1 人在任意 Sable 即全推；0 人在 Sable 时门内锁停防溜车**
   - In `dimblend` (`WarpGateMotion` + `WarpGateSableCrossing`), whenever `playersOnAnySubLevel >= 1` (any game mode, any dimension, any Sable sublevel), every Sable sublevel entering the warp gate from `-X` (including unmanned coupled cars) is pushed `+X`; when `playersOnAnySubLevel == 0`, sublevels inside the gate hold still (`HOLD_STILL`) so unattended cars cannot drift away.

5. **`train-lateral-shake-mode` [OVERRIDE] (`sway_plus_micro_roll`)**: **水平微晃 + 限幅 ±2.5° 轻微侧倾**
   - Keeps `ChassisRailLock` hard-locking deck elevation (`Y = 66.0` / `entry.nominalHeight()`) and nose pitch (`ANGULAR_Z = 0°`), opens `±0.12 m` spring-centered horizontal sway (`LINEAR_Z`) on `!allowLateralOffset` bogeys, AND dynamically opens capped `±2.5°` (`ANGULAR_X`) spring-damped micro-roll during lateral shake pulses (`[0°, 0°]` dead-flat lock when parked/idle so off-center cargo never tilts idle cars), with inertia-normalized roll torque impulses alongside mass-normalized horizontal impulses.

---

# DimBlend Experience — 20-Item Batch Decisions (2026-11-15)

Recorded from `dimblend-batch-1115` (`generated: 2026-11-15T14:13:32.844Z`, 5 locked decisions: 4 defaults kept, 1 explicit user override).

1. **`fluid-hatch-direction` [OVERRIDE]**: **只能放入、不能取出**
   - `FluidHatchRules.ACTIVE_MODE = Mode.DEPOSIT_ONLY`; `FluidHatchDirectionMixin` permits `tryEmptyItem` deposit and blocks `tryFillItem` extract.
   - `dimblend-craft` `lang_overrides/{zh_cn,en_us,zh_tw}.json` `block.create_dragons_plus.fluid_hatch.tooltip.behaviour1` retains only the deposit clause.

2. **`controls-debug-menu` [DEFAULT]**: **仅创造模式可打开生成菜单**
   - `ChassisInteraction.SURVIVAL_STANDARD_CHASSIS_ENABLED = false`; `create:controls` right-click opens the no-confirmation preset spawn screen for all non-nest presets in Creative only.

3. **`lava-over-16-consume` [DEFAULT]**: **消耗（化作沿途烟雾蒸发）**
   - `WaterBucketLavaQuenchMath.CONSUME_WHEN_SOURCE_OVER_16 = true`; Survival consumes water from the bucket or 1 blue ice even when the upstream lava source is `> 16` steps away and evaporates into the sequential smoke + extinguish-sound trail.

4. **`photo-marker-hud` [DEFAULT]**: **仅世界投影“@”符号（同放下望远镜后的标记）**
   - `PhotoOriginHud.GUIDE_WITH_ARROW_AND_DISTANCE = false`; holding `camerapture:picture` in main/off-hand renders only the `2x` world-projected `@` glyph when `RegionLanes.sameRegion` matches, with no off-screen arrow or crosshair distance readout.

5. **`camera-creative-durability` [DEFAULT]**: **创造与生存一致（均按相机内耐久结算，0耐久提示无纸张）**
   - `CameraFilmRules.CREATIVE_BYPASSES_DURABILITY = false`; Creative and Survival both consume 1 camera film durability per shot out of 64 max, start newly crafted cameras at 0 shots, reload via paper right-click in inventory, and display the upstream `no_paper` warning without shooting at 0 remaining shots.

---

# DimBlend Performance Optimization — P0 + P1 + postProcessGeneration Batch Decisions (2026-11-15)

Recorded from `dimblend-perf-p0p1-decisions.json` (3 locked decisions: 2 defaults kept, 1 explicit
user override with own wording). Basis: spark profile `i708Ci2hF3`, a 30-minute TrainTripWorld
travel capture.

1. **`compute_mode` [DEFAULT] (`remote_castawayl`)**: **卸载构建与测试到远端 CASTAWAYL**
   - Gradle builds and tests for this batch run on CASTAWAYL, not on the loaded workstation; the
     worktree only receives source and doc edits.

2. **`sable_scope` [DEFAULT] (`modpack_config_only`)**: **备份并修改整合包 `sable-server.toml`**
   - Set `sub_level_substeps_per_tick = 1` and `solver_iterations = 12` in the modpack's
     `serverconfig/sable-server.toml` (backup first), without touching the `sable` repository
     defaults or its vendored jar. Stock `2 / 18` remains the fallback if a train jitters.
   - In the checklist the same tradeoff is surfaced by `PerfCheck.SABLE_PHYSICS` (informational;
     its button opens the Sable page), whose copy now cites the capture's ~13.5 % of server tick
     time (~3.0 ms/tick) and the ~half saving that `1 / 12` gives.

3. **`third_party_scope` [OVERRIDE / OWN WORDING]**: **严格收敛到 dimblend 仓库，接入调优自查面板**
   - No third-party config file is rewritten behind the user's back (e.g.
     `easy_mob_spawn_control-common.toml`) and no invasive mixin is injected into
     `create_connected`. Instead the three profile-backed findings become checklist steps with
     one-click fixes inside `dimblend-experience`'s Performance Checklist
     (`PerfChecklistScreen` / `PerfCheck`):
     - `PerfCheck.MOB_SPAWN_CAPS` (`mob_spawn_caps`): reads the live
       `MobCategory.MONSTER` / `AMBIENT` / `WATER_AMBIENT` per-chunk caps; when
       `easy_mob_spawn_control` is loaded the fix lowers them through that mod's own
       `CommonConfig.saveSpawnCaps` + `HandleServerAboutToStart.onServerAboutToStart(null)` path
       (`EasyMobSpawnControlBridge`), which sets `MobCategory.max` in memory so
       `SpawnState.canSpawnForCategory` fails in O(1). Its `spawnRates` path is deliberately not
       used: cancelling `FinalizeSpawnEvent` keeps the caps from filling and makes
       `NaturalSpawner.spawnForChunk` (26.2 % of the captured tick, 5.74 ms/tick) worse.
     - `PerfCheck.RANDOM_TICK_SPEED` (`random_tick_speed`): reads the game rule, offers the
       one-click `randomTickSpeed = 3`.
     - `PerfCheck.CHUTE_CONTRAPTION_SCAN` (`chute_contraption_scan`): counts ticking
       `create:chute` / `create:smart_chute` block entities by reflecting
       `Level.blockEntityTickers` (no chunk loads, no Create classes) and advises on the
       create_connected per-tick inventory scan (15.56 s, 0.47 ms/tick in the capture).
     - `PerfCheck.IMMEDIATELY_FAST` (`immediately_fast`, client): recommends the client-side
       batching mod as `INFO`, so it never inflates the warning count.

---

# DimBlend Experience — Batch 1116 Gameplay Decisions (2026-11-16)

Recorded from `dimblend-batch-1116` (`generated: 2026-11-16T05:56:39.750Z`, 3 locked decisions: all 3 explicit user overrides over provisional defaults).

1. **`brew-batch-economy` [OVERRIDE] (`keep_16_yield_quarter`)**: **保留 16 原料槽上限，产出折算为 1/4（16 原料 → 4 份酒）**
   - `TavernBrewingRules.ACTIVE_MODE = EconomyMode.KEEP_16_YIELD_QUARTER` (enforced by `Batch1116Unit2RulesTest#tavernLockedModeKeepsSixteenInputAndCapsOutputAtFour`).
   - Barrel ingredient slot limit stays `16` and JEI/EMI/REI display `16` inputs + `4` fluid buckets → `4` outputs; `BarrelRecipe#assemble` divides stackable ingredient counts by `4` (capped at `4`, with `maxStackSize < 4` ingredients exempt from division; closed barrels matching a real recipe with `< 4` stackable items hold idle via `BarrelBlockEntityMixin` instead of spoiling 4 buckets into Vinegar), and unmatched Vinegar fallback yields `4`.

2. **`catalyst-redstone-block-mode` [OVERRIDE] (`replace_with_crystal_sand`)**: **挖除后仍替换为晶化沙或红水晶苔藓**
   - `CrystalbornCatalystRules.ACTIVE_REPLACE_MODE = ReplaceMode.REPLACE_WITH_CRYSTAL_SAND` (enforced by `Batch1116Unit2RulesTest#crystalbornLockedToReplaceWithCrystalSandAndHasTooltipKey`).
   - When `eternal_starlight:crystalborn_catalyst` is powered with an adjacent `minecraft:redstone_block`, it mines peripheral blocks matching `pos.below()` (never mining `pos.below()` or `pos` itself, and rejecting `crystallized_sand`/`red_crystal_moss_block` as self-replacing templates) and replaces mined positions with `red_crystal_moss_block` / `crystallized_sand`.

3. **`thermolith-mode-control` [OVERRIDE] (`vanilla_ice_break_only_reset`)**: **仅原版冰/熔岩块单向设模式；仅拆掉重放恢复默认**
   - `ThermolithModeRules.ACTIVE_POLICY = InteractionPolicy.VANILLA_ICE_BREAK_ONLY_RESET` (enforced by `ColdSweatBatch1116Test#vanillaIceBreakOnlyResetPolicyIsLockedAndOnlyPlainIceCounts`).
   - Only `minecraft:ice` (`> 30 °C` → `15`, updated from `40 °C` in `batch-1118`) and `minecraft:magma_block` (`< 10 °C` → `15`) set `cold_sweat:thermolith` operating mode without consuming the held block; repeated right-clicks are idempotent and breaking + re-placing restores default `NORMAL` mode.

---

# DimBlend Experience & Dragon Chase — Batch 1118 Gameplay Decisions (2026-11-18)

Recorded from `dimblend-batch-1118` (`11` locked decisions: `9` defaults kept + `2` user overrides):

1. **`thirst-unmatched-edibles` [OVERRIDE] (`strict_rule_only`)**: Only edibles matching the water or fruit rules (`254` items in `thirst_edible_overrides.json`) are added/overridden; unmatched edibles keep YAT's existing config value if present and remain unconfigured otherwise.
2. **`thirst-fruit-drinks-and-dough` (`fruit_drink_3_direct_water`)**: Direct water / stockpot default water / spout tea counts as water (`6` thirst / `8` quenched for drinks, `4` / `5` for foods); fruit-only drinks restore `3` / `4`; fruits & fruit-only foods restore `1` / `1`; dough water does not carry into dry baked bread/cookies.
3. **`canola-compacting-fluid` (`createaddition_seed_oil`)**: `1x kaleidoscope_grilling:canola_seeds` → unheated `create:compacting` → `200 mB createaddition:seed_oil`.
4. **`dirty-water-purity-and-basin` (`purity0_basin_default_block`)**: Reject only `Purity == 0` dirty water across crafting grids, stockpot, teapot, tavern barrel, Copper Tap, and Create Basin (allowing `Purity == 0` into Basin only when its filter or contents match a potion or non-food industrial recipe); handheld rejection shows hotbar `"太脏了 至少先过滤一下"`.
5. **`thermolith-signal-modes` (`all_modes`)**: Ice mode threshold lowered to strictly `> 30 °C`; external neighbor redstone signal suppresses output (`0`), emits red dust particles, and appends tooltip `"通入信号停止工作"` across all 3 modes (`NORMAL`, `ICE`, `MAGMA`), ignoring self-feedback from front-face `RedStoneWireBlock`.
6. **`crystal-car-design` (`entity_sync_with_obsidian_campfire`)**: Keep native `EndCrystal` entity with `hasImpulse = true` server sync + per-frame `ClientSubLevel#renderPose(partialTick)` client lock (`CrystalMountsPayload`), and place zero-damage `dimblend_dragonchase:obsidian_soul_campfire` pedestals beneath crystals.
7. **`brake-and-ender-sounds` (`existing_low_pitch_all_dims`)**: Broadcast Brake Car coupling (`1.0` pitch) and newly latched Ender Brake (`1.0` pitch since the 2026-12-05 user retune — the 2026-11-04 `0.5` down-pitch was reverted, zero speed gate) announcements to all online players across all dimensions. Batch 1204 keeps this decision and splits the assets/events: the coupling keeps the legacy `train_brake.ogg` through the dedicated `brake_car_couple` event, while the ender announcement moves to the `ender_brake` event and the delivered `train_break_ender.ogg` (5.01 s); the ordinary driver brake becomes a consist-level one-shot sustained sound (`train_brake` event, `train_break_normal.ogg` 10.01 s, 4 m/s start / 2 m/s fade, one shot per continuous signal cycle).
8. **`phantom-track-visibility` (`chase_active_only`)**: Force `railways` phantom tracks visible strictly while an Ender Dragon chase is active in `dimblend:rotating` (`PhantomSpriteManagerMixin`).
9. **`end-corruption-boundary` (`no_corrupt_blocks_in_128`)**: Filter `biomesoplenty:end_corruption` → `minecraft:end_highlands` for `|quartZ| <= 35` in `RotatingBiomeSource` so `|z| <= 128` contains zero corrupt blocks.
10. **`dragon-music-trigger-and-loop` (`chase_start_single_loop`)**: Start chase BGM on `ChaseDirector.startChase` (real chase only, not Region-32 prologue), server-roll 1 random track (`0..3`) per phase for single-track looping, and fade out over `16 s` (`320` ticks) on dragon death or removal.
11. **`dragon-music-channel-and-transition` [OVERRIDE] (`records_channel_crossfade_4s`)**: Play chase BGM on `SoundSource.RECORDS` while blocking/stopping `100%` of `SoundSource.MUSIC` until the `16 s` fade-out ends; on first drop strictly `< 50%` HP (`> 0`), execute a `4 s` (`80`-tick) overlapping crossfade from Phase A to Phase B.

---

# DimBlend — Batch 1227 Decisions (2026-12-27)

Recorded from `dimblend-batch-1227-decisions.json` (8 locked decisions: 4 defaults kept + 4 own-wording user refinements; plus unambiguous Pumpjack Crank stress `4 -> 8 SU/RPM`).

1. **`ender_non_sable` [OVERRIDE / OWN WORDING]**: **所有不位于 forceload Sable 上的列车末影物流箱直接红色锁扣，UI 右上角显示“此位置不可用”，并无视其上的频段（独立本地仅可取出容器，不参与同频跨车判定、不暴露频道库存）**
   - `dimblend-blocks` 3-state model: `NORMAL`, `CHANNEL_SPLIT` (`"频道未处于同一列车"`), `UNAVAILABLE_POSITION` (`"此位置不可用"`). Force-load status is evaluated server-side via `ServerSubLevelContainer#collectForceLoadedSubLevels()` with live tick tracking and Create mounted storage parity.
2. **`ender_unloaded` [OVERRIDE / OWN WORDING]**: **强制仅在 forceload Sable 上可用，并保留 `FAIL_CLOSED` 兜底**
   - Unloaded force-loaded records remain conservatively locked (`CHANNEL_SPLIT`) until loaded and proved connected; auto-heals on load.
3. **`ender_readonly` [DEFAULT] (`hide_handler_keep_comparator`)**: **锁定时外部 `IItemHandler` 返回空视图并双向禁止转移，仅保留原版红石比较器**
   - `CHANNEL_SPLIT` keeps vanilla comparator read-only on channel storage while hiding items from Packager / Stock Ticker / Threshold Switch; `UNAVAILABLE_POSITION` ignores frequency (`comparator = 0`).
4. **`smart_gutter_powered` [OVERRIDE / OWN WORDING]**: **智能集水器通电仍发热 + 横向流体储罐仅追加岩浆发热且确保受 `createlowheated` 接管 + 铂流体储罐禁止用作锅炉且装岩浆不发热**
   - `create_connected:fluid_vessel`, `fluid:gutter_outlet`, `fluid:smart_gutter_outlet` join `data/create_cold_sweat/tags/block/fluid_container_block.json` (`replace: false`, `required: false`) with `PoweredGutterHeat` fallback for powered `smart_gutter_outlet`.
   - `BasicBurnerBlockEntity#isValidBlockAbove` accepts `create_connected:fluid_vessel` under `createlowheated`.
   - `createpropulsion:platinum_fluid_tank` is blocked from boiler attachment (`SteamEngineBlock#canAttach`, `WhistleBlock#canSurvive`) and boiler activation (`FluidTankBlockEntity#updateBoilerState`), and excluded from `create_cold_sweat` heat tags.
5. **`deepdark_shader` [DEFAULT] (`nether_effects_full`)**: **深暗区域（`deeperdarker` / `OTHERSIDE` 带）整组并入 `NetherEffects` 并同步裂隙备用光照**
   - Removes `EndEffects` `forceBrightLightmap=true` and End sky, matches native `deeperdarker` Otherside `NetherEffects`, and preserves the 4 Deeper & Darker biome fog colors, rift glow, and time lock.
6. **`sable_dynlight` [DEFAULT] (`implement_default_on`)**: **实施本机玩家 Sable 移动光源镜像 + 限频死区（0.35 格 / 3 tick / 4 tick 跳跃宽限），客户端配置开关默认开启**
   - Client-side `sable && sodiumdynamiclights` guarded plot-space `DynamicLightSource` mirror with clean section teardown on leave/disable/death/disconnect.
7. **`underground_cleanup` [OVERRIDE / OWN WORDING]**: **源头禁止地下切片在 `Y >= 32` 起点生成地表树 + `maybeHas` 快筛逐面清理地下 `Y = 0..95` 失撑地衣与 `biomesoplenty:webbing`（性能优先，不做额外建筑临近原木扫描）**
8. **`track_and_wall_cleanup` [DEFAULT] (`both_standard`)**: **轨道开挖外一格壳体（`chunkZ = -1, 0`）限长清理干燥悬藤链与简单失撑附着物 + 真实区域隔墙处限制自然装饰写入 X 区间**
   - Runs before initial light (`INITIALIZE_LIGHT`), zero extra chunk loads, zero fluid/gravity tick cascades.

---

# DimBlend — Batch 1227 Part 2 & Part 3 Decisions (2026-12-27)

Recorded from `dimblend-batch-1227-p2-decisions.json` (4 locked decisions: 2 defaults kept + 2 explicit user overrides)

1. **`forceload_link_scope` [OVERRIDE] (`force_loaded_closure`)** — 对 `collectForceLoadedSubLevels()` 收集的全部子世界禁用推进，覆盖强加载根、连接车厢和纳入强加载范围的包围盒相交子世界。
2. **`forceload_firefighting_recoil` [DEFAULT] (`block_all_propulsion`)**: **统一重置 `sable:propulsion` 推进组（含鼓风机、分散网、螺旋桨/轴承、6 种 Propulsion 推进器与消防喷射反冲），保留喷水/洗涤/动画/机翼/气球/浮空石/转向架**
3. **`wing_tooltip_scope` [OVERRIDE] (`wings_and_sails_7`)** — 5 件机翼（`createpropulsion:{wing,tempered_wing,copycat_wing,copycat_wing_8,copycat_wing_12}`）以及 `create:white_sail`、`create:sail_frame` 常驻追加灰字提示“用于列车时 车速越快 车厢越轻”。
4. **`bogey_reverse_drive` [DEFAULT] (`by_source`)**: **结构图解按来源分组（所有驱动力归“转向架推进” `#20834F`，制动力归“转向架刹车” `#BA2437`），纯记账不重复施力**
5. **Ponder 思索 (`dimblend-blocks 0.6.0`)**: 复用 `DimBlendBlocksPonderPlugin`，4 入口 6 幕（卸料漏斗 1 幕、卸料仪表 1 幕、列车末影物流箱 2 幕、列车加压管道 2 幕），三语 93 条文案全量对齐。


---

# DimBlend — Batch 1228 Decisions (2026-12-28)

Recorded from `dimblend-batch-1228-decisions.json` (8 locked decisions: 6 defaults kept + 2 user overrides; plus the Item 8 video flicker fix, which needed no decision).

1. **`thruster_1227_conflict` [DEFAULT] (`exempt_thrusters`)**: **强加载列车上仅豁免推进器，恢复推力与图解箭头；鼓风机/螺旋桨/消防喷射反冲继续为 0 推力（延续 1227）**
   - `ForceloadThrustPolicy.EXEMPT_PROPULSION_THRUSTERS = true`: Propulsion thruster impulses are recorded at `SimulatedThrustAdapter` and replayed after the `sable:propulsion` group reset. This narrows Batch 1227 Part 2 decision 2 (`block_all_propulsion`) for thrusters only.
2. **`thruster_bogey_scope` [DEFAULT] (`single_sable`)**: **「物理转向架 ≥ 4」只统计推进器所在的单个 Sable，不累计连挂车厢**
   - `ThrusterMountRules.ACTIVE_BOGEY_SCOPE = SINGLE_SABLE`, `MIN_PHYSICS_BOGEYS = 4`; the Sable must also be force-loaded. Thrusters placed in the world are unrestricted. Counting is shared with the force-load reconciler through `dimblend.api.SableBogeyCounts`.
3. **`thruster_existing_and_types` [OVERRIDE] (`only_2_break_after_grace`)**: **仅限制 `createpropulsion:thruster` 与 `createpropulsion:ion_thruster`；不满足条件（含旧存档存量）时 60 tick 宽限后破坏掉落**
   - `ACTIVE_BLOCK_SCOPE = SURVIVAL_TWO`, `BREAK_EXISTING_ON_TICK = true`, `INVALID_BREAK_GRACE_TICKS = 60`. The creative, vector, liquid vector and creative vector thrusters are deliberately unrestricted; `ALL_SIX` stays available as a tested alternative.
4. **`brass_hand_target` [DEFAULT] (`create_deployer`)**: **「黄铜手」即机械手 `create:deployer`；手持 ≥ 8 时停止从外部收货，< 8 时整批照收（可一次超过 8）**
   - `DeployerRestockRules.EXTERNAL_RESTOCK_STOP_COUNT = 8` applies to item-handler inserts and to package unpacking, which is all-or-nothing (`DeployerUnpackingHandler`).
5. **`asphalt_fix_scope` [DEFAULT] (`carpet_and_cdg`)**: **沥青地毯与 CDG 沥青块/半砖/楼梯一并修复：仅落地加速，空中系数统一归 1.0**
   - `dimblend-blocks` `AsphaltSpeedRules` (`FIX_CDG_ASPHALT_BLOCKS = true`) via `EntityAsphaltSpeedMixin`; on a Sable the block actually underfoot is sampled in carriage coordinates.
6. **`ponder_edit_strategy` [DEFAULT] (`replace_2_append_4`)**: **仅替换小型柴油引擎与电动马达的过时原场景，便携式引擎/蒸汽引擎/分液池/蒸汽笛保留上游原幕并追加新幕**
   - `SupplementPonderPlugin.REPLACE_STALE_UPSTREAM_SCENES = true`; each removed upstream scene is replaced immediately, so no entry is ever left without a scene.
7. **`observer_blaze_ponder_host` [DEFAULT] (`frontlights_and_burner`)**: **观察者烈焰人场景挂在全部 8 种 `dndecor` 探照灯与 `create:blaze_burner` 上，保留 Create 原幕**
   - `SupplementPonderPlugin.REGISTER_OBSERVER_BLAZE_ON_BURNER = true`.
8. **`item_drain_ponder_scope` [OVERRIDE] (`farming_and_conduit`)**: **分液池追加 2 幕：农耕灌溉催熟 + 列车潮涌核心供水**
   - `INCLUDE_ITEM_DRAIN_CONDUIT = true` registers `water/item_drain_conduit` after `water/item_drain_farming`, guarded by `create && sable` because the Train Conduit only works on Sable trains. The schematic uses vanilla and Create blocks only and satisfies `TrainConduitRules` (42 frame blocks, drain directly below, clear 3×3×3 interior, not waterlogged).

**Item 8 — video flicker fix (no decision needed)**: 在 Sable 上起跳时玩家移动光源不再闪灭。Sable drops tracking for about 8 ticks in a plain jump, longer than the old 4-tick grace. `SablePlayerDynamicLightController` now uses a 30-tick jump grace and a 4-block vertical near-carriage margin; landing off the train, leaving the bounds or boarding another Sable still updates the light at once. This supersedes the 4-tick grace in Batch 1227 decision 6 (`sable_dynlight`).

---

# DimBlend Experience — Batch 1228 Power Decisions (2026-12-28)

Recorded from `dimblend-train-power-1228` (`9` locked decisions: `4` explicit user overrides `Q1/Q2/Q3/Q8` + `5` defaults kept `Q4/Q5/Q6/Q7/Q9`; plus the Q9 black-smoke parameter update):

1. **`kinetic_place_scope` [OVERRIDE] (`exempt_creative`)**: **全动力网方块（Create + 全部附属模组），生存模式严格零转速接线，创造模式玩家豁免**
   - `KineticPlacementGuardRules.ACTIVE_SCOPE_MODE = ScopeMode.EXEMPT_CREATIVE` (default was `ALL_KINETICS_EXTERNAL_ONLY`); `KineticPlacementGuard` checks `player.isCreative()` and skips breaking in Creative. Standalone generators, in-place wrench/encasing conversions, Schematicannon and train assembly remain safe.
2. **`clutch_coupling_rule` [OVERRIDE] (`exact_speed_match`)**: **双 0 或同向且同速（`Math.abs(speedA - speedB) < 1e-4f`）才可耦合；`0 & +32`、`+32 & -32`、`+32 & +64` 全部拒绝**
   - `ClutchCouplingRules.ACTIVE_MATCH_MODE = MatchMode.EXACT_SPEED_MATCH` (default was `STRICT_ZERO_OR_SAME_DIR`); `ClutchScenes.java` (`create:clutch` Ponder) adds an extra text step (`text_6`) recommending an Analog Transmission: `建议使用模拟传动器控制列车速度和离合` / `建議使用模擬傳動器控制列車速度與離合` / `Consider using an Analog Transmission to control train speed and clutching.` (`ExperiencePonderContractTest`: 6 texts).
3. **`fuel_cell_power_formula` [OVERRIDE] (`FULL_STRESS_X10` × 50%)**: **保留满应力 ×10 × 折损公式，最终输出再乘 `BALANCE_MULTIPLIER = 0.5D`**
   - `FuelCellRules.formulaMode = FormulaMode.FULL_STRESS_X10`, `FuelCellRules.BALANCE_MULTIPLIER = 0.5D`. Verified at default `FUEL_CELL_EXTRA_LOSS = 0.8`: diesel `14,400 FE/s` (`720 FE/t`), biodiesel/gasoline `10,800 FE/s` (`540 FE/t`), ethanol `5,400 FE/s` (`270 FE/t`), plantoil `4,500 FE/s` (`225 FE/t`). Both runtime `FuelCellCompat.fePerSec` and JEI `FuelCellJeiPlugin` entries use `FuelCellRules.fePerSec` (so `FuelCellJeiCategory` displays the ×0.50 values).
4. **`alternator_regen_decay_and_drain` [DEFAULT LOCKED] (`hold_above_2ms_drain_below`)**: `AlternatorRegenRules.drainMode = HOLD_ABOVE_2MS_DRAIN_BELOW` — mounted Alternator holds stored FE while speed `>= 2 m/s`, drains at `250 FE/t` once below `2 m/s` and not generating.
5. **`alternator_regen_power_curve` [DEFAULT LOCKED] (`native_rpm_256_max`)**: `AlternatorRegenRules.powerMode = NATIVE_RPM_256_MAX` — native CCA 0–256 RPM curve (up to `7,200 FE/s`), zero mechanical stress, shaft visually spins with regen RPM.
6. **`solar_panel_schedule_and_sky` [DEFAULT LOCKED] (`clock_24h_glass_ok`)**: 24-hour clock `08:00–16:00` active (morning/afternoon 50%, noon 100%; 06–08 & 16–18 `0%`; rain/snow `×50%`; Aether 150%; Twilight/Starlight 25%), transparent glass skylights do not block sunlight.
7. **`isotope_gen_output_rate` [DEFAULT LOCKED] (`2000_fe_s`)**: Isotope Generator rated output `2,000 FE/s` (`100 FE/t`, fills 100K FE in 50 s); works only in Nether/End/Voidscape zones.
8. **`isotope_cold_cap` [OVERRIDE] (`high_200f_log` / `HIGH_200F_LOG`)**: **非工作区同位素发电机 27 格寒气改为 `-200°F` 反相岩浆级对数封顶**
   - `IsotopeGeneratorHeat.mode = IsotopeColdCapMode.HIGH_200F_LOG` (default was `NATIVE_50F`) for `dimblend_blocks:isotope_generator` and `isotope_generator_structural` when `active == false`: per-block temperature `-25°F` (`-25.0/45.0 MC`), range `7.0`, `fade = true`, `logarithmic = true`, `minEffect = -200°F` (`-200.0/45.0 MC`), `maxEffect = +200°F` (`+200.0/45.0 MC`), `minTemp = -Infinity`, `maxTemp = (400 - 32)/45.0`.
9. **`fuel_cell_identity_note` [DEFAULT LOCKED] (`keep_base_faces`) + smoke params updated**: **保留顶/底取电、四周进油的接口布局；激活黑烟改用 `UnvisitedLootParticles` 精确参数**
   - `FuelCellRules.faceMode = FaceMode.KEEP_BASE_FACES`.
   - Active Fuel Cell black smoke: cooldown/interval `20` ticks (`UnvisitedLootParticleRules.CONTAINER_COOLDOWN_TICKS`), count `10` per pulse (`PARTICLES_PER_PULSE`), centered on `pos.getCenter()` with Gaussian spread `1.25 / 3.0` (`GAUSSIAN_SPREAD`) on X/Y/Z, speed `0.0D`, type `ParticleTypes.SMOKE`, view radius `24.0` (`VIEW_RADIUS`); on a Sable sublevel the center is projected to world coordinates via `SableWorldPosition.project` before sending so smoke surrounds the moving block without plot-collision kicks.
