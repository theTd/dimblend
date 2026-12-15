package dimblend.experience.compat.firefighting;

/**
 * Create: Fire Fighting Add 水泵（{@code createfirefightingadd:water_intake}）在虚空区里的
 * 超频口径。纯函数，便于单测；所有服务端/客户端判定都从这里取数，不散落在 mixin 里。
 *
 * <h2>为什么虚空区要单独一档</h2>
 * <p>虚空区（{@code dimblend:rotating} 的虚空带、以及原版 {@code voidscape:void}）本来就没有
 * 无限水源，原版机器"必须靠红石、必须踩转速、必须附近有无限水"这三道门全都无解，
 * 摆在这里等于废铁。这一档把它改成"场地即资源"：不看红石、不看转速、不扫水源，
 * 直接按固定速率产脏水，并且<b>不向动力网络收应力</b>——否则一台 256 rpm 的输出设备会拖垮整车电网。</p>
 *
 * <h2>与 YAT 脏水口径的关系</h2>
 * <p>产出的水仍走 {@code WaterIntakePurityMixin} 在 {@code fillInternalTank} 里盖的
 * {@code Purity} 章（{@code WaterSourcePurityRules.INFINITE_SOURCE_PURITY}），
 * 这里只改"产多少、什么时候产"，不改水质。</p>
 *
 * <h2>嗡鸣的口径为什么抄光剑那一套</h2>
 * <p>{@code SaberHumRules} / {@code SaberHumClient} 是仓内已经踩平过坑的一版：
 * 起播 0 音量 + {@code canStartSilent()}、16 格起播 / 19 格停播的滞回、
 * {@code play} 之后立刻 {@code isActive} 核对、以及"引擎重载 / 静音 / 换关卡"三处整批作废。
 * 抽水机的嗡鸣是同一类对象（定点循环声、跟着列车动、随时可能被拆），所以口径整套照搬，
 * 只把"两条滑条"换成 {@code MASTER} 与 {@code BLOCKS}（声源是方块声，不是玩家声）。</p>
 */
public final class WaterIntakeVoidRules {

    /** 虚空超频时对内向动力网络报告的转速（rpm）。只为让压力分流拿到一个非零量级。 */
    public static final float VOID_OVERDRIVE_RPM = 256.0F;

    /** 虚空超频时每 tick 的目标产水量（mB/t）：128 mB/t = 2560 mB/s ≈ 2.56 桶/秒。 */
    public static final int VOID_PUMP_RATE = 128;

    /**
     * 原版 {@code ReversePortalParticle#tick()} 每 tick 位移 {@code vel * (age / lifetime)}；
     * 满寿命 {@code L} 的总位移系数为 {@code sum_{k=1}^{L} k/L = (L + 1) / 2}
     * （{@code L = 60 → 30.5}，{@code L = 61 → 31.0}）。把 {@code (end - start)} 除以
     * {@code 30.75}，粒子整条轨迹从外侧严格单调吸进方块内部，末端偏差约 0.8% 行程（≤ 0.02 格）。
     */
    public static final double REVERSE_PORTAL_TRAVEL_DIVISOR = 30.75D;

    /** 原版 {@code ReversePortalParticle} 的寿命候选（{@code random.nextInt(2) + 60}）。 */
    public static final int REVERSE_PORTAL_LIFETIME_MIN = 60;
    public static final int REVERSE_PORTAL_LIFETIME_MAX = 61;

    /** 目标落点（粒子终点）沿侧面朝方块内部收进的深度范围（格）。 */
    public static final double PORTAL_TARGET_INSET_MIN = 0.10D;
    public static final double PORTAL_TARGET_INSET_MAX = 0.25D;

