# DimBlend 生成规则（北极星文档）

> 本文档是维度拼接生成规则的**目标规格（north star）**。所有世界生成相关的
> 开发、重构与验收都以此为准；实现进度直接勾选对应条目。
> 区域（region）= 沿 X 轴宽度 **2048** 格的生成带。

## 一、区域布局规则

### 1.1 固定区域

每个区域宽度 2048。正负两侧镜像同一序列。

| 区域 | 纬度类型 |
|---|---|
| 0 | 出生点 · 地表 |
| 1 | 地表 |
| 2 | 地下 |
| 3 | 地表 |
| 4 | 地表 |
| 5 | 地下 |
| 6 | 地下 |
| 7 | 地狱 |
| 8 | 地表 |
| 9 | 地表 |
| 10 | 地下 |
| 11 | 地狱 |
| 12 | 地狱 |
| 13 | 地下 |
| 14 | 地表 |
| 15 | 地表 |
| 16 | 天域 |
| 17 | 暮色 |
| 18 | 星光 |
| 19 | 深暗 |
| 20–21 | 地表 |
| 22–31 | 随机（见 1.2） |
| 32 | 末地 |
| 33 | 深渊 |
| 34 以上 | 随机（见 1.2） |

### 1.2 随机区域

| 区域范围 | 随机池 |
|---|---|
| 22–31 | 以上纬度（0–21 已出现的类型：地表 / 地下 / 地狱 / 天域 / 暮色 / 星光 / 深暗；不含末地、深渊） |
| 34 以上 | 全纬度随机：全部纬度（含末地、深渊） |

### 1.3 随机约束

- **随机区段**的非地表 delegate 不得与相邻区相同（含 31|32、34|33，负侧对称）。固定 0–21 仍允许连续同类型（如 8/9 地表、14/15 地表、20/21 地表、5/6 地下、11/12 地狱）。
- 随机区地表不得孤立，且**最多连续 2 格**（硬上限）：随机段恒为两连——开段格抽中地表后，下一格强制沿用同一地表 delegate 收尾、不再抽签；再下一格的靠内两格已是地表，地表直接退出抽签，所以随机区不会出现三连（出生点固定 `-1, 0, 1` 是北星剧本特例，不归上限管）。`20|21` 为固定地表两连，因此 `22` 永远不能抽到地表（不会长成 20-21-22 三连，站在 21 时前方按随机抽选显示「未知」）；站在 20 时前方 21 是固定剧本，显示「前方到达：地表」。随机段可跨远窗边界（49|50 及负侧对称）。31 与 −31 不能新开一段，因为向外是固定末地，接不上；30|31 作为一段的结尾合法。
- 地表具有 **2 倍随机权重**。权重只作用于新开一段的那一次抽签；用来凑满两格的下一格直接沿用同一地表 delegate，不再抽签。
- 每个随机窗口内，当前池里的**每一种地形**（按 delegate，暮色/星光/天域等分开计）至少出现一次：22–31（中窗 10 格，池为 1.2 的 7 种以上纬度，最低代价 8 格 = 6 个非地表格 + 地表两连 2 格，余 2 格），以及 34 起每 16 区一段（池为全纬度）。正负两侧窗口独立保底。
- 保底按代价强制，不回溯。未出现的非地表每个占 1 格；未出现的地表占 2 格（能接上窗外已有地表时占 1 格；窗内只剩 1 格且向外仍是随机区时占 1 格，另一格跨到下一窗；中窗首格 22 因 `20|21` 已两连被上限禁止，代价记 0）。剩余格数 ≤ 总代价时只在未出现种类里抽；新开地表还要求扣掉 2 格后仍装得下所有未出现非地表。窗口比最低代价宽（中窗 10 ≥ 8，余 2；远窗 16 ≥ 10，含 mod 纬度 16 ≥ 11），不会抽到死结。
- 布局算法变更不会重写已生成 chunk。继续探索旧世界会在新旧交界处错位；全图一致需要新世界。

## 二、全局规则

