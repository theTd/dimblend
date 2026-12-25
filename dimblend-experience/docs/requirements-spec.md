# DimBlend Experience 需求规格（已核对版 v1.2）

> 来源：`docs/requirements.md` 原始清单 + 四轮人工核对结论（2026-09-19）。
> v1.1 增补：需求表更新后的新增/细化项（A9 虚空共存、C 硬度统一+C3 伪装板、F 组装器禁摆、E5 车钩红石、D4 阈值 64、E2 新映射）。
> v1.2 改动：A1 经验球同步取消（不能找回）、A5 bossbar 方向门控、D2 红石强度实时随动、
> D3 耗电下限改回按 4 计、行进循环音量×3、刹车音阶 0.5（松闸保留）；HUD 换位条经确认忽略；
> A4/C1 用户标"未实现"但开发侧已实现，记"已实现待实测"。
> v1.3 增补（2026-09-21 合并核对）：z16 隐藏数字（`|z|≤16` 只画条不画数字，`ZProgressHud.NUMBER_HIDE_RADIUS=16` 代码已实现，文档滞后补入；清单同步订正为待实测）；本次粘贴增量逐条核对无新需求（明细见清单头注）。
> v1.4（2026-09-22 拍板实施）：A4 严格回血（层级只增不减、仅 `|z|≤128` 清零）、
> z256 回程锁存（旧 §3.2 分段作废，归 0% 锁存、回 128/向前跨段解除，见 `docs/z256-bar-requirement.md`）、
> E2 低端音阶 0.5、E3 刹车音阶 1.0、D4 启动音后延迟 3 秒起循环。
> v1.5（2026-09-22 口径落字）：G 板块四个新系统（G1 村民大师 / G2 结构床 / G3 天然水 / G4 传送门禁令）
> + E6 宽轨粒子；一律仅 rotating 维度；回家通道不管、不留后门。
> v1.6（2026-09-23 迁移）：C 板块（创造模式伪装方块，C0–C3，含 `BlockPropertiesAccessor`
> 与 copycats/create 侧 C0 mixin）整体迁出至姊妹工程 `E:\misc\dimblend-blocks`
>（modid `dimblend_blocks`）；本工程 mods.toml 的 copycats/create 可选依赖、
> libs/copycats 编译 jar、lang/blockstates/model 资源随之移除。§3 及相关条目
> 保留为迁移前实现记录，运行时行为以 dimblend-blocks 交付为准。
> v1.7（2026-09-23 深夜批次）：D4 根因修复（客户端 active 永不同步 → 运转判据改读
> 同步的 "Speed"）、新条目 D5 交流发电机 <16rpm FE 流失、D6 马达护目镜
> 应力量/已使用能量改实际转速响应值；新开关 `alternatorIdleDrain`。
> 实测反馈修订：A5 z256 回程锁存口径作废，改为回程瞬时归零（转头前进即恢复，无记忆），
> 详见 `docs/z256-bar-requirement.md` §3.2/§4。
> v1.8（E7 离结构传送 + E3 刹车速度门）：任意车架 &gt;4 m/s 时每 10 秒以玩家为中心
> 探测半径 32 格 sable 结构，都无则传送回重生位置；刹车音效仅速度 &gt;4 m/s 时播放。
> v1.9（E8 车架随机横向力）：车架 &gt;4 m/s 时每固定 2 秒以 速度/20 概率施加 1200 pN
> 横向力（左右随机、持续 10 tick）；新开关 `trainLateralForce`。
> 间隔原为随机 2-8 秒，后改为固定 2 秒。
> v1.10（G5 末影存储仅限结构放置，2026-09-27）：rotating 内 `enderstorage:ender_chest` /
> `enderstorage:ender_tank` 只能放在 sable 结构上；新开关 `enderStorageStructureOnly`。
> v1.11（dimblend-blocks 批次，2026-09-29）：板块 C 增补 C4（洁净伪装板/半砖）/C5（伪装板/半砖隐藏）；
> 新增板块 K（§12，Create 创造模式传动件：creative_shaft/creative_cogwheel，蒸汽引擎绝缘）。
> v1.12（2026-09-30 用户口径，A5 计数器方案）：z256 进度条改读远行诅咒层级，
> 进度 `(|z| − 256×层级)/256`、负数 0%、`|z|≤128` 清零；方向判定（回程瞬时归零/锁存）作废；
> 层级经 `FarCurseTierPayload` S2C 同步；层级计数常开，`depthCurse` 只管扣上限与粒子。
> v1.13（2026-10-05 用户拍板，A1/A2 重写）：旧「死亡保留物品」实机会丢失饰品栏物品
> （快照只覆盖原版栏位，饰品随掉落取消蒸发）——死亡保留物品、床遗失改道走廊重生（A2）
> 整体取消，死亡掉落/重生落点回归 gamerule 与原版逻辑；A1 改为按比率清空经验
> （`deathExpClearRatio`，默认 1.00，无视 keepInventory，经验球不掉落），比率经 /dbx 面板可调。
> v1.14（2026-10-10 用户口径，E9 刹车信号视为 1 级）：转向架收到任意强度红石信号一律按
> 1 级信号处理（原行为为刹车力度随信号强度线性）；新开关 `trainFixedBrakeSignal`。
> v1.15（2026-10-11 用户拍板，A10 战利品探索地图过滤，全局功能）：任何战利品箱不再产出
> Dungeons Arise（含七海）探险地图与原版藏宝图；新开关 `lootMapFilter`。
> v1.16（2026-10-11 用户拍板，A11 藏宝箱贝壳 X 标记，全局功能）：埋藏的宝藏生成时在其
> 正上方沙滩表层用贝壳标记方块摆 X（A10 禁藏宝图后的替代发现机制）；新开关 `treasureShellX`。
> v1.17（2026-10-12 用户口径，E9 调整：刹车信号上限可调）：转向架红石信号由「任意强度一律按
> 1 级计」改为强度上限——1~上限原样生效、超过上限压到上限；开关 `trainFixedBrakeSignal` 改为
> `trainBrakeSignalCap`（1-15 级，默认 1 行为不变、15 等效关闭），经 /dbx 面板可调。
> v1.19（2026-10-14 用户口径，E3 刹车音速度门可调）：默认阈值由 4 降为 2 m/s，新增
> `trainBrakeSoundSpeedThreshold`（0-64 m/s，/dbx 面板步进 0.1）；松闸音不受此门控。
> v1.18（2026-10-14 用户口径，E7 重做：无人值守刹车锁存）：废弃离结构传送（`TrainOffStructureRules`、
> `CorridorRespawnLocator` 随之删除，`offStructureTeleport` 键作废），改为——rotating 内编组在动
> 且无人值守时全维度强制满刹锁存；锁存由任意车架红石信号通一次再断开解除；锁存期间转向架播
> portal 粒子（E6 参数）。新开关 `trainDeadmanBrake` + 半径 `trainDeadmanRadius`
> （默认 32，经 /dbx 面板可调）。
> 2026-10-15 实测修订（同日两次）：①值守判定改对整列编组量距离（按车厢及真实车钩连接成组，编组最近架
> 超半径才算无人值守，不看该架速度——此前「最近架必须超速才算跟车」在玩家身边有低速架时误判，
> 列车明明在旁却紧急刹车）；②钉死解除语义：一节车架的完整通断脉冲重置全列车（含他车），
> 无需逐节操作。
> 2026-10-15 后续用户确认距离刹车正确，解除口径更新为：任意车架的原始红石等级变化即
> 解除所在编组全列紧急刹车，不再要求完整脉冲。锁存及粒子同步收敛到编组/车厢，其他编组独立。
> 2026-10-26（分液池下界蒸发 + A10 全量换纸）：N6——下界群系内分液池按
> `itemDrainNetherEvaporationMbPerSecond`（默认 50 mB/s）蒸干存水，只认水；
> A10 由「移除部分 destination 地图条目」改为三层「一切地图最终换 1 张纸」
> （表加载替换 / exploration_map 全目的地短路 / NeoForge GLM 最终网）。
> 2026-10-26（A13 制图师，复现实测后拍板）：G1 收编制图师触发 4 次探险图结构搜索，
> dimblend:rotating 单 tick 卡死 430.4 秒——探险图交易一律不产 offer（绝不搜结构），
> 制图台移出 #minecraft:acquirable_job_site（旧存档潜在工作站点由原版 ValidateNearbyPoi
> 擦除）；村庄生成、合成配方与已有制图师的职业不变。
> 本文件是开发依据；原始清单仅作需求索引，两者冲突时以本文件为准。
> 2026-11-02（E10/E11，用户两条口径）：①所有自动车钩类型强制詹式，扳手右键改为
> 充能/取消充能（不再换类型），只有扳手充能发红石粒子（新开关 `couplerChargeParticles`，
> 默认开）；②扳手充能的车钩在断钩且附近 2 格内没有其他 sable 车钩时自动取消充能。
> 实现复用 Simurail 的 `isPowered()` 解锁语义，不另砌断钩物理；红石解锁（E5）保持不变。
> 2026-12-04（批次 1204，E3 持续刹车声 + 末影声拆分）：普通施闸声由「单架沿 + 可调速度门」
> 重做为真实联挂编组级一次性持续声（有效信号 ON 且编组最大速度严格 >4 m/s 起播；
> <2 m/s / 真实松闸 / 末影锁存 / `trainSounds` 关闭发同 epoch STOP，客户端 20 tick 线性
> 淡出；同一连续信号周期不重播，只有真实松闸重置）；客户端每车架一条
> `TrainBrakeSoundInstance` 逐 tick 跟随 Sable 位姿，网络包 `TrainBrakeSoundPayload`
> （registrar "2"→"3"，≤48 条有限坐标源）；`trainBrakeSoundSpeedThreshold` 与 /dbx
> 面板项作废（快照协议 "35"）。末影刹车播报改为 `ender_brake` 事件（新素材
> `train_break_ender.ogg`，1.0 音调、全服、无速度门、仅 `ENDER_LATCHED` 从无到有一次），
> 龙追刹车车厢钩挂播报保留旧 `train_brake.ogg`（新事件 `brake_car_couple`）；末影锁存新增
> per-carriage 单调 generation token（`TrainBrakeService#enderBrakeToken`，供龙息幕墙区分轮次）。
> 2026-12-07（批次 1205，Item 27 无人值守宽限 + Item 28 剪切销配方开关）：
> ①值守口径收成纯 Sable 挂载——玩家须真的站在/乘在车厢上，平台边不算；随之删除从未被读取的
> `trainDeadmanRadius`，新增 `trainDeadmanGraceSeconds`（默认 8.0 秒，0.0-30.0 经 /dbx 面板
> 步进 0.1；0=首次扫描即触发）。宽限期完全静默，玩家回到车上 / 降至 ≤4 m/s / 任意车架原始红石
> 等级变化都清零；计时按车厢存并整组取 `Math.max` 最晚开始时间，新联挂的有值守车厢会让整组
> 重新计满，不会刚挂上就被误刹。末影龙龙息幕墙的末影刹车（`latchConsist`）不受宽限影响。
> 面板快照协议 "36"→"37"（新项只追加在末尾，ordinal 顺序不可插入）。②新增开关
> `shearPinRecipes`（默认关）：开启后保留剪切销 `create:cutting/shaft` 与过应力离合器
> `create_connected:crafting/kinetics/overstress_clutch` 两条配方，关闭则两条都移除（两个物品没有
> 其它获取途径）。`dimblend_craft` 无编译依赖，经反射读 `TuningSettings.isShearPinRecipesEnabled()`
> 决定是否重载；配方表只在数据包重载时重建，故该开关 **修改后需 /reload 生效**，面板不做
> 运行时热切换或配方包广播（用户拍板的 Option 3）。
> 2026-12-07（批次 1207，Item 14）：动力桥接器 `create_connected:crafting/kinetics/kinetic_bridge`
> 不再被 `RecipeEditRules` 无条件删除，改为 `ShearPinRecipeGate` 的第三项目标，与上述两项共用
> `shearPinRecipes`：默认关时三项一起移除，开启后三项同时保留（上游 `create_connected`
> 的 `feature_enabled` 条件若关掉该功能则配方本就不存在，门控静默跳过）。
> 2026-12-24（需求 7，G6 岩浆熔毁 3 秒下限 + 蒸笼提示文案）：G6 任何方块单次熔毁不得快于
> 60 tick（3 秒），每 tick 进度硬钳制 `1/60` 且不受 `sableLavaMeltSpeed` 倍率突破；硬度 0 的
> 瞬破方块（红石线等）不再瞬熔；`SableLavaMelt` 进度改用 double 累计（`Long2DoubleOpenHashMap`）
> 使 12 轮 × 5 tick 恰达 1.0。另：蒸笼物品提示文案三语改为「篝火+汤锅+水 点火加燃料开蒸」/
> 「篝火+湯鍋+水 點火加燃料開蒸」/「Campfire + stockpot + water: light it, add fuel, and steam」
> （`CookwareTooltipHandler` 回退常量同步，新增 `CookwareTooltipHandlerTest` 锁定）。详见 G6 第 3 条。

## 0. 环境基线

- 开发目标：Minecraft 1.21.1 + NeoForge 21.1.251（ModDevGradle，Java 21）
- 运行实例：`E:\misc\TrainTripWorld`（NeoForge 21.1.249）
- 依赖对齐口径：**addon 模组（B/C/D/E 五个 jar）字节级对准**——从实例 mods 目录原样复制到 `./libs` 作 compileOnly 依赖；**Create 例外**——编译走 maven.createmod.net `com.simibubi.create:create-1.21.1:6.0.10-281`，与运行时 6.0.10 为同上游版本、版本级对齐而非字节级一致（启动器重打包，SHA 不同）
- 本模组为唯一交付物（单 jar）；v1.6 起原 C 板块（创造模式伪装方块）迁出至 `dimblend-blocks`，其余板块收入 `dimblend_experience`

| 板块 | 目标模组 | 编译对准 jar（TrainTripWorld/mods） | 源码参考位置 |
|---|---|---|---|
| A | 无（纯原版/NeoForge API） | — | `build/moddev/artifacts/neoforge-21.1.251-sources.jar`（补丁版源码） |
| B | Create: Diesel Generators 1.3.15 | `createdieselgenerators-1.21.1-1.3.15.jar`（同级源码构建，见 0 节 provenance） | `E:\misc\Create-Diesel-Generators` |
| C | Create 6.0.10 + Copycats+ 3.0.4 | Create：maven `6.0.10-281`（版本级对齐）；`copycats-3.0.4+mc.1.21.1-neoforge.jar` | `E:\misc\Create`、`E:\misc\copycats` |
| D | Create: Crafts & Additions 1.5.10 | `createaddition-1.5.10.jar` | `E:\misc\createaddition` |
| E | Create Simurail 0.0.0-a + Sable 2.0.5 | `simurail-1.21.1-0.0.0-a+ecd2dd3.jar`、`sable-neoforge-1.21.1-2.0.5_cui-modded.jar` | `E:\misc\Create-Simurail`、`E:\misc\sable`（已有） |

## 1. 板块 A：探索限制（核心，无需第三方依赖）

**生效范围（用户拍板）**：A1–A6 全部仅在 `dimblend:rotating` 维度生效；其他维度走原版逻辑。A7/A8/A10 为全局功能，不受此限。

### A1 死亡清空经验（v1.13 重写为比率制）
- 在 rotating 维度死亡：重生后经验 = 死亡前（等级+进度）× (1 − 比率)，经验总量同比缩放
- 比率 = `deathExpClearRatio`（0.00–1.00，精度 0.01，默认 1.00 全清、0.00 全保留），
  经 /dbx 面板「死亡重生清空经验比率」实时可调
- **无视 keepInventory 游戏规则**：true 时覆盖原版 `restoreFrom` 的经验复制，false 时按比率
  回补，两种 gamerule 下结果一致；比率是唯一的经验损失规则
- **经验球掉落同步取消**（不能找回；比率 0 时若掉球会白嫖一份，故无条件取消）
- 物品栏不再由本模组处理：死亡掉落/墓碑交还 gamerule 与其他 mod
  （重写根因：旧快照只覆盖原版栏位，饰品栏物品随掉落取消一并蒸发）
- 维度判据取死亡瞬间原实体所在维度，重生落点维度不影响命中
- A4（v1.2 备注）：用户标"未实现"，但开发侧已实现（tier 0 摘修饰符 + happy 粒子），
  记"已实现待实测"，以实机为准

### A2 重生点规则（v1.13 作废）
- v1.13 起整体取消：床遗失/被挡/失效时不再改道 `(死亡x, 66, 5)` 走廊旁，重生落点完全走原版逻辑
- 走廊旁落点算法 `CorridorRespawnLocator` 曾保留供 E7 离结构传送回送落点；v1.18 E7 重做后无调用方，已随 E7 一并删除

### A3 远行诅咒（z 轴生命上限递减）
- `|z|` 每跨过一个 256 整数倍边界（256/512/768/…），生命**上限 ×0.75 乘算叠加**（20→15→11.25→…）
- **下限 1 点（半颗心）**，跌破不再下降（用户拍板）
- 跨界瞬间对该玩家播放 `angry_villager` 粒子
- 一次跨多级（传送等）时补齐全部层级惩罚

### A4 诅咒恢复（v1.4 严格口径）
- 回到 `|z| ≤ 128` → 生命上限完全恢复（tier 清零摘修饰符），播放 `happy_villager` 粒子
- 其余位置层级**只增不减**：`128 < |z| < 256` 僵持区保持现状；回退跨过 256 整数倍
  边界同样保持现状，**不降档、不恢复任何已扣除的上限**；再次深入按新层级补足
- 死亡重生按新位置重算层级（附件不随实体克隆，2026-09-22 拍板维持现状，
  不视为违规清零；严格口径仅约束存活移动）
- （v1.4 备注：旧僵持区“回退降档恢复一部份”已作废，`DepthCurse` 取 `max(target, current)`，仅 0 允许清零）
- （v1.12）层级 = z256 进度条已满次数，A5 直接读它；层级计数在旋转维度内常开，
  `depthCurse` 关闭时只摘上限修饰符、不放粒子，层级照常增减

### A5 z256 常驻进度条（v1.3：bossbar 方案作废）
- bossbar 方案（顶部条、最后 32 格、方向门控）已删除（`CurseBossbar` 移除），
  改为客户端常驻 HUD 条，详见 `docs/z256-bar-requirement.md`（显示唯一依据）
- 位置：护甲 HUD 列（81px 宽，包裹 `ARMOR_LEVEL` 层绘制，读 `leftHeight` 无漂移）；数字为 `|z|` 取整
- 进度（v1.12 用户口径，计数器方案）：`(|z| − 256×层级) / 256`，为负显示 0%；层级即 A3/A4 远行诅咒层级
  （进度满 → 层级 +1 并扣上限；`|z|≤128` 清零重新开始），与走向无关；
  旧 `|z| % 256` 段内进度、回程瞬时归零、回程锁存口径全部作废
- 层级同步：服务端附件 `far_curse_tier` 经 `FarCurseTierPayload` 下发（变更/登录/重生/切维度），客户端断线复位；
  客户端 `|z|≤128` 直接按层级 0 计，越过边界而 +1 未同步到的几 tick 钳为满条
- 颜色按进度：[0,60%) 绿、[60%,80%) 黄、[80%,100%] 红
- 数字隐藏（v1.3 新条目，代码已实现）：`|z|≤16` 时只画进度条、不画数字（`ZProgressHud.NUMBER_HIDE_RADIUS=16`，`absZ>16` 才绘制）
- 开关：复用 `curseBossbar`（Config 注释已同步）；256/128 常数取自 `DepthCurse`
- HUD 换位旧条（band 条挪走）不再执行：dimblend 基底的 band 条保持原位，
  z256 条同样画在护甲列同一坐标——两者是否重叠取决于两 mod 的层包裹顺序，
  未经实机核实，**重叠与否留实机确认**，若重叠再定错位方案

### A6 安全区生成拦截
- `|z| ≤ 64` 内**仅拦截自然生成**：NATURAL / 区块生成 / 结构生成 / 巡逻队 / 增援
- 放行玩家侧与机器间接生成：刷怪笼、刷怪蛋、命令、发射器、繁殖（用户拍板）

### A7 信标效果全图
- **仅车载（Sable 子层级）信标**把效果广播至**其所在维度的全体非旁观玩家**，无视距离（用户拍板）
- 地面信标一律回原版半径；总开关 `globalBeacon` 关掉即整条功能退回原版
- 效果种类与等级仍随金字塔层数

### A8 物品昵称（命令为主，用户拍板）
- `/dbx nickname <名称...>`：对**主手物品**起昵称；注视方块时对该方块对应物品 id 起昵称
- `/dbx nickname clear`：清除（主手物品优先，注视方块次之）
- 昵称与**物品 id** 绑定：本世界内该 id 的所有实例替换显示名
- 纯显示层：不改 NBT、不动任何属性；数据存世界 SavedData，同步客户端渲染

### A10 战利品地图过滤（全局功能，用户拍板；2026-10-26 修订为「一切地图换纸」）
- 任何战利品箱不再产出任何地图：空地图、藏宝图、Dungeons Arise（含七海）、
  Dungeons and Taverns / Nova Structures 等一切 exploration_map 目的地一视同仁，
  最终都变成 **1 张纸**（`minecraft:paper`）。判定只看物品（`minecraft:map` /
  `minecraft:filled_map` / 任何 `MapItem` 子类），不再看 exploration_map 的
  destination 结构 tag——旧版「按 destination 禁出」的清单已删除
- 三层实现（全部受 `lootMapFilter` 控制）：
  1. **表加载替换**：`LootTableLoadEvent` 把每张表每个 pool 条目树里的地图条目
     **替换**为纸条目（不是移除）。保留原条目 weight / quality / conditions，
     丢弃全部 functions，故产出恒为 1 张纸；alternatives / group / sequence 递归
     重建（父条目 conditions 保留）。所有命名空间、所有表；`/reload` 后重新生效，
     JEI/JER 展示同步干净。pool entries 是 ImmutableList，经 accessor 整体换引用
  2. **运行时短路**：`ExplorationMapFunctionBanMixin` 在 exploration_map 函数
     `run` HEAD 直接返回 1 张纸——不再区分 destination，**绝不执行
     `findNearestMapStructure` 结构搜索**（大搜索半径/未加载区块下很贵）。
     复合条目嵌套、程序化战利品表、经该函数产图的 GLM 都在覆盖内
  3. **最终网**：`PaperInsteadOfMapsLootModifier`（NeoForge 全局战利品修饰器，
     无 conditions）把最终生成的任何 map / filled_map / MapItem 堆换成
     `ItemStack(Items.PAPER, 1)`。序列化器注册在
     `NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS`；数据见
     `data/neoforge/loot_modifiers/global_loot_modifiers.json` +
     `data/dimblend_experience/loot_modifiers/paper_instead_of_maps.json`。
     前两层覆盖不到的「模组直接往 loot list 塞成品地图」路径由本层兜住
- 制图师村民交易不走战利品表；该路径由 A13 直接禁止探险图条目（见下）；关 `lootMapFilter` 时三层全部透传（原版行为）
- 开关 `lootMapFilter`（默认开）

### A11 藏宝箱贝壳 X 标记（全局功能，用户拍板）
- 埋藏的宝藏（buried_treasure）生成时，在宝箱正上方的沙滩表层用贝壳标记方块
  （`dimblend_blocks:shell_marker`）摆一个 X：中心列 = 宝箱列，加四对角共 5 格，
  替换式（换掉表层沙块、与地面齐平），不是在表面上堆方块
- 实现：`BuriedTreasureShellMarkerMixin` 注入原版 `BuriedTreasurePiece.postProcess` 内
  `createChest` 调用之后（该处 boundingBox 已被原版重设为宝箱单格坐标，且只在宝箱成功
  生成的路径执行），`TreasureShellMarker.mark` 从宝箱列向上找地表（头顶实心方块才上移，
  雪层/草/水不算地表，上限 32 格防呆），再对 X 五格各自从中心地表 Y+2 向下找落点
- 只替换 `BlockTags.SAND` 的方块：某臂落点找不到合格沙子就跳过该臂（残缺 X 可接受）；
  宝箱裸露（头顶即非实心，如洞穴穿入）时整标放弃，绝不替换宝箱自身
- 方块在 dimblend-blocks（常驻注册、自身掉落、入建筑方块栏）；experience 侧按注册名
  运行时查找、零编译依赖，dimblend-blocks 缺席时静默跳过
- 仅对新探索区块生效：旧存档已生成的藏宝箱不补标记
- 新开关 `treasureShellX`（默认开）

### A12 旋转维度怪物密度压制（2026-10-21 用户拍板；2026-10-26 扩展为全来源百分比）
- 起因：用户实测体感 rotating 怪物密度约为原版两倍，要求压回一半；2026-10-26 用户
  反馈「仍然偏高」，拍板一个百分比缩放旋转维度所有怪物生成，并加 `/dbx mobcensus`
  现场核对；不动「睡觉清雨」等既有行为
- 一个旋钮：`rotatingMonsterCapMultiplier`（键名沿用，旧存档设置保留；DoubleValue，
  默认 0.5，范围 0-1；/dbx 面板 `ROTATING_MONSTER_CAP` 按 0-100% 显示，默认 50%）。
  p = 面板值/100；p>=1 完全走原版，p=0 停止全部受控生成（BOSS 与玩家侧生成除外）
- 自然刷怪（NATURAL；结构覆盖也走同一入口）：
  - 保留 2026-10-21 的全局上限缩放：`NaturalSpawnerCapMixin` 包 `spawnForChunk` 内对
    `SpawnState.canSpawnForCategory` 的调用，上限 =
    `ceil(70×p) × 可刷区块数/289`（289=NaturalSpawner.MAGIC_NUMBER，包私有只能复刻），
    当前怪物数达上限本轮不刷；未达上限交回原判定（原版全局+单玩家局部上限照跑）
  - 另在 `FinalizeSpawnEvent` 对每个自然生成按 p 保留（`MonsterDensitySpawnGuard`）。
    上限是人口上限、概率是存活率，两者不是 p²：平衡人口约
    `min(p·C, p·R) = p·min(C,R)`，即原版的 p
  - 每区块上限按 ceil(70p)（p>0 时至少 1，避免低百分比先把自然上限归零）；
    最终仍沿用原版整数除法截断，极小可刷区域可能取整到 0
- 其它受控来源：SPAWNER、TRIAL_SPAWNER、STRUCTURE、CHUNK_GENERATION、PATROL、
  REINFORCEMENT、JOCKEY（原版 JOCKEY 只 finalize 鸡，实际不会命中 MONSTER）在
  `FinalizeSpawnEvent` 按 1-p 取消（`setCanceled` + `setSpawnCancelled`）。
  NeoForge 21.1.249 的 BaseSpawner/TrialSpawner 即使刷怪 NBT 含额外字段也调用
  `EventHooks.finalizeMobSpawnSpawner`；自然/区块/结构/巡逻/增援都经 `finalizeSpawn`
  （coremod 重定向到事件）。刷怪蛋/命令/桶/发射器/繁殖/MOB_SUMMONED/CONVERSION/
  TRIGGERED/EVENT 不在受控集合，永不压制；/summon 与数据包函数经 SummonCommand 以
  COMMAND 调 finalizeSpawn（事件照常触发、按来源排除）。原版覆盖范围内的已知绕过
  是转换（CONVERSION，不调 finalizeSpawn，本身即排除项）；不调 finalizeSpawn 直接
  加实体的 mod 也会绕过，原版无此受控路径
- 永不压制：`Tags.EntityTypes.BOSSES`（末影龙/凋灵）+ 显式 elder_guardian、凋灵、
  末影龙；非 MONSTER 类别；非旋转维度
- 新命令 `/dbx mobcensus [radius]`（权限 2，默认 128，范围 1-512）：统计执行玩家
  半径内已加载的 MONSTER，按实体类型与 `Mob#getSpawnType()` 分组，聊天栏打印前 15
  类型（含来源明细）与总计；`getSpawnType()` 为 null（旧存档/未 finalize）归 unknown
- 协议：快照 v25→v26（同一选项的含义变化；编码仍为每选项一个 double，无尾部默认值
  解码分支——上一版 v24→v25 也只做了版本号与注释，本版保持一致）
- 测试：纯判定 `MonsterSpawnDensityTest`（来源×类别×BOSS×维度×p×注入随机）；
  GameTest `MonsterDensityGameTests`（旋转维度=主世界的维度门注入下，p=0 刷怪笼 0 只、
  p=1 刷出；census 命令注册并可执行）；`TuningOptionTest` 钉默认值镜像；
  `TuningTranslationsTest` 覆盖中英标签

### A13 制图师工作站与探险图交易（全局功能，2026-10-26 用户拍板）

- 起因：2026-10-26 复现（`_batch-2026-10-26/village-freeze`，工作树 fix/village-freeze）——
  G1 收编制图师时 `rebuildTrades` 一次物化 1–5 级交易，其中 4 条是
  `TreasureMapForEmeralds`；每条都走 `ServerLevel.findNearestMapStructure(tag, pos, 100, true)`，
  在 `dimblend:rotating` 里还要**每个 band delegate 各扫一遍**，逐候选区块
  `StructureCheck.checkStart` → `scanChunk().join()` + 阻塞 `getChunk(STRUCTURE_STARTS)`。
  实测（dev 专用服，盖章制图师+40 tick 扫描）：单 tick 运行 **430444 ms**、
  `Can't keep up! Running 430440ms behind`，13574 个栈采样里 99.6% 在
  `StructureCheck.checkStart`；玩家侧表现就是整局永久冻结（单机没有 60 秒服务端 watchdog，
  只能杀进程 → 回档）。栈见 `repro/NOTES.md`。
- 规则 1（探险图交易，全局、不限维度）：`VillagerTrades.TreasureMapForEmeralds.getOffer`
  一律返回 null，**任何调用者都不再执行结构搜索**。覆盖原版升级物化、G1 收编重建、
  交易重平衡 `TypeSpecificTrade` 包装（包装类转调本类）、模组/数据包直接 new 的路径；
  `AbstractVillager.addOffersFromItemListings` 会跳过 null 并继续抽下一条，所以同级的
  其余交易照旧（不需要在 `rebuildTrades` 里再过滤）。实现：`TreasureMapTradeMixin`
  （getOffer HEAD 短路，包私有嵌套类用 targets 字符串）。空地图（`ItemsForEmeralds(MAP)`）
  不是探险图、不搜索，保留。
- 规则 2（制图台不再是村民工作站，全局、不限维度）：`#minecraft:acquirable_job_site`
  里 `remove` 掉 `minecraft:cartographer`（NeoForge 21.1 `TagLoader` 的 remove 段，
  见 `data/minecraft/tags/point_of_interest_type/acquirable_job_site.json`）。逐路径：
  - 新认领：`AcquirePoi` 用 `Villager.POI_MEMORIES` 的 `POTENTIAL_JOB_SITE` 谓词
    （= `VillagerProfession.ALL_ACQUIRABLE_JOBS` → 该 tag）扫描 48 格内 POI，制图台不再入选
  - 旧存档已存的 `POTENTIAL_JOB_SITE`：原版 `ValidateNearbyPoi`（core 包 priority 0）
    在 16 格内用同一谓词校验并擦除记忆，时序上先于 `AssignProfessionFromJobSite`
    （priority 10），所以村民走到桌前也不会被认领；GameTest 用人工记忆覆盖此路径
  - 村庄生成/结构模板：照旧放制图台方块（方块、POI 注册、合成配方都不动），
    模板村民的 `assignProfessionWhenSpawned` 只会认领仍在 tag 里的工作站
  - 允许且不改：已有制图师保留职业（其 `heldJobSite` 谓词是 `PoiTypes.CARTOGRAPHER`，
    与该 tag 无关，工作站点记忆校验也不受影响）；`/summon`、刷怪蛋、治愈僵尸村民
    （恢复僵尸身上已存的职业）是显式数据选择，按用户口径不拦
- 不新增开关（两条都是规则）；`lootMapFilter` 只控制 A10 三层，与 A13 无关
- 测试：`CartographerJobSiteTagTest`（tag 资源语义：只 remove 制图师、不整表 replace、
  不误删其他工作站）；GameTest `CartographerRuleGameTests`：① 直调列表 `getOffer(null, …)`
  返回 null 且不 NPE（= 未进入搜索）② 制图师升级物化无探险图 ③ tag 谓词拒绝制图台、
  图书馆员仍可认领 ④ 无业村民挨着制图台 60 tick 不转职 ⑤ 旧存档潜在工作站点被擦除
  ⑥ G1 收编一次扫描 <500 ms、等级 5、无探险图、全部 maxUses=1


## 2. 板块 B：CDG 柴油机行为

- B1 加燃油启动：转速立即到 16rpm → 每 4 秒 +2rpm 阶梯爬升，直至额定转速
- B2 燃油烧尽 → 正常停机流程
- B3 达到额定后：在 80%~100% 额定区间随机跳变（实现拟每 1~3 秒取一次随机值，可调；2026-10-16 拍板：波动输出取整到整数 rpm，Math.round、不超额定——系数恒 <1 且额定为整数；纯函数 `CdgFluctuationMath` + 单测 `CdgFluctuationMathTest`，普通/组合式/巨型同口径）
- B4 应力过载 → 爆机掉落（用户拍板变更，原"闩锁停机+重新加油重启"作废）：运转中过载连续 40 tick（2 秒）确认后破坏方块、按战利品表掉成物品，油箱余油不返还；加载期误报过滤（2026-09-29 修订）——缓存 `overStressed` 在 `addSilently` 改账后不 sync，会停在过载，而 `(stress, networkSize)` 可以一直不变；确认前若缓存位为真，用 `calculateCapacity/calculateStress` 的实时值复核（`capacity < stress` 才算），实时不成立则不累计并刷掉缓存位（2026-09-30 修订：先 `updateNetwork()`，再按 `calculateCapacity/calculateStress` 实时值经 `CdgOverloadMath.countsAsOverload` 判定，不再只重读缓存位——`updateNetwork()` 仅在网络缓存总量变化时 sync，总量未变时粘住的缓存位原样保留、会被当成过载累计；实时不过载就以实时值 `updateFromNetwork` 只刷本 BE，GameTest `CdgKineticOverloadGameTests` 2 条锁定）；实时过载仍须连续 40 tick，任一非过载 tick 清零（确认计数不序列化）；实时值本身的读档虚高（2026-09-30 修订）——爬梯/波动改转速会触发 Create reapply source（detach + attach）整网重建，已加载未 tick 的成员被 `add()` 收进 members、存档份额却仍留在 unloadedStress，首 tick 的 addSilently 因已在 members 提前 return 永不扣回，整网应力永久多算一份、实时复核照样判过载；由 `KineticUnloadedShareMixin` 在该成员首 tick 前首次换网/被拆时按 addSilently 同口径补扣（对全部 Create 网络生效、无开关），GameTest `KineticUnloadedShareGameTests` 3 条锁定；确认前爬梯/波动计时冻结；过载警告音 `diesel_overstress` 在确认累计首 tick 即播（2026-10-14 修订，原在点引信当 tick），点引信前解除过载（累计清零的一切复位路径）即掐掉、点引信后播完不掐——素材长 6.005 秒（≈120 tick），2 秒确认 + 4 秒引信刚好在爆炸瞬间播完；确认后 4 秒（80 tick）引信倒计时期间每 tick 在引擎中心播 minecraft:large_smoke（delta=0.2,0.2,0.2 / speed=0 / count=10）（引信时长：2026-10-14 修订 6 秒→2 秒，2026-10-15 修订 2 秒→4 秒——用户"再延后两秒"，较最初 6 秒口径仍提前 2 秒）；破坏失败（极端）回退闩锁逻辑；读档宽限（2026-10-01 新增）——开服（`MinecraftServer#getTickCount()` 从 0 起，单人暂停不走）后 `dieselLoadGraceSeconds`（默认 5 秒，0=关闭）内三类柴油机一律不判爆：不累计过载确认（计数保持 0，同未确认口径冻结爬梯/波动）、已在走的引信倒计时暂停，宽限过后重新累计（需再连续 40 tick）；仍照常执行实时复核以刷掉粘住的缓存位；判定为纯函数 `CdgOverloadMath.isWithinLoadGrace`，读配置/tick 封装在 `CdgLoadGrace`
- B5 大型柴油引擎（v1.2 第二版新条目，用户标"未实现"）：热机爬梯 + 额定波动 + 过载损坏，
  与普通/组合式同口径（16/+2/4s，80%~100%/1~3s，爆机掉落余油不返还）。
  调速点 = 传给 `shaft.update(pos, dir, capacity, speed)` 的 speed 参数（ModifyArg）；
  过载信号源 = `shaft.isOverStressed()`（轴为 GeneratingKineticBlockEntity）；
  爆机范围 = **只炸引擎本体**（用户拍板），轴残留停转玩家自拆；状态复用 CdgEngineState 附件。
  原"巨型机不在覆盖内"的已知限制自本条起解除，进入实施。
