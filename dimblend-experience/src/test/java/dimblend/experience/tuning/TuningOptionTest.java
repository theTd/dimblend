package dimblend.experience.tuning;

import static org.junit.jupiter.api.Assertions.*;
import dimblend.experience.Config;
import dimblend.experience.compat.sable.LavaMeltMath;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.Test;

class TuningOptionTest {
    @Test
    void intervalAllowsTenthsWithinRangeAndMirrorsConfig() {
        var option = TuningOption.SHAKE_INTERVAL;
        assertEquals(1.0D, option.defaultValue());
        assertEquals(1.0D, Config.TRAIN_SHAKE_INTERVAL_SECONDS.getDefault());
        assertEquals(0.2D, option.minimum());
        assertEquals(32.0D, option.maximum());
        assertEquals(0.1D, option.step());
        for (double valid : new double[] {0.2D, 0.3D, 1.0D, 31.9D, 32.0D}) {
            assertTrue(option.isValid(valid));
        }
        for (double invalid : new double[] {-0.1D, 0.0D, 0.1D, 0.25D, 1.05D, 32.1D, 60.0D}) {
            assertFalse(option.isValid(invalid));
        }
    }

    @Test
    void forceRejectsFractionsAndOutOfRangeValues() {
        var option = TuningOption.SHAKE_FORCE;
        assertEquals(100.0D, option.defaultValue());
        assertEquals(100, Config.TRAIN_SHAKE_FORCE_PN.getDefault());
        assertEquals(0.0D, option.minimum());
        assertEquals(1000.0D, option.maximum());
        assertTrue(option.isValid(0.0D));
        assertTrue(option.isValid(100.0D));
        assertTrue(option.isValid(1000.0D));
        assertFalse(option.isValid(-1.0D));
        assertFalse(option.isValid(100.5D));
        assertFalse(option.isValid(1001.0D));
        assertFalse(option.isValid(2000.0D));
    }

    @Test
    void brakeSignalCapAcceptsWholeLevelsBetweenOneAndFifteenOnly() {
        var option = TuningOption.BRAKE_SIGNAL_CAP;
        for (double valid : new double[] {1.0D, 4.0D, 15.0D}) {
            assertTrue(option.isValid(valid));
        }
        for (double invalid : new double[] {0.0D, 0.5D, 4.5D, 15.5D, 16.0D}) {
            assertFalse(option.isValid(invalid));
        }
    }

    @Test
    void deadmanGraceAcceptsTenthsBetweenZeroAndThirtyAndMirrorsTheConfig() {
        var option = TuningOption.DEADMAN_GRACE_SECONDS;
        assertFalse(option.isCheckbox());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertEquals("simurail", option.modId());
        assertEquals("deadman_grace_seconds", option.id());
        assertEquals(8.0D, option.defaultValue());
        assertEquals(Config.TRAIN_DEADMAN_GRACE_SECONDS.getDefault(), option.defaultValue());
        assertEquals(0.0D, option.minimum());
        assertEquals(30.0D, option.maximum());
        assertEquals(0.1D, option.step());
        for (double valid : new double[] {0.0D, 0.1D, 7.5D, 8.0D, 8.1D, 29.9D, 30.0D}) {
            assertTrue(option.isValid(valid), "valid: " + valid);
        }
        for (double invalid : new double[] {-0.1D, 0.05D, 8.05D, 30.1D, 60.0D}) {
            assertFalse(option.isValid(invalid), "invalid: " + invalid);
        }
        assertEquals("8.0", option.format(option.defaultValue()));
        assertEquals("0.0", option.format(option.minimum()));
    }

    @Test
    void theDeadRadiusKnobIsGoneBecauseAttendanceIsAPureSableMount() {
        // 批次 1205 Item 27：判定半径从来没有检测代码读它，值守口径已改成纯 Sable 挂载，
        // 面板必须不再出现这个无效旋钮（协议 v37 也把它从快照里摘掉了）。
        assertNull(TuningOption.byId("deadman_radius"));
        assertTrue(TuningOption.byId("deadman_grace_seconds") != null);
    }

