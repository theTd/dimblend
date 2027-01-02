package dimblend.experience.tuning;

import dev.ryanhcode.sable.SableServerConfig;
import dev.ryanhcode.sable.api.physics.SablePhysicsTuning;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** Only loaded after the sable presence check. */
final class SableTuningBridge {
    static boolean isLoaded() {
        return SableServerConfig.SPEC.isLoaded();
    }

    static double get(TuningOption option) {
        return switch (option) {
            case SABLE_SUBSTEPS -> SableServerConfig.SUB_LEVEL_SUBSTEPS_PER_TICK.get();
            case SABLE_SOLVER_ITERATIONS -> SableServerConfig.SOLVER_ITERATIONS.get();
            case SABLE_PGS_ITERATIONS -> SableServerConfig.PGS_ITERATIONS.get();
            case SABLE_STABILIZATION_ITERATIONS -> SableServerConfig.STABILIZATION_ITERATIONS.get();
            case SABLE_PHYSICS_TICK_INTERVAL -> SableServerConfig.PHYSICS_TICK_INTERVAL.get();
            case SABLE_SLEEP_SKIP -> SableServerConfig.PHYSICS_SLEEP_SKIP.get() ? 1.0D : 0.0D;
            case SABLE_CONTACT_FORCE_EVENTS -> SableServerConfig.CONTACT_FORCE_EVENTS.get() ? 1.0D : 0.0D;
            case SABLE_BIOME_PROJECTION_FAST_PATH -> SableServerConfig.BIOME_PROJECTION_FAST_PATH.get() ? 1.0D : 0.0D;
            case SABLE_EMPTY_CONTAINER_FAST_PATH -> SableServerConfig.EMPTY_CONTAINER_FAST_PATH.get() ? 1.0D : 0.0D;
            case SHAKE_INTERVAL, SHAKE_FORCE, BRAKE_SIGNAL_CAP, BOGIE_ROLL_TORQUE, SOILING_MULTIPLIER, COUPLER_REDSTONE,
                    COUPLER_SURVIVAL, LIMITED_WATER, COPPER_SINK_INFINITE,
                    SABLE_HEADLIGHT, SABLE_HEADLIGHT_RANGE, SABLE_HEADLIGHT_ANGLE, SABLE_HEADLIGHT_INTENSITY,
                    SABLE_HEADLIGHT_FOG, SABLE_HEADLIGHT_FOG_DENSITY, SABLE_HEADLIGHT_FOG_SAMPLES,
                    SABLE_HEADLIGHT_OCCLUSION, SABLE_HEADLIGHT_LAVA_HIGHLIGHT, OBSERVER_BLAZE_RADIUS,
                    SABLE_VOID_FIT, SABLE_LAVA_MELT, SABLE_LAVA_MELT_SPEED,
                    SABLE_VOID_FIT_SCAN_BUDGET, SABLE_LAVA_MELT_SCAN_BUDGET,
                    PORTABLE_ENGINE_LIMIT, STEAM_OVERLOAD,
                    DIESEL_OVERLOAD, MOTOR_OVERLOAD, EXP_CLEAR_RATIO,
                    ROTATING_MONSTER_CAP, ITEM_DRAIN_GROWTH_COST, STATION_CARRIAGE_LIMIT,
                    DRAGON_CHASE_SPEED_FLOOR_ENABLED, DRAGON_CHASE_GENERATION_SPEED_STEP, DRAGON_CHASE_HEALTH_MULTIPLIER,
                    DRAGON_CHASE_LOSE_DISTANCE, DRAGON_CHASE_MIN_SPEED_GROWTH_DISTANCE, DRAGON_CHASE_MIN_SPEED_CAP,
                    DRAGON_CHASE_FIREBALL_DAMAGE_THRESHOLD, DRAGON_CHASE_DAMAGE_CAP_PERCENT,
                    DRAGON_CHASE_KEEP_AWAY_DISTANCE, DRAGON_CHASE_REVEAL_END_REGION, KEEP_INVENTORY,
                    DEADMAN_GRACE_SECONDS, SHEAR_PIN_RECIPES, FISHING_ABUNDANCE, KILL_FEED_GLOBAL,
                    FUEL_CELL_EXTRA_LOSS, ALTERNATOR_IDLE_DRAIN_FE_PER_SEC, GUNSHOT_LOUDNESS_PERCENT ->
                    throw new IllegalArgumentException("Not a sable tuning option: " + option);
        };
    }

    /** Server thread: saves sable's config and re-applies it to every loaded level. */
    static void set(TuningOption option, double value) {
        stage(option, value);
        persist();
        project(ServerLifecycleHooks.getCurrentServer());
    }