- B7 爬梯/波动只改转速、应力容量恒按额定（2026-09-30 用户拍板；**2026-10-10 用户拍板回退，已撤除**）：
  玩家实测「全程仅有转速增加和波动，应力输出却维持恒定」，要求回到按转速比例提供应力的口径。
  回退内容：删 `DieselEngineRampMixin#dimblend$divideByActualSpeed`（calculateAddedStressCapacity
  分母换实际转速）、`HugeDieselEngineMixin#dimblend$ratedCapacity`（shaft.update 每转容量放大）、
  纯函数 `CdgRatedCapacityMath` 及其单测/GameTest；每转容量回到 CDG 原样的额定折算，总 SU 随
  爬梯/波动同比缩放。**已知回归风险（回退即接受）**：多台同网（网速取最快一台）或下游转速控制器
  会真过载，确认期冻结波动可锁死缩水系数致同网连锁爆机；单机超额负载的爆机时点回到早期口径。
  以下为 2026-09-30 原设计存档：Create 按"每转容量 × |产出转速|"
  记源容量，CDG 每转容量按额定转速折算，爬梯/波动把总 SU 同比压低——单机应力同比缩、无影响；
  多台同网（网速取最快一台，其余按自身较低转速计容量；两台 100%/80% 实测只剩额定 90%）或下游
  转速控制器（应力不随柴油机转速变）会真过载，确认期冻结波动再把这组系数锁死，同网柴油机一起爆。
  改为：普通/组合式把 `calculateAddedStressCapacity` 的分母 `Math.max(0.01F, 额定转速)` 换成实际
  产出转速（`DieselEngineRampMixin` ModifyExpressionValue），总 SU 恒为额定；巨型机把
  `shaft.update` 的每转容量实参（index 2）按 额定/轴转速 放大，本机贡献 = 每转容量 × max(额定, 轴转速)
  （轴转速高于本机额定的混烧情形保留原版口径）。与 CDG 模拟调速下总 SU 不随转速变的原版口径一致。
  行为差：单机超额负载不再在点火 2 秒后爆，而在爬梯越过 额定 SU/负载 对应转速时爆；随开关
  `dieselEngineBehavior` 关闭即回原版。纯函数 `CdgRatedCapacityMath`（单测 6 条）；GameTest
  `CdgRatedCapacityGameTests` 3 条（爬梯普通机、100%/80% 双机、爬梯巨型机；修前分别 1024/11059.2/1170.3
  对额定 6144/12288/16384），需 `-PwithCdg` 把 CDG 提升进 dev 运行，仅 CDG 在场时注册。
- B8 放置柴油机时所接网络必须已静止（2026-10-10 用户拍板）：放置三类 CDG 柴油机
  （普通/组合式/巨型）时，其接入的 Create 动力网络转速必须为 0；放到运转中的网络上
  （含被其他机器带着转）则放行放置后破坏自身按 loot 掉落，不豁免创造模式。
  实现 `CdgPlacementGuard`（`EntityPlaceEvent` 登记 + `ServerTickEvent.Post` 判定）：
  BE 放置当 tick 进 pending 缓冲、首 tick 才 `attachKinetics` 写入网络传导转速，当 tick 读
  `getSpeed()` 恒 0，故登记后顺延一个完整 tick 再判——普通/组合式读引擎 BE `getSpeed()`
  （未加油新机自身产出为 0，非零只可能来自所接网络）；巨型机本体非 Kinetic，读 `getShaft()`
  轴 BE 转速（轴 null = 未接任何网络，放行）。不取消事件只放行后拆（取消会致客户端物品鬼影，
  同 F1 口径）。已知覆盖边界：蓝图炮/`/setblock`/直接 setBlock 不经 `EntityPlaceEvent`，不拦。
  开关 `dieselEnginePlacementGuard`（默认开）。GameTest `CdgPlacementGuardGameTests`，需
  `-PwithCdg`，仅 CDG 在场时注册。
- B9 柴油机 boost 启动（2026-10-15 窗子拍板定稿）：柴油机运转且未达额定
  （"启动直到达到额定转速"期间），每次点火会话仅一次——若 |网络转速| > 当前阶梯
  转速 rampTarget，把 rampTicks 前推使 rampTarget = min(|网络转速|, 0.8 × 额定)，
  之后阶梯照常每 80gt +2rpm 爬完剩余部分。设计动机：借网络转速实现 boost 启动，
  封顶 80% 留 20% 自爬（窗子拍板）。阶梯公式（两 mixin 共用）：
  stepped = min(16 + 2×(rampTicks/80), rated)；逆推 rampTicks = floor((target − 16) × 40)
  （整数除法向下取精不 overshoot）。网络 ≤ 自身、对齐目标 ≤ 当前 rampTarget、
  目标 ≤ 起步 16 均不触发；封顶 0.8×rated 恒小于 rated，B3 波动/饱和判定不受影响；
  过载确认期分支早退（爬梯冻结），boost 自然冻结无需特判。"每会话一次" =
  `CdgEngineState.boostConsumed` 消费标志，随 CODEC 持久化（防读档中途重置多送一次；
  新增第 9 个必填字段，与 commit 3a25aee 同口径——mod 未投产、不容忍旧档），
  rampTicks 复位（停转/燃尽/重新加油=会话结束）时清除；窗子补充：不考虑红石关停
  场景（该用法已禁用），会话边界=真实停机/再点火。网络转速读取同
  `CdgPlacementGuard` 先例：普通/组合式读引擎 BE `getSpeed()`、巨型读轴 BE
  `getSpeed()`，取绝对值；额定口径与各 mixin 现有饱和判定同源（普通/组合式
  upgrade.getSpeed(fuelSpeed)×throttle；巨型 |fuelSpeed×throttle|，1.3.15 上游不乘
  upgrade 保持）。组合式 isController 语义与现有一致（非 controller 油箱恒空走不到
  running 分支）。hook 位置：running 分支 `rampTicks++` 之前
  （`DieselEngineRampMixin` / `HugeDieselEngineMixin`）。无独立开关——作为爬梯固有
  行为随 `dieselEngineBehavior` 总门控。纯函数 `CdgBoostMath` + 单测
  `CdgBoostMathTest`（目标封顶/逆推不 overshoot/不触发四形态/续爬步数）。待实测。
- B10 柴油机小号/中号燃料容量降到 100mB（2026-10-15 用户需求）：CDG 硬编码油箱
  容量——普通（小号）`DieselEngineBlockEntity.addBehaviours` 的
  `SmartFluidTankBehaviour.single(this, 1000)`（javap offset 46 `sipush 1000`，
  全类唯一 1000）与组合式（中号）`ModularDieselEngineBlockEntity` 构造器
  `new SmartFluidTank(1000, consumer)`（offset 24）+ `read(...)` 连通性变化
  isController 分支 `tankInventory.setCapacity(1000)`（offset 268 isController →
  278 sipush 1000，全类仅此两处 1000）——经两个单目标 mixin（`CdgEngineTankCapacityMixin`
  普通、`CdgModularEngineTankCapacityMixin` 组合式）按方法限定 @ModifyConstant 替换为
  配置值（每方法内 1000 唯一、无误伤面；三处注入 require=1 随 mixins.json
  defaultRequire 启动期钉死——CDG 改常量面/方法签名即 InjectionError 即响，含仅
  客户端路径的 read 重断言（GameTest 服务端环境覆盖不到，更依赖启动期钉死）；
  plugin 按 CDG 在场过滤）。CDG 配置文件无油箱容量项
  （TrainTripWorld/config 三个 createdieselgenerators-*.toml 已查），只能 mixin。
  大号（巨型）原生 `single(this, 100)` 为 CDG 原样、本需求不动。新整数键
  `dieselEngineFuelTankMb`（默认 100，范围 1-16000；1000 恢复 CDG 原生；不加 /dbx
  面板行——用户没要求，避免快照协议 churn）。生效机制（javap read offset 201-205
  `iload_3; ifne 206; return` 核实：clientPacket=false 即服务端磁盘读档直接 return，
  走不到 setCapacity 分支）：双端容量均经构造器定型（普通 addBehaviours / 组合式
  构造器）——新放置/区块重进（BE 重建）即生效；read 重断言的真实生效面是客户端
  同步包路径（read(clientPacket=true) 且连通性/长度变化时到达）——防客户端容量被
  重断言回 1000 与服务端分叉；配置未加载（标题画面等）透传原生 1000。
  **存量兼容（接受项，NeoForge 21.1.249 FluidTank
  javap 核实）**：setCapacity 只写 capacity 字段、不截断存油；fill 按 容量−存量
  计空间——容量从 1000 降到 100 后，箱内超出 100 的存油保留烧完为止、不能再补到
  容量以上。配置未加载时 handler 透传原值（SERVER 配置 NeoForge 进服同步客户端，
  双端同值无分叉）。GameTest
  `CdgTankCapacityGameTests` 3 例（普通/组合式容量==配置值、配置 1000 恢复原生，
  需 `-PwithCdg`，仅 CDG 在场时注册）。待实测。
- B11 柴油机忽略红石信号（2026-10-16 确认）：`EngineThrottleLockMixin`
  双端锁定 `IEngine#getThrottle()=1`，并让 `IEngine#enabled()` 仅保留原生
  `validFS()`（无油/无效燃油仍停机）；`ModularEngineRedstoneMixin` 同口径覆盖
  组合式 override 的成员红石检查。模拟调速开/关、红石停机配置开/关均不影响结果。
  随 `dieselEngineBehavior`，关闭恢复原生；配置未加载按默认开启；耗油倍率恒满档。
- B12 空油箱护目镜提示：三种机型以 WrapMethod 包装 `addToGoggleTooltip(List,boolean)boolean`，
  原始内容之后追加灰字「提供燃料起转 需要时间达到满功率」和
  「提供更高的转速以更快达到满功率」。非 controller 的组合机跳过外层追加以避免委托重复。
  每个包装恰好匹配一次；实际渲染仍待客户端验证。
- B13 柴油机双端失步与三机转速音效（2026-12-24 合入 `fix/diesel-desync-1224`）：
  - `KineticShutdownSyncMixin`：拦截 Create 6.0.10 `KineticBlockEntity#validateKinetics()` 停机 1-tick 竞态，根源清零前先 `detachKinetics()` 再 `setNetwork(null)` / `onSpeedChanged` / `sendData()`，并对 `removeSource()` 停转补 `sendData()`（稳态零流量，与 Simulated `getBlockEntity` redirect 共存）。
  - `CdgClientFuelDrainGuardMixin`：三款 CDG 柴油机 `tick()` 客户端 `drain` 改 `SIMULATE`，仅服务端扣油。
  - `CdgEngineRpmAudioMixin` + `CdgEngineAudioMath`：三款 CDG 柴油机客户端运转音按实际同步转速 `0.01` 门控淡出，音高按「沉稳重机档 `0.55–1.15`」随 `|实际 RPM| / 额定 RPM` 与燃料/升级平滑变化（关 `dieselEngineBehavior` 透传原版）。
- B14 最小柴油引擎折半与三台柴油引擎 JEI 燃料页（2026-12-24 需求 3 & 4）：
  - `CdgSmallEngineFuelTypeMixin` + `CdgSmallEngineBalance`：动态将所有燃料的 `normal`（最小柴油引擎）最高转速 / 最大应力 / 燃烧速率折算为单台 `modular` 的一半（含数据包新燃料；客户端同步幂等不二次折半；涡轮增压器按整合包 1.5× 正常叠加）。
  - `CdgDieselEngineJeiPlugin` + `CdgDieselEngineFuelCategory`：仿照 `CdgBurnerHeatCategory`（177×60）为柴油引擎、模块柴油引擎、大型柴油引擎各建独立 JEI 标签页（图标与催化剂换为对应引擎），展示单台满载额定最大应力、最高转速与每秒燃烧速率（`mB/s`），悬停提示补充单台与涡轮倍率说明。

2026-10-16 净水、铜水槽/铜龙头、照片兼容的完整规则与验证见
[本批兼容规格](compat-water-2026-10-16.md)。

## 3. 板块 C：创造模式伪装方块（Create + Copycats+ 扩展）

- C0 全体伪装方块硬度统一黑曜石（用户拍板口径）：`copycats` 命名空间全部方块 +
  Create 本体伪装三件套（CopycatBlock / Panel / Step），`destroyTime=50`、
  `explosionResistance=1200`。实现为两根基类构造器注入（Copycats+ 侧
  `CCCopycatBlock` + `MultiStateCopycatBlock`；Create 侧 `CopycatBlock`，含
  Waterlogged 子类链），`-1`（已不可破坏）直接豁免——创造变体保留生存不可破坏。
- C1 创造模式伪装半砖：基于伪装半砖的 上半/下半/双砖 变体家族
  （v1.2 备注：用户标"未实现"，但开发侧已实现——方块+自有 BE+创造栏+模型+lang+
  启动验证，记"已实现待实测"）
- C2 创造模式伪装粱：基于伪装粱
- C3 创造模式伪装板：基于 **Create 本体的 `CopycatPanelBlock`**（用户拍板基底，
  非 Copycats+ 的 Board）；BE 用本模组自有的 `CopycatBlockEntity` 类型
  （Create 的 COPYCAT 类型白名单注册期固定，第三方块进不去——同 C1/C2 理由）
- 共同规则：
  - 无合成配方（不可制作）
  - 仅创造模式可放置、可破坏；生存完全不可破坏（硬度 -1 不可破坏路线）
  - 扳手只能移除贴图材质，不能拆下方块本体
  - 顺带防爆（与列车使用场景一致，核对时未提出异议）
- 用途：C1 制作车架、C2 制作车勾
- C4 创造模式洁净伪装板/洁净伪装半砖（v1.11 新增）：行为同 C3/C1（含 C5 隐藏能力、
  仅创造放置/破坏、扳手只撕材质），供洗车正常洗车够不到的死角使用。实现上按注册名判定
  天然不是 dimblend-carwash 的车架（`ChassisBlocks.isChassis` 身份判定不含洁净变体），
  永不积脏；BE 用独立的洁净类型（`creative_clean_create_copycat` /
  `creative_clean_multi_state_copycat`），洗车脏值行为绑定不到。洁净=无脏值概念，
  不是「脏值锁定为 0」。
- C5 伪装板/半砖隐藏（v1.11 新增，粱不适用；2026-10-22 修订放开生存）：
  - 手势：未贴材质（板：无自定义材质；半砖：全部件无自定义材质）时，主手空手
    右键 → 隐藏；隐藏时扳手（`c:tools/wrench`）右键 → 恢复正常。2026-10-22 用户拍板：
    隐藏/恢复放开生存模式（原仅创造玩家、与放置/破坏同权）；冒险模式同权
    （不加模式判断，复核在案）；放置/破坏仍仅创造。
    有材质时空手行为保持上游语义（半砖 toggleCT 不动）。
  - 隐藏期间：不渲染（手持扳手时客户端按真实方块状态幽灵显现、恢复选中框；未持扳手连
    选中框也抑制）；幽灵显现带冷蓝着色（`CreativeCopycatGhostRenderer.GHOST_TINT`，
    0.5/0.75/1.0），与未贴材质的普通伪装方块肉眼区分（2026-10-22 拍板）；
    碰撞箱保留；一切物品交互穿透（贴材质/连放禁用）；洗车脏值冻结
    （增长总闸在 `ChassisGrimeBehaviour.changeDirt` 的 `delta>0` 分支；已有脏值保留、
    隐藏期不渲染，渲染抑制口在 `ChassisGrimeBehaviour.visualAt`）。
  - 不变量「隐藏 ⇒ 无材质」由手势前置条件 + 隐藏期禁贴材质共同维持。
  - 实现：隐藏状态挂 BE NBT（`CreativeHidden`，`CreativeCopycatHidable` 接口 +
    `dimblend.blocks.api.CreativeCopycatHiding` 静态查询口），不走方块状态——Sable
    子关卡里改 BlockState 会触发物理碰撞体/质量更新（carwash 既定约束）；同步走 Create
    `sendData` + 客户端区段重绘（同脏值纪律）。carwash 只 import `dimblend.blocks.api`。
    服务端 GameTest `CreativeCopycatHidingGameTest` 6 条（生存/创造隐藏、持物不误触、
    生存扳手恢复板与半砖），需 `-PwithCopycats` 把 Copycats+ 提升进 dev 运行。

## 4. 板块 D：CCA 电动马达

- D1 收到红石信号才开始工作，无信号停转
- D2 信号强度 1–15 线性映射目标转速：1 → 4rpm，15 → 额定（马达面板设定值）；
  **实时随动**（v1.2：原实现只在 4 个边沿传播点重算，稳态运行信号变化不跟——改每
  服务端 tick 重算，motorSpeed 变化超 ε 才调 `updateGeneratedRotation()` 传播，
  避免每 tick `sendData` 刷屏）
- D3 耗电下限：**面板 <4rpm 按 4 计**（v1.2 改回：纯线性保留，但 `|rpm|∈(0,4)→4` 钳定；
  无信号 0 转仍 0 耗）；`Math.max` 下限钳定向保留 bypass（4 的线性项仍低于原 8 下限）。
  映射侧不变：面板设定 ≤4rpm 仍按面板直通（如 2rpm→实际 2rpm，只耗电按 4 计）
- D4 设定转速 >128rpm 时，收到信号启动后循环播放运转声音（v1.1 口径：16→64；2026-09-27：64→128，严格大于）；
  v1.4：启动音立即播放，运转循环延迟 3 秒（60 tick，由客户端状态机每 tick 推进）
  后起；延迟内信号消失则取消起循环并播停机音。
  **可听范围须单声道素材（2026-09-24 复查）**：16 格线性衰减只对单声道源生效——
  OpenAL 对立体声源不做空间化与距离衰减，原 loop/startup 为立体声、实际全距离满音量；
  已用 libsndfile 解码 L/R 平均降混为单声道、峰值归一 -1dBFS、采样数与原件一致
  （ffmpeg 自带 vorbis 解码会吞首 128 采样，不能用它做中转，否则循环长度被截）。
  **运转音按固定间隔起单次音（2026-09-24 用户要求）**：素材换 `motor_running (1)`（1.32 秒，
  自带约 0.2 秒渐强与 0.45 秒渐弱，素材不裁剪），启动延迟 3 秒后每 5 tick 起一条单次
  `MotorLoopSound`，间隔与素材时长无关（约 5-6 条同时叠播）；代码无淡入淡出；
  素材本体增益 +11dB（峰值 -3.8dBFS；实例音量上限 1.0 且超 1.0 只扩射程，故增益落在 ogg 本体）；
  停机/移除/热关闭时掐断全部在播实例。
  **v1.7 根因修复（用户回标"未实现"成立）**：原实现运转判据读 CCA 的
  `active` 字段，但 CCA 1.5.10 只在 `writeSafe`（原理图路径）写该键、不覆写
  `write`，客户端同步包（sendData → writeClient → write(tag,true)）内永无
  "active" → 客户端 active 恒 false，三态机永不触发。现判据改读
  KineticBlockEntity 的 `speed`（"Speed" 标签按实际值同步，D2 映射后输出转速）：
  `|speed|>0 且 |面板|>128 且无外部源`（`!hasSource()`，Source 标签进同步包，与 D6 同判据；
  2026-09-27：被更强动力源反拖时轴在转但不播，此前为照播）。接受边界：
  过载/冻结网络下服务端 active 仍 true（照常耗电），循环继续。
  **2026-09-23 用户追加**：三处音效音量减半（one-shot 实例音量 0.5、循环
  `MotorLoopSound.LOOP_VOLUME=0.5`）、可听范围约 16 格（sounds.json 三条目
  `attenuation_distance=16`；循环另显式 `Attenuation.LINEAR` 作防回归/自文档
  （基类默认即 LINEAR））
- D5 交流发电机无输入自放电（2026-09-23 新条目；2026-09-25 用户回标收敛：此前
  |rpm|<16 口径下 1~35rpm 产电跑不赢 50FE/t 漏电、有输入也净减少，收敛为无输入才放）：
  仅当本 tick 不产电（产能门 `|speed|>0 && isSpeedRequirementFulfilled()`
  为假：停转 0rpm / 过载·冻结网络读数归零 / 最低转速门未满足）时内部
  储存 FE 自行减少约每秒 5000（每 tick 250，扣到 0 为止；有输入产电时不扣；2026-09-25 用户改量：1000→5000）；
  读数口径与产能门一致用 `getSpeed()`（过载/冻结返回 0，归并入流失判据）；
  新开关 `alternatorIdleDrain`（默认开）；`AlternatorIdleDrainMixin` 注入
  `AlternatorBlockEntity.tick` HEAD（ServerLevel 守卫 + config 门控）
- D6 马达护目镜显示改实际转速响应值（2026-09-23 新条目）：
  ① "已使用的能量"行原按面板设定值取数（`getEnergyConsumptionRate(generatedSpeed.getValue())`），
  现以 ModifyArg 直改该静态调用 float 入参为 |实际转速|（float 直通无截断）——
  D3 钳定同步生效、无信号显示 0，自驱动下与服务端实扣完全一致；② "应力量"行（Create
  `tooltip.capacityProvided`）原版即因客户端 `getGeneratedSpeed()` 恒 0
  （active/motorSpeed 不同步）而折算系数 ×0、恒显示 0 su，现对马达实例把
  折算读数替换为实际转速 → 显示 MAX_STRESS/256 × |实际映射转速|，与
  KineticNetwork 实际入网容量一致。两处均挂 `electricMotorBehavior`
  （关=透传原值）；**2026-09-27 反拖回退**：`hasSource()` 为真（Source 标签进
  客户端同步包）时两处改写统一跳过、回退原版——反拖无电时"应力量" 0 su
  （与服务端 0 入网一致）、"已使用能量"按面板原值；接受边界：通电同时被更强源
  反拖本机确有出力但显示被压，D7 锁存期若恰有外部源 ×2 显示同样丢失。
  client 侧 mixin（`ElectricMotorGoggleMixin` +
  `ElectricMotorGeneratorStatsMixin`，后者目标为 Create
  `GeneratingKineticBlockEntity.addToGoggleTooltip`，handler instanceof
  限定马达）。实际转速一律经 public `getTheoreticalSpeed()` 读取
  （mixin 继承字段 @Shadow 不受支持——findAliasedField 只解析目标类自
  声明字段，父类字段 shadow apply 期抛 InvalidMixinException，运行库
  sponge-mixin 0.15.4+mixin.0.8.7 fork 字节码核实）
- D7 马达过载锁存（2026-09-26 新条目）：进入判据 kinetic 网络过载（`isOverStressed()`）
  且 |面板|>64rpm 且运转中（active 且理论转速非零）；进入瞬间记录红石强度并冻结输出转速，
  期间一切外部更改（信号增减/撤除、面板扳手、CC setRPM）经 recompute 统一旁路直接丢弃，
  D1 维持判据旁路（撤信号也不停转）；耗电按实时 rate×2（调用点翻倍，冻结值故数值恒定）；
  服务端每 tick 方块中心 `enchanted_hit`（count=5、delta=0、speed=0.5）+
  每 20 tick `motor_overstress`（音量 0.5，单声道 ogg、attenuation 16 格，与 D4 三态音叠加共存）。
  退出：过载恢复（tick HEAD 判）或 active=false（FE 耗尽断电，TAIL 补判——CCA 主体后半才写 active）
  任一即清锁存；纯内存不写 NBT，区块卸载/重进按新进入重判；开关关闭清锁存透传原版。
  护目镜“已使用的能量”锁存期×2（客户端三项已同步状态派生等价判据：过载 + |面板|>64 +
  理论转速非零；Network/Speed/behaviour 三标签全同步）。实现：`compat.cca.MotorOverstressLatch`
 （无状态 helper）+ `ElectricMotorMixin`（HEAD 驱动/TAIL 补判/重算旁路/D1 旁路/耗电 MEV×2）
  + `ElectricMotorGoggleMixin`（显示×2），全挂 `electricMotorBehavior`。待实测。
- D8 交流发电机过载解列锁存（2026-10-14 新条目，用户拍板）：背景——发电机网络应力需求 =
  `KineticNetwork.getActualStressOf` 的 members 缓存 impact（`calculateStressApplied()`，
  CCA 恒定 MAX_STRESS/256）× |`getTheoreticalSpeed()`| 实时读数；而 Create 6.0.10 的
  `updateNetwork()` 只在 networkDirty（拓扑增删）时重算（`RotationPropagator` 传播转速只
  setSpeed、不 dirty——javap 核实），故需求随速度变化落到账本有迟滞，过载后需求残留、恢复慢。
  改为：进入判据 kinetic 过载（`isOverStressed()`）且被驱动中（理论转速非零，含负向）
  且本机已在网络账本上（`members.containsKey(self)`——读档竞态门控：读档后
  network/speed/overStressed 均从 NBT 恢复，首 tick HEAD 即满足前两项，但
  `initialize()`（SmartBlockEntity.tick 首 tick 惰性调用）尚未跑，其内 `addSilently`
  负责把存档份额从 unloadedStress 扣回并 put members、第一句即 `members.containsKey`
  早退；若 updateStressFor 抢先 put，结算被跳过、存档份额幻影残留 unloadedStress
  （应力虚高并落盘累积、解锁后双计）。门控把读档路径进入推迟到第二个 tick，
  正常放置 attachKinetics→add() 首 tick 前已入 members 不受影响）→
  置锁存 + `KineticNetwork.updateStressFor(self, 0)` 即时清零 members 缓存并触发
  updateStress→sync（本机造成的过载当 tick 解除）+ sendData + 当 tick 即播副作用；
  锁存期 `calculateStressApplied` RETURN 钩子压 0（网络 split/merge 重 add 等重缓存路径
  仍得 0，锁不被拓扑变化顶掉），服务端每 tick 方块中心 enchanted_hit×5 + 每 20 tick
  motor_overstress 音量 0.5（复用 D7 `MotorOverstressLatch.tickEffects` 同素材同参数）；
  **FE 产出同样锁 0**（2026-10-15 用户需求变更，原"锁存期照常空转产 FE——只摘应力需求、
  不断产能"口径作废）：`tick()` 内产能率 `getEnergyProductionRate(I)I` 唯一调用点
  （javap 核实 offset 67 invokestatic，本类静态方法、无重载）经 MEV 压 0，
  `internalProduceEnergy(0)` 照走、buffer 不再入账；**只锁产出、不锁输出**——buffer
  存量（默认 5000 FE）继续经六面输出 loop 流出直至放空（约 1 tick），属拍板语义。
  护目镜产能行经同签名 MEV 同压 0（`addToGoggleTooltip` 内调用点 javap 核实 offset 47；
  客户端锁存字段经同步包回写，显示与实际一致）。D5 漏电门（`AlternatorIdleDrainMixin`，
  产能门 `|getSpeed|>0 && isSpeedRequirementFulfilled()` 的取反）不受影响：锁存期转速
  非零、产能门仍为真，不会并发漏电（交互已评估）。
  退出（2026-10-15 用户拍板改口径，原"理论转速归零"作废）：理论转速与进入锁存时
  记录值（`dimblend$latchedSpeed`，进入时快照、纯内存不落盘）**不同即解锁**——精确
  比较、不加阈值（Create 转速传播是确定性浮点，同拓扑同源逐 bit 相同；split/merge
  微差导致误判解锁也接受，明确不做任何防翻动处理）；停机归零天然满足（记录值必非零，
  进入判据要求非零），新判据是旧判据超集；过载冻结只压 `getSpeed()` 读数、不动
  speed 字段，`getTheoreticalSpeed()` 不受冻结影响不误判）→ 清锁存 + updateStressFor
  恢复真实 impact（转速 0 下账本数值不变、无 sync 抖动）+ sendData；开关关闭同样
  清锁存恢复。**拍板接受项（重锁语义）**：再次满足进入判据即重新锁存——重录记录值、
  重播进入音效/粒子（latchAge 归零）；窗子原话口径"锁存的音效粒子本身就是一直播放、
  需要一直吵提醒玩家处理，柴油机 B3 波动（额定后 80%~100% 每 1~3 秒跳变）造成的
  频繁解锁→重锁不构成问题，可以不处理"。
  锁存标志经 Create KBE `write`/`read`（clientPacket=true 才写读）进客户端同步包、
  磁盘不落（与 D7 同例纯内存，区块卸载/重进按新进入重判）；客户端护目镜应力段随
  calculateStressApplied 归零整段隐藏（KBE.addToGoggleTooltip 的 Mth.equal 早退），
  显示与实际入网需求一致（客户端无法像 D7 那样从已同步量派生锁存——锁存成功时网络
  恰好不过载，故显式同步）。实现：`compat.cca.AlternatorOverstressLatch`（判据 helper）
  + `AlternatorOverstressLatchAccess`（跨 mixin 字段访问口，免 Create 目标类引用 CCA 类）
  + `compat.cca.AlternatorOverstressLatchMixin`（CCA 目标：HEAD 驱动 + RETURN 钩子
  + 锁存期产出/护目镜两处 `getEnergyProductionRate` MEV）
  + `compat.create.AlternatorLatchSyncMixin`（Create KBE write/read TAIL，instanceof 门控），
  挂新开关 `alternatorOverstressLatch`（默认开）；单测 `AlternatorOverstressLatchTest` 钉
  进出判据。待实测。


## 5. 板块 E：Simurail

- E0 架构结论（已读源码确认）：列车以 **Sable sub-level 为单位整体运作**，转向架 `PhysicsBogeyBlockEntity` 以物理轮轴挂载其上；音效按整车口径播放（E2 整车单循环、E3/E4 整车广播；仅 E6 宽轨粒子仍按转向架粒度，与现有 rumble 一致）
- E1 Simurail **自带方块**防爆防拆，仅创造模式可拆改。2026-10-20 用户补充：生存模式可以右键物理转向架（车架），使用原生界面调整参数和外观；普通右键及双手空手时潜行右键沿用 Simurail 行为。只放行方块交互，工具/物品使用仍禁止，不能借潜行扳手拆走转向架；冒险/旁观不放行。自动车钩仍由原有独立开关控制。
- E2 整车按速度播放行进音效（v1.4 口径 + 2026-09-24 整车单实例收敛 + 短促脉冲）：pitch 分段线性——
  2m/s→0.5、10m/s→1.0、16m/s→1.5；低于 2m/s 静音、高于 16m/s 钳制 1.5；
  音量固定 1.5（代码 `FULL_VOLUME`，不随速度；v1.2 ×3 口径后 2026-09-23 用户条目行进声减半：3.0→1.5）；淡入 5 秒（100 tick），淡出 1 秒（20 tick，2026-09-24 用户条目"车架停止时停止播放"）。
  **整车只由 leader 起脉冲**：同维度新鲜成员经"同子层级 / 25m 车钩邻接"连锁闭包成整列（`TrainLoopLeader`），闭包内按 identityHashCode 最小者当选 leader，只有 leader 按集群最大速度驱动包络，并以固定 1 秒（20 tick）间隔起单次 `bogey_track_loop`（间隔不随音调拉伸）；车场内 60m 开外的他车链不上，自然分离、不抢播；已知接受项：相邻股道 25m 内并排同速两车可能并入一簇（一车静默，10m 内听感无差）。BE 卸载致 mixin 停驱时孤儿看门狗（30 tick）同样快速淡出自停。
  **v1.2：仅行进循环音量×3**（用户拍板；2026-09-23 起刹车音量减半，松闸维持原音量，见 E3/E4；2026-09-23 用户条目行进循环音量减半，见 E2）。
  **根因修复（2026-09-23 用户回标"未实现"成立）**：循环以零音量淡入起播，
  但 vanilla `SoundEngine.play` 在起播计算音量为 0 且 `!canStartSilent` 时直接
  跳过（"Skipped playing sound, volume was zero"，合并 jar 字节码核实）——实例
  永不进入播放集合、tick 淡入永不执行，全车架无声。`BogeyTrackSound`
  现覆写 `canStartSilent` 恒返 true；定位仍经 sable 移动声委托逐帧变换到世界坐标。
  注意引擎钳制：`SoundEngine` 峰值响度封顶 1.0，超 1.0 部分只扩大可听距离
  （约×3 射程）。用户拍板**直接放大 ogg 本体**（ffmpeg 线性增益、峰值归一到
  -1dBFS，保循环无缝）：brake_release +8.9dB、electric_motor_loop +11.1dB、
  electric_motor_stopping +6.5dB、train_brake +22.8dB；
  bogey_track_loop（峰值 -0.7）与 startup（峰值 0.0）已满幅未动
- E3 刹车持续声（**批次 1204 重做，取代 v1.8/v1.19 的「单架沿 + 可调速度门」**）：
  **音阶 1.0、音量 0.5**（v1.4 音阶拍板；2026-09-23 音量减半；2026-12-05 用户交付定稿
  素材 `train_break_normal.ogg`，事件 `train_brake` 不再借用 `train_brake.ogg`，
  末影刹车音调同时调回 1.0）。服务端每
  `ServerLevel` 每 tick 聚合一次**真实联挂编组**（`TrainDeadmanBrake.brakeSoundGroups`：
  自动车钩真实 partner 闭包，与 E7' 同口径；chase/reward 非乘务车自己的样本剔除，
  未组装单架保留独立回退）。任一车架有效信号 `getBrakeStrength() > 1e-6` 且编组
  最大 |visualSpeed| 严格 > 4 m/s → 纯状态机 `TrainBrakeSoundState` 发一次 START
  （新单调 epoch，最多 48 条车架声源，近邻 4 m 同网格合并，按听众距离截断）。
  严格 < 2 m/s、真实信号 OFF、`ENDER_LATCHED`、`trainSounds` 关闭或来源失效 →
  同 epoch 一次 STOP；正好 4.0/2.0 维持原状态。只有真实普通信号 OFF 才回到 ARMED；
  持续 ON 期间跨低速/再提速、跨末影锁存解除都留在 PLAYED（同一连续信号周期只响
  一次，素材自然播完不重播）。编组并/拆按重叠车厢 UUID 继承 PLAYED，合并保留最老
  epoch 并为被取代 token 发 STOP；短时卸载 40 tick 内保留，超时才 STOP。客户端每
  车架一条 `TrainBrakeSoundInstance`（loop=false、音量 0.5、音调 1.0），每 tick 用
  本地 Sable `logicalPose()` 把 plot 坐标正变换到世界，跟踪不到子层级时退回包内
  世界坐标；STOP 后 20 tick 线性淡出。网络包 `TrainBrakeSoundPayload`（PLAY S2C，
  registrar "2"→"3"：bounded START/STOP enum、维度、epoch、≤48 条有限坐标源；
  旧 epoch 的 STOP 停不掉新 token）。`trainBrakeSoundSpeedThreshold` /
  `isBrakeAudible` / /dbx 面板项已删除
- E4 解除刹车时播放泄气阀音效（v1.2 确认**保留**，`brake_release` 维持原参数：音量 1.0、音阶 1.0）
- E3/E4 触发沿（E4 部分不变）：服务端 `tick()` RETURN 逐架采样松闸沿（正→0）；
  2026-09-23 根因修复保持：① 触发从 `sable$physicsTick` 移到服务端 `tick()`（静置/
  休眠列车不断沿）；② 播音坐标先 `Sable.HELPER.projectOutOfSubLevel` 投影到世界坐标
  （转向架 `getBlockPos()` 是子层级局部坐标）。松闸沿经 `TrainBrakeBroadcast` 向同列
  车架补播（半径 120m + |visualSpeed| 差 ≤1.5m/s，单次上限 48，5 tick 同维去重；
  同速并排邻车误播为 E4 接受项）。普通施闸声不再走单架沿广播（见 E3）
- E5 取消自动车钩的红石信号解锁机制（用户拍板：仅车钩，贯通框 `GangwayFrame`
  的同类红石断开逻辑不动）；实现为 `AutomaticCouplerBlock.neighborChanged`
  HEAD 取消，`simurail` 在场条件加载，新开关 `couplerRedstone`（默认开）
