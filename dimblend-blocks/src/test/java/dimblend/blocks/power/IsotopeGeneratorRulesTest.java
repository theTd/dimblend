package dimblend.blocks.power;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dimblend.blocks.power.isotope.IsotopeGeneratorBlockEntity;
import dimblend.blocks.power.isotope.IsotopeGeneratorRules;
import dimblend.blocks.power.isotope.IsotopeGeneratorStructure;
import dimblend.blocks.power.isotope.IsotopeOrphanCleanupData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * 同位素发电机纯规则自检：常量、工作维度/分带表、发电/缓冲/抽取/输出计算与燃料棒动画相位。
 */
class IsotopeGeneratorRulesTest {

    private static final double EPS = 1.0E-9D;

    @Test
    void constantsMatchDesign() {
        assertEquals(2000, IsotopeGeneratorRules.RATED_FE_PER_SECOND);
        assertEquals(100, IsotopeGeneratorRules.RATED_FE_PER_TICK);
        assertEquals(100_000, IsotopeGeneratorRules.CAPACITY);
        assertEquals(10_000, IsotopeGeneratorRules.MAX_EXTRACT_PER_CALL);
        assertEquals(2500, IsotopeGeneratorRules.PUSH_PER_PORT_PER_TICK);
        assertEquals(10, IsotopeGeneratorRules.ROD_SINK_TICKS);
        assertEquals(10, IsotopeGeneratorRules.ROD_HOLD_TICKS);
        assertEquals(40, IsotopeGeneratorRules.ROD_RISE_TICKS);
        assertEquals(60, IsotopeGeneratorRules.ROD_SLOT_TICKS);
        assertEquals(240, IsotopeGeneratorRules.ROD_CYCLE_TICKS);
        assertEquals(1.0F, IsotopeGeneratorRules.ROD_MAX_DIP, 1.0E-6F);
        assertEquals(IsotopeGeneratorRules.RodEasing.ACCEL_DROP_SMOOTH_LIFT, IsotopeGeneratorRules.ACTIVE_ROD_EASING);
        assertEquals(20, IsotopeGeneratorRules.REGION_REFRESH_TICKS);
        assertEquals(20, IsotopeGeneratorRules.DISPLAY_SYNC_TICKS);
        assertEquals(4, IsotopeGeneratorRules.ROD_COUNT);
        assertEquals(100, IsotopeGeneratorRules.RATED_FE_PER_SECOND / 20, "20 tick = 1 s");
    }

    // ------------------------------------------------------------------ 工作区域

    @Test
    void workingDimensions() {
        assertTrue(IsotopeGeneratorRules.isWorkingDimension("minecraft:the_nether"));
        assertTrue(IsotopeGeneratorRules.isWorkingDimension("minecraft:the_end"));
        assertTrue(IsotopeGeneratorRules.isWorkingDimension("voidscape:void"));
        assertFalse(IsotopeGeneratorRules.isWorkingDimension("minecraft:overworld"));
        assertFalse(IsotopeGeneratorRules.isWorkingDimension("aether:the_aether"));
        assertFalse(IsotopeGeneratorRules.isWorkingDimension("twilightforest:twilight_forest"));
        assertFalse(IsotopeGeneratorRules.isWorkingDimension("eternal_starlight:starlight"));
        assertFalse(IsotopeGeneratorRules.isWorkingDimension("dimblend:rotating"), "旋转维度必须再看分带");
        assertFalse(IsotopeGeneratorRules.isWorkingDimension(null));
    }

    @Test
    void workingLanes() {
        assertTrue(IsotopeGeneratorRules.isWorkingLane("nether"));
        assertTrue(IsotopeGeneratorRules.isWorkingLane("end"));
        assertTrue(IsotopeGeneratorRules.isWorkingLane("voidscape"));
        assertFalse(IsotopeGeneratorRules.isWorkingLane("surface"));
        assertFalse(IsotopeGeneratorRules.isWorkingLane("aether"));
        assertFalse(IsotopeGeneratorRules.isWorkingLane("twilight"));
        assertFalse(IsotopeGeneratorRules.isWorkingLane("starlight"));
        assertFalse(IsotopeGeneratorRules.isWorkingLane("unknown"));
        assertFalse(IsotopeGeneratorRules.isWorkingLane(""));
        assertFalse(IsotopeGeneratorRules.isWorkingLane(null));
    }