    @Test
    void shearPinRecipesIsAnOffByDefaultCheckboxOwnedByCraft() {
        var option = TuningOption.SHEAR_PIN_RECIPES;
        assertTrue(option.isCheckbox());
        assertEquals("shear_pin_recipes", option.id());
        assertEquals("dimblend_craft", option.modId());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertSame(TuningOption.Owner.EXPERIENCE, option.owner());
        assertEquals(0.0D, option.defaultValue());
        // The config switch itself must stay off: neither item has a recipe by default.
        assertFalse(Config.SHEAR_PIN_RECIPES_ENABLED.getDefault());
        assertTrue(option.isValid(0.0D));
        assertTrue(option.isValid(1.0D));
        for (double invalid : new double[] {0.5D, 2.0D, -1.0D}) {
            assertFalse(option.isValid(invalid));
        }
        assertEquals("0", option.format(0.0D));
        assertEquals("1", option.format(1.0D));
        // The switch is /reload territory: TuningSettings must only route the value, and the
        // reflection bridge must never throw before the server config is loaded.
        assertEquals(TuningOption.Owner.EXPERIENCE, option.owner());
    }

    @Test
    void bogieRollTorqueMirrorsSimurailDefaultAndTakesWholeValuesUpToTenMillion() {
        var option = TuningOption.BOGIE_ROLL_TORQUE;
        assertFalse(option.isCheckbox());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertEquals("simurail", option.modId());
        assertEquals(5000.0D, option.defaultValue());
        for (double valid : new double[] {0.0D, 1.0D, 5000.0D, 50000.0D, 10000000.0D}) {
            assertTrue(option.isValid(valid));
        }
        for (double invalid : new double[] {-1.0D, 0.5D, 5000.5D, 10000001.0D}) {
            assertFalse(option.isValid(invalid));
        }
        // The panel's input box holds at most 12 characters.
        assertEquals("10000000", option.format(option.maximum()));
    }

    @Test
    void multiplierAcceptsEveryHundredthWithoutFloatingPointArtifacts() {
        var option = TuningOption.SOILING_MULTIPLIER;
        for (int i = 0; i <= 100; i++) {
            assertTrue(option.isValid(i / 100.0D));
        }
        assertFalse(option.isValid(0.505D));
        assertFalse(option.isValid(1.01D));
    }

    @Test
    void expClearRatioAcceptsEveryHundredthAndCapsAtOne() {
        var option = TuningOption.EXP_CLEAR_RATIO;
        for (int i = 0; i <= 100; i++) {
            assertTrue(option.isValid(i / 100.0D));
        }
        assertFalse(option.isValid(0.505D));
        assertFalse(option.isValid(1.01D));
    }

    @Test
    void theRadioKnobsAreNoLongerPartOfThisPanel() {
        // 2026-11-03: the four radio knobs moved to the jukebox tuning screen in dimblend-radio,
        // because the requirement puts them behind a right-click on the radio itself rather than
        // in a world-wide panel. They must not come back here — a knob offered in two places is a
        // knob with two sources of truth.
        for (String id : new String[] {"radio_static", "radio_end_voice_frequency",
                "radio_end_voice_volume", "radio_acoustic_intensity"}) {
            assertNull(TuningOption.byId(id), "the panel must no longer carry " + id);
        }
    }

    @Test
    void couplerRedstoneDefaultsToForbiddenAndMirrorsTheConfigPolarity() {
        var option = TuningOption.COUPLER_REDSTONE;
        assertTrue(option.isCheckbox());
        assertEquals("coupler_redstone", option.id());
        assertEquals("simurail", option.modId());
        // 用户 2026-11-03 口径（覆盖 2026-10-31 的"允许"）：dbx tune 里列车车钩的红石信号
        // 控制默认"禁止"。面板 0 = 禁止红石断开车钩；同时 Config 默认必须是 true（取反后才等于 0）。
        assertEquals(0.0D, option.defaultValue(), "panel default is 0 = forbidden");
        assertTrue(Config.COUPLER_REDSTONE.getDefault(), "config default true -> panel 0");
        assertEquals(Config.COUPLER_REDSTONE.getDefault() ? 0.0D : 1.0D, option.defaultValue(),
                "panel and config must stay mirror images");
        for (double valid : new double[] {0.0D, 1.0D}) {
            assertTrue(option.isValid(valid));
        }
        assertFalse(option.isValid(0.5D));
        assertEquals("0", option.format(option.defaultValue()));
    }

