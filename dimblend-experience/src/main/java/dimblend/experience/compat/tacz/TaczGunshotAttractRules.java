package dimblend.experience.compat.tacz;

/**
 * TaCZ 枪声生物反应（批次 1220 重做，Q8 = {@code neutral_priority_safe_passive}）的纯函数规则：
 * 生物三分类、中立激怒资格、敌对吸引动作判定、被动驱散判定与节流/预算门控。
 * 全部是静态纯函数，单测直接打（不碰实体/世界/TaCZ 类）。
 *
 * <p>设计口径（半径来自弹药响度，见 {@link TaczAmmoLoudnessRules}）：</p>
 * <ul>
 *   <li><b>中立生物</b>（{@code NeutralMob}，优先于 {@code Enemy} 判定；原版实现类：
 *       末影人、僵尸猪灵、狼、蜜蜂、北极熊、铁傀儡）：常规枪声
 *       <b>完全无视</b>；仅当这一发满足 {@code !silenced && postSilencer > 128} 时，在 128 格内
 *       找距离开枪玩家最近的 1 只「未敌对、非幼年、非已驯服宠物、非玩家建造铁傀儡」的中立生物
 *       变为敌对。</li>
 *   <li><b>敌对生物</b>（{@code Enemy} 且非 {@code NeutralMob}）：在生效半径内吸引——内圈
 *       {@code min(半径 × 0.40, 24)} 且有视线直接锁定射击者（{@code AGGRO}），外圈只让闲着的怪
 *       去声源调查（{@code INVESTIGATE}）；Brain 驱动怪（猪灵/疣猪兽/僵尸疣猪兽/旋风人）只调查；
 *       Boss 排除；幼年敌对怪不吸引。</li>
 *   <li><b>被动生物</b>（{@code PathfinderMob} 且非 {@code Enemy}、非 {@code NeutralMob}）：
 *       在生效半径内被驱散（远离声源逃跑）；已驯服宠物（{@code TamableAnimal#isTame}）、
 *       村民（{@code AbstractVillager}）、玩家建造的铁傀儡、Boss、NoAI 不驱散。</li>
 *   <li>节流/预算/振动常量沿用批次 1219：同一射击者 {@link #SHOOTER_COOLDOWN_TICKS}（10 tick）、
 *       全服每 tick 至多 {@link #MAX_SCANS_PER_TICK} 次扫描、单类单次最多
 *       {@link #MAX_MOBS_PER_SCAN} 只怪、{@code GameEvent.EXPLODE} 每射击者每
 *       {@link #GAME_EVENT_COOLDOWN_TICKS}（20 tick）至多一次。</li>
 * </ul>
 */
public final class TaczGunshotAttractRules {

