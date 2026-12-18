package dimblend.experience.compat.starlight.alloyfurnace;

/**
 * 合金炉自动模式的状态机（纯 Java，不引用 Minecraft 类）。
 *
 * <p>自动模式只是单向开启的开关；开启后由这里接管 ES 原版 {@code tick} 的三个 {@code canBurn()} 门，
 * 实现：</p>
 * <ul>
 *   <li><b>冷却保护</b>：没有冷却物（槽 10 有冷却物或 {@code coolingTicks>0}）时禁止点火，且不恢复暂停的燃料；</li>
 *   <li><b>过热 / 废料保护</b>：ES 每 tick 都会求值完工门（ordinal 2 的 {@code canBurn()}），所以这里只在
 *       {@code burnTicks == totalBurnTicks}（真正完工的那一 tick）且本 tick 过热增长或有废料时，才在完工体执行前
 *       停机并暂停燃料（返回 true 让这一炉照常产出）；未完工时只记 {@code stopPending}，绝不中途打断。
 *       {@code onTickReturn} 里：仍有冶炼进度（{@code burnTicks>0}）时只记 {@code stopPending}，空闲时才立即停机；
 *       已登记 {@code stopPending} 的冶炼在进度回落/清零后（{@code burnTicks<=0}）也会停机；</li>
 *   <li><b>停机冷却</b>：{@code stopped} 期间进度门与点火门返回 false，ES 原版自动过热衰减并消耗冷却物；
 *       {@code overheatTicks==0 && !hasWaste} 时解除 {@code stopped}；</li>
 *   <li><b>恢复</b>：未停机且存在暂停燃料、有冷却物、配方可冶炼（{@code canBurn()}）时，把暂停的 {@code litTicks}
 *       原样还回去继续烧。</li>
 * </ul>
 */
public final class AlloyFurnaceAutoState {

    /** 状态机读取/驱动的合金炉字段视图（由 {@code AlloyFurnaceBlockEntityMixin} 实现）。 */
    public interface Furnace {
        int litTicks();

        void setLitTicks(int value);

        int totalLitTicks();

        void setTotalLitTicks(int value);

        int burnTicks();

        int totalBurnTicks();

        int overheatTicks();

        int coolingTicks();

        /** 对应 ES 私有方法 {@code canBurn()}：当前 3×3 有可冶炼配方且产物槽能放下。 */
        boolean recipeReady();

        /** 槽 10 有冷却物，或原版冷却计时仍在进行。 */
        boolean hasCoolant();

        /** 废料槽 12/13 至少有一格非空。 */
        boolean hasWaste();
    }

    private boolean autoMode;
    private boolean stopPending;
    private boolean stopped;
    private int pausedLitTicks;
    private int pausedTotalLitTicks;
    private int tickOldOverheat;
    private int rrStart;

    public boolean isAutoMode() {
        return autoMode;
    }

    /** 单向开启：第一次调用返回 true，之后恒返回 false。 */
    public boolean tryEnableAutoMode() {
        if (autoMode) {
            return false;
        }
        autoMode = true;
        return true;
    }

    public boolean isStopPending() {
        return stopPending;
    }

    public boolean isStopped() {
        return stopped;
    }

    public int pausedLitTicks() {
        return pausedLitTicks;
    }

    public int pausedTotalLitTicks() {
        return pausedTotalLitTicks;
    }

    public int rrStart() {
        return rrStart;
    }

    public void setRrStart(int value) {
        this.rrStart = AlloyFurnaceAutoRules.normalizeRrStart(value);
    }

    public void load(boolean autoMode, boolean stopPending, boolean stopped, int pausedLitTicks,
            int pausedTotalLitTicks, int rrStart) {
        this.autoMode = autoMode;
        this.stopPending = stopPending;
        this.stopped = stopped;
        this.pausedLitTicks = Math.max(0, pausedLitTicks);
        this.pausedTotalLitTicks = Math.max(this.pausedLitTicks, pausedTotalLitTicks);
        this.rrStart = AlloyFurnaceAutoRules.normalizeRrStart(rrStart);
    }