    @Test
    void sableSubstepsRejectsZeroFractionsAndValuesAboveTen() {
        var option = TuningOption.SABLE_SUBSTEPS;
        assertFalse(option.isCheckbox());
        assertSame(TuningOption.Section.SABLE, option.section());
        assertSame(TuningOption.Section.MAIN, TuningOption.SHAKE_INTERVAL.section());
        assertEquals(2.0D, option.defaultValue());
        for (int i = 1; i <= 10; i++) {
            assertTrue(option.isValid(i));
        }
        assertFalse(option.isValid(0.0D));
        assertFalse(option.isValid(11.0D));
        assertFalse(option.isValid(2.5D));
        assertEquals("2", option.format(option.defaultValue()));
    }

    @Test
    void sableIterationAndIntervalOptionsRespectTheirCeilings() {
        TuningOption[] options = {TuningOption.SABLE_SOLVER_ITERATIONS, TuningOption.SABLE_PGS_ITERATIONS,
                TuningOption.SABLE_STABILIZATION_ITERATIONS, TuningOption.SABLE_PHYSICS_TICK_INTERVAL};
        int[] ceilings = {64, 8, 8, 10};
        for (int i = 0; i < options.length; i++) {
            assertTrue(options[i].isValid(1.0D), options[i].id());
            assertTrue(options[i].isValid(ceilings[i]), options[i].id());
            assertFalse(options[i].isValid(0.0D), options[i].id());
            assertFalse(options[i].isValid(ceilings[i] + 1.0D), options[i].id());
            assertFalse(options[i].isValid(1.5D), options[i].id());
        }
    }

    @Test
    void lavaMeltSpeedAcceptsTenthsBetweenHalfAndSixtyFour() {
        var option = TuningOption.SABLE_LAVA_MELT_SPEED;
        assertFalse(option.isCheckbox());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertEquals("sable", option.modId());
        // 面板默认值与熔毁数学的默认倍率互为镜像（Config 默认值亦取自该常量），漂移即失败
        assertEquals(LavaMeltMath.DEFAULT_SPEED_MULTIPLIER, option.defaultValue());
        assertEquals(4.0D, option.defaultValue());
        for (double valid : new double[] {0.5D, 0.6D, 4.0D, 63.9D, 64.0D}) {
            assertTrue(option.isValid(valid));
        }
        for (double invalid : new double[] {0.0D, 0.4D, 4.05D, 64.1D, -0.5D}) {
            assertFalse(option.isValid(invalid));
        }
        assertEquals("4.0", option.format(option.defaultValue()));
    }

    @Test
    void scanBudgetsMirrorConfigDefaultsAndAcceptIntegersWithinClampRange() {
        TuningOption[] options = {TuningOption.SABLE_VOID_FIT_SCAN_BUDGET,
                TuningOption.SABLE_LAVA_MELT_SCAN_BUDGET};
        ModConfigSpec.IntValue[] configs = {Config.SABLE_VOID_FIT_SCAN_BUDGET,
                Config.SABLE_LAVA_MELT_SCAN_BUDGET};
        for (int i = 0; i < options.length; i++) {
            var option = options[i];
            assertFalse(option.isCheckbox(), option.id());
            assertSame(TuningOption.Section.MAIN, option.section());
            assertEquals("sable", option.modId());
            // 面板默认值与 Config 扫描预算默认互为镜像（GameTest 钉满的 64 即上限），漂移即失败
            assertEquals((double) configs[i].getDefault(), option.defaultValue(), option.id());
            assertEquals(2.0D, option.defaultValue(), option.id());
            for (double valid : new double[] {1.0D, 2.0D, 64.0D}) {
                assertTrue(option.isValid(valid), option.id());
            }
            for (double invalid : new double[] {0.0D, 1.5D, 64.1D, 65.0D, -1.0D}) {
                assertFalse(option.isValid(invalid), option.id());
            }
            assertEquals("2", option.format(option.defaultValue()), option.id());
        }
    }


