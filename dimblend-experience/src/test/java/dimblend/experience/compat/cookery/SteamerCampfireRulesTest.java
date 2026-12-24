package dimblend.experience.compat.cookery;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.audit.MixinSourceContractSupport;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Pure rules, resource contracts, and Mixin contracts for the steamer campfire stove
 * ({@code dimblend_experience:steamer_campfire}) and its 1500 mB insert-only water tank.
 */
class SteamerCampfireRulesTest {

    private static final String ASSETS = "/assets/dimblend_experience/";
    private static final String DATA = "/data/dimblend_experience/";

    @BeforeAll
    static void bootMinecraft() {
        // 普通 JUnit 没有 FML：不先补 LoadingModList，NeoForge 的 FeatureFlagLoader 会在 bootstrap 时 NPE。
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // ---------------------------------------------------------------- pure rules: constants

    @Test
    void ruleConstantsMatchBrief() {
        assertEquals(1500, SteamerCampfireRules.WATER_CAPACITY_MB);
        assertEquals(20, SteamerCampfireRules.WATER_TICK_INTERVAL);
        assertEquals(1, SteamerCampfireRules.WATER_CONSUMPTION_MB_PER_INTERVAL);
        assertEquals(TeapotWaterBoilingRules.PURITY_RAW, SteamerCampfireRules.MIN_WATER_PURITY);
        assertEquals(1, SteamerCampfireRules.MIN_WATER_PURITY);
        assertTrue(SteamerCampfireRules.KEEP_CONVERTED_ON_STEAMER_REMOVE);
        assertFalse(SteamerCampfireRules.ALLOW_PIPE_WATER_INSERT,
                "decision #6 option 2: manual right-click only, pipes/taps cannot insert water");
        assertEquals(1000, SteamerCampfireRules.WATER_BUCKET_MB);
        assertEquals(250, SteamerCampfireRules.POTION_MB);
        assertEquals(250, SteamerCampfireRules.YAT_BOWL_MB);
        assertEquals(750, SteamerCampfireRules.HOT_KETTLE_MB);
        assertEquals(250, SteamerCampfireRules.MUDDY_HOT_KETTLE_MB);
        assertEquals("dimblend_experience:steamer_campfire", SteamerCampfireRules.BLOCK_ID_STRING);
        assertEquals("kaleidoscope_cookery:steamer", SteamerCampfireRules.COOKERY_STEAMER_ID);
        assertEquals("kaleidoscope_cookery:stockpot", SteamerCampfireRules.COOKERY_STOCKPOT_ID);
        assertEquals("tip.dimblend_experience.steamer_campfire.too_dirty", SteamerCampfireRules.KEY_TOO_DIRTY);
        assertEquals("jade.dimblend_experience.steamer_campfire.water", SteamerCampfireRules.KEY_WATER);
        assertEquals("jade.dimblend_experience.steamer_campfire.water_empty", SteamerCampfireRules.KEY_WATER_EMPTY);
        assertEquals("yet_another_thirst:terracotta_water_bowl", SteamerCampfireRules.YAT_TERRACOTTA_WATER_BOWL_ID);
        assertEquals("yet_another_thirst:terracotta_bowl", SteamerCampfireRules.YAT_TERRACOTTA_BOWL_ID);
        assertEquals("yet_another_thirst:wooden_water_bowl", SteamerCampfireRules.YAT_WOODEN_WATER_BOWL_ID);
        assertEquals("dimblend_experience:hot_kettle", SteamerCampfireRules.HOT_KETTLE_ID);
        assertEquals("dimblend_experience:muddy_hot_kettle", SteamerCampfireRules.MUDDY_HOT_KETTLE_ID);
    }

    @Test
    void waterPurityOrderingAndClamping() {
        assertFalse(SteamerCampfireRules.isWaterPurityUsable(0));
        assertTrue(SteamerCampfireRules.isWaterPurityUsable(1));
        assertTrue(SteamerCampfireRules.isWaterPurityUsable(2));
        assertTrue(SteamerCampfireRules.isWaterPurityUsable(3));
        assertEquals(0, SteamerCampfireRules.clampWaterMb(-5));
        assertEquals(1500, SteamerCampfireRules.clampWaterMb(9999));
        assertEquals(700, SteamerCampfireRules.clampWaterMb(700));
        assertEquals(0, SteamerCampfireRules.clampTickCounter(-1));
        assertEquals(19, SteamerCampfireRules.clampTickCounter(40));
        assertFalse(SteamerCampfireRules.hasWater(0));
        assertTrue(SteamerCampfireRules.hasWater(1));
    }

    // ---------------------------------------------------------------- pure rules: water fill

    @Test
    void fillRejectsDirtyWaterWithoutConsuming() {
        for (int amount : List.of(250, 750, 1000)) {
            assertEquals(SteamerCampfireRules.FillDecision.REJECT_DIRTY,
                    SteamerCampfireRules.decideFill(0, amount, TeapotWaterBoilingRules.PURITY_DIRTY));
            assertEquals(SteamerCampfireRules.FillDecision.REJECT_DIRTY,
                    SteamerCampfireRules.decideFill(500, amount, 0));
        }
    }

    @Test
    void fillAcceptsRawSpringAndPurifiedWater() {
        for (int purity = 1; purity <= 3; purity++) {
            assertEquals(SteamerCampfireRules.FillDecision.ACCEPT, SteamerCampfireRules.decideFill(0, 1000, purity));
            assertEquals(SteamerCampfireRules.FillDecision.ACCEPT, SteamerCampfireRules.decideFill(500, 1000, purity));
            assertEquals(SteamerCampfireRules.FillDecision.ACCEPT, SteamerCampfireRules.decideFill(400, 1000, purity));
            assertEquals(SteamerCampfireRules.FillDecision.ACCEPT, SteamerCampfireRules.decideFill(1499, 1, purity));
        }
    }

    @Test
    void fillRejectsFullTankAndNonPositiveAmounts() {
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_FULL, SteamerCampfireRules.decideFill(1500, 1000, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_FULL, SteamerCampfireRules.decideFill(1500, 250, 3));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_FULL, SteamerCampfireRules.decideFill(1500, 1, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_FULL, SteamerCampfireRules.decideFill(1600, 250, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_NONE, SteamerCampfireRules.decideFill(0, 0, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_NONE, SteamerCampfireRules.decideFill(0, -1, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_NONE, SteamerCampfireRules.decideFill(1500, 0, 1));
    }

    @Test
    void fillUsesStrictFullAmountSpaceGateNeverOverflowing() {
        // create:item_drain style gate: accept only when remaining space (1500 - current) >= amount.
        assertEquals(1000, SteamerCampfireRules.remainingSpaceMb(500));
        assertTrue(SteamerCampfireRules.hasRoomFor(500, 1000));
        assertFalse(SteamerCampfireRules.hasRoomFor(501, 1000));
        assertEquals(SteamerCampfireRules.FillDecision.ACCEPT, SteamerCampfireRules.decideFill(500, 1000, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_INSUFFICIENT_SPACE,
                SteamerCampfireRules.decideFill(501, 1000, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_INSUFFICIENT_SPACE,
                SteamerCampfireRules.decideFill(1000, 1000, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_INSUFFICIENT_SPACE,
                SteamerCampfireRules.decideFill(1400, 1000, 3));

        // 750 mB hot kettle needs current <= 750.
        assertEquals(SteamerCampfireRules.FillDecision.ACCEPT, SteamerCampfireRules.decideFill(750, 750, 2));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_INSUFFICIENT_SPACE,
                SteamerCampfireRules.decideFill(751, 750, 2));

        // 250 mB water bottle / bowl needs current <= 1250.
        assertEquals(SteamerCampfireRules.FillDecision.ACCEPT, SteamerCampfireRules.decideFill(1250, 250, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_INSUFFICIENT_SPACE,
                SteamerCampfireRules.decideFill(1251, 250, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_INSUFFICIENT_SPACE,
                SteamerCampfireRules.decideFill(1400, 250, 3));

        // 1 mB needs current <= 1499; at 1500 the tank is simply full.
        assertEquals(SteamerCampfireRules.FillDecision.ACCEPT, SteamerCampfireRules.decideFill(1499, 1, 1));
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_FULL, SteamerCampfireRules.decideFill(1500, 1, 1));

        // Successful pours always land exactly full at the boundary (no clamping loss).
        assertEquals(1000, SteamerCampfireRules.addedMb(500, 1000));
        assertEquals(250, SteamerCampfireRules.addedMb(1250, 250));
        assertEquals(1, SteamerCampfireRules.addedMb(1499, 1));
    }

    @Test
    void addedWaterIsClampedAt1500() {
        assertEquals(1000, SteamerCampfireRules.addedMb(0, 1000));
        assertEquals(500, SteamerCampfireRules.addedMb(1000, 1000));
        assertEquals(100, SteamerCampfireRules.addedMb(1400, 1000));
        assertEquals(0, SteamerCampfireRules.addedMb(1500, 1000));
        assertEquals(0, SteamerCampfireRules.addedMb(0, 0));
        assertEquals(0, SteamerCampfireRules.addedMb(0, -50));
    }

    @Test
    void pipeFillIsDisabledAndNeverAccepts() {
        assertFalse(SteamerCampfireRules.ALLOW_PIPE_WATER_INSERT);
        for (int current : List.of(0, 500, 1499, 1500)) {
            for (int amount : List.of(250, 750, 1000)) {
                for (int purity = 0; purity <= 3; purity++) {
                    assertEquals(SteamerCampfireRules.FillDecision.REJECT_NONE,
                            SteamerCampfireRules.decidePipeFill(current, amount, purity),
                            "pipes are disabled: current=" + current + " amount=" + amount + " purity=" + purity);
                }
            }
        }
        assertEquals(SteamerCampfireRules.FillDecision.REJECT_NONE, SteamerCampfireRules.decidePipeFill(0, 0, 3));
    }

    // ---------------------------------------------------------------- pure rules: tick water

    @Test
    void litStoveConsumesOneMbPerSecond() {
        // First 19 ticks only advance the counter, water stays at 1000.
        SteamerCampfireRules.TickResult result = null;
        for (int tick = 1; tick <= 19; tick++) {
            result = SteamerCampfireRules.tickWater(1000, true, false, tick - 1);
            assertEquals(1000, result.waterMb(), "tick " + tick);
            assertEquals(tick, result.tickCounter(), "tick " + tick);
            assertTrue(result.changed());
        }
        result = SteamerCampfireRules.tickWater(1000, true, false, 19);
        assertEquals(999, result.waterMb());
        assertEquals(0, result.tickCounter());
        assertTrue(result.changed());
        assertTrue(result.waterChanged(1000));

        // 100 ticks (5 seconds) consume exactly 5 mB.
        int water = 1000;
        int counter = 0;
        for (int tick = 0; tick < 100; tick++) {
            SteamerCampfireRules.TickResult r = SteamerCampfireRules.tickWater(water, true, false, counter);
            water = r.waterMb();
            counter = r.tickCounter();
        }
        assertEquals(995, water);
        assertEquals(0, counter);
    }

    @Test
    void extinguishedAndSmolderingNeverConsumeOrAdvanceCounter() {
        for (boolean lit : List.of(false)) {
            for (boolean smoldering : List.of(false, true)) {
                SteamerCampfireRules.TickResult r = SteamerCampfireRules.tickWater(1000, lit, smoldering, 7);
                assertEquals(1000, r.waterMb());
                assertEquals(7, r.tickCounter());
                assertFalse(r.changed());
            }
        }
        SteamerCampfireRules.TickResult extinguished = SteamerCampfireRules.tickWater(1000, false, false, 19);
        assertFalse(extinguished.changed());
        assertEquals(19, extinguished.tickCounter());
        SteamerCampfireRules.TickResult smoldering = SteamerCampfireRules.tickWater(1000, false, true, 19);
        assertFalse(smoldering.changed());
        assertEquals(19, smoldering.tickCounter());
        int water = 1000;
        int counter = 0;
        for (int tick = 0; tick < 1000; tick++) {
            SteamerCampfireRules.TickResult r = SteamerCampfireRules.tickWater(water, false, true, counter);
            water = r.waterMb();
            counter = r.tickCounter();
        }
        assertEquals(1000, water);
        assertEquals(0, counter);
    }

    @Test
    void emptyTankNeverConsumesNorAdvancesCounter() {
        SteamerCampfireRules.TickResult r = SteamerCampfireRules.tickWater(0, true, false, 12);
        assertEquals(0, r.waterMb());
        assertEquals(12, r.tickCounter());
        assertFalse(r.changed());
    }

    @Test
    void waterReachingZeroStopsSteamerHeat() {
        SteamerCampfireRules.TickResult r = SteamerCampfireRules.tickWater(1, true, false, 19);
        assertEquals(0, r.waterMb());
        assertEquals(0, r.tickCounter());
        assertTrue(r.changed());
        assertTrue(r.waterChanged(1));
        assertTrue(SteamerCampfireRules.isWaterLineEmpty(0));
        assertFalse(SteamerCampfireRules.isWaterLineEmpty(1));
        assertFalse(CookwareHeatRules.isSteamerCampfireHeated(
                SteamerCampfireRules.BLOCK_ID_STRING, true, false, r.waterMb()),
                "water emptied → steamer loses heat");
        assertTrue(CookwareHeatRules.isSteamerCampfireHeated(
                SteamerCampfireRules.BLOCK_ID_STRING, true, false, 1));
    }

    // ---------------------------------------------------------------- pure rules: conversion / drops

    @Test
    void conversionOnlyRecognisesPlainVanillaCampfire() {
        assertTrue(CookwareHeatRules.isPlainCampfire("minecraft:campfire"));
        assertFalse(CookwareHeatRules.isPlainCampfire("minecraft:soul_campfire"),
                "decision #3: soul campfire never converts to steamer campfire");
        assertFalse(CookwareHeatRules.isPlainCampfire("kaleidoscope_chinesefood:torreya_campfire"));
        assertFalse(CookwareHeatRules.isPlainCampfire("kaleidoscope_nether:obsidian_soul_campfire"));
        assertFalse(CookwareHeatRules.isPlainCampfire("dimblend_experience:steamer_campfire"));
        assertFalse(CookwareHeatRules.isPlainCampfire("minecraft:stone"));
        assertFalse(CookwareHeatRules.isPlainCampfire(""));
        assertFalse(CookwareHeatRules.isPlainCampfire((String) null));

        // New stockpot-on-campfire conversion rule.
        assertTrue(SteamerCampfireRules.shouldConvertCampfireWithStockpot(
                "minecraft:campfire", "kaleidoscope_cookery:stockpot", false));
        assertFalse(SteamerCampfireRules.shouldConvertCampfireWithStockpot(
                "minecraft:campfire", "kaleidoscope_cookery:stockpot", true),
                "sneaking must never convert the campfire");
        assertFalse(SteamerCampfireRules.shouldConvertCampfireWithStockpot(
                "minecraft:soul_campfire", "kaleidoscope_cookery:stockpot", false),
                "soul campfire never converts");
        assertFalse(SteamerCampfireRules.shouldConvertCampfireWithStockpot(
                "minecraft:campfire", "kaleidoscope_cookery:steamer", false),
                "a steamer is no longer the conversion trigger");
        assertFalse(SteamerCampfireRules.shouldConvertCampfireWithStockpot(
                "minecraft:campfire", "minecraft:oak_planks", false));
        assertFalse(SteamerCampfireRules.shouldConvertCampfireWithStockpot(
                "kaleidoscope_cookery:stockpot", "kaleidoscope_cookery:stockpot", false));
        assertFalse(SteamerCampfireRules.shouldConvertCampfireWithStockpot(null, "kaleidoscope_cookery:stockpot", false));
        assertFalse(SteamerCampfireRules.shouldConvertCampfireWithStockpot("minecraft:campfire", null, false));
    }

    @Test
    void sourceCampfireIdNormalisesToVanillaCampfire() {
        assertEquals("minecraft:campfire", SteamerCampfireRules.normalizeSourceCampfireId("minecraft:campfire"));
        assertEquals("minecraft:campfire",
                SteamerCampfireRules.normalizeSourceCampfireId("minecraft:soul_campfire"),
                "decision #3: soul campfire normalises to plain campfire");
        assertEquals("minecraft:campfire", SteamerCampfireRules.normalizeSourceCampfireId("minecraft:stone"));
        assertEquals("minecraft:campfire", SteamerCampfireRules.normalizeSourceCampfireId(""));
        assertEquals("minecraft:campfire", SteamerCampfireRules.normalizeSourceCampfireId(null));
        assertFalse(SteamerCampfireRules.shouldRestoreCampfireOnSteamerRemoved());
    }

    @Test
    void heatLossClearsLitLevelForWholeSteamerStack() {
        // Losing the heat source (last 1 mB used, shovel extinguish, smoldering, block removed)
        // must clear the stale litLevel instead of keeping 4 (or 3/2/1 for upper layers).
        assertEquals(0, SteamerHeatRules.nextLitLevel(false, false, 4, false));
        assertEquals(0, SteamerHeatRules.nextLitLevel(false, false, 0, false));
        assertTrue(SteamerHeatRules.shouldClearLitLevel(false, false, 4, false));
        assertArrayEquals(new int[] {0, 0, 0, 0}, SteamerHeatRules.updateStack(new int[] {4, 3, 2, 1}, false));
        assertArrayEquals(new int[] {4, 3, 2, 1}, SteamerHeatRules.updateStack(new int[] {0, 0, 0, 0}, true));
        assertArrayEquals(new int[] {4, 3, 2, 1}, SteamerHeatRules.updateStack(new int[] {4, 3, 2, 1}, true));

        // Heated / stacked cases stay intact.
        assertEquals(4, SteamerHeatRules.nextLitLevel(true, false, 0, true));
        assertEquals(3, SteamerHeatRules.nextLitLevel(false, true, 4, true));
        assertEquals(0, SteamerHeatRules.nextLitLevel(false, true, 1, true));
        assertEquals(0, SteamerHeatRules.nextLitLevel(false, true, 4, false));
        assertFalse(SteamerHeatRules.shouldClearLitLevel(true, false, 0, true));
        assertFalse(SteamerHeatRules.shouldClearLitLevel(false, true, 4, true));
        assertTrue(SteamerHeatRules.shouldClearLitLevel(false, true, 1, true));
        assertTrue(SteamerHeatRules.shouldClearLitLevel(false, true, 4, false));

        assertTrue(SteamerHeatRules.mustInterruptCooking(false));
        assertFalse(SteamerHeatRules.mustInterruptCooking(true));
        assertFalse(SteamerHeatRules.canCook(4, false));
        assertTrue(SteamerHeatRules.canCook(4, true));
        assertFalse(SteamerHeatRules.canCook(0, true));
        assertTrue(SteamerHeatRules.isFullLowerHalf(true, false));
        assertFalse(SteamerHeatRules.isFullLowerHalf(true, true));
        assertFalse(SteamerHeatRules.isFullLowerHalf(false, false));
        assertEquals(4, SteamerHeatRules.MAX_LIT_LEVEL);
        assertTrue(SteamerHeatRules.MAX_STACK_DEPTH >= 4);
    }

    @Test
    void steamerHeatMixinClearsLitLevelAndInterruptsCooking() throws IOException {
        String mixin = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/compat/cookery/SteamerBlockEntityHeatMixin.java");
        for (String marker : List.of(
                "@Pseudo",
                "@Mixin(targets = \"com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.SteamerBlockEntity\", remap = false)",
                "implements SteamerHeatAccess",
                "@Shadow(remap = false)",
                "private int litLevel;",
                "hasHeatSource(Level level)",
                "method = \"hasHeatSource(Lnet/minecraft/world/level/Level;)Z\"",
                "method = \"updateLitLevel(Lnet/minecraft/world/level/Level;)V\"",
                "at = @At(\"RETURN\"), require = 1, allow = 1",
                "SteamerHeatRules.shouldClearLitLevel(",
                "this.litLevel = 0;",
                "method = \"cookingTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/SteamerBlockEntity;)V\"",
                "import org.spongepowered.asm.mixin.injection.Coerce;",
                "Level level, BlockPos pos, BlockState state, @Coerce Object steamer, CallbackInfo ci",
                "at = @At(\"HEAD\"), cancellable = true, require = 1, allow = 1",
                "SteamerHeatRules.mustInterruptCooking(",
                "ci.cancel();",
                "SteamerHeatRules.MAX_STACK_DEPTH")) {
            assertTrue(mixin.contains(marker), "SteamerBlockEntityHeatMixin missing " + marker);
        }
        assertFalse(mixin.contains("Level level, BlockPos pos, CallbackInfo ci"),
                "cookingTick handler must declare ALL target params (Mixin 0.8.7 rejects partial param lists)");
        String access = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/SteamerHeatAccess.java");
        for (String marker : List.of(
                "int dimblend$getLitLevel();",
                "boolean dimblend$hasOwnHeat(Level level);")) {
            assertTrue(access.contains(marker), "SteamerHeatAccess missing " + marker);
        }
        String mixinsJson = MixinSourceContractSupport.readSource("src/main/resources/dimblend_experience.mixins.json");
        assertTrue(mixinsJson.contains("\"compat.cookery.SteamerBlockEntityHeatMixin\""));
    }

    @Test
    void litAndSmolderingExtinguishInRainAndRandomTickOnlyWhenActive() {
        assertTrue(SteamerCampfireRules.shouldExtinguishInRain(true, false), "LIT must extinguish in rain");
        assertTrue(SteamerCampfireRules.shouldExtinguishInRain(false, true));
        assertTrue(SteamerCampfireRules.shouldExtinguishInRain(true, true));
        assertFalse(SteamerCampfireRules.shouldExtinguishInRain(false, false));
        assertTrue(SteamerCampfireRules.isRandomTickActive(true, false));
        assertTrue(SteamerCampfireRules.isRandomTickActive(false, true));
        assertFalse(SteamerCampfireRules.isRandomTickActive(false, false));
    }

    // ---------------------------------------------------------------- pure rules: generic fluid handler drain

    private static final class FakeWaterHandler implements IFluidHandlerItem {
        private final List<FluidStack> tanks = new ArrayList<>();
        private final int capacity;
        private final ItemStack container;
        private final boolean mismatchExecute;
        int simulateCalls;
        int targetedSimulateCalls;
        int executeCalls;
        int lastSimulateMax = -1;
        FluidStack lastTargetedSimulateRequest = FluidStack.EMPTY;
        FluidStack lastExecuteRequest = FluidStack.EMPTY;

        FakeWaterHandler(int capacity, ItemStack container, FluidStack... contents) {
            this(capacity, container, false, contents);
        }

        FakeWaterHandler(int capacity, ItemStack container, boolean mismatchExecute, FluidStack... contents) {
            this.capacity = capacity;
            this.container = container == null ? ItemStack.EMPTY : container.copy();
            this.mismatchExecute = mismatchExecute;
            for (FluidStack content : contents) {
                this.tanks.add(content == null ? FluidStack.EMPTY : content.copy());
            }
        }

        int waterInTank(int tank) {
            return this.tanks.get(tank).getAmount();
        }

        @Override
        public int getTanks() {
            return this.tanks.size();
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return this.tanks.get(tank).copy();
        }

        @Override
        public int getTankCapacity(int tank) {
            return this.capacity;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return stack != null && stack.is(Fluids.WATER);
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            if (action == FluidAction.SIMULATE) {
                this.targetedSimulateCalls++;
                this.lastTargetedSimulateRequest = resource == null ? FluidStack.EMPTY : resource.copy();
            } else {
                this.executeCalls++;
                this.lastExecuteRequest = resource == null ? FluidStack.EMPTY : resource.copy();
            }
            if (resource == null || resource.isEmpty()) {
                return FluidStack.EMPTY;
            }
            for (int tank = 0; tank < this.tanks.size(); tank++) {
                FluidStack inTank = this.tanks.get(tank);
                if (inTank.isEmpty() || !FluidStack.isSameFluidSameComponents(inTank, resource)) {
                    continue;
                }
                int amount = Math.min(resource.getAmount(), inTank.getAmount());
                if (this.mismatchExecute && action == FluidAction.EXECUTE) {
                    return inTank.copyWithAmount(Math.max(0, amount - 1));
                }
                FluidStack out = inTank.copyWithAmount(amount);
                if (action == FluidAction.EXECUTE) {
                    int remaining = inTank.getAmount() - amount;
                    this.tanks.set(tank, remaining > 0 ? inTank.copyWithAmount(remaining) : FluidStack.EMPTY);
                }
                return out;
            }
            return FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            if (action == FluidAction.SIMULATE) {
                this.simulateCalls++;
                this.lastSimulateMax = maxDrain;
            } else {
                this.executeCalls++;
                this.lastExecuteRequest = new FluidStack(Fluids.WATER, maxDrain);
            }
            for (int tank = 0; tank < this.tanks.size(); tank++) {
                FluidStack inTank = this.tanks.get(tank);
                if (inTank.isEmpty()) {
                    continue;
                }
                int amount = Math.min(maxDrain, inTank.getAmount());
                FluidStack out = inTank.copyWithAmount(amount);
                if (action == FluidAction.EXECUTE) {
                    int remaining = inTank.getAmount() - amount;
                    this.tanks.set(tank, remaining > 0 ? inTank.copyWithAmount(remaining) : FluidStack.EMPTY);
                }
                return out;
            }
            return FluidStack.EMPTY;
        }

        @Override
        public ItemStack getContainer() {
            return this.container.copy();
        }
    }

    private static FluidStack waterWithPurity(int mb, int purity) {
        FluidStack stack = new FluidStack(Fluids.WATER, mb);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.EMPTY.update(tag -> tag.putInt("Purity", purity)));
        return stack;
    }

    @Test
    void genericProbeUsesSimulateOnlyWithUncappedAmount() {
        assertEquals(SteamerCampfireGenericFill.NO_COMPONENT_PURITY,
                SteamerCampfireGenericFill.componentPurity(new FluidStack(Fluids.WATER, 1000)));
        assertEquals(1, SteamerCampfireGenericFill.componentPurity(waterWithPurity(1000, 1)));
        assertEquals(0, SteamerCampfireGenericFill.componentPurity(waterWithPurity(1000, 0)));

        FakeWaterHandler handler = new FakeWaterHandler(2000, new ItemStack(Items.BUCKET), waterWithPurity(2000, 1));
        SteamerCampfireGenericFill.Probe probe = SteamerCampfireGenericFill.probe(handler);
        assertNotNull(probe);
        assertEquals(2000, probe.amountMb(), "probe must NOT cap the simulated drain at the 1500 mB tank capacity");
        assertEquals(Integer.MAX_VALUE, handler.lastSimulateMax);
        assertEquals(1, handler.simulateCalls);
        assertEquals(0, handler.targetedSimulateCalls, "default drain already returned water; no targeted fallback needed");
        assertEquals(0, handler.executeCalls, "probing must stay simulate-only");
        assertEquals(2000, handler.waterInTank(0));

        assertNull(SteamerCampfireGenericFill.probe(null));
        assertNull(SteamerCampfireGenericFill.probe(new FakeWaterHandler(1000, ItemStack.EMPTY)));
        assertNull(SteamerCampfireGenericFill.probe(new FakeWaterHandler(1000, ItemStack.EMPTY,
                new FluidStack(Fluids.LAVA, 1000))));
    }

    @Test
    void generic2000MbContainerOnEmptyTankIsRejectedWithZeroExecute() {
        FakeWaterHandler handler = new FakeWaterHandler(2000, new ItemStack(Items.BUCKET), waterWithPurity(2000, 1));
        SteamerCampfireGenericFill.Result result = SteamerCampfireWater.attemptGenericFill(
                handler, new ItemStack(Items.BUCKET), 0, true);
        assertEquals(SteamerCampfireGenericFill.Outcome.REJECT_INSUFFICIENT_SPACE, result.outcome(),
                "2000 mB must be measured as 2000 mB and strictly rejected on a 0/1500 mB tank");
        assertEquals(2000, result.amountMb());
        assertFalse(result.executed());
        assertTrue(result.remainder().isEmpty());
        assertEquals(0, handler.executeCalls, "rejected space gate must never call EXECUTE");
        assertEquals(2000, handler.waterInTank(0), "rejected fill must leave the container untouched");
    }

    @Test
    void genericMultiTankReadsPurityFromTheSameSimulatedStackAndDrainsExactComponents() {
        // Tank 0 dirty + tank 1 clean: simulate drains tank 0 (dirty) → reject, zero EXECUTE.
        FakeWaterHandler dirtyFirst = new FakeWaterHandler(1000, new ItemStack(Items.BUCKET),
                waterWithPurity(1000, 0), waterWithPurity(1000, 1));
        SteamerCampfireGenericFill.Result dirtyResult = SteamerCampfireWater.attemptGenericFill(
                dirtyFirst, new ItemStack(Items.BUCKET), 0, true);
        assertEquals(SteamerCampfireGenericFill.Outcome.REJECT_DIRTY, dirtyResult.outcome());
        assertFalse(dirtyResult.executed());
        assertTrue(dirtyResult.remainder().isEmpty());
        assertEquals(0, dirtyFirst.executeCalls);
        assertEquals(1000, dirtyFirst.waterInTank(0));
        assertEquals(1000, dirtyFirst.waterInTank(1));

        // Tank 0 clean + tank 1 dirty: simulate drains tank 0 (clean 1000 mB, Purity=1) → accept,
        // execute drains exactly that clean component stack and never touches the dirty tank.
        FakeWaterHandler cleanFirst = new FakeWaterHandler(1000, new ItemStack(Items.GLASS_BOTTLE),
                waterWithPurity(1000, 1), waterWithPurity(1000, 0));
        SteamerCampfireGenericFill.Result cleanResult = SteamerCampfireWater.attemptGenericFill(
                cleanFirst, new ItemStack(Items.GLASS_BOTTLE), 0, true);
        assertEquals(SteamerCampfireGenericFill.Outcome.ACCEPTED, cleanResult.outcome());
        assertEquals(1000, cleanResult.amountMb());
        assertTrue(cleanResult.executed(), "server-side accepted fill must report executed=true");
        assertEquals(Items.GLASS_BOTTLE, cleanResult.remainder().getItem());
        assertEquals(1, cleanFirst.executeCalls, "accepted fill performs exactly one EXECUTE drain");
        assertEquals(1000, cleanFirst.lastExecuteRequest.getAmount());
        assertEquals(1, SteamerCampfireGenericFill.componentPurity(cleanFirst.lastExecuteRequest),
                "execute request must carry the same Purity component as the simulated stack");
        assertTrue(FluidStack.isSameFluidSameComponents(
                cleanFirst.lastExecuteRequest, waterWithPurity(1000, 1)));
        assertEquals(0, cleanFirst.waterInTank(0), "clean tank 0 was drained");
        assertEquals(1000, cleanFirst.waterInTank(1), "dirty tank 1 must stay untouched");
        assertEquals(0, SteamerCampfireGenericFill.componentPurity(cleanFirst.getFluidInTank(1)),
                "remaining water is still the dirty component stack");
    }

    @Test
    void genericRejectionsAndClientSideNeverExecute() {
        // Dirty water, space available → REJECT_DIRTY, zero EXECUTE.
        FakeWaterHandler dirty = new FakeWaterHandler(1000, new ItemStack(Items.BUCKET), waterWithPurity(1000, 0));
        assertEquals(SteamerCampfireGenericFill.Outcome.REJECT_DIRTY,
                SteamerCampfireWater.attemptGenericFill(dirty, new ItemStack(Items.BUCKET), 0, true).outcome());
        assertEquals(0, dirty.executeCalls);

        // Full tank → REJECT_FULL, zero EXECUTE.
        FakeWaterHandler full = new FakeWaterHandler(1000, new ItemStack(Items.BUCKET), waterWithPurity(250, 1));
        assertEquals(SteamerCampfireGenericFill.Outcome.REJECT_FULL,
                SteamerCampfireWater.attemptGenericFill(full, new ItemStack(Items.BUCKET), 1500, true).outcome());
        assertEquals(0, full.executeCalls);

        // 501 mB into 1000/1500 mB → REJECT_INSUFFICIENT_SPACE, zero EXECUTE.
        FakeWaterHandler bit = new FakeWaterHandler(1000, new ItemStack(Items.BUCKET), waterWithPurity(501, 1));
        assertEquals(SteamerCampfireGenericFill.Outcome.REJECT_INSUFFICIENT_SPACE,
                SteamerCampfireWater.attemptGenericFill(bit, new ItemStack(Items.BUCKET), 1000, true).outcome());
        assertEquals(0, bit.executeCalls);

        // 2000 mB on empty tank → REJECT_INSUFFICIENT_SPACE, zero EXECUTE.
        FakeWaterHandler huge = new FakeWaterHandler(2000, new ItemStack(Items.BUCKET), waterWithPurity(2000, 1));
        assertEquals(SteamerCampfireGenericFill.Outcome.REJECT_INSUFFICIENT_SPACE,
                SteamerCampfireWater.attemptGenericFill(huge, new ItemStack(Items.BUCKET), 0, true).outcome());
        assertEquals(0, huge.executeCalls);

        // Client side (allowExecute=false) for a valid fill → ACCEPTED, no container, zero EXECUTE.
        FakeWaterHandler client = new FakeWaterHandler(1000, new ItemStack(Items.GLASS_BOTTLE), waterWithPurity(1000, 1));
        SteamerCampfireGenericFill.Result clientResult = SteamerCampfireWater.attemptGenericFill(
                client, new ItemStack(Items.GLASS_BOTTLE), 0, false);
        assertEquals(SteamerCampfireGenericFill.Outcome.ACCEPTED, clientResult.outcome());
        assertFalse(clientResult.executed(), "client recognition/handling must not execute a drain");
        assertTrue(clientResult.remainder().isEmpty(), "client recognition/handling must not produce a drained container");
        assertEquals(0, client.executeCalls, "client side must never call EXECUTE");
        assertEquals(1000, client.waterInTank(0));

        // Non-water container → NOT_WATER, zero EXECUTE.
        FakeWaterHandler lava = new FakeWaterHandler(1000, new ItemStack(Items.BUCKET),
                new FluidStack(Fluids.LAVA, 1000));
        assertEquals(SteamerCampfireGenericFill.Outcome.NOT_WATER,
                SteamerCampfireWater.attemptGenericFill(lava, new ItemStack(Items.BUCKET), 0, true).outcome());
        assertEquals(0, lava.executeCalls);

        // Misbehaving handler returns a partial/wrong drain on EXECUTE → mismatch, no container.
        FakeWaterHandler mismatch = new FakeWaterHandler(1000, new ItemStack(Items.GLASS_BOTTLE), true,
                waterWithPurity(1000, 1));
        SteamerCampfireGenericFill.Result mismatchResult = SteamerCampfireWater.attemptGenericFill(
                mismatch, new ItemStack(Items.GLASS_BOTTLE), 0, true);
        assertEquals(SteamerCampfireGenericFill.Outcome.DRAIN_MISMATCH, mismatchResult.outcome());
        assertFalse(mismatchResult.executed());
        assertTrue(mismatchResult.remainder().isEmpty());
        assertEquals(1, mismatch.executeCalls);
    }

    @Test
    void genericMultiTankTargetsWaterSlotAfterNonWaterUnTargetedDrain() {
        // 前槽（槽 0）装岩浆、drain(int) 优先返回岩浆；后槽（槽 1）装 500 mB 净水（Purity=1）。
        FakeWaterHandler handler = new FakeWaterHandler(1000, new ItemStack(Items.GLASS_BOTTLE),
                new FluidStack(Fluids.LAVA, 1000), waterWithPurity(500, 1));

        SteamerCampfireGenericFill.Probe probe = SteamerCampfireGenericFill.probe(handler);
        assertNotNull(probe, "前槽非水时仍应按槽定向模拟命中后槽净水");
        assertEquals(500, probe.amountMb(), "定向模拟必须用 Integer.MAX_VALUE 测得槽 1 的完整 500 mB");
        assertEquals(1, handler.simulateCalls, "默认无定向 drain(int) 只模拟一次");
        assertEquals(1, handler.targetedSimulateCalls, "槽 0 岩浆跳过定向模拟，仅对槽 1 构造定向模拟请求");
        assertEquals(Integer.MAX_VALUE, handler.lastTargetedSimulateRequest.getAmount(),
                "定向模拟请求必须是槽内流体/组件 + Integer.MAX_VALUE，绝不截断为 1500");
        assertTrue(handler.lastTargetedSimulateRequest.is(Fluids.WATER));
        assertEquals(1, SteamerCampfireGenericFill.componentPurity(handler.lastTargetedSimulateRequest),
                "定向模拟请求必须沿用槽 1 的 Purity 组件");
        assertEquals(0, handler.executeCalls, "探测阶段零 EXECUTE");
        assertEquals(1000, handler.waterInTank(0), "槽 0 岩浆在探测后保持不变");

        SteamerCampfireGenericFill.Result result = SteamerCampfireWater.attemptGenericFill(
                handler, new ItemStack(Items.GLASS_BOTTLE), 0, true);
        assertEquals(SteamerCampfireGenericFill.Outcome.ACCEPTED, result.outcome());
        assertEquals(500, result.amountMb(), "精确排出槽 1 的 500 mB 净水");
        assertTrue(result.executed(), "服务端精确排水成功必须 executed=true");
        assertEquals(Items.GLASS_BOTTLE, result.remainder().getItem());
        assertEquals(1, handler.executeCalls, "服务端仅一次 EXECUTE");
        assertEquals(500, handler.lastExecuteRequest.getAmount());
        assertEquals(1, SteamerCampfireGenericFill.componentPurity(handler.lastExecuteRequest),
                "EXECUTE 请求必须携带与模拟一致的 Purity 组件");
        assertTrue(FluidStack.isSameFluidSameComponents(handler.lastExecuteRequest, waterWithPurity(500, 1)));
        assertEquals(0, handler.waterInTank(1), "槽 1 的 500 mB 净水已被精确排空");
        assertEquals(1000, handler.waterInTank(0), "槽 0 岩浆保持 1000 mB 不受影响");
        assertTrue(handler.getFluidInTank(0).is(Fluids.LAVA), "槽 0 仍是岩浆");

        // 前槽岩浆 + 后槽 500 mB 净水在 1200/1500 mB 水箱上：严格容不下 500 → 拒绝且零 EXECUTE。
        FakeWaterHandler noSpace = new FakeWaterHandler(1000, new ItemStack(Items.GLASS_BOTTLE),
                new FluidStack(Fluids.LAVA, 1000), waterWithPurity(500, 1));
        SteamerCampfireGenericFill.Result rejected = SteamerCampfireWater.attemptGenericFill(
                noSpace, new ItemStack(Items.GLASS_BOTTLE), 1200, true);
        assertEquals(SteamerCampfireGenericFill.Outcome.REJECT_INSUFFICIENT_SPACE, rejected.outcome());
        assertFalse(rejected.executed());
        assertEquals(0, noSpace.executeCalls, "拒绝时绝不执行 EXECUTE");
        assertEquals(1000, noSpace.waterInTank(0));
        assertEquals(500, noSpace.waterInTank(1), "拒绝后槽 1 净水原样保留");
    }

    /**
     * 模拟 NeoForge 21.1.249 的 {@code FluidHandlerItemStack.Consumable}：单件容器被完全排空后
     * 容器归零，{@code getContainer()} 返回 {@link ItemStack#EMPTY}（未排空时返回原物品）。
     */
    private static final class FakeConsumableWaterHandler implements IFluidHandlerItem {
        private final int capacity;
        private final ItemStack item;
        private FluidStack fluid;
        int executeCalls;

        FakeConsumableWaterHandler(int capacity, ItemStack item, FluidStack fluid) {
            this.capacity = capacity;
            this.item = item.copy();
            this.fluid = fluid.copy();
        }

        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return this.fluid.copy();
        }

        @Override
        public int getTankCapacity(int tank) {
            return this.capacity;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return stack != null && stack.is(Fluids.WATER);
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            if (resource == null || resource.isEmpty() || this.fluid.isEmpty()
                    || !FluidStack.isSameFluidSameComponents(this.fluid, resource)) {
                return FluidStack.EMPTY;
            }
            return this.drainInternal(Math.min(resource.getAmount(), this.fluid.getAmount()), action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            if (this.fluid.isEmpty()) {
                return FluidStack.EMPTY;
            }
            return this.drainInternal(Math.min(maxDrain, this.fluid.getAmount()), action);
        }

        private FluidStack drainInternal(int amount, FluidAction action) {
            if (amount <= 0) {
                return FluidStack.EMPTY;
            }
            FluidStack out = this.fluid.copyWithAmount(amount);
            if (action == FluidAction.EXECUTE) {
                this.executeCalls++;
                int remaining = this.fluid.getAmount() - amount;
                this.fluid = remaining > 0 ? this.fluid.copyWithAmount(remaining) : FluidStack.EMPTY;
            }
            return out;
        }

        @Override
        public ItemStack getContainer() {
            // Consumable: 完全排空后单件容器归零；否则返回装着剩余流体的原物品。
            return this.fluid.isEmpty() ? ItemStack.EMPTY : this.item.copy();
        }
    }

    @Test
    void genericConsumableContainerWithEmptyRemainderExecutesConsumesOneItemAndFillsTank() {
        FakeConsumableWaterHandler handler = new FakeConsumableWaterHandler(1000, new ItemStack(Items.GLASS_BOTTLE),
                waterWithPurity(500, 1));
        SteamerCampfireGenericFill.Result result = SteamerCampfireWater.attemptGenericFill(
                handler, new ItemStack(Items.GLASS_BOTTLE, 3), 0, true);

        assertEquals(SteamerCampfireGenericFill.Outcome.ACCEPTED, result.outcome(),
                "一次性消耗容器排空后无返还物仍是成功");
        assertTrue(result.executed(), "排液成功必须用 executed 区分于排液失败");
        assertTrue(result.remainder().isEmpty(), "Consumable 排空后 remainder 为空");
        assertEquals(500, result.amountMb());
        assertEquals(1, handler.executeCalls, "仅一次 EXECUTE 精确排空");
        assertTrue(handler.getFluidInTank(0).isEmpty(), "一次性容器已完全排空");
        assertEquals(500, SteamerCampfireRules.addedMb(0, result.amountMb()),
                "排空成功后水量应正常入槽 500 mB");

        // 堆叠 3 → 2：只消耗一件手持物，剩余 2 件保留。
        ItemStack stackOfThree = new ItemStack(Items.GLASS_BOTTLE, 3);
        ItemStack afterThree = SteamerCampfireWater.consumeHeldItemForEmptyRemainder(stackOfThree);
        assertSame(stackOfThree, afterThree, "对 held 原地 shrink");
        assertEquals(2, afterThree.getCount(), "堆叠手持物只减 1 件（3 → 2）");
        assertFalse(afterThree.isEmpty());

        // 单件 1 → 空：手持物消耗殆尽。
        ItemStack single = new ItemStack(Items.GLASS_BOTTLE, 1);
        ItemStack afterSingle = SteamerCampfireWater.consumeHeldItemForEmptyRemainder(single);
        assertSame(single, afterSingle);
        assertTrue(afterSingle.isEmpty(), "单件手持物消耗后变空（1 → 0）");
        assertEquals(0, afterSingle.getCount());

        // 客户端（allowExecute=false）：仍识别为 ACCEPTED，但 executed=false、零 EXECUTE、不消耗容器。
        FakeConsumableWaterHandler clientHandler = new FakeConsumableWaterHandler(1000,
                new ItemStack(Items.GLASS_BOTTLE), waterWithPurity(500, 1));
        SteamerCampfireGenericFill.Result clientResult = SteamerCampfireWater.attemptGenericFill(
                clientHandler, new ItemStack(Items.GLASS_BOTTLE, 3), 0, false);
        assertEquals(SteamerCampfireGenericFill.Outcome.ACCEPTED, clientResult.outcome());
        assertFalse(clientResult.executed(), "客户端仅识别，不得标记 executed");
        assertTrue(clientResult.remainder().isEmpty());
        assertEquals(0, clientHandler.executeCalls, "客户端零 EXECUTE");
        assertEquals(500, clientHandler.getFluidInTank(0).getAmount(), "客户端不排空容器");
    }

    // ---------------------------------------------------------------- pure rules: interaction guard (#2)

    @Test
    void liddedSteamerEventGuardOnlyLetsSneakEmptyHandToggleThrough() {
        String steamer = SteamerInteractionRules.COOKERY_STEAMER_BLOCK_ID;
        assertEquals("kaleidoscope_cookery:steamer", steamer);
        assertTrue(SteamerInteractionRules.shouldCancelLiddedInteraction(steamer, true, false, false),
                "open-hand click on lidded steamer blocked");
        assertTrue(SteamerInteractionRules.shouldCancelLiddedInteraction(steamer, true, true, false),
                "sneaking with food on lidded steamer blocked (must not eat)");
        assertTrue(SteamerInteractionRules.shouldCancelLiddedInteraction(steamer, true, false, true),
                "empty hand without sneaking blocked");
        assertFalse(SteamerInteractionRules.shouldCancelLiddedInteraction(steamer, true, true, true),
                "sneak + empty hand remains the vanilla lid toggle");
        assertFalse(SteamerInteractionRules.shouldCancelLiddedInteraction(steamer, false, false, false));
        for (String other : List.of("minecraft:chest", "kaleidoscope_cookery:pot",
                "kaleidoscope_cookery:stockpot", "dimblend_experience:steamer_campfire", "")) {
            assertFalse(SteamerInteractionRules.shouldCancelLiddedInteraction(other, true, false, false),
                    "non-steamer block must never be intercepted: " + other);
        }
        assertFalse(SteamerInteractionRules.shouldCancelLiddedInteraction(null, true, false, false));
        assertTrue(SteamerInteractionRules.isSteamerBlockId(steamer));
        assertFalse(SteamerInteractionRules.isSteamerBlockId("kaleidoscope_cookery:steamer_lid"));
        assertFalse(SteamerInteractionRules.isSteamerBlockId(null));
    }

    @Test
    void waterFillInterceptIsOnlyForSteamerCampfireWithRecognizedContainer() {
        assertTrue(SteamerInteractionRules.shouldInterceptWaterFill(SteamerCampfireRules.BLOCK_ID_STRING, true));
        assertFalse(SteamerInteractionRules.shouldInterceptWaterFill(SteamerCampfireRules.BLOCK_ID_STRING, false));
        assertFalse(SteamerInteractionRules.shouldInterceptWaterFill("minecraft:campfire", true));
        assertFalse(SteamerInteractionRules.shouldInterceptWaterFill("kaleidoscope_cookery:steamer", true));
        assertFalse(SteamerInteractionRules.shouldInterceptWaterFill(null, true));
    }

    @Test
    void sneakingFoodOnPotForcesBlockUseButNeverBlockItems() {
        for (String pot : List.of(
                "kaleidoscope_cookery:pot",
                "kaleidoscope_cookery:stockpot",
                "kaleidoscope_twilight:fiery_pot",
                "kaleidoscope_twilight:fiery_stockpot")) {
            assertTrue(SteamerInteractionRules.isPotBlockId(pot), pot);
            assertTrue(SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(pot, true, false, false, true),
                    pot + ": sneaking with non-block food must run PotBlock#useItemOn instead of eating");
            assertFalse(SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(pot, false, false, false, true));
            assertFalse(SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(pot, true, true, false, true));
            assertFalse(SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(pot, true, false, true, true),
                    pot + ": block items (cake, another pot) keep vanilla placement");
            assertFalse(SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(pot, true, false, false, false));
            assertFalse(SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(pot, true, false, true, false));
        }
        for (String other : List.of("minecraft:chest", "kaleidoscope_cookery:steamer",
                "dimblend_experience:steamer_campfire", "")) {
            assertFalse(SteamerInteractionRules.isPotBlockId(other), other);
            assertFalse(SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(other, true, false, false, true));
        }
        assertFalse(SteamerInteractionRules.isPotBlockId(null));
        assertFalse(SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(null, true, false, false, true));
    }

    @Test
    void interactionGuardSourceContract() throws IOException {
        String guard = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/CookwareInteractionGuard.java");
        for (String marker : List.of(
                "@EventBusSubscriber(modid = DimBlend.MODID)",
                "@SubscribeEvent(priority = EventPriority.HIGHEST)",
                "public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event)",
                "getHand()",
                "event.getItemStack()",
                "SteamerInteractionRules.shouldCancelLiddedInteraction(",
                "event.setCanceled(true)",
                "event.setCancellationResult(InteractionResult.CONSUME)",
                "SteamerInteractionRules.shouldInterceptWaterFill(",
                "SteamerCampfireWater.isRecognizedWaterContainer(held)",
                "SteamerCampfireWater.tryFill(state, level, pos, player, hand)",
                "SteamerCampfireRules.shouldConvertCampfireWithStockpot(",
                "BuiltInRegistries.ITEM.getKey(held.getItem()).toString()",
                "SteamerCampfireConversion.tryConvertAt(level, pos)",
                "player.hasInfiniteMaterials()",
                "held.shrink(1)",
                "event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide))",
                "CookwareSingleIngredientRules.isPotOrStockpotBlockId(blockId)",
                "level.getBlockEntity(pos) instanceof CookwareSingleIngredientAccess access",
                "CookwareSingleIngredientGate.shouldRejectPotRightClick(",
                "access.dimblend$getStatusForRule()",
                "access.dimblend$getInputsForRule()",
                "CookwareSingleIngredientGate.notifyInsufficientHeat(player)",
                "event.setCanceled(true)",
                "event.setCancellationResult(InteractionResult.CONSUME)",
                "SteamerInteractionRules.shouldForcePotBlockUseForSneakingFood(",
                "event.setUseBlock(TriState.TRUE)",
                "held.getItem() instanceof BlockItem",
                "held.has(DataComponents.FOOD)",
                "SteamerInteractionRules.HAS_LID_PROPERTY")) {
            assertTrue(guard.contains(marker), "CookwareInteractionGuard missing " + marker);
        }
        assertFalse(guard.contains("com.github.ysbbbbbb"), "guard must stay cookery-import free (pseudo-compat safe)");
    }

    @Test
    void steamerCampfireIsStoveLikeButNotOneOfTheFiveRealStoves() {
        assertEquals(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("dimblend_experience", "steamer_campfire"),
                StoveSmolderProperty.STEAMER_CAMPFIRE_ID);
        assertTrue(StoveSmolderProperty.isSteamerCampfireId(SteamerCampfireRules.BLOCK_ID));
        assertFalse(StoveSmolderProperty.isStoveId(SteamerCampfireRules.BLOCK_ID));
        assertEquals(5, StoveSmolderProperty.STOVE_IDS.size());
        for (var stoveId : StoveSmolderProperty.STOVE_IDS) {
            assertTrue(StoveSmolderProperty.isStoveId(stoveId));
            assertFalse(StoveSmolderProperty.isSteamerCampfireId(stoveId));
        }
    }

    // ---------------------------------------------------------------- integration source contracts

    @Test
    void stoveTrackerJadeColdSweatAndRegistrationAreExtendedForSteamerCampfire() throws IOException {
        String tracker = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/StoveFuelTracker.java");
        assertTrue(tracker.contains("StoveSmolderProperty.isLitStoveLike(chunk.getBlockState(pos))"));
        assertTrue(tracker.contains("section.maybeHas(StoveSmolderProperty::isLitStoveLike)"));
        assertTrue(tracker.contains("if (StoveSmolderProperty.isLitStoveLike(section.getBlockState(lx, ly, lz)))"));
        assertTrue(tracker.contains("StoveSmolderProperty.isStoveLike(event.getState())"));
        assertTrue(tracker.contains("!StoveSmolderProperty.isStoveLike(state) || !StoveSmolderProperty.isLit(state)"));

        String smolder = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/StoveSmolderProperty.java");
        assertTrue(smolder.contains("STEAMER_CAMPFIRE_ID"));
        assertTrue(smolder.contains("public static boolean isStoveLike(BlockState state)"));
        assertTrue(smolder.contains("public static boolean isLitStoveLike(BlockState state)"));

        String jade = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/jade/StoveFuelJadeProvider.java");
        assertTrue(jade.contains("TAG_WATER_MB = \"DimBlendSteamerWaterMb\""));
        assertTrue(jade.contains("StoveSmolderProperty.isSteamerCampfireId(id)"));
        assertTrue(jade.contains("ChatFormatting.AQUA"));
        assertTrue(jade.contains("SteamerCampfireRules.KEY_WATER"));
        assertTrue(jade.contains("SteamerCampfireRules.KEY_WATER_EMPTY"));
        assertTrue(jade.contains("SteamerCampfireBlockEntity be"));

        String coldSweat = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/coldsweat/ColdSweatHeatSources.java");
        assertTrue(coldSweat.contains("Block steamerCampfire = block(\"dimblend_experience\", \"steamer_campfire\")"));
        assertTrue(coldSweat.contains("ColdSweatHeatBlockTemps.kindled(ColdSweatHeatSources::isLit, steamerCampfire)"));
        int steamerCampfireLine = coldSweat.indexOf("block(\"dimblend_experience\", \"steamer_campfire\")");
        int registerStovesLine = coldSweat.indexOf("registerStoves(event);");
        assertTrue(registerStovesLine > 0 && steamerCampfireLine > registerStovesLine,
                "steamer campfire registers right after the five stoves (outside the _stove suffix scan)");

        String dimBlend = MixinSourceContractSupport.readSource("src/main/java/dimblend/experience/DimBlend.java");
        assertTrue(dimBlend.contains("SteamerCampfireBlocks.register(modEventBus)"));
        String items = MixinSourceContractSupport.readSource("src/main/java/dimblend/experience/item/ExperienceItems.java");
        assertTrue(items.contains("SteamerCampfireBlocks.STEAMER_CAMPFIRE_ITEM"));
    }

    @Test
    void blockEntityFluidHandlerWaterAndBlocksSourceContracts() throws IOException {
        String be = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/SteamerCampfireBlockEntity.java");
        assertTrue(be.contains("TAG_WATER_MB = \"WaterMb\""));
        assertTrue(be.contains("TAG_WATER_TICK_COUNTER = \"WaterTickCounter\""));
        assertTrue(be.contains("TAG_SOURCE_CAMPFIRE = \"SourceCampfire\""));
        assertTrue(be.contains("public static void serverTick("));
        assertTrue(be.contains("SteamerCampfireRules.tickWater("));
        assertTrue(be.contains("HAS_WATER"));
        assertTrue(be.contains("getUpdateTag(HolderLookup.Provider registries)"));
        assertTrue(be.contains("getUpdatePacket()"));
        assertTrue(be.contains("ClientboundBlockEntityDataPacket.create(this)"));
        assertFalse(be.contains("SteamerCampfireFluidHandler"), "block entity must not hold a fluid capability handler");
        assertFalse(be.contains("getFluidHandler"), "no fluid handler accessor exposed");

        assertFalse(Files.exists(Path.of(
                        "src/main/java/dimblend/experience/compat/cookery/SteamerCampfireFluidHandler.java")),
                "decision #6 option 2: obsolete pipe fluid handler class must stay removed");

        String water = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/SteamerCampfireWater.java");
        for (String marker : List.of(
                "Items.WATER_BUCKET", "Items.BUCKET", "Potions.WATER", "Items.GLASS_BOTTLE",
                "YAT_TERRACOTTA_WATER_BOWL_ID", "YAT_TERRACOTTA_BOWL_ID", "YAT_WOODEN_WATER_BOWL_ID",
                "HOT_KETTLE_ID", "MUDDY_HOT_KETTLE_ID", "HotKettleBlocks.teapotStack()",
                "Capabilities.FluidHandler.ITEM",
                "held.copyWithCount(1)",
                "SteamerCampfireGenericFill.probe(handler)",
                "resolveGenericPurity(single, probe.simulated(), handler.getTanks())",
                "SteamerCampfireGenericFill.attempt(",
                "SteamerCampfireGenericFill.componentPurity(simulated)",
                "ItemStack.isSameItemSameComponents(resultContainer, held)",
                "isRecognizedWaterContainer(ItemStack held)",
                "DirtyWaterCompat.purityAvailable()", "WaterItemPurity.read(held)",
                "TeapotWaterPurityBridge.extractInputWaterPurity(held)",
                "TeapotWaterPurityBridge.extractWaterPurityFromStackOrFluid(held, fluid)",
                "TeapotWaterPurityBridge.extractFluidPurity(fluid)",
                "SteamerCampfireRules.decideFill(",
                "SteamerCampfireRules.KEY_TOO_DIRTY",
                "player.displayClientMessage(Component.translatable(SteamerCampfireRules.KEY_TOO_DIRTY), true)",
                "player.isCreative()",
                "ItemUtils.createFilledResult(held, player, emptyContainer, true)",
                "SoundEvents.BUCKET_EMPTY")) {
            assertTrue(water.contains(marker), "SteamerCampfireWater missing " + marker);
        }
        // Recognition/probe is simulate-only: the water glue must contain no EXECUTE drain at all.
        assertFalse(water.contains("FluidUtil.getFluidContained"), "probe must simulate the handler, not FluidUtil");
        assertFalse(water.contains("FluidAction.EXECUTE"), "EXECUTE lives only in SteamerCampfireGenericFill.attempt");
        // Space rejection must stay silent (CONSUME-like) and never spill a water block.
        assertTrue(water.contains("if (decision != SteamerCampfireRules.FillDecision.ACCEPT)"));
        assertFalse(water.contains("level.placeLiquid"), "no water placed into the world on rejection");
        assertFalse(water.contains("level.setBlock"), "no water block spill");

        String genericFill = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/SteamerCampfireGenericFill.java");
        for (String marker : List.of(
                "handler.drain(Integer.MAX_VALUE, IFluidHandler.FluidAction.SIMULATE)",
                "handler.drain(simulated.copy(), IFluidHandler.FluidAction.EXECUTE)",
                "FluidStack.isSameFluidSameComponents(drained, simulated) && drained.getAmount() == simulated.getAmount()",
                "handler.getContainer()",
                "SteamerCampfireRules.decideFill(currentWaterMb, probe.amountMb(), purity)",
                "if (outcome != Outcome.ACCEPTED)",
                "if (!allowExecute)")) {
            assertTrue(genericFill.contains(marker), "SteamerCampfireGenericFill missing " + marker);
        }
        assertFalse(genericFill.contains("MAX_WATER_MB"), "generic probe must not cap at the 1500 mB tank capacity");
        assertFalse(genericFill.contains("FluidUtil.getFluidContained"), "generic probe simulates the handler directly");

        String blocks = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/SteamerCampfireBlocks.java");
        assertTrue(blocks.contains("registerBlock(\n            \"steamer_campfire\"") || blocks.contains("\"steamer_campfire\""));
        assertTrue(blocks.contains("BlockEntityType.Builder.of(SteamerCampfireBlockEntity::new, STEAMER_CAMPFIRE.get())"));
        assertFalse(blocks.contains("Capabilities"), "decision #6 option 2: no capability registration at all");
        assertFalse(blocks.contains("Capabilities.FluidHandler.BLOCK"), "no block fluid handler capability");
        assertFalse(blocks.contains("registerCapabilities"), "no RegisterCapabilitiesEvent listener");
        assertFalse(blocks.contains("getFluidHandler"), "capability must not touch any fluid handler");
        assertFalse(blocks.contains("SteamerCampfireFluidHandler"), "handler stays unregistered/dead");
    }

    @Test
    void steamerCampfireBlockSourceContract() throws IOException {
        String block = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/SteamerCampfireBlock.java");
        assertTrue(block.contains("public class SteamerCampfireBlock extends BaseEntityBlock"));
        assertFalse(block.contains("extends CampfireBlock"), "must not extend vanilla CampfireBlock");
        assertFalse(block.contains("entityInside"), "no vanilla campfire entity burning");
        assertFalse(block.contains("#minecraft:campfires"), "not added to the campfire tag");
        int firstFullCube = block.indexOf("return Shapes.block();");
        int secondFullCube = block.indexOf("return Shapes.block();", firstFullCube + 1);
        assertTrue(firstFullCube > 0 && secondFullCube > firstFullCube,
                "getShape + getCollisionShape must both be a full 16x16x16 cube");
        assertTrue(block.contains("getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context)"));
        assertTrue(block.contains("getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context)"));
        assertTrue(block.contains("public static final BooleanProperty HAS_WATER"));
        assertTrue(block.contains("public static final BooleanProperty SMOLDERING = StoveSmolderProperty.SMOLDERING"));
        assertTrue(block.contains("randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random)"));
        assertTrue(block.contains("level.isRainingAt(pos.above())"));
        assertTrue(block.contains("isWaterAt(pos.above())"));
        assertTrue(block.contains("StoveSmolderProperty.toExtinguished("));
        assertTrue(block.contains("StoveFuelTracker.clearFuel("));
        assertTrue(block.contains("protected boolean isRandomlyTicking(BlockState state)"));
        assertTrue(block.contains("SteamerCampfireRules.isRandomTickActive("));
        assertTrue(block.contains("SteamerCampfireRules.shouldExtinguishInRain("));
        assertTrue(block.contains("private static boolean isRainOrWaterAbove(ServerLevel level, BlockPos pos)"));
        assertTrue(block.contains("return extinguished;"));
        assertTrue(block.contains(".noOcclusion()"));
        assertTrue(block.contains("getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos)"));
        assertTrue(block.contains("return Shapes.empty();"));
        assertFalse(block.contains("protected List<ItemStack> getDrops("),
                "break drops must come from loot_table/blocks/steamer_campfire.json via vanilla getDrops");
        assertFalse(block.contains("getDrops("), "no getDrops override: loot table must be evaluated");
        assertFalse(block.contains("dropsFor("), "dropsFor helper must stay removed");
        assertFalse(block.contains("hasSilkTouch"), "silk touch handled by loot table JSON only");
        assertFalse(block.contains("LootParams"), "no manual loot builder in block code");
        assertFalse(block.contains("Enchantments.SILK_TOUCH"), "silk touch handled by loot table JSON only");
        // Ignition, tool actions, projectile ignition, dynamic light and break-revert hooks.
        assertTrue(block.contains("public BlockState getToolModifiedState(BlockState state, UseOnContext context, ItemAbility itemAbility, boolean simulate)"));
        assertTrue(block.contains("ItemAbilities.FIRESTARTER_LIGHT"));
        assertTrue(block.contains("ItemAbilities.SHOVEL_DOUSE"));
        assertTrue(block.contains("StoveSmolderProperty.toSmoldering(state)"));
        assertTrue(block.contains("StoveSmolderProperty.toExtinguished(state)"));
        assertTrue(block.contains("StoveFuelTracker.clearFuel(serverLevel, context.getClickedPos())"));
        assertTrue(block.contains("protected void onProjectileHit(Level level, BlockState state, BlockHitResult hit, Projectile projectile)"));
        assertTrue(block.contains("projectile.isOnFire()"));
        assertTrue(block.contains("projectile.mayInteract(level, hit.getBlockPos())"));
        assertTrue(block.contains("Block.UPDATE_ALL_IMMEDIATE"));
        assertTrue(block.contains("public boolean hasDynamicLightEmission(BlockState state)"));
        assertTrue(block.contains("super.hasDynamicLightEmission(state)"));
        assertTrue(block.contains("public boolean onDestroyedByPlayer("));
        assertFalse(block.contains("playerWillDestroy("),
                "vanilla destroyBlock already calls playerWillDestroy; must not fire destroy particles/sounds twice");
        assertTrue(block.contains("Blocks.CAMPFIRE.defaultBlockState()"));
        assertTrue(block.contains("BlockStateProperties.WATERLOGGED, fluid.getType() == Fluids.WATER"));
        assertTrue(block.contains("level.isClientSide() ? Block.UPDATE_ALL_IMMEDIATE : Block.UPDATE_ALL"),
                "client needs immediate local revert while server uses UPDATE_ALL");
        assertTrue(block.contains("protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston)"));
        assertTrue(block.contains("!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel"));
        int onRemoveIndex = block.indexOf("protected void onRemove(");
        int onRemoveClear = block.indexOf("StoveFuelTracker.clearFuel(serverLevel, pos);", onRemoveIndex);
        int onRemoveSuper = block.indexOf("super.onRemove(state, level, pos, newState, movedByPiston);", onRemoveIndex);
        assertTrue(onRemoveClear > onRemoveIndex && onRemoveSuper > onRemoveClear,
                "onRemove must clear fuel synchronously before super.onRemove");
        assertTrue(block.contains("public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state)"));
        assertTrue(block.contains("SteamerCampfireRules.shouldRestoreCampfireOnSteamerRemoved()"));
        assertTrue(block.contains("SteamerCampfireRules.COOKERY_STEAMER_ID"));
        assertFalse(block.contains("Blocks.SOUL_CAMPFIRE"),
                "decision #3: restored state only ever uses plain minecraft:campfire");
        assertFalse(block.contains("isSoulCampfire"), "soul campfire special-casing removed");
        assertTrue(block.contains("StoveSmolderProperty.spawnSmolderingParticles(level, pos, random)"));
        assertTrue(block.contains("ParticleTypes.FLAME"));
        assertTrue(block.contains("SoundEvents.CAMPFIRE_CRACKLE"));
        assertTrue(block.contains("ChatFormatting.GRAY"));
        assertTrue(block.contains("TOOLTIP_KEY = \"tooltip.dimblend_experience.steamer.campfire_water\""));
        // useItemOn order: active stove use → water filling → ignition.
        int activeUse = block.indexOf("StoveInteractionHelper.tryHandleActiveStoveUse");
        int waterFill = block.indexOf("SteamerCampfireWater.tryFill");
        int ignite = block.indexOf("SteamerCampfireIgnition.tryIgnite");
        assertTrue(activeUse > 0 && waterFill > activeUse && ignite > waterFill,
                "useItemOn must handle active stove use, then water, then ignition");
    }

    @Test
    void ignitionAndConversionSourceContracts() throws IOException {
        String ignition = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/SteamerCampfireIgnition.java");
        for (String marker : List.of(
                "kaleidoscope_cookery:lit_stove", "StoveSlimeIgnition.isSlimeIgniter(held)",
                "LighterParity.isLighter(held)", "LighterParity.isLitLighter(held, level)",
                "Items.FLINT_AND_STEEL", "Items.FIRE_CHARGE",
                "SoundEvents.FIRECHARGE_USE", "SoundEvents.FLINTANDSTEEL_USE",
                "LighterParity.consumeIgniteFuel(held, level, player)",
                "player.hasInfiniteMaterials()",
                "LivingEntity.getSlotForHand(hand)", "StoveSlimeIgnition.onSlimeIgnited(player)",
                "StoveSmolderProperty.toSmoldering(state)", "held.shrink(1)",
                "StoveSmolderProperty.isSmoldering(state)", "StoveSmolderProperty.isLit(state)")) {
            assertTrue(ignition.contains(marker), "SteamerCampfireIgnition missing " + marker);
        }
        assertFalse(ignition.contains("ignition_stove"),
                "the real cookery tag for lit stoves is kaleidoscope_cookery:lit_stove");
        assertFalse(ignition.contains("player.isCreative()"),
                "creative bypass must use player.hasInfiniteMaterials()");

        String conversion = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/SteamerCampfireConversion.java");
        for (String marker : List.of(
                "public static boolean tryConvertAt(Level level, BlockPos campfirePos)",
                "Containers.dropContents(serverLevel, campfirePos, campfire.getItems())",
                "CampfireBlockEntity", "BlockStateProperties.HORIZONTAL_FACING",
                "SteamerCampfireBlock.LIT, Boolean.FALSE", "SteamerCampfireBlock.SMOLDERING, Boolean.FALSE",
                "SteamerCampfireBlock.HAS_WATER, Boolean.FALSE",
                "be.setSourceCampfireId(sourceId)",
                "boolean wasLit = below.hasProperty(BlockStateProperties.LIT)",
                "below.getValue(BlockStateProperties.LIT)",
                "SoundEvents.METAL_PLACE", "SoundEvents.WOOD_PLACE",
                "SoundEvents.FIRE_EXTINGUISH", "ParticleTypes.SMOKE",
                "SoundEvents.LANTERN_PLACE", "if (wasLit) {")) {
            assertTrue(conversion.contains(marker), "SteamerCampfireConversion missing " + marker);
        }
        int wasLitCheck = conversion.indexOf("boolean wasLit = below.hasProperty(BlockStateProperties.LIT)");
        int extinguishSound = conversion.indexOf("SoundEvents.FIRE_EXTINGUISH");
        int lanternPlace = conversion.indexOf("SoundEvents.LANTERN_PLACE");
        assertTrue(wasLitCheck > 0 && extinguishSound > wasLitCheck && lanternPlace > extinguishSound,
                "lit campfire plays FIRE_EXTINGUISH + smoke; already-extinguished plays LANTERN_PLACE instead");
        assertFalse(conversion.contains("tryConvertBelow"), "dead legacy conversion entry point must stay removed");
        assertFalse(conversion.contains("shouldConvertBelowCampfire"), "dead steamer-placement rule must stay removed");
        assertFalse(conversion.contains("SteamerBlockCampfireConversionMixin"), "stale mixin Javadoc must stay removed");
        String rules = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/SteamerCampfireRules.java");
        assertFalse(rules.contains("shouldConvertBelowCampfire"), "dead steamer-placement rule must stay removed");
        assertFalse(rules.contains("SteamerBlockCampfireConversionMixin"), "stale mixin Javadoc must stay removed");

        String noBaseMixin = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/compat/cookery/SteamerBlockNoBaseMixin.java");
        String noBaseStripped = MixinSourceContractSupport.stripComments(noBaseMixin);
        assertTrue(noBaseStripped.contains("@Pseudo"));
        assertTrue(noBaseStripped.contains(
                "@Mixin(targets = \"com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock\", remap = false)"));
        assertTrue(noBaseStripped.contains(
                "method = \"shouldHasBase(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;)Z\""));
        assertTrue(noBaseStripped.contains("@At(\"HEAD\"), cancellable = true, require = 1, allow = 1"));
        assertTrue(noBaseStripped.contains(
                "private void dimblend$suppressBaseModel(CallbackInfoReturnable<Boolean> cir)"));
        assertTrue(noBaseStripped.contains("cir.setReturnValue(false)"));
        assertFalse(noBaseStripped.contains(" static "), "mixin handler must be a private instance method");
        assertEquals(List.of(), MixinSourceContractSupport.findInjectCallbackProblems(noBaseStripped));

        JsonObject mixins = JsonParser.parseString(MixinSourceContractSupport.readSource(
                "src/main/resources/dimblend_experience.mixins.json")).getAsJsonObject();
        List<String> common = new ArrayList<>();
        mixins.getAsJsonArray("mixins").forEach(e -> common.add(e.getAsString()));
        List<String> client = new ArrayList<>();
        mixins.getAsJsonArray("client").forEach(e -> client.add(e.getAsString()));
        assertFalse(common.contains("compat.cookery.SteamerBlockCampfireConversionMixin"),
                "old steamer-placement conversion mixin must be unregistered");
        assertFalse(client.contains("compat.cookery.SteamerBlockCampfireConversionMixin"));
        assertEquals(1, common.stream().filter("compat.cookery.SteamerBlockNoBaseMixin"::equals).count(),
                "SteamerBlockNoBaseMixin must be registered exactly once in the common mixins list");
        assertFalse(client.contains("compat.cookery.SteamerBlockNoBaseMixin"),
                "SteamerBlockNoBaseMixin must not be client-only");

        String plugin = MixinSourceContractSupport.stripComments(MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java"));
        assertFalse(plugin.contains(".compat.cookery.SteamerBlockCampfireConversionMixin"),
                "plugin must drop the old conversion gate");
        assertTrue(plugin.contains(".compat.cookery.SteamerBlockNoBaseMixin"),
                "plugin must gate SteamerBlockNoBaseMixin");
        assertTrue(plugin.contains("classPresent(\"com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock\")"));
        String noBaseGate = "if (mixinClassName.endsWith(\".compat.cookery.SteamerBlockNoBaseMixin\")) { "
                + "return isLoaded(\"kaleidoscope_cookery\") "
                + "&& classPresent(\"com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock\"); }";
        String pluginCompact = plugin.replaceAll("\\s+", " ");
        assertTrue(pluginCompact.contains(noBaseGate),
                "plugin must gate SteamerBlockNoBaseMixin on kaleidoscope_cookery + SteamerBlock bytecode presence");
        int lidGate = pluginCompact.indexOf(".compat.cookery.SteamerBlockLidLockMixin");
        int noBaseGateIndex = pluginCompact.indexOf(".compat.cookery.SteamerBlockNoBaseMixin");
        int fallbackGate = pluginCompact.indexOf("if (mixinClassName.contains(\".compat.cookery.\"))");
        assertTrue(lidGate >= 0 && noBaseGateIndex > lidGate && fallbackGate > noBaseGateIndex,
                "both steamer mixin gates must sit before the .compat.cookery. fallback gate");
    }

    // ---------------------------------------------------------------- resources

    private static InputStream open(String path) {
        return SteamerCampfireRulesTest.class.getResourceAsStream(path);
    }

    private static JsonObject readJson(String path) {
        try (InputStream stream = open(path)) {
            assertNotNull(stream, "missing resource " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, UTF_8)).getAsJsonObject();
        } catch (IOException failure) {
            throw new AssertionError("failed reading " + path, failure);
        }
    }

    private static BufferedImage readPng(String path) {
        try (InputStream stream = open(path)) {
            assertNotNull(stream, "missing texture " + path);
            BufferedImage image = javax.imageio.ImageIO.read(stream);
            assertNotNull(image, "not a decodable PNG: " + path);
            return image;
        } catch (IOException failure) {
            throw new AssertionError("failed reading texture " + path, failure);
        }
    }

    private static final List<String> TEXTURES = List.of(
            "steamer_campfire_log_smoldering",
            "steamer_campfire_water");

    private static final List<String> MODELS = List.of(
            "steamer_campfire_extinguished_dry",
            "steamer_campfire_extinguished_wet",
            "steamer_campfire_lit_dry",
            "steamer_campfire_lit_wet",
            "steamer_campfire_smoldering_dry",
            "steamer_campfire_smoldering_wet");

    private static final String LOG_TEX = "minecraft:block/campfire_log";
    private static final String LIT_LOG_TEX = "minecraft:block/campfire_log_lit";
    private static final String FIRE_TEX = "minecraft:block/campfire_fire";
    private static final String SMOLDERING_LOG_TEX = "dimblend_experience:block/steamer_campfire_log_smoldering";
    private static final String WATER_TEX = "dimblend_experience:block/steamer_campfire_water";
    private static final String STOCKPOT_TEX = "kaleidoscope_cookery:block/stockpot";
    private static final String STOCKPOT_BASE_TEX = "kaleidoscope_cookery:block/stockpot_base";
    private static final String POT_TOP_TEX = "kaleidoscope_cookery:block/pot_top";

    @Test
    void twoNewPixelArtTexturesExistAsStatic16x16Pngs() {
        for (String name : TEXTURES) {
            String path = ASSETS + "textures/block/" + name + ".png";
            BufferedImage image = readPng(path);
            assertEquals(16, image.getWidth(), path + " width");
            assertEquals(16, image.getHeight(), path + " height");
            assertNull(open(path + ".mcmeta"), path + " must stay static");
        }
    }

    @Test
    void smolderingLogTextureRecolorsVanillaLitSlotsToDarkRedEmbersWithExpansion() {
        BufferedImage smoldering = readPng(ASSETS + "textures/block/steamer_campfire_log_smoldering.png");
        int[] emberPalette = {0xA13A2A, 0x7A2A22, 0x5C1F1A, 0x3E1512, 0x2A0D0A};
        int[] emberPaletteCounts = new int[emberPalette.length];
        int emberPixels = 0;
        int brightFire = 0;
        int woodPixels = 0;
        int slatePixels = 0;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int rgb = smoldering.getRGB(x, y) & 0xFFFFFF;
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                boolean ember = false;
                for (int i = 0; i < emberPalette.length; i++) {
                    if (rgb == emberPalette[i]) {
                        emberPaletteCounts[i]++;
                        ember = true;
                        break;
                    }
                }
                if (ember) {
                    emberPixels++;
                }
                if (r >= 200 && g >= 120) {
                    brightFire++;
                }
                if (rgb == 0x917142 || rgb == 0x987849 || rgb == 0x745A36 || rgb == 0x5F4A2B) {
                    woodPixels++;
                }
                if (b > r + 8) {
                    slatePixels++;
                }
            }
        }
        // 81 vanilla lit-slot pixels recoloured + 74 one-pixel left/right/down expansion pixels = 155.
        assertTrue(emberPixels >= 150 && emberPixels <= 200,
                "expected ~155 dark-red ember pixels (core + 1px left/right/down expansion), got " + emberPixels);
        for (int i = 0; i < emberPalette.length; i++) {
            assertTrue(emberPaletteCounts[i] > 0, "missing ember palette colour #" + Integer.toHexString(emberPalette[i]));
        }
        assertEquals(0, brightFire, "smoldering log must not contain bright orange/yellow fire pixels");
        assertTrue(woodPixels >= 30, "vanilla wood texture must be preserved, got " + woodPixels + " wood pixels");
        assertTrue(slatePixels >= 30, "vanilla slate/charcoal bed must be preserved, got " + slatePixels + " slate pixels");
    }

    @Test
    void waterPanTextureIsStaticLightBlueWater() {
        BufferedImage water = readPng(ASSETS + "textures/block/steamer_campfire_water.png");
        int blueDominant = 0;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int rgb = water.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int b = rgb & 0xFF;
                if (b > r + 25) {
                    blueDominant++;
                }
            }
        }
        assertTrue(blueDominant >= 240, "water pan must be light-blue water across the tile, got " + blueDominant);
    }

    private static final List<String> EXPECTED_LOG_BED_BOXES = List.of(
            // 4 full-span vanilla-pattern campfire logs rotated 90° around Y
            "[0,0,1]->[16,4,5]",
            "[0,0,11]->[16,4,15]",
            "[1,3,0]->[5,7,16]",
            "[11,3,0]->[15,7,16]",
            // 6x6 ash/ember bed in the center
            "[5,0,5]->[11,1,11]");

    private static final List<String> EXPECTED_STOCKPOT_BOXES = List.of(
            // cookery stockpot.json's 11 elements shifted +9 on Y; both handles offset down to
            // 13.99..15.99 so their top/bottom faces never share a Y plane with rim 14.0 / 16.0.
            "[2,9,2]->[14,11,14]",
            "[2,11,2]->[4,15,14]",
            "[12,11,2]->[14,15,14]",
            "[4,11,12]->[12,15,14]",
            "[4,11,2]->[12,15,4]",
            "[1,14,13]->[15,16,15]",
            "[1,14,1]->[15,16,3]",
            "[1,14,3]->[3,16,13]",
            "[13,14,3]->[15,16,13]",
            "[14,13.99,6]->[16,15.99,10]",
            "[0,13.99,6]->[2,15.99,10]");

    private static final Path REAL_COOKERY_JAR =
            Path.of("E:\\misc\\TrainTripWorld\\mods\\[森罗物语：厨房] kaleidoscopecookery-1.4.1-neoforge+mc1.21.1.jar");

    private static List<Integer> vec(JsonObject element, String key) {
        JsonArray arr = element.getAsJsonArray(key);
        return List.of(arr.get(0).getAsInt(), arr.get(1).getAsInt(), arr.get(2).getAsInt());
    }

    private static String boxKey(JsonObject element) {
        return element.getAsJsonArray("from").toString() + "->" + element.getAsJsonArray("to").toString();
    }

    private static Set<String> faceTextures(JsonObject element) {
        Set<String> result = new HashSet<>();
        JsonObject faces = element.getAsJsonObject("faces");
        for (String faceName : faces.keySet()) {
            result.add(faces.getAsJsonObject(faceName).get("texture").getAsString());
        }
        return result;
    }

    @Test
    void sixStockpotCampfireModelsRebuildFromVanillaLogsAndCookeryStockpot() {
        Map<String, Integer> expectedElementCounts = Map.of(
                "steamer_campfire_extinguished_dry", 17,
                "steamer_campfire_extinguished_wet", 18,
                "steamer_campfire_lit_dry", 19,
                "steamer_campfire_lit_wet", 20,
                "steamer_campfire_smoldering_dry", 17,
                "steamer_campfire_smoldering_wet", 18);
        for (String modelName : MODELS) {
            JsonObject model = readJson(ASSETS + "models/block/" + modelName + ".json");
            String raw = model.toString();
            assertFalse(raw.contains("cobblestone"), modelName + " must not reference cobblestone");
            assertFalse(raw.contains("#stone"), modelName + " must not reference #stone");
            assertEquals("minecraft:block/block", model.get("parent").getAsString(), modelName);
            assertEquals("minecraft:cutout", model.get("render_type").getAsString(), modelName + " render_type");
            boolean wet = modelName.endsWith("_wet");
            boolean smoldering = modelName.contains("_smoldering_");
            boolean lit = modelName.contains("_lit_");
            boolean extinguished = modelName.contains("_extinguished_");

            JsonObject textures = model.getAsJsonObject("textures");
            assertEquals(POT_TOP_TEX, textures.get("particle").getAsString(), modelName + " particle");
            assertEquals(LOG_TEX, textures.get("log").getAsString(), modelName + " log");
            assertEquals(STOCKPOT_TEX, textures.get("stockpot").getAsString(), modelName + " stockpot");
            assertEquals(STOCKPOT_BASE_TEX, textures.get("stockpot_base").getAsString(), modelName + " stockpot_base");
            if (lit) {
                assertEquals(LIT_LOG_TEX, textures.get("lit_log").getAsString(), modelName + " lit_log");
                assertEquals(FIRE_TEX, textures.get("fire").getAsString(), modelName + " fire");
            } else if (smoldering) {
                assertEquals(SMOLDERING_LOG_TEX, textures.get("lit_log").getAsString(), modelName + " lit_log");
                assertFalse(textures.has("fire"), modelName + " smoldering must not have a fire texture");
            } else {
                assertFalse(textures.has("lit_log"), modelName + " extinguished must not have lit_log");
                assertFalse(textures.has("fire"), modelName + " extinguished must not have fire");
            }
            if (wet) {
                assertEquals(WATER_TEX, textures.get("water").getAsString(), modelName + " water");
                assertTrue(raw.contains("#water"), modelName + " wet must use #water");
            } else {
                assertFalse(textures.has("water"), modelName + " dry must not have water texture");
                assertFalse(raw.contains("#water"), modelName + " dry must not reference #water");
            }

            JsonArray elements = model.getAsJsonArray("elements");
            assertEquals(expectedElementCounts.get(modelName).intValue(), elements.size(), modelName + " element count");

            List<String> logsAndBed = new ArrayList<>();
            List<String> stockpotBoxes = new ArrayList<>();
            List<JsonObject> grates = new ArrayList<>();
            List<JsonObject> firePlanes = new ArrayList<>();
            List<JsonObject> waterSurfaces = new ArrayList<>();
            boolean hasLogFace = false;
            boolean hasLitLogFace = false;
            for (int i = 0; i < elements.size(); i++) {
                JsonObject element = elements.get(i).getAsJsonObject();
                String key = boxKey(element);
                Set<String> tex = faceTextures(element);
                JsonObject faces = element.getAsJsonObject("faces");

                // Whole model stays inside the 0..16 unit cube; stockpot handles clamp at 16.0.
                List<Double> from = vecD(element, "from");
                List<Double> to = vecD(element, "to");
                for (int axis = 0; axis < 3; axis++) {
                    assertTrue(from.get(axis) >= 0.0 && from.get(axis) <= 16.0,
                            modelName + " element " + i + " from out of bounds: " + key);
                    assertTrue(to.get(axis) >= 0.0 && to.get(axis) <= 16.0,
                            modelName + " element " + i + " to out of bounds: " + key);
                    assertTrue(from.get(axis) <= to.get(axis),
                            modelName + " element " + i + " inverted bounds: " + key);
                }

                if (tex.equals(Set.of("#stockpot"))) {
                    assertEquals(6, faces.size(), modelName + " stockpot element must render all 6 faces: " + key);
                    stockpotBoxes.add(key);
                } else if (tex.equals(Set.of("#stockpot_base"))) {
                    assertEquals(6, faces.size(), modelName + " grate must render all 6 faces: " + key);
                    grates.add(element);
                } else if (tex.equals(Set.of("#fire"))) {
                    assertEquals(2, faces.size(),
                            modelName + " fire plane uses 2 crossed quads: " + key + " " + faces.keySet());
                    firePlanes.add(element);
                } else if (tex.equals(Set.of("#water"))) {
                    assertEquals(6, faces.size(), modelName + " water surface must render all 6 faces: " + key);
                    waterSurfaces.add(element);
                } else if (i < EXPECTED_LOG_BED_BOXES.size()) {
                    // Logs are 6-face boxes; the 6x6 ember bed keeps 4 side faces (vanilla campfire pattern).
                    assertEquals(i == 4 ? 4 : 6, faces.size(), modelName + " log/bed " + i + " face count: " + key);
                    assertEquals(EXPECTED_LOG_BED_BOXES.get(i), key, modelName + " log/bed " + i + " geometry");
                    assertTrue(tex.contains("#log"), modelName + " log/bed " + i + " must use #log");
                    assertTrue(Set.of("#log", "#lit_log").containsAll(tex),
                            modelName + " log/bed " + i + " may only use #log / #lit_log, got " + tex);
                    if (extinguished) {
                        assertEquals(Set.of("#log"), tex, modelName + " extinguished log/bed must stay cold");
                    }
                    if (i == 0 || i == 1) {
                        // Lower X-axis log (dx=16, dz=4): rotation=0 maps U→X, V→Z.
                        for (String face : List.of("up", "down")) {
                            assertUv(faces, face, 0, 0, 16, 4);
                            assertFalse(faces.getAsJsonObject(face).has("rotation"),
                                    modelName + " X-axis log " + i + " " + face
                                            + " must omit rotation so U maps along X (16x4, no stretch)");
                        }
                        assertFaceUvSize(modelName, faces, "north", 16, 4);
                        assertFaceUvSize(modelName, faces, "south", 16, 4);
                        assertFaceUvSize(modelName, faces, "east", 4, 4);
                        assertFaceUvSize(modelName, faces, "west", 4, 4);
                    } else if (i == 2 || i == 3) {
                        // Upper Z-axis log (dx=4, dz=16): rotation=90 maps U→Z, V→X.
                        for (String face : List.of("up", "down")) {
                            assertUv(faces, face, 0, 0, 16, 4);
                            JsonObject faceJson = faces.getAsJsonObject(face);
                            assertTrue(faceJson.has("rotation"), modelName + " Z-axis log " + i + " " + face + " needs rotation");
                            assertEquals(90, faceJson.get("rotation").getAsInt(),
                                    modelName + " Z-axis log " + i + " " + face
                                            + " must use rotation=90 so U maps along Z (16x4, no stretch)");
                        }
                        assertFaceUvSize(modelName, faces, "north", 4, 4);
                        assertFaceUvSize(modelName, faces, "south", 4, 4);
                        assertFaceUvSize(modelName, faces, "east", 16, 4);
                        assertFaceUvSize(modelName, faces, "west", 16, 4);
                    } else {
                        // 6x6 ember bed: 6x6 top/bottom and 6x1 sides.
                        assertFaceUvSize(modelName, faces, "up", 6, 6);
                        assertFaceUvSize(modelName, faces, "down", 6, 6);
                        assertFaceUvSize(modelName, faces, "east", 6, 1);
                        assertFaceUvSize(modelName, faces, "west", 6, 1);
                    }
                    hasLogFace |= tex.contains("#log");
                    hasLitLogFace |= tex.contains("#lit_log");
                    logsAndBed.add(key);
                } else {
                    throw new AssertionError(modelName + " unexpected element " + i + ": " + key + " " + tex);
                }
            }

            // 4 full-span vanilla-pattern campfire logs + 6x6 ash/ember bed.
            assertEquals(EXPECTED_LOG_BED_BOXES, logsAndBed, modelName + " vanilla log + ember bed geometry");
            // Iron grate (y=7..9) textured with stockpot_base.json's grate UVs.
            assertEquals(1, grates.size(), modelName + " exactly one iron grate");
            JsonObject grate = grates.get(0);
            assertEquals("[0,7,0.5]->[16,9,15.5]", boxKey(grate), modelName + " iron grate bounds");
            JsonObject grateFaces = grate.getAsJsonObject("faces");
            assertUv(grateFaces, "north", 7, 6, 16, 7);
            assertUv(grateFaces, "south", 7, 6, 16, 7);
            assertUv(grateFaces, "east", 8, 6, 16, 7);
            assertUv(grateFaces, "west", 8, 6, 16, 7);
            assertUv(grateFaces, "up", 7, 8, 16, 16);
            assertUv(grateFaces, "down", 7, 8, 16, 16);
            // Cookery stockpot.json shifted +9 on Y; handles offset to 13.99..15.99.
            assertEquals(EXPECTED_STOCKPOT_BOXES, stockpotBoxes, modelName + " shifted cookery stockpot geometry");

            assertTrue(hasLogFace, modelName + " must keep #log faces");
            if (extinguished) {
                assertFalse(hasLitLogFace, modelName + " extinguished logs must not glow");
                assertTrue(firePlanes.isEmpty(), modelName + " extinguished must have no fire planes");
            } else {
                assertTrue(hasLitLogFace, modelName + " lit/smoldering logs must use #lit_log glow slots");
            }
            if (lit) {
                assertEquals(2, firePlanes.size(), modelName + " lit must have the 2 trimmed fire planes");
                assertEquals("[0.8,1,8]->[15.2,9,8]", boxKey(firePlanes.get(0)), modelName + " fire plane 1");
                assertEquals("[8,1,0.8]->[8,9,15.2]", boxKey(firePlanes.get(1)), modelName + " fire plane 2");
                assertEquals(Set.of("north", "south"),
                        firePlanes.get(0).getAsJsonObject("faces").keySet(), modelName + " fire plane 1 faces");
                assertEquals(Set.of("east", "west"),
                        firePlanes.get(1).getAsJsonObject("faces").keySet(), modelName + " fire plane 2 faces");
                for (JsonObject plane : firePlanes) {
                    assertEquals(1.0, vecD(plane, "from").get(1), 1e-9, modelName + " fire plane bottom y=1");
                    assertEquals(9.0, vecD(plane, "to").get(1), 1e-9, modelName + " fire plane trimmed below grate");
                    JsonObject rotation = plane.getAsJsonObject("rotation");
                    assertNotNull(rotation, modelName + " fire plane keeps vanilla 45° rotation");
                    assertEquals("y", rotation.get("axis").getAsString(), modelName);
                    assertEquals(45.0, rotation.get("angle").getAsDouble(), 1e-9, modelName);
                    assertTrue(rotation.get("rescale").getAsBoolean(), modelName);
                    assertFalse(plane.get("shade").getAsBoolean(), modelName + " fire plane shade=false");
                }
            } else {
                assertTrue(firePlanes.isEmpty(), modelName + " only lit models may have fire planes");
            }
            if (wet) {
                assertEquals(1, waterSurfaces.size(), modelName + " wet must add exactly one water surface");
                assertEquals("[4.02,13,4.02]->[11.98,14,11.98]",
                        boxKey(waterSurfaces.get(0)), modelName + " water surface geometry");
            } else {
                assertTrue(waterSurfaces.isEmpty(), modelName + " dry must not have a water surface");
            }
        }
        JsonObject itemModel = readJson(ASSETS + "models/item/steamer_campfire.json");
        assertEquals("dimblend_experience:block/steamer_campfire_extinguished_dry",
                itemModel.get("parent").getAsString());
    }

    @Test
    void stockpotHandlesNeverShareYPlaneWithRim() {
        for (String modelName : MODELS) {
            JsonObject model = readJson(ASSETS + "models/block/" + modelName + ".json");
            JsonArray elements = model.getAsJsonArray("elements");
            List<Double> handleYs = new ArrayList<>();
            Set<Double> rimYs = new HashSet<>();
            for (int i = 0; i < elements.size(); i++) {
                JsonObject element = elements.get(i).getAsJsonObject();
                if (!faceTextures(element).equals(Set.of("#stockpot"))) {
                    continue;
                }
                double fromY = vecD(element, "from").get(1);
                double toY = vecD(element, "to").get(1);
                String key = boxKey(element);
                boolean handle = key.equals("[14,13.99,6]->[16,15.99,10]")
                        || key.equals("[0,13.99,6]->[2,15.99,10]");
                if (handle) {
                    handleYs.add(fromY);
                    handleYs.add(toY);
                } else {
                    rimYs.add(fromY);
                    rimYs.add(toY);
                }
            }
            assertEquals(4, handleYs.size(), modelName + " two handles contribute 2 Y planes each");
            assertTrue(handleYs.contains(13.99) && handleYs.contains(15.99),
                    modelName + " handles offset to 13.99..15.99, got " + handleYs);
            assertTrue(rimYs.contains(14.0) && rimYs.contains(16.0),
                    modelName + " rim planes 14.0 and 16.0 must exist");
            for (double handleY : handleYs) {
                assertFalse(handleY == 14.0 || handleY == 16.0,
                        modelName + " handle must not sit on rim plane " + handleY);
                assertFalse(rimYs.contains(handleY),
                        modelName + " handle face Y=" + handleY + " is coplanar with a rim/stockpot face");
            }
        }
    }

    @Test
    void realCookeryJarMatchesStockpotGeometryAndShouldHasBaseSignatureWhenPresent() throws IOException {
        if (!Files.isRegularFile(REAL_COOKERY_JAR)) {
            return;
        }
        JsonObject jarStockpot;
        JsonObject jarBase;
        byte[] steamerBlockBytes;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(REAL_COOKERY_JAR.toFile())) {
            jarStockpot = parseZipJson(zip, "assets/kaleidoscope_cookery/models/block/stockpot.json");
            jarBase = parseZipJson(zip, "assets/kaleidoscope_cookery/models/block/stockpot_base.json");
            steamerBlockBytes = readZipEntry(zip,
                    "com/github/ysbbbbbb/kaleidoscopecookery/block/kitchen/SteamerBlock.class");
        }
        // Mixin injection target must exist with the exact descriptor and stay a private instance method.
        org.objectweb.asm.tree.ClassNode node = new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(steamerBlockBytes).accept(
                node, org.objectweb.asm.ClassReader.SKIP_DEBUG | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        org.objectweb.asm.tree.MethodNode shouldHasBase = null;
        for (org.objectweb.asm.tree.MethodNode method : node.methods) {
            if (method.name.equals("shouldHasBase")
                    && method.desc.equals("(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;)Z")) {
                shouldHasBase = method;
            }
        }
        assertNotNull(shouldHasBase, "SteamerBlock#shouldHasBase descriptor mismatch vs SteamerBlockNoBaseMixin");
        assertTrue((shouldHasBase.access & org.objectweb.asm.Opcodes.ACC_PRIVATE) != 0,
                "SteamerBlockNoBaseMixin handler must stay private instance method");

        JsonArray sourcePot = jarStockpot.getAsJsonArray("elements");
        assertEquals(11, sourcePot.size(), "cookery stockpot.json element count");
        JsonObject ourModel = readJson(ASSETS + "models/block/steamer_campfire_lit_wet.json");
        JsonArray ourElements = ourModel.getAsJsonArray("elements");
        List<JsonObject> ourPot = new ArrayList<>();
        JsonObject ourGrate = null;
        for (int i = 0; i < ourElements.size(); i++) {
            JsonObject element = ourElements.get(i).getAsJsonObject();
            Set<String> tex = faceTextures(element);
            if (tex.equals(Set.of("#stockpot"))) {
                ourPot.add(element);
            } else if (tex.equals(Set.of("#stockpot_base"))) {
                ourGrate = element;
            }
        }
        assertEquals(11, ourPot.size(), "rebuilt models must keep all 11 stockpot elements");
        assertNotNull(ourGrate, "rebuilt models must contain the #stockpot_base iron grate");
        for (int i = 0; i < 11; i++) {
            JsonObject src = sourcePot.get(i).getAsJsonObject();
            JsonObject dst = ourPot.get(i);
            List<Double> srcFrom = vecD(src, "from");
            List<Double> srcTo = vecD(src, "to");
            assertEquals(srcFrom.get(0), vecD(dst, "from").get(0), 1e-9, "stockpot " + i + " from x");
            boolean handle = Math.abs(srcFrom.get(1) - 5.01) < 1e-9;
            double expectedFromY = handle ? srcFrom.get(1) + 8.98 : Math.min(16.0, srcFrom.get(1) + 9.0);
            assertEquals(expectedFromY, vecD(dst, "from").get(1), 1e-9, "stockpot " + i + " from y");
            assertEquals(srcFrom.get(2), vecD(dst, "from").get(2), 1e-9, "stockpot " + i + " from z");
            assertEquals(srcTo.get(0), vecD(dst, "to").get(0), 1e-9, "stockpot " + i + " to x");
            double expectedToY = handle ? srcTo.get(1) + 8.98 : Math.min(16.0, srcTo.get(1) + 9.0);
            assertEquals(expectedToY, vecD(dst, "to").get(1), 1e-9, "stockpot " + i + " to y");
            assertEquals(srcTo.get(2), vecD(dst, "to").get(2), 1e-9, "stockpot " + i + " to z");
            if (src.has("rotation")) {
                assertEquals(src.get("rotation").toString(), dst.get("rotation").toString(),
                        "stockpot " + i + " element rotation preserved verbatim");
            } else {
                assertFalse(dst.has("rotation"), "stockpot " + i + " unexpected rotation");
            }
            JsonObject srcFaces = src.getAsJsonObject("faces");
            JsonObject dstFaces = dst.getAsJsonObject("faces");
            assertEquals(srcFaces.keySet(), dstFaces.keySet(), "stockpot " + i + " face keys");
            for (String face : srcFaces.keySet()) {
                assertEquals(srcFaces.getAsJsonObject(face).getAsJsonArray("uv").toString(),
                        dstFaces.getAsJsonObject(face).getAsJsonArray("uv").toString(),
                        "stockpot " + i + " " + face + " UV copied verbatim from cookery stockpot.json");
                assertEquals(srcFaces.getAsJsonObject(face).has("rotation"),
                        dstFaces.getAsJsonObject(face).has("rotation"),
                        "stockpot " + i + " " + face + " face rotation presence");
                if (srcFaces.getAsJsonObject(face).has("rotation")) {
                    assertEquals(srcFaces.getAsJsonObject(face).get("rotation").toString(),
                            dstFaces.getAsJsonObject(face).get("rotation").toString(),
                            "stockpot " + i + " " + face + " face rotation preserved");
                }
            }
        }
        JsonObject sourceGrate = null;
        JsonArray baseElements = jarBase.getAsJsonArray("elements");
        for (int i = 0; i < baseElements.size(); i++) {
            JsonObject element = baseElements.get(i).getAsJsonObject();
            if (vecD(element, "from").get(0) == -1.0) {
                sourceGrate = element;
                break;
            }
        }
        assertNotNull(sourceGrate, "cookery stockpot_base.json grate element missing");
        JsonObject srcGrateFaces = sourceGrate.getAsJsonObject("faces");
        JsonObject dstGrateFaces = ourGrate.getAsJsonObject("faces");
        assertEquals(srcGrateFaces.keySet(), dstGrateFaces.keySet(), "grate face keys");
        for (String face : srcGrateFaces.keySet()) {
            assertEquals(srcGrateFaces.getAsJsonObject(face).getAsJsonArray("uv").toString(),
                    dstGrateFaces.getAsJsonObject(face).getAsJsonArray("uv").toString(),
                    "grate " + face + " UV copied verbatim from cookery stockpot_base.json");
        }
    }

    private static void assertFaceUvSize(String modelName, JsonObject faces, String face, double width, double height) {
        JsonArray uv = faces.getAsJsonObject(face).getAsJsonArray("uv");
        assertEquals(width, Math.abs(uv.get(2).getAsDouble() - uv.get(0).getAsDouble()), 1e-9,
                modelName + " " + face + " uv width");
        assertEquals(height, Math.abs(uv.get(3).getAsDouble() - uv.get(1).getAsDouble()), 1e-9,
                modelName + " " + face + " uv height");
    }

    private static void assertUv(JsonObject faces, String face, double u0, double v0, double u1, double v1) {
        JsonArray uv = faces.getAsJsonObject(face).getAsJsonArray("uv");
        assertEquals(u0, uv.get(0).getAsDouble(), 1e-9, face + " u0");
        assertEquals(v0, uv.get(1).getAsDouble(), 1e-9, face + " v0");
        assertEquals(u1, uv.get(2).getAsDouble(), 1e-9, face + " u1");
        assertEquals(v1, uv.get(3).getAsDouble(), 1e-9, face + " v1");
    }

    private static List<Double> vecD(JsonObject element, String key) {
        JsonArray arr = element.getAsJsonArray(key);
        return List.of(arr.get(0).getAsDouble(), arr.get(1).getAsDouble(), arr.get(2).getAsDouble());
    }

    private static JsonObject parseZipJson(java.util.zip.ZipFile zip, String entry) throws IOException {
        try (java.io.InputStream in = new java.io.ByteArrayInputStream(readZipEntry(zip, entry));
             java.io.InputStreamReader reader = new java.io.InputStreamReader(
                     in, java.nio.charset.StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static byte[] readZipEntry(java.util.zip.ZipFile zip, String entry) throws IOException {
        java.util.zip.ZipEntry zipEntry = zip.getEntry(entry);
        assertNotNull(zipEntry, "missing jar entry " + entry);
        try (java.io.InputStream in = zip.getInputStream(zipEntry)) {
            return in.readAllBytes();
        }
    }

    @Test
    void blockStateCoversAll32FacingWaterLitSmolderingVariants() {
        JsonObject variants = readJson(ASSETS + "blockstates/steamer_campfire.json").getAsJsonObject("variants");
        assertEquals(32, variants.size(), "4 facings × 2 has_water × 2 lit × 2 smoldering");
        Map<String, Integer> rotations = Map.of("north", 0, "east", 90, "south", 180, "west", 270);
        for (var facing : rotations.entrySet()) {
            for (boolean wet : List.of(false, true)) {
                for (boolean lit : List.of(false, true)) {
                    for (boolean smoldering : List.of(false, true)) {
                        String key = "facing=" + facing.getKey() + ",has_water=" + wet
                                + ",lit=" + lit + ",smoldering=" + smoldering;
                        JsonObject variant = variants.getAsJsonObject(key);
                        assertNotNull(variant, "missing variant " + key);
                        String mode = lit ? "lit" : (smoldering ? "smoldering" : "extinguished");
                        String expectedModel = "dimblend_experience:block/steamer_campfire_" + mode
                                + (wet ? "_wet" : "_dry");
                        assertEquals(expectedModel, variant.get("model").getAsString(), key);
                        int expectedY = facing.getValue();
                        if (expectedY == 0) {
                            assertFalse(variant.has("y"), key + " north should omit y");
                        } else {
                            assertEquals(expectedY, variant.get("y").getAsInt(), key);
                        }
                    }
                }
            }
        }
    }

    @Test
    void cookerySteamerBlockStateOverrideDropsBaseModels() throws IOException {
        JsonObject packMeta = readJson("/resourcepacks/stove_smoldering_overrides/pack.mcmeta");
        assertFalse(packMeta.has("filter"), "pack must not filter out kaleidoscope_cookery:blockstates/steamer.json");
        JsonObject variants = readJson(
                        "/resourcepacks/stove_smoldering_overrides/assets/kaleidoscope_cookery/blockstates/steamer.json")
                .getAsJsonObject("variants");
        assertNull(open("/assets/kaleidoscope_cookery/blockstates/steamer.json"),
                "steamer override must live in the TOP built-in resource pack, not mod assets (which lose to cookery)");
        assertEquals(64, variants.size(), "4 facings × 2 half × 2 has_base × 2 has_lid × 2 waterlogged");
        Set<String> allowedModels = Set.of(
                "kaleidoscope_cookery:block/steamer_full",
                "kaleidoscope_cookery:block/steamer_full_lid",
                "kaleidoscope_cookery:block/steamer_half",
                "kaleidoscope_cookery:block/steamer_half_lid");
        for (String key : variants.keySet()) {
            JsonObject variant = variants.getAsJsonObject(key);
            String model = variant.get("model").getAsString();
            assertFalse(model.contains("_base"), key + " must not use a _base model: " + model);
            assertTrue(allowedModels.contains(model), key + " unexpected model " + model);
            Map<String, String> props = new java.util.HashMap<>();
            for (String part : key.split(",")) {
                int eq = part.indexOf('=');
                assertTrue(eq > 0, "malformed variant key " + key);
                props.put(part.substring(0, eq), part.substring(eq + 1));
            }
            assertEquals(Set.of("facing", "half", "has_base", "has_lid", "waterlogged"), props.keySet(), key);
            assertTrue(Set.of("north", "east", "south", "west").contains(props.get("facing")), key);
            String expected = "kaleidoscope_cookery:block/steamer_"
                    + ("true".equals(props.get("half")) ? "half" : "full")
                    + ("true".equals(props.get("has_lid")) ? "_lid" : "");
            assertEquals(expected, model, key);
        }
        for (String key : variants.keySet()) {
            if (key.contains("has_base=false")) {
                String twin = key.replace("has_base=false", "has_base=true");
                assertTrue(variants.has(twin), key + " missing has_base=true twin " + twin);
                assertEquals(variants.getAsJsonObject(key).toString(), variants.getAsJsonObject(twin).toString(),
                        "has_base=true must render identically once _base models are dropped: " + key);
            }
        }
        if (Files.isRegularFile(REAL_COOKERY_JAR)) {
            JsonObject jarVariants;
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(REAL_COOKERY_JAR.toFile())) {
                jarVariants = parseZipJson(zip, "assets/kaleidoscope_cookery/blockstates/steamer.json")
                        .getAsJsonObject("variants");
            }
            assertEquals(jarVariants.keySet(), variants.keySet(),
                    "override must keep every real cookery steamer variant key");
            for (String key : jarVariants.keySet()) {
                JsonObject jarVariant = jarVariants.getAsJsonObject(key);
                String jarModel = jarVariant.get("model").getAsString();
                boolean jarHasBase = key.contains("has_base=true");
                String expected = jarHasBase && jarModel.endsWith("_base")
                        ? jarModel.substring(0, jarModel.length() - "_base".length())
                        : jarModel;
                JsonObject ours = variants.getAsJsonObject(key);
                assertEquals(expected, ours.get("model").getAsString(), key + " model vs jar base-stripped");
                int jarY = jarVariant.has("y") ? jarVariant.get("y").getAsInt() : 0;
                int ourY = ours.has("y") ? ours.get("y").getAsInt() : 0;
                assertEquals(jarY, ourY, key + " rotation must match cookery's original blockstate");
            }
        }
    }

    @Test
    void lootTableDropsStockpotWhenCookeryLoaded() {
        JsonObject root = readJson(DATA + "loot_table/blocks/steamer_campfire.json");
        assertEquals("minecraft:block", root.get("type").getAsString());
        assertEquals("dimblend_experience:blocks/steamer_campfire", root.get("random_sequence").getAsString());

        JsonArray topConditions = root.getAsJsonArray("neoforge:conditions");
        assertNotNull(topConditions, "must guard optional cookery item with neoforge:mod_loaded");
        assertEquals(1, topConditions.size());
        JsonObject modLoaded = topConditions.get(0).getAsJsonObject();
        assertEquals("neoforge:mod_loaded", modLoaded.get("type").getAsString());
        assertEquals("kaleidoscope_cookery", modLoaded.get("modid").getAsString());

        JsonArray pools = root.getAsJsonArray("pools");
        assertEquals(1, pools.size());
        JsonObject pool = pools.get(0).getAsJsonObject();
        assertEquals(1.0, pool.get("rolls").getAsDouble());
        assertEquals(0.0, pool.get("bonus_rolls").getAsDouble());
        JsonArray entries = pool.getAsJsonArray("entries");
        assertEquals(1, entries.size());
        JsonObject entry = entries.get(0).getAsJsonObject();
        assertEquals("minecraft:item", entry.get("type").getAsString());
        assertEquals(SteamerCampfireRules.COOKERY_STOCKPOT_ID, entry.get("name").getAsString());
        assertEquals("minecraft:survives_explosion",
                entry.getAsJsonArray("conditions").get(0).getAsJsonObject().get("condition").getAsString());
    }

    @Test
    void allNewTranslationKeysExistInAllThreeLocales() {
        List<String> keys = List.of(
                "block.dimblend_experience.steamer_campfire",
                "tip.dimblend_experience.cookware.insufficient_heat",
                "tip.dimblend_experience.steamer_campfire.too_dirty",
                "jade.dimblend_experience.steamer_campfire.water",
                "jade.dimblend_experience.steamer_campfire.water_empty",
                "tooltip.dimblend_experience.steamer.campfire_water");
        for (String locale : List.of("zh_cn", "zh_tw", "en_us")) {
            JsonObject lang = readJson(ASSETS + "lang/" + locale + ".json");
            for (String key : keys) {
                assertTrue(lang.has(key), locale + " missing key " + key);
                assertFalse(lang.get(key).getAsString().isBlank(), locale + " blank value for " + key);
            }
        }
        JsonObject zhCn = readJson(ASSETS + "lang/zh_cn.json");
        assertEquals("蒸笼营火灶", zhCn.get("block.dimblend_experience.steamer_campfire").getAsString());
        assertEquals("热量不够", zhCn.get("tip.dimblend_experience.cookware.insufficient_heat").getAsString());
        assertEquals("水质太脏，需要生水及以上",
                zhCn.get("tip.dimblend_experience.steamer_campfire.too_dirty").getAsString());
        assertEquals("水量: %s / %s mB", zhCn.get("jade.dimblend_experience.steamer_campfire.water").getAsString());
        assertEquals("水量: 0 / 1500 mB（缺水）",
                zhCn.get("jade.dimblend_experience.steamer_campfire.water_empty").getAsString());
        assertEquals("篝火+汤锅+水 点火加燃料开蒸",
                zhCn.get("tooltip.dimblend_experience.steamer.campfire_water").getAsString());
        JsonObject zhTw = readJson(ASSETS + "lang/zh_tw.json");
        assertEquals("熱量不夠", zhTw.get("tip.dimblend_experience.cookware.insufficient_heat").getAsString());
        assertEquals("篝火+湯鍋+水 點火加燃料開蒸",
                zhTw.get("tooltip.dimblend_experience.steamer.campfire_water").getAsString());
        JsonObject enUs = readJson(ASSETS + "lang/en_us.json");
        assertEquals("Not enough heat", enUs.get("tip.dimblend_experience.cookware.insufficient_heat").getAsString());
        assertEquals("Water: %s / %s mB", enUs.get("jade.dimblend_experience.steamer_campfire.water").getAsString());
        assertEquals("Campfire + stockpot + water: light it, add fuel, and steam",
                enUs.get("tooltip.dimblend_experience.steamer.campfire_water").getAsString());
    }
}