- [x] 矿石以矿堆为计，数量减半，每堆规模不变（`OrePileRules`：劫持 `ConfiguredFeature.place`，对矿物 `OreConfiguration` 堆 50% 取消；`size` 不改，门控 RNG 与塑形 RNG 分离）
- [x] 每次尝试生成矿物时 50% 概率整堆替换为安山岩（存活堆再掷一次，目标 RuleTest / size / 暴露丢弃率保持原样）
- [x] 轨道硬度和基岩一样（等效实现：挖掘进度归零 + 破坏/扳手事件取消 + 防爆，见 `CorridorTrackProtector` / `BlockBehaviourMixin`）
- [ ] 取消轨道碰撞箱
- [x] 阻止玩家用扳手拆除轨道（Create 扳手与手拆同走 `BlockEvent.BreakEvent`，一并取消；创造模式放行，同基岩）
- [x] 每个区域之间生成隔墙（`RegionBoundaryWall`：不同 `laneName` 边界整列墙；同名边界保持开放，如连续地表 0/1、连续地下 5/6。mod 纬度按具体名区分，暮色/星光/天域等相邻仍建墙。墙体生存不可挖、抗爆、原版活塞推不动，创造手拆放行，同基岩/轨道；谓词含边界列，不误伤末地带 BOP End Corruption 的 `null_block` 树干。见 `RegionBoundaryWallProtector` / `BlockBehaviourMixin`）
- [x] 有墙边界两侧各 16 chunk 禁结构/建筑类 feature（`RegionBoundaryNoStructureZone`：与走廊同宽；仅 `laneName` 不同的隔墙两侧生效，同名连续带如地表 0/1、地下 5/6 无墙不禁。结构 start 按 origin/AABB 丢弃，`BuildingLikeFeatures` 同步驱散）
- [x] rotating 的生物群系装饰不因特征索引 `-1` 中断区块（`ChunkGeneratorDecorationMixin` → `BiomeDecoration`：3×3 只采样本 band 的群系；`FeatureSorter` 按 equals 去重、原版按引用查表，对不上时 `FeatureIndex` 用 equals 回退，仍没有则跳过该特征。其它维度仍走原版方法）
- [x] 轨道洞穴大小的区域填充「折越门」方块，覆盖铁轨和地基（`WarpGateBlock` 填充走廊截面，含轨道与路基格）
- [x] 折越门对未授权实体是墙、对 Sable（含列车）是空气（`WarpGateBlock.getCollisionShape` 按 CollisionContext 分流；生存玩家需站在 Sable 结构上，创造/旁观/Create 车厢放行；`WarpGatePassageGuard` 只处理卡进门板）
- [x] 折越门不生成光柱、不跑方块实体 ticker（2026-12-03）：`WarpGateBlock#getTicker` 两端恒 `null`，`WarpGateBlockEntity#isSpawning/isCoolingDown` 恒 `false`。原版谓词是 `age < 200`，停掉 ticker 后 `age` 永远冻结在 0，只在 ticker 上改会变成永久品红光柱；所以两个谓词必须硬返回 false。星空方块实体渲染/面剔除/粒子/亮度/门体碰撞/传送入口/旧 NBT 全保留，原版末地折跃门照旧走 `EndGatewayBlock#getTicker`。回归 `WarpGateBlockTest`
- [x] 走廊拱洞外 1 格壳内流体替换为玻璃（`OakTrackCorridor.sealVaultShell` / `glassForFluid`：与拱洞空气相邻的流体格全部玻璃化，含顶部 dy=maxDy+1；水/岩浆用蓝/红染色玻璃，其余流体用普通玻璃；不替换路基（Y=63）及以下）
- [x] 起始站场（`StationDepot`）延后到全部 3×3 邻区 `FEATURES` 完成后于 `INITIALIZE_LIGHT` 头部再次清腔与复写（`StationDepotChunkStatusTasksMixin` + `StationDepot.placeLoadedDepotNeighbors`），并在 `ConfiguredFeature.place` 对 `|z| ≤ 15` 站场全宽退让树/巨型菌类起点、清理残余方块实体及顶棚上方失去支撑的竹子等竖直茎秆类植物，杜绝邻区装饰回写站场内部（仅影响新生成区块）
- [x] 左下角物品栏左侧显示当前区域序号 + 以玩家当前位置为准的行进进度（`BandProgressHud`：护甲行上方的进度条，区域序号居中，`BandInfoSync` 推送 band_size；生存/冒险/创造显示，旁观隐藏）
- [x] 进度条正上方再挂两行居中文字（2026-10-23）：上「当前区域编号-区域名」、下「前方到达：…」；区域名映射 地表/地下/下界/天域/暮色/星光/末地/深暗/虚空（`BandLaneNames`，不识别的 mod 区域兜底「异界」）。「前方」只按位置取远离出生点一格（0→+1、负→-1、正→+1），与移动方向无关；下一格是固定剧本（0-21/32/33）或刚开地表连段的强制收尾格 → 显示具体名，随机抽选 → 生存/冒险显示「未知」（`BandLaneAssigner.scriptedOutwardDelegate`，随机结果不下发）；**2026-11-02 起创造模式对随机抽选也下发真实区域名**（`BandLaneSync.nextLaneAt`），去重 key 带上创造标志以便原地切模式重发；`BandLaneSync` 按区域变化推送 当前lane+下一lane。白线（列车标记）同日改为服务端判定：只认有 force-load 票据、包围盒中心 |z|≤7、且与玩家距离 ≤320 格的 sable，走 `BandTrainPayload` 下发，客户端保留最后一次结果

