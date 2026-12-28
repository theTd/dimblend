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
        assertEquals(80, IsotopeGeneratorRules.ROD_CYCLE_TICKS);
        assertEquals(0.375F, IsotopeGeneratorRules.ROD_MAX_DIP, 1.0E-6F);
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
    void rodDipIsZeroWhenInactiveOrBetweenCycles() {
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(0, 10L, 0.0F, false), 1.0E-6F, "休眠恒为 0");
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(1, 0L, 0.0F, true), 1.0E-6F, "错开的棒在静止段");
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(0, 40L, 0.0F, true), 1.0E-6F, "local=40 不在 [0,20)");
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(0, 80L, 0.0F, true), 1.0E-5F, "周期起点 sin(0)=0");
        // local 恰为 20（边界）：sin(π)=0（浮点误差容差内）
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(0, 20L, 0.0F, true), 1.0E-5F, "local=20 边界回到 0");
    }

    @Test
    void rodDipPhasesAreStaggeredBy20TicksAndReachMaxAtMidpoint() {
        // 第 0 根在 t=10 时正处于最深点 -0.375
        assertEquals(-0.375F, IsotopeGeneratorRules.rodDip(0, 10L, 0.0F, true), 1.0E-5F);
        // 第 1 根整体滞后 20 tick：t=30 时最深
        assertEquals(-0.375F, IsotopeGeneratorRules.rodDip(1, 30L, 0.0F, true), 1.0E-5F);
        assertEquals(-0.375F, IsotopeGeneratorRules.rodDip(2, 50L, 0.0F, true), 1.0E-5F);
        assertEquals(-0.375F, IsotopeGeneratorRules.rodDip(3, 70L, 0.0F, true), 1.0E-5F);
        // 同 tick 只有一根在动
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(1, 10L, 0.0F, true), 1.0E-6F);
        // 负 local 折返：第 1 根 t=0 → local=-20 → +80 = 60 → 静止；t=5 → -15+80=65 静止；
        // t=70 对第 1 根 local=50 静止；t=10 对第 1 根 local=-10+80=70 静止
        // 用 t=0 的第 3 根：local = 0-60=-60+80=20 → 静止边界
        assertEquals(0.0F, IsotopeGeneratorRules.rodDip(3, 0L, 0.0F, true), 1.0E-5F);
        // partialTick 参与相位：t=9, partial=0.5 → local=9.5
        float expected = (float) (-0.375D * Math.sin(Math.PI * 9.5D / 20.0D));
        assertEquals(expected, IsotopeGeneratorRules.rodDip(0, 9L, 0.5F, true), 1.0E-5F);
        // 非整数 tick 重载等价于 partialTick=0
        assertEquals(IsotopeGeneratorRules.rodDip(0, 10L, 0.0F, true), IsotopeGeneratorRules.rodDip(0, 10L, true), 1.0E-6F);
    }

    @Test
    void rodDipIsSymmetricAndNeverDipsDeeperThanMax() {
        // t=3 与 t=17 关于中点 10 对称
        assertEquals(IsotopeGeneratorRules.rodDip(0, 3L, 0.0F, true), IsotopeGeneratorRules.rodDip(0, 17L, 0.0F, true),
                1.0E-5F);
        for (int t = 0; t < 80; t++) {
            float dip = IsotopeGeneratorRules.rodDip(0, t, 0.0F, true);
            assertTrue(dip <= 1.0E-6F, "下潜偏移永远非正");
            assertTrue(dip >= -0.375F - 1.0E-5F, "不超过最大下潜 0.375");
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