package dimblend.experience.tuning;

import java.util.Locale;

/** Wire identifiers and validation are shared by the panel and server. */
public enum TuningOption {
    SHAKE_INTERVAL("shake_interval", 1.0D, 0.2D, 32.0D, 1, "simurail", Section.MAIN),
    SHAKE_FORCE("shake_force", 100.0D, 1000.0D, 0, "simurail"),
    BRAKE_SIGNAL_CAP("brake_signal_cap", 1.0D, 1.0D, 15.0D, 0, "simurail", Section.MAIN),
    BOGIE_ROLL_TORQUE("bogie_roll_torque", 5000.0D, 0.0D, 10000000.0D, 0, "simurail", Section.MAIN),
    SOILING_MULTIPLIER("soiling_multiplier", 0.5D, 1.0D, 2, "dimblend_carwash"),
    COUPLER_REDSTONE("coupler_redstone", 0.0D, "simurail"),
    COUPLER_SURVIVAL("coupler_survival", 0.0D, "simurail"),
    LIMITED_WATER("limited_water", 1.0D, ""),
    SABLE_VOID_FIT("sable_void_fit", 1.0D, "sable"),
    SABLE_LAVA_MELT("sable_lava_melt", 1.0D, "sable"),
    // 倍率默认值与 LavaMeltMath.DEFAULT_SPEED_MULTIPLIER 的镜像由 TuningOptionTest 钉死
    SABLE_LAVA_MELT_SPEED("sable_lava_melt_speed", 4.0D, 0.5D, 64.0D, 1, "sable", Section.MAIN),
    // 默认值镜像 Config.SABLE_VOID_FIT_SCAN_BUDGET / SABLE_LAVA_MELT_SCAN_BUDGET（2），由 TuningOptionTest 钉死
    SABLE_VOID_FIT_SCAN_BUDGET("sable_void_fit_scan_budget", 2.0D, 1.0D, 64.0D, 0, "sable", Section.MAIN),
    SABLE_LAVA_MELT_SCAN_BUDGET("sable_lava_melt_scan_budget", 2.0D, 1.0D, 64.0D, 0, "sable", Section.MAIN),
    PORTABLE_ENGINE_LIMIT("portable_engine_limit", 1.0D, "simulated"),
    STEAM_OVERLOAD("steam_overload", 1.0D, "create"),
    DIESEL_OVERLOAD("diesel_overload", 1.0D, "createdieselgenerators"),
    MOTOR_OVERLOAD("motor_overload", 1.0D, "createaddition"),
    EXP_CLEAR_RATIO("exp_clear_ratio", 1.0D, 1.0D, 2, ""),
    // 默认值镜像 Config.ROTATING_MONSTER_DENSITY ×100（0.5→50%），由 TuningOptionTest 钉死；
    // 2026-10-26 起该百分比作用于旋转维度全部受控怪物生成来源（不止自然刷怪全局上限）
    ROTATING_MONSTER_CAP("rotating_monster_cap", 50.0D, 0.0D, 100.0D, 0, "", Section.MAIN),
    // 默认值镜像 Config.ITEM_DRAIN_GROWTH_COST_MB（20mb），由 TuningOptionTest 钉死
    ITEM_DRAIN_GROWTH_COST("item_drain_growth_cost", 20.0D, 0.0D, 1500.0D, 0, "create", Section.MAIN),
    SABLE_SUBSTEPS("sable_substeps", 2.0D, 1.0D, 10.0D, 0, "sable", Section.SABLE),
    SABLE_SOLVER_ITERATIONS("sable_solver_iterations", 18.0D, 1.0D, 64.0D, 0, "sable", Section.SABLE),
    SABLE_PGS_ITERATIONS("sable_pgs_iterations", 2.0D, 1.0D, 8.0D, 0, "sable", Section.SABLE),
    SABLE_STABILIZATION_ITERATIONS("sable_stabilization_iterations", 2.0D, 1.0D, 8.0D, 0, "sable", Section.SABLE),
    SABLE_PHYSICS_TICK_INTERVAL("sable_physics_tick_interval", 1.0D, 1.0D, 10.0D, 0, "sable", Section.SABLE),
    SABLE_SLEEP_SKIP("sable_sleep_skip", 1.0D, "sable", Section.SABLE),
    SABLE_CONTACT_FORCE_EVENTS("sable_contact_force_events", 1.0D, "sable", Section.SABLE),
    SABLE_BIOME_PROJECTION_FAST_PATH("sable_biome_projection_fast_path", 1.0D, "sable", Section.SABLE),
    SABLE_EMPTY_CONTAINER_FAST_PATH("sable_empty_container_fast_path", 1.0D, "sable", Section.SABLE),
    COPPER_SINK_INFINITE("copper_sink_infinite", 0.0D, "fluid"),
    SABLE_HEADLIGHT("sable_headlight", 1.0D, "sable", Section.SABLE),
    SABLE_HEADLIGHT_RANGE("sable_headlight_range", 24.0D, 4.0D, 64.0D, 1, "sable", Section.SABLE, 0.5D),
    SABLE_HEADLIGHT_ANGLE("sable_headlight_angle", 50.0D, 10.0D, 120.0D, 0, "sable", Section.SABLE),
    SABLE_HEADLIGHT_INTENSITY("sable_headlight_intensity", 1.0D, 0.0D, 3.0D, 2, "sable", Section.SABLE, 0.05D),
    SABLE_HEADLIGHT_FOG("sable_headlight_fog", 1.0D, "sable", Section.SABLE),
    SABLE_HEADLIGHT_FOG_DENSITY("sable_headlight_fog_density", 0.35D, 0.0D, 2.0D, 2, "sable", Section.SABLE),
    SABLE_HEADLIGHT_FOG_SAMPLES("sable_headlight_fog_samples", 8.0D, 4.0D, 24.0D, 0, "sable", Section.SABLE),
    SABLE_HEADLIGHT_OCCLUSION("sable_headlight_occlusion", 1.0D, "sable", Section.SABLE),
    SABLE_HEADLIGHT_LAVA_HIGHLIGHT("sable_headlight_lava_highlight", 1.0D, "sable", Section.SABLE),
    // 默认值镜像 Config.OBSERVER_BLAZE_RADIUS（32），由 ObserverBlazeRadiusTest 钉死
    OBSERVER_BLAZE_RADIUS("observer_blaze_radius", 32.0D, 16.0D, 64.0D, 0, "sable", Section.SABLE),
    // 默认值镜像 Config.STATION_CARRIAGE_LIMIT（6），由 TuningOptionTest 钉死；宽度 3-11、精度 1
    STATION_CARRIAGE_LIMIT("station_carriage_limit", 6.0D, 3.0D, 11.0D, 0, ""),
    // 末影龙追逐（requirements.md §3.1）：十项一一镜像 dimblend-dragonchase 的
    // api.DragonChaseTuning.Option，读写都经 DragonChaseTuningBridge 转交给那个 mod 的 server
    // config（默认值/范围/步进与那边逐项相同，由 DragonChaseTuning 自己再校验一次）。
    // 步进一律走显式 step 构造器：多数步进不是 10 的负幂（0.5 / 0.2 / 16 / 4 / 8）。
    DRAGON_CHASE_SPEED_FLOOR_ENABLED("dragon_chase_speed_floor_enabled", 1.0D, "dimblend_dragonchase",
            Section.DRAGON_CHASE),
    DRAGON_CHASE_GENERATION_SPEED_STEP("dragon_chase_generation_speed_step", 1.0D, 0.0D, 8.0D, 1,
            "dimblend_dragonchase", Section.DRAGON_CHASE, 0.5D),
    DRAGON_CHASE_HEALTH_MULTIPLIER("dragon_chase_health_multiplier", 1.0D, 0.2D, 5.0D, 1,
            "dimblend_dragonchase", Section.DRAGON_CHASE, 0.2D),
    DRAGON_CHASE_LOSE_DISTANCE("dragon_chase_lose_distance", 512.0D, 256.0D, 1024.0D, 0,
            "dimblend_dragonchase", Section.DRAGON_CHASE, 16.0D),
    DRAGON_CHASE_MIN_SPEED_GROWTH_DISTANCE("dragon_chase_min_speed_growth_distance", 1024.0D, 256.0D, 4096.0D, 0,
            "dimblend_dragonchase", Section.DRAGON_CHASE, 16.0D),
    DRAGON_CHASE_MIN_SPEED_CAP("dragon_chase_min_speed_cap", 32.0D, 16.0D, 64.0D, 0,
            "dimblend_dragonchase", Section.DRAGON_CHASE, 1.0D),
    DRAGON_CHASE_FIREBALL_DAMAGE_THRESHOLD("dragon_chase_fireball_damage_threshold", 32.0D, 4.0D, 64.0D, 0,
            "dimblend_dragonchase", Section.DRAGON_CHASE, 4.0D),
    DRAGON_CHASE_DAMAGE_CAP_PERCENT("dragon_chase_damage_cap_percent", 2.0D, 0.5D, 10.0D, 1,
            "dimblend_dragonchase", Section.DRAGON_CHASE, 0.5D),
    DRAGON_CHASE_KEEP_AWAY_DISTANCE("dragon_chase_keep_away_distance", 96.0D, 32.0D, 256.0D, 0,
            "dimblend_dragonchase", Section.DRAGON_CHASE, 8.0D),
    // 默认开：HUD 的「前方到达」把随机抽到的末地区域也报成「末地」；固定 32–33 一直是脚本区，不受影响
    DRAGON_CHASE_REVEAL_END_REGION("dragon_chase_reveal_end_region", 1.0D, "dimblend_dragonchase",
            Section.DRAGON_CHASE),
    // 死亡保留物品：唯一由原版游戏规则投影的开关，服务端配置仍是唯一真值（Config.KEEP_INVENTORY）。
    // 必须追加在末尾：快照按 ordinal 逐位传值，插在中间会让旧客户端整列错位。
    KEEP_INVENTORY("keep_inventory", 1.0D, ""),
    // 批次 1205 Item 27：无人值守刹车宽限（秒，0=立即）。同样只能追加在末尾，理由同上。
    // 纯 Sable 挂载值守：已失效的「判定半径」DEADMAN_RADIUS 随本批次删除。
    DEADMAN_GRACE_SECONDS("deadman_grace_seconds", 8.0D, 0.0D, 30.0D, 1, "simurail", Section.MAIN),
    // 批次 1205 Item 28 / 批次 1207 Item 14：剪切销 / 过应力离合器 / 动力桥接器配方开关（0/1，默认关）。
    // 配方表只在数据包重载时重建，所以描述里钉死「修改后需 /reload 生效」，不热切换。
    SHEAR_PIN_RECIPES("shear_pin_recipes", 0.0D, "dimblend_craft"),
    // 批次 1218：钓鱼水域丰度提示/阻断开关（0/1，默认开）。同样只能追加在末尾，快照按 ordinal 逐位传值。
    FISHING_ABUNDANCE("fishing_abundance", 1.0D, ""),
    // 批次 1219：击杀信息全局广播开关（0/1，默认开）。硬依赖是 TaCZ 本体（tacz，EntityKillByGunEvent 的来源）；
    // tacz_kill_feed 只负责客户端排版/过滤，缺席时客户端静默不显示，故可用性只按 tacz 门控。同样只能追加在末尾。
    KILL_FEED_GLOBAL("kill_feed_global", 1.0D, "tacz"),
    // 批次 1228 Item 6：燃料电池额外效率系数（0.2~1.0，步进 0.1，默认 0.8）。只能追加在末尾，快照按 ordinal 逐位传值。
    // 默认值镜像 Config.FUEL_CELL_EXTRA_LOSS，由 TuningOptionTest 钉死。
    FUEL_CELL_EXTRA_LOSS("fuel_cell_extra_loss", 0.8D, 0.2D, 1.0D, 1, ""),
    // 批次 1231b：交流发电机无输入/过载自放电速率（FE/s，整数 0~10000，默认 100，可手动填写）。只能追加在末尾。
    // 默认值镜像 Config.ALTERNATOR_IDLE_DRAIN_FE_PER_SEC，由 TuningOptionTest 钉死。
    ALTERNATOR_IDLE_DRAIN_FE_PER_SEC("alternator_idle_drain_fe_per_sec", 100.0D, 0.0D, 10000.0D, 0,
            "createaddition", Section.MAIN),
    // 批次 0102b：TaCZ 枪声原始响度全局倍率（%，整数 0~200，默认 50，可手动填写）。只能追加在末尾。
    // 默认值镜像 Config.GUNSHOT_LOUDNESS_PERCENT，由 TuningOptionTest 钉死。
    GUNSHOT_LOUDNESS_PERCENT("gunshot_loudness_percent", 50.0D, 0.0D, 200.0D, 0, "tacz", Section.MAIN);