    /** 敌对吸引半径上限 = 响度封顶 128 格。 */
    public static final double MAX_ATTRACT_RADIUS = TaczAmmoLoudnessRules.MAX_LOUDNESS_RADIUS;
    /** 内圈锁定半径 = min(半径 × 0.40, 24)。 */
    public static final double INNER_AGGRO_RATIO = 0.40D;
    public static final double INNER_AGGRO_MAX_RADIUS = 24.0D;
    /** 同一射击者两次扫描之间的最少 tick 数（10 tick = 0.5 s）。 */
    public static final long SHOOTER_COOLDOWN_TICKS = 10L;
    /** 同一射击者两次 {@code GameEvent.EXPLODE} 振动之间的最少 tick 数。 */
    public static final long GAME_EVENT_COOLDOWN_TICKS = 20L;
    /** 全服每 tick 最多允许的实体扫描次数。 */
    public static final int MAX_SCANS_PER_TICK = 4;
    /** 单次扫描每类（敌对 / 被动 / 中立候选）最多处理的怪数（按距离取最近）。 */
    public static final int MAX_MOBS_PER_SCAN = 16;
    /** 外圈「过去调查」的寻路速度倍率。 */
    public static final double INVESTIGATE_SPEED = 1.15D;
    /** 被动生物远离声源逃跑的寻路速度倍率。 */
    public static final double PASSIVE_FLEE_SPEED = 1.35D;
    /** {@code DefaultRandomPos.getPosAway(mob, horizontal, vertical, soundPos)} 的水平搜索格数。 */
    public static final int PASSIVE_FLEE_HORIZONTAL = 8;
    /** {@code DefaultRandomPos.getPosAway} 的垂直搜索格数。 */
    public static final int PASSIVE_FLEE_VERTICAL = 4;
    /** 求不到安全逃跑点时的兜底逃跑距离（沿远离声源方向直走）。 */
    public static final double PASSIVE_FLEE_FALLBACK_DISTANCE = 8.0D;
    /** 寻找「最近 1 只未敌对中立生物」的搜索半径（格）。 */
    public static final double NEUTRAL_AGGRO_SEARCH_RADIUS = TaczAmmoLoudnessRules.NEUTRAL_AGGRO_SEARCH_RADIUS;
    /** 任意 TaCZ 枪械每次激发（不论口径与消音）直接激怒近距中立生物的半径（格，闭区间）。 */
    public static final double CLOSE_RANGE_NEUTRAL_AGGRO_RADIUS = 2.0D;
    /**
     * 近距激怒粗筛盒子的外扩余量（格）：原版 {@code AABB#intersects} 使用严格不等号（{@code <}/{@code >}），
     * 若只按 {@code ±2.0} 建粗筛盒，正上方距离恰好 {@code (0, +2.0, 0)} 的实体其包围盒底面
     * {@code minY == box.maxY} 会被严格相交判定漏掉；外扩 0.25 格后仍以精确平方距离 {@code <= 4.0} 收口。
     */
    public static final double CLOSE_RANGE_BROAD_PHASE_PADDING = 0.25D;
    /** 室内屋顶判定向上扫描的最大格数（从射击者眼睛上方一格起算，兼容高走廊/神殿且不误把下界基岩顶当屋顶）。 */
    public static final int ROOF_SCAN_HEIGHT = 16;
    /**
     * 有顶棚维度（如 {@code minecraft:the_nether}，{@code hasCeiling() == true}）顶部基岩渐变层厚度（格）：
     * 原版 {@code SurfaceRuleData.java:329} 为 {@code VerticalAnchor.belowTop(5)} 到 {@code top()}
     * （下界 {@code logicalHeight = 128} 时基岩层位于 {@code y = 123..127}），屋顶扫描须严格止步于其下。
     */
    public static final int CEILING_BEDROCK_MARGIN = 5;

    /**
     * 批次 0102b · Q2 结构内且室内时的聚怪隔离口径：
     * <ul>
     *   <li>{@link #ISOLATE_SAME_STRUCTURE}（口径 A，默认）：射击者在结构构件内且处于室内时，
     *       隔离结构外部所有生物，仅允许<b>同一座结构</b>（共享至少一个 {@code StructureStart}）内的生物响应；</li>
     *   <li>{@link #SUPPRESS_ALL_IN_STRUCTURE_INDOORS}（口径 B，一键切换开关）：射击者在结构构件内且处于室内时，
     *       大半径吸引、驱散与远距中立点名全部跳过（同结构内也不聚怪），仅保留贴脸 2 格激怒与幽匿震动。</li>
     * </ul>
     */
    public enum StructureIndoorPolicy {
        ISOLATE_SAME_STRUCTURE,
        SUPPRESS_ALL_IN_STRUCTURE_INDOORS
    }

    /** 当前生效的结构内室内隔离口径（默认口径 A；切为口径 B 只需改这一行常量）。 */
    public static final StructureIndoorPolicy DEFAULT_STRUCTURE_INDOOR_POLICY =
            StructureIndoorPolicy.ISOLATE_SAME_STRUCTURE;

    /** 单只生物的枪声分类（判定顺序：IGNORED → NEUTRAL → HOSTILE → PASSIVE）。 */
    public enum MobKind {
        /** 不是枪声的目标：死亡/NoAI/Boss/非 PathfinderMob/受保护对象。 */
        IGNORED,
        /** 中立生物：常规枪声完全无视；仅 >128 且无消音的响度触发最近 1 只变敌对。 */
        NEUTRAL,
        /** 敌对生物：在生效半径内被吸引（近距锁敌 / 远距调查）。 */
        HOSTILE,
        /** 被动生物：在生效半径内被驱散（远离声源逃跑）。 */
        PASSIVE
    }