    /**
     * 终点沿切向 / 竖直方向的抖动幅度（格），保证终点落在方块内部（距中心 &lt; 0.5）。
     * 上限取 0.10 而非 0.15：起点与终点抖动反向时，切向/竖直交叉项最多
     * {@code 2 * 0.10 * (0.20 + 0.22)}，仍小于侧面内收项的最小值
     * {@code 0.10 * (0.85 - 0.10) = 0.075}，从而保证整条轨迹径向距离每 tick 严格递减；
     * 若取 0.15，最后几步会出现约 0.002 格的径向回弹。
     */
    public static final double PORTAL_LATERAL_END_JITTER = 0.10D;
    public static final double PORTAL_VERTICAL_END_JITTER = 0.10D;

    /** 起点（可见生成位置）沿侧面朝外偏离的距离范围（格）。 */
    public static final double PORTAL_OUTWARD_DISTANCE_MIN = 0.85D;
    public static final double PORTAL_OUTWARD_DISTANCE_MAX = 1.25D;

    /** 起点沿切向 / 竖直方向的抖动幅度（格），让四面粒子不是四条死板的直线。 */
    public static final double PORTAL_LATERAL_START_JITTER = 0.20D;
    public static final double PORTAL_VERTICAL_START_JITTER = 0.22D;

    /** 一个原版 ReversePortal 粒子的构造参数：{@code addParticle} 的起点与速度分量。 */
    public record PortalParticleSample(double xStart, double yStart, double zStart,
            double xd, double yd, double zd) { }

    /** 纯数学三维点，避免规则层依赖 Minecraft 向量类。 */
    public record PortalPoint(double x, double y, double z) { }

    /**
     * 方块局部坐标系里的粒子轨迹（相对方块中心的偏移）：
     * {@code +X = EAST}、{@code +Y = UP}、{@code +Z = SOUTH}。
     * 移动/旋转的 Sable 子层级每一帧都把这两个端点按当前位姿重新投影，
     * 粒子就跟着车体走，而不是只在生成瞬间投影一次后留在原地。
     */
    public record PortalLocalTrajectory(PortalPoint startLocal, PortalPoint endLocal) { }

    /**
     * 在方块局部轴（side / tangent / up 均为单位向量）上构造吸入粒子的起止偏移。
     */
    public static PortalLocalTrajectory computeLocalPortalTrajectory(PortalPoint sideAxis,
            PortalPoint tangentAxis, PortalPoint upAxis, double targetInset, double lateralEnd,
            double verticalEnd, double outwardDistance, double lateralStart, double verticalStart) {
        PortalPoint start = new PortalPoint(
                sideAxis.x() * outwardDistance + tangentAxis.x() * lateralStart + upAxis.x() * verticalStart,
                sideAxis.y() * outwardDistance + tangentAxis.y() * lateralStart + upAxis.y() * verticalStart,
                sideAxis.z() * outwardDistance + tangentAxis.z() * lateralStart + upAxis.z() * verticalStart);
        PortalPoint end = new PortalPoint(
                sideAxis.x() * targetInset + tangentAxis.x() * lateralEnd + upAxis.x() * verticalEnd,
                sideAxis.y() * targetInset + tangentAxis.y() * lateralEnd + upAxis.y() * verticalEnd,
                sideAxis.z() * targetInset + tangentAxis.z() * lateralEnd + upAxis.z() * verticalEnd);
        return new PortalLocalTrajectory(start, end);
    }

    /**
     * 按原版 {@code ReversePortalParticle} 的二次进度
     * {@code step * (step + 1) / (lifetime * (lifetime + 1))} 在局部起止点间插值。
     * 进度从 {@code step = 0} 的 0 严格单调走到 {@code step = lifetime} 的 1。
     */
    public static PortalPoint evaluateLocalPortalOffset(PortalPoint startLocal, PortalPoint endLocal,
            int step, int lifetime) {
        if (step <= 0) {
            return startLocal;
        }
        double progress = lifetime <= 0
                ? 1.0D
                : Math.min(1.0D, (double) step * (step + 1) / ((double) lifetime * (lifetime + 1)));
        return new PortalPoint(
                startLocal.x() + (endLocal.x() - startLocal.x()) * progress,
                startLocal.y() + (endLocal.y() - startLocal.y()) * progress,
                startLocal.z() + (endLocal.z() - startLocal.z()) * progress);
    }