    /** Maximum UTF-8 character length for option identifiers on the tuning wire. */
    public static final int MAX_ID_LENGTH = 64;

    /** Display pages of the tuning screen; the snapshot still carries every option. */
    public enum Section { MAIN, SABLE, DRAGON_CHASE }

    /**
     * The config file that actually owns an option. A batch commit stages every owner first and
     * then saves each dirty owner exactly once; rollback walks the same owners in reverse.
     */
    public enum Owner { EXPERIENCE, SABLE, SIMURAIL, CARWASH, DRAGON_CHASE }

    public static final String PREFIX = "screen.dimblend_experience.tuning.";
    private final String id;
    private final double defaultValue;
    private final double minimum;
    private final double maximum;
    private final int decimals;
    private final String modId;
    private final Section section;
    private final double step;

    TuningOption(String id, double defaultValue, String modId) {
        this(id, defaultValue, 0.0D, 1.0D, -1, modId, Section.MAIN);
    }

    TuningOption(String id, double defaultValue, String modId, Section section) {
        this(id, defaultValue, 0.0D, 1.0D, -1, modId, section);
    }

    TuningOption(String id, double defaultValue, double maximum, int decimals, String modId) {
        this(id, defaultValue, 0.0D, maximum, decimals, modId, Section.MAIN);
    }