- E6 幻纱宽轨末地烛粒子（2026-09-22 新条目，纯客户端视觉）：车架（转向架 BE）
  世界坐标脚下（y-1）是幻纱宽轨（`railways:track_phantom_wide` 精确匹配，其他宽轨不播）时，在其 5x5 平面生成下落的末地烛粒子
  （`END_ROD` 加下坠初速，密度每 tick 每格约 40%——2026-10-15 用户拍板：范围 3x3→5x5、密度 0.2→0.4 翻倍，与 E7 锁存粒子同步改，25 格期望约 10 个/tick/车架）；动静都播；
  与行进声同粒度（按转向架）；新开关 `wideGaugeParticles`（默认开）；
  宽轨方块 id 以运行实例 railways jar（0.2.0-beta.2）注册表核实为准（2026-09-23 用户条目：仅幻纱宽轨）
- E7' 无人值守刹车锁存（v1.18 重做，仅 rotating；旧「离结构传送」废弃；2026-10-15 实测修订）：
  每 10 tick（0.5 秒）在维度 Post tick 扫描一次；转向架 tick 仅采集速度和信号，
  扫描时统一投影当前世界坐标，避免首架 tick 扫描半份登记表及沿用音效缓存旧坐标。
  编组界定：同一 Sable 子层级内的车架归为一车厢，按自动车钩的真实 partnerSubLevelID
  连接做传递闭包（含无车架的中间车厢）；不按 24 格距离猜连接，并排他车不再误并入，
  长车厢也不会因架间距过大误拆组。未加载的伙伴不强制加载、不生成虚构连接。
  逐编组问责：编组内存在 |visualSpeed| &gt; 4 m/s 的车架（编组在动），
  且编组上**没有任何**活着的非旁观玩家经 Sable 挂载站在/乘在该编组任一车厢上时，
  连续保持 `trainDeadmanGraceSeconds` 秒（默认 8.0，0.0-30.0 经 /dbx 面板可调、步进 0.1；
  0 = 首次扫描即触发，等价旧行为）后，该编组全列进入**刹车锁存**。
  值守判定是**纯 Sable 挂载**（2026-12-07 批次 1205 定稿）：玩家必须真的站在/乘在车厢上，
  站在平台边上的旁观者不再算值守；旧的「离编组最近车架的距离半径」`trainDeadmanRadius`
  （默认 32 格、8-128 可调）因此删除——全仓从来没有检测代码读它，留着只会让面板多一个
  无效旋钮（`/dbx` 面板项与快照协议 v37 同步移除）。宽限期**完全静默**（不发动作栏、
  不播预警音）；玩家回到车上、编组降到 ≤4 m/s、任意车架原始红石等级变化都清零重计。
  宽限计时按车厢存（`TrainDeadmanBrake` per-level `unattendedSince`，与锁存表同生命周期）：
  整组取**最晚**开始时间 `Math.max`（新联挂、此前有人值守的车厢按当前 tick 计），
  因此刚挂上的车厢会让整组重新计满，不会被误刹；维度卸载、停服、关开关、编组解散
  或车厢区块卸载即清。锁存期间 `getBrakeStrength()D` RETURN 经 `PhysicsBogeyDeadmanBrakeMixin`
  强制 1.0 满刹（正控/反控一致；E3/E4 沿检测同读此方法，锁存/解除自动伴随施闸/松闸音效沿）。
  值守读取直接取 `SableCompanion.getTrackingOrVehicleSubLevel(player)` 的车厢实例
  （站/乘在某车厢上即算值守，不投影坐标、不做任何距离比较）。
  **解除由编组内任意车架原始红石等级变化触发，立即解除该编组所有车厢的紧急刹车**
  （2026-10-15 后续新需求，取代此前完整通断脉冲）：0→正、正→0、正→另一正等级均有效。
  读取 Simurail 同一安全输入面上未经 E9 强度上限压顶的原始 0-15 等级，因此 1→2 等变化
  不会被默认 1 级上限遮蔽。新加载车架首采样仅建立基线，不视为信号变化。
  解除只作用于当前真实连接编组，其他列车保持自身锁存；信号变化当次更新不建立新的紧急锁存，
  下次距离扫描若仍超速且无人值守，可等满宽限后重新施加紧急刹车。接入已锁存编组的车厢同步锁存，
  拆开后各编组分别锁存/解除；临时卸载的车厢 UUID 保留状态，返回时继续按当前连接判定。
  锁存不自动解除、不随停车解除；内存态，维度卸载和服务器停止时清空，切换存档不继承。
  **锁存强制驱动网络过载（2026-10-15 窗子拍板，实施方式放权）**：意图——锁存要保持
  "掉下车=事故"而非"主动跳车=免费自动停车"，代价 = 锁存期间让驱动列车前进的 Create
  网络过载，触发动力源（CDG 柴油机）自身过载惩罚（B6：2 秒确认警告 → 4 秒引信 → 爆炸）。
  实现：`PhysicsBogeyDeadmanStressMixin` @ModifyReturnValue `calculateStressApplied()F`
  把锁存转向架的 impact 读数替换为 `TrainDeadmanBrake` per-bogey 表中的强制值；
  强制 impact 按网络当前总容量反算
  `forced = (capacity × 1.5 + 1) / max(|theoreticalSpeed|, 1)`（Create 需求 =
  缓存 impact × |理论转速|，容量与需求都随转速正比缩放，比值跨转速恒 ~1.5 倍；
  max(...,1) 防零转速——锁存时网络若停转，一旦启动立即过载）；锁存瞬间无网络回退
  65536（窗子原数，兜底）。路径选择：反算收敛在 `TrainDeadmanBrake.syncForcedImpacts`
  （服务端主线程、锁存变化或扫描周期）存表 + 显式 `updateStressFor` 立即生效/恢复
  （impact 入网络时缓存进 members，锁存/解除瞬间 Create 不会自动重算，必须显式推；
  禁止逐 tick 推——sync 抖动），MRV 钩子只读表作 split/merge 重缓存路径兜底——
  不在钩子内读网络容量：`calculateCapacity()` 迭代 sources 会顺手剔除失效 source
  （javap 核实，有副作用），且钩子会被网络更新重入调用，不干净。多个锁存转向架
  各自压自己所在网络，允许。**既定后果（拍板接受）**：过载期间整个网络停摆
  （Create 原生语义，代价本身）；同网络 D8 发电机会跟着解列（预期联动）；玩家抢救
  窗口 = 过载确认 2 秒（红石脉冲解锁/把转向架断网），引信点燃后不可挽回；过载只压
  getSpeed 读数，不影响 E7 锁存自身逻辑（用 sable 物理 m/s 速度）与红石脉冲解除路径。
  已知接受项：强制值按进入锁存时容量快照反算，之后网络拓扑变化（增源扩容 >1.5 倍）
  可能不再过量，不追踪刷新；维度卸载/重进时表随 BE 清，扫描周期内补算（至多 0.5 秒
  窗口按真实 impact 计）。不加配置键（E7' 总开关 trainDeadmanBrake 覆盖）。
  锁存车厢 UUID 完整快照经 `DeadmanLatchPayload` S2C 广播（registrar 协议版本 3——批次 1204
  在同一 registrar 增加 `TrainBrakeSoundPayload`，旧版 "2" 双端拒绝；进服/换维度由 `TrainDeadmanSync`
  补发），锁存期间客户端仅在已锁存车厢的转向架播 `PORTAL` 粒子（E6 同参数：y-1 上方 5x5、
  每格每 tick 40%、下坠初速 -0.25——2026-10-15 用户拍板范围 3x3→5x5、密度翻倍，两功能同步改）。新开关 `trainDeadmanBrake`（默认开；
  关闭即解除全部锁存并广播）+ 宽限秒数 `trainDeadmanGraceSeconds`（默认 8.0，0.0-30.0，
  经 /dbx 面板可调；0=首次扫描即触发）。`dimblend_experience` 的快照协议随面板项变化升到 v37。
  末影龙龙息幕墙的末影刹车走 `TrainDeadmanBrake.latchConsist` 另一入口，**不受宽限影响、
  始终立即锁存**（玩家追龙时列车本来就该停住）。simurail 缺席时 mixin 不应用、无登记即无扫描，
  fail-open。旧键 `offStructureTeleport` 作废自动清除，`trainDeadmanRadius` 于本批次删除。
  验证：编译及无人值守/速度门槛/宽限边界（0 秒、150 tick 未触发、160 tick 触发、回到车上重计、
  降速清零、红石清零、合入有值守车厢取 Math.max、已锁存不重开）局部单测；
  用户已确认此前距离刹车实测正确；新的信号等级变化整列解除、他列隔离与粒子同步待实机验证。
  连接语义仅覆盖 Sable 同车厢及 Simurail 自动车钩；其他模组的连接器不自动视为同列。
- E8 车架随机横向力（2026-09-24 新条目，2026-11-13 规则修订，全维度，服务端）：按 Sable 结构（`ServerSubLevel`）统一计时——
  结构内存在 |visualSpeed| &gt; 4 m/s 的启用车架期间，每隔固定 1.0 秒（20 tick，可调 0.2–32.0 秒，键名 `trainShakeDrawIntervalSeconds`）从该结构所有 &gt;4 m/s 启用车架中仅随机挑选 **1 个** 车架抽取一次，以
  min(选中车架速度/20, 1) 的概率触发；触发后仅对该选中车架施力（默认 100 pN，范围 0–1000 pN，键名 `trainAdditionalLateralForcePn`），方向为车架局部
  `getLateral()`（水平、垂直车架朝向），左右随机，持续 10 tick（0.5 秒，默认总冲量 50 pN·s）。
  作用点为选中车架方块中心（plot 局部坐标，偏离质心，带出摇摆/侧倾）。计时在服务端主线程 `TrainLateralShakeScheduler` 推进，
  结构内无 &gt;4 m/s 车架即清空计时、再次超速重新开始固定 1.0 秒计时；进行中的 10 tick 不因降速中断，且触发/持续期间在服务端主线程通知 `ChassisRailLock.notifyLateralShakePulse`。
  施力在 `sable$physicsTick` 每物理子步按质量归一化冲量记入本模组 sable 力分组
  `dimblend_experience:lateral_force`（`QueuedForceGroup.applyAndRecordPointForce`，plot 局部点 +
  局部冲量，螺旋桨/simurail 牵引同型；sable 同子步统一 applyQueuedForces），Simulated 力示意图
  可按该分组（“横向力”，默认显示）绘制；分组注册条件与 mixin 一致（simurail 在场）；
  pN 为 sable 力单位（`BlockEntityPropeller#getThrust` 同单位）。未组装（不在子层级）不计时。
  实现 `PhysicsBogeyLateralForceMixin` + `TrainLateralShakeScheduler` + 纯函数 `TrainLateralForceMath`；
  开关 `trainLateralForce`（默认开，热关闭下一 tick 清空计时与进行中施力）
- E9 转向架红石信号强度上限（2026-10-10 用户口径，2026-10-12 v1.17 调整为上限可调，全维度）：转向架
  收到的红石信号强度不高于上限的原样生效，超过上限的一律压到上限；原行为为 `getControlStrength()D` =
  信号/15 随强度线性（上限 15 即等效关闭、恢复原版）。实现
  `PhysicsBogeyBrakeSignalCapMixin`：`getControlStrength()D` RETURN 处把超过 上限/15 的强度压到
  上限/15、0 保持 0——该方法是信号唯一归一化入口，刹车力度、动力网络应力
  （`calculateStressApplied` 同按 controlMode 三分支：正控 control×stress、反控 (1−control)×stress、
  默认恒 1.0×stress 与信号无关，即默认模式本条目零效果）与 E3/E4 沿检测（读 `getBrakeStrength`）
  自动一致；`getSteerValue` 转向差值直读 `getSignal`，不受影响。
  反控模式二阶后果（接受项）：刹车恒 ≥(15−上限)/15 不归零，E3/E4 施闸/松闸沿不再触发。
  上限 `trainBrakeSignalCap`（1-15 级，默认 1 即 v1.14「视为 1 级」口径；经 /dbx 面板可调，
  旧布尔开关 `trainFixedBrakeSignal` 被上限蕴含、旧键已被自动清除）
- E10 自动车钩：类型锁定詹式 + 扳手充能（2026-11-02 用户口径，两条一起给）：
  「对于所有的列车车勾 类型均强制为 詹式车钩 扳手右键改为使车勾 充能/取消充能
  此种类型的充能会使车钩散发红石粒子效果」。
  (a) 类型一律 `KNUCKLE`：`cycleType()` HEAD 整个取消（扳手不再换类型），`read()` TAIL
  把 `type` 强制为 `SimurailCouplers.KNUCKLE`——两处都堵，因为只在 `cycleType` 拦时
  旧存档里已存成 `SHIBATA` 的车钩读档后仍是 `SHIBATA`；字段初值本来就是 `KNUCKLE`，
  新放置的车钩天然满足。
  (b) 扳手右键 = 充能 ⇄ 取消充能：`AutomaticCouplerBlock.onWrenched` HEAD 接管，
  切 `@Unique` 布尔、`setChanged()+sendData()`、播原生转轴音、返回 `SUCCESS` 挡掉原生动作。
  空手右键（`useItemOn` → `cycleLength` 改长短）不在本条口径内，保持 Simurail 原样。
  (c) **充能复用 Simurail 的「已通电」语义，不另砌物理**：`isPowered()` RETURN 或上充能态。
  该方法已经是解锁的唯一开关（`sable$physicsTick` 里解除伙伴、跳过 `findPartner`、
  `setPartner` 拒绝连挂），断钩与拒连自动一致；红石解锁（E5）与本充能并存互不干扰。
  (d) 粒子：只有扳手充能发 `DustParticleOptions.REDSTONE`（用户口径「此种类型的充能」，
  即排除红石解锁）；纯客户端视觉，按 BE `tick()` RETURN 约 34%/tick（≈7 个/秒），
  子层级位姿投影到世界坐标，未组装时用方块中心；新开关 `couplerChargeParticles`（默认开）。
  充能态经 BE 更新包同步（`write`/`read` 的 `clientPacket` 两侧都写），客户端读同步值。
- E11 扳手充能的自动取消（2026-11-02 用户口径）：
  「扳手充能的车勾在断钩 且 附近2格内没有其他sable的车钩后 会自动取消充能」。
  语义是**一次性解脱**：充能立刻断钩，两车分开到 2 格外即自动取消充能，车钩恢复可连挂，
  玩家不必记得再扳一次。判定
  `wrenchCharged && !hasPartner && !otherCouplerNear`（`CouplerChargeMath.shouldDecharge`）。
  (a) 半径 2 格与 `findPartner` 的搜索半径一致，同一把尺子；锚点取车钩方块中心。
  (b) 扫描 `CouplerChargeScan` 照抄 `findPartner` 的结构（相交子层级 + 逆位姿回局部系扫盒 +
  `distanceSquaredWithSubLevels` 量真实世界距离），但**刻意不按子层级过滤候选**——全速拉开
  时两只车钩已分属不同载具，按「同一子层级」过滤会永不命中、充能永不取消。
  (c) 不过滤对方类型/是否通电/是否已有伙伴：「附近2格内没有其他 sable 的车钩」任何一只都算。
  (d) 未加载区块一律跳过，绝不触发同步加载；伙伴区块未加载时整轮跳过（「未加载」≠「已断开」，
  不能凭无法核验的状态撤充能）。
  (e) 服务端 `lazyTick` RETURN 对账（每 10 tick）；单独散放的车钩扳一下就充能、半秒内自动取消，
  「留着只会妨碍下次连挂」属预期，不是缺陷。
- A9 虚空共存（用户拍板）：rotating 内 voidscape band 里 Voidscape `Insanity`
  的生命上限修饰符保留；我方 A3 只读写自有 id
  `dimblend_experience:far_curse_max_health`（代码已确认天然共存），叠加效果留实机验证；
  不做禁用虚空侧的 mixin

## 11. 板块 H：Create 蒸汽引擎过载两阶段（新增）

- H1 第一阶段（过载连续计时 0..159 tick = 8 秒）：引擎运转（`isValid` 贴锅炉 + `getShaft()` 非 null）
  且轴 `isOverStressed()` 时 overloadAge++；每 2 tick 在引擎中心播 `minecraft:cloud`
  （count=1、delta=0、speed=0.05），每 20 tick 播 `steam_overstress`（单声道 1.49 秒，
  1 秒间隔近无缝）。任一条件消失（过载解除/停机/轴缺失）即清零，声音粒子同时停
- H2 第二阶段（满 160 tick 当 tick）：只破仍是 `create:powered_shaft` 的格
  （`AllBlocks.POWERED_SHAFT.has`，`destroyBlock(shaftPos, true)` 按战利品表掉成 `create:shaft`），
  引擎本体保留停转；`steam_exhaust` 播 1 次 + 32 秒（640 tick）排气粒子
  （每 2 tick `minecraft:cloud` count=5、delta=0、speed=0.1），期间引擎以 `SteamEngineExhaustHeatZones`
  向 Cold Sweat 暴露岩浆温度 × 8 的高温热源（`STEAM_ENGINE_EXHAUST`，按 `logarithmic=true` 的 `^0.52` 幂律反推使实际生效温升严格为岩浆 8 倍）。过载解除不中断排气；
  引擎被拆/区块卸载则 BE 不再 tick，TTL 自动清零
- 实现 `SteamEngineOverloadMixin`（`SteamEngineBlockEntity.tick` RETURN）+ 纯函数
  `SteamEngineOverload` / `SteamEngineOverloadMath`；状态全内存态（卸载清零）；
  新开关 `steamEngineOverload`（默认开）；音效 `steam_overstress` / `steam_exhaust`
  单声道入库（`attenuation_distance=32`）

## 6. 横切约定

- 每个功能挂模组 Config 开关（默认开启）
- 所有 mixin 按目标模组存在性条件加载，单独安装本模组不崩
- **C 板块例外说明**：创造模式伪装方块为内容方块，注册期无法受 Config 控制，以 **Copycats+ 存在性**（ModList 守卫）作为加载条件；无配方、无战利品表，生存不可破坏
- 开发顺序：A → C → B → D → E
- 编译依赖对准运行实例 mods 内的实际版本 jar；参考源码 clone 到 `E:\misc` 同级目录
- **版本差注意**：clone 到的 CCA（1.21.1 分支 HEAD=1.7.1）新于运行 jar（1.5.10），且无对应 tag。写 mixin 前必须以运行 jar 的实际字节码为准（必要时反编译核对），clone 源码仅作结构导览；**CDG 例外**——B 板块已整体对齐到最新版 1.3.15（同级源码构建 jar，mixins 按源码口径编写，mods.toml 下限 `[1.3.15,)`），不再以旧运行 jar（1.3.11）字节码为准
- **构建环境**：本机默认 JAVA_HOME 为 JDK 11，每条 gradle 命令需显式 `$env:JAVA_HOME='C:\Program Files\Java\jdk-21'`
- 音效素材由**用户提供**（用户拍板），我负责接入；素材到位前相关功能用占位实现，代码先行
- **已知接受风险（A1/A2 L4）**：v1.13 起作废——快照捕获、LivingDropsEvent 拦截、重生改道均已删除，原三条风险（快照残留、连带取消、附件序列化）随之消失；现 A1 仅剩经验比率（克隆时覆盖经验字段 + 取消经验球事件），无新增在案风险
- **GameTest 共享配置纪律（2026-10-24 源码校正）**：vanilla `GameTestRunner.runBatch` 在前一批全部结束后才启动下一批，并发只发生在同一 batch 内。取值一致的共享键（维度门、SABLE_STRUCTURE_VOID_FIT、SABLE_VOID_FIT_REFIT_TICKS、SABLE_LAVA_MELT）一律走 `GameTestSableRules` 引用计数覆写（首个 acquire 应用、最后 release 还原、中途不改值），防止同 batch 用例的私有还原互踩；用例中段的临时翻转必须自己翻回（含 finally 兜底）；取值互斥的键（LIMITED_WATER：limited_water 要开、载具用例要关）仍按各类私有保存/还原

### 需用户提供的音效素材（OGG Vorbis，建议单声道 44100Hz）

| 文件名（放入 `src/main/resources/assets/dimblend_experience/sounds/`） | 用途 | 循环性 |
|---|---|---|
| `bogey_track_loop.ogg` | E2 行进声（每秒脉冲；2026-09-24 素材换 `train-running (2)`，1.14 秒立体声） | 单次短音 |
| `train_break_normal.ogg` | E3 普通刹车持续声（用户 2026-12-05 交付的定稿素材，10.01 秒单声道；事件 `train_brake`，音量 0.5、音调 1.0） | 单次长音（状态机，自然播完不重播） |
| `train_break_ender.ogg` | 末影刹车播报（用户 2026-12-05 交付的定稿素材；批次 1207 降混为 5.011 秒单声道，−13.7 LUFS / −6.4 dBTP；事件 `ender_brake`，音量 2.60、音调 1.0、全服、`Attenuation.NONE` 无衰减；无人值守 8 s 锁存与龙追末影锁存各在自己的上升沿播一次） | 单次音（one-shot） |
| `train_brake.ogg` | 龙追刹车车厢钩挂播报（事件 `brake_car_couple`，保留旧素材；批次 1204 起不再映射 `train_brake` 事件） | 触发式 |
| `brake_release.ogg` | E4 泄气阀 | 触发式 |
| `electric_motor_loop.ogg` | D4 马达运转（须单声道：立体声不做距离衰减；2026-09-24 素材换 `motor_running (1)`，1.32 秒，降混 + 增益 +11dB） | 单次音，运转期间每 5 tick 起一条（忽略时长） |

## 9. 板块 F：Simulated 物理组装器（新增）

- F1 `simulated:physics_assembler`（Simulated 模组，以 jarjar 内嵌于
  `create-aeronautics-bundled-1.21.1-1.3.0.jar`，mod id `simulated`）
  禁止摆放：生存模式禁、创造模式放行；非玩家实体放置一律拦截
- 实现为「放行放置 + 破坏自身返还」（2026-09-23 实测回改，EntityPlaceEvent
  取消方案作废）：事件只登记不取消，本服务端 tick 末尾拆除——真人玩家
  （精确 `ServerPlayer` 类判据；机械手 FakePlayer 继承 ServerPlayer 故落入
  掉落分支）`destroyBlock` 不掉落 + 物品直回背包（无提示）；
  机器/非玩家放置 `destroyBlock` 掉落（loot table 掉自身）。识别用快照
  目标状态 `getBlockSnapshot().getCurrentState()`（`getPlacedBlock()` 对
  非玩家实体返回放置前状态）。拆除延迟到 tick 末是硬约束：事件回调期间
  放置事务尚未收尾——状态虽已写入区块，快照的客户端同步/邻居通知未应用、
  取消回滚路径仍在场，当场拆会与其竞争（旧破坏自身方案的鬼影即源于此）
- 不取消事件的原因：取消仅回滚服务端快照，客户端预测（生存下
  `performUseItemOn` 直接执行 `Item#useOn` 且事后不恢复物品数量）已扣掉
  物品；服务端物品净变化为零不再下发槽位纠正——实测表现为组装器消失
  不返还。放行后两端终态一致，无鬼影无丢失
- 注册表名比对，无编译依赖；新开关 `assemblerGuard`（默认开）
- F2 simulated 便携引擎（16 色 `simulated:<color>_portable_engine`，全算同类；注册表名
  比对，无编译依赖）同一 Create 动力网络最多一台
- “同网”按连通判、与转速无关（2026-09-27 用户新口径：网络不必转起来，零转速静置也照毁）。
  Create 的 `KineticNetwork` 只在转起来后才存在，故不用 network id，改由
  `KineticComponentScan` 按 Create 连接规则逐块广搜：候选位置复用
  `RotationPropagator#getPotentialNeighbourLocations`（invoker），连接判定
  `RotationPropagator.isConnected`；只扫已加载区块、不强制加载
- 分轴静置语义：Create 离合器/顺序齿轮箱无动力源时一律判连通（倍率 1），照搬会误拆
  用通电离合器隔开的引擎。改按运转语义：原版变速箱恒连通、原版离合器通电即隔断、
  其余（顺序齿轮箱/第三方离合类）静置保守视为隔断——转起来有源后按 Create 实际倍率判
  （起转经接入钩子复扫，不会漏成永久绕过）
- 结算（服务端 tick 末，`destroyBlock(true)` 按 loot 掉落、燃料由引擎自身 `onRemove` 掉出、
  无豁免）：① 实体放置（`EntityPlaceEvent`，玩家/机械手）的新引擎所在分量已有他台 →
  新放的自毁（后来者让位；按方块查连通，机械手在 BE tick 内放置也当拍判定）；
  ② 任何动力块（重新）接入（`RotationPropagator.handleAdded` HEAD 只登记维度）→
  tick 末从该维度已加载引擎出发扫分量，N≥2 随机留 1 台其余全毁。②覆盖传动杆/齿轮/
  皮带接通、离合器/变速箱红石切换、蓝图炮/装置解体/指令写入、区块加载（存量违规读档
  即收敛）、引擎起转
- 不轮询（已砍）：只在有接入的 tick 结算，维度内已加载引擎不足 2 台连扫描都跳过；
  开关关闭期间放置登记丢弃、维度变动标记保留，重开后补结算
- 已知接受风险：跨未加载区块的那一截等其区块加载后再判；第三方分轴静置视为隔断；
  维度内 ≥2 台引擎已加载时，每次接入对含引擎的分量整体广搜一次（超大工厂有开销）
- 实现 `PortableEngineExclusivity`（事件+结算）+ `KineticComponentScan`（Create 连通扫描）
  + `PortableEngineAttachMixin` / `RotationPropagatorInvoker`；开关 `portableEngineExclusivity`
  （默认开）；运行时验证 `KineticComponentScanGameTests`（静置传动杆连通、空隙隔断、
  离合器静置/运转两态通断）

## 10. 板块 G：新条目系统（v1.5 起，一律仅 rotating 维度）

### G1 村民大师单次交易
- 村民初次获得职业时收编：转职瞬间打新鲜戳（`setVillagerData`
  HEAD，定级不打、NONE 不打、开关关闭不打），rotating 内扫描只收有戳者；
  自带职业的新生（刷怪蛋 / /summon / 自然 / 结构 / 治愈）由 `FinalizeSpawnEvent`
  在转职前补打戳；新生无业者保持无业，不做随机指派，等自然认领工作站点后收编；
  读档加载不走此事件，存量村民天然无戳、不追溯；
  傻子（nitwit）永不收编、婴儿跳过、无业跳过（获得职业后再收编）
  收编瞬间定为大师（`VillagerData` level 5），并补全该职业 1–5 级全部交易
  （每级照原版取 2 条，新人新口味）；存档老村民天然无戳、不追溯；
  流浪商人不算村民；戳持久化，重启不丢，何时交易都不影响收编
- 每个交易条目全局只能成交一次：收编/重建时全部 offer `maxUses=1`，用完永久锁死；
  已收编者的 `restock()` 由 `VillagerMasterMixin` 直接取消（需求/价格不再浮动），
  无逐条成交记录机制；其余原版行为不动
- 职业方块丢失后不掉职业：凭成交/转职记录恢复职业（或拦截掉职业转职），
  无工作站点的 fresh 大师同样保留；傻子（nitwit）无职业、跳过

### G2 只有 sable 结构上的床可交互（配套睡眠回血 2026-10-31 改版见 §17）
- rotating 内：床方块自身位于 sable 子层级内（放在列车/舰船结构上）→ 右键正常
  （睡/设重生点）；否则右键无反应（不睡、不设重生点、不爆炸）
- 只拦使用不拦破坏（拆床、搬床随意）；创造模式豁免；村民 AI 睡觉不管
- 判定走 sable API 查床坐标归属子层级（实施时按 sable jar 核实方法，
  行为以“结构上的床能用、地上不能用”实测为准）；新开关 `structureBed`（默认开）

#### G2 配套：睡眠只休息、不跳时（2026-10-20）

- 生效于原版主世界 `minecraft:overworld` 及配置的 rotating 维度；rotating 仍保留上述结构床限制，地面床不额外放行。
- 合法、可触及且未被占用/阻挡的床，白天与附近有怪时也可入睡；白天和自然天亮均不强制唤醒。其他维度的床规则不改。
- 睡眠人数达到门槛时——主世界：不跳到早晨、不强制唤醒、不清除天气，世界时钟照常自然流逝，`doDaylightCycle=false` 时仍保持暂停；rotating（2026-10-23 修订）：夜晚/雷雨恢复原版跳夜语义——跳到早晨（经 `RotatingLevelData.setDayTime` 穿透写主世界共享时钟，主世界同步天亮）、强制起床、清天气；白天小睡仍只休息不跳日（`BedRestRules.suppressesTimeSkip`：rotating 仅白天非雷雨时抑制）。跳夜修复配套在 dimblend 模块：`setDayTime` 穿透 + `TimeCommandMixin` 拦 `/time add` 对 rotating 的回声写（防穿透与主世界叠成 +2X；rotating 构造时 `tickTime=false` 本就不自增，共享时钟推进完全来自主世界）。
- 睡眠期间暂停饥饿、饱和度和饥饿消耗累积，以及 Yet Another Thirst 的口渴、解渴储备与消耗；饥饿/口渴降到零也不会在休息中造成饥饿或脱水伤害。
- 入睡后先等待 100 tick（正常速度下 5 秒），期间无回血、无爱心粒子；第 100 tick 给一次 30 秒生命恢复 II（本段睡眠不重复给），血量全交给效果自然结算、不做任何血量检测（2026-10-21 修订：原为每 100 tick 回复半颗心并封顶满血）。替换睡眠中的饱食快速回血与和平难度回血，不要求饥饿/口渴充足。起床后恢复原有消耗，下一次睡眠重新计时，即刻重新入睡也必须重新等待；不改变其他伤害/状态效果。
- 等待完成后每 20 tick 在床尾上方的真实世界位置广播 3 个爱心粒子，频率与血量无关；起床/死亡立即停止（2026-10-21 修订：粒子中心由玩家头部移至床尾，第一人称可见；原为受伤每秒 3 个、满血每 5 秒 1 个）。床尾中心经 Sable 世界位置投影封装，车辆上的床（plot 本地坐标、随载具旋转）也落到真实世界位置。
- 在这两个休息维度通过现有 `RegisterGuiLayersEvent` 包装 `VanillaGuiLayers.SLEEP_OVERLAY`，省去原版睡眠及短暂起床退场的变暗遮罩；其他维度沿用原版，停止睡眠按钮和聊天保持可用。不改写原版睡眠计时器。
- 通过 NeoForge 的入睡/继续睡眠事件和 YAT 自有 `suspendsThirst` 扩展点接入；不修改时间/睡眠人数游戏规则，不增加持久化状态。
- 验证：单测与 8 项睡眠 GameTest 通过，覆盖 5 秒等待、爱心数据包数量/频率、满血持续、起床即刻重入及原有饥渴/时间规则。实际客户端的 GUI 注册和睡眠遮罩回调在 rotating 世界上下文下验证为不调用变暗层；最终睡眠画面及真实载具床路径待玩家回归。2026-10-23 rotating 跳夜恢复：`BedRestRulesTest` 4 条锁跳夜抑制口径（主世界永不跳、rotating 白天小睡不跳/夜晚雷雨跳、其它维度不动）、`RotatingLevelDataTest` 锁写穿透（含「原版 DerivedLevelData 空实现」对照）；主世界 GameTest 语义不变仍绿；rotating 实机跳夜待玩家回归。

### G3 有限水（2026-09-30 口径，仅 rotating）
> 2026-09-29 旧口径（孤立源水降级 + 冰破坏产水 bypass + 写入归因）已于 2026-09-30 整体删除，
> 按下述新口径重做。

放冰：
- 生存模式玩家不能放置冰/浮冰/蓝冰；其它模式玩家可以
- Create 机械手（Deployer）不能放置这三种冰，与附近玩家模式无关；其它机器/假玩家不拦
- 拦截点 `BlockItem#place` 入口（`IcePlacementBanMixin` → `IcePlacementRules`）：
  机械手点空气时不发 `RightClickBlock`，事件层拦不全，故在放置层判定；双端执行防幽灵方块

源水检测：
- 每次在 rotating 写入源水（water8 = `Blocks.WATER` 且 `LEVEL=0`，经 `Level#setBlock`），
  无论来源（玩家倒桶、玩家破冰、管道、发射器、机械手、冰融化、水流成池），
  由以该格中心为球心 8 格内（三维直线距离）最近的玩家决定；旁观者不计入；
  Sable 载具上的玩家与方块按真实世界坐标计距
- 该玩家为创造模式：不检测，源水原样写入
- 其余情况（生存/冒险，或 8 格内无人）：数水平四邻（x±1、z±1）中源水或冰/浮冰/蓝冰的格数，
  ≥2 保留源水，0–1 改写为流动 water7（`LEVEL=1`，amount 7 非下落）
- 流动水、含水方块、霜冰不计入四邻；已存在的水与世界生成（`WorldGenRegion`）不动，只拦新写入
- 破冰贴原版：普通冰无精准采集破坏留水（该水同样走检测），浮冰/蓝冰不留水
- 实现：`LimitedWaterMixin`（`@ModifyVariable` 改写 `Level#setBlock` 的 state 参数，不取消不重入）
  → `LimitedWaterRules` / `LimitedWaterMath`
- 开关 `limitedWater`（默认开）+ `icePlacementBan`（默认开）

### G3 配套一：载具结构空位拟合（2026-10-10 实施）
- rotating 内给 Sable 载具的世界投影体积拟合 `structure_void`（原版
  `FlowingFluid#canHoldFluid` 硬编码排除空位），行驶载具内部不进水；
  拟合格区块保存时剥成空气再还原（不落盘）；水密要求保守覆盖取格，
  凸出载具可见几何不可避免（格粒度表达不了亚格表面）
- 凸出无害化（2026-10-11 拍板方案三）：`StructureVoidBlockPassthroughMixin`
  在配置+开关+rotating 门控下把 `StructureVoidBlock#getShape` 掏空——交互射线
  （`ClipContext.Block.OUTLINE`）全穿透，挖/打/右键/桶 POV 不再被隐形空位拦截；
  挡水、保存剥离、调度器均不动，维度外保留原版可选中语义
- 区块加载补放不走事件内联写入（2026-10-11 死锁修复，见
  `docs/sable-void-fit-chunk-deadlock.md`）：`ChunkEvent.Load` 只登记 ChunkPos，
  tick 扫描按 2 区块/轮 + `CELL_BUDGET` 预算消化，放不完回队尾
- 空 target 重试（2026-10-11）：refit 后 target 为空（plot 懒加载未就位）则留
  retry 下轮续试（静置载具不再触发位姿 refit，否则最长等一个自愈周期才拟合）；
  连续 20 轮仍空（限高外/病态）熔断退回自愈节拍，防挤占预算
- 实现：`SableVoidFit`（4Hz 扫描、2 载具/轮预算、`LinkedHashSet` FIFO 重试轮转、位姿阈值、20 周期自愈；常规预算重试不开启逐格世界核验）
  → `VoidFitVoxelizer`/`VoidFitTracker`/`VoidFitRetryQueue`/`VoidFitApplier`/`VoidFitStrip`/`VoidFitPhysicsFilter`
  + `ChunkMapVoidFitStripMixin` + `SableVoidFitBlockChangeMixin`；GameTest 11 条。
  放置预算（`PLACE_BUDGET=1024`）与拆除预算（`REMOVE_BUDGET=2048`）相互独立，未拆完的尾迹空位由
  `VoidFitTracker#materializedCellsOfChunk` 独立覆盖保存剥离、不再反向并入 `targetCells`（杜绝高速行驶下
  尾迹饥饿与多车厢过继死锁）；世界区块内无流体空气与 `structure_void` 互转短路 `SableCommonEvents#handleBlockChange`
  的 7 次 Rapier JNI 调用（水/熔岩浮力碰撞体与 plot 区块变更原样保留），干燥尾迹拆除省掉 `UPDATE_NEIGHBORS`
  （六邻格含流体时保留邻接通知供回流），区块读取统一走非阻塞 `getChunkNow`。投影 AABB 仅 Y 受世界高度钳制，
  X/Z 不做 Y 上限裁剪（2026-10-24 修复远正 Z>319 时 z0>z1 导致整列 target 为空；
  `VoidFitVoxelizerTest` 锁远 Z 覆盖与 Y 钳制）
- 开关 `sableStructureVoidFit`（默认开）+ `sableVoidFitRefitTicks`（默认 5）

### G6 岩浆熔毁 sable 结构方块（2026-10-11 拍板口径，仅 rotating；2026-10-31 车顶截断修订见 §17；2026-12-24 3 秒硬下限见本节第 3 条）
- 岩浆与岩浆流按 **sableLavaMeltSpeed 倍徒手速度**（默认 4 倍；2026-10-14 起经
  /dbx 调参面板与配置可调，0.5-64.0 步进 0.1，逐次扫描读值即时生效、已累进度
  不清零）熔毁位于 sable 结构上的方块并使其掉落：
  熔岩格与方块投影体积（旋转保守半 extent）AABB 距离 ≤0.25 即"被岩浆浇着"
  ——同格（载具驶入熔岩）与贴壳（熔岩流到空位壳边）都覆盖