    @Test
    void rotatingMonsterDensityIsVanillaPercentageMirroringConfig() {
        var option = TuningOption.ROTATING_MONSTER_CAP;
        assertFalse(option.isCheckbox());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertEquals("", option.modId());
        // 面板默认值与 Config.ROTATING_MONSTER_DENSITY 默认值 ×100 互为镜像，漂移即失败
        assertEquals(Config.ROTATING_MONSTER_DENSITY.getDefault() * 100.0D, option.defaultValue());
        assertEquals(50.0D, option.defaultValue());
        for (double valid : new double[] {0.0D, 1.0D, 50.0D, 100.0D}) {
            assertTrue(option.isValid(valid));
        }
        for (double invalid : new double[] {-1.0D, 0.5D, 99.5D, 100.5D, 101.0D}) {
            assertFalse(option.isValid(invalid));
        }
        assertEquals("50", option.format(option.defaultValue()));
    }

    @Test
    void itemDrainGrowthCostMirrorsConfigDefaultAndAcceptsWholeMb() {
        var option = TuningOption.ITEM_DRAIN_GROWTH_COST;
        assertFalse(option.isCheckbox());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertEquals("create", option.modId());
        // 面板默认值与 Config.ITEM_DRAIN_GROWTH_COST_MB 默认耗水互为镜像，漂移即失败
        assertEquals((double) Config.ITEM_DRAIN_GROWTH_COST_MB.getDefault(), option.defaultValue());
        assertEquals(20.0D, option.defaultValue());
        for (double valid : new double[] {0.0D, 20.0D, 1500.0D}) {
            assertTrue(option.isValid(valid));
        }
        for (double invalid : new double[] {-1.0D, 10.5D, 1500.5D, 1501.0D}) {
            assertFalse(option.isValid(invalid));
        }
        assertEquals("20", option.format(option.defaultValue()));
    }

    @Test
    void booleanPayloadsCannotSmuggleArbitraryNumericValues() {
        for (var option : TuningOption.values()) {
            assertFalse(option.isValid(Double.NaN));
            assertFalse(option.isValid(Double.POSITIVE_INFINITY));
            assertFalse(option.isValid(Double.MIN_VALUE));
            assertTrue(option.isValid(option.defaultValue()));
            if (option.isCheckbox()) {
                assertTrue(option.isValid(0.0D));
                assertTrue(option.isValid(1.0D));
                assertFalse(option.isValid(0.5D));
            }
        }
        assertNull(TuningOption.byId("unknown"));
    }

    @Test
    void observerBlazeRadiusMirrorsConfigDefaultAndAcceptsWholeBlocksInRange() {
        var option = TuningOption.OBSERVER_BLAZE_RADIUS;
        assertFalse(option.isCheckbox());
        assertSame(TuningOption.Section.SABLE, option.section());
        assertEquals("sable", option.modId());
        // 面板默认值与 Config.OBSERVER_BLAZE_RADIUS 默认探测半径互为镜像，漂移即失败
        assertEquals((double) Config.OBSERVER_BLAZE_RADIUS.getDefault(), option.defaultValue());
        assertEquals(32.0D, option.defaultValue());
        assertEquals(16.0D, option.minimum());
        assertEquals(64.0D, option.maximum());
        assertEquals(1.0D, option.step());
        for (double valid : new double[] {16.0D, 17.0D, 32.0D, 63.0D, 64.0D}) {
            assertTrue(option.isValid(valid));
        }
        for (double invalid : new double[] {8.0D, 15.0D, 16.5D, 32.5D, 64.1D, 65.0D, -1.0D}) {
            assertFalse(option.isValid(invalid));
        }
        assertEquals("32", option.format(option.defaultValue()));
        // experience owns the row even though it is listed on the Sable page: it must not be routed into
        // Sable's physics config (which throws for it), and the headlight predicate stays about headlights.
        assertTrue(option.experienceOwned());
        assertFalse(option.sable());
        assertFalse(option.headlight());
    }

