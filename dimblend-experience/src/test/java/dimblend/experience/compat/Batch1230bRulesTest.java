package dimblend.experience.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.coldsweat.TrainHvacRules;
import dimblend.experience.compat.create.GaugeHalfShaftRules;
import dimblend.experience.compat.create.KineticWrenchGuardRules;
import dimblend.experience.compat.create.KineticWrenchGuardRules.DismantleAction;
import dimblend.experience.compat.createitemdrawers.EnchantedBookCanonicalizer;
import dimblend.experience.compat.firefighting.FireFightingWrenchRotation;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 批次 1230b 纯规则单元自测：附魔书抽屉归一化、高压水泵/流量计扳手旋转、
 * 仪表盘单端半轴、动力部件停机编辑/4秒二次拆解，以及列车集中温控策略规则。
 */
class Batch1230bRulesTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void enchantedBookCanonicalizerFoldsEmptyPatchesAndRepairCost() {
        ItemStack disenchanted = new ItemStack(Items.ENCHANTED_BOOK);
        ItemStack lootBook = new ItemStack(Items.ENCHANTED_BOOK);
        // SetEnchantmentsFunction.java:62 leaves !minecraft:enchantments in patch
        lootBook.remove(DataComponents.ENCHANTMENTS);

        assertFalse(ItemStack.isSameItemSameComponents(disenchanted, lootBook),
                "Raw stacks differ due to !minecraft:enchantments patch");
        assertTrue(EnchantedBookCanonicalizer.matchesForDrawer(disenchanted, lootBook, false));
        assertTrue(EnchantedBookCanonicalizer.matchesForDrawer(disenchanted, lootBook, true));