- 硬度只决定速度不设阈值：熔毁耗时 = max(徒手耗时/倍率, 60 tick)（需正确工具的方块
  徒手术 divisor=100、否则 30，同原版 `getDigSpeed` 分支）——黑曜石级（50）默认倍率下
  约 62.5 秒持续浇淋才熔（等效抗岩浆），铁块级（5.0）125 tick，硬度负（基岩等）免疫；
  接触中断进度清零（与徒手停手同型）
- **3 秒硬下限（2026-12-24 需求 7，用户口径「硬度 0 的红石类也要浇满 3 秒才熔」）**：
  任何方块单次熔毁都不得快于 60 tick（`LavaMeltMath.MIN_MELT_TICKS = 60`）——每 tick
  进度硬钳制在 `LavaMeltMath.MAX_PER_TICK_PROGRESS = 1/60` 以内，**不受倍率突破**
  （`sableLavaMeltSpeed` 调到上限 64.0 也压不到 60 tick 以下：铁块原始 7.8125 tick、
  石头原始 37.5 tick 都被钳到 60；黑曜石 @64 倍原始 78.125 tick 本就在下限之上不受影响）。
  硬度 0 的瞬破方块（红石线、红石火把、中继器等）**不再按 `1/0` 即熔**：同样从 0 起累计、
  每 tick `1/60`、满 60 tick 才熔毁；倍率 ≤0 返回 0 不累计。`SableLavaMelt` 的进度表由
  `Long2FloatOpenHashMap` 改为 `Long2DoubleOpenHashMap` 并用 double 累计：`1/60` 用 float
  累加 12 轮只到 `0.99999994` 会多等一轮（65 tick），double 下 11 轮（55 tick）= `0.9166…`
  < 1、第 12 轮（60 tick）恰为 `1.0`——按 5 tick 扫描节拍实际熔穿落点在首次接触后
  60–70 tick（含 ≤5 tick 的接触发现延迟）
- 免疫清单（2026-10-14 增补）：`#dimblend_experience:lava_melt_immune` 内的方块
  一律不熔（不进接触、不累计、不掉落）——标签继承 `#create:non_breakable`
  （打包标为机械不可破坏的车辆关键部件：simurail 转向架/自动车钩）；这些部件靠
  Sable 架构（生存攻击载具方块只产生拳击冲量、不路由破坏）与 Create 清单等硬度
  以外的口径防破坏，熔毁直改 plot 存储会绕过，故显式豁免同一张清单
- 掉落：方块自身掉落规则 `Block#getDrops`（无工具/时运/精准），在投影世界位置
  生成掉落物并播 2001 破坏粒子+音效；容器内容物并入掉落并清空（防撒到 plot 存储区）
- 浇淋音效：熔毁进行中（本轮未熔、进度仍在累计）的方块每轮扫描在其世界侧投影位置
  播一次 `block.fire.extinguish`（原版灭火口径：音量 0.5、音高 2.6±0.4 随机，同
  `BucketItem` 灭火）——持续浇淋即持续嘶声，熔穿瞬间由破坏粒子/音效收尾；播世界
  坐标（播在 plot 存储格玩家听不见，`PhysicsBogeyBrakeSoundMixin` 事故口径）
- 与拟合的配合（2026-10-26 安全柱顶 + 封口格）：开关开启时 `VoidFitApplier#placeVoid`
  只保留"安全柱顶"熔岩——该格对每个 target 它的载具都是柱顶、正下方同柱下一格仍在
  target 内（实体投影，或 `VoidFitColumnTops#sealCellsFor` 给下方悬空柱顶补的封口格），
  且正下方世界格此刻是 structure_void 或 blocksMotion 方块。体素化只收非空气方块
  （`VoidFitVoxelizer#forEachProjectedBlock` 跳过 air），舱内空气不在投影里，所以
  缩放载具下的单格柱（1 格厚屋顶/甲板，下方是舱内空气；scale=1 时自身下层覆盖即
  充当屏障，见下条形状事实核对）和悬空柱顶（间隙/外挑下沿）必须先补封口格；否则
  柱顶保留的熔岩没有下方屏障，会从完整船壳漏下去（2026-10-26 修的缺口）。
  安全论证：柱顶下方是（或即将是）structure_void，原版 `FlowingFluid#canHoldFluid`
  （FlowingFluid.java:394-412）在 :408 显式排除 structure_void，熔岩无法下行；下方
  target 一旦离开（方块熔掉/投影收缩），保留格每轮 refit 重新判定（不入 materialized）
  并驱逐。多载具取交集：任一 target 该格的载具把它当中层格/悬空柱顶都否决，避免保留格
  落进另一载具的投影。柱内更低投影格照常驱逐成空位（舱内不积岩浆、不导流）；熔穿后
  投影收缩、空位与封口格拆除，熔岩向缺口推进、逐层向下。舱内空气不在投影内，熔穿层
  下方若是空腔，熔岩经熔出的洞进入空腔（原版流体行为），仍被下一层投影挡住；
  关闭后熔岩与水同被驱逐、本特性停摆
- 浇淋接触（2026-10-26 补）：`SableLavaMelt#touchesLava` 在 AABB+0.25 之外，把保守
  覆盖最高格的再上一格纳入接触——拟合格是保守覆盖，熔岩停在柱顶空位上时可能比方块
  AABB 高出近一格（按亚格偏移可达 1 格），只按 AABB+0.25 会漏判"浇在车顶上"的熔岩，
  车顶就永远等不到第一次接触；只向上多收一格，侧向/下方仍 0.25 口径
- 开关耦合（2026-10-26 登记，不改行为）：`sableStructureVoidFit` 关闭时没有拟合格，
  `sableLavaMelt` 仍照常扫描/熔毁（它只读 sableLavaMelt）——熔岩不会被挡，直接流进/
  流过载具并按接触熔毁
- 形状事实核对（2026-10-26，审计口径修正）：`VoidFitVoxelizer` 只收非空气方块，
  舱内空气不是 target；保守覆盖半 extent = 0.5×pose scale，scale≥1 时每轴
  `floor(w+h)-floor(w-h) ≥ 2` 恒成立——**scale=1 的载具每个方块每轴至少覆盖 2 格，
  柱顶正下方必是同一方块的另一覆盖格**，单格柱/悬空柱顶不出现（审计"1 方块=1 格"
  的推演与实际保守覆盖不符）。缺口只在这些情形出现：缩放子层级（scale<1 且亚格偏移
  使覆盖退化成 1 格）、世界限高夹取、或正下方是未物化的非流体方块（世界侧检查兜底
  驱逐）。因此封口格是防御性/缩放载具修复；1 格厚空心车顶/外挑甲板在 scale=1 下
  完整期间仍被自身下层覆盖挡住，只有熔穿后熔岩才经熔出的洞进入舱内/甲板下（原版
  流体行为），被下一层投影挡住；开顶货车的车厢本来就不封闭（空气与外界连通、不进
  投影），熔岩会灌进车斗，但车斗地板在完整时仍挡在下方
- 实现：`SableLavaMelt`（5 tick 一轮、2 载具/轮游标轮询；连续接触按真实 tick 差
  累计、新接触从 0 起算不预支空窗；开关停摆恢复后首扫重置计时不补发停摆期；
  倍率逐次扫描读 `Config.SABLE_LAVA_MELT_SPEED`，运行中改值即时生效；2026-12-24 起
  删除 `Double.isInfinite(rate)` 即熔特判，硬度 0 与其它方块统一走累计，`rate <= 0`
  跳过并清掉该格陈旧进度；进度 `double` 累计）
  → `LavaMeltMath` 纯函数（速率按倍率参数化，两参重载走默认值；`MIN_MELT_TICKS = 60`、
  `MAX_PER_TICK_PROGRESS = 1/60` 硬钳制）；`VoidFitVoxelizer#forEachProjectedBlock` 与体素化共用
  投影枚举；plot 读写一律 `level` + 全局存储坐标（`EmbeddedPlotLevelAccessor`
  是中心相对坐标，严禁混用）；免疫守卫在扫描枚举与熔毁执行两处各查一次
  `state.is(LAVA_MELT_IMMUNE)`（执行处复核防枚举后邻接更新改写）；柱顶索引
  `VoidFitColumnTops` 纯函数（柱顶/安全柱顶/封口格；单测 11 条）随 target 同步重建
  存于 `VoidFitTracker.VehicleFit`；refit 分两轮先物化非柱顶（含封口格）再判柱顶
  保留，补放路径同样两轮、多载具取交集；G6 相关单测 22 条（`LavaMeltMath` 9 +
  免疫标签 2 + 柱顶 11）+ GameTest 14 条（文件实际 `@GameTest` 计数：原 6 条 + 屋顶
  阻断 7 条：空心车厢/外挑甲板/逐层下降/单格柱/间隙/无碰撞封口回退/缩放 refit +
  免疫标签接线 `lavaMeltImmuneTagIsBound` 1 条；GameTestSableRules 把倍率钉为默认值，
  套件时序与服务器配置无关）。2026-12-24 需求 7 逐条复核 14 条的轮询窗口与存活点，
  **均无需改数**：熔穿轮询窗口 200 tick（40×5）、300/315 tick（15+60×5）或 175 tick
  （15 前置 + 80×2），石头落点 60–70 tick、最短窗口（逐层 175 tick）余量亦 >100 tick；
  存活点 15 tick < 60 tick 下限、黑曜石 100 tick < 1250 tick 不变；嘶声轮询 40×5 = 200 tick
  在首次接触轮即响不变。未新增 0 硬度 GameTest：0 硬度与石头同速率 `1/60`，真实载具熔毁
  路径已由 `lavaMeltsStoneBlockAndKeepsLava` 覆盖，0 硬度本身的 `1/60` 速率与「11 轮
  （55 tick）< 1.0、第 12 轮（60 tick）≥ 1.0」由 `LavaMeltMathTest` 锁定
- 开关 `sableLavaMelt`（默认开）+ 倍率 `sableLavaMeltSpeed`（默认 4.0，/dbx 面板
  可调，快照协议随新增选项升版、当前版本以 parameter-tuning 为准）；需要 Sable 在场

### G4 传送门禁令（回家通道不管）
- 下界门：rotating 内点火生成一律取消（`BlockEvent.PortalSpawnEvent` 取消，
  镜框搭好也点不着）
- 传送功能：rotating 出发的跨维度旅行凡目的地在禁令清单一律取消
  （`EntityTravelToDimensionEvent`，只看目的地、不看坐什么门）；
  清单 = 下界 + 末地（含主岛/外岛）+ 折跃门目标 + 已知 mod 维度（dimblend、
  虚空类，实施时按注册表枚举，硬编码+注释可增补）
- 折跃门方块保留（可摆可拆），传送不生效；失败静默（无提示）；
  折跃功能经 `WarpGateBlockMixin`（dimblend 字符串目标）在任意维度直接掐断
  （跨维度功能无视 rotating 作用域，用户可 veto 回 rotating 内）。
  字节码事实（dimblend 0.1.1）：`entityInside` 本体为 no-op、`portalTick` 为原版
  冷却逻辑，全 jar 无跨维度传送调用——0.1.1 本来就传不了，本取消为面向未来的保险；
  若未来走 `changeDimension` 路径，rotating 出发的由旅行禁令兜底；
  指令/死亡等非门手段不动；新开关 `portalBan`（默认开）

### G5 末影存储只能放在 sable 结构上（v1.10，**2026-11-14 已取消**）
- 2026-11-14 用户需求：取消末影箱（`enderstorage:ender_chest`）与末影水缸（`enderstorage:ender_tank`）的摆放限制；同步将末影箱配方恢复烈焰棒并将珍珠改为虚空核心（`dimblend-craft`），并在 `dimblend-blocks` 新增仅可放置于 Sable 结构的「列车末影物流箱」（`dimblend_blocks:train_ender_chest`）
- `EnderStorageStructureGuard`、`EnderStorageBlockIds`、`EnderStorageBlockIdsTest` 及配置键 `enderStorageStructureOnly` 已整体移除（旧存档服务端配置自动清理遗留键）

### G7 产蛋器内嵌鸡在 Sable 子层级不显示（2026-10-15，纯客户端修复，v6 按渲染层拆分模型，**2026-10-15 实机验收通过**）

> 前三轮「谓词翻转 + BER 兜底 + 单块重排」方案实机均未通过（BER 从未被分发），
> 已整套删除。复盘与探针证据见 `docs/createeggproduction-egg-collector-chicken-handover.md`。

- 症状：Create:Egg Production（createeggproduction 1.1.0）的产蛋器方块
  （`createeggproduction:egg_collector_block`）放在 sable 子层级内时，玻璃罩里的
  内嵌鸡不显示；孵化器正常（其模型无半透明玻璃罩、整块不透明，不受本问题影响）
- 根因：鸡几何直接烤在方块模型里（`block/texture4` 贴图的 `chi` 组），整个方块被
  mod 注册为 translucent 渲染层；translucent 画会写深度，玻璃罩组在模型里排在鸡组
  **前面**，Sable 的子层级渲染不按摄像机距离对 translucent quad 排序（原版区块
  渲染有 per-section 半透明排序），玻璃先写深度 → 里面的鸡全被深度测试剔除
- 修法：`EggCollectorModelInstaller`（`ModelEvent.ModifyBakingResult`，客户端 MOD 总线，
  `ModList.isLoaded("createeggproduction")` 门控、只按注册名匹配不引用该 mod 类）把
  `egg_collector_block` 全部方块状态变体（`inventory` 物品变体不动）换成
  `EggCollectorLayerSplitModel`：`getRenderTypes` 返回 `{cutout, translucent}`，
  `getQuads(..., cutout)` 只给鸡组 quad（贴图名 `createeggproduction:block/texture4`），
  `getQuads(..., translucent)` 给其余（底座/玻璃/草），`renderType == null` 原样全给
- 为何覆盖全部路径（字节码核实）：主世界 Sodium、Sable 单块（`SableSubLevelRenderPlatformImpl.getRenderLayers`
  → `model.getRenderTypes`，`tesselateWithoutAO(..., renderType)`）、Sable 区块化
  （`VanillaChunkedSubLevelRenderData.compileSections` → 原版 `SectionRenderDispatcher.rebuildSectionSync`
  → NeoForge 补丁 `SectionCompiler` 逐层 `getRenderTypes`/`renderBatched`）均按渲染层取 quad；
  Sable 在 Sodium 下经 `SodiumWorldRendererMixin` 挂 `drawChunkLayer(RenderType)`，随原版逐层
  调用，cutout 层先于 translucent 层 → 鸡先写深度、玻璃后混合，不依赖逐 quad 排序
- 鸡贴图 `texture4` alpha 只有 0/255（已核对 png），cutout 截断与原半透明混合观感一致；
  主世界行为不变
- 不需要 mixin、不需要 compileOnly 依赖；拆分结果按原模型返回列表引用缓存（不可变快照，
  区块编译多线程安全）
- 无配置开关（纯客户端视觉修复，非 gameplay）

### G8 车灯紫水晶激活（2026-10-20）

- DnDecor 所有前灯默认不产生自定义聚光效果；原有红石供电、亮灭和装饰状态照常运行。
- 生存/创造玩家手持紫水晶碎片右键当前车灯，激活聚光功能；2026-10-22 修订：**生存激活消耗 1 个碎片**（创造按惯例不消耗），拆除车灯不返还碎片。支持副手和潜行右键。冒险/旁观不放行。
- 仅未激活→激活时在车灯的真实世界位置播放一次 `block.end_portal_frame.fill` 音效和一阵红色红石粉粒子。再次右键不反转状态、不重播反馈。
- 激活后的灯在地面和 Sable 结构上均可投射，仍须灯自身 `lit=true`，并服从现有聚光开关与参数。
- 状态属于当前方块：`dimblend_spotlight` 默认为 false，随区块保存及 Sable 组装保留；旧存档未携带此属性时默认关闭。破坏掉落、扳手回收均不复制到物品，重新放置需要再次激活。
- 渲染仍要求 Sable/Veil 在场且未安装 Iris；本次激活机制不改变既有 Iris 兼容限制。客户端和服务端必须同步更新。
- 验证：169 项单测及 5 项实际 DnDecor/Sable GameTest 通过。可用 `:dimblend-experience:runGameTestServer -PwithHeadlights -PheadlightDecorJar=<DnDecor jar 路径>` 重跑；地面聚光已由玩家确认激活后正常，载具视觉回归待完成。

### G9 Linked Transmitter 交互修复与诊断（2026-10-24）

- 根因：linked 拉杆/按钮继承 `noCollission`，Create `LinkHandler` 的 `COLLIDER` 频率射线会穿过 linked 命中支撑块；Connected 的 `ItemUseOverrides` 又用格心伪命中并独立重射线。Sable 双端位姿差使这些独立命中在频率边界分流，客户端预测放置扣物而服务端实际只设置频率，形成假消失。
- 修复：真人 linked 交互统一使用右键事件附带的精确命中，按 `ServerboundUseItemOnPacket` 的相对 float 坐标格式量化后交给 `LinkHandler` 和 `BlockHelper.invokeUse`，不再各自重射线。`ItemUseOverrides` 保留扳手排除、提前交互、蜜脾/斧、蜡锁及潜行底座 `CONSUME`，不增加实体碰撞、不改第三方注册表。
- 边界：`FakePlayer`/Deployer 保留原路径，未经专门回归不承诺其最近槽回退已改变；蹲姿问题本轮只加运行时取证，不直接改 Sable `lastPose`，不把发射器附件说成实体碰撞源。
- 诊断：CLIENT 配置 `linkedTransmitterDiagnostics`（默认 false），`/dbx linkeddiag`（权限 2 级）可切换；无权限玩家由管理员或配置文件开启。日志前缀 `[linked-diag]`，记录双端命中、频率判定、物品/Shift/实际蹲姿/三种姿态适配/AABB，以及 Sable 的 `lastPose`/`logicalPose`/客户端 `renderPose`。dedicated server 的客户端与服务端需分别开启，不能用客户端开关代替服务端日志。
- 自动验证：`LinkedTransmitterInteractionTest` 量化单测；`LinkedTransmitterGameTests` 覆盖两个频率槽、底座提前交互、蜜脾/斧/蜡锁、潜行 `CONSUME`、FakePlayer 对照。重跑：`JAVA_HOME='C:\Program Files\Java\jdk-21' ./gradlew :dimblend-experience:test` 与 `./gradlew :dimblend-experience:runGameTestServer -PwithLinkedTransmitter`。

### G10 车灯照亮岩浆高亮（2026-10-26，纯客户端；2026-10-31 竖直岩浆柱修订见 §17）

- 需求：被前照灯光锥实际照到的岩浆高亮；用户选定样式为「发光橙色描边、1 Hz 脉动；未被相机看到的边（墙体/地形/列车车体遮挡）以约 40% 脉动 alpha 透墙显示，可见边保持全脉动 alpha」。
- 实现：`client.headlight` 的 `HeadlightLavaHighlight`（10 Hz 重算调度 + 描边绘制）、`HeadlightLavaScan`（世界扫描 + 遮挡射线）、`HeadlightLavaMath`（纯函数：照亮判定、上限、脉动、遮挡暗化）、`LavaBoxOutline`（2×2×2 包围盒并集的线框）、`LavaOutlineRenderTypes`（透墙线条 RenderType）、`LavaSurface`/`LavaEdge`。无新增 mixin。
- 照亮判定：流体为岩浆（源/流动均可）、顶面暴露（上方非同流体且非实心整方块）、顶面中心在光锥内且在射程内、`cone × attenuation > 0.04`；遮挡开关打开时再用与阴影网格同一套 occluder 判据做方块 DDA 射线（`HeadlightOccluders` + `HeadlightOcclusionMath.trace`，跳过灯所在格）。默认参数（射程 24/全角 50/强度 1）下轴向照亮到 22.1 格，软肩使离轴照亮宽度为锥半径的 84–91%。
- 描边（2026-10-26 玩家反馈改版：原「只描连通区域顶面外缘」的平面描边在列车视角下几乎贴着岩浆面、不显眼，且只覆盖顶面）：每个照亮的岩浆方块套一个**以该方块为中心的 2×2×2 盒子**（方块向六个方向各外扩 0.5 格，世界坐标 `[x-0.5, x+1.5]`，y、z 同理），相邻/重叠的盒子合并为一个体，只画这个体的轮廓线（`LavaBoxOutline`）：孤立一格 = 12 条长 2 的棱；矩形岩浆池 = 一个外扩半格的大盒；对角、台阶（流动岩浆下坡）、岩浆瀑布顶出阶梯形外壳。判据：在半格偏移的单元网格上，每条单位棱周围四个单元「1 或 3 个占用（凸/凹角）或 2 个对角占用（折痕）」才画，全空/全满/两格并排（平面）不画；共线单位棱再合并为长段。所有线段都落在方块中心平面（半整数坐标）上，不与方块面重合，不会 z-fighting，因此不再需要原 0.01 抬升。盒顶比岩浆面高约 0.6 格、竖棱伸出地面，侧面也能看到；盒子下半截埋在岩浆/地面里，由透墙层以 40% 显示。注意：间隔一格的两块岩浆（盒子在 `x+1.5` 面上相接）会合成一个盒，间隔两格才分开。照亮判定与服务端标记集不变（仍按暴露顶面）。颜色 0xFFB040，alpha 以 1 Hz 在 0.35–0.75 间脉动。遮挡暗化系数 `HIDDEN_ALPHA_FACTOR = 0.4`（`HeadlightLavaMath.hiddenAlpha`）：被遮挡（第二遍深度测试失败）的边取脉动 alpha × 0.4。
- 绘制：同一批边在 `AFTER_TRANSLUCENT_BLOCKS` 画两遍。先画透墙下层：自建 `dimblend_lava_outline_see_through` 线条 RenderType，shader/线宽/透明/顶点格式与 `RenderType.lines()` 相同，但 `NO_DEPTH_TEST` + `COLOR_WRITE`（不写深度），alpha 取脉动 alpha × 0.4，输出到主目标。注意原版 `NO_DEPTH_TEST` 对 `GL_ALWAYS` 的 setup 是空操作（它假定前一个深度类型 clear 时已关掉测试），而本阶段半透明层仍启用 LEQUAL，故用显式 `disableDepthTest` 的 `DepthTestStateShard` 并在 clear 恢复，否则透墙层仍会被深度测试挡住。然后画原有 `RenderType.lines()`（LEQUAL 深度测试、写深度）全 alpha。可见边由第二遍覆盖为全亮，被墙/地形/列车挡住的边只留下 40% 暗色下层。Fabulous 下不能直接用 `MAIN_TARGET`：其 setup/clear 均为空操作，而本阶段位于 `renderSectionLayer(RenderType.translucent())` 内、半透明目标仍绑定；透墙层因此用自定义 `OutputStateShard` 显式绑定主目标、在 clear 恢复半透明目标，使暗线以正常 alpha 混入主色缓冲（若落进半透明/物品实体目标，transparency 链的 `dst*(1-a)+rgb` 不会乘 alpha，40% 会失真）。transparency 链以主色+主深度为第 0 层再按深度合成半透明/物品实体/粒子/云/天气，已写入主色的暗线不会被后续不透明物覆盖；更近的半透明/粒子层仍会像遮住世界一样给它着色。Fast/Fancy 无后处理链且主目标已绑定，额外绑定为空操作，两遍都在不透明与半透明地形之后直接混入画面。两遍都在同一事件内 `endBatch` 各自类型，不留下深度/混合/绑定状态。
- 节流：客户端 tick，最快每 2 tick（10 Hz）且仅在光锥位姿变化时重算（灯位量化 0.5 格、朝向量化 1/64），静止灯每 20 tick 兜底刷新；单次最多 1024 个照亮方块（按相机距离保留最近）与 65536 次 section 体素读取（离灯最近的 section 优先；超出射程或调色板无岩浆的 section 直接跳过、一次体素都不读）。默认单灯估计 0.1–0.3 ms；`-Ddimblend.headlight.diag=true` 可实测（日志前缀 `[headlight-lava]`）。
- 开关：`sableHeadlightLavaHighlight`（默认 true）在 Sable 面板、与前照灯参数同属 experience 的服务端配置并经快照下发；仍要求 Sable/Veil 在场且未安装 Iris（与渲染器同一注册条件），并随前照灯总开关与强度为零关闭。
- 验证：`HeadlightLavaMathTest` 6 条覆盖锥体/射程/阈值边界、上限就近取整与乱序稳定、1 Hz 脉动、遮挡暗化系数 0.4 与 `hiddenAlpha`；`LavaBoxOutlineTest` 8 条覆盖孤立盒 12 棱与边界、并排/矩形池合并无内线、隔一格相接合并/隔两格分开、对角与台阶的凹角、半格网格轴对齐与乱序/重复输入稳定、四单元判据真值表。渲染观感（移动列车跟随、Fabulous、水/玻璃遮挡）待实机验收。

### G10 配套 A：探照灯命名与物品提示（2026-10-26）

- 命名：8 种 DnDecor 前灯经我们的 lang 文件改名为「<材质>列车探照灯」（zh_cn / en_us 各 8 条 `block.dndecor.<id>_frontlight`）。DnDecor 不提供 zh_cn，中文改名完全可靠；en_us 的同一键会被 DnDecor 自己的 en_us 覆盖，最终谁生效取决于多命名空间 HashMap 的迭代顺序（随玩家装了多少模组变化），按用户口径接受该不确定性，不做 hack。
- 提示：新增客户端 `ItemTooltipEvent`（本模块首个），实现为 `client/SearchlightTooltips`，只按注册名判定、不解析第三方类型，任何客户端都安全。8 种前灯在提示末尾追加两行灰色文案（「手持紫水晶碎片右键启用探照模式」/「探照模式可探测并标记岩浆威胁」）；仅 `create:blaze_burner`（不含 `create:empty_blaze_burner`，二者是不同物品 id）追加两行（「手持望远镜右键使其守护列车」/「探测到被标记的岩浆威胁时可发出红石信号」）。四组键均在 zh_cn / en_us 双份落地，永远可见、不受 Shift 门控。
- 行为不变：紫水晶激活仍是单向、生存消耗 1 个、拆除不返还；本轮只改名称与提示。

### G11 观察者烈焰人（Observer Blaze，2026-10-26）

- 方块 `dimblend_experience:observer_blaze`（无 BlockItem）、其 BE 与客户端 BER 仅在 Create + Sable 同时在场时注册。外观无笼子：方块模型 `dimblend_experience:block/observer_blaze` 继承 Create 座椅模型 `create:block/seat`，是 16×8×16 的**橙色**坐垫（`create:block/seat/top_orange` / `side_orange` / `bottom`，2026-11-02 由红色改橙色），破坏粒子取坐垫顶面贴图；烈焰人落在垫子上（BER 内 `PoseStack` 平移 `BLAZE_RAISE=0.125`，正好抵消 Create 模型自带的 6/16 底距；2026-10-31 由抬高 0.5 回退），火苗基线 1.075–1.375，悬浮望远镜中心 y=1.5（头顶正上方半格，`SPYGLASS_Y = BLAZE_RAISE + 14/16 + 0.5`）。碰撞形状沿用燃烧室（含 Sable 特殊碰撞形状）；选中形状 = 燃烧室形状 ∪ 坐垫半格（2026-10-30 外观调整）。烈焰人由 BER 调 `BlazeBurnerRenderer.renderShared(..., HeatLevel.FADING, ..., AllPartialModels.LOGISTICS_HAT, ...)` 画出（与 Create 仓库管理员 GUI 预览同一入口；FADING 才有动画且不画火焰贴片），头顶 0.5 格悬浮、0.5 倍大小、缓慢旋转的望远镜；头部朝最近玩家，Sable plot 内先把玩家按 `renderPose` 投影进 plot 再取水平角。
- 进入：手持望远镜（任一手）右键 **Sable 载具上** 的 `create:blaze_burner`（不是空燃烧室：`HEAT_LEVEL != NONE` 因而有 BE；也不是 `create:lit_blaze_burner`）。`PlayerInteractEvent.RightClickBlock` 双端取消（望远镜不会进入缩放），服务端先抓原方块状态与完整 BE NBT（`saveWithFullMetadata`），再 `setBlock` 本方块，生存消耗 1 个望远镜（创造不消耗），在原世界位置播一次 `entity.player.levelup`。
- 退出：潜行 + 主手空手右键。原版 `ServerPlayerGameMode.useItemOn` 在主手为空时必走 `useWithoutItem`（潜行时也走，只有「潜行 + 手持物品」才跳过），本方块在该钩子拦截：服务端把望远镜放回空的主手（放不下进背包、再放不下掉落），恢复原方块状态后把 NBT 灌回新建的燃烧室 BE（燃料、剩余燃烧时间、护目镜、创造标记全部还原），并刷新正上方盆的缓存。
- 无燃料、无热量：本方块不在 `BoilerHeater` 直接注册表、不在 `create:passive_boiler_heaters` 标签、也没有 `HEAT_LEVEL` 属性，故锅炉 `BoilerHeater.findHeat == -1`、盆 `BasinBlockEntity.getHeatLevelOf == NONE`；它没有物品处理器与 `useItemOn` 燃料路径，漏斗/溜槽/机械臂/发射器都不认它。破坏走战利品表，只掉 `create:blaze_burner` + `minecraft:spyglass`（与 Create 自身「燃烧室掉燃烧室」一致，NBT 不随物品走）；`getCloneItemStack` 给燃烧室。
- 红石：`isSignalSource` 恒真、`getSignal` 在 POWERED 时六面皆 15（弱电，等价红石块）；POWERED 变更用 flag 3 写回并通知邻居；**开启当拍**邻居即读到新电平，**关断需连续 10 tick（0.5 s）扫不到标记岩浆**才掉电（2026-11-02 防抖口径，`ObserverBlazeSignal`），掉电的那一拍邻居才读到低电平。`animateTick` 在 POWERED 时喷 3 个 `ParticleTypes.FLAME`，另由 BE 客户端 tick 每 2 tick 补 1 个——`animateTick` 是采样钩子（客户端每 tick 随机抽约 1334 个方块位置，单块命中率只有百分之几），两者合起来才是持续火苗。
- 渲染注意：BE 位于 plot 坐标，摄像机距离无意义，BER 的 `shouldRender` 恒真不剔除；且不注册 Flywheel visualizer，BER 在任何客户端都会执行（Create 自己的燃烧室用 `skipVanillaRender(true)`，其 BER 在 Flywheel 下永不执行，这正是本方案不选「给燃烧室加标记 mixin」的原因）。

### G12 服务端「标记岩浆」检测（2026-10-26，服务端）

- 定义：与客户端描边同一判据——被 **已激活且点亮** 的前灯（载具上的，或直接放在世界里的）照亮的暴露岩浆顶面。阈值 0.04、单次 65536 体素预算、1024 面上限全部沿用客户端常量。
- 共享化：`HeadlightMath` / `HeadlightLavaMath` / `HeadlightOcclusionMath` / `HeadlightOccluders` / `LavaSurface` / `LavaEdge` / `HeadlightLavaScan` / `LoadedChunks` 移入 `dimblend.experience.headlight`；扫描改成 `Level` 型，客户端描边与服务端标记集都是同一个 `HeadlightLavaScan.scan(...)`，服务端再用 `HeadlightLavaMath.anyWithin` 按观察者的半径作答。`HeadlightBeam` / `HeadlightCollector` / 全部 GL 代码留在客户端；occluder 缓存换成并发 map，因为渲染线程与服务端 tick 现在共用它。
- 灯具枚举：`MarkedLavaTracker` 按 **ServerLevel 实例**记账（维度键会让同维度的两局共用缓存），只在有观察者登记时工作，服务器停止（`ServerStoppedEvent`）或维度卸载（`LevelEvent.Unload`）即丢弃。载具来自 `ServerSubLevelContainer.getContainer(level).getAllSubLevels()`；每辆车用 `maybeHas` 按调色板剪枝扫 plot 区块，缓存**灯的位置**最多 40 tick。**世界里的灯与客户端同口径参与**（客户端 `HeadlightCollector` 对 `Sable.getContainingClient == null` 的灯同样出光束、同样描边）：以每个观察者投影后的世界中心为圆心、`observerBlazeRadius + 射程` 为半径，只扫**已加载**的世界区块（`getChunkSource().getChunk(..., FULL, false)`，绝不加载或生成区块），同样 `maybeHas` 剪枝，按区块缓存灯位置最多 40 tick。载具灯的镜头位置与朝向每轮用 `logicalPose()` 现算（客户端用 `renderPose()`），世界灯直接用方块中心与朝向；亮/激活状态每轮现读，所以开关灯不必等重扫。所有方块读取经 `LoadedChunks`（未加载区块一律当「未知」跳过），扫描与遮挡轨迹都不会把区块读进来。
- 频率与预算：整张灯表与**一次完整扫描**（与客户端同一个 `HeadlightLavaScan.scan`，同样的 0.04 阈值、65536 体素预算与 1024 面上限）最多每 2 tick 做一次（10 Hz，与客户端描边同频；2026-10-26 玩家反馈原 10 tick 窗口叠加观察者自身 10 tick 查询相位、最坏约 1 秒才出红石，改为扫描 2 tick + 观察者每 tick 查询，最坏约 0.1 秒），之后每个观察者每 tick 只对同一份照亮顶面列表做距离判定（`HeadlightLavaMath.anyWithin`）——扫描成本与观察者数量无关；查询前先用 `range + radius` 的球剪掉够不到的灯。
- 开关：`sableHeadlight` 与 `sableHeadlightLavaHighlight` 必须同时开，并沿用射程/角度/强度/遮挡四项；新增 `observerBlazeRadius`（16–64，默认 32，步长 1；2026-10-26 由 8–64/默认 24 调整）定义「顶面中心在 N 格内」的欧氏半径，见 parameter-tuning。
- 接受的偏差（用户口径）：① 服务端遮挡只测世界方块，载具（plot）方块不当遮挡——plot 方块的遮挡要按载具位姿投影，而载具外壳很少挡自己的灯；② 客户端「最近 8 盏灯」是渲染上限，服务端没有摄像机，不适用，改由体素预算兜底；③ 客户端「位姿变化才重算」的签名节流不搬到服务端，代之以固定 2 tick 节拍；④ 1024 面上限在客户端按相机距离保留最近面，服务端没有相机，按扫描顺序保留前 1024 面（只在光锥覆盖超大岩浆海时可能不同）；⑤ 世界灯按观察者周围（射程 + 半径）的已加载区块枚举，而客户端按渲染距离索引全部已加载区块，两者对「能照到本观察者的灯」一致。五处都记入已知限制。
- 验证：`ObserverBlazeGameTests` 9 条（入口消耗 + NBT 存档、世界燃烧室拒绝、退出还原燃料、副手持物时潜行退出、破坏掉落、载具灯标记岩浆通电与四类关断、世界（非载具）灯点亮观察者、两个观察者共用一次扫描但各按自己的半径作答、无热源且读已放置的盆）；半径门限、共用扫描的距离判定与灯预筛的纯函数由 `ObserverBlazeRadiusTest` 覆盖，调参行边界与协议由 `TuningOptionTest` / `TuningSignBitTest` 钉死。

## 8. 实现覆盖对账（实现完毕时点）

### Config 开关清单（server 端 `dimblend_experience-server.toml`）