    @Test
    void workingRegionDispatch() {
        assertTrue(IsotopeGeneratorRules.isWorkingRegion("minecraft:the_nether", "unknown"));
        assertTrue(IsotopeGeneratorRules.isWorkingRegion("minecraft:the_end", ""));
        assertTrue(IsotopeGeneratorRules.isWorkingRegion("voidscape:void", null));
        assertTrue(IsotopeGeneratorRules.isWorkingRegion("dimblend:rotating", "nether"));
        assertTrue(IsotopeGeneratorRules.isWorkingRegion("dimblend:rotating", "end"));
        assertTrue(IsotopeGeneratorRules.isWorkingRegion("dimblend:rotating", "voidscape"));
        assertFalse(IsotopeGeneratorRules.isWorkingRegion("dimblend:rotating", "surface"));
        assertFalse(IsotopeGeneratorRules.isWorkingRegion("dimblend:rotating", "aether"));
        assertFalse(IsotopeGeneratorRules.isWorkingRegion("dimblend:rotating", "unknown"));
        assertFalse(IsotopeGeneratorRules.isWorkingRegion("minecraft:overworld", "nether"), "非旋转维度的 lane 不参与判定");
        assertFalse(IsotopeGeneratorRules.isWorkingRegion("aether:the_aether", "nether"));
        assertFalse(IsotopeGeneratorRules.isWorkingRegion(null, "nether"));
    }

    // ------------------------------------------------------------------ 发电 / 储能 / 抽取

    @Test
    void generatePerTickRequiresBothActiveAndWorkingRegion() {
        assertEquals(100, IsotopeGeneratorRules.generatePerTick(true, true));
        assertEquals(0, IsotopeGeneratorRules.generatePerTick(true, false));
        assertEquals(0, IsotopeGeneratorRules.generatePerTick(false, true));
        assertEquals(0, IsotopeGeneratorRules.generatePerTick(false, false));
    }

    @Test
    void nextStoredClampsAtCapacity() {
        assertEquals(100, IsotopeGeneratorRules.nextStored(0, true, true));
        assertEquals(99_900, IsotopeGeneratorRules.nextStored(99_800, true, true));
        assertEquals(100_000, IsotopeGeneratorRules.nextStored(99_950, true, true), "加 100 后封顶在 CAPACITY");
        assertEquals(100_000, IsotopeGeneratorRules.nextStored(100_000, true, true), "满仓封顶不溢出");
        assertEquals(100_000, IsotopeGeneratorRules.nextStored(99_999, true, true));
        assertEquals(500, IsotopeGeneratorRules.nextStored(500, true, false), "不工作区域不涨");
        assertEquals(500, IsotopeGeneratorRules.nextStored(500, false, true), "休眠不涨");
        assertEquals(100, IsotopeGeneratorRules.nextStored(-10, true, true), "负值先夹回 0 再按发电 +100");
    }

    @Test
    void clampStoredAndExtractable() {
        assertEquals(0, IsotopeGeneratorRules.clampStored(-5));
        assertEquals(42, IsotopeGeneratorRules.clampStored(42));
        assertEquals(100_000, IsotopeGeneratorRules.clampStored(200_000));

        assertEquals(3000, IsotopeGeneratorRules.extractable(5000, 3000));
        assertEquals(5000, IsotopeGeneratorRules.extractable(5000, 50_000));
        assertEquals(10_000, IsotopeGeneratorRules.extractable(50_000, 50_000), "单次抽取封顶 MAX_EXTRACT_PER_CALL");
        assertEquals(0, IsotopeGeneratorRules.extractable(0, 500));
        assertEquals(0, IsotopeGeneratorRules.extractable(1000, -5));
        assertEquals(0, IsotopeGeneratorRules.extractable(1000, 0));
        assertEquals(10_000, IsotopeGeneratorRules.extractable(200_000, 20_000),
                "存量夹回 CAPACITY 后仍受单次上限 MAX_EXTRACT_PER_CALL=10000 约束");
    }