    /** 单只敌对怪在本次枪声里应执行的动作。 */
    public enum Action {
        /** 不在半径内 / 跨坐标系 / 已被更近玩家锁住 / 已在追射击者：不动。 */
        SKIP,
        /** 外圈：无目标，寻路去声源调查。 */
        INVESTIGATE,
        /** 内圈且有视线：直接锁定射击者为目标。 */
        AGGRO
    }

    /**
     * 生物三分类（纯布尔输入，调用方只负责把 instanceof 结果传进来）。
     *
     * <p><b>中立优先于敌对</b>：{@code neutralMob == true} 时即使 {@code enemy == true}
     * （末影人 {@code EnderMan}、僵尸猪灵 {@code ZombifiedPiglin} 同时是
     * {@code Monster/Enemy + NeutralMob}）也归 {@link MobKind#NEUTRAL}，绝不当敌对吸引。</p>
     *
     * @param neutralMob              {@code mob instanceof NeutralMob}
     * @param enemy                   {@code mob instanceof Enemy}
     * @param pathfinderMob           {@code mob instanceof PathfinderMob}
     * @param alive                   活着（{@code isAlive()}）
     * @param noAi                    {@code isNoAi()}
     * @param boss                    Boss（{@code neoforge:bosses} 标签 / 凋灵 / 监守者）
     * @param baby                    幼年：敌对不吸引；中立由 {@link #canAngerNeutral} 另行排除；被动照样逃
     * @param tame                    已驯服宠物（{@code TamableAnimal#isTame}）
     * @param playerCreatedIronGolem  玩家建造的铁傀儡（{@code IronGolem#isPlayerCreated}）
     * @param villager                村民/流浪商人（{@code AbstractVillager}）
     */
    public static MobKind classify(boolean neutralMob, boolean enemy, boolean pathfinderMob,
                                   boolean alive, boolean noAi, boolean boss, boolean baby,
                                   boolean tame, boolean playerCreatedIronGolem, boolean villager) {
        if (!alive || noAi || boss) {
            return MobKind.IGNORED;
        }
        if (neutralMob) {
            return MobKind.NEUTRAL;
        }
        if (enemy) {
            return baby ? MobKind.IGNORED : MobKind.HOSTILE;
        }
        if (!pathfinderMob) {
            return MobKind.IGNORED;
        }
        if (tame || playerCreatedIronGolem || villager) {
            return MobKind.IGNORED;
        }
        return MobKind.PASSIVE;
    }

    /**
     * 这只中立生物是否够格成为「最近 1 只被激怒的中立生物」：
     * 活着、非 NoAI、非幼年、当前未敌对（{@code getTarget() == null} 且 {@code !isAngryAt(shooter)}）、
     * 非已驯服宠物、非玩家建造的铁傀儡、且未处于无法再攻击态（如已蜇人蜜蜂）。创造/旁观者玩家在入口处已整体跳过。
     */
    public static boolean canAngerNeutral(boolean alive, boolean noAi, boolean baby, boolean alreadyHostile,
                                          boolean tame, boolean playerCreatedIronGolem) {
        return canAngerNeutral(alive, noAi, baby, alreadyHostile, tame, playerCreatedIronGolem, false);
    }

    /** {@link #canAngerNeutral(boolean, boolean, boolean, boolean, boolean, boolean)} 带无法再攻击态（如已蜇人蜜蜂）守卫。 */
    public static boolean canAngerNeutral(boolean alive, boolean noAi, boolean baby, boolean alreadyHostile,
                                          boolean tame, boolean playerCreatedIronGolem, boolean cannotAttackNow) {
        return alive && !noAi && !baby && !alreadyHostile && !tame && !playerCreatedIronGolem && !cannotAttackNow;
    }