    /**
     * 把方块局部偏移投影到某一 tick 的世界位姿：
     * {@code center + xAxis * local.x + yAxis * local.y + zAxis * local.z}。
     * {@code xAxis/yAxis/zAxis} 分别是当前位姿下 EAST/UP/SOUTH 的世界方向（正交基）。
     */
    public static PortalPoint projectLocalOffset(PortalPoint center, PortalPoint xAxis, PortalPoint yAxis,
            PortalPoint zAxis, PortalPoint localOffset) {
        return new PortalPoint(
                center.x() + xAxis.x() * localOffset.x() + yAxis.x() * localOffset.y()
                        + zAxis.x() * localOffset.z(),
                center.y() + xAxis.y() * localOffset.x() + yAxis.y() * localOffset.y()
                        + zAxis.y() * localOffset.z(),
                center.z() + xAxis.z() * localOffset.x() + yAxis.z() * localOffset.y()
                        + zAxis.z() * localOffset.z());
    }

    /**
     * 构造一颗"从侧面外严格单调吸进方块"的 ReversePortal 粒子。
     *
     * <p>{@code targetInset / lateralEnd / verticalEnd} 决定方块内侧的终点；
     * {@code outwardDistance / lateralStart / verticalStart} 决定侧面外的可见起点。
     * 返回的速度是 {@code (end - start) / REVERSE_PORTAL_TRAVEL_DIVISOR}：原版
     * {@code ReversePortalParticle#tick()} 按 {@code vel * (age / lifetime)} 累加，
     * 满寿命总位移系数恰为 30.5 / 31.0，轨迹没有 Portal 的 {@code 1 → 1.125} 外冲，
     * 也没有 {@code +(1 - f)} 的竖直抬升，因此每 tick 径向距离与沿侧面深度都严格递减。</p>
     */
    public static PortalParticleSample computeInwardPortalParticle(PortalPoint center, PortalPoint sideAxis,
            PortalPoint tangentAxis, PortalPoint upAxis, double targetInset, double lateralEnd,
            double verticalEnd, double outwardDistance, double lateralStart, double verticalStart) {
        double xStart = center.x() + sideAxis.x() * outwardDistance
                + tangentAxis.x() * lateralStart + upAxis.x() * verticalStart;
        double yStart = center.y() + sideAxis.y() * outwardDistance
                + tangentAxis.y() * lateralStart + upAxis.y() * verticalStart;
        double zStart = center.z() + sideAxis.z() * outwardDistance
                + tangentAxis.z() * lateralStart + upAxis.z() * verticalStart;
        double xEnd = center.x() + sideAxis.x() * targetInset
                + tangentAxis.x() * lateralEnd + upAxis.x() * verticalEnd;
        double yEnd = center.y() + sideAxis.y() * targetInset
                + tangentAxis.y() * lateralEnd + upAxis.y() * verticalEnd;
        double zEnd = center.z() + sideAxis.z() * targetInset
                + tangentAxis.z() * lateralEnd + upAxis.z() * verticalEnd;
        return new PortalParticleSample(xStart, yStart, zStart,
                (xEnd - xStart) / REVERSE_PORTAL_TRAVEL_DIVISOR,
                (yEnd - yStart) / REVERSE_PORTAL_TRAVEL_DIVISOR,
                (zEnd - zStart) / REVERSE_PORTAL_TRAVEL_DIVISOR);
    }