- [x] 区域强制改道与荒岛（2026-11-13，末影龙追逐）：外部模组经 `RegionOverrides.forceLane` 把 34 号及以后的正向随机区写成 `END_BARREN`（脚本区 32/33 与负侧一律拒绝），覆盖表存主世界 `dimblend_region_overrides`（`RegionOverrideStore`：不可变表 + volatile 引用，worldgen 线程无锁读；主世界 `LevelEvent.Load` 时读入——它在 `createLevels` 里早于其它维度构造与 `prepareLevels`，见 `MinecraftServer.java:375`；`ServerStoppedEvent` 清空）。生效点只有一处：`BandLayout.delegateIndex`（无 layout 时的 `fixedDelegateIndex` 同样处理）把该区解析到第一个末地 delegate，于是隔墙/折越门（`sameLaneAcrossBoundary`）、禁结构带、`BandLaneSync` 的区域名、站场与奖励车厢的区域查询全部看到「末地」，末地↔末地边界不建墙；`scriptedOutwardLaneName` 对已强制的前方区直接返回 `end`，`BandLaneSync` 去重 key 带本区/前方区强制位，玩家原地不动也会重发。区块本体（`BarrenRegionGeneration` + `RotatingChunkGenerator`）：地形走末地噪声（末地石荒岛），`createBiomes` 后整块群系调色板改为 `minecraft:end_barrens`，跳过 delegate 的 `applyBiomeDecoration`/`createStructures`/`createReferences`/`spawnOriginalMobs`（原版结构件就在 decoration 里落地），`RotatingBiomeSource.getNoiseBiome` 对强制区也一律回 `end_barrens`（结构定位、刷怪判定与未生成区块的查询看不到末地高地），走廊的轨道/拱洞/玻璃壳/隔墙/折越门由 `OakTrackCorridor`/`RegionBoundaryWall` 照旧写。只影响覆盖写入之后生成的区块，已生成的荒岛永久保留

## 三、分纬度规则

### 地表（Overworld）

- [x] 生成轨道：**桦木宽轨**，有路基（`CorridorTrackProfile.SURFACE`）
- [x] 时间恢复正常流逝
- [x] 天气走原版（全维度唯一保留天气的 band；除地表外所有 band 一律锁定晴，机制见「地下」条目）
- [x] 世界时钟与主世界共享且可写（2026-10-23 修订）：`RotatingLevelData.setDayTime` 穿透写主世界 PrimaryLevelData——原版 `DerivedLevelData` 该 setter 为空，曾致 rotating 睡觉跳夜静默失效；rotating 自身不会叠速——`MinecraftServer.createLevels` 以 `tickTime=false` 构造非主世界维度，`ServerLevel.tickTime()` 体不执行，共享时钟推进完全来自主世界自身逐 tick 自增。`/time add` 对全维度做相对写，rotating 穿透会与主世界回声叠成 +2X，由 `TimeCommandMixin` 跳过 rotating 那一笔（`/time set` 绝对幂等写不受影响）。地表 band 时间不锁，睡觉跳夜、`/time` 在 rotating 由此生效（写的就是共享时钟，主世界同步到早晨）
- [x] 地表 band 不再切深度（`OverworldSlice.SURFACE`：源 Y-64–320，offset 0，无顶/底封）；Y≤32 的石头/深板岩恒替换为磐石，Y=33..35 四层窄过渡按纯坐标哈希渐变（75%/50%/25%），Y≥36 纯石头（仅 `STONE`/`DEEPSLATE`，空气/流体/矿石/结构保留，洞穴仍可走；仅影响新生成区块）
- [x] 地表 lane 全部矿种参与抽取，五种以外改产绿宝石（2026-11-02 用户口径）：删掉旧的地表白名单早退，红石/钻石/青金石/绿宝石/铂金等全部进入抽签；50% 取消 / 25% 原矿 / 25% 安山岩不变；煤/铜/铁/金/锌以外的矿堆在「保留原矿」那一支整堆换绿宝石矿，变体按原方块选深板岩/石头（`size` 与暴露丢弃率原样）。结果是钻石/红石/青金石/铂金在地表 lane 不再以本体出现；锌仍走 `c:ores/zinc` + 方块 id 兜底；其它 lane 行为不变。只影响新生成区块
- [x] 取消晶洞类 feature（地表 lane 在 `ConfiguredFeature.place` 拦截 `GeodeConfiguration`，原版紫水晶及走同一配置的模组晶洞一并取消；地下及其它 lane 不拦）

### 地下（Underground）