    /** 距离是否落在中立激怒搜索半径（128 格，闭区间）内。 */
    public static boolean withinNeutralSearchRadius(double distance) {
        return distance >= 0.0D && distance <= NEUTRAL_AGGRO_SEARCH_RADIUS;
    }

    /** 距离是否落在「任意 TaCZ 枪械激发必激怒中立生物」的近距半径（2 格，闭区间）内。 */
    public static boolean withinCloseRangeNeutralAggro(double distance) {
        return distance >= 0.0D && distance <= CLOSE_RANGE_NEUTRAL_AGGRO_RADIUS;
    }

    /** 平方距离是否落在近距中立激怒半径内（{@code 0 <= distSq <= 4.0}，闭区间，避免开方舍入）。 */
    public static boolean withinCloseRangeNeutralAggroSq(double distanceSq) {
        double maxSq = CLOSE_RANGE_NEUTRAL_AGGRO_RADIUS * CLOSE_RANGE_NEUTRAL_AGGRO_RADIUS;
        return distanceSq >= 0.0D && distanceSq <= maxSq;
    }

    /** 近距中立激怒粗筛 AABB 半边长：严格大于 {@code radius}，确保 {@code (0, ±2.0, 0)} 等边界实体被收入。 */
    public static double closeRangeBroadPhaseHalfExtent(double radius) {
        if (Double.isNaN(radius) || radius < 0.0D) {
            return 0.0D;
        }
        return radius + CLOSE_RANGE_BROAD_PHASE_PADDING;
    }

    /**
     * 半径 2 格内任意 TaCZ 枪械激发的中立生物激怒资格（与 128 格大口径单目标规则独立）：
     * <ul>
     *   <li>覆盖所有 {@code NeutralMob}（僵尸猪灵、末影人、狼、蜜蜂、北极熊、铁傀儡及三方实现）
     *       以及原版不实现 {@code NeutralMob} 但会反击的中立生物（熊猫、羊驼/行商羊驼、海豚、蜘蛛/洞穴蜘蛛、猪灵）；</li>
     *   <li>保留有反击能力的幼体（如幼年僵尸猪灵、野生幼狼/幼蜂/幼年熊猫/野生幼年羊驼），
     *       仅排除原版无反击 AI 的幼体（幼年北极熊、幼年猪灵）；</li>
     *   <li>保护已驯服宠物/已驯服羊驼、玩家建造的铁傀儡、已蜇人无法再攻击的蜜蜂、Boss、NoAI 与已死亡生物；</li>
     *   <li>不因「已敌对」跳过，确保每次近距激发都能建立或刷新敌对目标。</li>
     * </ul>
     */
    public static boolean canAngerCloseRangeNeutral(boolean closeRangeNeutral, boolean alive, boolean noAi,
                                                    boolean boss, boolean combatIncapableBaby, boolean tame,
                                                    boolean playerCreatedIronGolem, boolean cannotAttackNow) {
        return closeRangeNeutral && alive && !noAi && !boss && !combatIncapableBaby
                && !tame && !playerCreatedIronGolem && !cannotAttackNow;
    }

    /** 被动生物是否在本次枪声的驱散范围内（距离 ≤ 生效半径；NaN/负值不算）。 */
    public static boolean shouldScatter(double distance, double effectiveRadius) {
        return distance >= 0.0D && distance <= effectiveRadius;
    }

    /** 内圈锁定半径：{@code min(max(radius, 0) × 0.40, 24)}。 */
    public static double innerAggroRadius(double attractRadius) {
        if (Double.isNaN(attractRadius) || attractRadius <= 0.0D) {
            return 0.0D;
        }
        return Math.min(attractRadius * INNER_AGGRO_RATIO, INNER_AGGRO_MAX_RADIUS);
    }

    /** 同一射击者的扫描冷却是否已到（从未扫描过 / 距上次扫描 ≥ {@link #SHOOTER_COOLDOWN_TICKS}）。 */
    public static boolean isScanReady(long nowTick, long lastScanTick, boolean hasScanned) {
        return !hasScanned || nowTick - lastScanTick >= SHOOTER_COOLDOWN_TICKS;
    }