    /** In-memory write only; the batch transaction saves once and projects once afterwards. */
    static void stage(TuningOption option, double value) {
        boolean enabled = value == 1.0D;
        switch (option) {
            case SABLE_SUBSTEPS -> SableServerConfig.SUB_LEVEL_SUBSTEPS_PER_TICK.set((int) value);
            case SABLE_SOLVER_ITERATIONS -> SableServerConfig.SOLVER_ITERATIONS.set((int) value);
            case SABLE_PGS_ITERATIONS -> SableServerConfig.PGS_ITERATIONS.set((int) value);
            case SABLE_STABILIZATION_ITERATIONS -> SableServerConfig.STABILIZATION_ITERATIONS.set((int) value);
            case SABLE_PHYSICS_TICK_INTERVAL -> SableServerConfig.PHYSICS_TICK_INTERVAL.set((int) value);
            case SABLE_SLEEP_SKIP -> SableServerConfig.PHYSICS_SLEEP_SKIP.set(enabled);
            case SABLE_CONTACT_FORCE_EVENTS -> SableServerConfig.CONTACT_FORCE_EVENTS.set(enabled);
            case SABLE_BIOME_PROJECTION_FAST_PATH -> SableServerConfig.BIOME_PROJECTION_FAST_PATH.set(enabled);
            case SABLE_EMPTY_CONTAINER_FAST_PATH -> SableServerConfig.EMPTY_CONTAINER_FAST_PATH.set(enabled);
            case SHAKE_INTERVAL, SHAKE_FORCE, BRAKE_SIGNAL_CAP, BOGIE_ROLL_TORQUE, SOILING_MULTIPLIER, COUPLER_REDSTONE,
                    COUPLER_SURVIVAL, LIMITED_WATER,
                    SABLE_HEADLIGHT, SABLE_HEADLIGHT_RANGE, SABLE_HEADLIGHT_ANGLE, SABLE_HEADLIGHT_INTENSITY,
                    SABLE_HEADLIGHT_FOG, SABLE_HEADLIGHT_FOG_DENSITY, SABLE_HEADLIGHT_FOG_SAMPLES,
                    SABLE_HEADLIGHT_OCCLUSION, SABLE_HEADLIGHT_LAVA_HIGHLIGHT, OBSERVER_BLAZE_RADIUS,
                    SABLE_VOID_FIT, SABLE_LAVA_MELT, SABLE_LAVA_MELT_SPEED,
                    SABLE_VOID_FIT_SCAN_BUDGET, SABLE_LAVA_MELT_SCAN_BUDGET,
                    PORTABLE_ENGINE_LIMIT, STEAM_OVERLOAD,
                    DIESEL_OVERLOAD, MOTOR_OVERLOAD, EXP_CLEAR_RATIO,
                    ROTATING_MONSTER_CAP, ITEM_DRAIN_GROWTH_COST, STATION_CARRIAGE_LIMIT,
                    DRAGON_CHASE_SPEED_FLOOR_ENABLED, DRAGON_CHASE_GENERATION_SPEED_STEP, DRAGON_CHASE_HEALTH_MULTIPLIER,
                    DRAGON_CHASE_LOSE_DISTANCE, DRAGON_CHASE_MIN_SPEED_GROWTH_DISTANCE, DRAGON_CHASE_MIN_SPEED_CAP,
                    DRAGON_CHASE_FIREBALL_DAMAGE_THRESHOLD, DRAGON_CHASE_DAMAGE_CAP_PERCENT,
                    DRAGON_CHASE_KEEP_AWAY_DISTANCE, DRAGON_CHASE_REVEAL_END_REGION,
                    KEEP_INVENTORY, DEADMAN_GRACE_SECONDS, SHEAR_PIN_RECIPES, FISHING_ABUNDANCE, KILL_FEED_GLOBAL,
                    FUEL_CELL_EXTRA_LOSS, ALTERNATOR_IDLE_DRAIN_FE_PER_SEC, GUNSHOT_LOUDNESS_PERCENT ->
                    throw new IllegalArgumentException("Not a sable tuning option: " + option);
        }
    }

    /** One spec save for every staged sable value. Server thread. */
    static void persist() {
        SableServerConfig.SPEC.save();
    }

    /** Sable caches the values per level: re-apply them once after the whole batch persisted. */
    static void project(net.minecraft.server.MinecraftServer server) {
        if (server != null) {
            SablePhysicsTuning.applyToAllLevels(server);
        }
    }

    private SableTuningBridge() {
    }
}
