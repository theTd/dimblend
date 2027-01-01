package dimblend.blocks.compat.rail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.blocks.compat.rail.TrainTubeHvacRules.CandidateVent;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TrainTubeHvacRulesTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void rpmMapsToExactVentQuotaSteps() {
        assertEquals(0, TrainTubeHvacRules.ventQuotaForRpm(0.0f));
        assertEquals(0, TrainTubeHvacRules.ventQuotaForRpm(63.9f));
        assertEquals(1, TrainTubeHvacRules.ventQuotaForRpm(64.0f));
        assertEquals(1, TrainTubeHvacRules.ventQuotaForRpm(127.9f));
        assertEquals(2, TrainTubeHvacRules.ventQuotaForRpm(128.0f));
        assertEquals(3, TrainTubeHvacRules.ventQuotaForRpm(192.0f));
        assertEquals(4, TrainTubeHvacRules.ventQuotaForRpm(256.0f));
        assertEquals(4, TrainTubeHvacRules.ventQuotaForRpm(512.0f));
        assertEquals(0, TrainTubeHvacRules.ventQuotaForRpm(Float.NaN));
    }

    @Test
    void combineInputsNeutralizesWhenBothHotAndColdPresent() {
        assertEquals(TrainTubeClimateMode.NONE, TrainTubeHvacRules.combineInputs(0, 0));
        assertEquals(TrainTubeClimateMode.HOT, TrainTubeHvacRules.combineInputs(2, 0));
        assertEquals(TrainTubeClimateMode.COLD, TrainTubeHvacRules.combineInputs(0, 3));
        assertEquals(TrainTubeClimateMode.NEUTRALIZED, TrainTubeHvacRules.combineInputs(1, 1));
    }

    @Test
    void liquidGasConflictRules() {
        assertFalse(TrainTubeHvacRules.shouldExplodeOnLiquidIntoGas(TrainTubeClimateMode.NONE));
        assertTrue(TrainTubeHvacRules.shouldExplodeOnLiquidIntoGas(TrainTubeClimateMode.HOT));
        assertTrue(TrainTubeHvacRules.shouldExplodeOnLiquidIntoGas(TrainTubeClimateMode.COLD));
        assertTrue(TrainTubeHvacRules.shouldExplodeOnLiquidIntoGas(TrainTubeClimateMode.NEUTRALIZED));

        boolean prev = TrainTubeHvacRules.SYMMETRIC_LIQUID_GAS_EXPLODE;
        try {
            TrainTubeHvacRules.SYMMETRIC_LIQUID_GAS_EXPLODE = true;
            assertTrue(TrainTubeHvacRules.shouldExplodeOnGasIntoLiquid(100, TrainTubeClimateMode.HOT));
            assertFalse(TrainTubeHvacRules.shouldExplodeOnGasIntoLiquid(0, TrainTubeClimateMode.HOT));
            assertFalse(TrainTubeHvacRules.shouldExplodeOnGasIntoLiquid(100, TrainTubeClimateMode.NONE));

            TrainTubeHvacRules.SYMMETRIC_LIQUID_GAS_EXPLODE = false;
            assertFalse(TrainTubeHvacRules.shouldExplodeOnGasIntoLiquid(100, TrainTubeClimateMode.HOT));
        } finally {
            TrainTubeHvacRules.SYMMETRIC_LIQUID_GAS_EXPLODE = prev;
        }
    }

    @Test
    void selectNearestVentsDeduplicatesAndSortsDeterministically() {
        BlockPos pFar = new BlockPos(10, 2, 0);
        BlockPos pNear = new BlockPos(2, 2, 0);
        BlockPos pMid = new BlockPos(5, 2, 0);
        List<CandidateVent> candidates = List.of(
                new CandidateVent(pFar, Direction.UP, pFar.above(), 8),
                new CandidateVent(pNear, Direction.UP, pNear.above(), 5), // longer path to same vent
                new CandidateVent(pNear, Direction.UP, pNear.above(), 2), // shorter path wins
                new CandidateVent(pMid, Direction.UP, pMid.above(), 4));

        List<CandidateVent> one = TrainTubeHvacRules.selectNearestVents(candidates, 1);
        assertEquals(1, one.size());
        assertEquals(pNear, one.get(0).smokestackPos());
        assertEquals(2, one.get(0).distance());

        List<CandidateVent> two = TrainTubeHvacRules.selectNearestVents(candidates, 2);
        assertEquals(2, two.size());
        assertEquals(pNear, two.get(0).smokestackPos());
        assertEquals(pMid, two.get(1).smokestackPos());

        List<CandidateVent> all = TrainTubeHvacRules.selectNearestVents(candidates, 10);
        assertEquals(3, all.size());
        assertEquals(pFar, all.get(2).smokestackPos());
    }

    @Test
    void distributeServedVentsSplitsProportionalToQuota() {
        BlockPos m1 = new BlockPos(0, 1, 0);
        BlockPos m2 = new BlockPos(5, 1, 0);
        // 精确最大余数法：2 台同配额机器共担 3 个出风口 → 2 + 1 = 3（总和严格等于活跃出风口数）
        Map<BlockPos, Integer> shares3 = TrainTubeHvacRules.distributeServedVents(Map.of(m1, 2, m2, 2), 3);
        assertEquals(3, shares3.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(2, shares3.get(m1));
        assertEquals(1, shares3.get(m2));
        // 2 台同配额机器共担 1 个出风口 → 1 + 0 = 1（绝不双倍扣燃料）
        Map<BlockPos, Integer> shares1 = TrainTubeHvacRules.distributeServedVents(Map.of(m1, 2, m2, 2), 1);
        assertEquals(1, shares1.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(1, shares1.size());
        // 单台机器供应 4 个出风口 → 精确得 4
        assertEquals(Map.of(m1, 4), TrainTubeHvacRules.distributeServedVents(Map.of(m1, 4), 4));
        assertTrue(TrainTubeHvacRules.distributeServedVents(Map.of(m1, 2), 0).isEmpty());
    }

    @Test
    void climateGoggleLinesMatchExactKeys() {
        Component hot = TrainTubeGoggleLayout.climateModeLine(TrainTubeClimateMode.HOT);
        assertEquals(TrainTubeGoggleLayout.CLIMATE_HOT_KEY,
                ((TranslatableContents) hot.getSiblings().get(0).getContents()).getKey());

        Component cold = TrainTubeGoggleLayout.climateModeLine(TrainTubeClimateMode.COLD);
        assertEquals(TrainTubeGoggleLayout.CLIMATE_COLD_KEY,
                ((TranslatableContents) cold.getSiblings().get(0).getContents()).getKey());

        Component neutralized = TrainTubeGoggleLayout.climateModeLine(TrainTubeClimateMode.NEUTRALIZED);
        assertEquals(TrainTubeGoggleLayout.CLIMATE_NEUTRALIZED_KEY,
                ((TranslatableContents) neutralized.getSiblings().get(0).getContents()).getKey());

        Component supply = TrainTubeGoggleLayout.climateVentSupplyLine(2, 5, 4);
        TranslatableContents tc = (TranslatableContents) supply.getSiblings().get(0).getContents();
        assertEquals(TrainTubeGoggleLayout.CLIMATE_VENT_SUPPLY_KEY, tc.getKey());
        assertEquals(2, tc.getArgs()[0]);
        assertEquals(5, tc.getArgs()[1]);
        assertEquals(4, tc.getArgs()[2]);
    }

    @Test
    void climateStatusTracksActiveTotalAndSupplyCapacityIndependently() {
        assertFalse(TrainTubeHvacRules.isVentOverCapacity(0, 4));
        assertFalse(TrainTubeHvacRules.isVentOverCapacity(4, 4));
        assertTrue(TrainTubeHvacRules.isVentOverCapacity(5, 4));
        assertTrue(TrainTubeHvacRules.isVentOverCapacity(1, 0));

        TrainTubeClimateStatus partial = new TrainTubeClimateStatus(TrainTubeClimateMode.HOT, 2, 4, 4);
        assertEquals(2, partial.activeVents());
        assertEquals(4, partial.totalVents());
        assertEquals(4, partial.totalCapacity());
        assertFalse(partial.isOverCapacity());

        TrainTubeClimateStatus totalOverButActiveOk = new TrainTubeClimateStatus(TrainTubeClimateMode.HOT, 4, 6, 4);
        assertEquals(4, totalOverButActiveOk.activeVents());
        assertEquals(6, totalOverButActiveOk.totalVents());
        assertEquals(4, totalOverButActiveOk.totalCapacity());
        assertFalse(totalOverButActiveOk.isOverCapacity(), "总数>供应但启动<=供应时不应判超限");

        TrainTubeClimateStatus activeOverflow = new TrainTubeClimateStatus(TrainTubeClimateMode.HOT, 5, 6, 4);
        assertEquals(5, activeOverflow.activeVents());
        assertEquals(6, activeOverflow.totalVents());
        assertEquals(4, activeOverflow.totalCapacity());
        assertTrue(activeOverflow.isOverCapacity(), "启动>供应时必须判超限");

        // totalVents 始终不小于 activeVents
        TrainTubeClimateStatus clamped = new TrainTubeClimateStatus(TrainTubeClimateMode.COLD, 3, 1, 4);
        assertEquals(3, clamped.totalVents());
    }

    @Test
    void outletGoggleHelperTracesDirectChainAndRejectsInactiveOrDisconnected() {
        BlockPos tube = new BlockPos(0, 1, 0);
        BlockPos stack1 = new BlockPos(0, 2, 0);
        BlockPos bend = new BlockPos(0, 3, 0);
        BlockPos outlet = new BlockPos(1, 3, 0);

        // 直接贴在管道上的出风口
        BlockPos direct = TrainTubeOutletGoggleHelper.traceSmokestackToActiveTube(
                stack1,
                TrainTubeOutletGoggleHelper.MAX_SMOKESTACK_TRACE_STEPS,
                true,
                p -> p.equals(stack1) ? new Direction[] { Direction.UP, Direction.DOWN } : null,
                (p, axis) -> false,
                (p, face) -> p.equals(tube) && face == Direction.UP);
        assertEquals(tube, direct);

        // 经弯头延伸的多节烟囱出风口
        BlockPos chained = TrainTubeOutletGoggleHelper.traceSmokestackToActiveTube(
                outlet,
                TrainTubeOutletGoggleHelper.MAX_SMOKESTACK_TRACE_STEPS,
                true,
                p -> {
                    if (p.equals(outlet)) {
                        return new Direction[] { Direction.EAST, Direction.WEST };
                    }
                    if (p.equals(bend)) {
                        return Direction.values();
                    }
                    if (p.equals(stack1)) {
                        return new Direction[] { Direction.UP, Direction.DOWN };
                    }
                    return null;
                },
                (p, axis) -> p.equals(bend)
                        || (p.equals(stack1) && axis == Direction.Axis.Y)
                        || (p.equals(outlet) && axis == Direction.Axis.X),
                (p, face) -> p.equals(tube) && face == Direction.UP);
        assertEquals(tube, chained);

        // 关闭多节延伸时，非直连出风口返回 null
        assertNull(TrainTubeOutletGoggleHelper.traceSmokestackToActiveTube(
                outlet,
                TrainTubeOutletGoggleHelper.MAX_SMOKESTACK_TRACE_STEPS,
                false,
                p -> p.equals(outlet) ? new Direction[] { Direction.EAST, Direction.WEST } : null,
                (p, axis) -> true,
                (p, face) -> p.equals(tube) && face == Direction.UP));

        // 管道未激活（空管或仅液体）时返回 null
        assertNull(TrainTubeOutletGoggleHelper.traceSmokestackToActiveTube(
                stack1,
                TrainTubeOutletGoggleHelper.MAX_SMOKESTACK_TRACE_STEPS,
                true,
                p -> p.equals(stack1) ? new Direction[] { Direction.UP, Direction.DOWN } : null,
                (p, axis) -> false,
                (p, face) -> false));
    }

    @Test
    void trainTubeLinksPayloadUsesVersionedProtocolAndRoundTripsEmptyAndPopulated() {
        assertEquals("3", TrainTubeLinksPayload.PROTOCOL_VERSION);
        assertEquals("dimblend_blocks:train_tube_links_v3", TrainTubeLinksPayload.TYPE.id().toString());

        // Empty lists & absent selection
        TrainTubeLinksPayload empty = TrainTubeLinksPayload.of(
                Level.OVERWORLD, List.of(), List.of(), List.of(), List.of(), null);
        FriendlyByteBuf buf1 = new FriendlyByteBuf(Unpooled.buffer());
        TrainTubeLinksPayload.STREAM_CODEC.encode(buf1, empty);
        TrainTubeLinksPayload decodedEmpty = TrainTubeLinksPayload.STREAM_CODEC.decode(buf1);
        assertEquals(0, buf1.readableBytes());
        assertEquals(Level.OVERWORLD, decodedEmpty.dimension());
        assertTrue(decodedEmpty.links().isEmpty());
        assertTrue(decodedEmpty.pools().isEmpty());
        assertTrue(decodedEmpty.climates().isEmpty());
        assertTrue(decodedEmpty.activeVents().isEmpty());
        assertNull(decodedEmpty.selection());

        // Populated lists & present selection
        UUID subA = UUID.randomUUID();
        UUID subB = UUID.randomUUID();
        BlockPos posA = new BlockPos(1, 2, 3);
        BlockPos posB = new BlockPos(4, 5, 6);
        BlockPos ventPos = new BlockPos(7, 8, 9);
        TrainTubeLinksPayload full = TrainTubeLinksPayload.of(
                Level.NETHER,
                List.of(new TrainTubeLink(subA, posA, subB, posB)),
                List.of(new TrainTubeLinksPayload.PoolEntry(subA + "|1,2,3", new FluidStack(Fluids.WATER, 1))),
                List.of(new TrainTubeLinksPayload.ClimateEntry(
                        subB + "|4,5,6", new TrainTubeClimateStatus(TrainTubeClimateMode.HOT, 2, 5, 4))),
                List.of(new TrainTubeActiveVent(ventPos, Direction.UP, ventPos.above(), TrainTubeClimateMode.HOT)),
                new TrainTubeSelection(subA, posA));
        FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.buffer());
        TrainTubeLinksPayload.STREAM_CODEC.encode(buf2, full);
        TrainTubeLinksPayload decodedFull = TrainTubeLinksPayload.STREAM_CODEC.decode(buf2);
        assertEquals(0, buf2.readableBytes());
        assertEquals(Level.NETHER, decodedFull.dimension());
        assertEquals(1, decodedFull.links().size());
        assertEquals(1, decodedFull.pools().size());
        assertEquals(Fluids.WATER, decodedFull.pools().get(0).fluid().getFluid());
        assertEquals(1, decodedFull.climates().size());
        assertEquals(new TrainTubeClimateStatus(TrainTubeClimateMode.HOT, 2, 5, 4),
                decodedFull.climates().get(0).status());
        assertFalse(decodedFull.climates().get(0).status().isOverCapacity());
        assertEquals(1, decodedFull.activeVents().size());
        assertEquals(ventPos.above(), decodedFull.activeVents().get(0).airPos());
        assertEquals(new TrainTubeSelection(subA, posA), decodedFull.selection());
    }

    @Test
    void boundedClimateComponentHandles1023_1024_1025NodesConsistentlyAcrossSeedOrders() {
        for (int size : new int[] { 1023, 1024, 1025 }) {
            // 构造 3 种不同遍历顺序：正向、逆向、从中间向两端
            List<Integer> forward = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                forward.add(i);
            }
            List<Integer> reverse = new ArrayList<>(forward);
            Collections.reverse(reverse);
            List<Integer> middleFirst = new ArrayList<>(size);
            int mid = size / 2;
            for (int i = 0; i < size; i++) {
                middleFirst.add((mid + i) % size);
            }

            for (List<Integer> seedOrder : List.of(forward, reverse, middleFirst)) {
                Set<Integer> visited = new HashSet<>();
                int[] expandedCalls = { 0 };
                int publishedComponents = 0;
                TrainTubeClimateMode publishedMode = TrainTubeClimateMode.NONE;

                for (int seed : seedOrder) {
                    if (visited.contains(seed)) {
                        continue;
                    }
                    TrainTubeHvacRules.BoundedComponent<Integer> comp = TrainTubeHvacRules.collectBoundedComponent(
                            seed,
                            1024,
                            i -> i,
                            visited,
                            (cur, emit) -> {
                                expandedCalls[0]++;
                                if (cur > 0) {
                                    emit.accept(cur - 1);
                                }
                                if (cur + 1 < size) {
                                    emit.accept(cur + 1);
                                }
                                return false;
                            });
                    if (!comp.truncated()) {
                        publishedComponents++;
                        int hot = comp.nodes().contains(0) ? 1 : 0;
                        int cold = comp.nodes().contains(size - 1) ? 1 : 0;
                        publishedMode = TrainTubeHvacRules.combineInputs(hot, cold);
                    }
                }

                // 整张连通网每个节点至多展开一次，绝无重复 BFS
                assertEquals(size, expandedCalls[0], "size=" + size);
                assertEquals(size, visited.size(), "size=" + size);
                if (size <= 1024) {
                    assertEquals(1, publishedComponents, "size=" + size + " must publish as one component");
                    assertEquals(TrainTubeClimateMode.NEUTRALIZED, publishedMode,
                            "opposite-end hot & cold must neutralize across full component");
                } else {
                    assertEquals(0, publishedComponents,
                            "oversized 1025-node network must suppress whole component without partial fragments");
                    assertEquals(TrainTubeClimateMode.NONE, publishedMode);
                }
            }
        }
    }
}