    /** 全服本 tick 的扫描预算门控（已用次数 &lt; {@link #MAX_SCANS_PER_TICK}）。 */
    public static boolean hasScanBudget(int scansThisTick) {
        return scansThisTick < MAX_SCANS_PER_TICK;
    }

    /** 同一射击者的 {@code GameEvent.EXPLODE} 振动是否已过冷却（从未派发 / 间隔 ≥ 20 tick）。 */
    public static boolean isGameEventReady(long nowTick, long lastGameEventTick, boolean hasFired) {
        return !hasFired || nowTick - lastGameEventTick >= GAME_EVENT_COOLDOWN_TICKS;
    }

    /**
     * 目标抢占资格：不抢「已经锁定了离它更近的存活玩家」的怪。
     *
     * <ul>
     *   <li>没有存活目标，或目标就是射击者自己 → 允许（后者由调用方按「已在追」跳过）；</li>
     *   <li>目标不是玩家（例如在打别的怪/铁傀儡）→ 允许；</li>
     *   <li>目标是玩家：只有当它离这只怪<b>不近于</b>射击者（{@code targetDistance >= shooterDistance}）
     *       才允许改锁射击者；更近的玩家正在被追时不许抢。</li>
     * </ul>
     */
    public static boolean mayOverrideTarget(boolean hasLivingTarget, boolean targetIsShooter,
            boolean targetIsPlayer, double targetDistance, double shooterDistance) {
        if (!hasLivingTarget || targetIsShooter) {
            return true;
        }
        if (!targetIsPlayer) {
            return true;
        }
        return targetDistance >= shooterDistance;
    }

    /**
     * 敌对怪物的最终动作判定（纯函数，调用方只负责把距离/视线/目标状态算好传进来）。
     *
     * @param distance        怪到「声源在怪自身坐标系里的位置」的距离（world 系怪对 world 投影点，
     *                        同子层级怪对 shooter.position()）——绝不跨坐标系量距离。
     * @param attractRadius   本发生效半径（{@link TaczAmmoLoudnessRules#effectiveRadius}）。
     * @param canAggro        是否允许直接锁定射击者：要求怪与射击者在同一坐标系（能可靠判视线、
     *                        {@code setTarget} 后寻路追得上）且该怪的 {@code setTarget} 有效
     *                        （猪灵/疣猪兽/僵尸疣猪兽/旋风人这类 brain 驱动怪只能调查）。
     *                        跨坐标系时不做 LOS/aggro，但怪仍可「去声源处调查」。
     * @param lineOfSight     怪能否看见射击者（跨坐标系时必须传 false）。
     */
    public static Action decideAction(double distance, double attractRadius, boolean canAggro,
            boolean lineOfSight, boolean hasLivingTarget, boolean targetIsShooter,
            boolean targetIsPlayer, double targetDistance) {
        if (!(distance >= 0.0D && distance <= attractRadius)) {
            return Action.SKIP;
        }
        if (targetIsShooter) {
            return Action.SKIP;
        }
        if (!mayOverrideTarget(hasLivingTarget, targetIsShooter, targetIsPlayer, targetDistance, distance)) {
            return Action.SKIP;
        }
        if (canAggro && distance <= innerAggroRadius(attractRadius) && lineOfSight) {
            return Action.AGGRO;
        }
        // 外圈（或不能 aggro 的怪）只引导「闲着的」怪去调查：已经在打别的目标的不被打断。
        if (hasLivingTarget) {
            return Action.SKIP;
        }
        return Action.INVESTIGATE;
    }

    /** 单类候选怪的处理数量上限：{@code min(candidates, MAX_MOBS_PER_SCAN)}，负数按 0。 */
    public static int capMobCount(int candidates) {
        return Math.max(0, Math.min(candidates, MAX_MOBS_PER_SCAN));
    }

