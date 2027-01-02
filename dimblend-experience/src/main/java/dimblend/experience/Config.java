package dimblend.experience;

import dimblend.experience.compat.sable.LavaMeltMath;
import java.nio.file.Path;
import java.util.function.Supplier;
import net.neoforged.fml.config.IConfigSpec;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.config.ModConfigs;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side feature switches. All exploration/compat rules are enforced on the
 * logical server, so a SERVER config keeps client installs from desyncing.
 */
public final class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    // 键名由 deathRules（旧布尔开关，v1.13 前的 A1/A2：死亡保留物品+床遗失改道重生）改为
    // deathExpClearRatio：保留物品/改道重生已取消，旧键被自动清除、新键取默认 1.0
    public static final ModConfigSpec.DoubleValue DEATH_EXP_CLEAR_RATIO = BUILDER
            .comment("探索限制 A1（v1.13 重写）：旋转维度内死亡重生按比率清空经验——重生后经验 = 死亡前(等级+进度) × (1−比率)，"
                    + "0=全保留、1=全清；无视 keepInventory 游戏规则；经验球不掉落（不能找回）。"
                    + "物品不再由本模组保留，死亡掉落交给 gamerule 与其他 mod")
            .defineInRange("deathExpClearRatio", 1.0D, 0.0D, 1.0D);

    public static final ModConfigSpec.BooleanValue DEPTH_CURSE = BUILDER
            .comment("探索限制 A3/A4：|z| 每跨过 256 生命上限 ×0.75（下限 1 点），回到 |z|≤128 完全恢复；关闭只停扣上限，层级计数照常（进度条用）")
            .define("depthCurse", true);

    public static final ModConfigSpec.BooleanValue CURSE_BOSSBAR = BUILDER
            .comment("探索限制 A5：旋转维度内在盔甲 HUD 位置常驻显示 z256 进度条（(|z| − 256×诅咒层级)/256，负数 0% + |z| 数字）")
            .define("curseBossbar", true);

    public static final ModConfigSpec.BooleanValue SAFE_ZONE = BUILDER
            .comment("探索限制 A6：|z|≤64 安全区内拦截自然类生成（放行刷怪笼/刷怪蛋/繁殖等玩家侧与机器间接生成）")
            .define("safeZone", true);

    // 键名沿用 rotatingMonsterCapMultiplier 以保住旧存档设置；值语义已从「自然刷怪全局上限倍率」
    // 扩展为「旋转维度受控怪物生成来源的密度百分比」（/dbx 面板按 0-100 显示；两种刷怪笼都不受控）。
    public static final ModConfigSpec.DoubleValue ROTATING_MONSTER_DENSITY = BUILDER
            .comment("探索限制 A12：旋转维度怪物生成密度占原版的比例（0-1，默认 0.5，/dbx 面板按 0-100% 显示）；"
                    + "自然刷怪既按此比例缩放全局上限，又在每次 finalizeSpawn 按此概率保留；"
                    + "结构/区块生成/巡逻队/增援等同按 1-比例取消；普通刷怪笼与试炼刷怪笼恢复原版产率、不受压制；"
                    + "BOSS 与玩家侧生成（刷怪蛋/命令/繁殖/转换等）永不压制；1.0 等效原版，0=停止上述受控生成；"
                    + "其它维度、其它类别（被动/水生等）不受影响")
            .defineInRange("rotatingMonsterCapMultiplier", 0.5D, 0.0D, 1.0D);

    public static final ModConfigSpec.BooleanValue GLOBAL_BEACON = BUILDER
            .comment("信标全图广播（A7，仅列车）：只有位于列车（Sable 子世界）上的信标才把效果广播至该维度全体玩家；"
                    + "地面信标一律按原版半径生效")
            .define("globalBeacon", true);

    public static final ModConfigSpec.BooleanValue NICKNAME = BUILDER
            .comment("物品昵称（A8，全局功能）：按键打开对话框（默认不绑定），也可 /dbx nickname。"
                    + "id 绑定、纯显示层、全服生效；"
                    + "运行时关闭后已下发到客户端的昵称表保留至重连（接受瞬态）")
            .define("nickname", true);

    public static final ModConfigSpec.BooleanValue REWARD_WAGON = BUILDER
            .comment("奖励车厢（R7）：旋转维度区域两端的轨道上生成可搜刮的 Sable 小车，"
                    + "内容取空或被推进折跃门后自行消失；车厢结构不可破坏、不可放置、不可交互。"
                    + "关闭后不再发现、构建或检测任何奖励车厢，已生成的车厢留在原地")
            .define("rewardWagon", true);

    public static final ModConfigSpec.IntValue NICKNAME_PERMISSION = BUILDER
            .comment("使用物品昵称（按键对话框与 /dbx nickname）所需的权限等级（0=所有人，2=管理员）")
            .defineInRange("nicknamePermission", 0, 0, 4);

    public static final ModConfigSpec.BooleanValue LOOT_MAP_FILTER = BUILDER
            .comment("A10 战利品地图过滤（全局功能，不限维度）：任何战利品箱不再产出任何地图——"
                    + "空地图、藏宝图、Dungeons Arise/Nova Structures 等一切 exploration_map 目的地一视同仁，"
                    + "最终都变成 1 张纸（minecraft:paper）。三层：战利品表加载时把 map/filled_map/MapItem 条目"
                    + "替换为纸条目（保留权重/品质/条件、丢弃函数，含 alternatives/group/sequence 嵌套）；"
                    + "运行时 exploration_map 函数一律短路产纸（不搜索结构）；全局战利品修饰器兜底"
                    + "把所有最终生成的地图堆换成 1 张纸。制图师交易不走战利品表；该路径由 A13 直接禁止"
                    + "探险图条目（与维度无关，无开关），本开关只管战利品表")
            .define("lootMapFilter", true);

    public static final ModConfigSpec.BooleanValue TREASURE_SHELL_X = BUILDER
            .comment("A11 藏宝箱贝壳 X 标记（全局功能，A10 藏宝图过滤的替代发现机制）：埋藏的宝藏生成时，"
                    + "用 dimblend_blocks:shell_marker 替换宝箱正上方沙滩表层的沙块摆成 X（中心+四对角，"
                    + "每臂独立找落点、只替换沙子，残臂跳过；宝箱裸露则整标放弃）；"
                    + "dimblend-blocks 缺席时静默跳过")
            .define("treasureShellX", true);

    public static final ModConfigSpec.BooleanValue DIESEL_ENGINE_BEHAVIOR = BUILDER
            .comment("B 板块：CDG 柴油机转速行为（点火爬梯 16rpm→每4秒+2→额定；额定后 80%~100% 随机波动并取整到整数 rpm，"
                    + "应力容量随转速同比缩放；运转中过载持续2秒确认后爆机掉落；忽略红石模拟调速——throttle 恒 1，B11）")
            .define("dieselEngineBehavior", true);

    public static final ModConfigSpec.BooleanValue DIESEL_PLACEMENT_GUARD = BUILDER
            .comment("B8：放置 CDG 柴油机（普通/组合式/巨型）时，所接 Create 动力网络转速必须已静止——"
                    + "接入运转中网络（含被其他机器带着转）的柴油机放行放置后下一 tick 破坏自身按 loot 掉落；"
                    + "不豁免创造模式；蓝图炮/setblock 等不经 EntityPlaceEvent 的路径不拦；需要 CDG 在场")
            .define("dieselEnginePlacementGuard", true);

    public static final ModConfigSpec.BooleanValue KINETIC_PLACEMENT_GUARD = BUILDER
            .comment("零转速动力方块放置守卫（2026-12-28）：把可传递应力的 Create/附属 动力方块放到正在转动"
                    + "（或理论转速非零的过载）的外部网络上时，放行放置后下一 tick 破坏自身并按 loot 掉落；"
                    + "扳手换轴/外壳包覆等旧状态已是动力方块的转换不拦；独立放置、四邻无转动方块的"
                    + "水车/手摇/创造马达/柴油机等发电机不拆；多格放置逐格检查。"
                    + "不豁免创造（ScopeMode EXEMPT_CREATIVE 可切换）；不经 EntityPlaceEvent 的路径（蓝图炮/setblock）不拦")
            .define("kineticPlacementGuard", true);

    public static final ModConfigSpec.BooleanValue DIESEL_ENGINE_OVERLOAD = BUILDER
            .comment("Diesel engine overload penalty; default true. Disabling clears pending overload fuses without changing RPM behavior.")
            .define("dieselEngineOverload", true);

    public static final ModConfigSpec.IntValue DIESEL_LOAD_GRACE_SECONDS = BUILDER
            .comment("B 板块读档宽限：进世界（开服）后这么多秒内柴油机不判爆——不累计过载确认、"
                    + "已在走的引信倒计时也暂停，宽限过后重新累计。读档时 Create 动力网络仍在重建，"
                    + "实时账本这几秒内不可信（0=关闭宽限）")
            .defineInRange("dieselLoadGraceSeconds", 5, 0, 60);

    public static final ModConfigSpec.BooleanValue DIESEL_OVERLOAD_PROBE = BUILDER
            .comment("B 板块诊断探针：柴油机疑似过载（缓存 overStressed 为真）时在日志输出 [CDG-PROBE] 行——"
                    + "疑似开始/结束、网络账本快照、成员逐项明细、网络最近账本事件回放；点引信时 WARN 完整转储。"
                    + "只读不改行为，定位完毕后可关")
            .define("dieselOverloadProbe", true);

    public static final ModConfigSpec.IntValue DIESEL_ENGINE_FUEL_TANK_MB = BUILDER
            .comment("B10：CDG 小号（普通）与中号（组合式）柴油机燃料容量（mB，默认 100，范围 1-16000；"
                    + "1000 恢复 CDG 原生）。大号（巨型）100mB 为 CDG 原样、不受此键影响。"
                    + "生效机制：双端容量均经构造器定型（普通 addBehaviours / 组合式构造器）——新放置/"
                    + "区块重进（BE 重建）生效；组合式 read 重断言走客户端同步包路径（clientPacket=true），"
                    + "防客户端容量与服务端分叉。超出新容量的存油保留烧完为止、不能再补到容量以上。"
                    + "需要 CDG 在场")
            .defineInRange("dieselEngineFuelTankMb", 100, 1, 16000);

    public static final ModConfigSpec.BooleanValue STEAM_ENGINE_OVERLOAD = BUILDER
            .comment("H 板块：Create 蒸汽引擎过载两阶段（2026-11-26 口径：过载持续 8 秒内每秒警告音 + 云粒子，"
                    + "解除即停；满 8 秒断开传动杆掉落 + 排气音 1 次 + 32 秒持续喷气云粒子，"
                    + "期间引擎等同岩浆级热源；过载解除不中断）")
            .define("steamEngineOverload", true);

    public static final ModConfigSpec.BooleanValue ELECTRIC_MOTOR_BEHAVIOR = BUILDER
            .comment("D 板块：CCA 电动马达（反转红石语义：信号在场=运转、无信号=停转；"
                    + "信号 1-15 映射 4rpm~面板额定；耗电改纯线性无待机下限；"
                    + "D7 过载锁存：kinetic 过载且|面板|>64且运转中锁信号冻输出、耗电×2、播过载音/粒子，过载恢复或FE耗尽重置）。"
                    + "开启将改变 CCA 原版'红石=停转'语义，既有红石装置请注意")
            .define("electricMotorBehavior", true);

    public static final ModConfigSpec.BooleanValue ELECTRIC_MOTOR_OVERLOAD = BUILDER
            .comment("Electric motor overload penalty; default true. Independent of redstone and energy behavior.")
            .define("electricMotorOverload", true);

    public static final ModConfigSpec.BooleanValue ALTERNATOR_IDLE_DRAIN = BUILDER
            .comment("D 板块 D5：CCA 交流发电机无有效转速输入（本 tick 不产电：停转 0rpm /"
                    + " 过载·冻结网络读数归零 / 最低转速门未满足）时内部储存 FE 自行流失开关"
                    + "（具体速率由 alternatorIdleDrainFePerSec 控制，默认 100 FE/s，可经 /dbx tune 调整）")
            .define("alternatorIdleDrain", true);

    public static final ModConfigSpec.IntValue ALTERNATOR_IDLE_DRAIN_FE_PER_SEC = BUILDER
            .comment("D 板块 D5 配套（2026-12-31）：CCA 交流发电机无有效转速输入/过载锁存期间的自放电速率"
                    + "（整数 FE/s，默认 100，范围 0-10000；0=不自放电；经 /dbx tune 面板可直接填写数据并实时生效）")
            .defineInRange("alternatorIdleDrainFePerSec", 100, 0, 10_000);

    public static final ModConfigSpec.BooleanValue ALTERNATOR_OVERSTRESS_LATCH = BUILDER
            .comment("D 板块 D8：CCA 交流发电机过载解列锁存——kinetic 网络过载且被驱动中时"
                    + "本机应力需求强制归零并锁定（网络即时解负），只播 enchanted_hit 粒子"
                    + "（每 tick×5）；2026-11-11 起交流发电机不再播过载音效（马达 D7 / 蒸汽 H1 /"
                    + "柴油机 B4 不受影响）；锁存期 FE 产出也锁 0（2026-10-15 拍板；只锁产出、"
                    + "不锁输出，buffer 存量继续流出直至放空）；理论转速与锁存时不同"
                    + "（含停机归零）即恢复（2026-10-15 拍板，原\"归零才恢复\"作废）。")
            .define("alternatorOverstressLatch", true);

    /**
     * D9 交流发电机内部储能上限（2026-11-11 用户需求）。CCA 的
     * {@code generator_capacity} 默认 5000 FE，本键把它抬到 500000（500K）。
     * 只影响内部 buffer 大小，不改编入网需求、产能率与最大输出（
     * {@code generator_max_output} 仍独立）。
     */
    public static final ModConfigSpec.IntValue ALTERNATOR_CAPACITY_FE = BUILDER
            .comment("D 板块 D9：CCA 交流发电机内部储能上限（FE，默认 500000 = 500K，"
                    + "范围 1-2147483647；设为 5000 恢复 CCA 原生 generator_capacity 量级）。"
                    + "生效机制：容量在 BE 构造器（InternalEnergyStorage）定型——新放置 /"
                    + "区块重进生效；read 读档只回填存量、不重设容量，存量按新上限钳定。"
                    + "只改内部 buffer，不改编入网应力需求、FE/t 产能率与最大输出。需要 CCA 在场")
            .defineInRange("alternatorCapacityFe", 500_000, 1, Integer.MAX_VALUE);

    public static final ModConfigSpec.BooleanValue SIMURAIL_PROTECT = BUILDER
            .comment("E 板块：Simurail 自带方块防爆防拆，仅创造模式可拆改；生存模式可右键打开物理转向架设置，不能用扳手拆卸。"
                    + "例外：create:non_breakable tag 补强为静态数据包资源，不受本开关控制（Create 机械侧防护始终生效）")
            .define("simurailProtect", true);

    public static final ModConfigSpec.BooleanValue COUPLER_REDSTONE = BUILDER
            .comment("E 板块 E5：自动车钩的红石信号解锁（true=红石信号不再断开车钩，即红石控制被禁止；false=红石信号可以断开车钩；贯通框不受影响）"
                    + "；2026-11-03 用户要求面板 coupler_redstone 默认 0=禁止，故此处默认 true。整合包 config 早已是 true，本改动让代码默认值与之一致")
            .define("couplerRedstone", true);

    public static final ModConfigSpec.BooleanValue ALLOW_SURVIVAL_COUPLER_INTERACTION = BUILDER
            .comment("Allow Survival players to right-click automatic couplers; default false. Other block protections remain active.")
            .define("allowSurvivalCouplerInteraction", false);

    public static final ModConfigSpec.BooleanValue COUPLER_CHARGE_PARTICLES = BUILDER
            .comment("E 板块 E10：被扳手充能的自动车钩散发红石粒子（纯客户端视觉）。"
                    + "只有扳手充能发粒子，红石信号解锁不发。需要 Simurail 在场")
            .define("couplerChargeParticles", true);

    public static final ModConfigSpec.BooleanValue ASSEMBLER_GUARD = BUILDER
            .comment("F 板块 F1：simulated 物理组装器禁止摆放（生存模式禁、创造模式放行；"
                    + "放行放置后本 tick 末破坏自身返还：真人回背包、机器放置掉落；需要 simulated 在场）")
            .define("assemblerGuard", true);

    public static final ModConfigSpec.BooleanValue PORTABLE_ENGINE_EXCLUSIVITY = BUILDER
            .comment("F 板块 F2：simulated 便携引擎同 Create 动力网络互斥（16 色全算同类；按连通判、与转速无关，"
                    + "零转速静置网络同样生效，通电离合器隔开的两侧不算同网）；"
                    + "实体放置的新引擎若已连着其他引擎则本 tick 末自毁；其余任何接通（传动杆/齿轮/皮带接起来、离合器切换、"
                    + "蓝图炮/装置解体、区块加载、起转）本 tick 末随机留一台、其余全毁；"
                    + "一律按 loot 掉落、无豁免；需要 simulated+create 在场）")
            .define("portableEngineExclusivity", true);

    public static final ModConfigSpec.BooleanValue TRAIN_SOUNDS = BUILDER
            .comment("E 板块 E2-E4：转向架行驶轨道节奏循环（音量/音调随速度）+ 刹车/松闸气阀触发音。"
                    + "需要 Simurail 在场；客户端经 ConfigSync 同步后生效")
            .define("trainSounds", true);

    // 键名 trainBrakeSoundSpeedThreshold（E3 施闸音速度门，v1.19 默认 2.0）随批次 1204
    // 持续刹车声重做废弃：普通施闸声改成编组级一次性声音（4 m/s 起播 / 2 m/s 淡出，
    // 规则常量在 TrainSpeedGateMath，不再可调）。旧键由 NeoForge 自动清除。

    public static final ModConfigSpec.BooleanValue WIDE_GAUGE_PARTICLES = BUILDER
            .comment("E 板块 E6：幻纱宽轨上的车架在其 y-1 5x5 范围生成下落的末地烛粒子（纯客户端视觉）。需要 Simurail 在场")
            .define("wideGaugeParticles", true);

    // 键名 offStructureTeleport（v1.8 E7 离结构传送）随 v1.18 机制重做废弃：旧键被自动清除，
    // 新机制（无人值守刹车锁存）用 trainDeadmanBrake / trainDeadmanGraceSeconds 两键。
    // v1.19 作废的 trainDeadmanRadius（判定半径）已随值守口径改为纯 Sable 挂载而删除：
    // 全仓没有任何检测代码读它，面板/文档同步移除，避免留一个无效旋钮。
    public static final ModConfigSpec.BooleanValue TRAIN_DEADMAN_BRAKE = BUILDER
            .comment("E 板块 E7'：旋转维度内编组在动（存在 >4 m/s 车架）且没有任何玩家通过 Sable 挂载"
                    + "站在/乘在该编组车厢上时，连续保持 trainDeadmanGraceSeconds 秒（默认 8，0=首次扫描即触发）"
                    + "后该编组全列车架强制满刹锁存（宽限期内完全静默：不发动作栏、不播预警音）；"
                    + "任意车架红石信号等级变化即解除所在编组全部紧急刹车（上升、下降、正强度间变化均有效）。"
                    + "锁存期间强制驱动网络过载（按网络容量×1.5 反算转向架应力），触发动力源"
                    + "柴油机过载惩罚——掉下车=事故。末影龙龙息幕墙的末影刹车是另一入口，始终立即触发、不受本值影响。"
                    + "需要 Simurail+Sable 在场")
            .define("trainDeadmanBrake", true);

    public static final ModConfigSpec.DoubleValue TRAIN_DEADMAN_GRACE_SECONDS = BUILDER
            .comment("E 板块 E7' 配套：无人值守刹车宽限（秒，0.0-30.0，默认 8.0）——"
                    + "编组在动（存在 >4 m/s 车架）且无人值守（没有任何活着的非旁观玩家经 Sable 挂载"
                    + "站在/乘在该编组任一车厢上）需连续保持该时长才满刹锁存；"
                    + "宽限期内完全静默，玩家回到车上、编组降到 ≤4 m/s 或任意车架红石等级变化都清零重计；"
                    + "新联挂进来的车厢取整组最晚开始时间（Math.max），不会刚挂上就被误刹。"
                    + "0.0 = 保持旧行为（首次扫描即触发）；30.0 为上限。经 /dbx 面板可调")
            .defineInRange("trainDeadmanGraceSeconds", 8.0D, 0.0D, 30.0D);

    public static final ModConfigSpec.BooleanValue TRAIN_LATERAL_FORCE = BUILDER
            .comment("E 板块 E8：车架速度大于 4 m/s 时以 速度/20 的概率施加横向力；每个 Sable 结构每轮仅随机"
                    + "挑选一个高速启用车架抽签（默认每 1.0 秒、100 pN、范围 0-1000，持续 10 tick）。全维度；需要 Simurail 在场")
            .define("trainLateralForce", true);

    // 键名由 trainFixedBrakeSignal（v1.14 布尔：任意正强度一律按 1 级计）改为 trainBrakeSignalCap：
    // 旧布尔语义是上限 1 的特例，上限可调后开关与上限两键语义重复故合并；旧键被自动清除、新键取默认 1（v1.14 行为不变）
    public static final ModConfigSpec.IntValue TRAIN_BRAKE_SIGNAL_CAP = BUILDER
            .comment("E 板块 E9：转向架可接收红石信号的最大强度（级，1-15）：不高于上限的信号原样生效，"
                    + "超过上限的强度统一压到上限（刹车力度与动力网络应力同按修正后强度；"
                    + "原行为为随信号强度线性，上限 15 即等效关闭恢复原版）。全维度；需要 Simurail 在场；经 /dbx 面板可调")
            .defineInRange("trainBrakeSignalCap", 1, 1, 15);

    // 键名由 trainShakeIntervalSeconds（旧默认 2.0、旧范围 0.0-60.0）改为 trainShakeDrawIntervalSeconds：
    // 老配置中的 2.0 仍落在 [0.2, 32.0] 内，不改名 NeoForge 会保留旧值；改名后自动清除旧键并应用默认 1.0
    public static final ModConfigSpec.DoubleValue TRAIN_SHAKE_INTERVAL_SECONDS = BUILDER
            .comment("Random train shaking draw interval in seconds; default 1.0. Range 0.2-32.0, step 0.1.")
            .defineInRange("trainShakeDrawIntervalSeconds", 1.0D, 0.2D, 32.0D);

    // 键名由 trainLateralShakeForcePn（旧默认 200、旧范围 0-2000）改为 trainAdditionalLateralForcePn：
    // 老配置中的 200 仍落在 [0, 1000] 内，不改名 NeoForge 会保留旧值；改名后自动清除旧键并应用默认 100
    public static final ModConfigSpec.IntValue TRAIN_SHAKE_FORCE_PN = BUILDER
            .comment("Additional lateral force per random train shaking in pN; default 100. Range 0-1000, step 1. 0 disables lateral force.")
            .defineInRange("trainAdditionalLateralForcePn", 100, 0, 1000);

    public static final ModConfigSpec.BooleanValue VILLAGER_MASTER = BUILDER
            .comment("G 板块 G1：旋转维度内村民首次获得职业时定大师并补全全部交易，每条只能成交一次、不补货，掉工作站点不掉职业；"
                    + "无业新生保持无业不指派，存量不追溯，傻子/婴儿/流浪商人跳过")
            .define("villagerMaster", true);

    public static final ModConfigSpec.BooleanValue STRUCTURE_BED = BUILDER
            .comment("G 板块 G2：旋转维度内只有 sable 结构上的床可交互（睡/设重生点）；破坏不管，创造模式豁免")
            .define("structureBed", true);

    public static final ModConfigSpec.BooleanValue PORTAL_BAN = BUILDER
            .comment("G 板块 G4：旋转维度内禁一切传送门生成与跨维度旅行；折跃门方块全局禁传送（留块）。回家通道不管")
            .define("portalBan", true);

    public static final ModConfigSpec.BooleanValue COPPER_SINK_INFINITE = BUILDER
            .comment("铜水槽无限水：默认关闭，关闭后沿用 Create Fluid 的 2000mB 有限储罐；开启还需要上游 infiniteWater 配置允许")
            .define("copperSinkInfinite", false);

    public static final ModConfigSpec.BooleanValue LIMITED_WATER = BUILDER
            .comment("G 板块 G3 有限水：旋转维度内每次写入源水（water8），先看以该格为球心 8 格内最近的非旁观玩家——"
                    + "该玩家为创造模式则不检测、原样写入；其余情况（生存/冒险，或 8 格内无人）检测水平四邻："
                    + "源水或冰/浮冰/蓝冰 ≥2 格保留源水，0-1 格改写为流动 water7。流动水、含水方块、霜冰不计；"
                    + "只拦新写入，已存在的水与世界生成不动；Sable 载具上的玩家与方块按真实世界坐标计距")
            .define("limitedWater", true);

    /** 已停用（批次 1207 条目 5 解除禁令）；键保留只为旧配置兼容，代码不再读取。 */
    public static final ModConfigSpec.BooleanValue ICE_PLACEMENT_BAN = BUILDER
            .comment("已停用（批次 1207 解除冰放置禁令，三种原版冰全部可放置）；保留键避免旧配置报错")
            .define("icePlacementBan", true);

    public static final ModConfigSpec.BooleanValue SABLE_STRUCTURE_VOID_FIT = BUILDER
            .comment("G 板块 G3 配套：旋转维度内给 Sable 载具的世界投影体积拟合 structure_void，"
                    + "水不会流进行驶中的载具（原版流体永不占据 structure_void）。"
                    + "拟合格不入存档（区块序列化时临时剥成空气再还原）；"
                    + "关闭后调度整体暂停：不再新增拟合、也不再检测载具消失——已加载区块内的"
                    + "存量空位保留到区块卸载重载（落盘时被剥离）或重新打开开关后由调度清理；"
                    + "需要 Sable 在场")
            .define("sableStructureVoidFit", true);

    public static final ModConfigSpec.IntValue SABLE_VOID_FIT_REFIT_TICKS = BUILDER
            .comment("结构空位拟合的扫描周期（tick）：默认 5 即每秒 4 次位姿检查；"
                    + "位姿变化超阈值才重算体素，每 20 个周期强制自愈一次")
            .defineInRange("sableVoidFitRefitTicks", 5, 1, 40);

    public static final ModConfigSpec.BooleanValue SABLE_LAVA_MELT = BUILDER
            .comment("G 板块 G6（结构空位拟合配对）：旋转维度内岩浆/岩浆流按"
                    + " sableLavaMeltSpeed 倍徒手速度（默认 4 倍）"
                    + "熔毁位于 Sable 结构上的方块并使其掉落（同格及投影体积 0.25 容差内"
                    + "持续浇淋累计进度，接触中断清零；硬度只决定速度不设阈值——黑曜石级"
                    + "默认倍率下约 62.5 秒才熔、硬度负免疫；#dimblend_experience:lava_melt_immune 标签"
                    + "（继承 create:non_breakable，转向架/自动车钩等机械不可破坏部件）免疫；"
                    + "掉落走方块自身规则、容器内容物并入；"
                    + "熔毁进行中在被浇方块的世界侧投影位置每轮扫描播一次 block.fire.extinguish）。"
                    + "开启时拟合只保留安全柱顶（正下方仍是拟合目标格，含给悬空柱顶补的封口格）"
                    + "的熔岩、其余驱逐——熔岩停在车顶线浇穿、不会从完整船壳漏下，逐层向下推进；"
                    + "关闭后本特性停摆、熔岩与水同被拟合驱逐；需要 Sable 在场")
            .define("sableLavaMelt", true);

    public static final ModConfigSpec.DoubleValue SABLE_LAVA_MELT_SPEED = BUILDER
            .comment("G6 熔毁速度倍率（相对徒手挖掘）：默认 4.0 即徒手 16 秒的方块浇 4 秒熔掉；"
                    + "范围 0.5-64.0、步进 0.1（/dbx 调参面板同步可调，运行中改值即时生效，"
                    + "已累进度不变、后续按新速率累计）；0 即停手的语义由 sableLavaMelt 开关承担；"
                    + "任何方块单次熔毁最快不超过 3 秒（60 tick，LavaMeltMath.MIN_MELT_TICKS）——"
                    + "每 tick 进度硬钳制在 1/60 以内，倍率调到 64.0 也突破不了这个下限，"
                    + "硬度 0 的红石线/红石火把等瞬破方块同样至少浇满 3 秒才熔")
            .defineInRange("sableLavaMeltSpeed", LavaMeltMath.DEFAULT_SPEED_MULTIPLIER, 0.5D, 64.0D);

    public static final ModConfigSpec.IntValue SABLE_VOID_FIT_SCAN_BUDGET = BUILDER
            .comment("结构空位拟合的单扫描载具预算：每个扫描周期（见 sableVoidFitRefitTicks）最多"
                    + " refit 的载具数，超出预算的载具下一轮优先。默认 2；同维度载具密集"
                    + "（数十辆）时调高可消除扫描饥饿（GameTest 套件钉 64 就是这个场景）")
            .defineInRange("sableVoidFitScanBudget", 2, 1, 64);

    public static final ModConfigSpec.IntValue SABLE_LAVA_MELT_SCAN_BUDGET = BUILDER
            .comment("G6 岩浆熔毁的单扫描载具预算：每 5 tick 一轮最多扫描的载具数（游标轮询分摊），"
                    + "默认 2；同维度载具密集时调高可消除扫描饥饿（GameTest 套件钉 64）")
            .defineInRange("sableLavaMeltScanBudget", 2, 1, 64);

    // G5（enderStorageStructureOnly：末影箱/末影水缸仅限 sable 结构放置）已于 2026-11-14 取消：
    // 末影箱/水缸均改为消耗虚空核心并放开地面摆放，列车专属物流箱改由 dimblend_blocks:train_ender_chest 承担。
    // 删除此配置键使已有存档的 dimblend_experience-server.toml 自动清理遗留项。

    public static final ModConfigSpec.BooleanValue COPYCAT_OBSIDIAN_HARDNESS = BUILDER
            .comment("伪装硬度（全局功能，不限维度）：Create / Copycats+ / Create Connected"
                    + " 的全体伪装方块统一黑曜石硬度（挖掘/爆抗/末影龙凋灵免疫，含钻石镐采集校验）。"
                    + "与 dimblend-blocks 的 C0 共存（两者都装时以本 BlockState 拦截为准，行为一致）")
            .define("copycatObsidianHardness", true);

    public static final ModConfigSpec.BooleanValue ITEM_DRAIN_IRRIGATION = BUILDER
            .comment("分液池保湿（全局功能，不限维度）：水箱只要有水，就给周围同层土壤保湿；"
                    + "经 NeoForge FarmlandWaterManager 票据维持 MOISTURE（无催熟，催熟见 itemDrainGrowth*）；"
                    + "保湿不消耗水量、无最低水量门槛；建票时把范围内耕地主动拉满一次，"
                    + "其余时间走原版耕地 randomTick 节奏；空水箱/非水时摘票，回水后自动重建")
            .define("itemDrainIrrigation", true);

    // 键名由 itemDrainIrrigationRadius（旧默认 5=11x11）改为 itemDrainCoverageRadius：
    // NeoForge 对已存在的键保留旧值，不改名则老配置永远停在 11x11；改名后旧键被自动清除、新键取默认 3
    public static final ModConfigSpec.IntValue ITEM_DRAIN_COVERAGE_RADIUS = BUILDER
            .comment("分液池保湿/催熟半径（格）：默认 3 即 7x7；改动后下次重建票据时生效")
            .defineInRange("itemDrainCoverageRadius", 3, 1, 8);

    public static final ModConfigSpec.BooleanValue ITEM_DRAIN_GROWTH = BUILDER
            .comment("分液池催熟（全局功能，不限维度）：存水不低于阈值时，每周期随机挑范围内一株植物"
                    + "走原版骨粉逻辑催熟（仅作物型骨粉目标；草方块/草丛/苔藓/菌岩/缠根泥土/"
                    + "海草/粉红色花簇等蔓延/装饰型不算候选）；"
                    + "骨粉生效才扣水，范围内无目标或骨粉判定未生效时不扣；"
                    + "范围内无可催熟作物时倒计时停走，作物出现后自动恢复计时")
            .define("itemDrainGrowth", true);

    // 键名由 itemDrainGrowthIntervalTicks（旧默认 1200=60 秒）改为按秒的 itemDrainGrowthIntervalSeconds，
    // 理由同 itemDrainCoverageRadius：老配置的旧值不会被新默认覆盖
    public static final ModConfigSpec.IntValue ITEM_DRAIN_GROWTH_INTERVAL_SECONDS = BUILDER
            .comment("分液池催熟周期（秒）；默认 30")
            .defineInRange("itemDrainGrowthIntervalSeconds", 30, 1, 600);

    public static final ModConfigSpec.IntValue ITEM_DRAIN_GROWTH_COST_MB = BUILDER
            .comment("分液池每次催熟生效扣除的水量（mb，1 桶=1000）；0=免费催熟；默认 20，经 /dbx tune 面板可调")
            .defineInRange("itemDrainGrowthCostMb", 20, 0, 1500);

    public static final ModConfigSpec.IntValue ITEM_DRAIN_GROWTH_MIN_MB = BUILDER
            .comment("分液池存水低于此水量（mb）时停止催熟（保湿不受影响）；回水后自动恢复")
            .defineInRange("itemDrainGrowthMinMb", 200, 0, 1500);

    public static final ModConfigSpec.BooleanValue ITEM_DRAIN_PIPE_REFILL = BUILDER
            .comment("分液池管道补水（全局功能，不限维度）：开放分液池注入口，允许流体管道/泵向池内注水"
                    + "（原版机械动力禁止管道灌入分液池、且正上方无流体接口，本开关两者都放开；侧面/底面/顶面均可接管道）；"
                    + "关闭后恢复原版行为")
            .define("itemDrainPipeRefill", true);

    public static final ModConfigSpec.BooleanValue ITEM_DRAIN_NETHER_EVAPORATION = BUILDER
            .comment("N6 分液池下界蒸发（全局功能，不限维度）：分液池位于下界群系（原版 #minecraft:is_nether"
                    + " 或 NeoForge #c:is_nether）时，池内存水按 itemDrainNetherEvaporationRateMbPerSecond 持续蒸发到空；"
                    + "只蒸发水，岩浆等其它流体不动；管道回注与蒸发可同时进行（回注补多少就扣多少）；"
                    + "Sable 结构上的分液池按载具当前世界位置的群系判定（列车开进旋转维度下界带同样生效）")
            .define("itemDrainNetherEvaporation", true);

    // 键名由 itemDrainNetherEvaporationMbPerSecond（旧默认 50）改为 itemDrainNetherEvaporationRateMbPerSecond（新默认 1），
    // 确保旧存档自动清理老值并切换至 1 mB/s 新口径
    public static final ModConfigSpec.IntValue ITEM_DRAIN_NETHER_EVAPORATION_RATE_MB_PER_SECOND = BUILDER
            .comment("N6 配套：下界群系分液池的蒸发速率（mB/秒，默认 1，范围 0-1500）；"
                    + "0=不蒸发；每 10 tick 结算一次，不足整拍 1 mB 的余数跨拍累加，长期平均恰为配置值；"
                    + "单拍最多扣当拍实存水量，不会扣成负数")
            .defineInRange("itemDrainNetherEvaporationRateMbPerSecond", 1, 0, 1500);

    public static final ModConfigSpec.ConfigValue<String> ROTATING_DIMENSION_ID = BUILDER
            .comment("探索限制规则（A1-A6）生效的维度 id，必须带命名空间（缺命名空间将回退默认 dimblend:rotating 并记错误日志）")
            .define("rotatingDimensionId", "dimblend:rotating");

    public static final ModConfigSpec.BooleanValue SABLE_HEADLIGHT = BUILDER
            .comment("Render custom headlight cones for amethyst-activated dndecor frontlights in the world and on Sable vehicles (without Iris).")
            .define("sableHeadlight", true);
    public static final ModConfigSpec.DoubleValue SABLE_HEADLIGHT_RANGE = BUILDER
            .comment("Maximum headlight reach in blocks.")
            .defineInRange("sableHeadlightRange", 24.0D, 4.0D, 64.0D);
    public static final ModConfigSpec.DoubleValue SABLE_HEADLIGHT_ANGLE = BUILDER
            .comment("Full headlight cone angle in degrees.")
            .defineInRange("sableHeadlightAngle", 50.0D, 10.0D, 120.0D);
    public static final ModConfigSpec.DoubleValue SABLE_HEADLIGHT_INTENSITY = BUILDER
            .comment("Headlight intensity, before soft exposure limiting.")
            .defineInRange("sableHeadlightIntensity", 1.0D, 0.0D, 3.0D);
    public static final ModConfigSpec.BooleanValue SABLE_HEADLIGHT_FOG = BUILDER
            .comment("Render volumetric headlight haze.")
            .define("sableHeadlightFog", true);
    public static final ModConfigSpec.DoubleValue SABLE_HEADLIGHT_FOG_DENSITY = BUILDER
            .comment("Headlight haze density; zero skips the volumetric pass.")
            .defineInRange("sableHeadlightFogDensity", 0.35D, 0.0D, 2.0D);
    public static final ModConfigSpec.IntValue SABLE_HEADLIGHT_FOG_SAMPLES = BUILDER
            .comment("Ray-march samples per headlight at half width and half height.")
            .defineInRange("sableHeadlightFogSamples", 8, 4, 24);
    public static final ModConfigSpec.BooleanValue SABLE_HEADLIGHT_OCCLUSION = BUILDER
            .comment("Block-grid shadows for headlight surface light and haze (walls, pillars, vehicles).")
            .define("sableHeadlightOcclusion", true);
    public static final ModConfigSpec.BooleanValue SABLE_HEADLIGHT_LAVA_HIGHLIGHT = BUILDER
            .comment("Pulsing orange 2x2x2 wireframe box (touching boxes merged) around lava a lit headlight beam reaches (client-only drawing, "
                    + "follows the headlight renderer's Sable/Veil/no-Iris gate and the occlusion option).")
            .define("sableHeadlightLavaHighlight", true);
    public static final ModConfigSpec.IntValue OBSERVER_BLAZE_RADIUS = BUILDER
            .comment("Observer blaze detection radius in blocks (16-64, default 32): the block emits redstone strength 15 "
                    + "while a lit headlight beam marks lava whose top-face centre is within this distance of its world "
                    + "position. Both sableHeadlight and sableHeadlightLavaHighlight must be on; no client is involved.")
            .defineInRange("observerBlazeRadius", 32, 16, 64);

    /**
     * R6 gate: how many force-loaded Sable structures carrying chassis-frame blocks the
     * save may hold before a depot stops handing out its free car.
     */
    public static final ModConfigSpec.IntValue STATION_CARRIAGE_LIMIT = BUILDER
            .comment("R6 起始站场：存档内已有多少台「含车架方块的 forceload Sable 结构」之后不再生成站场车厢，"
                    + "范围 3-11，默认 6，精度 1。按整存档计（不限维度），本 mod 预置的底盘同样计数。"
                    + "仅在到达阈值时跳过站场那台；动力底盘（X=32）不受此限制。")
            .defineInRange("stationCarriageLimit", 6, 3, 11);

    /**
     * 死亡保留物品（item 11）：默认开，镜像到原版 {@code keepInventory} 游戏规则。
     * 面板改动走批事务（{@code TuningBatchHandler}）后再由 {@code KeepInventoryConfigSync} 投影；
     * 必须定义在 {@code BUILDER.build()} 之前。
     */
    public static final ModConfigSpec.BooleanValue KEEP_INVENTORY = BUILDER
            .comment("Keep inventory on death. Mirrored onto the vanilla keepInventory game rule.")
            .define("keepInventory", true);

    /**
     * Item 28 / 批次 1207 Item 14：剪切销 / 过应力离合器 / 动力桥接器配方开关
     * （默认关 = 三个物品都没有获取途径）。
     *
     * <p>配方表在数据包重载时重建，所以本值<b>只在 {@code /reload}（或重开存档）后生效</b>，
     * 面板不做运行时热改表/广播配方包（用户拍板的 Option 3）。{@code dimblend_craft} 通过反射读
     * {@code TuningSettings.isShearPinRecipesEnabled()}，因此该 getter 必须能在未加载时安全返回 false。
     */
    public static final ModConfigSpec.BooleanValue SHEAR_PIN_RECIPES_ENABLED = BUILDER
            .comment("Item 28 / 批次 1207 Item 14：剪切销（create:cutting/shaft）、过应力离合器"
                    + "（create_connected:crafting/kinetics/overstress_clutch）与动力桥接器"
                    + "（create_connected:crafting/kinetics/kinetic_bridge）配方开关，默认关。"
                    + "开启后三条配方保留；关闭则三条都从配方表移除，三个物品没有任何获取途径"
                    + "（上游过应力离合器配方已恢复，由本开关决定是否保留，所以本开关是它们唯一的存在条件）。"
                    + "需要 dimblend_craft 在场才有效果。修改后需执行 /reload 生效（不热切换）")
            .define("shearPinRecipes", false);

    /**
     * Fishing water abundance (batch 1218): when on, the landing chunk's 5-chunk cross
     * percentage is shown in the action bar and a full cross blocks all bites. Fish
     * catches always increment the chunk abundance even when this switch is off.
     */
    public static final ModConfigSpec.BooleanValue FISHING_ABUNDANCE_ENABLED = BUILDER
            .comment("钓鱼水域丰度：开启时落水显示十字五区块丰度百分比并在丰度耗尽时阻止咬钩；关闭只停提示与阻止，钓到鱼仍照常累计区块丰度")
            .define("fishingAbundance", true);

    /**
     * Global kill feed broadcast (batch 1219): when on and TaCZ ({@code tacz}) is installed,
     * every gun kill is broadcast to all players on the server (not just those tracking the
     * shooter) and each client shows its own local line only once (local copy suppressed).
     * When off, upstream {@code tacz_kill_feed} keeps its original local-only behaviour.
     * {@code tacz_kill_feed} is only the client-side formatter/filter source, not a hard requirement.
     */
    public static final ModConfigSpec.BooleanValue KILL_FEED_GLOBAL_ENABLED = BUILDER
            .comment("击杀信息全局广播：开启（默认）且 TaCZ（tacz）在场时，枪杀信息向全服玩家广播，客户端只显示全局那一条；客户端排版展示依赖 tacz_kill_feed（可选），关闭则退回 tacz_kill_feed 原本的附近追踪可见")
            .define("killFeedGlobal", true);

    /**
     * Fuel Cell extra efficiency factor (2026-12-28, Item 6): multiplier applied on top of the live
     * CCA/CDG fuel-cell formula ({@code fePerSec * burnMult * extraLoss}), range 0.2..1.0, default 0.8.
     */
    public static final ModConfigSpec.DoubleValue FUEL_CELL_EXTRA_LOSS = BUILDER
            .comment("燃料电池（createpropulsion:coral_generator）额外效率系数：在实时公式结果上再乘该系数，默认 0.8（范围 0.2~1.0）")
            .defineInRange("fuelCellExtraLoss", 0.8D, 0.2D, 1.0D);

    /**
     * TaCZ gunshot raw loudness global multiplier in percent (batch 0102b): applied directly onto
     * recipe-derived raw loudness (exact integer ceil {@code (raw * percent + 99) / 100}) before
     * open-air silencer halving and the 128-block radius cap. Synced to clients via the tuning
     * snapshot so ammo item tooltips reflect the live scaled loudness. Range 0..200, default 50.
     */
    public static final ModConfigSpec.IntValue GUNSHOT_LOUDNESS_PERCENT = BUILDER
            .comment("TaCZ 枪声原始响度全局倍率（百分比，整数 0-200，默认 50 = 50%）：先乘在弹药原始响度上向上取整，"
                    + "再在开阔地按消音折半并封顶 128 格；物品栏弹药「响度等级」实时同步显示缩放后数值；"
                    + "0 关闭大半径聚怪与远距点名（不影响贴脸 2 格激怒与幽匿震动）。需要 tacz 在场")
            .defineInRange("gunshotLoudnessPercent", 50, 0, 200);

    static final ModConfigSpec SPEC = BUILDER.build();

    /**
     * 配置是否已加载。SERVER 配置在同步/加载完成前 {@code Value#get()} 会抛
     * {@link IllegalStateException}（"Cannot get config value before config is loaded"），
     * capability provider 等任意端任意时机都可能被查询的路径必须先判本方法。
     */
    public static boolean isLoaded() {
        return SPEC.isLoaded();
    }

    /** The client overlay may only edit the synced, in-memory server config. */
    public static IConfigSpec.ILoadedConfig remoteBacking() {
        for (ModConfig config : ModConfigs.getConfigSet(ModConfig.Type.SERVER)) {
            var backing = selectRemoteBacking(config.getSpec(), config::getLoadedConfig, config::getFullPath);
            if (backing != null) {
                return backing;
            }
        }
        return null;
    }

    static <T> T selectRemoteBacking(IConfigSpec spec, Supplier<T> loadedConfig, Supplier<Path> fullPath) {
        if (spec != SPEC) {
            return null;
        }
        var loaded = loadedConfig.get();
        return loaded != null && !hasBackingFile(fullPath) ? loaded : null;
    }

    private static boolean hasBackingFile(Supplier<Path> fullPath) {
        try {
            return fullPath.get() != null;
        } catch (IllegalStateException ignored) {
            // FML throws when the loaded config has no file path.
            return false;
        }
    }

    public static void save() {
        SPEC.save();
    }

    private Config() {
    }
}
