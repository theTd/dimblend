package dimblend.experience.tuning;

import dimblend.experience.Config;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public final class TuningSettings {
    public static boolean available(TuningOption option) {
        if (!Config.isLoaded() || (!option.modId().isEmpty() && !ModList.get().isLoaded(option.modId()))) {
            return false;
        }
        // Reached only when the mod is installed: the bridge class must not load otherwise.
        if (option.dragonChase()) {
            return DragonChaseTuningBridge.isLoaded();
        }
        return switch (option) {
            case SOILING_MULTIPLIER -> CarwashTuningBridge.isLoaded();
            case BOGIE_ROLL_TORQUE -> SimurailTuningBridge.isLoaded();
            case SABLE_SUBSTEPS, SABLE_SOLVER_ITERATIONS, SABLE_PGS_ITERATIONS, SABLE_STABILIZATION_ITERATIONS,
                    SABLE_PHYSICS_TICK_INTERVAL, SABLE_SLEEP_SKIP, SABLE_CONTACT_FORCE_EVENTS,
                    SABLE_BIOME_PROJECTION_FAST_PATH, SABLE_EMPTY_CONTAINER_FAST_PATH ->
                    SableTuningBridge.isLoaded();
            default -> true;
        };
    }

    public static double get(TuningOption option) {
        if (!Config.isLoaded()) {
            return option.defaultValue();
        }
        return switch (option) {
            case SHAKE_INTERVAL -> Config.TRAIN_SHAKE_INTERVAL_SECONDS.get();
            case SHAKE_FORCE -> Config.TRAIN_SHAKE_FORCE_PN.get();
            case BRAKE_SIGNAL_CAP -> Config.TRAIN_BRAKE_SIGNAL_CAP.get();
            case DEADMAN_GRACE_SECONDS -> Config.TRAIN_DEADMAN_GRACE_SECONDS.get();
            case SHEAR_PIN_RECIPES -> Config.SHEAR_PIN_RECIPES_ENABLED.get() ? 1.0D : 0.0D;
            case FISHING_ABUNDANCE -> Config.FISHING_ABUNDANCE_ENABLED.get() ? 1.0D : 0.0D;
            case KILL_FEED_GLOBAL -> Config.KILL_FEED_GLOBAL_ENABLED.get() ? 1.0D : 0.0D;
            case FUEL_CELL_EXTRA_LOSS -> Config.FUEL_CELL_EXTRA_LOSS.get();
            case ALTERNATOR_IDLE_DRAIN_FE_PER_SEC -> Config.ALTERNATOR_IDLE_DRAIN_FE_PER_SEC.get();
            case GUNSHOT_LOUDNESS_PERCENT -> Config.GUNSHOT_LOUDNESS_PERCENT.get();
            case BOGIE_ROLL_TORQUE -> available(option) ? SimurailTuningBridge.get() : option.defaultValue();
            case SOILING_MULTIPLIER -> available(option) ? CarwashTuningBridge.get() : option.defaultValue();
            case COUPLER_REDSTONE -> Config.COUPLER_REDSTONE.get() ? 0.0D : 1.0D;
            case COUPLER_SURVIVAL -> Config.ALLOW_SURVIVAL_COUPLER_INTERACTION.get() ? 1.0D : 0.0D;
            case LIMITED_WATER -> Config.LIMITED_WATER.get() ? 1.0D : 0.0D;
            case COPPER_SINK_INFINITE -> Config.COPPER_SINK_INFINITE.get() ? 1.0D : 0.0D;
            case SABLE_HEADLIGHT -> Config.SABLE_HEADLIGHT.get() ? 1.0D : 0.0D;
            case SABLE_HEADLIGHT_RANGE -> Config.SABLE_HEADLIGHT_RANGE.get();
            case SABLE_HEADLIGHT_ANGLE -> Config.SABLE_HEADLIGHT_ANGLE.get();
            case SABLE_HEADLIGHT_INTENSITY -> Config.SABLE_HEADLIGHT_INTENSITY.get();
            case SABLE_HEADLIGHT_FOG -> Config.SABLE_HEADLIGHT_FOG.get() ? 1.0D : 0.0D;
            case SABLE_HEADLIGHT_FOG_DENSITY -> Config.SABLE_HEADLIGHT_FOG_DENSITY.get();
            case SABLE_HEADLIGHT_FOG_SAMPLES -> Config.SABLE_HEADLIGHT_FOG_SAMPLES.get();
            case SABLE_HEADLIGHT_OCCLUSION -> Config.SABLE_HEADLIGHT_OCCLUSION.get() ? 1.0D : 0.0D;
            case SABLE_HEADLIGHT_LAVA_HIGHLIGHT -> Config.SABLE_HEADLIGHT_LAVA_HIGHLIGHT.get() ? 1.0D : 0.0D;
            case OBSERVER_BLAZE_RADIUS -> Config.OBSERVER_BLAZE_RADIUS.get();
            case SABLE_VOID_FIT -> Config.SABLE_STRUCTURE_VOID_FIT.get() ? 1.0D : 0.0D;
            case SABLE_LAVA_MELT -> Config.SABLE_LAVA_MELT.get() ? 1.0D : 0.0D;
            case SABLE_LAVA_MELT_SPEED -> Config.SABLE_LAVA_MELT_SPEED.get();
            case SABLE_VOID_FIT_SCAN_BUDGET -> Config.SABLE_VOID_FIT_SCAN_BUDGET.get();
            case SABLE_LAVA_MELT_SCAN_BUDGET -> Config.SABLE_LAVA_MELT_SCAN_BUDGET.get();
            case PORTABLE_ENGINE_LIMIT -> Config.PORTABLE_ENGINE_EXCLUSIVITY.get() ? 1.0D : 0.0D;
            case STEAM_OVERLOAD -> Config.STEAM_ENGINE_OVERLOAD.get() ? 1.0D : 0.0D;
            case DIESEL_OVERLOAD -> Config.DIESEL_ENGINE_OVERLOAD.get() ? 1.0D : 0.0D;
            case MOTOR_OVERLOAD -> Config.ELECTRIC_MOTOR_OVERLOAD.get() ? 1.0D : 0.0D;
            case EXP_CLEAR_RATIO -> Config.DEATH_EXP_CLEAR_RATIO.get();
            case ROTATING_MONSTER_CAP -> Config.ROTATING_MONSTER_DENSITY.get() * 100.0D;
            case ITEM_DRAIN_GROWTH_COST -> Config.ITEM_DRAIN_GROWTH_COST_MB.get();
            case STATION_CARRIAGE_LIMIT -> Config.STATION_CARRIAGE_LIMIT.get();
            case SABLE_SUBSTEPS, SABLE_SOLVER_ITERATIONS, SABLE_PGS_ITERATIONS, SABLE_STABILIZATION_ITERATIONS,
                    SABLE_PHYSICS_TICK_INTERVAL, SABLE_SLEEP_SKIP, SABLE_CONTACT_FORCE_EVENTS,
                    SABLE_BIOME_PROJECTION_FAST_PATH, SABLE_EMPTY_CONTAINER_FAST_PATH ->
                    available(option) ? SableTuningBridge.get(option) : option.defaultValue();
            // Owned by dimblend-dragonchase's server config; unavailable without that mod.
            case DRAGON_CHASE_SPEED_FLOOR_ENABLED, DRAGON_CHASE_GENERATION_SPEED_STEP,
                    DRAGON_CHASE_HEALTH_MULTIPLIER, DRAGON_CHASE_LOSE_DISTANCE,
                    DRAGON_CHASE_MIN_SPEED_GROWTH_DISTANCE, DRAGON_CHASE_MIN_SPEED_CAP,
                    DRAGON_CHASE_FIREBALL_DAMAGE_THRESHOLD, DRAGON_CHASE_DAMAGE_CAP_PERCENT,
                    DRAGON_CHASE_KEEP_AWAY_DISTANCE, DRAGON_CHASE_REVEAL_END_REGION ->
                    available(option) ? DragonChaseTuningBridge.get(option) : option.defaultValue();
            // Projected onto the vanilla keepInventory game rule by KeepInventoryConfigSync.
            case KEEP_INVENTORY -> Config.KEEP_INVENTORY.get() ? 1.0D : 0.0D;
        };
    }

    public static void set(TuningOption option, double value) {
        if (!option.isValid(value) || !available(option)) {
            throw new IllegalArgumentException("Invalid or unavailable tuning option");
        }
        if (option == TuningOption.SOILING_MULTIPLIER) {
            CarwashTuningBridge.set(value);
        } else if (option == TuningOption.BOGIE_ROLL_TORQUE) {
            SimurailTuningBridge.set(value);
        } else if (option.dragonChase()) {
            // The owning mod's config saves itself; experience keeps no copy.
            DragonChaseTuningBridge.set(option, value);
        } else if (option.sable()) {
            SableTuningBridge.set(option, value);
        } else {
            applyExperience(option, value);
            Config.save();
            // Single-option compatibility path (no production panel caller since the batch UI landed):
            // keep the game rule in step instead of leaving it until the next reload.
            if (option == TuningOption.KEEP_INVENTORY) {
                KeepInventoryConfigSync.push(ServerLifecycleHooks.getCurrentServer());
            }
        }
    }

    /**
     * Stage one value in memory without persisting anything. The batch transaction calls this for
     * every option first, so a later failure can still restore the captured originals.
     */
    static void stage(TuningOption option, double value) {
        if (!option.isValid(value) || !available(option)) {
            throw new IllegalArgumentException("Invalid or unavailable tuning option");
        }
        switch (option.owner()) {
            case EXPERIENCE -> applyExperience(option, value);
            case SABLE -> SableTuningBridge.stage(option, value);
            case SIMURAIL -> SimurailTuningBridge.stage(value);
            case CARWASH -> CarwashTuningBridge.stage(value);
            case DRAGON_CHASE -> DragonChaseTuningBridge.stage(option, value);
        }
    }

    /** Persists every staged value of one owner with a single config save. Server thread. */
    static void persist(TuningOption.Owner owner) {
        switch (owner) {
            case EXPERIENCE -> Config.save();
            case SABLE -> SableTuningBridge.persist();
            case SIMURAIL -> SimurailTuningBridge.persist();
            case CARWASH -> CarwashTuningBridge.persist();
            case DRAGON_CHASE -> DragonChaseTuningBridge.persist();
        }
    }

    /** Runtime projection that cannot be expressed by the config file itself. Server thread. */
    static void project(TuningOption.Owner owner, MinecraftServer server) {
        if (owner == TuningOption.Owner.SABLE) {
            SableTuningBridge.project(server);
        }
    }

    // Client updates only touch the synchronized in-memory config, never disk.
    public static void applyExperience(TuningOption option, double value) {
        boolean enabled = value == 1.0D;
        switch (option) {
            case SHAKE_INTERVAL -> Config.TRAIN_SHAKE_INTERVAL_SECONDS.set(value);
            case SHAKE_FORCE -> Config.TRAIN_SHAKE_FORCE_PN.set((int) value);
            case BRAKE_SIGNAL_CAP -> Config.TRAIN_BRAKE_SIGNAL_CAP.set((int) value);
            case DEADMAN_GRACE_SECONDS -> Config.TRAIN_DEADMAN_GRACE_SECONDS.set(value);
            case SHEAR_PIN_RECIPES -> Config.SHEAR_PIN_RECIPES_ENABLED.set(enabled);
            case FISHING_ABUNDANCE -> Config.FISHING_ABUNDANCE_ENABLED.set(enabled);
            case KILL_FEED_GLOBAL -> Config.KILL_FEED_GLOBAL_ENABLED.set(enabled);
            case FUEL_CELL_EXTRA_LOSS -> Config.FUEL_CELL_EXTRA_LOSS.set(value);
            case ALTERNATOR_IDLE_DRAIN_FE_PER_SEC -> Config.ALTERNATOR_IDLE_DRAIN_FE_PER_SEC.set((int) Math.round(value));
            case GUNSHOT_LOUDNESS_PERCENT -> Config.GUNSHOT_LOUDNESS_PERCENT.set((int) Math.round(value));
            case COUPLER_REDSTONE -> Config.COUPLER_REDSTONE.set(!enabled);
            case COUPLER_SURVIVAL -> Config.ALLOW_SURVIVAL_COUPLER_INTERACTION.set(enabled);
            case LIMITED_WATER -> Config.LIMITED_WATER.set(enabled);
            case COPPER_SINK_INFINITE -> Config.COPPER_SINK_INFINITE.set(enabled);
            case SABLE_HEADLIGHT -> Config.SABLE_HEADLIGHT.set(enabled);
            case SABLE_HEADLIGHT_RANGE -> Config.SABLE_HEADLIGHT_RANGE.set(value);
            case SABLE_HEADLIGHT_ANGLE -> Config.SABLE_HEADLIGHT_ANGLE.set(value);
            case SABLE_HEADLIGHT_INTENSITY -> Config.SABLE_HEADLIGHT_INTENSITY.set(value);
            case SABLE_HEADLIGHT_FOG -> Config.SABLE_HEADLIGHT_FOG.set(enabled);
            case SABLE_HEADLIGHT_FOG_DENSITY -> Config.SABLE_HEADLIGHT_FOG_DENSITY.set(value);
            case SABLE_HEADLIGHT_FOG_SAMPLES -> Config.SABLE_HEADLIGHT_FOG_SAMPLES.set((int) value);
            case SABLE_HEADLIGHT_OCCLUSION -> Config.SABLE_HEADLIGHT_OCCLUSION.set(enabled);
            case SABLE_HEADLIGHT_LAVA_HIGHLIGHT -> Config.SABLE_HEADLIGHT_LAVA_HIGHLIGHT.set(enabled);
            case OBSERVER_BLAZE_RADIUS -> Config.OBSERVER_BLAZE_RADIUS.set((int) value);
            case SABLE_VOID_FIT -> Config.SABLE_STRUCTURE_VOID_FIT.set(enabled);
            case SABLE_LAVA_MELT -> Config.SABLE_LAVA_MELT.set(enabled);
            case SABLE_LAVA_MELT_SPEED -> Config.SABLE_LAVA_MELT_SPEED.set(value);
            case SABLE_VOID_FIT_SCAN_BUDGET -> Config.SABLE_VOID_FIT_SCAN_BUDGET.set((int) value);
            case SABLE_LAVA_MELT_SCAN_BUDGET -> Config.SABLE_LAVA_MELT_SCAN_BUDGET.set((int) value);
            case PORTABLE_ENGINE_LIMIT -> Config.PORTABLE_ENGINE_EXCLUSIVITY.set(enabled);
            case STEAM_OVERLOAD -> Config.STEAM_ENGINE_OVERLOAD.set(enabled);
            case DIESEL_OVERLOAD -> Config.DIESEL_ENGINE_OVERLOAD.set(enabled);
            case MOTOR_OVERLOAD -> Config.ELECTRIC_MOTOR_OVERLOAD.set(enabled);
            case EXP_CLEAR_RATIO -> Config.DEATH_EXP_CLEAR_RATIO.set(value);
            case ROTATING_MONSTER_CAP -> Config.ROTATING_MONSTER_DENSITY.set(value / 100.0D);
            case ITEM_DRAIN_GROWTH_COST -> Config.ITEM_DRAIN_GROWTH_COST_MB.set((int) value);
            case STATION_CARRIAGE_LIMIT -> Config.STATION_CARRIAGE_LIMIT.set((int) value);
            case KEEP_INVENTORY -> Config.KEEP_INVENTORY.set(enabled);
            case BOGIE_ROLL_TORQUE, SOILING_MULTIPLIER -> { }
            // Owned by dimblend-dragonchase's server config; the bridge writes them on the server.
            case DRAGON_CHASE_SPEED_FLOOR_ENABLED, DRAGON_CHASE_GENERATION_SPEED_STEP,
                    DRAGON_CHASE_HEALTH_MULTIPLIER, DRAGON_CHASE_LOSE_DISTANCE,
                    DRAGON_CHASE_MIN_SPEED_GROWTH_DISTANCE, DRAGON_CHASE_MIN_SPEED_CAP,
                    DRAGON_CHASE_FIREBALL_DAMAGE_THRESHOLD, DRAGON_CHASE_DAMAGE_CAP_PERCENT,
                    DRAGON_CHASE_KEEP_AWAY_DISTANCE, DRAGON_CHASE_REVEAL_END_REGION -> { }
            case SABLE_SUBSTEPS, SABLE_SOLVER_ITERATIONS, SABLE_PGS_ITERATIONS, SABLE_STABILIZATION_ITERATIONS,
                    SABLE_PHYSICS_TICK_INTERVAL, SABLE_SLEEP_SKIP, SABLE_CONTACT_FORCE_EVENTS,
                    SABLE_BIOME_PROJECTION_FAST_PATH, SABLE_EMPTY_CONTAINER_FAST_PATH -> { }
        }
    }

    /**
     * Item 28 bridge for {@code dimblend-craft}: it has no compile dependency on experience and
     * reads this switch through {@code Class.forName} + reflection, so the method must stay
     * public/static and must never throw.
     *
     * @return true only when the server config is loaded and the switch is on; false otherwise
     */
    public static boolean isShearPinRecipesEnabled() {
        return Config.isLoaded() && Config.SHEAR_PIN_RECIPES_ENABLED.get();
    }

    /**
     * 击杀信息全局广播客户端/服务端共用的唯一判定入口（{@code forbid_clean_no_ghost} 之后
     * 批次 1219 的新开关）。
     *
     * <p>服务端：读本端 server config 的真值。专用服务器客户端：{@code TUNING} 快照到达后
     * {@code TuningClient.receive} 会把快照值经 {@link #applyExperience} 写进「同步下来的内存版
     * server config」（{@code Config.remoteBacking()}），所以这里读到的就是服务器当前值；
     * 断线时 {@code RemoteTuningSession} 会把基线还原。单机：两端同一份配置对象。</p>
     *
     * <p>注意 {@link #hasClientRuntimeValue} 故意<b>不</b>排除 {@code KILL_FEED_GLOBAL}：
     * 本地抑制 mixin 与全局广播的客户端接收端都需要知道服务器此刻的开关。</p>
     */
    public static boolean isKillFeedGlobalEnabled() {
        return Config.isLoaded() && Config.KILL_FEED_GLOBAL_ENABLED.get();
    }

    /**
     * TaCZ 枪声原始响度全局倍率（百分比，整数 0–200，默认 50）双端共用读取入口（批次 0102b）。
     *
     * <p>服务端读本端 server config 真值；专用服务器客户端经 {@code TUNING} 快照同步写入内存版
     * server config，令物品栏弹药「响度等级」tooltip 与服务端实际聚怪口径实时保持一致。</p>
     */
    public static int gunshotLoudnessPercent() {
        return Config.isLoaded()
                ? Config.GUNSHOT_LOUDNESS_PERCENT.get()
                : dimblend.experience.compat.tacz.TaczAmmoLoudnessRules.DEFAULT_LOUDNESS_PERCENT;
    }

    /** Optional owners' SERVER values are shown in the panel from the snapshot itself. */
    public static boolean hasClientRuntimeValue(TuningOption option) {
        // KEEP_INVENTORY is a server game-rule projection and FISHING_ABUNDANCE only drives server-side
        // action-bar messages and bite blocking: a remote client must never write its own copy.
        // KILL_FEED_GLOBAL is deliberately NOT excluded: a dedicated-server client must know the live
        // switch (local kill-feed suppression + global broadcast receiver), so the snapshot applies it
        // to the synced in-memory server config and RemoteTuningSession restores the baseline on logout.
        return !option.sable() && !option.dragonChase() && option != TuningOption.SOILING_MULTIPLIER
                && option != TuningOption.BOGIE_ROLL_TORQUE && option != TuningOption.KEEP_INVENTORY
                && option != TuningOption.FISHING_ABUNDANCE;
    }

    private TuningSettings() {
    }
}