- [x] 生成轨道：**深色橡木宽轨**，有路基（`CorridorTrackProfile.UNDERGROUND`）
- [x] 时间锁定 18000
- [x] 天空套用下界 Effects（与下界相同：`ClientBandLane.netherSky()` → `NetherEffects`：`SkyType.NONE` / 浓雾 / constantAmbientLight）
- [x] 天气锁定晴（rotating 使用独立可写的天气数据，保存到主世界 `data/dimblend_rotating_weather.dat`，不修改主世界天气；原版自定义维度的 `DerivedLevelData` 天气 setter 为空，不能直接用来锁天。天气循环开始前与 level-tick 结束后扫全维度玩家，有一人在非地表 band 就全维度转晴，并清零服务端雨雷强度、向本维度客户端同步停雨和零强度。锁定时跳过原版天气循环；空 level 只冻结不清空（2026-10-22 修订）：跳过天气循环、计时器不走，但雨状态保留——重生/退存档再回来后雨照常继续，不再被销毁。多玩家互顶不考虑。回地表后不恢复旧雨：转晴不走 `setWeatherParameters(6000,…)`——原版晴天倒计时期间雨/雷计时器被钉在 1，倒计时归零后的下一 tick 雨+雷双双强制开启，等于每次清场 5 分钟后必排一场雷阵雨；改为按原版 RAIN_DELAY/THUNDER_DELAY 区间（12000–180000 tick）各自重掷延迟后由原版循环重起。见 `ServerGlobalWeatherLock` / `RotatingLevelData`）
- [x] 将地下全部生物群系显示为「地下」（显示层方案：Biome Notifier 兼容 mixin 给群系名追加「地下」后缀，如 平原 → 平原地下；未装 Biome Notifier 时无此提示，真实 id 不变）
- [x] 地下带顶封（`OverworldSlice.UNDERGROUND`，`sealY = 96`）不再是全基岩：**y=96 整层 100% 磐石**（零基岩、零空气，顶棚仍封闭），其下实心非流体方块按纯坐标 SplitMix64 哈希仿原版下界顶部基岩做五层向下散落渐变——y=95 80%、y=94 60%、y=93 40%、y=92 20%，y≤91 不动；底封 y=−1 仍是基岩。`sealedState` 同时驱动区块方块与基柱/高度查询，仅影响新生成区块（旧区块维持原基岩顶封）。见 `SlicedOverworldChunkGenerator#undergroundCeilingPanshiChance` / `isUndergroundCeilingPanshiAt`

### 下界（Nether）

- [x] 生成轨道：**黑石宽轨**，3 格宽黑石路基（`CorridorTrackProfile.NETHER` = `minecraft:blackstone` + 宽度 3（半宽 1），写在 Y=63、z −1..+1；2026-11-02 用户口径，此前为「无路基」）
- [x] 时间锁定 18000
- [x] 天空套用下界 Effects（`ClientBandLane.netherSky()` → `NetherEffects`：`SkyType.NONE` / 浓雾 / constantAmbientLight；与地下相同）
- [x] 天气锁定晴
- [x] 阻止下界生物僵尸化（dimension_type 全局 `piglin_safe: true`；Voidscape `voidscape:nether` 刷怪表直接刷僵尸猪灵/僵尸疣猪兽，rotating 里在 finalizeSpawn 换成猪灵/疣猪兽）

### 末地（End）

- [x] 生成轨道：**幻纱宽轨**，无路基（`CorridorTrackProfile.END`）
- [x] 时间锁定 18000（末地/星光/深渊取「时间锁定」备选；客户端按玩家锁定，服务端世界时间照流）
- [x] 天气锁定晴
- [x] 恢复末地天空（`RotatingDimensionEffects`：玩家 `endSky` 纬度（end / deeperdarker）时 `SkyType.END`，原版画 `end_sky.png`，无主世界日月星；雾色/无云/forceBrightLightmap 对齐 `EndEffects`。地下/下界改走 `netherSky` → `NetherEffects`。18000 锁只管昼夜读数，不管天空盒。voidscape 走自己的 shader，见下）
- [x] 服务端刷怪按纬度锁夜（`NaturalSpawner` 推 `ServerBandTime`，`getSkyDarken` 按 18000 计算；末影人不会因全局白天补不上而消失。岛面仍有 skylight，密度接近主世界夜晚而非原版末地无天空光）
- [x] 远端末地带恢复生成岛屿（原版 `DensityFunctions$EndIslandDensityFunction.getHeightValue` 用 **int** 计算 `(blockX/8)² + (blockZ/8)²`，平方和在欧氏距离 **370,728** 格处溢出为负 → `Mth.sqrt(NaN)` → NaN 穿过 clamp/max 进最终密度 → `density > 0` 恒假，整列全空气。rotating 的末地 delegate 用维度绝对 X 采样，走廊 Z≈0 处 **region ≥ 181（X ≥ 370,728）** 的末地带整带纯虚空（群系照常是 end_midlands），即「420k 末地带没有岛」。修复：`EndIslandHeight`（long 平方和的逐行复刻）+ `EndIslandDensityFunctionMixin` 头部接管 `compute`。安全范围内与原版逐位一致（dev server 同种子前后采样 region 32 完全相同），溢出阈值之外岛屿按原噪声单元照常出现（region 190：min/mean/max 0/0/0 → 0/16/63；region 207：0/0/0 → 0/26/65，chunk 实测 y30-50 全末地石 + 走廊幻纱轨正常）。副作用声明：原版 `minecraft:the_end` 自身 370k 外也从虚空恢复为岛屿——数学上同样正确。**已生成过的虚空 chunk 不会自我修复**：旧世界远端末地带需删 region 文件重生成（purge 会自然清掉远端）或只探索新末地带。回归测试 `EndIslandHeightTest`）