    @Test
    void dragonChasePageMirrorsTheTenLockedValues() {
        // requirements.md §3.1. Literal values on purpose: the experience test runtime has no
        // dimblend_dragonchase jar, only its compile-time api. The owning mod validates again in
        // DragonChaseTuning.Option, so these two lists must stay identical in default/range/step.
        TuningOption[] options = {
                TuningOption.DRAGON_CHASE_SPEED_FLOOR_ENABLED,
                TuningOption.DRAGON_CHASE_GENERATION_SPEED_STEP,
                TuningOption.DRAGON_CHASE_HEALTH_MULTIPLIER,
                TuningOption.DRAGON_CHASE_LOSE_DISTANCE,
                TuningOption.DRAGON_CHASE_MIN_SPEED_GROWTH_DISTANCE,
                TuningOption.DRAGON_CHASE_MIN_SPEED_CAP,
                TuningOption.DRAGON_CHASE_FIREBALL_DAMAGE_THRESHOLD,
                TuningOption.DRAGON_CHASE_DAMAGE_CAP_PERCENT,
                TuningOption.DRAGON_CHASE_KEEP_AWAY_DISTANCE,
                TuningOption.DRAGON_CHASE_REVEAL_END_REGION};
        String[] ids = {"dragon_chase_speed_floor_enabled", "dragon_chase_generation_speed_step",
                "dragon_chase_health_multiplier", "dragon_chase_lose_distance",
                "dragon_chase_min_speed_growth_distance", "dragon_chase_min_speed_cap",
                "dragon_chase_fireball_damage_threshold", "dragon_chase_damage_cap_percent",
                "dragon_chase_keep_away_distance", "dragon_chase_reveal_end_region"};
        double[] defaults = {1.0D, 1.0D, 1.0D, 512.0D, 1024.0D, 32.0D, 32.0D, 2.0D, 96.0D, 1.0D};
        double[] minima = {0.0D, 0.0D, 0.2D, 256.0D, 256.0D, 16.0D, 4.0D, 0.5D, 32.0D, 0.0D};
        double[] maxima = {1.0D, 8.0D, 5.0D, 1024.0D, 4096.0D, 64.0D, 64.0D, 10.0D, 256.0D, 1.0D};
        double[] steps = {1.0D, 0.5D, 0.2D, 16.0D, 16.0D, 1.0D, 4.0D, 0.5D, 8.0D, 1.0D};
        for (int i = 0; i < options.length; i++) {
            var option = options[i];
            assertEquals(ids[i], option.id(), ids[i]);
            assertEquals("dimblend_dragonchase", option.modId(), ids[i]);
            assertSame(TuningOption.Section.DRAGON_CHASE, option.section(), ids[i]);
            assertTrue(option.dragonChase(), ids[i]);
            assertFalse(option.sable(), ids[i]);
            assertEquals(defaults[i], option.defaultValue(), ids[i]);
            assertEquals(minima[i], option.minimum(), ids[i]);
            assertEquals(maxima[i], option.maximum(), ids[i]);
            assertEquals(steps[i], option.step(), ids[i]);
            assertEquals(i == 0 || i == 9, option.isCheckbox(), ids[i]);
            assertTrue(option.isValid(defaults[i]), ids[i]);
            assertTrue(option.isValid(maxima[i]), ids[i]);
            assertTrue(option.isValid(minima[i]), ids[i]);
            assertFalse(option.isValid(minima[i] - steps[i]), ids[i]);
            assertFalse(option.isValid(maxima[i] + steps[i]), ids[i]);
        }
        // Steps that are not tenths/hundredths still round-trip through the input box.
        assertEquals("1.0", TuningOption.DRAGON_CHASE_GENERATION_SPEED_STEP.format(1.0D));
        assertEquals("512", TuningOption.DRAGON_CHASE_LOSE_DISTANCE.format(512.0D));
        assertEquals("2.0", TuningOption.DRAGON_CHASE_DAMAGE_CAP_PERCENT.format(2.0D));
        assertTrue(TuningOption.DRAGON_CHASE_HEALTH_MULTIPLIER.isValid(1.4D));
        assertFalse(TuningOption.DRAGON_CHASE_HEALTH_MULTIPLIER.isValid(1.3D));
        assertTrue(TuningOption.DRAGON_CHASE_FIREBALL_DAMAGE_THRESHOLD.isValid(36.0D));
        assertFalse(TuningOption.DRAGON_CHASE_FIREBALL_DAMAGE_THRESHOLD.isValid(34.0D));
        // The nest grows 0.5 m/s every 1024 blocks, tunable 256-4096: the panel clamps to that
        // window and the input box refuses anything outside it.
        var growthDistance = TuningOption.DRAGON_CHASE_MIN_SPEED_GROWTH_DISTANCE;
        assertEquals("1024", growthDistance.format(growthDistance.defaultValue()));
        assertTrue(growthDistance.isValid(256.0D));
        assertTrue(growthDistance.isValid(4096.0D));
        assertFalse(growthDistance.isValid(255.9D));
        assertFalse(growthDistance.isValid(4097.0D));
        assertEquals(256.0D, growthDistance.minimum(), 0.0D);
        assertEquals(4096.0D, growthDistance.maximum(), 0.0D);
        // The nest's keep-away distance steps by 8 from 32 to 256, defaulting to 96.
        var keepAway = TuningOption.DRAGON_CHASE_KEEP_AWAY_DISTANCE;
        assertEquals("96", keepAway.format(keepAway.defaultValue()));
        assertTrue(keepAway.isValid(32.0D));
        assertTrue(keepAway.isValid(96.0D));
        assertTrue(keepAway.isValid(104.0D));
        assertTrue(keepAway.isValid(256.0D));
        assertFalse(keepAway.isValid(100.0D));
    }

