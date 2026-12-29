package dimblend.experience.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simibubi.create.content.trains.track.TrackShape;
import dimblend.experience.client.headlight.SculkTransmitterOutlineRenderer;
import dimblend.experience.compat.cdg.DieselSculkRules;
import dimblend.experience.compat.cdg.DieselSculkRules.EngineKind;
import dimblend.experience.compat.cdg.SmallDieselTopInputRules;
import dimblend.experience.compat.create.ClutchCouplingLogic;
import dimblend.experience.compat.deeperdarker.SculkTransmitterRules;
import dimblend.experience.compat.deeperdarker.SculkTransmitterRules.SessionVerdict;
import dimblend.experience.compat.dolls.DollEntityToBlockRecipe;
import dimblend.experience.compat.railways.WideGaugeTrackCollisionRules;
import dimblend.experience.compat.sable.SableSleepTrackingRules;
import dimblend.experience.compat.sable.TrainSculkShriekerRules;
import dimblend.experience.compat.simurail.ConsistBrakeStrength;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

/**
 * 批次 1229 纯规则单元测试（含玩家决策页确认的全部 5 项变更）。
 */
class Batch1229ExperienceRulesTest {

    @Test
    void smallDieselTopInputOnlyHorizontalAndHidesRotationBoxWhenConnected() {
        for (Direction d : new Direction[] {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            assertTrue(SmallDieselTopInputRules.allowsTopFluidInput(d));
            assertTrue(SmallDieselTopInputRules.hidesRotationBox(d, true));
            assertFalse(SmallDieselTopInputRules.hidesRotationBox(d, false));
        }
        assertFalse(SmallDieselTopInputRules.allowsTopFluidInput(Direction.UP));
        assertFalse(SmallDieselTopInputRules.allowsTopFluidInput(Direction.DOWN));
        assertFalse(SmallDieselTopInputRules.hidesRotationBox(Direction.UP, true));
    }

    @Test
    void wideGaugeCollisionWidensOnlyXAxisTracksAndPreservesThicknessAndEmpty() {
        VoxelShape orig2px = Block.box(0, 0, 0, 16, 2, 16);
        VoxelShape orig8px = Block.box(0, 0, 0, 16, 8, 16);

        // X 轴宽轨（XO/TE/TW）：沿 Z 轴扩至 [-1, +2] 三格宽，厚度严格保持 2/16 与 8/16
        for (TrackShape shape : List.of(TrackShape.XO, TrackShape.TE, TrackShape.TW)) {
            VoxelShape wide2 = WideGaugeTrackCollisionRules.expandIfNonEmpty(orig2px, shape);
            assertEquals(-1.0D, wide2.min(Direction.Axis.Z), 1e-6);
            assertEquals(2.0D, wide2.max(Direction.Axis.Z), 1e-6);
            assertEquals(0.0D, wide2.min(Direction.Axis.X), 1e-6);
            assertEquals(1.0D, wide2.max(Direction.Axis.X), 1e-6);
            assertEquals(2.0D / 16.0D, wide2.max(Direction.Axis.Y), 1e-6);

            VoxelShape wide8 = WideGaugeTrackCollisionRules.expandIfNonEmpty(orig8px, shape);
            assertEquals(-1.0D, wide8.min(Direction.Axis.Z), 1e-6);
            assertEquals(2.0D, wide8.max(Direction.Axis.Z), 1e-6);
            assertEquals(8.0D / 16.0D, wide8.max(Direction.Axis.Y), 1e-6);
        }

        // 无碰撞箱宽轨维持空形状
        assertTrue(WideGaugeTrackCollisionRules.expandIfNonEmpty(Shapes.empty(), TrackShape.XO).isEmpty());
        // 按决策页口径：非 X 轴（ZO/PD/ND/坡道/交叉）原样保持
        for (TrackShape other : List.of(TrackShape.ZO, TrackShape.PD, TrackShape.ND, TrackShape.CR_O, TrackShape.AE)) {
            assertEquals(orig2px, WideGaugeTrackCollisionRules.expandIfNonEmpty(orig2px, other));
        }
    }

    @Test
    void dieselSculkRulesAndSilencerDecisions() {
        assertEquals(160, DieselSculkRules.INTERVAL_TICKS);
        // 无消音器
        assertEquals(24, DieselSculkRules.effectiveRadius(EngineKind.SMALL, false));
        assertEquals(48, DieselSculkRules.effectiveRadius(EngineKind.MODULAR, false));
        assertEquals(48, DieselSculkRules.effectiveRadius(EngineKind.HUGE, false));
        // 有消音器：小型/单台模块化静音，大型减半至 24 格
        assertEquals(0, DieselSculkRules.effectiveRadius(EngineKind.SMALL, true));
        assertEquals(0, DieselSculkRules.effectiveRadius(EngineKind.MODULAR, true));
        assertEquals(24, DieselSculkRules.effectiveRadius(EngineKind.HUGE, true));
        // 消音器安装权限：连组模块化（length > 1）禁止
        assertTrue(DieselSculkRules.canInstallSilencer(EngineKind.SMALL, 1));
        assertTrue(DieselSculkRules.canInstallSilencer(EngineKind.MODULAR, 1));
        assertFalse(DieselSculkRules.canInstallSilencer(EngineKind.MODULAR, 2));
        assertFalse(DieselSculkRules.canInstallSilencer(EngineKind.MODULAR, 5));
        assertTrue(DieselSculkRules.canInstallSilencer(EngineKind.HUGE, 1));
        // 非主控模块化段不重复计时
        assertEquals(0, DieselSculkRules.activePulseRadius(EngineKind.MODULAR, true, false, false));
        assertEquals(48, DieselSculkRules.activePulseRadius(EngineKind.MODULAR, true, true, false));
        // 声波粒子飞行时间钳在 20..60 tick
        assertEquals(20, DieselSculkRules.particleArrivalTicks(2.0D));
        assertEquals(30, DieselSculkRules.particleArrivalTicks(24.0D));
        assertEquals(60, DieselSculkRules.particleArrivalTicks(48.0D));
    }

    @Test
    void shriekerRemoteThresholdsAndTrainExclusionGeometry() {
        assertFalse(TrainSculkShriekerRules.needsRemoteShriekSound(50.0D));
        assertTrue(TrainSculkShriekerRules.needsRemoteShriekSound(80.0D));
        assertFalse(TrainSculkShriekerRules.needsRemoteDarkness(30.0D));
        assertTrue(TrainSculkShriekerRules.needsRemoteDarkness(45.0D));
        assertFalse(TrainSculkShriekerRules.needsRemoteReplySound(60.0D));
        assertTrue(TrainSculkShriekerRules.needsRemoteReplySound(90.0D));

        AABB train = TrainSculkShriekerRules.expandTrainExclusion(new AABB(10, 64, 10, 20, 69, 14));
        List<AABB> boxes = List.of(train);
        // 车底、车内、车顶、贴车壁均拒绝
        assertFalse(TrainSculkShriekerRules.isClearOfAllTrains(15, 62, 12, boxes), "车底禁刷");
        assertFalse(TrainSculkShriekerRules.isClearOfAllTrains(15, 65, 12, boxes), "车内禁刷");
        assertFalse(TrainSculkShriekerRules.isClearOfAllTrains(15, 70, 12, boxes), "车顶禁刷");
        assertFalse(TrainSculkShriekerRules.isClearOfAllTrains(15, 64, 15, boxes), "贴车壁禁刷");
        // 列车外围地面放行
        assertTrue(TrainSculkShriekerRules.isClearOfAllTrains(15, 64, 18, boxes));
        assertTrue(TrainSculkShriekerRules.isClearOfAllTrains(5, 64, 12, boxes));

        // Kimi 审计 B-1 回归：车上 plot 网格尖啸器必须投影到主世界坐标作为搜索原点，且列车归属异常时闭环拒刷
        BlockPos plotShrieker = new BlockPos(20_480_010, 65, 20_480_010);
        Vec3 worldProjected = new Vec3(120.4D, 66.2D, -45.7D);
        assertEquals(new BlockPos(120, 66, -46),
                TrainSculkShriekerRules.resolveSummonSearchOrigin(true, plotShrieker, worldProjected));
        assertEquals(new BlockPos(50, 64, 50),
                TrainSculkShriekerRules.resolveSummonSearchOrigin(false, new BlockPos(50, 64, 50), worldProjected));
        assertEquals(Optional.of(false), TrainSculkShriekerRules.fallbackOnSpawnerFailure(true));
        assertEquals(Optional.empty(), TrainSculkShriekerRules.fallbackOnSpawnerFailure(false));
    }

    @Test
    void sculkTransmitterRegionAndProximityOutlineAlpha() {
        assertTrue(SculkTransmitterRules.REQUIRE_FORCELOADED_TRAIN);
        assertTrue(SculkTransmitterRules.sameRegionPure(true, true, 1024, 100, 900));
        assertFalse(SculkTransmitterRules.sameRegionPure(true, true, 1024, 100, 1100));
        assertFalse(SculkTransmitterRules.sameRegionPure(false, true, 1024, 100, 100));
        assertTrue(SculkTransmitterRules.sameRegionPure(true, false, 0, 100, 99999));

        // Kimi 审计 B-2 回归：精确会话判定与多传讯器独立性
        assertEquals(SessionVerdict.VALID,
                SculkTransmitterRules.evaluateActiveSession(true, true, true, true));
        assertEquals(SessionVerdict.MISSING_TRANSMITTER,
                SculkTransmitterRules.evaluateActiveSession(false, true, true, true));
        assertEquals(SessionVerdict.BLOCK_MISSING,
                SculkTransmitterRules.evaluateActiveSession(true, false, true, true));
        assertEquals(SessionVerdict.OFF_TRAIN,
                SculkTransmitterRules.evaluateActiveSession(true, true, false, true));
        assertEquals(SessionVerdict.DIFFERENT_REGION,
                SculkTransmitterRules.evaluateActiveSession(true, true, true, false));

        assertTrue(SculkTransmitterOutlineRenderer.proximityAlpha(3.0D, 0.0D) > 0.5F);
        assertTrue(SculkTransmitterOutlineRenderer.proximityAlpha(10.0D, 0.0D) > 0.0F);
        assertEquals(0.0F, SculkTransmitterOutlineRenderer.proximityAlpha(12.1D, 0.0D), 1e-6F);
        assertEquals(0.0F, SculkTransmitterOutlineRenderer.proximityAlpha(Double.NaN, 0.0D), 1e-6F);
    }

    @Test
    void dollEntityToBlockHelpersHandleCustomIdAndEmptyInput() {
        CompoundTag tag = new CompoundTag();
        assertEquals(null, DollEntityToBlockRecipe.extractCustomDollId(tag));
        tag.putString("custom_doll_id", "   ");
        assertEquals(null, DollEntityToBlockRecipe.extractCustomDollId(tag));
        tag.putString("custom_doll_id", "custom_maid_01");
        assertEquals("custom_maid_01", DollEntityToBlockRecipe.extractCustomDollId(tag));
        assertTrue(DollEntityToBlockRecipe.convertToBlockDoll(null).isEmpty());
        assertTrue(DollEntityToBlockRecipe.convertToBlockDoll(ItemStack.EMPTY).isEmpty());
        assertTrue(DollEntityToBlockRecipe.singleNonEmptyStack(CraftingInput.EMPTY).isEmpty());
    }

    @Test
    void consistBrakeCombineAndClutchParticleConstants() {
        assertEquals(0.8D, ConsistBrakeStrength.combine(0.0D, 0.8D), 1e-9);
        assertEquals(1.0D, ConsistBrakeStrength.combine(1.5D, 0.2D), 1e-9);
        assertEquals(0.0D, ConsistBrakeStrength.combine(Double.NaN, -1.0D), 1e-9);
        assertTrue(ClutchCouplingLogic.DUST_PARTICLE_COUNT >= 20);
        assertTrue(ClutchCouplingLogic.REJECT_PARTICLE_COUNT >= 12);
        assertEquals(new Vec3(10.5D, 64.6875D, 20.5D),
                SableSleepTrackingRules.bedAnchorLocal(new BlockPos(10, 64, 20)));
        assertEquals(new Vec3(10.5D, 64.8875D, 20.5D),
                SableSleepTrackingRules.bedCameraLocal(new BlockPos(10, 64, 20), 0.2D));
        assertEquals(new Vec3(10.5D, 64.6875D, 20.5D),
                SableSleepTrackingRules.bedCameraLocal(new BlockPos(10, 64, 20), Double.NaN));
    }
}