### 暮色（Twilight Forest）

- [x] 生成轨道：**标准宽轨**，有路基（`CorridorTrackProfile.TWILIGHT`）
- [x] 时间锁定 12950–13050（对齐 TF 1.21.1 `fixed_time: 13000` 的永暮亮度；区间内缓慢随机游移。不可用 12600–12700：那一段仍在日落亮侧，lightmap 约为 13000 的 1.5 倍，地形会看起来像白天）
- [x] 天气锁定晴（粗暴全局转晴，机制见「地下」条目）
- [x] 恢复生物群系 shader（`dimblend:rotating` 自定义 DimensionSpecialEffects：相机所在群系属于 twilightforest 时逐帧切到 TF 委托——永暮星空/无日月晚霞/TF 雾色曲线/低空与黑森林浓雾；`TwilightBandFog` 只移植 1.21.1 FogHandler 的雾距平滑，不二次乘 dusk 雾色。极光 sheet 与 `isFoggyAt` 的绝对 Y 随 +64 抬升）

### 星光（Eternal Starlight）

- [x] 生成轨道：**标准宽轨**，1 格宽路基（`CorridorTrackProfile.STARLIGHT` = `eternal_starlight:chiseled_voidstone` + 宽度 1，只写 Y=63、z=0 一格；2026-12-04 起新生成铺雕纹虚空石，此前为 `eternal_starlight:polished_voidstone`）
  - 旧路基保留：`OakTrackCorridor.placeLoadedVaultNeighbors` 的 3×3 邻块重刻给 `writeFoundation` 传保留标志，逐格先读这块 `ChunkAccess#getBlockState`（不 `getChunk`、不触发未生成区块加载），既有磨制虚空石原样跳过；首轮生成、mirage 与其它 lane 照新材质写。因此已生成的星光区块不会因为邻块重刻被换成雕纹虚空石