    @Test
    void fishingAbundanceIsAnOnByDefaultCheckboxMirroringTheConfig() {
        var option = TuningOption.FISHING_ABUNDANCE;
        assertTrue(option.isCheckbox());
        assertEquals("fishing_abundance", option.id());
        assertEquals("", option.modId());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertSame(TuningOption.Owner.EXPERIENCE, option.owner());
        assertEquals(1.0D, option.defaultValue());
        assertTrue(Config.FISHING_ABUNDANCE_ENABLED.getDefault());
        assertTrue(option.isValid(0.0D));
        assertTrue(option.isValid(1.0D));
        for (double invalid : new double[] {0.5D, 2.0D, -1.0D}) {
            assertFalse(option.isValid(invalid));
        }
        assertEquals("1", option.format(1.0D));
        assertEquals("0", option.format(0.0D));
        assertFalse(TuningSettings.hasClientRuntimeValue(option));
    }

    @Test
    void killFeedGlobalIsAnOnByDefaultCheckboxMirroringTheConfigAndSyncedToClients() {
        var option = TuningOption.KILL_FEED_GLOBAL;
        assertTrue(option.isCheckbox());
        assertEquals("kill_feed_global", option.id());
        // 硬依赖是 TaCZ 本体（EntityKillByGunEvent 的来源）；tacz_kill_feed 只做客户端排版，缺席时客户端静默不显示
        assertEquals("tacz", option.modId());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertSame(TuningOption.Owner.EXPERIENCE, option.owner());
        assertEquals(1.0D, option.defaultValue());
        assertTrue(Config.KILL_FEED_GLOBAL_ENABLED.getDefault());
        assertTrue(option.isValid(0.0D));
        assertTrue(option.isValid(1.0D));
        for (double invalid : new double[] {0.5D, 2.0D, -1.0D}) {
            assertFalse(option.isValid(invalid));
        }
        assertEquals("1", option.format(1.0D));
        assertEquals("0", option.format(0.0D));
        // Unlike FISHING_ABUNDANCE, a dedicated-server client MUST receive this value through the
        // tuning snapshot: the client-side local-copy suppression mixin and the global receiver both
        // have to know whether the server currently broadcasts kill feeds globally.
        assertTrue(TuningSettings.hasClientRuntimeValue(option));
    }

    @Test
    void fuelCellExtraLossDefaultsToPointEightInStepsOfATenthMirroringConfig() {
        var option = TuningOption.FUEL_CELL_EXTRA_LOSS;
        assertFalse(option.isCheckbox());
        assertEquals("fuel_cell_extra_loss", option.id());
        assertEquals("", option.modId());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertSame(TuningOption.Owner.EXPERIENCE, option.owner());
        assertEquals(0.8D, option.defaultValue());
        assertEquals(Config.FUEL_CELL_EXTRA_LOSS.getDefault(), option.defaultValue());
        assertEquals(0.2D, option.minimum());
        assertEquals(1.0D, option.maximum());
        assertEquals(0.1D, option.step());
        for (double valid : new double[] {0.2D, 0.3D, 0.8D, 0.9D, 1.0D}) {
            assertTrue(option.isValid(valid), "valid: " + valid);
        }
        for (double invalid : new double[] {-0.1D, 0.1D, 0.25D, 0.85D, 1.1D, 2.0D}) {
            assertFalse(option.isValid(invalid), "invalid: " + invalid);
        }
        assertEquals("0.8", option.format(option.defaultValue()));
        assertTrue(TuningSettings.hasClientRuntimeValue(option));
    }