    TuningOption(String id, double defaultValue, double minimum, double maximum, int decimals, String modId) {
        this(id, defaultValue, minimum, maximum, decimals, modId, Section.MAIN);
    }

    TuningOption(String id, double defaultValue, double minimum, double maximum, int decimals, String modId,
                 Section section) {
        this(id, defaultValue, minimum, maximum, decimals, modId, section,
                Math.pow(10.0D, -Math.max(0, decimals)));
    }

    TuningOption(String id, double defaultValue, double minimum, double maximum, int decimals, String modId,
                 Section section, double step) {
        this.id = id;
        this.defaultValue = defaultValue;
        this.minimum = minimum;
        this.maximum = maximum;
        this.decimals = decimals;
        this.modId = modId;
        this.section = section;
        this.step = step;
    }

    public String id() { return id; }
    public String key() { return PREFIX + id; }
    public String modId() { return modId; }
    public Section section() { return section; }
    public double defaultValue() { return defaultValue; }
    public boolean isCheckbox() { return decimals < 0; }
    public double step() { return step; }
    public double minimum() { return minimum; }
    public double maximum() { return maximum; }
    /** Headlights appear on the Sable page but belong to experience's server config. */
    public boolean headlight() {
        return this == SABLE_HEADLIGHT || this == SABLE_HEADLIGHT_RANGE
                || this == SABLE_HEADLIGHT_ANGLE || this == SABLE_HEADLIGHT_INTENSITY
                || this == SABLE_HEADLIGHT_FOG || this == SABLE_HEADLIGHT_FOG_DENSITY
                || this == SABLE_HEADLIGHT_FOG_SAMPLES || this == SABLE_HEADLIGHT_OCCLUSION
                || this == SABLE_HEADLIGHT_LAVA_HIGHLIGHT;
    }