- [x] 时间锁定 14000（取「时间锁定」备选；只管昼夜读数，不管天体位置）
- [x] 天气锁定晴（只锁原版雨/雷；ES 自有 `Weathers` 由 `StarlightWeatherController` 单独驱动，两者不互写状态）
- [x] 恢复星光天空（`RotatingDimensionEffects`：相机所在群系属于 eternal_starlight 时委托 `ESSkyRenderer`——死星/自定义星场/`SkyType.NONE`/云高 160；ES 天空把死星钉在 12500，与 14000 时间锁解耦）
- [x] 死星（大月亮）不被 ES 天气遮挡（2026-12-03）：`ESSkyRendererMixin` 只包 `ESSkyRenderer#renderSky` 的第 3 次 `RenderSystem.setShaderColor`（ordinal 2，0.9.0 jar 字节码 525，紧接 `DEAD_STAR_LOCATION` 绑定；前两次分别是天空底色和日出光晕颜色），rotating 强制 alpha=1.0，其它维度原样透传，结束处的亮度恢复仍走原逻辑。ES 把天气当天空遮挡：`ClientWeatherState.weather != null` 时 `levelTarget` 被拉到 1，死星 alpha 取 `1 - rainLevel` 变 0；星场 alpha 固定 1 所以「星星还在、月亮没了」。不再从 rotating 写 `ClientWeatherState`，也不依赖改原版雨量（它会随其它维度的雨/晴包变化，不能作为判据）。`require=1/allow=1`，ES 方法签名变了会直接加载失败而不是静默失效
- [x] 星光流星雨改走独立可选 payload（2026-12-03）：`StarlightWeatherPayload`（`dimblend:starlight_weather`，单 BOOL `meteorActive`，`registrar.optional()` 注册，核心注册版本仍 4）。服务端 `StarlightWeatherController` 用 `WeakHashMap<ServerLevel, Boolean>` 去重，首 tick/值变化/每 200 tick 发本维度 `players()`，登录/换维度/重生由 `CorePlayerSync` 在 `ModList` ES 守卫下 `pushBaseline`（晴天也发显式 false）；`NetworkRegistry.hasChannel` 跳过没协商该通道的客户端。客户端 `StarlightWeatherClient` 只把 flag 绑当前 rotating `ClientLevel` 对象（换对象即失效），`tick()` 在正常 tick/未暂停/`StarlightBand.isStarlightPos` 门后调 `EternalStarlight.getClientHelper().handleMeteorShowerClientTick()`（0.9.0 jar 的虚方法名，源码 HEAD 已改名 `meteorShowerClientTick`；落到 `ClientSideHelper` 实现，仍是每 20 tick 在相机旁生成 METEOR 粒子），不再碰 `ClientWeatherState`。离开 rotating 或真实星光维度（以及断线）才清 `ClientWeatherState.weather/oldLevel/level/levelTarget`，进场的新原生包不会被误清
- [x] ES 天气存档按维度天然独立（2026-12-03 取证，纠正 R5 的 D-1 结论）：1.21.1 `ServerLevel#getDataStorage()` 返回本维度 `ServerChunkCache#getDataStorage()`，`DimensionDataStorage` 由 `getDimensionPath(level.dimension()).resolve("data")` 构造（`ServerLevel.java:1305-1307`、`ServerChunkCache.java:85-87`），而 `DimensionType#getStorageFolder` 把 mod 维度映射到 `dimensions/<namespace>/<path>`（`DimensionType.java:152-160`）——rotating 的 `weathers.dat` 在 `dimensions/dimblend/rotating/data/`，真实星光在 `dimensions/eternal_starlight/starlight/data/`，互不覆盖；`"weathers"` 键与旧存档继续沿用（`ESWeatherUtil.getOrCreateWeathers` 的 `computeIfAbsent(..., "weathers")`）
- [x] 阻止星光传送门结构生成（覆写 5 个 `eternal_starlight:has_portal_ruins_*` 群系 tag 为空，见 `docs/starlight-portal-structure.md`）

### 深暗（Deeper & Darker Otherside）

- [x] 生成轨道：**乌木列车宽轨**（`railways:track_byg_ebony_wide`），1 格宽路基（`CorridorTrackProfile.OTHERSIDE` = `minecraft:polished_deepslate` + 宽度 1，只写 Y=63、z=0 一格；2026-11-02 用户口径，此前为「无路基」；2026-12-25 起轨道由标准宽轨换为乌木列车宽轨，仅影响新生成区块）
  - BYG 缺席回退：`railways:track_byg_ebony_wide` 由 Steam 'n' Rails 的 `BygTrackCompat` 仅在加载 `biomeswevegone`（BYG）时注册；缺 BYG 的 dev / GameTest / 裁包环境里 `CorridorTrackProfile.resolveTrackId` 回退写 `railways:track_create_andesite_wide`（标准宽轨），`OakTrackCorridor.trackBlock` 每个 lane 只打一条 warn 日志；连回退 id 也缺失才抛错
  - 旧区块只读兼容：已生成的深暗区块里仍是 `railways:track_create_andesite_wide`，`CorridorTrackProfile.matchesGeneratedTrackId` 同时接受乌木宽轨与旧安山岩宽轨；`CorridorRails.isGeneratedTrack`、底盘放置/校验与客户端 `ChassisClientTrackRule` 均按此判定，`OakTrackCorridor.placeLoadedVaultNeighbors` 的 3×3 邻块重刻也保留旧轨道（`preservesLegacyTrack`），不重写已生成区块
- [x] 时间锁定 18000
- [x] 天空套用末地天空盒（与末地相同：`ClientBandLane.endSky()` → `SkyType.END` / `end_sky.png`；地下/下界已改走 `netherSky`）
- [x] 天气锁定晴

### 天域（Aether Skylands）

- [x] 生成轨道：**无枕木宽轨**，无路基（`CorridorTrackProfile.AETHER`）
- [x] 时间锁定 4000
- [x] 天气锁定晴

### 深渊（Voidscape）