    /**
     * 镜像原版 {@code ReversePortalParticle#tick()} 的累积位移：
     * {@code step == 0}（生成瞬间）停在起点；第 {@code 1..lifetime} 次 tick 后
     * {@code pos = start + vel * sum_{k=1..step} (k / lifetime)}
     * = {@code start + vel * step * (step + 1) / (2 * lifetime)}。
     */
    public static PortalPoint evaluatePortalPosition(PortalParticleSample sample, int step, int lifetime) {
        if (step <= 0) {
            return new PortalPoint(sample.xStart(), sample.yStart(), sample.zStart());
        }
        double total = step * (step + 1) / (2.0D * lifetime);
        return new PortalPoint(
                sample.xStart() + sample.xd() * total,
                sample.yStart() + sample.yd() * total,
                sample.zStart() + sample.zd() * total);
    }

    /**
     * 虚空区归属的重扫周期（tick）。区带边界是静态的，机器只会在列车/载具上移动，
     * 每 10 tick 重算一次已经够跟手，同时把 {@code ServerLevel#dimension()} 与
     * 区带查表的开销摊掉。
     */
    public static final int REGION_RECHECK_TICKS = 10;

    /** 客户端每 N tick 喷一次粒子（偶数拍，避免每帧都刷）。 */
    public static final int CLIENT_EFFECT_INTERVAL_TICKS = 2;

    /** 嗡鸣的起播半径（格）。{@code Distant sound} 走 LINEAR，16 格正好是声源的自然归零半径。 */
    public static final double HUM_START_RANGE = 16.0D;

    /** 嗡鸣的停播半径（格）：比起播半径多 3 格滞回，站在边界上来回走不会每秒开关一次。 */
    public static final double HUM_STOP_RANGE = 19.0D;

    /**
     * 嗡鸣单实例的目标音量（0..1）。距离衰减仍交给 OpenAL 的线性模型。
     *
     * <p><b>为什么是 0.26（R2 响度校准）。</b>{@code saber_hum.ogg} 的母带是 −18.0 LUFS，
     * 单把光剑在默认 30% 滑条下播 {@code 0.30 × 0.55 = 0.165}，约 −33.6 LUFS。
     * 原来的 0.55 换算约 −23.2 LUFS——比一把光剑<b>响 10.4 dB</b>：一台机器盖住半条走廊，
     * 贴着听是刺耳的。0.26 约 −29.7 LUFS，只比单把光剑高约 4 dB，清楚读作
     * "这台机器在震"，又不会把玩家的耳朵按在音箱上。</p>
     */
    public static final float HUM_BASE_VOLUME = 0.26F;

    /** 嗡鸣音高：比原始素材略低，听感更"沉"（光剑是 1.0，这里是压着的机器声）。 */
    public static final float HUM_PITCH = 0.85F;

    /** 每 tick 的音量步进（0.26 / 0.025 = 10.4，即约 10–11 tick 走满 0→0.26，听感是平滑渐入）。 */
    public static final float HUM_FADE_STEP = 0.025F;

    /** 低于这个音量就算静音，可以停表回收声道。 */
    public static final float HUM_SILENCE_THRESHOLD = 0.01F;

    /**
     * 起播被引擎拒绝后的退避 tick 数。
     *
     * <p>{@code SoundEngine#play} 在"未知音效 / 空音效 / master 增益为 0 / canPlaySound 为 false"
     * 时会静默不注册，缓存下来的就是一条永远不出声的死句柄。下一次尝试必须退避，
     * 否则每 tick 砸一次 OpenAL。</p>
     */
    public static final int HUM_RETRY_COOLDOWN_TICKS = 10;

    /**
     * 是否需要在本 tick 重扫虚空区归属。{@code tickCounter} 是 BE 自己的单调计数。
     */
    public static boolean needsRegionRefresh(int tickCounter) {
        return tickCounter % REGION_RECHECK_TICKS == 0;
    }

    /** 是否需要在本 tick 喷客户端粒子。 */
    public static boolean needsClientEffect(int tickCounter) {
        return tickCounter % CLIENT_EFFECT_INTERVAL_TICKS == 0;
    }