    @Test
    void alternatorIdleDrainRateDefaultsToOneHundredWholeFePerSecAndMirrorsConfig() {
        var option = TuningOption.ALTERNATOR_IDLE_DRAIN_FE_PER_SEC;
        assertFalse(option.isCheckbox());
        assertEquals("alternator_idle_drain_fe_per_sec", option.id());
        assertEquals("createaddition", option.modId());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertSame(TuningOption.Owner.EXPERIENCE, option.owner());
        assertEquals(100.0D, option.defaultValue());
        assertEquals((double) Config.ALTERNATOR_IDLE_DRAIN_FE_PER_SEC.getDefault(), option.defaultValue());
        assertEquals(0.0D, option.minimum());
        assertEquals(10000.0D, option.maximum());
        assertEquals(1.0D, option.step());
        for (double valid : new double[] {0.0D, 1.0D, 99.0D, 100.0D, 5000.0D, 9999.0D, 10000.0D}) {
            assertTrue(option.isValid(valid), "valid: " + valid);
            String formatted = option.format(valid);
            assertEquals(valid, option.parseInput(formatted), "round-trip input: " + formatted);
        }
        // B4 regression: reject near-integer fractional inputs that previously slipped past 1e-7 step tolerance.
        for (double invalid : new double[] {
                -1.0D, 0.5D, 1.5D, 99.99999999D, 100.00000001D, 100.5D, 10001.0D,
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertFalse(option.isValid(invalid), "invalid double: " + invalid);
        }
        for (String invalidText : new String[] {
                "", " ", "-1", "-0", "1.5", "99.99999999", "100.00000001", "100.0", "1e2", "10001", "abc"}) {
            assertTrue(Double.isNaN(option.parseInput(invalidText)), "invalid UI text: " + invalidText);
        }
        assertEquals("100", option.format(option.defaultValue()));
        assertEquals("10000", option.format(option.maximum()));
        assertTrue(TuningSettings.hasClientRuntimeValue(option));
    }

    @Test
    void gunshotLoudnessPercentDefaultsToFiftyWholePercentAndMirrorsConfig() {
        var option = TuningOption.GUNSHOT_LOUDNESS_PERCENT;
        assertFalse(option.isCheckbox());
        assertEquals("gunshot_loudness_percent", option.id());
        assertEquals("tacz", option.modId());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertSame(TuningOption.Owner.EXPERIENCE, option.owner());
        assertEquals(50.0D, option.defaultValue());
        assertEquals((double) Config.GUNSHOT_LOUDNESS_PERCENT.getDefault(), option.defaultValue());
        assertEquals(0.0D, option.minimum());
        assertEquals(200.0D, option.maximum());
        assertEquals(1.0D, option.step());
        for (double valid : new double[] {0.0D, 1.0D, 50.0D, 100.0D, 150.0D, 200.0D}) {
            assertTrue(option.isValid(valid), "valid: " + valid);
            String formatted = option.format(valid);
            assertEquals(valid, option.parseInput(formatted), "round-trip input: " + formatted);
        }
        for (double invalid : new double[] {
                -1.0D, 0.5D, 49.99999999D, 50.00000001D, 50.5D, 201.0D,
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertFalse(option.isValid(invalid), "invalid double: " + invalid);
        }
        for (String invalidText : new String[] {
                "", " ", "-1", "50.5", "50.0", "201", "abc"}) {
            assertTrue(Double.isNaN(option.parseInput(invalidText)), "invalid UI text: " + invalidText);
        }
        assertEquals("50", option.format(option.defaultValue()));
        assertEquals("200", option.format(option.maximum()));
        // Dedicated-server clients MUST receive this option in the snapshot so ammo tooltips sync live.
        assertTrue(TuningSettings.hasClientRuntimeValue(option));
        // Before server config load, helper falls back to default 50%.
        assertEquals(50, TuningSettings.gunshotLoudnessPercent());
    }

    @Test
    void keepInventoryStaysAheadOfTheBatch1205TailAndMirrorsTheConfigDefault() {
        var option = TuningOption.KEEP_INVENTORY;
        // Appended at the end of its batch on purpose: the snapshot carries one value per ordinal,
        // so inserting an option anywhere else would shift every older option on the wire.
        // Batch 1205's two additions, batch 1218's fishing switch, batch 1219's kill-feed switch,
        // batch 1228's fuel-cell loss, batch 1231b's alternator drain and batch 0102b's gunshot
        // loudness percent sit after it.
        int last = TuningOption.values().length - 1;
        assertSame(TuningOption.GUNSHOT_LOUDNESS_PERCENT, TuningOption.values()[last]);
        assertSame(TuningOption.ALTERNATOR_IDLE_DRAIN_FE_PER_SEC, TuningOption.values()[last - 1]);
        assertSame(TuningOption.FUEL_CELL_EXTRA_LOSS, TuningOption.values()[last - 2]);
        assertSame(TuningOption.KILL_FEED_GLOBAL, TuningOption.values()[last - 3]);
        assertSame(TuningOption.FISHING_ABUNDANCE, TuningOption.values()[last - 4]);
        assertSame(TuningOption.SHEAR_PIN_RECIPES, TuningOption.values()[last - 5]);
        assertSame(TuningOption.DEADMAN_GRACE_SECONDS, TuningOption.values()[last - 6]);
        assertSame(option, TuningOption.values()[last - 7]);
        assertEquals("keep_inventory", option.id());
        assertTrue(option.isCheckbox());
        assertSame(TuningOption.Section.MAIN, option.section());
        assertEquals("", option.modId());
        assertEquals(1.0D, option.defaultValue());
        // The server config stays the source of truth, and the panel default mirrors it.
        assertTrue(Config.KEEP_INVENTORY.getDefault());
        assertTrue(option.isValid(0.0D));
        assertTrue(option.isValid(1.0D));
        assertFalse(option.isValid(0.5D));
        assertEquals("1", option.format(option.defaultValue()));
        // A remote client must never project this onto its own copy; only the server owns the rule.
        assertFalse(TuningSettings.hasClientRuntimeValue(option));
    }

    @Test
    void ownerRoutingSeparatesOptionalConfigsFromExperience() {
        assertEquals(TuningOption.Owner.EXPERIENCE, TuningOption.SHAKE_INTERVAL.owner());
        assertEquals(TuningOption.Owner.EXPERIENCE, TuningOption.SABLE_HEADLIGHT.owner());
        assertEquals(TuningOption.Owner.EXPERIENCE, TuningOption.OBSERVER_BLAZE_RADIUS.owner());
        assertEquals(TuningOption.Owner.EXPERIENCE, TuningOption.KEEP_INVENTORY.owner());
        assertEquals(TuningOption.Owner.SABLE, TuningOption.SABLE_SUBSTEPS.owner());
        assertEquals(TuningOption.Owner.SIMURAIL, TuningOption.BOGIE_ROLL_TORQUE.owner());
        assertEquals(TuningOption.Owner.CARWASH, TuningOption.SOILING_MULTIPLIER.owner());
        assertEquals(TuningOption.Owner.DRAGON_CHASE, TuningOption.DRAGON_CHASE_MIN_SPEED_CAP.owner());
        // Every option must have exactly one owner: no option may silently fall out of a batch.
        for (var option : TuningOption.values()) {
            assertNotNull(option.owner(), option.id());
        }
    }

    @Test
    void formattingKeepsDeclaredPrecisionAndUsesDecimalPoint() {
        assertEquals("1.0", TuningOption.SHAKE_INTERVAL.format(1.0D));
        assertEquals("100", TuningOption.SHAKE_FORCE.format(100.0D));
        assertEquals("0.50", TuningOption.SOILING_MULTIPLIER.format(0.5D));
        assertEquals("1.00", TuningOption.EXP_CLEAR_RATIO.format(1.0D));
    }
}