- [x] 生成轨道：**无枕木宽轨**，无路基（`CorridorTrackProfile.VOIDSCAPE`）
- [x] 恢复 Voidscape shader（`RotatingDimensionEffects` 在 voidscape lane 委托 `voidscape:void` 的 `DimensionSpecialEffects` / `VoidSkyRenderer`）；时间锁定 18000 只管昼夜读数。`isInVoidDimension` 经 mixin 把 rotating 深渊 lane 视作虚空（光照/雾/灌注/刷怪/生物死亡掉落）；玩家死亡旁路 Voidscape 的虚空救援（取消死亡+10% 血传送回重生点），掉虚空与原版维度一致正常死亡
- [x] 深渊带按 Voidscape 自己的规则生成虚空水晶矿与以太果（Voidscape 1.9.588 `event.VoidicCrystalOreGenerator` / `event.EtherealPlantGenerator`：`PlayerTickEvent.Post`、非旁观、`tickCount % 30 == 0`、20% 概率，在玩家 ±32 的随机点取样；矿要求该格正好是 `minecraft:bedrock` 默认态才换成 `voidscape:voidic_crystal_ore`，jar 的 `data/voidscape/worldgen/` 里没有对应 feature，这条生成器是唯一来源）。生效依赖上一条的 lane 身份（`LevelUtilMixin` + `VoidscapeBand` 位置栈，`PlayerTickEvent` Pre@HIGH / Post@LOWEST 配对）：rotating 里取样点不在深渊 lane（`VoidscapeBand.isVoidscapePos` 按 X 查 `BandLayout`）就不写，`VoidicCrystalOreGeneratorMixin` / `EtherealPlantGeneratorMixin` 在 `setBlockAndUpdate` 上拦截，否则相邻带的基岩也会被换成水晶矿。挖掉的矿经 `TransformOnBreakBlock.onDestroyedByPlayer` 回基岩（走 `Level.setBlock`，不经该 wrap），深渊带里站着不动会持续长。**未实机验证**：判据是深渊带 region 33（x 67584–69632 → `r.132`–`r.135`）的 region palette 出现 `voidscape:voidic_crystal_ore`；现有存档最远只到 `r.53`，还没到过深渊带，盘上无证据。
- [x] 天空光恒为 0（真维度 `has_skylight: false`：光引擎没有天空层，读恒 0、也没有天光数据可存。rotating 必须给其它 lane 保留天空层，故按 X 列屏蔽：深渊 lane 内 `SkyLightSectionStorage.getLightValue` 读 0，`LayerLightSectionStorage.getDataLayerData` 交回全 0 空天光层——存档不写 `SkyLight`、光照包按「空层」发（客户端排队全 0 层），Sodium 等直读数据层的消费者同样读 0（返回 null 会被 Sodium 当成天空光 15，反而把洞穴/岛内照亮）；方块光与其它 lane 不受影响。随之与真维度一致：深渊带地表亮度、刷怪暗度、作物不再靠天光生长、岛面不再日晒。末地带仍按「末地」条目显式保留 skylight）
- [x] 天气锁定晴
- [x] 下界层疣猪落地刷怪：原版疣猪兽无 SpawnPlacements（NO_RESTRICTIONS），3D 群系柱半空刷出后会被换成疣猪从天上掉；rotating 里 SpawnPlacementCheck 要求 ON_GROUND，对齐 Voidscape 自己维度的 PositionCheck
- [x] 地形相对原维度下移 64（`dimblend:y_shifted` 包 `voidscape:void`，`y_offset: -64`；走廊仍在 Y=64，相对岛面抬高 64。密度/群系走与暮色相同的 `YShiftedDensity`，保留 Voidscape 自己的 chunk generator。**Y 平移必须落在 `minecraft:interpolated` 标记之下**：`YShiftedNoiseSettings.shifted` 只给不含 interpolated 子树的节点包 `YShiftedDensity`——包装在插值标记之上时，`NoiseChunk` 的 `NoiseInterpolator` 收到的是移位委托 context（≠ NoiseChunk），走 `noiseFiller.compute` 原始路径，角点三线性插值被整体旁路，岛形变成逐块原始噪声、与原维度完全不同。同种子同区 band vs `voidscape:void` 逐格对比（同一 forceload 区块带 z∈[18,27]（block Z 288–447）内抽样 9 对 chunk：x=2563/2568/2573 × z=19/20/23，结构起点均为 0）：修复前每 chunk 失配 1.0-2.3 万格；修复后岛形逐格对齐，失配降至 145-4738 格且全部是表面材质/装饰patch 级（bedrock↔null_black/holystone 互换），无轮廓差异。幂等判定同步改为全树扫描（`existingShiftOffset`），旧世界按叶包裹形态落盘后重载仍命中早退）
- [x] 残余差异声明（非 y-shift 缺陷）：同种子重复生成 `voidscape:void` 自身，群系层边界（layerBottomDownwardsStart/sliceBottom/sliceTop/layerTopUpwardsStart 的 ±2 合并窗）附近每 chunk 仍有 0-25 个群系 quart 抖动——`LayeredBiomeProvider` 的 `layerMergeRandom` 共享实例与 `LazyArea` 缓存非线程安全，并发填充 chunk 时两次生成结果即不同（对照实验：void 维度 run1 vs run2 biome quart 失配 0-25/块失配 0-37）。深渊带 vs 真维度对比里看到的表面材质差异（表面规则经 `biomeManager::getBiome` 实时重查群系源，同样命中该竞态）与矿簇/植被 patch 差异同源；band 侧另有装饰行下探到世界底的流体池与顶部 8 条额外装饰行带来的少量多余 patch（见反尖塔条目同族的绝对 Y 约定）
- [x] 反尖塔恢复生成（`SpireFeature.checkForRoom` 的 `p.getY() <= 0` 是 Voidscape 自己维度的世界底；地形下移 64 后反尖塔层（群系界 Y32 → 平移后 Y-32，向下到世界底）整层落在 Y<0，原判定在候选列的第一个方块就返回 false，深渊带里一根都不长。`SpireFeatureMixin` 改按 `level.getMinBuildHeight()` 判定：原维度世界底仍是 0、逐位不变；rotating 里世界底是 -64，反尖塔重新生成。同种子探针实测：rotating 同区 2 tips/49 chunk（对照 `voidscape:void` 3 tips/49 chunk），多区抽样 1 tips/75 chunk 对对照 3 tips/50 chunk；流体面随平移后同区为 3 tips）
- [x] 深渊带流体面随平移（vanilla `NoiseBasedChunkGenerator.createFluidPicker` 的岩浆面与阈值都是绝对值：`FluidStatus(-54, LAVA)` 与 `y < min(-54, seaLevel) ? lava : defaultFluid`；`YShiftedChunkGenerator.applyShift` 原传 `seaLevelOverride = null`，picker 与未平移时逐字节相同，于是平移后频带 Y≤-55 全变岩浆、`getSeaLevel()` 仍报 0。现按暮色同款传 `seaLevelOverride = seaLevel + y_offset`（0 + (-64) = -64）：阈值 `min(-54,-64) = -64` 落到 rotating 的世界底，世界内取不到 lava 分支，频带恢复 Voidscape 自己的无岩浆空洞，delegate `getSeaLevel()` 报 -64。注意 -54 常量本身没被移动，只是不可达。同种子探针实测（7x7 chunk、统计 y ∈ [各自世界底, +32)、同区同种子前后对比）：频带 lava 47343 → 0（`highestLavaY=none`），bandAir 93400 → 140651，bandBedrock 260422 → 260469（多出的一根反尖塔本体），深渊 delegate `seaLevel=-64 yOffset=-64`；对照 `voidscape:void` 逐项不变（seaLevel 0、lava 0、tips 3、bandBedrock 222355）。反尖塔 tips 同区 2 → 3 与对照 3 同量级，但 n=1 区、Poisson 不显著，**不作为密度结论**。限制：`applyShift` 的幂等早退按落盘的派生 settings 判断，而旧世界 `level.dat` 已冻结 `sea_level: 0`（`RegistryFileCodec` 对 direct holder 内联写），此类世界重载后新生成区块仍有岩浆且 `getSeaLevel()` 仍为 0 —— 与 §1.3 的同类约定一致（生成类改动不回溯旧世界；§1.3 只覆盖已生成 chunk，本条另含生成器配置被 level.dat 冻结）；若要连旧世界一起修，需让 wrapper 不落盘派生状态（照 `YShiftedNoiseChunkGenerator` 的 codec 存源 settings/显式 `sea_level` 后每次解码重推））
- [x] 禁用 rotating 内的 Voidscape 传送（`LevelUtilMixin.getDimensionForTeleport` 在 rotating 返回空：`PortalBlock.entityInside` 不再武装 `Insanity.inPortal`，站在虚空门里既不传送也不累计被吸入虚空的读数，门方块/粒子/音效保留。不修的话 `isInVoidDimension` 已把深渊 lane 认作虚空，「虚空」一侧的目的地是 `minecraft:overworld`，门会把区段里的玩家扔进真主世界；另一侧则进独立 `voidscape:void`。`InsanityMixin.canTeleport` 在 rotating 恒 false：基岩入虚空的判定按维度自己的世界底（`minBuildHeight + 15`，rotating 是 -49）。地下带底封 Y=-1，够不着该阈值；地表带不再切深度、y<32 石头/深板岩皆为基岩，站立基岩一路到世界底、反而越过 -49；地板基岩低到 -49 的区段（深渊带的基岩岛体一路到 -64，但那条 lane 已算虚空、走不到这个分支）则会把人送去独立维度。故 rotating 内一律关闭：不启动倒计时，跨维度携带进来的倒计时也会被取消。深渊带与其它区段一样靠走廊通行；外部维度（真主世界 ↔ 独立 void 维度）的门行为不变。见 `VoidscapeMixinContractTest.rotatingBansVoidscapeTeleports`）