    /**
     * 输出面是否"喷到空气里"。
     *
     * <p>镜像 {@code WaterIntakeBlockEntity#tryOutputFluid} 的三条落点：
     * 炼药锅（{@code minecraft:cauldron} 或 {@code minecraft:water_cauldron}）→ 灌锅；
     * 流体 capability → 直推；{@code FluidTransportBehaviour} 能对着这个面流动 → 进管网。
     * 三条都不成立才是真的喷在外面。</p>
     *
     * <p><b>第四条是"出口前面真的空着"。</b>三条落点都不成立、但出口正对一堵石墙时，
     * 机组并不是"对着空气喷"——水会直接消失，粒子会穿墙飞，两边都假。所以还要
     * {@code openSpace}：出口格是空气，或者它的碰撞形状为空（草、火把、水这类不挡水的方块）。
     * 有碰撞体积的方块（石墙、玻璃、阶梯）一律不算开放空域。</p>
     *
     * @param hasFluidHandler   输出面存在 {@code Capabilities.FluidHandler.BLOCK}
     * @param hasPipeConnection 输出面是能朝本机方向输水的 Create 流体管道
     * @param isCauldron        输出面是（含水的）炼药锅
     * @param openSpace         输出面本身不挡水（空气或碰撞形状为空）
     */
    public static boolean spraysIntoOpenAir(boolean hasFluidHandler, boolean hasPipeConnection, boolean isCauldron,
            boolean openSpace) {
        return !hasFluidHandler && !hasPipeConnection && !isCauldron && openSpace;
    }

    /** 距离平方是否落在嗡鸣起播半径内（未跟踪时用它）。 */
    public static boolean withinHumRange(double distanceSquared) {
        return distanceSquared <= HUM_START_RANGE * HUM_START_RANGE;
    }

    /** 距离平方是否还在嗡鸣停播半径内（已跟踪时用它，3 格滞回）。 */
    public static boolean keepsHum(double distanceSquared) {
        return distanceSquared <= HUM_STOP_RANGE * HUM_STOP_RANGE;
    }

    /**
     * 这一 tick 是否应该"保持着已有的嗡鸣"，或"新起一条嗡鸣"。
     *
     * @param tracked    这个 BE 已经有一条未停表的实例
     * @param overdrive  服务端同步下来的虚空超频位
     * @param distanceSq 到本地玩家的距离平方
     */
    public static boolean shouldTrackHum(boolean tracked, boolean overdrive, double distanceSq) {
        if (!overdrive || Double.isNaN(distanceSq)) {
            return false;
        }
        return tracked ? keepsHum(distanceSq) : withinHumRange(distanceSq);
    }

    /**
     * 方块声这一路此刻是否真的能出声：{@code MASTER} 与 {@code BLOCKS} 两条滑条都 &gt; 0。
     *
     * <p>与 {@code SaberHumRules#isAudioOutputAudible} 同一条口径：{@code MASTER = 0} 时
     * {@code SoundEngine#play} 直接跳过注册（拿到死句柄），{@code BLOCKS = 0} 时通道已经注册过、
     * 下一次 {@code tickNonPaused} 会把通道停掉并从 {@code instanceToChannel} 摘掉——
     * 两种情况下我们缓存的实例都"看着在播、其实没通道"，所以静音时必须整批硬停并清缓存，
     * 音量一恢复下一 tick 就能重新起播。{@code NaN} 按不可听处理（{@code NaN > 0} 为 false）。</p>
     */
    public static boolean isAudioOutputAudible(float masterVolume, float blocksVolume) {
        return masterVolume > 0.0F && blocksVolume > 0.0F;
    }

    /** 音量向目标线性靠一步，不越过目标（淡入淡出共用）。 */
    public static float stepHumVolume(float current, float desired) {
        if (current < desired) {
            return Math.min(desired, current + HUM_FADE_STEP);
        }
        if (current > desired) {
            return Math.max(desired, current - HUM_FADE_STEP);
        }
        return current;
    }

    private WaterIntakeVoidRules() {
    }
}