    /** tick HEAD：记录过热初值、解除停机、恢复暂停燃料。 */
    public void onTickHead(Furnace furnace) {
        tickOldOverheat = furnace.overheatTicks();
        if (!autoMode) {
            return;
        }
        if (stopped) {
            stopPending = false;
            if (furnace.overheatTicks() <= 0 && !furnace.hasWaste()) {
                stopped = false;
            } else {
                return;
            }
        }
        if (pausedLitTicks > 0 && furnace.litTicks() <= 0 && furnace.hasCoolant() && furnace.recipeReady()) {
            furnace.setLitTicks(pausedLitTicks);
            furnace.setTotalLitTicks(Math.max(pausedTotalLitTicks, pausedLitTicks));
            pausedLitTicks = 0;
            pausedTotalLitTicks = 0;
        }
    }

    /** 点火门（tick 中第 1 处 canBurn）过滤：自动模式下无冷却或已停机时禁止点火。 */
    public boolean filterIgnition(Furnace furnace, boolean original) {
        if (!autoMode) {
            return original;
        }
        if (stopped) {
            return false;
        }
        if (!furnace.hasCoolant()) {
            return false;
        }
        return original;
    }

    /** 进度门（tick 中第 2 处 canBurn）过滤：停机期间停止推进进度（原版会回落）。 */
    public boolean filterProgress(Furnace furnace, boolean original) {
        if (!autoMode) {
            return original;
        }
        if (stopped) {
            return false;
        }
        return original;
    }

    /**
     * 完工门（tick 中第 3 处 canBurn，ES 每 tick 都会先求值）过滤：
     * 仅在真正完工（{@code burnTicks == totalBurnTicks}）且存在停机条件（{@code stopPending} / 废料 / 本 tick
     * 过热增长）时，在完工体执行前先暂停燃料并置 {@code stopped}，但仍返回 true 让这一炉照常产出/耗料/清进度。
     * 未完工时绝不打断：只把停机条件记进 {@code stopPending}，等这一炉做完再停。{@code totalBurnTicks<=0}
     * 时直接返回 false，避免 BS 把「零进度」误判成完工而免费产出。
     */
    public boolean filterCompletion(Furnace furnace, boolean original) {
        if (!autoMode) {
            return original;
        }
        if (stopped || !original || furnace.totalBurnTicks() <= 0) {
            return false;
        }
        boolean completing = furnace.burnTicks() == furnace.totalBurnTicks();
        boolean overheatRose = furnace.overheatTicks() > tickOldOverheat;
        if (completing) {
            if (stopPending || furnace.hasWaste() || overheatRose) {
                enterStopped(furnace);
            }
            return true;
        }
        if (stopPending || furnace.hasWaste() || overheatRose) {
            stopPending = true;
        }
        return true;
    }

    /** tick RETURN：检测过热增长或废料并决定立即停机还是等当前一炉做完（绝不中途打断）。 */
    public void onTickReturn(Furnace furnace) {
        if (!autoMode) {
            return;
        }
        if (stopped) {
            stopPending = false;
            return;
        }
        boolean overheatRose = furnace.overheatTicks() > tickOldOverheat;
        if (overheatRose || furnace.hasWaste()) {
            if (furnace.burnTicks() > 0) {
                stopPending = true;
            } else {
                enterStopped(furnace);
            }
            return;
        }
        if (stopPending && furnace.burnTicks() <= 0) {
            enterStopped(furnace);
        }
    }

    /** 进入停机：暂停剩余燃料（把 litTicks/totalLitTicks 挪进暂停槽并清零原版字段）。 */
    public void enterStopped(Furnace furnace) {
        stopped = true;
        stopPending = false;
        if (furnace.litTicks() > 0) {
            pausedLitTicks = furnace.litTicks();
            pausedTotalLitTicks = Math.max(furnace.totalLitTicks(), pausedLitTicks);
        }
        furnace.setLitTicks(0);
        furnace.setTotalLitTicks(0);
    }
}