    @Test
    void outputPerSecondScalesWithStoredAndIsCappedAtRated() {
        assertEquals(0.0D, IsotopeGeneratorRules.outputPerSecond(0), EPS);
        assertEquals(200.0D, IsotopeGeneratorRules.outputPerSecond(10), EPS, "10 FE 只能撑 1/20 秒 × 2000 = 200 FE/s");
        assertEquals(2000.0D, IsotopeGeneratorRules.outputPerSecond(100), EPS, "100 FE 足够支撑 1 秒满速 2000 FE/s");
        assertEquals(2000.0D, IsotopeGeneratorRules.outputPerSecond(100_000), EPS, "封顶额定 2000 FE/s");
        assertEquals(0.0D, IsotopeGeneratorRules.outputPerSecond(-20), EPS);
    }

    // ------------------------------------------------------------------ 燃料棒动画

    @Test
    void rodDipIsZeroWhenInactiveOrOutsideActiveSlot() {
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(0, 15L, 0.0F, false), 1.0E-6F, "休眠恒为 0");
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(1, 0L, 0.0F, true), 1.0E-6F, "错开的棒在静止段");
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(0, 120L, 0.0F, true), 1.0E-6F, "local=120 不在 [0,60)");
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(0, 240L, 0.0F, true), 1.0E-5F, "周期起点归零");
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(0, 60L, 0.0F, true), 1.0E-5F, "local=60 边界回到 0");
    }

    @Test
    void rodDipFollowsSinkHoldRiseScheduleStaggeredBy60Ticks() {
        // 每根能量棒：0..10t 下沉 1 格，10..20t 底部停顿 -1.0，20..60t 缓慢抬起回 0，四根依次轮流（60t 步进）
        for (int rod = 0; rod < 4; rod++) {
            long base = rod * 60L;
            assertEquals(0.0F, IsotopeGeneratorRules.rodDip(rod, base, 0.0F, true), 1.0E-5F, "起点在顶部 rod=" + rod);
            assertEquals(-0.25F, IsotopeGeneratorRules.rodDip(rod, base + 5L, 0.0F, true), 1.0E-5F, "加速下沉中点(0.5^2=0.25) rod=" + rod);
            // 停顿段 [10, 20] 全程保持 -1.0
            assertEquals(-1.0F, IsotopeGeneratorRules.rodDip(rod, base + 10L, 0.0F, true), 1.0E-5F, "下沉到底 rod=" + rod);
            assertEquals(-1.0F, IsotopeGeneratorRules.rodDip(rod, base + 15L, 0.0F, true), 1.0E-5F, "停顿中点 rod=" + rod);
            assertEquals(-1.0F, IsotopeGeneratorRules.rodDip(rod, base + 20L, 0.0F, true), 1.0E-5F, "停顿终点 rod=" + rod);
            // 缓慢抬起段 [20, 60] 中点在 +40t 处回到 -0.5
            assertEquals(-0.5F, IsotopeGeneratorRules.rodDip(rod, base + 40L, 0.0F, true), 1.0E-5F, "抬起中点 rod=" + rod);
            assertEquals(0.0F, IsotopeGeneratorRules.rodDip(rod, base + 60L, 0.0F, true), 1.0E-5F, "抬起回顶 rod=" + rod);
            // 同刻其余 3 根静止在顶部
            for (int other = 0; other < 4; other++) {
                if (other != rod) {
                    assertEquals(0.0F, IsotopeGeneratorRules.rodDip(other, base + 15L, 0.0F, true), 1.0E-6F);
                }
            }
        }
        // partialTick 参与相位：t=4, partial=0.5 → local=4.5，二次加速 (4.5/10)^2 = 0.2025
        float expected = (float) (-1.0D * (0.45D * 0.45D));
        assertEquals(expected, IsotopeGeneratorRules.rodDip(0, 4L, 0.5F, true), 1.0E-5F);
        // 非整数 tick 重载等价于 partialTick=0
        assertEquals(IsotopeGeneratorRules.rodDip(0, 15L, 0.0F, true), IsotopeGeneratorRules.rodDip(0, 15L, true), 1.0E-6F);
    }

    @Test
    void rodDipEasingVariantsAreMonotonicAndBounded() {
        for (IsotopeGeneratorRules.RodEasing easing : IsotopeGeneratorRules.RodEasing.values()) {
            // 下沉段单调递减（0 -> -1）
            float prev = 0.0F;
            for (int t = 0; t <= 10; t++) {
                float dip = IsotopeGeneratorRules.rodDip(0, t, 0.0F, true, easing);
                assertTrue(dip <= prev + 1.0E-6F, easing + " sink monotonic at t=" + t);
                assertTrue(dip >= -1.0F - 1.0E-5F && dip <= 1.0E-5F);
                prev = dip;
            }
            assertEquals(-1.0F, prev, 1.0E-5F, easing + " reaches -1.0 at t=10");
            // 停顿段恒定 -1.0
            for (int t = 10; t <= 20; t++) {
                assertEquals(-1.0F, IsotopeGeneratorRules.rodDip(0, t, 0.0F, true, easing), 1.0E-5F);
            }
            // 抬起段单调递增（-1 -> 0）
            prev = -1.0F;
            for (int t = 20; t <= 60; t++) {
                float dip = IsotopeGeneratorRules.rodDip(0, t, 0.0F, true, easing);
                assertTrue(dip >= prev - 1.0E-6F, easing + " rise monotonic at t=" + t);
                assertTrue(dip >= -1.0F - 1.0E-5F && dip <= 1.0E-5F);
                prev = dip;
            }
            assertEquals(0.0F, prev, 1.0E-5F, easing + " returns to 0 at t=60");
        }
        // ACCEL_DROP_SMOOTH_LIFT 下沉前半段较缓（p=0.5 → -0.25）
        assertEquals(-0.25F, IsotopeGeneratorRules.rodDip(
                0, 5L, 0.0F, true, IsotopeGeneratorRules.RodEasing.ACCEL_DROP_SMOOTH_LIFT), 1.0E-5F);
        // LINEAR 精确线性（t=2 → -0.2，t=30 → -0.75）
        assertEquals(-0.2F, IsotopeGeneratorRules.rodDip(
                0, 2L, 0.0F, true, IsotopeGeneratorRules.RodEasing.LINEAR), 1.0E-5F);
        assertEquals(-0.75F, IsotopeGeneratorRules.rodDip(
                0, 30L, 0.0F, true, IsotopeGeneratorRules.RodEasing.LINEAR), 1.0E-5F);
    }

    @Test
    void structuralBlockProxiesGogglesAndHasNonAirParticleModels() throws Exception {
        // 批次 1230：外侧结构块实现 Create IProxyHoveringInformation 将护目镜透传给内核
        Class<?> structuralClass = Class.forName(
                "dimblend.blocks.compat.create.power.WrenchableIsotopeGeneratorStructuralBlock");
        Class<?> proxyIface = Class.forName(
                "com.simibubi.create.api.equipment.goggles.IProxyHoveringInformation");
        assertTrue(proxyIface.isAssignableFrom(structuralClass),
                "WrenchableIsotopeGeneratorStructuralBlock 必须实现 IProxyHoveringInformation");
        var method = structuralClass.getDeclaredMethod(
                "getInformationSource", net.minecraft.world.level.Level.class, BlockPos.class,
                net.minecraft.world.level.block.state.BlockState.class);
        assertEquals(BlockPos.class, method.getReturnType());

        // 结构块与创造伪装方块均使用非 air 粒子模型，避免破坏时出现紫黑丢失材质粒子
        for (String modelPath : java.util.List.of(
                "assets/dimblend_blocks/models/block/isotope_generator_structural.json",
                "assets/dimblend_blocks/models/block/creative_copycat_particle.json")) {
            try (var in = IsotopeGeneratorRulesTest.class.getClassLoader().getResourceAsStream(modelPath)) {
                assertTrue(in != null, "Missing particle model: " + modelPath);
                String json = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                assertTrue(json.contains("\"particle\""), modelPath + " must define particle texture");
                assertFalse(json.contains("minecraft:block/air"), modelPath + " must not point to air");
            }
        }
    }

    @Test
    void blockEntityOverridesUpdatePacketAndStructureSetActiveReturnsSyncResult() throws NoSuchMethodException {
        // B2 回归：覆写 getUpdatePacket() 确保 sendBlockUpdated 下发客户端同步包
        var updatePacket = IsotopeGeneratorBlockEntity.class.getDeclaredMethod("getUpdatePacket");
        assertEquals(IsotopeGeneratorBlockEntity.class, updatePacket.getDeclaringClass());
        // B11 回归：setActive 返回 boolean 表示 27 格是否全部就绪，未加载角点延迟对账
        var setActive = IsotopeGeneratorStructure.class.getDeclaredMethod(
                "setActive", ServerLevel.class, BlockPos.class, boolean.class);
        assertEquals(boolean.class, setActive.getReturnType());
    }

    @Test
    void crossChunkDismantleBindsDropToCoreAndTracksFootprintChunks() {
        // R2-3 回归：整机掉落严格绑定到有效核心回收，孤立残留格绝不重复掉落
        assertTrue(IsotopeGeneratorStructure.shouldDropOnRemove(true, true));
        assertFalse(IsotopeGeneratorStructure.shouldDropOnRemove(true, false), "未回收有效核心绝不掉整机");
        assertFalse(IsotopeGeneratorStructure.shouldDropOnRemove(false, true), "创造/非玩家拆除不掉整机");
        assertFalse(IsotopeGeneratorStructure.shouldDropOnRemove(false, false));

        // 位于四区块角点 (15, 64, 15) 的核心：3x3x3 占地 [14..16]×[14..16] 跨越 (0,0),(1,0),(0,1),(1,1)
        BlockPos cornerCore = new BlockPos(15, 64, 15);
        assertTrue(IsotopeOrphanCleanupData.footprintTouchesChunk(cornerCore, 0, 0));
        assertTrue(IsotopeOrphanCleanupData.footprintTouchesChunk(cornerCore, 1, 0));
        assertTrue(IsotopeOrphanCleanupData.footprintTouchesChunk(cornerCore, 0, 1));
        assertTrue(IsotopeOrphanCleanupData.footprintTouchesChunk(cornerCore, 1, 1));
        assertFalse(IsotopeOrphanCleanupData.footprintTouchesChunk(cornerCore, 2, 0));
        assertFalse(IsotopeOrphanCleanupData.footprintTouchesChunk(cornerCore, -1, 0));

        // 位于区块内部 (8, 64, 8) 的核心：仅占 (0,0)
        BlockPos interiorCore = new BlockPos(8, 64, 8);
        assertTrue(IsotopeOrphanCleanupData.footprintTouchesChunk(interiorCore, 0, 0));
        assertFalse(IsotopeOrphanCleanupData.footprintTouchesChunk(interiorCore, 1, 0));

        // 持久化队列检索命中的角点核心
        IsotopeOrphanCleanupData data = new IsotopeOrphanCleanupData();
        assertTrue(data.isEmpty());
        data.add(cornerCore);
        assertEquals(1, data.coresTouchingChunk(1, 1).size());
        assertEquals(0, data.coresTouchingChunk(2, 2).size());
        data.remove(cornerCore);
        assertTrue(data.isEmpty());
    }

    @Test
    void powerClientEagerlyInitializesPartialModelsAndConnectedTextures() throws Exception {
        // Audit 2 回归：PowerClient#register 必须在 Create 守卫内显式调用 IsotopeGeneratorRenderer#init 与 SolarPanelCT#init
        try (var in = IsotopeGeneratorRulesTest.class.getClassLoader()
                .getResourceAsStream("dimblend/blocks/power/client/PowerClient.class")) {
            assertTrue(in != null, "PowerClient.class must exist");
            var cn = new org.objectweb.asm.tree.ClassNode();
            new org.objectweb.asm.ClassReader(in).accept(cn, org.objectweb.asm.ClassReader.SKIP_DEBUG);
            boolean callsRodInit = false;
            boolean callsCtInit = false;
            for (var m : cn.methods) {
                if (!"register".equals(m.name)) {
                    continue;
                }
                for (var insn : m.instructions) {
                    if (insn instanceof org.objectweb.asm.tree.MethodInsnNode mi) {
                        if ("dimblend/blocks/power/client/isotope/IsotopeGeneratorRenderer".equals(mi.owner)
                                && "init".equals(mi.name)) {
                            callsRodInit = true;
                        }
                        if ("dimblend/blocks/power/client/solar/SolarPanelCT".equals(mi.owner)
                                && "init".equals(mi.name)) {
                            callsCtInit = true;
                        }
                    }
                }
            }
            assertTrue(callsRodInit, "PowerClient#register 必须在模型烘焙前显式触发 IsotopeGeneratorRenderer.init()");
            assertTrue(callsCtInit, "PowerClient#register 必须在主线程显式触发 SolarPanelCT.init()");
        }
    }
}