    /**
     * 批次 0102b · Q2：在当前隔离口径下，射击者本次开枪是否应直接跳过大半径实体扫描与远距中立点名
     * （仅口径 B 在「结构构件内 且 室内」时返回 {@code true}；贴脸 2 格激怒与幽匿震动始终不受影响）。
     */
    public static boolean shouldSkipLargeAreaScan(StructureIndoorPolicy policy,
                                                  boolean shooterInStructure, boolean shooterIndoors) {
        StructureIndoorPolicy effective = policy != null ? policy : DEFAULT_STRUCTURE_INDOOR_POLICY;
        return effective == StructureIndoorPolicy.SUPPRESS_ALL_IN_STRUCTURE_INDOORS
                && shooterInStructure && shooterIndoors;
    }

    /**
     * 批次 0102b · Q2 + Q3 + Q5：大半径敌对吸引、被动驱散与远距中立点名的结构隔离门控。
     *
     * <ul>
     *   <li>射击者在结构构件内且处于室内：
     *       口径 A 仅允许同一座结构内的生物（{@code mobInStructure && sharesStructure}）；
     *       口径 B 全部禁止（{@code false}）。</li>
     *   <li>射击者在结构外（无论露天还是野外山洞/自建房）：
     *       禁止拉动任何位于结构构件内的生物（{@code !mobInStructure}）；野外生物正常响应。</li>
     *   <li>射击者在结构构件内但处于开阔地（如要塞露天桥面、村庄街面、房顶）：
     *       按开阔地正常响应野外及同结构生物，但不跨墙拉动另一座不同结构的生物
     *       （{@code !mobInStructure || sharesStructure}）。</li>
     * </ul>
     */
    public static boolean allowsStructureReaction(StructureIndoorPolicy policy,
                                                  boolean shooterInStructure, boolean shooterIndoors,
                                                  boolean mobInStructure, boolean sharesStructure) {
        StructureIndoorPolicy effective = policy != null ? policy : DEFAULT_STRUCTURE_INDOOR_POLICY;
        if (shooterInStructure && shooterIndoors) {
            return effective == StructureIndoorPolicy.ISOLATE_SAME_STRUCTURE
                    && mobInStructure && sharesStructure;
        }
        if (!shooterInStructure) {
            return !mobInStructure;
        }
        return !mobInStructure || sharesStructure;
    }

    /**
     * 计算室内屋顶扫描的闭区间上界 Y：
     * 从 {@code startY} 向上至多扫 {@link #ROOF_SCAN_HEIGHT} 格（不超过世界建筑顶），
     * 在有顶棚维度（{@code hasCeiling == true}，如下界）且 {@code startY < logicalHeight} 时，
     * 额外夹紧至 {@code logicalHeight - CEILING_BEDROCK_MARGIN - 1}（下界为 122），避免天然基岩天花板被误判成建筑屋顶；
     * 若玩家已站在顶棚上方（{@code startY >= logicalHeight}），不再向下夹紧，正常判断其上是否有自建屋顶。
     */
    public static int roofScanMaxY(int startY, int worldMaxYExclusive, boolean hasCeiling, int logicalHeight) {
        int maxY = Math.min(worldMaxYExclusive - 1, startY + ROOF_SCAN_HEIGHT - 1);
        if (hasCeiling && startY < logicalHeight) {
            maxY = Math.min(maxY, logicalHeight - CEILING_BEDROCK_MARGIN - 1);
        }
        return maxY;
    }

    /**
     * 单个方块是否算作「室内屋顶」遮挡：
     * 排除空气、树叶/菌疣树冠、以及 Sable 投影世界列中 {@code SableVoidFit} 留下的 {@code structure_void}；
     * 要求具有完整顶面或完整底面支撑（覆盖实心块、玻璃、上下半砖、正倒楼梯、水平闭合活板门，
     * 同时排除水/岩浆、栅栏、铁栏杆、玻璃板、锁链、火把、旗帜、藤蔓等非屋顶装饰块）。
     */
    public static boolean isRoofCandidate(boolean air, boolean structureVoid, boolean ignoreStructureVoid,
                                          boolean foliage, boolean sturdyDown, boolean sturdyUp) {
        if (air || foliage) {
            return false;
        }
        if (structureVoid && ignoreStructureVoid) {
            return false;
        }
        return sturdyDown || sturdyUp;
    }

    private TaczGunshotAttractRules() {
    }
}