        ItemStack anvilBook = new ItemStack(Items.ENCHANTED_BOOK);
        anvilBook.set(DataComponents.REPAIR_COST, 7);
        assertTrue(EnchantedBookCanonicalizer.matchesForDrawer(disenchanted, anvilBook, true));
        assertFalse(EnchantedBookCanonicalizer.matchesForDrawer(disenchanted, anvilBook, false));
        // B7: canonicalize / matchesForDrawer 不得原地篡改调用方原始栈的 REPAIR_COST
        assertEquals(7, anvilBook.get(DataComponents.REPAIR_COST),
                "matchesForDrawer must leave caller stack untouched");
        ItemStack book31 = new ItemStack(Items.ENCHANTED_BOOK);
        book31.set(DataComponents.REPAIR_COST, 31);
        ItemStack canonical = EnchantedBookCanonicalizer.canonicalize(book31, true);
        assertEquals(0, canonical.get(DataComponents.REPAIR_COST));
        assertEquals(31, book31.get(DataComponents.REPAIR_COST),
                "canonicalize must return a copy and never mutate original rejected/simulated stack");
    }

    @Test
    void fireFightingWrenchCyclesFacingAroundClickedAxisAndFlipsOnAxialClick() {
        BlockState piston = Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH);
        // Clicking UP rotates horizontal facing clockwise around Y axis
        BlockState rotated = FireFightingWrenchRotation.computeRotatedState(piston, Direction.UP);
        assertEquals(Direction.EAST, rotated.getValue(BlockStateProperties.FACING));
        // Clicking along the same axis flips opposite
        BlockState flipped = FireFightingWrenchRotation.computeRotatedState(rotated, Direction.EAST);
        assertEquals(Direction.WEST, flipped.getValue(BlockStateProperties.FACING));
    }

    @Test
    void gaugeHalfShaftDirectionResolutionAndWrenchRotation() {
        Direction posEnd = GaugeHalfShaftRules.shaftDirection(Axis.X, false);
        Direction negEnd = GaugeHalfShaftRules.shaftDirection(Axis.X, true);
        assertEquals(Direction.EAST, posEnd);
        assertEquals(Direction.WEST, negEnd);

        // Single side shaft -> picks that side
        assertFalse(GaugeHalfShaftRules.resolveShaftNegative(Axis.X, true, false, false, false, null));
        assertTrue(GaugeHalfShaftRules.resolveShaftNegative(Axis.X, false, true, false, false, null));
        // Both sides have shafts -> prefers clicked face along axis, else rotating side, else positive
        assertTrue(GaugeHalfShaftRules.resolveShaftNegative(Axis.X, true, true, false, false, Direction.WEST));
        assertTrue(GaugeHalfShaftRules.resolveShaftNegative(Axis.X, true, true, false, true, null));
        assertFalse(GaugeHalfShaftRules.resolveShaftNegative(Axis.X, true, true, true, true, null));

        // Clicking axial face flips shaft end
        var flipped = GaugeHalfShaftRules.computeWrenchRotation(Direction.UP, true, false, Direction.EAST);
        assertEquals(Direction.UP, flipped.facing());
        assertTrue(flipped.axisAlongFirst());
        assertTrue(flipped.shaftNegative());

        // Clicking top face rotates single shaft 90 degrees around Y (EAST -> SOUTH)
        var turned = GaugeHalfShaftRules.computeWrenchRotation(Direction.UP, true, false, Direction.UP);
        assertEquals(Direction.UP, turned.facing());
        assertFalse(turned.axisAlongFirst());
        assertFalse(turned.shaftNegative()); // SOUTH is +Z
    }

    @Test
    void kineticWrenchRotateAndFourSecondDoubleDismantleStateMachine() {
        assertFalse(KineticWrenchGuardRules.isRotateBlocked(true, false, false, false, false));
        assertTrue(KineticWrenchGuardRules.isRotateBlocked(true, false, false, true, false));
        assertTrue(KineticWrenchGuardRules.isRotateBlocked(true, false, false, false, true));
        // Gauge is exempt from 0 RPM limit
        assertFalse(KineticWrenchGuardRules.isRotateBlocked(true, false, true, true, true));
        // Creative exempt
        assertFalse(KineticWrenchGuardRules.isRotateBlocked(true, true, false, true, true));

        KineticWrenchGuardRules state = new KineticWrenchGuardRules();
        UUID player = UUID.randomUUID();
        BlockPos posA = new BlockPos(1, 2, 3);
        BlockPos posB = new BlockPos(4, 2, 3);
        ResourceLocation shaftId = ResourceLocation.fromNamespaceAndPath("create", "shaft");
        ResourceLocation cogId = ResourceLocation.fromNamespaceAndPath("create", "cogwheel");
        ResourceLocation encasedShaftId = ResourceLocation.fromNamespaceAndPath("create", "andesite_encased_shaft");
        Object shaftBe1 = new Object();
        Object shaftBe2 = new Object();
        Object cogBe = new Object();
        Object encasedBe = new Object();
        Object bareAfterStripBe = new Object();

        // First dismantle on spinning non-encased -> BLOCK_AND_ARM
        assertEquals(DismantleAction.BLOCK_AND_ARM,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posA, shaftId, shaftBe1, 100L, true, false, false, true, false));
        // B9: same-type replacement (new BE instance of create:shaft at identical pos) must NOT inherit confirmation
        assertEquals(DismantleAction.BLOCK_AND_ARM,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posA, shaftId, shaftBe2, 110L, true, false, false, true, false));
        // B9: replacing with a DIFFERENT block type at same pos must NOT inherit confirmation
        assertEquals(DismantleAction.BLOCK_AND_ARM,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posA, cogId, cogBe, 120L, true, false, false, true, false));
        // Repeating on that exact same BE instance (cogBe) within 80 ticks (120 + 80 = 200) -> ALLOW_DISMANTLE
        assertEquals(DismantleAction.ALLOW_DISMANTLE,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posA, cogId, cogBe, 200L, true, false, false, true, false));

        // B9: break/place invalidation clears pending confirmation even for same token
        assertEquals(DismantleAction.BLOCK_AND_ARM,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posA, shaftId, shaftBe1, 250L, true, false, false, true, false));
        state.invalidateAt(Level.OVERWORLD, posA);
        assertEquals(DismantleAction.BLOCK_AND_ARM,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posA, shaftId, shaftBe1, 260L, true, false, false, true, false));

        // First dismantle on spinning encased -> STRIP_CASING_AND_ARM, then re-arm to post-strip shaftId + BE
        assertEquals(DismantleAction.STRIP_CASING_AND_ARM,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posA, encasedShaftId, encasedBe, 300L, true, false, false, true, true));
        state.arm(player, Level.OVERWORLD, posA, shaftId, bareAfterStripBe, 300L);
        // Same post-strip shaft BE within 80 ticks -> ALLOW_DISMANTLE
        assertEquals(DismantleAction.ALLOW_DISMANTLE,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posA, shaftId, bareAfterStripBe, 380L, true, false, false, true, false));

        // Expired past 80 ticks (400 -> 481) -> blocks again instead of allowing
        assertEquals(DismantleAction.BLOCK_AND_ARM,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posA, shaftId, shaftBe1, 400L, true, false, false, true, false));
        assertEquals(DismantleAction.BLOCK_AND_ARM,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posA, shaftId, shaftBe1, 481L, true, false, false, true, false));
        // Different dimension at same coordinates within 80 ticks -> blocks & re-arms
        assertEquals(DismantleAction.BLOCK_AND_ARM,
                state.evaluateDismantle(
                        player, Level.NETHER, posA, shaftId, shaftBe1, 500L, true, false, false, true, false));
        // Different pos within 80 ticks -> blocks & re-arms for posB
        assertEquals(DismantleAction.BLOCK_AND_ARM,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posB, shaftId, shaftBe1, 520L, true, false, false, true, false));
        // Logout clears armed confirmation
        state.clearPlayer(player);
        assertEquals(DismantleAction.BLOCK_AND_ARM,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posB, shaftId, shaftBe1, 530L, true, false, false, true, false));
        // Gauge dismantle exempt by default
        assertEquals(DismantleAction.ALLOW_DISMANTLE,
                state.evaluateDismantle(
                        player, Level.OVERWORLD, posB, shaftId, shaftBe1, 540L, true, false, true, true, false));
    }

    @Test
    void trainHvacFuelPolicyAndPumpAuthorization() {
        assertEquals(0, TrainHvacRules.fuelDrainAmountForTick(
                TrainHvacRules.FuelPolicy.FIXED_STANDBY_WHEN_IDLE, true, 500, 0));
        assertEquals(1, TrainHvacRules.fuelDrainAmountForTick(
                TrainHvacRules.FuelPolicy.FIXED_STANDBY_WHEN_IDLE, true, 500, 3));
        assertEquals(0, TrainHvacRules.fuelDrainAmountForTick(
                TrainHvacRules.FuelPolicy.FIXED_STANDBY_WHEN_IDLE, false, 500, 3));

        assertEquals(0, TrainHvacRules.fuelDrainAmountForTick(
                TrainHvacRules.FuelPolicy.SCALED_BY_VENTS, true, 500, 0));
        assertEquals(3, TrainHvacRules.fuelDrainAmountForTick(
                TrainHvacRules.FuelPolicy.SCALED_BY_VENTS, true, 500, 3));

        assertEquals(1, TrainHvacRules.fuelDrainAmountForTick(
                TrainHvacRules.FuelPolicy.FIXED_ALWAYS_ON_REDSTONE, true, 500, 0));
        assertEquals(0, TrainHvacRules.fuelDrainAmountForTick(
                TrainHvacRules.FuelPolicy.FIXED_ALWAYS_ON_REDSTONE, true, 0, 2));

        // Batch 1231：接入加压管道的烟囱出风口温暖/凉爽起始等级为 V（放大值 4），随预热升至 maxLevel
        assertEquals(4, TrainHvacRules.effectAmplifier(0, 1200, 5));
        assertEquals(4, TrainHvacRules.effectAmplifier(600, 1200, 5));
        assertEquals(4, TrainHvacRules.effectAmplifier(1200, 1200, 5));
        assertEquals(4, TrainHvacRules.effectAmplifier(5000, 1200, 5));
        assertEquals(4, TrainHvacRules.effectAmplifier(0, 1200, 8));
        assertEquals(5, TrainHvacRules.effectAmplifier(600, 1200, 8));
        assertEquals(7, TrainHvacRules.effectAmplifier(1200, 1200, 8));
        assertEquals(2, TrainHvacRules.effectAmplifier(0, 1200, 3));

        // 决策页最终锁定值（Q4 / Q5 / Q7）
        assertEquals(TrainHvacRules.VentProfile.MID_TIER, TrainHvacRules.VENT_PROFILE);
        assertEquals(TrainHvacRules.FuelPolicy.SCALED_BY_VENTS, TrainHvacRules.FUEL_POLICY);
        assertTrue(TrainHvacRules.ALLOW_ALL_SIX_PUMP_FACES);
        assertFalse(TrainHvacRules.ALLOW_MULTI_PUMP_PER_MACHINE);

        // Q5 补充要求：车上活跃玩家判定（死亡、旁观、坐在坐垫上挂机均不出风）
        assertTrue(TrainHvacRules.isPlayerActiveForVent(true, false, false));
        assertFalse(TrainHvacRules.isPlayerActiveForVent(true, false, true));
        assertFalse(TrainHvacRules.isPlayerActiveForVent(false, false, false));
        assertFalse(TrainHvacRules.isPlayerActiveForVent(true, true, false));

        boolean prevSix = TrainHvacRules.ALLOW_ALL_SIX_PUMP_FACES;
        boolean prevMulti = TrainHvacRules.ALLOW_MULTI_PUMP_PER_MACHINE;
        try {
            TrainHvacRules.ALLOW_ALL_SIX_PUMP_FACES = true;
            TrainHvacRules.ALLOW_MULTI_PUMP_PER_MACHINE = true;
            assertTrue(TrainHvacRules.isAllowedPumpFace(Direction.UP));
            assertTrue(TrainHvacRules.isAuthorizedMachinePump(
                    Direction.EAST, List.of(Direction.EAST, Direction.WEST),
                    Map.of(Direction.EAST, 64f, Direction.WEST, 128f)));

            TrainHvacRules.ALLOW_ALL_SIX_PUMP_FACES = false;
            assertFalse(TrainHvacRules.isAllowedPumpFace(Direction.UP));
            assertTrue(TrainHvacRules.isAllowedPumpFace(Direction.NORTH));

            TrainHvacRules.ALLOW_MULTI_PUMP_PER_MACHINE = false;
            assertFalse(TrainHvacRules.isAuthorizedMachinePump(
                    Direction.EAST, List.of(Direction.EAST, Direction.WEST),
                    Map.of(Direction.EAST, 64f, Direction.WEST, 128f)));
            assertTrue(TrainHvacRules.isAuthorizedMachinePump(
                    Direction.WEST, List.of(Direction.EAST, Direction.WEST),
                    Map.of(Direction.EAST, 64f, Direction.WEST, 128f)));
        } finally {
            TrainHvacRules.ALLOW_ALL_SIX_PUMP_FACES = prevSix;
            TrainHvacRules.ALLOW_MULTI_PUMP_PER_MACHINE = prevMulti;
        }
    }
}
