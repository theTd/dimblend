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
        assertTrue(SteamerCampfireRules.shouldConvertBelowCampfire("minecraft:campfire"));
        assertFalse(SteamerCampfireRules.shouldConvertBelowCampfire("minecraft:soul_campfire"),
                "decision #3: soul campfire never converts to steamer campfire");
        assertFalse(SteamerCampfireRules.shouldConvertBelowCampfire("kaleidoscope_chinesefood:torreya_campfire"));
        assertFalse(SteamerCampfireRules.shouldConvertBelowCampfire("kaleidoscope_nether:obsidian_soul_campfire"));
        assertFalse(SteamerCampfireRules.shouldConvertBelowCampfire("dimblend_experience:steamer_campfire"));
        assertFalse(SteamerCampfireRules.shouldConvertBelowCampfire("minecraft:stone"));
        assertFalse(SteamerCampfireRules.shouldConvertBelowCampfire(""));
        assertFalse(SteamerCampfireRules.shouldConvertBelowCampfire(null));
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
        assertFalse(block.contains("getDrops("), "loot is delegated to the vanilla-equivalent loot table");
        assertFalse(block.contains("dropsFor("), "dropsFor helper must stay removed");
        assertFalse(block.contains("hasSilkTouch"), "silk touch handled by loot table JSON only");
        assertFalse(block.contains("LootContextParams"), "no manual loot builder in block code");
        assertFalse(block.contains("Enchantments.SILK_TOUCH"), "silk touch handled by loot table JSON only");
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
                "kaleidoscope_cookery:ignition_stove", "StoveSlimeIgnition.isSlimeIgniter(held)",
                "LighterParity.isLighter(held)", "LighterParity.isLitLighter(held, level)",
                "SoundEvents.FIRECHARGE_USE", "SoundEvents.FLINTANDSTEEL_USE",
                "LivingEntity.getSlotForHand(hand)", "StoveSlimeIgnition.onSlimeIgnited(player)",
                "StoveSmolderProperty.toSmoldering(state)", "player.isCreative()", "held.shrink(1)",
                "StoveSmolderProperty.isSmoldering(state)", "StoveSmolderProperty.isLit(state)")) {
            assertTrue(ignition.contains(marker), "SteamerCampfireIgnition missing " + marker);
        }

        String conversion = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/cookery/SteamerCampfireConversion.java");
        for (String marker : List.of(
                "Containers.dropContents(serverLevel, belowPos, campfire.getItems())",
                "CampfireBlockEntity", "BlockStateProperties.HORIZONTAL_FACING",
                "SteamerCampfireBlock.LIT, Boolean.FALSE", "SteamerCampfireBlock.SMOLDERING, Boolean.FALSE",
                "SteamerCampfireBlock.HAS_WATER, Boolean.FALSE",
                "be.setSourceCampfireId(sourceId)", "SoundEvents.FIRE_EXTINGUISH", "ParticleTypes.SMOKE")) {
            assertTrue(conversion.contains(marker), "SteamerCampfireConversion missing " + marker);
        }

        String mixin = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/compat/cookery/SteamerBlockCampfireConversionMixin.java");
        assertTrue(mixin.contains("@Pseudo"));
        assertTrue(mixin.contains(
                "@Mixin(targets = \"com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock\", remap = false)"));
        assertTrue(mixin.contains(
                "method = \"setPlacedBy(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V\""));
        assertTrue(mixin.contains("require = 1, allow = 1"));
        assertTrue(mixin.contains("SteamerCampfireConversion.tryConvertBelow(level, pos)"));
        String mixinsJson = MixinSourceContractSupport.readSource("src/main/resources/dimblend_experience.mixins.json");
        assertTrue(mixinsJson.contains("\"compat.cookery.SteamerBlockCampfireConversionMixin\""));
        String plugin = MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java");
        assertTrue(plugin.contains(".compat.cookery.SteamerBlockCampfireConversionMixin"));
        assertTrue(plugin.contains("classPresent(\"com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock\")"));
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

    private static final String STONE_TEX = "minecraft:block/cobblestone";
    private static final String LOG_TEX = "minecraft:block/campfire_log";
    private static final String LIT_LOG_TEX = "minecraft:block/campfire_log_lit";
    private static final String FIRE_TEX = "minecraft:block/campfire_fire";
    private static final String SMOLDERING_LOG_TEX = "dimblend_experience:block/steamer_campfire_log_smoldering";
    private static final String WATER_TEX = "dimblend_experience:block/steamer_campfire_water";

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

    private static final Set<String> EXPECTED_STONE_BOXES = Set.of(
            // 4 corner posts: 2 x 16 x 2
            "[0,0,0]->[2,16,2]",
            "[14,0,0]->[16,16,2]",
            "[14,0,14]->[16,16,16]",
            "[0,0,14]->[2,16,16]",
            // 4 top ring beams at y = 14..16, thickness 2
            "[2,14,0]->[14,16,2]",
            "[2,14,14]->[14,16,16]",
            "[0,14,2]->[2,16,14]",
            "[14,14,2]->[16,16,14]");

    private static final List<String> EXPECTED_VANILLA_LOG_BOXES = List.of(
            "[1,0,2]->[5,4,14]",
            "[2,3,11]->[14,7,15]",
            "[11,0,2]->[15,4,14]",
            "[2,3,1]->[14,7,5]",
            "[5,0,2]->[11,1,14]");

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
    void sixOpenStoneRingModelsReuseVanillaCampfireGeometryAndMatchMode() {
        Map<String, Integer> expectedElementCounts = Map.of(
                "steamer_campfire_extinguished_dry", 13,
                "steamer_campfire_extinguished_wet", 14,
                "steamer_campfire_lit_dry", 15,
                "steamer_campfire_lit_wet", 16,
                "steamer_campfire_smoldering_dry", 13,
                "steamer_campfire_smoldering_wet", 14);
        for (String modelName : MODELS) {
            JsonObject model = readJson(ASSETS + "models/block/" + modelName + ".json");
            assertEquals("minecraft:block/block", model.get("parent").getAsString(), modelName);
            assertEquals("minecraft:cutout", model.get("render_type").getAsString(), modelName + " render_type");
            assertTrue(model.has("ambientocclusion"), modelName + " must declare ambientocclusion");
            assertFalse(model.get("ambientocclusion").getAsBoolean(), modelName + " ambientocclusion must be false");
            boolean wet = modelName.endsWith("_wet");
            boolean smoldering = modelName.contains("_smoldering_");
            boolean lit = modelName.contains("_lit_");
            boolean extinguished = modelName.contains("_extinguished_");

            JsonObject textures = model.getAsJsonObject("textures");
            assertEquals(STONE_TEX, textures.get("particle").getAsString(), modelName + " particle");
            assertEquals(STONE_TEX, textures.get("stone").getAsString(), modelName + " stone");
            assertEquals(LOG_TEX, textures.get("log").getAsString(), modelName + " log");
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
            } else {
                assertFalse(textures.has("water"), modelName + " dry must not have water texture");
            }
            for (String key : textures.keySet()) {
                String value = textures.get(key).getAsString();
                assertFalse(value.contains("steamer_campfire_front")
                                || value.contains("steamer_campfire_side")
                                || value.contains("steamer_campfire_bottom")
                                || value.contains("steamer_campfire_top"),
                        modelName + " still references an obsolete full-cube texture: " + value);
            }

            JsonArray elements = model.getAsJsonArray("elements");
            assertEquals(expectedElementCounts.get(modelName).intValue(), elements.size(), modelName + " element count");

            List<String> stoneBoxes = new ArrayList<>();
            int fireElements = 0;
            boolean hasLogFace = false;
            boolean hasLitLogFace = false;
            boolean hasWaterElement = false;
            for (int i = 0; i < elements.size(); i++) {
                JsonObject element = elements.get(i).getAsJsonObject();
                String key = boxKey(element);
                Set<String> tex = faceTextures(element);
                if (tex.equals(Set.of("#stone"))) {
                    stoneBoxes.add(key);
                    assertEquals(6, element.getAsJsonObject("faces").size(),
                            modelName + " stone element must render all 6 faces: " + key);
                    List<Integer> from = vec(element, "from");
                    List<Integer> to = vec(element, "to");
                    boolean blocksOpenSideRegion = Math.max(from.get(0), 2) < Math.min(to.get(0), 14)
                            && Math.max(from.get(1), 0) < Math.min(to.get(1), 14)
                            && Math.max(from.get(2), 2) < Math.min(to.get(2), 14);
                    assertFalse(blocksOpenSideRegion,
                            modelName + " stone element blocks the open side region x/z=2..14, y=0..14: " + key);
                } else if (i < EXPECTED_VANILLA_LOG_BOXES.size()) {
                    assertEquals(EXPECTED_VANILLA_LOG_BOXES.get(i), key, modelName + " log " + i + " vanilla geometry");
                    assertTrue(tex.contains("#log"), modelName + " log " + i + " must use #log");
                    assertTrue(Set.of("#log", "#lit_log").containsAll(tex),
                            modelName + " log " + i + " may only use #log / #lit_log, got " + tex);
                    if (extinguished) {
                        assertEquals(Set.of("#log"), tex, modelName + " extinguished log must stay cold");
                    }
                    hasLogFace |= tex.contains("#log");
                    hasLitLogFace |= tex.contains("#lit_log");
                } else if (tex.contains("#fire")) {
                    fireElements++;
                    assertEquals(Set.of("#fire"), tex, modelName + " fire plane faces");
                    assertTrue(element.has("rotation"), modelName + " fire plane keeps vanilla 45° rotation");
                    assertEquals("y", element.getAsJsonObject("rotation").get("axis").getAsString(), modelName);
                    assertFalse(element.get("shade").getAsBoolean(), modelName + " fire plane shade=false");
                } else if (tex.contains("#water")) {
                    hasWaterElement = true;
                    assertEquals("[2,13,2]->[14,14,14]", key, modelName + " water pan geometry");
                    assertEquals(Set.of("#water"), tex, modelName + " water pan faces");
                } else {
                    throw new AssertionError(modelName + " unexpected element " + i + ": " + key + " " + tex);
                }
            }

            assertEquals(8, stoneBoxes.size(), modelName + " stone pot-stand element count");
            assertEquals(EXPECTED_STONE_BOXES, new HashSet<>(stoneBoxes), modelName + " open stone ring geometry");

            assertTrue(hasLogFace, modelName + " must keep vanilla #log faces");
            if (extinguished) {
                assertFalse(hasLitLogFace, modelName + " extinguished logs must not glow");
                assertEquals(0, fireElements, modelName + " extinguished must have no fire planes");
            } else {
                assertTrue(hasLitLogFace, modelName + " lit/smoldering logs must use #lit_log glow slots");
            }
            if (lit) {
                assertEquals(2, fireElements, modelName + " lit must keep the 2 vanilla fire planes");
            } else {
                assertEquals(0, fireElements, modelName + " only lit models may have fire planes");
            }
            if (wet) {
                assertTrue(hasWaterElement, modelName + " wet must add the shallow water pan");
            } else {
                assertFalse(hasWaterElement, modelName + " dry must not have a water pan");
            }
        }
        JsonObject itemModel = readJson(ASSETS + "models/item/steamer_campfire.json");
        assertEquals("dimblend_experience:block/steamer_campfire_extinguished_dry",
                itemModel.get("parent").getAsString());
    }

    private static int[] boxBounds(JsonObject element) {
        return new int[] {
                vec(element, "from").get(0), vec(element, "from").get(1), vec(element, "from").get(2),
                vec(element, "to").get(0), vec(element, "to").get(1), vec(element, "to").get(2)};
    }

    private static double overlapLength(int a0, int a1, int b0, int b1) {
        return Math.max(0, Math.min(a1, b1) - Math.max(a0, b0));
    }

    private static final List<String> FACE_NAMES =
            List.of("north", "south", "east", "west", "up", "down");

    private static int[] faceNormal(String faceName) {
        return switch (faceName) {
            case "north" -> new int[] {0, 0, -1};
            case "south" -> new int[] {0, 0, 1};
            case "east" -> new int[] {1, 0, 0};
            case "west" -> new int[] {-1, 0, 0};
            case "up" -> new int[] {0, 1, 0};
            case "down" -> new int[] {0, -1, 0};
            default -> throw new AssertionError("unknown face " + faceName);
        };
    }

    @Test
    void logElementsAreTrimmedInsideStoneRingWithoutCoplanarOrPenetratingFaces() {
        for (String modelName : MODELS) {
            JsonObject model = readJson(ASSETS + "models/block/" + modelName + ".json");
            JsonArray elements = model.getAsJsonArray("elements");
            List<JsonObject> all = new ArrayList<>();
            for (int i = 0; i < elements.size(); i++) {
                all.add(elements.get(i).getAsJsonObject());
            }
            List<JsonObject> stones = new ArrayList<>();
            for (JsonObject element : all) {
                if (faceTextures(element).equals(Set.of("#stone"))) {
                    stones.add(element);
                }
            }
            assertEquals(8, stones.size(), modelName + " stone pot-stand elements");

            // Logs / charcoal bed are trimmed to 2..14 on their long axis so they never touch the
            // outer x/z=0/16 planes of the corner posts (no Z-fighting with the stone ring).
            for (int i = 0; i < 5; i++) {
                JsonObject log = all.get(i);
                int[] b = boxBounds(log);
                boolean alongZ = i == 0 || i == 2 || i == 4;
                int axis = alongZ ? 2 : 0;
                assertEquals(2, b[axis], modelName + " log " + i + " trimmed long-axis start");
                assertEquals(14, b[axis + 3], modelName + " log " + i + " trimmed long-axis end");

                // End faces are no longer on a block boundary and must not cull against neighbours.
                JsonObject faces = log.getAsJsonObject("faces");
                String endA = alongZ ? "north" : "east";
                String endB = alongZ ? "south" : "west";
                assertFalse(faces.getAsJsonObject(endA).has("cullface"),
                        modelName + " log " + i + " " + endA + " end face must drop cullface");
                assertFalse(faces.getAsJsonObject(endB).has("cullface"),
                        modelName + " log " + i + " " + endB + " end face must drop cullface");

                // Longitudinal faces keep 1:1 pixel scaling: a 12-unit crop spans 12 UV units.
                for (String faceName : faces.keySet()) {
                    if (faceName.equals(endA) || faceName.equals(endB)) {
                        continue;
                    }
                    JsonArray uv = faces.getAsJsonObject(faceName).getAsJsonArray("uv");
                    double uSpan = Math.abs(uv.get(2).getAsDouble() - uv.get(0).getAsDouble());
                    double vSpan = Math.abs(uv.get(3).getAsDouble() - uv.get(1).getAsDouble());
                    assertEquals(12.0, uSpan, 1e-6,
                            modelName + " log " + i + " " + faceName + " longitudinal UV must be cropped to 12 units");
                    assertTrue(vSpan > 0.0, modelName + " log " + i + " " + faceName + " UV height");
                }

                // Zero-volume intersection with every stone element (touch at 2/14 boundaries only).
                for (JsonObject stone : stones) {
                    int[] s = boxBounds(stone);
                    double volume = 1.0;
                    for (int k = 0; k < 3; k++) {
                        volume *= overlapLength(b[k], b[k + 3], s[k], s[k + 3]);
                    }
                    assertEquals(0.0, volume, 1e-6,
                            modelName + " log " + i + " penetrates a stone element: " + boxKey(log) + " vs " + boxKey(stone));
                }
            }

            // No two elements may expose same-normal faces on the same plane with overlapping area.
            for (int i = 0; i < all.size(); i++) {
                JsonObject first = all.get(i);
                int[] bi = boxBounds(first);
                JsonObject fi = first.getAsJsonObject("faces");
                for (int j = i + 1; j < all.size(); j++) {
                    JsonObject second = all.get(j);
                    int[] bj = boxBounds(second);
                    JsonObject fj = second.getAsJsonObject("faces");
                    for (String faceName : FACE_NAMES) {
                        if (!fi.has(faceName) || !fj.has(faceName)) {
                            continue;
                        }
                        int[] n = faceNormal(faceName);
                        int axis = n[0] != 0 ? 0 : (n[1] != 0 ? 1 : 2);
                        int sign = n[axis];
                        int planeI = sign > 0 ? bi[axis + 3] : bi[axis];
                        int planeJ = sign > 0 ? bj[axis + 3] : bj[axis];
                        if (planeI != planeJ) {
                            continue;
                        }
                        int o1 = axis == 0 ? 1 : 0;
                        int o2 = axis == 2 ? 1 : 2;
                        double area = overlapLength(bi[o1], bi[o1 + 3], bj[o1], bj[o1 + 3])
                                * overlapLength(bi[o2], bi[o2 + 3], bj[o2], bj[o2 + 3]);
                        assertEquals(0.0, area, 1e-6,
                                modelName + " same-normal coplanar overlap on " + faceName
                                        + " between elements " + i + " and " + j);
                    }
                }
            }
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
    void lootTableMatchesPlainVanillaCampfire() {
        JsonObject root = readJson(DATA + "loot_table/blocks/steamer_campfire.json");
        assertEquals("minecraft:block", root.get("type").getAsString());
        assertEquals("minecraft:blocks/campfire", root.get("random_sequence").getAsString(),
                "drop order / random sequence matches vanilla campfire table");
        JsonArray pools = root.getAsJsonArray("pools");
        assertEquals(1, pools.size());
        JsonObject pool = pools.get(0).getAsJsonObject();
        assertEquals(1.0, pool.get("rolls").getAsDouble());
        assertEquals(0.0, pool.get("bonus_rolls").getAsDouble());
        JsonObject entry = pool.getAsJsonArray("entries").get(0).getAsJsonObject();
        assertEquals("minecraft:alternatives", entry.get("type").getAsString());
        JsonArray children = entry.getAsJsonArray("children");
        assertEquals(2, children.size(), "silk touch → campfire; otherwise charcoal ×2");

        JsonObject silkChild = children.get(0).getAsJsonObject();
        assertEquals("minecraft:item", silkChild.get("type").getAsString());
        assertEquals("minecraft:campfire", silkChild.get("name").getAsString());
        JsonObject matchTool = silkChild.getAsJsonArray("conditions").get(0).getAsJsonObject();
        assertEquals("minecraft:match_tool", matchTool.get("condition").getAsString());
        JsonArray enchantments = matchTool.getAsJsonObject("predicate").getAsJsonObject("predicates")
                .getAsJsonArray("minecraft:enchantments");
        assertEquals(1, enchantments.size());
        assertEquals("minecraft:silk_touch", enchantments.get(0).getAsJsonObject().get("enchantments").getAsString());
        assertEquals(1, enchantments.get(0).getAsJsonObject().getAsJsonObject("levels").get("min").getAsInt());

        JsonObject defaultChild = children.get(1).getAsJsonObject();
        assertEquals("minecraft:item", defaultChild.get("type").getAsString());
        assertEquals("minecraft:charcoal", defaultChild.get("name").getAsString());
        assertEquals("minecraft:survives_explosion",
                defaultChild.getAsJsonArray("conditions").get(0).getAsJsonObject().get("condition").getAsString());
        JsonObject setCount = defaultChild.getAsJsonArray("functions").get(0).getAsJsonObject();
        assertEquals("minecraft:set_count", setCount.get("function").getAsString());
        assertEquals(2.0, setCount.get("count").getAsDouble());
        assertFalse(setCount.get("add").getAsBoolean());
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
        assertEquals("放置于篝火上 加水蒸制",
                zhCn.get("tooltip.dimblend_experience.steamer.campfire_water").getAsString());
        JsonObject zhTw = readJson(ASSETS + "lang/zh_tw.json");
        assertEquals("熱量不夠", zhTw.get("tip.dimblend_experience.cookware.insufficient_heat").getAsString());
        JsonObject enUs = readJson(ASSETS + "lang/en_us.json");
        assertEquals("Not enough heat", enUs.get("tip.dimblend_experience.cookware.insufficient_heat").getAsString());
        assertEquals("Water: %s / %s mB", enUs.get("jade.dimblend_experience.steamer_campfire.water").getAsString());
    }
}