| 开关 | 板块 | 默认 |
|---|---|---|
| deathExpClearRatio | A1（v1.13 重写：重生清经验比率 0.00–1.00，无视 keepInventory，经验球不掉落） | 1.0 |
| depthCurse | A3/A4 | true |
| curseBossbar | A5 | true |
| safeZone | A6 | true |
| globalBeacon | A7（全局功能；仅车载 Sable 信标全图，地面信标按原版半径） | true |
| nickname / nicknamePermission | A8（全局功能）/ 命令权限等级 | true / 0 |
| lootMapFilter | A10（全局功能：一切战利品地图最终换 1 张纸；表加载替换 + exploration_map 短路 + GLM 最终网三层） | true |
| treasureShellX | A11（全局功能：藏宝箱上方沙滩摆贝壳 X 标记，需要 dimblend-blocks 在场） | true |
| dieselEngineBehavior | B | true |
| dieselLoadGraceSeconds | B6 读档宽限秒数（开服后这段时间内柴油机不判爆，0=关闭） | 5 |
| dieselOverloadProbe | B 诊断探针（只读，输出 `[CDG-PROBE]` 日志，定位完毕可关） | true |
| dieselEngineFuelTankMb | B10（CDG 小号/中号柴油机燃料容量 mB，1000 恢复 CDG 原生；大号原生 100 不受影响） | 100 |
| electricMotorBehavior | D（含 D4 自定义音效替代 + D6 护目镜实际转速显示） | true |
| alternatorIdleDrain | D5（交流发电机无输入自放电） | true |
| alternatorOverstressLatch | D8（交流发电机过载解列锁存） | true |
| simurailProtect | E1 | true |
| couplerRedstone | E5（true=红石信号不再断开车钩） | true |
| couplerChargeParticles | E10（扳手充能车钩的红石粒子，纯客户端视觉） | true |
| assemblerGuard | F1 | true |
| portableEngineExclusivity | F2（便携引擎整网唯一，零转速也算同网） | true |
| trainSounds | E2/E3/E4 | true |
| trainBrakeSoundSpeedThreshold | （v35 作废：批次 1204 改为编组级 4/2 m/s 常量规则，键自动清除） | — |
| wideGaugeParticles | E6（纯客户端视觉） | true |
| offStructureTeleport | （v1.18 作废：E7 离结构传送已重做，键自动清除） | — |
| trainDeadmanBrake | E7'（无人值守编组刹车锁存，仅 rotating；关闭即解除全部锁存） | true |
| trainDeadmanGraceSeconds | E7' 配套（无人值守宽限 0.0-30.0 秒，0=首次扫描即触发，经 /dbx 面板可调） | 8.0 |
| trainDeadmanRadius | （v1.20 作废：值守口径改为纯 Sable 挂载，半径从来没有检测代码读它，键自动清除） | — |
| trainLateralForce | E8（车架随机横向力，全维度） | true |
| trainBrakeSignalCap | E9（转向架红石信号强度上限，全维度，经 /dbx 面板可调） | 1 |
| villagerMaster | G1 | true |
| structureBed | G2 | true |
| limitedWater | G3（源水检测） | true |
| icePlacementBan | G3（生存玩家与机械手禁放冰/浮冰/蓝冰） | true |
| sableStructureVoidFit | G3 配套（载具结构空位拟合挡水） | true |
| sableVoidFitRefitTicks | G3 配套（拟合扫描周期 1–40 tick） | 5 |
| portalBan | G4 | true |
| sableLavaMelt | G6（岩浆按 sableLavaMeltSpeed 倍率（默认 4 倍徒手速）熔毁 sable 结构方块并掉落） | true |
| sableLavaMeltSpeed | G6 配套（熔毁速度倍率 0.5–64.0 步进 0.1，运行中即时生效；经 /dbx 面板可调；单方块熔毁硬下限 3 秒 = 60 tick，倍率调到 64.0 也突破不了） | 4.0 |
| steamEngineOverload | H（蒸汽引擎过载两阶段） | true |
| itemDrainIrrigation | N1（分液池保湿：水箱有水即票据维持周围同层耕地湿润，免费、无最低水量门槛） | true |
| itemDrainCoverageRadius | N1/N2 配套（保湿/催熟半径 1–8，默认 3=7x7；由旧键 itemDrainIrrigationRadius 改名，旧值自动清除） | 3 |
| itemDrainGrowth | N2（分液池催熟：每周期随机挑一株作物型骨粉目标走原版骨粉逻辑，生效才扣水；无候选倒计时停走） | true |
| itemDrainGrowthIntervalSeconds | N2 配套（催熟周期秒 1–600；由旧键 itemDrainGrowthIntervalTicks 改名） | 30 |
| itemDrainGrowthCostMb | N2 配套（每次催熟生效扣除水量 mb，0=免费催熟；经 /dbx 面板可调） | 20 |
| itemDrainGrowthMinMb | N2 配套（存水低于此值停催熟，保湿不受影响，回水自动恢复） | 200 |
| itemDrainPipeRefill | N3（分液池管道补水：放开 forbidInsertion + 追加 UP 面流体接口，关闭恢复原版） | true |
| itemDrainNetherEvaporation | N6（下界群系分液池蒸干存水，只蒸水；Sable 载具按世界位置判群系） | true |
| itemDrainNetherEvaporationMbPerSecond | N6 配套（mB/秒，0–1500，默认 50；每 10 tick 结算，余数跨拍累加） | 50 |
| shearPinRecipes | Item 28 + 1207 Item 14（剪切销 `create:cutting/shaft` / 过应力离合器 `create_connected:crafting/kinetics/overstress_clutch` / 动力桥接器 `create_connected:crafting/kinetics/kinetic_bridge` 配方开关，默认关；由 dimblend_craft 反射读 `TuningSettings.isShearPinRecipesEnabled()`，**修改后需 /reload 生效**） | false |
| observerBlazeRadius | G12（观察者烈焰人标记岩浆探测半径，16–64 格，默认 32；/dbx 面板可调，需 sableHeadlight 与 sableHeadlightLavaHighlight 同开） | 32 |
| rotatingDimensionId | A1–A6 作用域维度 id | "dimblend:rotating" |

### CLIENT 诊断配置（`dimblend_experience-client.toml`）

| 开关 | 用途 | 默认 |
|---|---|---|
| linkedTransmitterDiagnostics | G9 linked 交互与蹲姿双端取证；`/dbx linkeddiag` 也可切换，dedicated 双端分别开启 | false |

### Mixin 清单（`dimblend_experience.mixins.json`，plugin 按模组存在性过滤）

| mixin | 目标 | 板块 | 条件（DimBlendMixinPlugin） |
|---|---|---|---|
| BeaconBlockEntityMixin | 原版信标 BE | A7 | 无条件（原版目标） |
| compat.cdg.DieselEngineRampMixin | CDG 普通/组合柴油机 BE | B | createdieselgenerators 在场 |
| compat.cdg.CdgEngineTankCapacityMixin | CDG 普通柴油机 BE（addBehaviours 油箱容量 1000 常量 @ModifyConstant） | B10 | createdieselgenerators 在场 |
| compat.cdg.CdgModularEngineTankCapacityMixin | CDG 组合柴油机 BE（构造器 + read 两处油箱容量 1000 常量 @ModifyConstant） | B10 | createdieselgenerators 在场 |
| compat.cdg.EngineThrottleLockMixin | CDG IEngine 接口（throttle 恒 1、enabled 保留有效燃油检查） | B11 | createdieselgenerators 在场 |
| compat.cdg.CdgEngineGoggleFuelHintMixin | CDG 三类柴油机 BE（包装 boolean tooltip，空箱追加两行） | B12 | createdieselgenerators 在场 |
| compat.cdg.HugeDieselEngineMixin | CDG 巨型柴油机 BE | B5 | createdieselgenerators 在场 |
| compat.cca.ElectricMotorMixin | CCA 电动马达 BE | D | createaddition 在场 |
| compat.cca.ElectricMotorSoundClientMixin | CCA 电动马达 BE | D4 | createaddition 在场（client 数组） |
| compat.cca.AlternatorIdleDrainMixin | CCA 交流发电机 BE | D5 | createaddition 在场 |
| compat.cca.AlternatorOverstressLatchMixin | CCA 交流发电机 BE | D8 | createaddition 在场 |
| compat.create.AlternatorLatchSyncMixin | Create KineticBlockEntity（write/read TAIL） | D8 同步 | createaddition 在场（handler 接口 instanceof 限定发电机） |
| compat.cca.ElectricMotorGoggleMixin | CCA 电动马达 BE | D6 能耗行 | createaddition 在场（client 数组） |
| compat.create.ElectricMotorGeneratorStatsMixin | Create GeneratingKineticBlockEntity | D6 应力量行 | createaddition 在场（client 数组；handler instanceof 限定马达） |
| compat.connected.LinkHandlerEventHitMixin | Create LinkHandler（频率处理复用按右键包精度量化的事件命中，不再独立 COLLIDER 重射线） | G9 | create_connected 在场 |
| compat.connected.LinkedItemUseOverridesMixin | Create ItemUseOverrides（linked 提前交互改用量化事件命中，跳过格心伪命中及 Connected 二次射线） | G9 | create_connected 在场 |
| PlayerStandingFitInvoker | 原版 Player（只读调用当前实际站立/蹲下/游泳适配，含 Sable 补丁效果） | G9 诊断 | 无条件（原版目标） |
| compat.create.SteamEngineOverloadMixin | Create 蒸汽引擎 BE（tick RETURN） | H | create 在场 |
| compat.create.WhistleHornBlockMixin | Create 蒸汽笛方块（neighborChanged TAIL 双边沿识别 + 特殊模式对账；useItemOn HEAD 特殊模式扳手循环音高并挡掉 Create 原生扳手动作） | L | create 在场 |
| compat.create.WhistleHornBlockEntityMixin | Create 蒸汽笛 BE（鸣笛锁定纯内存字段；音高刻度 + 特殊模式标志 NBT 落盘/更新包同步；首次 tick 对账，经 TrainHornStateAccess 访问） | L | create 在场 |
| compat.create.WhistleHornClientMixin | Create 蒸汽笛 BE（tick 张嘴驱动 + tickAudio HEAD 特殊模式音频接管/音符粒子 + addToGoggleTooltip RETURN 护目镜两行） | L | create 在场（client 数组） |
| compat.create.ItemDrainIrrigationMixin | Create 分液池 BE（tick HEAD 10 tick 降拍保湿驱动 + invalidate TAIL 摘票） | N1 | create 在场 |
| compat.create.ItemDrainGrowthBoostMixin | Create 分液池 BE（tick HEAD 催熟驱动 + invalidate TAIL 复位倒计时） | N2 | create 在场 |
| compat.create.ItemDrainPipeRefillMixin | Create 分液池 BE（tick HEAD 注水门逐 tick 双向置位自愈） | N3 | create 在场 |
| compat.create.ItemDrainNetherEvaporationMixin | Create 分液池 BE（tick HEAD 10 tick 降拍下界蒸发 + invalidate TAIL 清余数） | N6 | create 在场 |
| compat.create.ItemDrainHudSyncMixin | Create 分液池 BE（write/read TAIL：下次击发绝对 gameTime 仅 clientPacket 捎带，不污染存档） | N4 | create 在场 |
| compat.create.ItemDrainGoggleMixin | Create 分液池 BE（addToGoggleTooltip RETURN 追加灌溉/催熟 HUD 行） | N4 | create 在场（client 数组） |
| compat.yat.WaterBottleDrainPurityMixin | Create 分液池 BE（continueProcessing 内 GenericItemEmptying.emptyItem WrapOperation，水瓶倒空保 YAT 纯度组件） | N5 | create + yet_another_thirst 双在场 |
| compat.create.PortableEngineAttachMixin | Create RotationPropagator（`handleAdded` HEAD，只登记维度/引擎） | F2 | create 在场 |
| compat.create.RotationPropagatorInvoker | Create RotationPropagator（`getPotentialNeighbourLocations` 静态 invoker） | F2 | create 在场 |
| compat.create.KineticUnloadedShareMixin | Create KineticBlockEntity（`read` RETURN 快照存档份额；`initialize`/`setNetwork`/`remove` HEAD 结算） | B4 读档账本修正 | create 在场 |
| compat.create.KineticNetworkUnloadedAccessor | Create KineticNetwork（unloadedCapacity/Stress/Members 读写） | B4 读档账本修正 | create 在场 |
| compat.create.KineticNetworkLedgerTraceMixin | Create KineticNetwork（initFromTE/addSilently/add/remove/sync/updateCapacityFor/updateStressFor HEAD，只读记账本事件环） | B4 误判过载诊断探针（`CdgOverloadProbe`） | create 在场 |
| compat.simurail.PhysicsBogeyBrakeSoundMixin | Simurail 物理转向架 BE | E3/E4 | simurail 在场（simurail 硬性依赖 sable，蕴含 sable 在场） |
| compat.simurail.PhysicsBogeyBrakeSignalCapMixin | Simurail 物理转向架 BE（`getControlStrength` RETURN 把超过 上限/15 的强度压到 上限/15） | E9 | simurail 在场 |
| compat.simurail.PhysicsBogeyLateralForceMixin | Simurail 物理转向架 BE（`tick` + `sable$physicsTick`） | E8 | simurail 在场 |
| compat.simurail.PhysicsBogeyTrackSoundMixin | Simurail 物理转向架 BE | E2 | simurail 在场（client 数组） |
| compat.simurail.PhysicsBogeyWideGaugeParticleMixin | Simurail 物理转向架 BE | E6 | simurail 在场（client 数组） |
| compat.simurail.AutomaticCouplerPartnerAccessor | Simurail 自动车钩 BE（只读连接车厢 UUID，避免查询缺席伙伴触发加载或空值异常） | E7' | simurail 在场 |
| compat.simurail.PhysicsBogeyDeadmanBrakeMixin | Simurail 物理转向架 BE（tick 速度/信号采样 + `getBrakeStrength` RETURN 锁存满刹） | E7' | simurail 在场 |
| compat.simurail.PhysicsBogeyDeadmanStressMixin | Simurail 物理转向架 BE（`calculateStressApplied` RETURN 锁存强制过载 impact，读 `TrainDeadmanBrake` 表） | E7' | simurail 在场 |
| compat.simurail.PhysicsBogeyDeadmanParticleMixin | Simurail 物理转向架 BE（锁存期间 portal 粒子，E6 同参数） | E7' | simurail 在场（client 数组） |
| compat.simurail.AutomaticCouplerRedstoneMixin | Simurail 自动车钩方块 | E5 | simurail 在场 |
| compat.simurail.AutomaticCouplerChargeMixin | Simurail 自动车钩 BE（充能 `@Unique` 字段 + `isPowered` RETURN 或充能态 + `cycleType` HEAD 取消 + `read` TAIL 锁詹式 + `lazyTick` RETURN 对账） | E10/E11 | simurail 在场 |
| compat.simurail.AutomaticCouplerWrenchMixin | Simurail 自动车钩方块（`onWrenched` HEAD 接管为充能切换） | E10 | simurail 在场 |
| compat.simurail.AutomaticCouplerTypeAccessor | Simurail 自动车钩 BE（写 `type` 字段，供锁詹式） | E10 | simurail 在场 |
| compat.simurail.AutomaticCouplerChargeParticleMixin | Simurail 自动车钩 BE（`tick` RETURN 发红石粒子） | E10 | simurail 在场（client 数组） |
| compat.copycats.CopycatsObsidianHardnessMixin | Copycats+ 两根基类 | C0 | copycats 在场 |
| compat.create.CreateCopycatObsidianHardnessMixin | Create CopycatBlock 根 | C0 | create 在场 |
| BlockPropertiesAccessor | 原版 Properties（硬度豁免判据） | C0 | 无条件（原版目标） |
| VillagerMasterMixin | 原版村民（补货/掉职业拦截） | G1 | 无条件（原版目标） |
| VillagerAccessor | 原版村民（交易补全入口） | G1 | 无条件（原版目标） |
| MerchantOfferAccessor | 原版交易条目（maxUses 改写） | G1 | 无条件（原版目标） |
| LimitedWaterMixin | 原版 Level#setBlock 4 参（源水写入改写为 water7） | G3 | 无条件（原版目标） |
| IcePlacementBanMixin | 原版 BlockItem#place（冰/浮冰/蓝冰放置拦截） | G3 | 无条件（原版目标） |
| ChunkMapVoidFitStripMixin | 原版 ChunkMap#save（拟合空位序列化前剥成空气再还原，不落盘） | G3 配套 | 无条件（原版目标） |
| StructureVoidBlockPassthroughMixin | 原版 StructureVoidBlock#getShape（rotating 内掏空，交互射线穿透拟合空位） | G3 配套 | 无条件（原版目标） |
| compat.sable.SableVoidFitBlockChangeMixin | SableCommonEvents#handleBlockChange（世界区块无流体空气↔structure_void 互转 HEAD 短路，省掉 7 次 Rapier JNI 调用） | G3 配套 | sable 在场且 SableCommonEvents 类存在 |
| compat.dimblend.WarpGateBlockMixin | dimblend 折跃门（字符串目标） | G4 | dimblend 在场 |
| compat.fluid.GutterOutletBiomeProjectionMixin | Create: Fluid 集水器 BE（`handlePrecipitationCollection` 内 `getBiome`/`getPrecipitationAt` 的位置参数 WrapOperation，经 `SableWorldPosition.projectBlock` 投影到世界坐标） | Sable 结构群系投影 | fluid 在场 |
| compat.fluid.SmartGutterOutletBiomeProjectionMixin | Create: Fluid 智能集水器 BE（同上，目标方法 `handlePrecipitationCollectionFiltered`） | Sable 结构群系投影 | fluid 在场 |
| client.ItemStackNicknameMixin | 原版 ItemStack | A8 | 无条件（原版目标，客户端侧） |
| ExplorationMapFunctionBanMixin | 原版 ExplorationMapFunction（run HEAD 一切地图产 1 张纸，不跑结构搜索） | A10 | 无条件（原版目标） |
| LootTableAccessor / LootPoolAccessor | 原版 LootTable/LootPool（pools 遍历、entries 整体换引用） | A10 | 无条件（原版目标） |
| LootPoolSingletonContainerAccessor / LootItemAccessor | 原版条目类（functions/item/weight/quality 读取） | A10 | 无条件（原版目标） |
| LootPoolEntryContainerAccessor / CompositeEntryBaseAccessor | 原版条目条件、复合 children 读取 | A10 | 无条件（原版目标） |
| BuriedTreasureShellMarkerMixin | 原版 BuriedTreasurePiece（postProcess 内 createChest 之后读 boundingBox 拿宝箱坐标，调 TreasureShellMarker.mark） | A11 | 无条件（原版目标） |
| TreasureMapTradeMixin | 原版 VillagerTrades$TreasureMapForEmeralds（getOffer HEAD 返回 null，不跑结构搜索） | A13 | 无条件（原版目标，包私有嵌套类按 targets 指定） |
| compat.cdg.OilChunksSavedDataMixin | CDG OilChunksSavedData（`getBaseOilAmount` / `getChunkOilAmount` 新区块抑制无限并按 10% 折算有限储量） | §19.3 | createdieselgenerators 在场 |
| compat.cdg.OilScannerItemMixin | CDG OilScannerItem（`inventoryTick` 新区块同步按 10% 缩放高低储量判定阈值） | §19.3 | createdieselgenerators 在场 |
| compat.create.DisplayLinkUnlimitedItemMixin | Create DisplayLinkBlockItem（`getMaxDistanceFromSelection` HEAD 返回 `Integer.MAX_VALUE`） | §19.4 | create 在场 |
| compat.create.DisplayLinkUnlimitedTargetMixin | Create DisplayLinkBlockEntity（`getTargetPosition` HEAD 直接返回 `worldPosition.offset(targetOffset)`） | §19.4 | create 在场 |
| client.SableCritParticleInitMixin | 原版 CritParticle（构造器内预跑 `tick()` 期间临时压空 `sable$trackingSubLevel`） | §19.1 | sable 在场（client 数组） |
| compat.create.CrushingWheelControllerParticleMixin / CrushingWheelControllerBeParticleMixin / CrushingWheelKineticEffectParticleMixin / CrushingWheelRotationIndicatorMixin | Create 粉碎轮与粉碎轮控制器粒子发射入口（作用域标记 `CrushingWheelParticleScope`） | §19.1 | create + sable 双在场（client 数组） |

事件处理器（非 mixin）：DeathRules（A1，LivingExperienceDropEvent + PlayerEvent.Clone）、DepthCurse（A3/A4）、CurseBossbar（A5）、SafeZoneSpawnGuard（A6）、SimurailBlockGuard（E1）、TrainDeadmanSync（E7' 锁存状态进服/换维度补发；规则本体 `TrainDeadmanBrake` 在 Simurail 在场时显式注册维度 Post tick 与卸载/停服事件，mixin 仅采样）、PhysicsAssemblerGuard（F1）、CreativeTabContents（C/K，dimblend-blocks 创造栏登记）、NicknameCommand/NicknameSync（A8）、VillagerMasterRules（G1，含职业记录附件/restock取消/掉职业恢复）、StructureBedGuard（G2）、PortalBan（G4）、ExplorationMapLootFilter（A10，LootTableLoadEvent 战利品表加载时把地图条目替换为纸条目）、PaperInsteadOfMapsLootModifier（A10 第三层，NeoForge 全局战利品修饰器，最终把地图堆换成 1 张纸）。

### 依赖接线（C 板块例外为版本级对齐）

| 目标 | 对齐方式 |
|---|---|
| Create 6.0.10 | maven.createmod.net `6.0.10-281`（版本级对齐） |
| Copycats+ 3.0.4 / CCA 1.5.10 / Simurail 0.0.0-a / Sable 2.0.5 | 运行实例 jar 原样复制（字节级对齐，compileOnly） |
| CDG 1.3.15 | 同级源码 `E:\misc\Create-Diesel-Generators`（1.21.1 分支 HEAD=1.3.15）构建 jar（compileOnly） |

### 已知限制（在案）

- **Sable 结构群系投影（2026-09-30）**：结构方块在 plot 坐标里，plot 区块群系是结构创建时烤入、之后不再更新，结构开到别的群系后集水器等仍按创建时的群系判降水（雨天收细雪）。修法两层：① Sable 本体新增 `biome_projection`（`BiomeManager#getBiome` 把 plot 坐标投影到结构当前世界位置；`Level#isRainingAt` 与 `ServerLevel#tickPrecipitation` 内 `Biome#getPrecipitationAt` 的位置参数同样投影），对所有模组的 `level.getBiome(plotPos)` 生效；② 本模组对集水器 `getBiome`/`getPrecipitationAt` 做同口径投影（幂等，不依赖 Sable 构建版本）。**残余限制**：`Biome` 的温度方法只收 `BlockPos`、无 level，无法在内部反投影，所以其他模组直接对 plot 坐标调 `Biome#getPrecipitationAt/shouldSnow/shouldFreeze`/温度方法时，群系已对但海拔修正（Y>80）仍按 plot 的 Y（约建筑高度中点，等效世界 Y≈128）、冰面噪声按 plot 的 XZ，只影响基础温度约 0.15~0.21 的群系的雪/雨边界。运行验证：`SableBiomeProjectionGameTests`（需带 `biome_projection` 的 Sable 构建）、`GutterOutletBiomeProjectionGameTests`（`-PwithFluid`）。
- CDG 巨型柴油机（PoweredEngineShaft 出力、不实现 IEngine）不在 B 板块覆盖内
  （v1.2 第二版起由 B5 覆盖，本条作废，保留备查）
- Simurail 0.0.0-a 方块注册表仅 PhysicsBogey/AutomaticCoupler 两项（CenteredGangwayJoint 有类无条目）；升级 Simurail 需重核 E1 清单
- D2 映射后马达实际转速 ≠ 滚动面板显示值（规格固有结果，面板保留原设定）
- **D3 口径细化（复核在案）**：面板 |设定|≤4rpm 时按面板直通——面板设为 2rpm 时全信号档实际 2rpm，低于 D3 的"最低 4rpm"下限。"最低 4rpm"约束的是**映射公式**的输出下限（信号 1 档 = 4rpm），非面板设定下限；如需面板低于 4 也钳到 4，需另行拍板
- **E2-E4 运行 jar 差异（2026-09-19 字节码核实）**：spec E0 原拟"恢复 PhysicsBogeySounds 被注释的 track 通道"——**运行 jar 0.0.0-a 无 PhysicsBogeySounds 类**（新版源码才有），音效系从零实现。刹车强度运行 jar 为 `getBrakeStrength()D`（spec 依据新版源码写的 `getGroupBrakeStrength()` 不存在）；刹车状态不在渲染同步包内，E3/E4 只能服务端沿检测（2026-09-23 起挂服务端 `tick()`，见 E3/E4）
- **E3/E4 升级风险 T1（2026-09-23 复核登记；批次 1204 收敛）**：新版 simurail 源码已有 `getGroupBrakeStrength` 组播语义（Axle 改调组播）。批次 1204 的普通施闸声已改为编组级聚合（每架仍读 `getBrakeStrength()`，但真实联挂编组只发一个 START，同沿多个车架不会再合唱）；E7' 的强制满刹是每架 RETURN 覆盖，组播后仍恒 1.0，无影响。升级时仍须重核松闸沿：组播会让同编组多个车架同时落沿，`TrainBrakeBroadcast` 的 5 tick/120m/同事件去重已保证合成一次
- **E2 口径（v1.1 新映射）**：pitch 分段线性（2m/s→0.2、10→1.0、16→1.5；<2 静音、>16 钳制 1.5），音量固定 1.0，淡入淡出 100 tick；仍以同步的 visualSpeed（b/s）门控，不查 hasTrack（车轴字段客户端不更新，恒旧值）；脱线但仍有速度的车架会播循环——接受
- **D4 口径（v1.1：阈值 16→64rpm）**：用户补供 startup/stopping 素材，实现为三态（启动→循环→停转）；启动音与循环同时起（启动音盖住循环头，不解析 ogg 时长）；行为开关开启时 CCA 原版马达声被整体静音替代
- **E2 客户端 tick 前提**：客户端子层级客户绘图需 tick 转向架 BE（tick()V 客户端分支存在渲染插值代码，推定成立）——实机听音验证为最终实证
- **N2/N3 分液池（2026-10-23 补录在案）**：① N2 催熟「生效才扣」的已知边界——个别 `performBonemeal` 实现零世界变化仍计生效并扣水（竹子顶端被挡/树苗长成失败），严格前后快照检测覆盖不全故不采用；本催熟不走 `BonemealEvent`，靠骨粉事件联动的第三方模组感知不到。② N3 管道回注——加工流体物品的当拍有 1-tick 注水关窗（`continueProcessing` 收尾复位 `forbidInsertion` 晚于本头置位，下一拍自愈）；热切换不调 `invalidateCapabilities`，缓存 UP 面接口存在性的消费者（如 Create 管道）热开启后顶面注水可能需一次方块更新才开始
- **G11/G12 观察者烈焰人（2026-10-26）**：① 服务端「标记岩浆」遮挡只测世界方块，载具方块不算遮挡，与客户端描边的可见性可能在该情形下不一致（已接受）；② 灯表（载具灯与世界灯分表）最多缓存 40 tick，新放/拆掉的灯最迟 2 秒后才被服务端看到（灯的亮灭与激活状态现读，不受此限）；③ 世界里的灯与载具灯同口径参与（与客户端一致）；服务端只按观察者周围（探测半径 + 射程）的**已加载**区块枚举世界灯，扫描、遮挡轨迹与灯状态回读都不加载/生成区块——未加载区块里的岩浆、遮挡与灯一律跳过，客户端按同样的「缺区块即空」口径处理；④ 一个跟踪器每 2 tick 只扫一次、所有观察者共用，1024 面上限在服务端按扫描顺序截取（客户端按相机距离，只在超大岩浆海时可能不同）；⑤ 载具在 Sable 物理里是刚体，会落到地面——GameTest 因此等载具静止后再摆世界侧的岩浆与观察者；⑥ 破坏掉落不含被替换燃烧室的燃料/护目镜（与 Create 自身一致），只有潜行退出会还原 NBT。
- **N6 分液池下界蒸发（2026-10-26）**：按**群系**判定、不按维度——任何下界群系（含旋转维度下界带、模组下界群系）都蒸发；Sable 结构方块先投影到当前世界位置再取群系，列车行驶中逐拍取当前位置，不缓存。与管道回注同拍竞争时按当拍实存水扣：回注补多少扣多少，水箱水位不保证稳定；SIMULATE 因并发/组件失配不足时本拍不扣，且不补扣（避免停机后集中扣水）。

### 游戏内运行验证清单（待实机，当前仅构建通过）

- A 板块：A3-A5 冒烟 ①-⑨；A1 比率矩阵实测（比率 1.00/0.50/0.00 × keepInventory 开/关：重生经验一致、经验球不掉落）+ 饰品栏/墓碑类 mod 组合（物品不再经本模组，确认不丢不复制）；A6 worldgen 实测（含 tag 补强——钻头/锯/机械臂拦截实测）；A8 tooltip/命令实跑
- B：点火爬梯实测（16→+2/4s→额定→波动 76.8~96）；过载闩锁与重新加油触发；双开关矩阵（depthCurse 关 + curseBossbar 开）
- C：粱蓝图打印、物品栏显示、生存不可破坏、扳手只撕材质
- D：红石 1/8/15 档转速映射实测、能耗纯线性（4~7rpm 不再按 8 计）、无红石停转、负面板对称映射、CC setRPM 路径
- E1：生存玩家交互全拦、爆炸不毁、创造可编辑、机器钻头 tag 拦截实测
- **E2-E4/D4 音效**：列车行驶循环随速度、刹车/松闸触发音、马达三态音实机听音验证（启动验证已完成：三个新 mixin 应用成功、0 ERROR 到主菜单、6 ogg 全进 jar）
- v1.1 增补实机项：C0 全体伪装硬度（挖原版/创造变体手感+爆抗）、C3 伪装板（蓝图/物品栏/生存不可破坏/扳手撕材质）、F1 组装器（生存禁摆无提示+创造可摆）、E5 车钩红石不断开（贯通框仍断开）、D4 64rpm 阈值、E2 新映射听感（2/10/16 三点音调+5秒淡入淡出）、A9 虚空 band 内诅咒与 Insanity 叠加上限显示
- 模型装饰器实机视觉、列车移动 BE 同步、mixin 运行时应用（启动日志确认）、mixin plugin 过滤（卸载 CCA/CDG 后日志确认）
- 启动验证（2026-09-19，TrainTripWorld 实例实测两轮）：mod 加载、common setup、全部 mixin 应用（defaultRequire:1 下存活即实证）、0 ERROR/FATAL 到主菜单；期间修复 NeoForge 版本范围硬阻塞（[21.1.251,)→[21.1.249,) 解耦）与 example 脚手架残留
- 启动验证（2026-09-23 v1.7 批次，dev runClient + CCA 临时 localRuntime）：createaddition 1.5.10 加载、CCA Initialized、Sound engine started 到主菜单，0 ERROR/FATAL/InvalidMixin；本批 4 个 mixin（SoundClient 改版 + AlternatorIdleDrain + Goggle + GeneratorStats）随 CCA BE 注册完成 apply；dev 环境 mixin 库为 sponge-mixin 0.15.2+mixin.0.8.7（fabric fork）。实机听音/看数仍在待办
- G7 实机项（2026-10-15 验收通过）：TrainTripWorld 实例放产蛋器于 sable 结构内（单块/多块子层级各一）与主世界各一，确认玻璃内嵌鸡可见、明暗与周围方块一致、玻璃仍半透明、孵化器不受影响、物品栏图标正常
- L 板块实机项：储罐+汽笛（无热源）邻接蒸汽引擎/柴油机/电动马达各放红石，验证鸣笛音效对应、张嘴+音符前冲、持续供能只播一次、播放中断电淡出且立即复电可重播、特殊模式无 Create 原生汽笛叠加（另在有热源锅炉上复核）；256/512 距离衰减与左右方向感听音；Sable 结构上同验（声音随结构当前位置）；特殊模式非潜行扳手逐格改音高（2026-12-14 起反向为递减：1.0→0.9、0.0→2.0 回绕；三档尺寸切换、动作栏回显、潜行拆除不变、普通模式扳手仍循环尺寸），听感核对 2^(v−1)（1.0 原声 / 0.0 低八度 / 2.0 高八度）；护目镜两行文案（蒸汽/柴油/电动三种种类）与面板已无 9 键汽笛行
- M 板块实机项：夜视仪开夜视后电量 50%/25%/10% 三档遮罩深度观感校准（50% 应无遮罩、10% 应严重干扰视线）、电量耗尽自动关夜视后遮罩消失、F1 隐藏 HUD 时遮罩随图层一同隐藏、帧率对比无感（对照原噪点版的 FPS 拖累）
- N 板块实机项：新存档（YAT 组件水链路）催熟生效+默认恰扣 20mb 复测、无候选倒计时停走与作物出现自动恢复、保湿建票拉满与维持、管道侧面/底面/顶面注水与关开关恢复原版、护目镜与 Jade 两行文案同口径、热改半径/周期/单次消耗配置生效
- O 板块实机项：生存挖掘汲水器/高压泵/锥形喷嘴/扁平喷嘴/水桶控制器各掉自身物品、扳手潜行拆卸返还物品（修复前两者皆凭空消失）

### 复核闭环状态（截至第 25 轮）

| 板块 | 首轮 | 增量验证 | 状态 |
|---|---|---|---|
| A1/A2 | 1高3中5低（全属实） | 通道 A **通过**（含归一化硬化采纳） | ✅ 闭环 |
| A3/A4/A5 | 1中2低（全属实） | 通道 A **通过**（第 2 轮） | ✅ 闭环 |
| A6/A7 | 1高1中2低（全属实） | 通道 A **通过**（第 2 轮） | ✅ 闭环 |
| A8 | 5低（无高中） | 通道 A **通过**（第 2 轮） | ✅ 闭环 |
| C | 2中1低（全属实） | 通道 A **通过**（第 2 轮） | ✅ 闭环 |
| E1 | 1中3低（全属实） | 通道 A **通过**（第 2 轮；tag 补强专项核证；non_breakable tag 不受开关控制的例外口径已注释在案） | ✅ 闭环 |
| D | 4高5中2低 + 修复期 6 项（全属实，含字节码误读纠偏×2） | 通道 B 回退（`ff66c9db`，原 agent adcc6814 收尾中断）+ 通道 A 续 ×2：7/7 全关（4 阻断点=build 不可见的 apply 类错误）、1 低措辞修正后**终止条件达成** | ✅ 闭环 |
| B | 2高3中4低（全属实）+ 3 修复引入项 | 第 4 轮增量 **通过**（"循环终止条件达成"；**遗留 fluctFactor 首额定 tick = 接受现状**（代码未变，B 侧第 5 轮逐字节核验一致）。如日后采纳重置，必须覆盖全部三条点火路径：闩锁解除、燃尽复位、**红石停转复位**——只改前两处会让红石闪断场景复现遗留 factor 首额定 tick） | ✅ 闭环 |
| E2-E4/D4 音效 | 2中2低（全属实） | 通道 A **通过**（4/4 全关 + 观察项采纳 remap=false；中1 双声叠加、中2 幽灵声、低3 过时注释×2、低4 首 tick 误播；复核侧字节码独立核实：E2 客户端 tick 前提成立、CCA tickAudio active 单读无状态机残留、sable 路由机制与车勾先例同型、双端类加载安全） | ✅ 闭环 |
| v1.1 增补（C0/C3/F1/E5/D4-64/E2新映射/A9） | 3低（ModSounds注释残留16、panel蓝图取材对齐、车钩客户端漂移；全属实，无高中） | 通道 B 回退（首轮 agent 结束）第 2 轮：2/3 全关，残留 ModSounds:27+过渡注释 → 修复；第 3 轮（原 agent 通道 A 复活验证）：残留清零、CCA 目录 16 零命中（B 板块 CDG 的 16rpm 为合法除外）、**终止条件达成**。panel 不对齐 beam 系核实后有意为之（Create 链无该接口）；车钩改双端 cancel；启动验证（21:56 新 jar，0 ERROR 到主菜单、panel 模型警告清零、defaultRequire:1 存活） | ✅ 闭环 |
| B4 过载爆机（原闩锁作废） | 0 真实问题（首轮即通过）+ 2 处文档债（javadoc 仍写闩锁为主语） | 独立全量复核**通过**：RETURN 内 destroyBlock 无重入/更新风暴；false 基本不可达、E1 与 CDG 零交集、闩锁兜底自洽；单方块只破本体、升级件经 onRemove 另掉、两战利品表掉自身；B1-B3/守卫/门控完整。文档债已修（mixin+CdgEngineState 改"爆机为主、失败回退闩锁"表述）。待实机：爆机掉落/升级件 pop/余油不返还 | ✅ 闭环（待实机） |
| v1.2 代码+B5 | 2中3低（全属实） | 首轮：中1 B5 计时无条件推进（停机照涨致重启丢爬梯）、中2 音量 3.0 只扩射程不提响度；低：B5 无闩锁回退、文档债×3、respawn 未清方向记忆。修复：enabled 门控+复位、过载后移（他人应力不牵连）、闩锁给0/加油解闩；ogg 本体线性增益归一 -1dBFS（brake+8.9/loop+11.1/stopping+6.5/train_brake+22.8，另二满幅未动，ffmpeg；3.0 保留射程）；回退对齐 B4；文档债+respawn 全清。第 2 轮（通道 A）：仅剩 spec E2 增益入库一行 → 第 3 轮补后**终止条件达成**。启动验证（23:12 新 jar，0 ERROR 到主菜单、defaultRequire:1 存活） | ✅ 闭环（待实机：B5 ramp/波动/爆机、音效听感、本底噪声） |
| M 夜视低电量噪点 | 3低（全文档项，代码 6 风险点全无问题） | 首轮：P1 清单标题计数 6→7 未同步、P2 「libs/ 仅剩…」枚举漏 createfirefightingadd/hardcore_nvg、P3 缺 M 板块 spec 条目；已修（另顺修 build.gradle:141 同型过时枚举注释）。第 2 轮（通道 A，原 agent）：4/4 全关、常量逐项对账一致、无新增问题，**终止条件达成** | ✅ 闭环（待实机：50%/25%/10% 密度观感校准、耗尽消失、F1 随图层隐藏） |
| G2 rotating 跳夜恢复 | 2中（全属实）：①`ServerLevelTickTimeMixin` 前提错误成死代码（rotating 构造即 `tickTime=false`，`tickTime()` 体不执行，无双倍流速可拦）+ 四处机制误述；②`/time add` 逐 level 相对写经穿透叠成 +2X 回归 | 通道 A **通过**（第 2 轮，逐项 file:line 证据）：死 mixin 删净零残留、三处文档改写为 tickTime=false 真实机制；新增 `TimeCommandMixin`（`addTime` 内唯一调用点、private static、require=1 应用实证）跳过 `instanceof RotatingLevelData` 回声写；单测独立复跑绿、GameTest 两轮红均为记录在案 sable 抖动签名 | ✅ 闭环（待实机：rotating 跳夜到早晨/白天小睡不跳日/强制起床清雨、`/time add` 单倍生效） |
| 分液池催熟组件水探头 | 0（首轮全量即通过） | 独立复核字节码级坐实根因链（`FluidTank.drain` 按类型+组件匹配→新存档供水链路附加组件→裸探头失配 "cannot drain"）；全模块 drain/fill 调用点排查无同类裸探头（保湿只读不消耗、铜水槽探头派生自 SIMULATE 实栈、铜龙头走数量重载）；回归用例对旧代码必红（fill 保组件）、断言恰扣默认 20mb；无技术债。~~spec 文档债在案：分液池板块（保湿/催熟/管道回注）无条目~~ → **2026-10-23 已补录销账（板块 N，用户拍板「补」）** | ✅ 闭环（待实机：新存档复测催熟+扣水、无作物停走复测） |
| 汽笛音高九项进 tune 面板 | 1中1低（全属实）：①快照协议版本未升版（快照每选项一值，仓纪律每增删选项必升版）；②parameter-tuning.md 主设置表缺汽笛行 | 通道 A **通过**（第 2 轮，逐项 file:line 证据）：`TuningNetwork` registrar "23"→"24" 注释同步、parameter-tuning.md 三处版本号一致 24（含两处历史残留 22 顺修）、主设置表补 3 行（沿用柴油过载合并行风格）；其余 `registrar` 通道独立不受影响；修复 diff 零新增问题 | ✅ 闭环（待实机：面板翻页渲染、缺引擎 mod 灰显、改值即时生效；发布需双端同版本 jar） |
| spec 分液池板块补录（板块 N） | 2低（全属实，纯文档字面值偏差，同在运行验证行）：①「六面注水全收」与代码不符（实为 DOWN/侧面/UP 三面 1000mb）；②`pipe_refill_toggle` 批次归属不精确（三面注水用例在默认批次） | 通道 A **通过**（第 2 轮）：P1/P2 修复文本与 `ItemDrainPipeRefillGameTests` 断言逐字对码一致、与 N3/实机项自洽、无新增问题；首轮已全量核过 N1-N5 机制描述、Config/Mixin 表新行、日期归因、8 个 GameTest 批次名全部属实 | ✅ 闭环（文档债销账） |