    /** Options that appear on the Sable page but belong to experience's own server config. */
    public boolean experienceOwned() {
        return headlight() || this == OBSERVER_BLAZE_RADIUS;
    }

    /** Settings owned by sable's server config; page placement does not imply ownership. */
    public boolean sable() { return section == Section.SABLE && !experienceOwned(); }

    /**
     * Options of the Dragon Chase page: they live in {@code dimblend_dragonchase}'s server config
     * and are only routed through that mod's api, never stored here.
     */
    public boolean dragonChase() { return section == Section.DRAGON_CHASE; }

    /**
     * Which owner persists this option. Pure routing: this method must never touch a bridge class,
     * because it runs while a batch is being validated on the server.
     */
    public Owner owner() {
        if (dragonChase()) {
            return Owner.DRAGON_CHASE;
        }
        if (sable()) {
            return Owner.SABLE;
        }
        return switch (this) {
            case BOGIE_ROLL_TORQUE -> Owner.SIMURAIL;
            case SOILING_MULTIPLIER -> Owner.CARWASH;
            default -> Owner.EXPERIENCE;
        };
    }

    public boolean isValid(double value) {
        if (!Double.isFinite(value) || value < minimum || value > maximum) {
            return false;
        }
        if (isCheckbox()) {
            return value == 0.0D || value == 1.0D;
        }
        if (decimals == 0) {
            if (value != Math.rint(value)) {
                return false;
            }
            long intStep = Math.round(step());
            return intStep <= 1L || Math.floorMod((long) value, intStep) == 0L;
        }
        if (value > 0.0D && value < step()) {
            return false;
        }
        double scaled = value / step();
        return Math.abs(scaled - Math.rint(scaled)) < 1.0E-7D;
    }

    /**
     * Parses a user-entered string from the tuning input box and validates it against this option.
     * Integer options ({@code decimals == 0}) require an exact decimal integer string so fractional
     * values such as {@code "99.99999999"} or {@code "100.0"} are rejected instead of truncated.
     *
     * @return the validated numeric value, or {@link Double#NaN} when invalid
     */
    public double parseInput(String text) {
        if (text == null || text.isEmpty()) {
            return Double.NaN;
        }
        double value;
        if (decimals == 0) {
            if (text.startsWith("-") && minimum >= 0.0D) {
                return Double.NaN;
            }
            try {
                value = Long.parseLong(text);
            } catch (NumberFormatException ignored) {
                return Double.NaN;
            }
        } else {
            try {
                value = Double.parseDouble(text);
            } catch (NumberFormatException ignored) {
                return Double.NaN;
            }
        }
        return isValid(value) ? value : Double.NaN;
    }

    public String format(double value) {
        return String.format(Locale.ROOT, "%." + Math.max(0, decimals) + "f", value);
    }

    public static TuningOption byId(String id) {
        for (TuningOption option : values()) {
            if (option.id.equals(id)) {
                return option;
            }
        }
        return null;
    }
}