**审计链更正**：D 板块的"最小正确结构 6 条"提炼自 B 复核报告的经验教训（name-only target、ServerLevel 守卫前置、跃迁 setChanged、附件 codec 等），不宜记作复核侧"D 板块指引"；D 第 1 轮验证载荷曾误发 B 复核 agent（未达），已重发至 D 复核 agent（`adcc6814`）并确认送达。

复核教训沉淀：① javap 缩写注释（无 owner 前缀的 Methodref）≠ invokeinterface——@At target 写 owner 前需 -v 常量池实读；② SERVER 配置在专用客户端不加载，任何双端方法读 SERVER config 前必须 ServerLevel 守卫前置；③ 转速映射类逻辑的"当前值 vs 原始额定"判据必须用原始额定（首轮抽取后当前值恒低于额定）；④ 无 serializer 的附件不跨区块卸载——需要跨卸载的状态必须 serialize；⑤ **父类声明的 BE 方法不能用类级 HEAD @Inject 注入（Mixin 0.8.5 仅遍历目标类 methods）——必须调用点级 INVOKE 注入**；⑥ panel 类映射的源必须是权威设定值（ScrollValueBehaviour.getValue），不能是已映射的运行值（getRPM 读 motorSpeed 会反馈坍缩）。

## 7. 决策记录

### libs jar 清单（第三方 addon 编译依赖）

> **2026-11-03 再次收敛，这是当前状态**：`dimblend-experience/libs/` 目录已删除。除两个没有
> 公开坐标的 jar 外全部改走公共 Maven，那两个 jar 全仓只保留一份（`dimblend/libs/`，入库）。
> 因此**干净检出即可 `./gradlew build` 全部 8 个模块**，CI 也已从“只构建 4 个模块”改为构建全部。
>
> | 依赖 | 现在的形态 |
> |---|---|
> | Create Simurail | `files(rootProject.file("dimblend/libs/simurail-1.21.1-0.0.0-a+ecd2dd3.jar"))`，入库 |
> | Sable cui-modded | `files(rootProject.file("dimblend/libs/sable-neoforge-1.21.1-2.0.5_cui-modded.jar"))`，入库 |
> | Cold Sweat 2.4.2 | `maven.modrinth:cold-sweat:a4MuLEBd` |
> | Create: Fluid | `curse.maven:project-1346709:8400173`（= **2.1.4**，不是 2.0.1，见下） |
> | Create: Fire Fighting Add 0.2.1-beta | `maven.modrinth:create-firefighting-additions:s0eGgxnc` |
> | hardcore_nvg 1.1.2 | `curse.maven:project-1074175:6333351` |
>
> **Create: Fluid 的版本偏差（必读）**：CurseForge 上该项目 1.21.1 线是 `1.2.4` 之后直接跳到
> `2.1.4`，**没有 2.0.1**；运行实例里那份 2.0.1 是私有构建，公开源拿不到。2.1.4 里本模块用到的
> 7 个类（含嵌套类 `CopperSinkBlockEntity$CopperSinkTank`）全部存在，编译可通过；但
> **编译基线是 2.1.4、运行基线仍是 2.0.1**，这是真实偏差，不是零漂移。若实机出现
> `NoSuchMethodError` 一类签名问题，把 2.0.1 放回 `dimblend/libs/` 并把依赖改回 `files(...)`
> 即可回退；备份在 `E:\misc\dimblend-libs-archive\2026-11-03-pre-ci-maven\`。
>
> **Sable 只剩一份且必须是 833 类那一版**：git 里原先追踪的那份是 831 类，缺
> `dev.ryanhcode.sable.util.SubLevelRainColumn`（挡雨渲染与 Cold Sweat 湿身共用这一个判据），
> 与运行实例不一致；2026-11-03 已换成与 `TrainTripWorld/mods/` 逐字节一致的 833 类版本
> （6,217,687 字节）。上游 maven.ryanhcode.dev 的官方 2.0.5 只有 826 类、没有
> `SubLevelRainColumn` / `SablePhysicsTuning` / `biome_projection`，**不能**替代。
>
> 2026-09-25 单仓更新：开源三件（Copycats+ / CCA / CDG）与 sable-companion 已改走
> Maven 定点版本（见 `dimblend-experience/build.gradle`、`dimblend-blocks/build.gradle`），
> 不再需要本地 jar。

#### 历史清单（2026-09-19 从实例复制，保留作运行时版本对账）

2026-09-19 从实例 `E:\misc\TrainTripWorld\mods` 原样复制到 `./libs`（字节级一致，SHA-256 已核对）。
CDG 1.3.15 除外：2026-09-20 起 B 板块对齐最新版，jar 由同级源码
`E:\misc\Create-Diesel-Generators`（1.21.1 分支，`mod_version=1.21.1-1.3.15`）
`build/libs` 构建产物复制而来（旧 1.3.11 jar 已移出 `libs/`，如需回退从实例 mods 目录取回）。
运行实例同步确认（2026-09-20 核实）：`E:\misc\TrainTripWorld\mods` 内已为
`createdieselgenerators-1.21.1-1.3.15.jar`（与 `libs/` 同构建产物，`IEngine#getFuelThrottle`
经 javap 确认存在）——B 板块编译基线与运行实例一致，无版本错配。
`libs/` 当时整体不入库（**2026-11-03 已废弃该做法**，改为全仓唯一 `dimblend/libs/` 并入
版本控制）；新环境编译前按同名从实例 mods 目录复制回来（CDG 1.3.15 按上述来源）：

| jar | 模组 | 版本 |
|---|---|---|
| `copycats-3.0.4+mc.1.21.1-neoforge.jar` | Create: Copycats+ | 3.0.4 |
| `ColdSweat-2.4.2.jar` | Cold Sweat | 2.4.2（2026-10-31 从实例 mods 目录原样复制；车厢内不湿身 mixin 的编译基线，目标 `WorldHelper#isRainingAt` 经 javap 核实签名 `(Level,BlockPos)Z`） |
| `createaddition-1.5.10.jar` | Create: Crafts & Additions | 1.5.10 |
| `createdieselgenerators-1.21.1-1.3.15.jar` | Create: Diesel Generators | 1.3.15（同级源码构建） |
| `simurail-1.21.1-0.0.0-a+ecd2dd3.jar` | Create Simurail | 0.0.0-a（本地构建） |
| `sable-neoforge-1.21.1-2.0.5_cui-modded.jar` | Sable | 2.0.5（cui-modded 定制构建）。2026-10-31 起须为含 `dev.ryanhcode.sable.util.SubLevelRainColumn` 的构建——挡雨渲染与 Cold Sweat 湿身共用这一个判据 |
| `fluid-2.0.1.jar` | Create: Fluid | 2.0.1（CurseForge 包，无公开 Maven；从运行实例 mods 目录原样复制，与实例一致） |
| `hardcore_nvg-1.1.2-neoforge-1.21.1.jar` | Hardcore Night Vision Goggles | 1.1.2（MCreator 模组，无公开 Maven；2026-10-23 从正式包 `D:\Downloads\TrainTripWorld_1.21.1-NeoForge_21.1.249\mods` 原样复制——注意 dev 实例 `E:\misc\TrainTripWorld\mods` 历史装的是 basic_nvg（无限夜视版），已对齐换为 hardcore 版） |

依赖形态：`compileOnly files(...)`（编译可见、不进 runtimeClasspath、不进 POM）或
`compileOnly "maven.modrinth:…"/"curse.maven:…"`；需要运行测试时按需把相关依赖临时提升为
`localRuntime`。CDG 已固化为开关：
`./gradlew :dimblend-experience:runGameTestServer -PwithCdg`（build.gradle 按 `withCdg` 属性加
localRuntime，默认不加，dev 运行仍与实例对齐）。

| 轮次 | 决策点 | 结论 |
|---|---|---|
| 1 | 第三方依赖来源 | 模组均开源：clone 源码到同级目录；编译对准运行实例 jar |
| 1 | 电动马达身份 | Create: Crafts & Additions |
| 1 | SimRail 身份 | Create-Simurail（源码在同级目录） |
| 1 | A2 重生点 | 参考 dimblend 模组语境：字面 (死亡x, 66, 5) |
| 1 | A3 生命上限下限 | 最低保留 1 点（半颗心） |
| 1 | A6 生成拦截口径 | 仅拦自然生成，玩家/机器间接生成放行 |
| 1 | A7 信标范围 | 车载信标（Sable 子层级）为所在维度全体玩家；地面信标按原版半径 |
| 1 | A8 输入方式 | 命令为主 |
| 2 | A1–A6 生效维度 | 仅 `dimblend:rotating` |
| 2 | 刷怪笼归类 | 玩家侧，放行 |
| 2 | B4 过载恢复 | 不自动重启，需重新加油 |
| 2 | E1 保护对象 | Simurail 自带方块 |
| 2 | 音效素材 | 用户提供，我接入 |
| 3 | 虚空 band 扣上限 | 与 Voidscape Insanity 共存（各动各的 modifier id），不禁用虚空侧 |
| 3 | 伪装硬度 | 全体 copycat 方块（含 Create 本体三件套）统一黑曜石硬度；创造变体仍生存不可破坏 |
| 3 | 伪装板基底 | Create 本体的 CopycatPanelBlock（非 Copycats+ Board） |
| 3 | 组装器禁摆范围 | 生存禁、创造放行 |
| 3 | 车钩红石 | 仅车钩，贯通框不动 |
| 3 | E2 音量 | 固定满音量，只做 pitch 映射+淡入淡出 |
| 4 | HUD 换位整条 | 忽略（bossbar 保持顶部原位，band 条不动） |
| 4 | v1.3 z256 HUD | bossbar 方案作废，改常驻护甲列进度条（见 z256-bar-requirement.md）；band 条是否重叠留实机确认 |
| 4 | 松闸音效 | 保留，维持原参数 |
| 4 | A4/C1"未实现"标注 | 开发侧已实现，记"已实现待实测"，以实机为准 |


## 12. 板块 K：Create 创造模式传动件（dimblend-blocks，v1.11 新增）

> 来源：2026-09-29 用户粘贴的 dimblend-blocks 批次 + 当日拍板澄清（「创造传动杆 =
> 只有创造能放置的传动杆；生存只能套壳、扳手拆壳、扳手互转，不能调方向不能拆除，
> 也不能变成蒸汽引擎的一部分」）。

- K1 创造模式传动杆（`creative_shaft`）：行为同 `create:shaft`，差异：
  - 生存完全不可破坏（硬度 -1 + 阻爆 3600000 + 无战利品表），仅创造可放置/破坏
    （`CreativeOnlyBlockItem` + `getStateForPlacement` 创造门 + `EntityPlaceEvent`
    兜底守卫，与板块 C 同套纪律）。
  - 扳手不可拆（生存）；旋转/互转/拆卸按模式分派（**2026-09-29 两轮拍板**）：
    **创造**恢复 Create 原版扳手语义——普通右键先拆支架否则绕点击面旋转轴、
    潜行右键拆卸不掉落（创造可拆可放，无需互转补偿手势）；
    **生存**不能调方向不能拆——裸轴普通右键 ⇄ 变 `creative_cogwheel`
    （同轴同含水，`switchToBlockState` 保 BE/转速/支架），潜行右键无操作。
  - 可套壳（安山/黄铜）：`EncasingRegistry` 注册自有 encased 变体；**encased 状态
    潜行扳手拆壳**回 `creative_shaft`；encased 普通右键创造=旋转、生存=无效。
    Create 原生套壳不消耗壳物品、拆壳不返还壳（6.0.10 字节码核实，issue #6309
    关为既定行为），照搬对称。
  - **永不与蒸汽引擎连接（零代码成立，勿加拦截代码）**：引擎→轴的判定全是注册身份
    判定——`SteamEngineBlock.isShaftValid` 用 `AllBlocks.SHAFT.has(state)`、引擎 BE
    用 `instanceof PoweredShaftBlockEntity` 认领——自定义方块天然不被认领，引擎只是
    不工作、无任何副作用；`pickCorrectShaftType` 同样不会把本方块换成 powered_shaft。
  - 金属横梁套壳分支已剔除（原版会把轴换成普通 girder-encased-shaft，丢失创造属性）；
    PoleHelper 连放谓词扩展认本方块（照 C 板块 helper 模式）。
- K2 创造模式齿轮（`creative_cogwheel`）：同 `create:cogwheel`（仅小号，不做大齿轮），
  约束同 K1；生存裸齿轮扳手右键 → 变 `creative_shaft`（K1 的互转另一半）。
  齿轮物品继承 `CogwheelBlockItem` 保留对角/嵌入放置 helper UX（谓词 instanceof 判定），
  另加创造门。
- K3 识别色（2026-09-29 拍板，同日改色）：旋转本体渲染统一改用自有贴图模型
  （`dimblend_blocks:block/creative_shaft|creative_cogwheel`）——**乌木齿轮**
  （齿环 texel ×(0.58, 0.46, 0.38) 深暖褐）+**黑铁杆**（轴杆 texel
  ×(0.50, 0.56, 0.66) 深青灰），创造版与原版一眼区分；blockstate/物品模型/
  visual partial 同步指向；套壳外壳保持 Create 原色（开口内轴件为识别色）；
  BER 回退路径沿用 Create 渲染件不染色（目标实例 Flywheel 常开，可接受）。
- encased 变体 4 个（`creative_andesite_encased_shaft` 等）：无物品形态（与 Create 一致）；
  encased 齿轮的 `TOP_SHAFT`/`BOTTOM_SHAFT` 翻转与普通右键旋转一并禁用。
- BE 类型自有（白名单注册期固定，同 C 板块理由）：`creative_bracketed_kinetic`
  （BracketedKineticBlockEntity，轴+齿轮，支架行为继承即满足）、`creative_encased_shaft`
  （KineticBlockEntity）、`creative_encased_cogwheel`（SimpleKineticBlockEntity）。
  渲染：Flywheel visual + BER fallback 双注册复用 Create 渲染件（齿轮不能复用
  `BracketedKineticBlockEntityVisual::create`——其小齿轮分支是 `AllBlocks.COGWHEEL`
  身份判定，自定义齿轮会被画成轴，故轴/齿轮用自写小工厂选 partial）。
- 蓝图取材一律 `ItemRequirement.NONE`（encased 类覆写）；应力影响/容量不注册
  （`BlockStressValues` 查不到即返回常量 0.0，javap 核实，与 Create 轴的 setNoImpact 同效）。
- encased 变体外壳无 CT 连贯（Create 的 EncasedCogCTBehaviour 绑定其自有 BE 类型 + CTModel
  包装 + CasingConnectivity 三条本板块均不接入，相邻套壳件外壳贴图不连通；纯视觉，勿误判为 bug）。
- 放置守卫按快照旧状态判别「放置 vs 互转/拆壳」（`CreativeKineticGuard`）：NeoForge 服务端
  `ItemStack.useOn`（`CommonHooks.onPlaceItemIntoWorld`）会对物品 use 期间的全部 setBlock
  补拍快照并补抛 EntityPlaceEvent——扳手 `switchToBlockState` 同格替换自家方块也会落入。
  快照旧状态是本板块方块 → 同格转换（放行，生存可用的扳手操作）；旧状态是空气/他物 →
  新放置（非创造一律取消并回滚）。**v1.11 实测缺陷修复在案**：旧版只看放置物一刀切，
  把扳手互转/拆壳误判为放置，生存下回滚 + FAIL（GameTest 复现钉死）；
  服务端 GameTest `CreativeKineticsGameTest`（11 条：生存互转双向、生存潜行不拆、
  生存潜行拆壳、守卫负向分支、创造旋转×3、创造潜行拆卸、encased 齿轮创造端面翻转、
  生存 encased 无效）常驻防回归。

## 13. 板块 L：列车汽笛（2026-10-21 新增，2026-10-24 / 2026-10-26 修订；2026-10-31 改「沿开始、电平结束」，见 §17）

> 来源：2026-10-21 用户追加需求 + 两轮拍板澄清（电池组答②按 CCA 1.5.10 实际注册
> 更正为电动马达+模块化电池；多引擎方向优先级「都可以」→ 定 前→后→左→右→上→下；
> 范围仅静止世界+Sable 结构；距离 256 全音量/512 衰减至零、立体声、无视遮挡；
> 音符粒子方案；忽略延长管长度；无功能开关）。2026-10-26 音高改版（用户口径）：
> **撤销「音效 × 尺寸 9 键 pitch 配置」**，改为每支汽笛自带音高值、扳手像音符盒一样
> 逐格循环、尺寸随音高档位、播放音高 2^(v−1)，进入特殊模式重置 v=1.0。
> **2026-12-14 用户拍板把扳手循环方向反过来**：逐格 −0.1、0.0 后回 2.0
> （1.0→0.9→…→0.0→2.0→1.9→…→1.1→1.0），原「+0.1、2.0 后回 0.0」作废。
> **2026-10-26 用户拍板规则 B**：起播后一定播满全长，红石断电不切歌（短 ON 段会把汽笛
> 切成听不见的气声）——见 L1 / L1'。

- L1 触发语义（2026-10-26 规则 B 改版，用户拍板）：蒸汽笛六面邻接引擎方块时，
  **不管所附储罐有无热源**，红石上升沿播放对应音效一次，并**一定播满素材全长**。实现挂
  `WhistleBlock.neighborChanged` TAIL（`WhistleHornBlockMixin`）只认 POWERED false→true
  上升沿：起播即锁定到素材时长结束，**下降沿刻意不处理**——断电既不清锁也不下发停止包
  （旧版 07de94e 的「断电约 4 tick 淡出、重新供能可立即重播」已撤销：短 ON 段会把汽笛切成
  听不见的气声）。锁定期间的上升沿（快速时钟、连续扳动拉杆）一律无视；锁定过期后持续
  高电平也不重播，须断电再上电产生新的上升沿。锁定存纯内存字段
  （`TrainHornStateAccess`，卸载/重进清零，不落盘）。
- L1' 客户端跟随（2026-10-26 规则 B）：起播后客户端窗口（声音、张嘴、音符粒子）与声音实例
  都跑到截止 tick，**红石断电不缩短、不淡出、不收窗口**。旧版「断电对账」（按客户端方块
  状态电平停播；以及为修起播包与 `POWERED` 方块更新跨 tick 的竞态而加的沿触发窗口状态）
  随规则 B 整段移除，竞态路径不再存在。只有显式停止包、汽笛方块失效、重新起播（先精确
  停止旧实例）与登出（`TrainHornClient#reset`）会提前收尾。
- L2 引擎映射：Create 蒸汽引擎 → `train_horn_steam`；CDG 三种柴油机
  （普通/巨型/组合，instanceof 三类）→ `train_horn_diesel`；CCA 电动马达/模块化
  电池 → `train_horn_elec`（CCA 1.5.10 旧 `accumulator` 已从注册表移除，字节码
  核实，电动组仅此两种）。多引擎邻接按方向优先级取第一个命中：以汽笛朝向为基准
  正面→背面→左→右→上→下（附着储罐一面永不命中）。不考虑 Create: Sound of Steam。
- L3 播放表现：客户端窗口内汽笛张嘴（`WhistleHornClientMixin` 驱动
  `LerpedFloat animation.chase(1.0, …)`）+ 音符粒子沿汽笛朝向锯齿推进前冲
  （每 12 tick 一脉冲、脉冲内前移 0.12/tick；NoteParticle 第一槽为颜色参数，
  按音效种类配色 steam 0.6/diesel 0.08/elec 0.35）。**邻接引擎的整个特殊模式期间
  （与红石通断无关）**，`tickAudio` HEAD 无条件取消 Create 原生循环汽笛、chiff 与蒸汽
  粒子；判定直接读客户端方块与邻接，避免开始包到达前漏原声，也不受供电状态影响——未通电
  时原生声本就不会响，而正在播的火车汽笛片段不会被任何电源相关判据掐断。
- L4 声音路由：服务端自定义 payload（`train_horn`，pos+kind+pitch+start，协议版本 2）
  按 Sable 投影后世界坐标广播 528 格内玩家；客户端按位置保存
  `TrainHornSoundInstance`，窗口到期自然播完（规则 B 后断电不停止，见 L1'）；重新起播前
  精确停止旧实例、登出清理全部句柄，显式停止包与汽笛方块失效走淡出（停止动作位保留，
  当前服务端无生产方）。声音使用 Attenuation.NONE（OpenAL 不做距离衰减但保留世界坐标声像=
  立体声方向性），每 tick 手算音量曲线：≤256 格全音量、256→512 线性衰减、≥512 静音
  （初始 512 外不起播）；无视遮挡。**在案口径**：广播只在动作发生瞬间按距离过滤——
  触发时刻 528 格外的玩家中途走近不补播残段（3 秒一次性音效，持续追踪玩家 proximity
  的代价不成比例）。素材已降混单声道（立体声源 OpenAL 不做空间化，同 D4 先例）。pitch
  仍服务端权威：**触发时刻取本支汽笛的 v 算 2^(v−1)** 随包下发，客户端不读本地配置
  （无双端漂移），值域恰好是引擎钳制区间 [0.5, 2.0]。
- L5 距离/时长常量：锁定时长=素材实测（ffprobe 单声道版 steam 2.60s→55 tick、
  diesel 3.04s→64、elec 2.78s→59；取整规则 = ceil(秒×20)+3），换素材须同步改 `TrainHorn.HornKind`。
  （2026-10-22 elec 换正确素材：用户补供 `TrainHorn_Elec (1).ogg` 3.43s，
  原 `TrainHorn_Elec.ogg` 3.04s 为发错的素材，已降混单声道入库替换。
  2026-10-26 elec 再换 `TrainHorn_Elec (2).ogg`（2.78s）并做响度处理：降混单声道 → 170 Hz
  四阶高通（去 50–220 Hz 电机隆隆声/颤动）→ 4× 过采样慢限幅（250 ms 释放，拉平包络）→
  tanh 软削波（用户接受少量失真换响度）→ 快限幅 → 头 8 ms / 尾 0.3 s 淡入淡出（去起止爆音）→
  Vorbis q6；成品 −6.4 LUFS，解码样本峰 −0.18 dBFS（游戏按 16 bit 解码，不削顶）。
  原素材立体声 160 kbps、8 kHz 以上已被截掉，高频无法恢复；处理脚本与候选试听版留在
  仓库外 `E:\misc\_horn-elec-2026-10-26\`。）
- L6 范围：静止世界 + Sable 结构（声音按结构当前世界位置路由，粒子/声像每 tick
  重投影跟随）；Create contraption（活塞/轴承上的汽笛）不管。**在案限制**：Sable
  结构旋转（yaw）后音符粒子的「前冲」方向取 plot 坐标系的汽笛 FACING，不随结构
  姿态旋转（位置投影正确、方向不投影）——需求口径只对声音承诺结构路由，粒子
  方向不在承诺内；如实机观感明显再取 subLevel 姿态旋转向量。
- L7 特殊模式与每支汽笛的音高（2026-10-26 新增，取代撤销的 9 键配置）：
  - **特殊模式 = 六面邻接引擎**（与红石供电无关）；标志持久化在汽笛 BE
    （`DimBlendWhistleSpecial`），音高刻度同处落盘（`DimBlendWhistlePitch`）。
  - **进入**特殊模式（引擎新邻接，或汽笛放置/读档后首次 tick 发现邻接而标志为假）：
    v = 1.0、Create 尺寸 = MEDIUM。**离开**只清标志（不保留特殊语义）；再进入再次重置。
    对账在 `WhistleHornBlockMixin` 的 neighborChanged TAIL 与
    `WhistleHornBlockEntityMixin` 的首次 tick（`TrainHorn#reconcile`）。
  - 音高刻度以**整数十分位 0..20**存（v = tenths / 10，避免浮点漂移），随 BE NBT
    落盘并经 Create BE 更新包（`sendData` → `writeClient`/`readClient`）同步客户端。
  - **扳手循环**（note block 式，2026-12-14 用户拍板反向）：特殊模式下非潜行右键
    Create 扳手 → v −= 0.1、0.0 后回 2.0（`TrainHorn.cycleTenths`：
    `clamped <= 0 ? 20 : clamped - 1`，从默认 1.0 起为 1.0→0.9→…→0.0→2.0→1.9→…→1.1→1.0，
    21 格一整圈）；**不发任何声音**（鸣笛只认红石上升沿）；动作栏回显
    「列车汽笛 音高=1.2」。挂点 `WhistleBlock.useItemOn` HEAD：Create 6.0.10 的扳手
    点击在该方法对非汽笛物品返回 PASS 后由 `ServerPlayerGameMode.useItemOn` 转
    `WrenchItem.useOn` → `IWrenchable.onWrenched`，因此接管时返回 SUCCESS 同时挡掉
    原生扳手动作；潜行（原版蹲姿在进方块交互前就改走物品 useOn）与普通模式原样放行
    （普通模式扳手 = `WhistleBlock.getRotatedBlockState` 循环 SIZE，保持原样）。
  - **尺寸随 v**：0.0–0.6 SMALL / 0.7–1.3 MEDIUM / 1.4–2.0 LARGE。改档写 Create 的
    SIZE 方块属性（同 Create 扳手路径的 `setBlock(..., 3)`），并显式镜像上方延长管的
    SIZE（延长管模型按自身 SIZE 选形，只改汽笛会大小不一致）。
  - **播放音高 = 2^(v−1)**：1.0 原声、0.0 低一个八度（0.5）、2.0 高一个八度（2.0）。
  - **护目镜**（Create `IHaveGoggleInformation#addToGoggleTooltip`，实现在
    `WhistleHornClientMixin` RETURN）：特殊模式在 Create 自带 pitch 行之后追加两行——
    「当前处于特殊工作模式「列车汽笛」」与「<蒸汽/柴油/电动>：音高=1.2」。音高读 BE
    同步值（服务端权威）；种类在客户端按与服务端同一套六面邻接判定取
    （`TrainHorn#kindAt`）。
- 运行验证：`TrainHornGameTests`（create 组：蒸汽触发+kind 断言/无引擎静默/规则 B 断电
  不清锁且锁内上升沿无视、锁后断电再上电才重播/持续高电平不重播/引擎邻接进入并重置音高
  与尺寸/贴引擎放置首次 tick 对账/扳手递减循环穿过两个尺寸边界与 0.0→2.0 回绕（刻度/
  尺寸三档/动作栏/静默）/离开与再进入重置/普通模式
  扳手保持 Create 默认/尺寸档位同步上方延长管（含 0.0→2.0 回绕同步 LARGE）/NBT 往返与更新包同步/触发包音高 2^(v−1)/
  快速通断 1 tick 高 1 tick 低每锁窗口只播一次、锁内上升沿全无视/周期 20 短于锁定窗口的
  时钟每窗口只播一次）、
  `TrainHornPitchTest`（单测：递减循环 1.0→0.9、1→0、0→20、20→19 与 21 格整圈、
  越界钳制后循环（99→19、-5→20）、档位边界 0.6/0.7 与 1.3/1.4、2^(v−1) 三点与全程钳制内）、
  `TrainHornPayloadTest`（start/stop codec）、`TrainHornCdgGameTests`（-PwithCdg：
  三种柴油引擎各自触发、方向优先级 背面>左侧 / 正面>背面、柴油进入特殊模式重置音高）、
  `TrainHornCcaGameTests`（-PwithCca：电动马达、模块化电池各自触发、电动进入特殊模式
  重置音高）。

## 14. 板块 M：夜视仪低电量渐褪（2026-10-23 新增，同日修订为渐褪；2026-10-31 改用户分段曲线，见 §17）

> 来源：2026-10-23 用户追加需求——夜视仪电量低于 50% 时给低电量视觉反馈（原始
> 提案为白噪点，密度随 50%→0% 增多，10% 时严重干扰视线）；同日用户实测噪点版
> 拖 FPS 且伤眼，拍板改为「50% 起逐渐褪去夜视效果」。
> 用户确认包内装的是 hardcore_nvg（有电量版，非 basic_nvg 无限夜视版）。

- M1 口径：夜视开启（`NightVision=true`）且剩余电量 `Percent<50` 时，客户端在
  世界画面上叠一层随电量线性加深的**黑色整屏遮罩**，模拟夜视亮度逐渐褪去——50%
  起透明，0% 时不透明度 85%（10% 时≈上限的 80%，对齐原噪点版的「严重干扰」
  参考增量）；负电量按 0% 钳制。整屏一次 fill，无逐像素绘制（噪点版每帧数千次
  单像素 fill 是 FPS 拖累根因）；仅客户端渲染，不回写任何状态；无功能开关。
- M2 读数来源：hardcore_nvg 的玩家附件 `hardcore_nvg:player_variables`
  （`HardcoreNvgModVariables.PLAYER_VARIABLES`）——`Percent`（double 0–100）为剩余
  电量（该 mod 电量即物品耐久，夜视生效期间每 tick 耐久 -1），`NightVision`
  （boolean）为夜视开关；服务端每 tick `syncPlayerVariables` 同步到本人客户端，
  图层直接读本地附件，无自定义网络包（反编译核实，证据 /tmp/hnvg/）。
- M3 图层顺序：`NvgBatteryFadeLayer` 经 `RegisterGuiLayersEvent#registerBelowAll`
  挂在全部 HUD 层之下——只压暗世界画面，准星与快捷栏等 HUD 保持原亮度。hardcore_nvg 缺席时 `ModList` 守卫不
  注册图层，lambda 的 invokedynamic 永不链接，类加载安全。
- 运行验证：`NvgBatteryFadeLayerTest` 单测（≥50% 不遮罩、10% 锚点=上限 80%、
  50%→0% 单调加深、负值钳 0%）；`:dimblend-experience:test` 全绿。
  实机观感校准待用户（见「游戏内运行验证清单」M 板块实机项）。

## 15. 板块 N：分液池（Create Item Drain 扩展，2026-10-23 补录）

> 来源：功能本体早于单仓（2026-09-25 随 8bae78f 合入，此前无 spec 条目、javadoc 为
> 唯一文档源——即复核闭环表登记的 spec 文档债，本板块补录销账）；2026-10-10 补
> 护目镜/Jade HUD（18879c2）；2026-10-22 催熟候选收窄为作物型 + 无候选倒计时停走
> （6cca7d3/cb404a5）；2026-10-23 催熟抽水探头保数据组件修复（3e76931）；
> 2026-10-26 新增 N6 下界群系蒸发（只蒸水，50 mB/s 默认）。
> 四个子功能全部全局生效、不限维度。

- N1 保湿（`itemDrainIrrigation`，默认开）：水箱只要有水（**无最低水量门槛、不耗
  水**）即持有 NeoForge `FarmlandWaterManager` AABB 票据，覆盖以池为中心、边长
  2r+1 的**同层**方形（y..y+1，r=`itemDrainCoverageRadius` 默认 3 即 7x7）；原版
  `FarmBlock.randomTick` 的 `isNearWater` 认票据，范围内耕地维持 MOISTURE=7。建票
  即把范围内耕地主动拉满一次（写盘 flag 与原版 randomTick 一致），其余时间走原版
  randomTick 节奏；空水箱/非水摘票，回水后下一拍自动重建；票据为内存态，区块卸载
  由管理器按 master chunk 自清。只认水；主动拉满只识别原版 FARMLAND（第三方
  FarmBlock 子类走票据被动保湿）。驱动：`ItemDrainIrrigationMixin` 挂
  `ItemDrainBlockEntity.tick` HEAD（服务端、10 tick 降拍）+ `invalidate` TAIL 摘票。
- N2 催熟（`itemDrainGrowth`，默认开）：存水 ≥ `itemDrainGrowthMinMb`（默认 200）
  时，每 `itemDrainGrowthIntervalSeconds`（默认 30 秒）在覆盖柱体 **y 与 y+1 两层**
  随机挑一株候选走原版骨粉三段式（`isValidBonemealTarget` → `isBonemealSuccess` →
  `performBonemeal`）；**生效才扣** `itemDrainGrowthCostMb`（默认 20mb，0=免费），
  扣水门 = `isBonemealSuccess` 通过。候选限**作物型** `BonemealableBlock`
  （2026-10-22 收窄：草方块/草丛/苔藓/菌岩/缠根泥土/海草/粉红色花簇等蔓延/装饰型
  不算——户外农田恒有草，算候选则「无作物停走」永不触发、抽中草白扣 20mb 零可见
  变化）。范围内无可催熟作物时**倒计时停走**（不上弦/击发点卸弦），作物出现后下一
  拍自动上弦；刚启动/复位后先上弦满一个周期才首催（防区块重载刷催熟）。生效时发
  原版 1505 成长粒子+骨粉音效；不走 `BonemealEvent`（靠骨粉事件联动的第三方模组
  感知不到本催熟）。扣水走 DOWN 面公开 capability（SIMULATE 先验，不足本拍不催不
  扣），**探头派生自实存水栈保数据组件**（2026-10-23 根因修复：`FluidTank.drain`
  按类型+组件匹配，YAT 纯度组件水对裸探头失配 →「cannot drain 10 mb」，倒计时照走
  但不催不扣、仅新存档犯病）；扣水后手动 `setChanged`+`sendData`（capability 排液
  不走 behaviour 的 updateFluids 同步）。已知限制：个别 `performBonemeal` 零世界变化
  仍计生效扣水（竹子顶端被挡/树苗长成失败），严格前后快照检测覆盖不全，不采用。
- N3 管道回注（`itemDrainPipeRefill`，默认开）：放开原版分液池两点限制——① 水箱
  `forbidInsertion`（管道只能抽不能灌）：`ItemDrainPipeRefillMixin` 每 tick 双向
  置位（开→`allowInsertion`/关→`forbidInsertion`），热切换两向下一拍生效；
  必须逐 tick 自愈的原因：`continueProcessing` 每次倒空流体物品后都会复位
  `forbidInsertion`，一次性放开会被物品加工悄悄关回。② 正上方无流体接口：
  `RegisterCapabilitiesEvent` 追加仅 UP 面生效的 provider（`BlockCapability` 查询
  「首个非 null 生效、null 落穿」，对 Create 自己的注册无影响），返回与侧面/底面
  同一 handler 实例。已知限制：加工流体物品的当拍存在 1-tick 关窗（同拍收尾复位
  晚于本头置位，下一拍自愈）；热切换不调 `invalidateCapabilities`，缓存「UP 面
  接口存在性」的消费者（如 Create 管道）热开启后顶面注水可能需一次方块更新才开始。
- N4 HUD（护目镜 + Jade，无独立开关，随 N1/N2 开关出行）：`ItemDrainHud.hudLines`
  双端共用同口径文案——灌溉行（水量>0「灌溉中」绿/否则「无水」灰）；催熟行
  （水量<阈值「水量不足 x/y mb」黄 / 计时中「下次催熟 X 秒」青，向上取整 /
  无候选停走不出行）。倒计时以节拍对齐的绝对击发 gameTime 经
  `ItemDrainHudSyncMixin`（`write`/`read` TAIL 注入，仅 clientPacket 写键、不污染
  存档）捎进 BE 同步包，客户端按 gameTime 差值平滑显示；上弦/击发/复位各分支均补
  `sendData`（含扣水/免费/无目标，防 HUD 停在旧值）。护目镜走
  `ItemDrainGoggleMixin`（`addToGoggleTooltip` RETURN，client 数组）；Jade 走
  `@WailaPlugin("create")` 插件（Create 缺席类不加载）+ server data provider 仅
  注视时同步，UID 即 Jade 设置开关项；水量不自建同步（Create `sendDataLazily`
  已 ≤8 tick 节流）。
- N5 YAT 纯度保留（无开关，create + yet_another_thirst 双在场才应用）：
  `WaterBottleDrainPurityMixin` 以 WrapOperation 包 `continueProcessing` 内
  `GenericItemEmptying.emptyItem` 调用——水瓶倒空产出的水附加 YAT 纯度组件
  （Create 内置药水倒空路径先于配方执行、原本丢弃纯度）。**这正是「新存档组件水」
  的来源**：生存模式水瓶倒水入池 → 池内水带纯度组件 → 旧裸探头抽不出（N2 根因）。
- N6 下界蒸发（`itemDrainNetherEvaporation`，默认开）：分液池位于**下界群系**时，
  池内存水按 `itemDrainNetherEvaporationMbPerSecond`（默认 50 mB/s，范围 0–1500，
  0=不蒸发）持续蒸发到完全排空；**只蒸发水**（`stored.is(Fluids.WATER)`，与保湿/
  催熟同一判据），岩浆等其它流体原样保留；管道回注与蒸发可同时进行（回注补多少
  扣多少，互不阻断）。驱动：`ItemDrainNetherEvaporationMixin` 挂
  `ItemDrainBlockEntity.tick` HEAD（服务端、10 tick 降拍），每拍结算
  速率×10/20 mB（默认 25 mB）；不足 1 mB 的余数跨拍累加，长期平均恰为配置速率
  （1 mB/s 每两拍扣 1 mB）；单拍最多扣当拍实存水量，排空即止、不会为负。扣水走
  DOWN 面公开 capability（SIMULATE 先验、探头派生自实存 stack 保数据组件、EXECUTE
  后 `setChanged`+`sendData`，与 N2 同口径）。群系判定 `level.getBiome(pos)`：
  原版 `#minecraft:is_nether` 或 NeoForge `#c:is_nether`；Sable 结构上的池子先经
  `SableWorldPosition.projectBlock` 投影到世界坐标（世界坐标幂等），叠加 Sable 本体
  `biome_projection`——列车开进旋转维度下界带时按当前世界位置判定并蒸发。
  关开关/离开下界群系立即停扣、余数清零（不补算离开期间的水量）。
- 运行验证：`IrrigationMathTest` 纯函数单测（覆盖边界/节拍换算/阈值/秒数向上
  取整）；GameTest——`ItemDrainPipeRefillGameTests`（默认批次
  `pipeRefillAcceptsFillOnAllFaces`：DOWN/侧面/UP 三面注水全收、同箱累加 1000mb；
  `pipe_refill_toggle`：`switchOffRestoresVanilla` 热关恢复原版——三面拒灌且 UP 面
  不再暴露流体接口）、`ItemDrainGrowthFireGameTests`
  （`item_drain_fire_grow`：注水击发扣默认 20mb（1000→980）且作物 age 增长；
  `item_drain_fire_components`：带 CUSTOM_NAME 组件的水击发恰扣默认 20mb——对旧代码
  必红的回归用例；`item_drain_grass_no_candidate`：仅草方块时倒计时停走）、
  `ItemDrainHudSyncGameTests`（`item_drain_hud_armed` 上弦写键值域 /
  `item_drain_hud_disabled` 关开关写 -1 / `item_drain_hud_no_target` 无目标写 -1 /
  `item_drain_hud_disarm` 击发点无目标卸弦）。
   `ItemDrainNetherEvaporationGameTests`（`item_drain_nether_evaporation` 批次：
   下界群系水按 25 mB/拍扣、主世界不扣、下界岩浆不扣、100 mB 小池排空不为负；
   群系用 `GameTestBiomes.overwrite` 改写并在 finally 恢复）+
   `ItemDrainNetherEvaporationSableGameTests`（`item_drain_nether_evap_sable`：池子组装到
   Sable 子层级后世界侧改下界群系，plot 上的池子按投影世界群系照样蒸发；create+sable 双在场）+
   `ItemDrainNetherEvaporationTest` 纯函数单测（默认 50→25/拍、1 mB/s 长期均值、
   余数跨拍、0/1500 边界）。

## 16. 板块 O：createfirefightingadd 缺失战利品表补齐（2026-10-23 数据注入）

> 来源：2026-10-23 用户报告「汲水器挖掘不掉落、扳手拆卸会消失」。反编译
> createfirefightingadd-0.2.1-beta.jar 核实：jar 内
> `data/createfirefightingadd/loot_table/blocks/` 缺 5 张方块战利品表——
> `water_intake`（汲水器）、`high_pressure_pump`、`cone_nozzle`、`flat_nozzle`、
> `bucket_controller`。挖掘与 Create 扳手拆卸（`IWrenchable.onSneakWrenched`）
> 都走 `Block.getDrops` → 空表 → 不掉落，属对方 mod 的发布缺漏。

- O1 口径：以本模组数据包路径同名补齐（`data/createfirefightingadd/loot_table/blocks/
  *.json`），格式照抄 jar 内现有 `fire_hose.json`——单 pool、掉自身物品、
  `survives_explosion` 条件；物品 id 与方块同名（jar 内注册名核实）。数据注入与
  对方日后补表不冲突（同名数据包资源按优先级覆盖，对方补了也只是同义替换）。
- O2 范围说明：用户只报了汲水器；同 bug 的另外 4 个方块（高压泵/锥形喷嘴/扁平
  喷嘴/水桶控制器）一并补齐——同一缺漏同源同修法，留着是已知坑。
- 运行验证：数据包加载即生效（无需代码路径）；实机待验——生存挖掘 5 方块各掉
  自身、扳手潜行拆卸返还物品（见「游戏内运行验证清单」）。

## 17. 2026-10-31 批次修订（板块 L / M / G2 / G6 / G10 与新增诅咒、切石机）

> 用户当日决策页确认后实施。下面每条都取代对应小节里的旧口径；旧文保留作时间线。
> 实现位置与验证方式逐条写明；「待实测」= 单测/GameTest 已过，实机观感未验收。

### 17.1 板块 L 列车汽笛：沿开始、电平结束（取代规则 B）

- 状态机（`compat/create/HornPlaybackMath`，纯函数 + 9 条单测）：IDLE / 上升沿 START；PLAYING / 下降沿 STOP；
  PLAYING / 素材播完 IDLE（等信号断开才有下一次上升沿）；同电平不动作。锁从「整段素材时长」收窄为
  **1 tick 去抖**（`DEBOUNCE_TICKS`），BE 仍只有一个 long，语义改为「素材预计响到何时」。
- 服务端：`WhistleHornBlockMixin` 新增下降沿分支 → `TrainHorn.onPoweredFall`（素材仍在响则清锁 + 广播
  `start=false`）。客户端收到停止包当场清窗口，声音走既有 0.25/tick 淡出（约 4 tick）。
- 音源分类 `SoundSource.BLOCKS → RECORDS`，与 Create 原生汽笛一致（否则玩家压低「方块」音量时我们的笛静音）。
- GameTest 改名并改语义（无删用例）：`powerLossStopsHornAndRetriggersImmediately`、
  `fastClockStartsAndStopsEveryEdge`、`clockShorterThanClipStartsAndStopsEachEdge`、CDG/CCA 各新增
  `...PowerLossStopsAndRestartsOnNextEdge`。验证：`:dimblend-experience:test` 277 项、`-PwithCdg` 111 项、
  `-PwithCca` 100 项全过；反向对照（把下降沿改回规则 B）会红 2 条纯函数用例 + 5 条 CCA GameTest。
- 待实测：1 tick 断复电会切出一小段气声（新语义的直接后果）；Sable 结构上停止包的声源坐标；「记录」音量条验证。

### 17.2 板块 M 夜视仪：用户分段曲线（取代 50% 线性/85% 上限）

- `NvgBatteryFadeLayer`：电量 → 遮罩不透明度（%）锚点 60→25、50→35、40→45、30→55、20→75、10→85、0→95，
  锚点间线性插值；30→20 段斜率 2（其余 1）；电量 >60 不遮罩，<0 按 0。alpha = `round(255 × opacity / 100)`
  （95% → 242，85% → 217）。旧「≥50% 不遮罩、10% = 上限 80%」作废。
- 验证：`NvgBatteryFadeLayerTest` 8 条（7 锚点 + 中点 + 单调性），实机观感待用户。

### 17.3 G2 配套睡眠回血改版

- 躺下第 1 tick 给 `REGENERATION` amplifier 9（界面 X）160 tick（8 秒），本段只给一次；爱心从第 1 tick 起
  每 20 tick 3 颗；第 160 tick 服务端 `stopSleepInBed(false,true)` 自动起身；`stopSleepInBed` HEAD 只复位计数。
- 恢复原版闭眼变黑遮罩（删掉 `DimBlendClient` 对 `SLEEP_OVERLAY` 的整层跳过）。
- 新增客户端 mixin `mixin/client/InBedChatScreenMixin`：只把「起床」按钮 `visible=false`，ESC/`onClose`
  起床路径不动（用户口径「只删按钮，ESC 保留」）。
- 纯函数 `BedRestRules.grantsRegenerationOnTick / emitsHeartsOnTick / autoWakesOnTick`，单测 8 条；
  `BedRestGameTests` 7 个用例按新口径改写（未删）。待实测：按钮隐藏、闭眼观感、8 秒自动起身。
- 注意：rotating 夜里原版约第 101 tick 就会按睡眠人数叫起，所以自动起身主要作用于主世界与 rotating 白天。

### 17.4 G6 岩浆融毁：车顶截断（修「整根岩浆柱灌穿整舱」）

- 根因：覆盖集合只含「方块 + 每轴 +1」，车厢内部核心体积从不在 target；车顶熔穿后该格不再被任何方块
  的 +1 覆盖，封口格被拆回空气，整舱一次让开。另 `touchesLava` 对每个方块都多收上方一格，灌满后整面内壁
  同轮到点、同时融。
- 修法 A（`VoidFitMeltSeal` + `VoidFitApplier`）：熔穿孔在拆除前若「世界侧仍是 structure_void、正上方 ≤3 格内
  是岩浆、孔比一格深、本车该柱仍有 target」四条同时成立，则重新并入 target 当封口塞（不写世界、不占预算）。
  第三条保证实心堆叠仍只下降一层。
- 修法 C（`LavaContactScan` + `SableLavaMelt`）：先算每根世界柱最高方块 y，只有柱顶享受「+1 格接触」，其余
  回到 AABB+0.25。世界写入零变化。
- 新 GameTest：5×5 车厢、舱内 3×3×2、熔穿后等 150 tick，断言舱内 18 格无岩浆、地板未熔、投影顶未塌到屋顶以下。
  同一用例在 HEAD 上红（`widecabinroofmeltstopsatroofline`），在修复上绿；sable 族 97/97 全过。
- 已知局限：只堵熔穿孔；车门、开顶、撞击开口进来的岩浆仍会灌满（既有已接受口径）。

### 17.5 G10 探照灯：竖直下落岩浆柱高亮

- `HeadlightLavaScan` 原先只看「上方非同种流体」的顶面，而 `LavaFluid.isSame` 把流动与源岩浆互认，竖直柱
  每格上方都是流体 → 整根柱一格都不上报。新增纯函数 `HeadlightLavaColumn`：`FALLING=true` 且上方同种流体
  → 逐格上报；普通池面与阶梯斜流不变。
- `LavaBoxOutline` 相邻 2×2×2 盒合并成竖管轮廓（4 格柱 = 12 段），描边代码零改动；预算/上限不变。
- 连带：服务端 `MarkedLavaTracker` 复用同一 scan，观察者烈焰人触发范围随之扩大到岩浆柱（接受）。
- 验证：`HeadlightLavaColumnTest` 7 条；实机渲染与遮挡待看。

### 17.6 绑定诅咒与消失诅咒（R19/R20，2026-11-02 按用户新口径重做）

- 新效果 `dimblend_experience:binding_curse`（`curse/BindingCurseMobEffect`）：HARMFUL，颜色取原版
  `MobEffects.WITHER`（7561558），图标为原版 `wither.png` 的逐字节拷贝（`textures/mob_effect/binding_curse.png`）。
- 生命上限：`addAttributeModifiers` 挂固定 id `dimblend_experience:binding_curse_max_health` 的瞬态
  `MAX_HEALTH` -18（ADD_VALUE，基础 20 → 2）；`removeAttributeModifiers` 摘除；当前血量由原版
  `LivingEntity#refreshDirtyAttributes → onAttributeUpdated` 夹到新上限（不是 `addEffect` 内同步完成）。
- `fillEffectCures` 覆写为空集 → 牛奶与不死图腾都解不掉；`/effect clear` 走 `removeAllEffects`，不额外拦截；
  死亡后新 `ServerPlayer` 不复制效果，照常清空。
- 触发：`LivingEquipmentChangeEvent`，离开槽位的装备带 `PREVENT_ARMOR_CHANGE`、该槽变空、且其余装备槽都没有
  绑定诅咒 → 加 72000 tick；重复触发刷新不叠加。
- 解除：`to` 非空且带绑定诅咒（重新穿上）→ `removeEffect`；`PlayerEvent.PlayerChangeGameModeEvent` 新游戏模式
  为 CREATIVE → `removeEffect`。
- 消失诅咒：客户端 `MouseHandler#onPress` 每次物理按下（button 0/1，含 GUI 与空挥）发 `CurseClickPayload`；
  服务端非创造时对四盔甲+双手每件带 `PREVENT_EQUIPMENT_DROP` 的装备独立掷 0.0005；命中清空该槽不掉落、
  同播 `entity.item.break` 与 `entity.evoker.prepare_wololo` + 5 粒子。
- 已知代价（如实）：客户端可伪造点击频率——「每次点击都算」的直接后果，未限速；一件装备同时带两种诅咒时，
  消失清空槽位会被下一 tick 的装备变化事件看成「脱掉最后一件绑定诅咒装备」，从而挂上绑定诅咒（旧实现相同）。
- 验证：`CurseRulesTest` + `BindingCurseMobEffectTest` 共 17 条单测；实机看图标与粒子色、血量上限 2、牛奶/图腾
  无效、穿回与切创造解除、两条音效、0.05% 手感。

### 17.7 新增：factory_blocks 风扇系列切石机配方（R11）

- `FactoryStonecuttingBlocks` 42 → 48：加入 fan / fan_on / fan_four / fan_four_on / fan_malfunction /
  fan_malfunction_on；`medium_fan` 因碰撞箱问题排除，且全整合包无其它产出途径（仅创造物品栏可见）。
- 6 条配方为「铁块×1 → 方块×4」，`neoforge:mod_loaded: factory_blocks`；`runData` 在本机 dev 运行起不来
  （blocks 静态引用 Copycats+），JSON 按现有模板手写并逐字节核对。

### 17.8 同批已并入其它小节（不在此重复）

- R5 底盘转向架参数（`standard-train-chassis.md`）、R7 出生点箱子（已随 R6 暂缓撤回）、R10 列车门/活板门豁免
  （`dimblend-craft/docs/配方修改需求.md`）、R13 细雪桶空桶（§15 N 板块外的 fluid 兼容）、R15 黄铜二改
  （craft 文档）、R16 远行提示与 R18 刷怪笼（§12 A12 与小节行内已改）。

## 18. 2026-11-12 批次（转向架交互与 Y=66 平面锁、直播兼容三项、Create 单格对开门）

> 用户定稿记录见 `docs/DECISIONS.md`（源自 `dimblend-batch-confirm-20261112-decisions.json`，共 9 项拍板）。

### 18.1 转向架交互收敛与放置同步（`bogey-interaction`）

- 口径：对 `simurail:physics_bogey`（含正置与 `INVERTED`），**仅**「主副手皆空」或「手持扳手（`create:wrench` / `#c:tools/wrench`）」右键打开 `PhysicsBogeyMenu`（站立与潜行一致、生存与创造一致）。**连创造模式的潜行+扳手也禁用拆除**，普通扳手也绝不触发 `onWrenched` 旋转——扳手在转向架上永远只开菜单。
- 其余手持物品（砖块、半砖、伪装块、传动杆、转向连接器、线轴等，站立或潜行、主手或副手）：一律绕过 `PhysicsBogeyMenu`，走原版/模组 `stack.useOn` 放置或目标物品交互；若主手为不可放置普通物品（如木棍）且副手为空，也不会穿透回退去开菜单。
- 同步修复：凡 `RightClickBlock` 被拦截取消的路径，服务端对 `ServerPlayer` 调用 `inventoryMenu.sendAllDataToRemote()` 强制下发槽位快照，消除客户端预测扣减造成的假少/错位。
- 实现：`SimurailBlockGuard`、`SimurailSurvivalInteraction`、`mixin/compat/simurail/PhysicsBogeyInteractionMixin`。
- 验证：`SimurailSurvivalInteractionTest` 单测 + `SimurailBogeyInteractionGameTests` GameTest + TrainTripWorld 实机（空手开菜单、创造潜行+扳手只开菜单不拆不转、生存手持 16 砖块右键顶面放块且双端同为 15、手持木棍空副手不开菜单、空主手+副手 8 石砖放块且双端同为 7）。

### 18.2 旋转维度车架 Y=66 硬平面锁（`bogey-support-mode`）

- 口径：在 `dimblend:rotating` 内，刚体轴锁统一固定为锁定 `{LINEAR_Y, ANGULAR_X, ANGULAR_Z}`、放开 `{LINEAR_X, LINEAR_Z, ANGULAR_Y}`，将车底甲板高度钉在 `Y = 66.0`（已登记底盘取 `entry.nominalHeight()`，未登记但含 `simurail:physics_bogey` 的组装车体按 `plotDeck = (plotCenter.x, bogeyPlotY + 1.0, plotCenter.z)` 钉在 `66.0`），彻底消除车轮穿轨与整车下沉，同时在直轨、道岔、贝塞尔弯道与 `ZO` 侧线上自由平移/偏航转向。
- 物理边界：不修改 `RigidBodyHandle` 的 `MassData`（列车质量、加减速与牵引力曲线完全保持原值）；移除对未实装类 `RailJointLocks` 的全部引用，兼容线上 `simurail-1.21.1-0.0.0-a+ecd2dd3.jar`（`dimblend/libs/` 已同步对齐该运行 jar）。
- 实现：`ChassisRailLock`、`ChassisRailLockRules`。
- 验证：`ChassisRailLockRulesTest` 单测 + `-PwithChassis` 旋转维度 GameTest 20/20 全绿 + TrainTripWorld 实机（施加 `dv=(3.5,-5.0,0)` 与 `dw=(0.3,0,-0.3)` 跑 15 tick：`delta_x=+3.658`、`delta_y=0.0`、`pitch=0.0°`、`roll=0.0°`、`MassData` 前后恒为 `114.5`，车轮紧贴轨面不穿轨）。

### 18.3 Loot Journal 拾取图标：`elementOrder` 错字回退缺陷修复与只读诊断（`loot-journal-icon`）

- 真实根因（玩家端 `config/obscuria/loot_journal-client.toml` + `loot_journal-neoforge-1.21.1-6.2.2.jar` 字节码核实）：
  1. 玩家实际配置文件第 44 行为 `elementOrder = "COUNT 4px NAME 4px ICON 4px TOTA"`（末尾漏了 `TOTAL` 的 `L`）；
  2. `LayoutParser#parse` → `createElement("TOTA")` 在字节码 `160..173` 抛 `IllegalArgumentException`；
  3. `ConfigCache#refresh`（字节码 `70..108`）捕获 `Exception` 后仅写一行日志并将布局设为 `PickupLayout.DEFAULT`，而上游 `PickupLayout.<clinit>`（字节码 `0..16`）把 `DEFAULT` 定义为 `new PickupLayout(List.of(NameToken.SHARED))`——**仅剩 `NAME`，把 `COUNT`、`ICON`、`TOTAL` 全部丢弃**，精确产生「面板和物品名字还在，对应的物品图标不见了」。
- 原 ImmediatelyFast 归因作废：commit `9f36d86` 猜测的「`hud_batching` 致图标被深度测试挡掉」已被三重证据推翻——① 玩家端两份 spark（`Ba8oZtMkHa`、`yP50mvVMQO`）的 `SOURCES` 列表根本未安装 `ImmediatelyFast`；② `b689741^` 期间 `DimBlendMixinPlugin#classPresent` 恒抛异常使兼容层零应用，同日实拍 `screenshots/item3_loot_journal_icons_*.png`（配置为合法 `TOTAL`）图标全部正常；③ 旧兼容层在 `swappedSource == false` 时每帧无谓调用 `flush()` 并覆写 shader color / blend / depth 状态。
- 修法：
  1. **布局容错修复**（`LootJournalLayoutSanitizerMixin` + `LootJournalLayoutSanitizer`）：挂入 `LayoutParser#normalize(String)`，对合法配置（含用户刻意去掉 `ICON` 的合法布局如 `"COUNT 4px NAME"`）零拷贝原样放行；对含非法词元的配置自动修复 `>= 3` 字符的唯一合法前缀（`TOTA` → `TOTAL` 等）、剔除未知词元与悬空间距（全空时回退到 `"COUNT 4 NAME 4 ICON 4 TOTAL"` 而非 `[NAME]`），并去重打印一次 `[loot-journal-layout]` `WARN`。
  2. **清理旧兼容层并保留只读诊断**：删除 `LootJournalHudCompat` 与 `GuiGraphicsBufferSourceAccessor`，`LootJournalPickupRenderMixin` 改为默认关闭的只读入口采样（`-Ddimblend.lootjournal.icon.diag=true` → `LootJournalIconDiagnostics`，全局 2 秒最多一行，零 GL 状态改写）。
- 验证：`LootJournalLayoutSanitizerTest` 5 项 + `LootJournalIconDiagnosticsTest` 7 项单测通过。

### 18.4 Sable 子层级粒子位姿对齐（`millstone-particle-target`）

- 根因：① NeoForge `21.1.249` 的 `LevelRenderer#renderLevel` 直接调用 NeoForge 5 参数重载 `ParticleEngine#render(LightTexture, Camera, float, Frustum, Predicate)`，原版 3 参数重载在运行期从未被调用；② 新生成的子层级追踪粒子在 `Tick 0` 尚未经过 `Particle#tick`，`xo == x == logicalPose(p0)`，比 `renderPose(0)` 超前一整 tick；而 `Tick 1+` 粒子的 `xo` 在 `lastPose`、`x` 在 `logicalPose`，旧世界空间平移算法导致反向滞后。
- 修法：`SableParticleEngineRenderPoseMixin` 挂入 5 参数 `ParticleEngine#render`，配合 `SableParticleRenderPoseMixin` 记录粒子在当前追踪子层级下是否已 tick 过；`SubLevelParticleRenderPose#computeRenderPosition` 把 `(xo,yo,zo)` 按 `prevPose`（`Tick 0` 取 `logicalPose`，`Tick 1+` 取 `lastPose`）逆变换回 plot 局部空间、`(x,y,z)` 按 `logicalPose` 逆变换回局部空间，局部线性插值后再用 `ClientSubLevel#renderPose(partialTick)` 正变换到世界坐标，绘制完毕后在 `finally` 还原粒子字段。按用户拍板不改动森罗物语 `kaleidoscope_cookery:millstone`。
- 验证：`SubLevelParticleRenderPoseTest` 几何单测 + TrainTripWorld 实机子层级 `Tick 0` / `Tick 1+` 实测误差 `0.0`（`< 1e-5`）及组装子层级石磨研磨小麦实机验证。

### 18.5 Sable 子层级动画贴图补齐（`animated-blocks-scope`）

- 修法：在 `SubLevelAnimatedSprites`、`SableSingleBlockSpriteAnimationMixin` 与 `SodiumSpriteAnimationBridge` 中补齐 Sodium `animate_only_visible_textures = true` 下的全部 4 条缺口：
  1. **流动流体与模组流体**：改按 `FluidTags.WATER` / `FluidTags.LAVA` 标记 `ModelBakery.WATER_FLOW` / `LAVA_FLOW`，并读取 `IClientFluidTypeExtensions` 的 `still`/`flowing` 贴图与粒子图标；
  2. **`ModelData` 方块实体（Copycats+ 伪装块等）**：对 `hasBlockEntity()` 方块按 `ModelDataManager` / `BlockEntity#getModelData()` 走 NeoForge 5 参数 `BakedModel#getQuads`（逐 `RenderType` 扫描），结果不污染按 `BlockState` 共享的 `STATE_SPRITES` 缓存；
  3. **单方块子层级**：`SableSingleBlockSpriteAnimationMixin` 挂入 `VanillaSingleSubLevelRenderData`，按 `(pos, BlockState, ModelData)` 引用跟踪失效并每刻补标；
  4. **资源重载（`F3+T`）刷新**：双探针（`LAVA_FLOW` + `missingno`）检测 `TextureAtlasSprite` 实例换代并推进 `RELOAD_GENERATION`，同步作废全局状态缓存、区块缓存与单方块缓存。
  5. **回读句柄签名修正**：`SodiumSpriteAnimationBridge` 的 `SpriteContentsExtension#sodium$isActive` `MethodHandle` 经 `.asType(MethodType.methodType(boolean.class, SpriteContents.class))` 适配编译期 `invokeExact(sprite.contents())` 描述符，消除诊断回读的 `WrongMethodTypeException`。
- 验证：`SableAnimationSpriteCacheTest` 单测 + TrainTripWorld 实机组装多格流水/岩浆块子层级与单格岩浆块子层级，实测 `water_flow_active_during_sublevel_render = true`、`mark_failure_count = 0`、`query_failure_count = 0`。

### 18.6 Create 四种滑动门/折叠门单格对开（`door-*`）

- 生效范围：`create:andesite_door`、`create:brass_door`、`create:copper_door`、`create:train_door`（排除 `create:framed_glass_door`）。
- 配对与几何（方案 A）：已摆出的未配对目标门，玩家手持同种门对其右键时取消默认放块，生存消耗 1 个（创造不消耗），上下两半同步置 `dimblend_paired=true`（逻辑仍占原 1 格 `[0, 1]`，左右邻格保持空气）。渲染器 `SlidingDoorPairedRenderer`（`SlidingDoorRendererMixin`）在关闭与开合动画全过程绘制左右镜像双扇并按原门 `hinge` 方向整体平移 `±0.5` 格（左合页补右扇并左移 `0.5` 格，右合页补左扇并右移 `0.5` 格），视觉居中跨 `[-0.5, +1.5]`（折叠门与平移门两套动画均支持）。
- 碰撞、拾取与开合：关闭态 `getShape` / `getCollisionShape` 为平移后的 2 格宽盒 `[-0.5, +1.5]`；打开态 `getCollisionShape` 返回 `Shapes.empty()`（清空物理阻挡），`getShape` 保留两侧外移门扇选框；客户端 `GameRendererDoorOverhangMixin` + `SlidingDoorOverhangPick` / `SlidingDoorSableOverhangPick` 在地面与 Sable 子层级上补齐越出本逻辑格 `[0,1]` 部分的准星拾取与交互。
- 扳手、红石、掉落与提示：四种目标门全面禁用非潜行扳手旋转（单门与对开门一致），保留潜行+扳手拆除；红石充能开关门行为与单门完全一致；工具破坏与潜行+扳手拆除对开门均掉落 2 个同种门——其中 `RailwayCasingRecovery` 对 `dimblend_paired=true` 的 `create:train_door` 在 `dimblend:rotating` 任意 `Z`（含 `|Z| > 32`）均保持掉 2 个列车门，仅未配对单扇列车门在 `|Z| > 32` 继续回收为 1 个 `create:railway_casing`；`SlidingDoorPairingTooltip` 为四种门物品悬浮提示追加灰字 `item.dimblend_experience.create_door_pairing`（`zh_cn`：“手持再次右键可变为单格对开”）。
- 条件加载：`DimBlendMixinPlugin` 使用 `MixinService.getService().getBytecodeProvider().getClassNode(name, false)` 做字节码级存在性探测，避免在 mixin 配置期触发 `Class.forName` 过早类加载。
- 验证：`SlidingDoorPairingTest` 单测 + `SlidingDoorPairingGameTests` / `RailwayCasingRecoveryGameTests` GameTest + TrainTripWorld 实机全链路验收（四种门提示、配对扣 1 门、闭合无中缝双扇截图、越界射线 `X=24.75` 点击开门、开门空碰撞、普通扳手禁用、红石开闭、闭合/外扇潜行扳手拆回 2 门、`Z=35` 对开列车门掉 2 门 vs 单扇列车门掉 1 机壳）。

## 19. 2026-11-12 第二批（粉碎轮粒子、特殊维度进度、CDG 原油、显示连接器、望远镜 64、折跃门推 Sable、列车横向抖动）

> 5 项边界取舍已由用户经批量决策页 `dimblend-seven-fixes` 拍板定稿并记入 `docs/DECISIONS.md`（4 项保持默认，`train-lateral-shake-mode` 用户覆写选定 `sway_plus_micro_roll`「水平微晃 + 限幅 ±2.5° 轻微侧倾」）。

### 19.1 Sable 子层级粉碎轮粒子防挤出与位姿对齐（仅粉碎轮）

- 作用范围：严格限定在 Sable 子层级上的 `create:crushing_wheel`、`dndecor:*_crushing_wheel`（共用 `CrushingWheelBlockEntity` / `KineticBlockEntity`）与 `create:crushing_wheel_controller`；不触碰 Create 石磨与森罗物语石磨。
- 三重根因与修法：
  1. `CrushingWheelControllerBlock` 拥有 `16×13×16` 实体碰撞箱，而 Sable `ParticleMixin#sable$moveWithSubLevels` 无视 `Particle#hasPhysics` 强制用 `Entity.collideBoundingBox` 碰撞，将约 81% 的粉碎物品粒子挤出 `0.3–0.6` 格并越过 `>0.5` 格阈值触发 `sable$kickFromTracking()` 脱钩；通过 `CrushingWheelParticleScope` 标记粉碎轮四处发射入口，在 `Particle.<init>(ClientLevel,DDD)V` 内对标记粒子置 `dimblend$noSubLevelCollisionAndKick = true`，拦截 `sable$moveWithSubLevels` 的子层级盒碰撞与 `>0.5` 格脱钩（仍保留正常重力、阻力与 `SubLevelParticleRenderPose` 渲染位姿变换）。
  2. `CritParticle` 构造器末尾提前调用一次 `this.tick()`，此时 `sable$initialKickOut()`（挂在构造器 `TAIL`）尚未把 `1.6×10^7` 的 plot 坐标投到世界空间，导致 `sable$moveWithSubLevels` 用帧间位姿差放大 plot 坐标；`SableCritParticleInitMixin` 用 `@WrapOperation` 在该预跑 `tick()` 期间临时压空 `sable$trackingSubLevel` 使其在纯局部 plot 空间完成热身步。
  3. `RotationIndicatorParticle#tick` 每刻执行 `setPos(origin)` 写回 plot 坐标触发 `>0.5` 格脱钩，由粉碎轮 `RotationIndicatorParticleData` 作用域纳入 `CrushingWheelParticleScope` 一并豁免脱钩。
- 验证：`CrushingWheelParticleScopeTest` 3 项单测通过；待整合包实机验证。

### 19.1.1 Sable 子层级粉碎轮粒子坐标定点化（`float` → `double`）

- 根因（以线上 `create-1.21.1-6.0.10.jar` 字节码为准）：`CrushingWheelControllerBlock#animateTick`（字节码 `30..43`）与 `CrushingWheelControllerBlockEntity#spawnParticles`（字节码 `89..116`）都写作 `(float) pos.getX() + rand.nextFloat()` → `i2f / fadd / f2d`。Sable plot 方块坐标从 `20,480,000` 起（`SubLevelContainer.DEFAULT_ORIGIN = 10000`，`DEFAULT_LOG_PLOT_SIZE = 7` chunk ⇒ `10000 * 128 * 16`），已越过 `2^24`，`float` ULP = `2.0`：抖动（`< 1`，小于半个 ULP）被整体舍回偶数，奇数 plot 坐标再被挪满 1 格。错位量 `= roundToEven(plotX) - plotX`，只由方块在 plot 里的坐标决定，故「重启不变、挪动方块才换位置、摆的位置不同相对错位也不同、从不在正确位置」。
- 修法：新增纯算术 `CrushingParticleMath`（`SUB_BLOCK_LIMIT = 1 << 23`，`needsExactDouble` / `exactJitteredCoordinate` / `quantizedJitteredCoordinate`）；两处 `@WrapMethod` 在「客户端 + Sable 子层级 + `needsExactDouble`」时改调逐句复刻的 `dimblend$spawnExactCritParticles` / `dimblend$spawnExactParticles`（`(double) coordinate + jitter`），否则原样委派。随机数消耗逐次一致（`nextInt(1)` + 3×/12× `nextFloat`），阈值以下（`2^23 - 1` 处 ULP 仍为 `0.5`）完全走 Create 原路径，且仍包在 `CrushingWheelParticleScope` 内。
- 不受影响：`create:millstone`（`MillstoneBlockEntity#spawnParticles` 与 `sendParticles` 全程 `double`）、`dndecor:*_millstone`、`kaleidoscope_cookery:millstone`；`dndecor:*_crushing_wheel` 继承同一控制器，自动覆盖。
- 验证：`CrushingParticleMathTest` 4 项单测通过；红测（把 `exactJitteredCoordinate` 换回 `(float)` 口径）失败，确认用例有效；待整合包实机验证。

### 19.2 特殊维度进度改为进入原维度任意生物群系解锁

- 生物群系标签：在 `data/dimblend_experience/tags/worldgen/biome/orig_dim/` 下定义 `overworld`（含 `#minecraft:is_overworld` 及可选补漏 `atmospheric:hot_springs`、`terralith:deep_warm_ocean`）、`nether`（`#minecraft:is_nether`）、`end`（`#minecraft:is_end`）、`aether`（可选 `#aether:is_aether`）、`twilight_forest`（可选 `#twilightforest:in_twilight_forest` + `twilightforest:highlands_underground`）、`starlight`（22 个星光群系）、`otherside`（4 个幽冥群系）、`voidscape`（9 个虚空群系，含 `voidscape:aether`），所有模组条目均带 `"required": false`。
- 数据包覆盖（共 25 份 JSON，非原版命名空间一律带 `neoforge:mod_loaded`）：
  1. **15 个纯进入特殊维度进度**：统一改为 `minecraft:location` + `location.biomes = "#dimblend_experience:orig_dim/<dim>"`（`twilightforest:root` 保留 `make_portal` 或门条件，`aether:enter_aether` 保留战利品表奖励）。
  2. **5 个运行期生效的带维度锁动作进度**（`aether:aether_sleep`、`twilightforest:twilight_hunter`、`voidscape:psychosis`、`minecraft:nether/ride_strider_in_overworld_lava`、`minecraft:nether/uneasy_alliance`）：完整保留原触发器与实体/载具/距离条件，仅把 `location.dimension` 替换为 `location.biomes`。注：`ColdSweat-2.4.2.jar` 中的 `data/cold_sweat/advancements/lava_sea.json` 位于 1.20 复数目录 `advancements/` 且使用旧版 `icon.item` 键，1.21.1 `ServerAdvancementManager` 原生未加载整棵 `cold_sweat` 进度树（父节点 `cold_sweat:huddle_close` 不在运行树中），故不单独写入 `advancement/lava_sea.json` 以免触发孤儿父节点 `ERROR`。
  3. **5 个未安装模组的蜜蜂维度支线进度**（`kaleidoscope_dim_wine:the_bumblezone_*`）：补齐 `kaleidoscope_dim_wine` + `the_bumblezone` 双 `neoforge:mod_loaded` 条件自动隐藏。
- 验证：`AdvancementDatapackOverrideTest` 3 项结构与条件完整性单测通过；待整合包进档实机验证。

### 19.3 CDG 含油区块：新生成区域取消无限油田并按 10% 折算储量

- 新旧区块分界：`CdgNewOilChunksSavedData`（维度 `SavedData` `"dimblend_experience_cdg_new_oil_chunks"`）监听服务端 `ChunkEvent.Load`，仅当 `event.isNewChunk() == true`（由 `ChunkStatusTasks` 从非 `ImposterProtoChunk` 晋升 `FULL`）时登记该 `ChunkPos`；从磁盘加载的既有区块不登记，100% 维持 CDG 原生储量与无限判定。
- 储量与勘探仪缩放（`CdgOilBalance` + `OilChunksSavedDataMixin` + `OilScannerItemMixin`）：
  1. 在 `OilChunksSavedData.getBaseOilAmount` 内（字节码核实 `OIL_CHUNK_INFINITE_THRESHOLD.get()` 为第 7 个 `ConfigValue#get`，`ordinal = 6`），新区块返回 `Double.MAX_VALUE` 抑制升无限，并在 `RETURN` 将有限正储量按 `ceil(amount * 0.10)` 折算（原 400 万–1400 万 mB 折算为 40 万–140 万 mB，即 400–1400 桶）。
  2. 在 `OilChunksSavedData#getChunkOilAmount` 内同样抑制新区块对存盘有限值 `< Integer.MAX_VALUE` 的二次升无限。
  3. 在 `OilScannerItem#inventoryTick` 内对新区块同步按 `10%` 缩放 `OIL_CHUNK_THRESHOLD` 与 `OIL_CHUNK_INFINITE_THRESHOLD` 四处读取，使高低储量分界中点由 `7,000,000 mB` 同步降至 `700,000 mB`，保留“少量原油 / 大量原油”区分。
- 验证：`CdgOilBalanceTest` 4 项单测通过；待整合包新区块实机验证。

### 19.4 取消显示连接器（`create:display_link`）范围限制

- 双重拦截（避免直接改大 `AllConfigs.server().logistics.displayLinkRange` 导致 `range * range` 32 位有符号整数溢出为负数）：
  1. `DisplayLinkUnlimitedItemMixin` 在 `DisplayLinkBlockItem#getMaxDistanceFromSelection()I` `HEAD` 返回 `Integer.MAX_VALUE`：保留 `ClickToLinkBlockItem#useOn` 的同维度相等校验（`maxDistance != -1`），同时使原版 `closerThan` 与 Sable `ClickToLinkBlockItemMixin` 的 IEEE-754 `double` 距离平方比较（`v * v ≈ 4.61×10^18`）恒放行。
  2. `DisplayLinkUnlimitedTargetMixin` 在 `DisplayLinkBlockEntity#getTargetPosition` `HEAD` 直接返回 `this.worldPosition.offset(this.targetOffset)`：绕过 Sable `DisplayLinkBlockEntityMixin` 在 `TAIL` 按 `range * range` 将远距目标强行清零为 `BlockPos.ZERO` 的截断（同时覆盖 `updateGatheredData` 与移动后重绑 `DisplayLinkBlockMixin#afterMove`）。
- 验证：编译与 Mixin 签名核验通过；待整合包远距与跨 Sable 实机验证。

### 19.5 望远镜（`dimblend-spyglass`）最近显示距离降至 64 格

- `SpyglassDistance.MIN_BLOCKS` 由 `128.0` 改为 `64.0`（服务端补边环自动随之变为 `[64 − 48, 1024 + 48] = [16, 1072]`，仍完全容纳 `MOVE_THRESHOLD_BLOCKS = 32` 的移动窗口）。
- 验证：`dimblend-spyglass` 全部 174 项单测通过；待整合包举镜实机验证。

### 19.6 折跃门推 Sable：任意一人在任意 Sable 上即推进全部进门车体

- `dimblend` 模块 `WarpGateMotion` 与 `WarpGateSableCrossing`：统计全服（不限游戏模式、不限维度）站在任意 Sable 子层级上的玩家数 `playersOnAnySubLevel`；只要 `playersOnAnySubLevel >= 1`，所有从西侧（`-X`）进入折跃门柱体的 Sable 子层级（无论该节车体自身是否站人、无论地面是否另有生存模式队友）一律获得 `+X` 推进；仅当 `playersOnAnySubLevel == 0`（全服无人在任何 Sable 上）时在门内刹停（`HOLD_STILL`）防止无人空车溜走。
- 验证：`WarpGateMotionTest` 在内的 `dimblend` 全部 252 项单测通过；待整合包实机验证。

### 19.7 列车抖动横向力与 ±2.5° 限幅微侧倾修复（`train-lateral-shake-mode = sway_plus_micro_roll`）

- 根因：`ChassisBlueprint` 将车厢两端转向架设为 `allowOffset = false`（`pivotJoint` `LINEAR_Z` 锁死 `[0, 0]`，34 米间距双点锁死连带卡死偏航角 `ANGULAR_Y`），而 §18.2 `ChassisRailLock` 又将世界关节翻滚轴 `ANGULAR_X` 写入初始硬锁集，致使刚体在横向与侧倾上零自由度；同时重型车厢（`40,000–300,000 kg`）的质量与转动惯量远超原始 `1200 pN` 常数，位移不足 `1 mm`。
- 修法（`TrainLateralForceMath` + `PhysicsBogeyLateralForceMixin` + `ChassisRailLock` + `ChassisRailLockRules`，用户覆写拍板「水平微晃 + 限幅 `±2.5°` 轻微侧倾」）：
  1. **水平微晃（`±0.12 m`）**：当 `trainLateralForce` 启用且 `trainAdditionalLateralForcePn > 0` 时，对 `!options.allowLateralOffset` 的挂轨转向架将 `pivotJoint` `ConstraintJointAxis.LINEAR_Z` 游隙放宽至 `[-0.12, +0.12]` 米（对关闭 `allowYawOffset`/`allowPitchOffset` 的转向架同步放开 `ANGULAR_X` 至 `±2.5°`），并在 `updateForces` 中施加按 `normalMass` 缩放的水平弹簧阻尼回正力（`ω = 6.0 rad/s, ζ = 0.65`）。
  2. **动态 `±2.5°` 限幅微侧倾（严守 `Y=66` 与车头零俯仰）**：由于 Rapier 求解器内 `locked_axes` 优先级高于 `limit_axes`/`motor_axes`（`joint_velocity_constraint.rs:141-143`），`ChassisRailLock` 对单纵轴车体（X 向或经 `Ry(-π/2)` 对齐的 Z 向车体）将永久硬锁轴收敛为 `{LINEAR_Y, ANGULAR_Z}`，而将纵向翻滚轴 `ANGULAR_X` 在平时设为 `[0.0, 0.0]` 硬限位 + 归零电机（静止或单侧偏载时严守 `0.00°` 不歪斜）；仅在 `notifyLateralShakePulse` 触发后的 `40 tick` 窗口（`10 tick` 施力 + `30 tick` 阻尼回正）内动态放开至 `[-2.5°, +2.5°]` 并挂上弹簧阻尼电机（`stiffness = 36.0, damping = 8.4`），弯道偏航刷新阈值同步收紧至 `3.0°` 消除 yaw-roll 交叉耦合。
  3. **质量与转动惯量双归一化**：水平冲量按 `normalMass / 400.0` 缩放，纵向侧倾扭矩冲量按 `(rollMoment / 500.0) / sqrt(bogeyCount)` 缩放（继续线性响应 `/dbx` 面板的 `trainAdditionalLateralForcePn` 与 `trainShakeDrawIntervalSeconds`），并分别由 `canPushFurther`（`0.12 m`）与 `canRollFurther`（`2.5°`）防止达到限位后继续同向猛顶。
- 验证：`TrainLateralForceMathTest` 8 项与 `ChassisRailLockRulesTest` 9 项纯函数单测通过，新增 `ChassisWorldAnchorGameTests#microRollPulseAllowsCappedTwoPointFiveDegreeRollAndResettlesFlatAtDeck66` GameTest；待整合包实机乘车验证。

## 20. 2026-11-14 批次：显示连接器读取物品保险库存量与思索来源

### 20.1 适用目标与贴附行为
- 适用方块实体类型（在 `FMLCommonSetupEvent` 按注册表 ID 动态关联 `DisplaySource.BY_BLOCK_ENTITY`，零硬引用附属模组类，附属缺席照常启动）：
  - `create:item_vault`（Create 物品保险库）
  - `create_connected:item_silo`（Create: Connected 纵向物品保险库）
  - `dndecor:dyed_container`（Design n' Decor 集装箱 `dndecor:container` 及全部染色/纯色变种共用该方块实体类型，继承 `ItemVaultBlockEntity`）
- 贴附与多结构整仓读取：Create `DisplayLinkBlock` 支持六面贴附且由 `ClickToLinkBlockItem.linkableItemAlwaysPlacesWhenUsed` 强制走放置路径，不被容器右键交互截胡；读取时从 `context.getSourcePos()` 起全程通过 `getChunkSource().getChunkNow(...)` 非阻塞取源段、定位 `IMultiBlockEntityContainer#getController()` 主控段并校验按 `getMainConnectionAxis()` 计算出的水平远角区块均已 `FULL` 加载后，向主控段查询 `Capabilities.ItemHandler.BLOCK` 获取整台多结构拼接后的 `IItemHandler`（贴在非主控段同样读取整台保险库，且本模块读取路径全程不调用 `level.getBlockEntity`）。

### 20.2 功能选项与显示选项口径
- 功能选项（注册为两个 `DisplaySource`，显示连接器「信息类型」下拉可直接切换）：
  - **读取存量-计位**（`dimblend_experience:vault_storage_groups`）：总量 = 整台多结构总槽位数（组数）；数量 = 非空槽位数（任意槽位只要有 ≥1 个物品，无论数量是否满 64、无论最大堆叠是 64 / 16 / 1，均计占据 1 组）。
  - **读取存量-计件**（`dimblend_experience:vault_storage_items`）：总量 = `总槽位数 × 64`；数量 = 各非空槽位 `count × (64 / maxStackSize)` 之和（64 堆叠每件算 1、16 堆叠每件算 4、不可堆叠每件算 64；`maxStackSize <= 0` 防御性按 1 处理）。
- 显示选项（配置面板第 2 行 `Mode` 滚轮选择，第 1 行保留原生标签输入框）：
  - `0` **数量/总量**：直接输出 `<数量>/<总量>`；
  - `1` **进度条**：复用 `PercentOrProgressBarDisplaySource` 原生 `█/▓` 进度条（告示牌 6/9 宽比缩放、翻牌显示板 `Progress` `pixel` 宽翻牌布局）；
  - `2` **百分比**：输出 `0%–100%` 整数百分比（超出 100% 的极端堆叠场景钳位至 `100%`）。

### 20.3 思索（Ponder）读取来源
- `DimBlendClient` 放宽为只要 `create` 在场即注册 `SupplementPonderPlugin`；
- `SupplementPonderPlugin#registerTags` 向 `AllCreatePonderTags.DISPLAY_SOURCES` 注册：
  - `create:item_vault`（物品保险库）
  - `create_connected:item_silo`（纵向物品保险库，`create_connected` 在场时）
  - `dndecor:container`（集装箱，`dndecor` 在场时）
  - `simurail:physics_bogey`（原有转向架条目，改为 `simurail` 在场时按需加入）
- 验证：`VaultStorageMathTest` 6 项 JUnit 单测 + `VaultDisplaySourceGameTests` 2 项 GameTest（含 1×1×2 双段保险库贴非主控段读取整仓 64/16/1 三种堆叠口径与 `DisplaySource.getAll` 关联断言）通过。

## 21. 2026-12-04 批次：铁砧升级名称所有权、粗深银块石镐档、森罗厨房米饭返碗

实装口径：Sophisticated Backpacks `3.25.44.1736` / Core `1.4.38.1847`，Eternal Starlight `0.9.0+1.21.1`，Kaleidoscope Cookery `1.4.1`。

### 21.1 精妙背包铁砧升级：名称输入不再被服务端回包回滚（`anvil-name-ownership`）
- 现象：连续输入时每个服务端回包都把输入框覆盖成"发包那一刻"的旧名称，光标每 tick 跳到末尾；把名称删空后又被立刻填回物品名。
- 归属：`AnvilUpgradeTab#onNameChanged` 每次真实输入直接 `container.setItemName`（客户端先改 delegate 与 wrapper 的 ITEM_NAME，再发 C2S）。S2C 槽包经 `StorageUpgradeSlot#setChanged` 换 wrapper；`AnvilUpgradeContainer#setUpgradeWrapper` 把新 wrapper 里的名称写进 `PersistableAnvilMenu#setItemName` 并重算结果、跑 listener，listener 再 `TextBox#setValue` 覆盖输入框（`EditBox#setValue` 顺带移光标、触发 responder）。此处没有逐键 ACK，也无法用字符串相等判定修订（A→B→A、空串、中间回包被跳过），所以不做超时/焦点/FIFO 猜测，改为把客户端本地草稿当作显示权威。
- 修法（三处接线 + 一处理槽判定）：
  1. `AnvilNameSync`（普通包，每个客户端 `AnvilUpgradeContainer` 一份）：保存第一槽 `ItemStack` 副本与 nullable 本地草稿（空串是合法草稿）；`recordLocalEdit` 先判槽变更、只有槽非空才记草稿；`effectiveName` 共用于 delegate 与界面——无草稿时采用服务端值，同槽有草稿时永远返回草稿，槽变更（物品/组件变动、空↔非空）清草稿，空槽返回空串。
  2. `AnvilUpgradeNameSyncMixin`：只在 `getPlayer().level().isClientSide` 生效，`setItemName(String)` HEAD 记草稿、`setUpgradeWrapper` 里唯一那处 `PersistableAnvilMenu#setItemName(String)Z` 的入参换成草稿、`getItemName()` RETURN 返回有效名称。服务端菜单实例（含集成服同一进程）完全走上游。
  3. `AnvilUpgradeInputSlotMixin`：上游 `setChanged()` 用 `wrapper.getItemName().isEmpty() != input.isEmpty()` 判"要不要重置成物品名"，分不出"非空直接换"与"同槽手工清空"，于是同槽任何一次 `setChanged` 都会把玩家删空的名字填回来。改为按本 mixin 记录的槽快照（`<init>` TAIL 初始化）判真实变更：同槽不重置，真换槽才走原有 hoverName/清槽与 listener 路径。
  4. `AnvilUpgradeTabNameMixin`（client 列表）：构造器与 `lambda$new$0()` 里各唯一的 `TextBox#setValue` 改为"同值跳过（光标/选区不动），变值走 `setValueWithoutNotification`（正常重置游标但不触发 responder）"。不改 `TextBox` 全局语义。
- 玩家可见口径：连续输入不回滚、光标不跳；每个按键仍只发一次 C2S，程序回填零发送；等价栈的新副本与数量变动保留编辑；换物品/组件变动/空↔非空开新一轮并采用新槽默认名；空槽显示空串；从未手改过名字时仍跟随服务端（别人改名、重连同步照常生效）；同一菜单临时关页再打开沿用该容器的有效名称。
- 验证：`AnvilNameSyncTest` 11 项（陈旧/重复/同值回包保持本地、快速退格到空、ABA、跳过中间快照、失焦不丢、无草稿跟随服务端、等价副本与计数、换物品/组件、清空槽、空槽不记草稿、两菜单不串）通过；实机待验：双端人为延迟下逐字输入、光标与高亮、空→插入、非空→换件、取出→不可编辑、result 取出原样、关开页与换包、点击第二槽。

### 21.2 粗深银块与五种深银矿同档：石镐（`raw-deepsilver-stone-tier`）
- 根因：ES `eternal_starlight:raw_deepsilver_block` 由 `ofFullCopy(Blocks.RAW_IRON_BLOCK).strength(5.0F, 3.5F)` 构造、带 `requiresCorrectToolForDrops`，但实装 jar 的原版 `mineable/pickaxe` 与 `needs_stone_tool` 两个标签都缺它（只有 `c:storage_blocks/raw_deepsilver`），于是"需要正确工具"却没有任何原版镐能挖出掉落。
- 档位依据：石镐对标的五种深银矿 `grimstone/voidstone/eternal_ice/haze_ice/packed_nightfall_mud_deepsilver_ore` 同在这两个标签；成品 `deepsilver_block` 属铁镐档、普通泥沼寄主矿例外为铲子，二者都不随本改动迁移。
- 修法：`data/minecraft/tags/block/mineable/pickaxe.json` 追加 `{"id":"eternal_starlight:raw_deepsilver_block","required":false}`，新增 `data/minecraft/tags/block/needs_stone_tool.json` 只含这一条 optional entry；两文件均 `replace=false`，保留原有 `yet_another_thirst:filter_frame` 与 `dimblend_experience:mob_display_catalyst`。
- 验证：`RawDeepsilverTagsTest` 3 项（原条目仍在、pickaxe optional 新增、needs_stone_tool 唯一且 optional）与 `Batch1203CompatibilityGameTests.RawDeepsilver` 2 项 GameTest（两个标签 + 木/石/铁镐 `isCorrectToolForDrops` 三档 + 五种矿对照；木镐/空手零掉落、石镐恰好一块粗深银块）通过。注：工具档位不在战利品表里——`ServerPlayerGameMode#destroyBlock` 先按选中槽的 `Player#hasCorrectToolForDrops` 判一次，够了才 `Block#playerDestroy` 掉东西；因此掉落断言走真实挖掘路径（工具塞进选中槽后 `player.gameMode.destroyBlock`，数落地 `ItemEntity`）。`Block#getDrops` 不看工具，`Level#destroyBlock` 又把 `ItemStack.EMPTY` 写死成 `LootContextParams.TOOL`，两者都区分不了档位。

### 21.3 森罗厨房米饭按碗型返还碗（`cooked-rice-bowl-return`）
- 口径备注：Batch 1210 起并入统一陶瓷碗体系，1204 版的「改 `cooked_rice` 默认 `FOOD` 组件（`ModifyDefaultComponentsEvent`）」已撤除，本节按现行实现改写；烹饪输入路径（碗装食物进锅）见 §23。
- 根因：`kaleidoscopecookery 1.4.1` 里只有 `kaleidoscope_cookery:cooked_rice` 走 `new BowlFoodOnlyItem(food, Items.BOWL)` 双参构造；该重载只给 `Item.Properties#craftRemainder` 加了碗（合成用），没写 `FOOD.usingConvertsTo`。原版 `Player#eat` 只认 `FoodProperties#usingConvertsTo`，于是碗被一起吃掉了。蛋炒饭等单参构造的同族食物早已自带转换物，不受影响。
- 现行修法（不再改默认组件）：`CookedRiceBowlReturn` 只剩 `isCookedRice(ItemStack)`（按注册名比对 `kaleidoscope_cookery:cooked_rice`），米饭默认 `FOOD` 原样保留（营养 6、饱和 12.0、`usingConvertsTo` 为空）。吃完路径由 `PlayerBowlReturnMixin`（`@WrapMethod Player#eat`）统一接管：先经 `CeramicBowls.withoutWoodReturn` 剥掉 `FOOD` 里指向普通木碗的 `usingConvertsTo`（木碗一次性、不返），再按「吃之前栈上是否带 `dimblend_experience:ceramic_bowl` 标记」调 `CeramicBowls.returnBowl`：带标记（陶碗盛装，`CeramicBowls.serve` / `mark` 打标）且非创造模式时返 1 只 `yet_another_thirst:terracotta_bowl`（手里那格吃完变空就直接换成碗；余栈则碗进背包、满则掉落）；无标记（木碗）与创造模式（`hasInfiniteMaterials`）不返。
- 玩家可见口径：木碗盛的食物吃完不返碗；陶碗盛的（带陶瓷标记）吃完返一只陶碗，创造不返；默认 `cooked_rice` 仍不返木碗，老存档旧堆因不再改默认组件也无迁移问题。
- 验证：`CookedRiceBowlReturnTest` 现 1 项（米饭缺席时 `isCookedRice` 不匹配其它食物与空堆）；`BowlPolicyTest` 4 项（木碗/陶碗同模板互不污染、标记持久与复制、合成返碗、木碗转换剥离）；`Batch1203CompatibilityGameTests.CookedRice` 2 项 GameTest（默认米饭 6/12.0/无 `usingConvertsTo`；生存玩家未标记不返碗、标记单件吃完手变 1 陶碗、标记三件余 2 米饭且背包只多 1 陶碗）。

**GameTest 接线。** 新增测试专用 `-PwithBatch1203Experience`：仅在 `:dimblend-experience` 的 `localRuntime` 纳入 `eternal-starlight 0.9.0+1.21.1+neoforge` 与 `kaleidoscope-cookery`（均 `transitive = false`），并让 `runGameTestServer` 只加载 `dimblend_compat_batch` 命名空间。命令：`./gradlew :dimblend-experience:test :dimblend-experience:jar`、`./gradlew :dimblend-experience:runGameTestServer -PwithBatch1203Experience`；新增两例须单独通过，sable void-fit/lava-melt 既有整轮时序抖动按 `8278e40` 对照。

## 22. M3 水源分级、持久化与流水继承（1.4.0）

### 22.1 生成与旧存档

YAT 1.5.2 高度基准为 `y > MOUNTAINS_Y || (y < CAVES_Y && y < MOUNTAINS_Y - 32)` 时过滤（1），其余肮脏（0）。TrainTripWorld 配置为 100、48，故 47/48/100/101 依次为 1/0/0/1。高度基准随配置变化，只有偏离基准的格子显式存档。

`ChunkStatusTasks.light` 的 HEAD 仅处理从 INITIALIZE_LIGHT 晋级的中心区块。按上下东西南北六面连通统计所有 WATER 同类源格（含含水方块、海草、海带、气泡柱），跨高度带与区块计数，不计流水和对角。发现第 4 格立即停止，最多走 3 步。只从过滤高度带起搜，只读已完成 INITIALIZE_LIGHT 的一圈邻区块，只写中心。邻区块只有在 `INITIALIZE_LIGHT` 的直接依赖把 FEATURES 钉到半径 2 时才读——判据是运行期读 `ChunkPyramid.GENERATION_PYRAMID`（`directDependencies().size() > 2 && get(2).isOrAfter(FEATURES)`），即核心 `dimblend` 的 `CorridorLavaChunkPyramidMixin` 在场；单装 `dimblend-experience`（原版半径 1 金字塔）时八格邻居一律留空按未知 `-1` 处理，贴边水体因此保守维持各自基准、不会被拆成 2/1，区块内部照常判定。正在升级的区块（`ChunkAccess#isUpgrading`，即 BelowZeroRetrogen）与旧区块一样整块跳过。搜索遇到未就绪边界不升级。总数 1～3 时仅过滤格升至杀菌（2），其余保持各自基准。Y=48～62 的湖连通 Y=47 两格凹坑时坑底仍为 1；仅有两格 Y=47 与一格 Y=48 时分别为 2、2、0。Y=128 的 15×16 下界顶盖为 1，无覆盖。旧区块加载或重打光不补算。

### 22.2 存储、更新与取水

无条件注册 `dimblend_experience:water_source_purity` 区块附件，YAT 缺席时保留存档。按位置排序的不可变整数数组从高位到低位存 Y+2048（12 位）、局部 Z、局部 X（各 4 位）、纯度（2 位，合法值 0～2）。NBT 为独立 IntArray，网络为 VarInt 个数与逐项 VarInt。空表不落盘，首次追踪只写非空数据；变更后整表替换，清空发零长度，客户端收到即使流水缓存失效。无附件或无此格时按高度回退。

服务端仅统计通过同类源水、墙面判定和 NeoForge 转源事件的水平邻居。少于两个沿用原版，两个以上须全部为 0 或全部为 1，且仍须满足原版支撑条件。混档或包含 2 时保留原版流水计算。实际转源继承共同档，仅偏离目标高度时记覆盖。源水变为另一源水保留原档，失去源水即清除；桶、发射器、融冰和创造放置不产生杀菌档。玩家及发射器取水在移除前采样；自定义行为子类覆写 `DispenseItemBehavior#dispense` 绕过采样窗口时，退回在 `consumeWithRemainder` 读发射器正对格的 `getBlockPurity` 补标，宁可落到高度基准档，也不留无标签容器让 YAT 按 `ThirstConfig.DEFAULT_PURITY = 2` 归一。Sable plot 跳过生成、写入与转源限制，流水溯源按投影世界高度计算，炼药锅始终按原坐标读写自身属性。

### 22.3 流水与显示

取水与 Jade 的流水查询仅走已加载区块。在可穿透的相邻面上向正上方和水平更高水量格逆向搜索，下落列只查上方。水源为终点，取可达源水有效档的最小值，遇 0 即停，不加流水净化奖励。找不到源水按起点世界高度回退。杀菌泉单独供水为 2，汇入过滤或肮脏水分别降至 1 或 0，切断污染当 tick 服务端恢复。客户端按维度、位置和 5 tick 时间桶缓存，附件同步使旧缓存立即失效。

## 23. 2026-12-25 批次：盛装食物用于烹饪时按碗型返还碗（`cooking-ingredient-bowl-return`）

实装口径：Kaleidoscope Cookery `1.4.1`，Kaleidoscope Contraption `1.0.2`，Create `1.21.1-6.0.10`。

### 23.1 现象与根因
- 需求：带 `dimblend_experience:ceramic_bowl` 标记的碗装食物（陶碗盛的 `kaleidoscope_cookery:cooked_rice` 等）放进森罗厨房的汤锅/炖锅作烹饪输入时，本应和吃完路径一样按碗型返碗。
- 现象：改前锅内陶碗米饭不返陶碗，且标记随未烹饪输入留在锅里（原料取出可带标记复得，有复制陶碗风险）；`container == Items.BOWL` 的碗装食物（原版汤/炖菜、单参构造的同族食物）本来正常返 `Items.BOWL`。
- 根因：cookery `ItemUtils.getContainerItem(ItemStack)` 只要物品带 `DataComponents.FOOD` 就直接返回 `FOOD.usingConvertsTo().orElse(AIR)`，不再看 `getCraftingRemainingItem` / `IHasContainer` / `BOWL_CONTAINER` 标签；`cooked_rice` 是双参 `new BowlFoodOnlyItem(food, Items.BOWL)`，只设了 `Item.Properties#craftRemainder(Items.BOWL)`（合成用），`FOOD.usingConvertsTo` 为空，锅因此判成「无容器」`AIR`。改前 `KitchenIngredientBowlMixin` / `KitchenBulkIngredientBowlMixin` 只在 `container == Items.BOWL` 时认碗，`AIR` 既没把 `ceramic` 置真也没返陶碗，`storeIngredient` 里的 `withoutMarker` 也没被触发。
- 口径决策：不动 `cooked_rice` 默认 `FOOD` 组件（改默认组件会破「默认米饭不返木碗」的 `Batch1203CompatibilityGameTests.CookedRice` 断言、并让木碗饭吃完也返木碗，与 §21.3 已定口径冲突）；只在锅的容器判定处补「碗装食物」识别：带陶瓷标记 → 返 1 只陶碗并把锅内输入剥标记；无标记（木碗）→ 不返碗（`AIR`，一次性）；非碗容器（铁桶、玻璃瓶、普通食物）→ 原样透传。

### 23.2 修法
- 新增纯策略类 `dimblend.experience.compat.bowls.KitchenIngredientBowls`（无 cookery / contraption 的编译期 import）：
  - `record Resolution(Item container, boolean ceramicBowl)` 与 `boolean stripMarker()`（`ceramicBowl` 为真时才需剥标记）。
  - `resolve(ItemStack ingredient, Item container)`：`container != AIR` 或非碗装 → `Resolution(container, false)` 原样透传（铁桶、玻璃瓶、普通食物；空堆不受理）；碗装且无标记 → `Resolution(AIR, false)`（木碗不返）；碗装且带标记 → `Resolution(CeramicBowls.emptyBowl(1).getItem(), true)`。
  - `isBowlServed(ingredient, container)`：`container == Items.BOWL`，或 `container == AIR` 且（`CookedRiceBowlReturn.isCookedRice(ingredient)` 或 `ingredient.getItem().getCraftingRemainingItem(ingredient).is(Items.BOWL)`）——覆盖双参 `BowlFoodOnlyItem` 等只设 `craftRemainder = Items.BOWL` 的碗装食物（NeoForge `Item#getCraftingRemainingItem(ItemStack)` 默认方法；1.21.1 无 `ItemStack` 同名方法）。
- 两个 mixin 的 `dimblend$ingredientContainer`（`@WrapOperation` `ItemUtils.getContainerItem`，`require = 1, allow = 1`）改为 `KitchenIngredientBowls.resolve(ingredient, original.call(ingredient))`，按 `Resolution.ceramicBowl()` 写 `ceramic`；`dimblend$giveContainer`、`dimblend$storeIngredient` 未改（创造模式不返碗仍由既有 `!isEmptyCeramic(container) || !user.hasInfiniteMaterials()` 保证，剥标记仍由 `withoutMarker` 保证）。
- 覆盖目标（各 `require = 1, allow = 1`，契约测试用真实 jar ASM 校验）：
  - `KitchenIngredientBowlMixin`：`PotBlockEntity#addIngredient`、`StockpotBlockEntity#addIngredient`、`PotBlockMovingInteraction#addIngredient`、`StockpotBlockInteraction#addIngredient`（四类各恰 1 次 `ItemUtils.getContainerItem`、1 次 `ItemUtils.getItemToLivingEntity`、1 次 `ItemStack.split`）。
  - `KitchenBulkIngredientBowlMixin`：`PotBlockEntity#addAllIngredients`、`StockpotBlockEntity#addAllIngredients`（潜行批量投料：逐个求容器、非 `AIR` 才发到玩家、入锅每项 `copyWithCount(1)` 不改调用方原堆；各恰 1 次 `getContainerItem` / `getItemToLivingEntity` / `copyWithCount`）。

### 23.3 不变量
- 默认 `cooked_rice` 的 `FOOD` 组件不动（营养 6、饱和 12.0、`usingConvertsTo` 为空），吃完路径（§21.3）不变。
- 带标记的碗装食物作输入：生存玩家返 1 只 `yet_another_thirst:terracotta_bowl`；入锅的输入与锅内已有输入都经 `withoutMarker` 剥掉 `ceramic_bowl`；创造玩家不返碗但仍剥标记。
- 木碗/无标记碗装食物：不返碗（本无标记）；铁桶/玻璃瓶等非碗容器与普通食物：容器原样返回；批量投料逐项独立判定，且不改调用方手里原堆。

### 23.4 其它烹饪站审计
- cookery 全 jar 扫描 `ItemUtils.getContainerItem(` 调用方只有 `PotBlockEntity`、`StockpotBlockEntity`、`TransmutationLunchBagItem`（吃便当袋，属进食路径非烹饪，未动）。`Steamer`、`ChoppingBoard`、`KitchenwareRacks`、`ShawarmaSpit`、`Teapot` 均不调用（0 命中）→ 无其它烹饪站需要改。
- 配方全 mods 扫描：以 `cooked_rice` 为烹饪输入只有 14 张锅类配方（pot/flex_pot）；另 6 张把 `cooked_rice` 当合成载体（carrier）的锅配方由 `PotTakeoutBowlMixin` 管，不属本需求。`farmersdelight/recipe/honey_glazed_ham_block_from_kaleidoscope.json` 与 `createlowheated` 的 mixing 配方由 `mod_loaded` 条件门控且目标 mod 未装；无 crafting / steamer / basin / chopping 配方消费 `cooked_rice`。
- Create `Basin`：`BasinRecipe.apply` 的 BasinRecipe 分支走 `Recipe#getRemainingItems(CraftingInput)`（已被 `CraftingBowlRemaindersMixin` 接到 `BowlCrafting.remainders`，合成返陶碗已覆盖）；非 BasinRecipe 分支走原版 crafting 不调 assemble（既有行为）。`BasinBowlMixin` 只管产物标记；`SteamerBowlMixin` / `FreezerBowlMixin` / `PotTakeoutBowlMixin` / `StockpotTakeoutBowlMixin` 管的是产物与取餐，均不经过 `getContainerItem`。
- 其它 `IHasContainer` 实现（`TeacupItem`、`BambooTubeRiceBlockItem`、`ShulkerShellFoodItem`、`StickReturnFoodItem`、`BowlFoodBlockItem`）均不作锅输入，无影响。

### 23.5 验证
- 单测 `KitchenIngredientBowlsTest` 6 项：标记米饭（`getContainerItem` 报 `AIR`）→ 陶碗 + 需剥标记且不改入参；无标记米饭 → `AIR`/不剥；通用 `craftRemainder = BOWL` 食物同规则；木碗炖菜 `container == BOWL` → `AIR`、标记版 → 陶碗；非碗容器（桶/瓶/苹果/带标记苹果）透传；空堆不受理。
- 契约测试 `KitchenIngredientBowlContractTest` 6 项：两 mixin 在 `dimblend_experience.mixins.json` common 列表各注册一次；`DimBlendMixinPlugin` 按 `kaleidoscope_cookery` + `kaleidoscope_contraption` 在场门控；两 mixin 目标数（4 / 2）、`remap = false`、各 2 个 `@WrapOperation` + 1 个 `@ModifyExpressionValue` 且均 `require = 1, allow = 1`；容器注入体委托 `KitchenIngredientBowls.resolve(ingredient, original.call(ingredient))` 且不直接引用 `Items.` / `CeramicBowls.`；`store`/`give` 未被改；无 public/protected/static 成员；策略类无 cookery 类型；真实 jar ASM 校验 6 个目标方法各恰 1 次 `getContainerItem` / `getItemToLivingEntity` / `split`（批量为 `copyWithCount`）。
- GameTest（`BowlGameTests.Cookery`，仅编译，待 controller 实跑）：`potSingleIngredientReturnsBowlByType`（生存 + 标记米饭 → 返 1 陶碗且存 1 米饭去标记；创造 + 标记 → 0 碗但去标记；生存 + 无标记 → 0 碗；生存 + 牛奶桶 → 返 1 铁桶）与 `potBulkIngredientsReturnBowlsOnlyForCeramicServings`（[标、无、标] 生存返 2 碗、3 槽各 1 米饭无标记、调用方原堆仍带标记；创造批量 0 碗且去标记）。
- 运行命令由 controller 执行：`./gradlew :dimblend-experience:test`、`./gradlew :dimblend-experience:runGameTestServer`（厨房 / contraption 在场）。本批开发遵守简报未跑 `gradlew`，编译与单测以脱离 Gradle 的 javac + 临时 runner 验证通过（`KitchenIngredientBowlsTest` 6 + `KitchenIngredientBowlContractTest` 6 + `BowlPolicyTest` 4 = 16/16；另 `CookedRiceBowlReturnTest` 1、`MixinHygieneContractTest` 3、`TeapotWaterBoilingMixinContractTest` 4 回归通过）。
- 版本号：本批未改 `dimblend-experience/gradle.properties` 的 `mod_version`（受简报写范围限制），由 controller 按 SemVer 递增后再打包。
