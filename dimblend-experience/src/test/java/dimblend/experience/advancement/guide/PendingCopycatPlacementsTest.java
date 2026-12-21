package dimblend.experience.advancement.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

/**
 * 列车「车辆装甲」延迟结算回归（R2 Blocker #2）：{@code EventPriority.LOWEST} 的 onPlace 只登记候选落点，
 * 玩家下一 tick 按世界真实方块状态结算；被后续 LOWEST 监听器取消、已被 NeoForge 回滚为空气/石头的放置
 * 不能推进 511 计数器。
 */
class PendingCopycatPlacementsTest {
    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final ResourceKey<Level> OVERWORLD = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"));
    private static final ResourceKey<Level> NETHER = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("minecraft", "the_nether"));
    private static final ResourceLocation COPYCAT = ResourceLocation.fromNamespaceAndPath("copycats", "copycat_block");
    private static final String COPYCAT_ID = "copycats:copycat_block";
    private static final String AIR_ID = "minecraft:air";
    private static final String STONE_ID = "minecraft:stone";

    private static final BlockPos POS_A = new BlockPos(10, 64, 20);
    private static final BlockPos POS_B = new BlockPos(11, 64, 20);

    @Test
    void enqueueDeduplicatesByDimensionAndPositionAndDrainClearsQueue() {
        PendingCopycatPlacements queue = new PendingCopycatPlacements();
        assertTrue(queue.isEmpty());

        queue.enqueue(PLAYER, OVERWORLD, POS_A, COPYCAT);
        queue.enqueue(PLAYER, OVERWORLD, POS_A, COPYCAT);
        assertEquals(1, queue.size(PLAYER), "同一 (dimension, pos) 重复入队只保留一条");

        // 同一坐标不同维度是不同落点
        queue.enqueue(PLAYER, NETHER, POS_A, COPYCAT);
        assertEquals(2, queue.size(PLAYER));

        // 不同坐标也是不同落点
        queue.enqueue(PLAYER, OVERWORLD, POS_B, COPYCAT);
        assertEquals(3, queue.size(PLAYER));

        List<PendingCopycatPlacements.Pending> drained = queue.drain(PLAYER);
        assertEquals(3, drained.size());
        assertEquals(0, queue.size(PLAYER), "drain 后队列清空");
        assertTrue(queue.drain(PLAYER).isEmpty(), "再次 drain 返回空列表");

        // null 入参直接忽略
        queue.enqueue(null, OVERWORLD, POS_A, COPYCAT);
        queue.enqueue(PLAYER, null, POS_A, COPYCAT);
        queue.enqueue(PLAYER, OVERWORLD, null, COPYCAT);
        queue.enqueue(PLAYER, OVERWORLD, POS_A, null);
        assertTrue(queue.isEmpty());
    }

    @Test
    void canceledPlacementRolledBackToAirOrStoneKeepsCounterAt511AndDoesNotGrant() {
        PendingCopycatPlacements queue = new PendingCopycatPlacements();

        // 511 时放置 copycat，onPlace（LOWEST）只登记；随后另一个 LOWEST 监听器取消事件，
        // NeoForge 把落点回滚成空气或原方块石头 → 下一 tick 结算时世界状态已不是 copycat。
        queue.enqueue(PLAYER, OVERWORLD, POS_A, COPYCAT);
        List<PendingCopycatPlacements.Pending> canceledDrain = queue.drain(PLAYER);

        int rolledBackToAir = PendingCopycatPlacements.countSurvivors(canceledDrain, pending -> AIR_ID);
        assertEquals(0, rolledBackToAir, "回滚成空气不算存活");
        int placedAfterAir = PendingCopycatPlacements.settleCount(511, rolledBackToAir);
        assertEquals(511, placedAfterAir, "被取消的放置不能把 511 推过 512");
        assertFalse(GuideTriggerRules.copycatPlaceTargetReached(placedAfterAir), "被取消的放置不能授予卡片");

        queue.enqueue(PLAYER, OVERWORLD, POS_A, COPYCAT);
        int rolledBackToStone = PendingCopycatPlacements.countSurvivors(queue.drain(PLAYER), pending -> STONE_ID);
        assertEquals(0, rolledBackToStone, "回滚成石头不算存活");
        assertEquals(511, PendingCopycatPlacements.settleCount(511, rolledBackToStone));
        assertFalse(GuideTriggerRules.copycatPlaceTargetReached(511));

        // 然后一次未被取消的放置：下一 tick 落点仍然是 copycats:copycat_block → 存活 +1 → 512 并授予。
        queue.enqueue(PLAYER, OVERWORLD, POS_A, COPYCAT);
        List<PendingCopycatPlacements.Pending> keptDrain = queue.drain(PLAYER);
        int survived = PendingCopycatPlacements.countSurvivors(keptDrain, pending -> COPYCAT_ID);
        assertEquals(1, survived);
        int settled = PendingCopycatPlacements.settleCount(511, survived);
        assertEquals(512, settled);
        assertTrue(GuideTriggerRules.copycatPlaceTargetReached(settled), "真实落地的第 512 个才授予卡片");
    }

    @Test
    void multiPlaceCountsOnlySurvivorsAndCapsAt512() {
        PendingCopycatPlacements queue = new PendingCopycatPlacements();
        queue.enqueue(PLAYER, OVERWORLD, POS_A, COPYCAT);
        queue.enqueue(PLAYER, OVERWORLD, POS_B, COPYCAT);
        List<PendingCopycatPlacements.Pending> drain = queue.drain(PLAYER);

        // 双快照只存活 1 个（POS_A 被回滚成空气，POS_B 保留 copycat）
        Map<BlockPos, String> worldOneSurvives = new HashMap<>();
        worldOneSurvives.put(POS_A, AIR_ID);
        worldOneSurvives.put(POS_B, COPYCAT_ID);
        int one = PendingCopycatPlacements.countSurvivors(drain, p -> worldOneSurvives.get(p.pos()));
        assertEquals(1, one, "多快照只计未回滚的存活落点");
        assertEquals(511, PendingCopycatPlacements.settleCount(510, one), "1/2 存活只 +1");

        // 两个都存活：从 510 一次结算到 512
        Map<BlockPos, String> worldBothSurvive = new HashMap<>();
        worldBothSurvive.put(POS_A, COPYCAT_ID);
        worldBothSurvive.put(POS_B, COPYCAT_ID);
        int both = PendingCopycatPlacements.countSurvivors(drain, p -> worldBothSurvive.get(p.pos()));
        assertEquals(2, both);
        int settled = PendingCopycatPlacements.settleCount(510, both);
        assertEquals(512, settled);
        assertTrue(GuideTriggerRules.copycatPlaceTargetReached(settled));

        // 累计值封顶 512（511 + 2 不会存成 513）
        assertEquals(512, PendingCopycatPlacements.settleCount(511, 2));
        assertEquals(512, PendingCopycatPlacements.settleCount(512, 3));
    }

    @Test
    void dimensionMismatchUnloadedChunkOrDifferentBlockCountsAsNotSurvived() {
        PendingCopycatPlacements queue = new PendingCopycatPlacements();
        queue.enqueue(PLAYER, NETHER, POS_A, COPYCAT);
        List<PendingCopycatPlacements.Pending> drain = queue.drain(PLAYER);

        // 结算回调在维度不符 / 区块未加载时返回 null：不算存活，也不加载区块
        assertEquals(0, PendingCopycatPlacements.countSurvivors(drain, pending -> {
            if (!OVERWORLD.equals(pending.dimension())) {
                return null;
            }
            throw new AssertionError("维度不符时不应读取世界");
        }));

        // 同位置变成了别的方块（不是期望的 copycat id）也不算存活
        assertEquals(0, PendingCopycatPlacements.countSurvivors(drain, pending -> "minecraft:oak_planks"));

        // 非伪装方块（例如 copyfoxies 的伪装狐狸 / 石头）即使 id 对得上也不计入车辆装甲
        PendingCopycatPlacements nonCopycat = new PendingCopycatPlacements();
        ResourceLocation stone = ResourceLocation.fromNamespaceAndPath("minecraft", "stone");
        nonCopycat.enqueue(PLAYER, OVERWORLD, POS_A, stone);
        assertEquals(0, PendingCopycatPlacements.countSurvivors(nonCopycat.drain(PLAYER), p -> STONE_ID));

        // 登出清理
        nonCopycat.enqueue(PLAYER, OVERWORLD, POS_A, COPYCAT);
        nonCopycat.clear(PLAYER);
        assertTrue(nonCopycat.isEmpty(), "登出必须清空该玩家待结算队列");
        assertTrue(nonCopycat.drain(PLAYER).isEmpty());
    }

    /**
     * 决策 #9：只有 Copycats / Create / Create Connected 的 63 块伪装方块（与 {@code CopycatObsidianHardness}
     * 1:1 口径）才算车辆装甲；自家创造伪装块、Create Propulsion、Steam 'n' Rails、copyfoxies 即使真的留在世界里
     * （id 与观测一致）也不得计入存活。
     */
    @Test
    void onlyTheSixtyThreeLavaHardnessCopycatsCountAsSurvivors() {
        PendingCopycatPlacements queue = new PendingCopycatPlacements();
        for (String excluded : List.of(
                "dimblend_blocks:creative_copycat_slab",
                "dimblend_blocks:creative_clean_copycat_slab",
                "createpropulsion:copycat_wing",
                "railways:copycat_headstock",
                "copyfoxies:copyfox_crate",
                "copyfoxies:copycat_like_fox")) {
            queue.enqueue(PLAYER, OVERWORLD, POS_A, ResourceLocation.parse(excluded));
            List<PendingCopycatPlacements.Pending> drained = queue.drain(PLAYER);
            assertEquals(0, PendingCopycatPlacements.countSurvivors(drained, p -> excluded),
                    "不在 63 块口径内的伪装方块不得计入车辆装甲: " + excluded);
        }
        for (String included : List.of(
                "copycats:copycat_block",
                "create:copycat_step",
                "create_connected:copycat_block")) {
            queue.enqueue(PLAYER, OVERWORLD, POS_A, ResourceLocation.parse(included));
            List<PendingCopycatPlacements.Pending> drained = queue.drain(PLAYER);
            assertEquals(1, PendingCopycatPlacements.countSurvivors(drained, p -> included),
                    "63 块口径内的伪装方块应计入车辆装甲: " + included);
        }
    }

    @Test
    void canceledCopycatSlabSingleToDoubleMergeRollbackKeeps511AndAcceptedMergeReaches512() {
        ResourceLocation slab = ResourceLocation.fromNamespaceAndPath("copycats", "copycat_slab");
        String slabId = "copycats:copycat_slab";
        String singleState = "Block{copycats:copycat_slab}[slab_type=bottom]";
        String doubleState = "Block{copycats:copycat_slab}[slab_type=double]";

        PendingCopycatPlacements queue = new PendingCopycatPlacements();
        // 511 时尝试将单层半砖合为双层半砖；后续 LOWEST 监听器取消事件，NeoForge 将状态回滚为单层半砖。
        // 虽然 id 仍为 copycats:copycat_slab，但完整状态不匹配 → 不算存活，仍为 511 且不授予。
        queue.enqueue(PLAYER, OVERWORLD, POS_A, slab, doubleState);
        int canceledSurvivors = PendingCopycatPlacements.countSurvivorsWithState(
                queue.drain(PLAYER), p -> new PendingCopycatPlacements.ObservedBlock(slabId, singleState));
        assertEquals(0, canceledSurvivors, "回滚为单层半砖时完整状态不匹配，不能计入存活");
        int countAfterCancel = PendingCopycatPlacements.settleCount(511, canceledSurvivors);
        assertEquals(511, countAfterCancel);
        assertFalse(GuideTriggerRules.copycatPlaceTargetReached(countAfterCancel));

        // 真正接受的双层合并：下一 tick 世界里完整状态仍是 double → 存活 +1 → 512 并授予。
        queue.enqueue(PLAYER, OVERWORLD, POS_A, slab, doubleState);
        int acceptedSurvivors = PendingCopycatPlacements.countSurvivorsWithState(
                queue.drain(PLAYER), p -> new PendingCopycatPlacements.ObservedBlock(slabId, doubleState));
        assertEquals(1, acceptedSurvivors, "保留双层半砖状态时应计入存活");
        int countAfterAccept = PendingCopycatPlacements.settleCount(511, acceptedSurvivors);
        assertEquals(512, countAfterAccept);
        assertTrue(GuideTriggerRules.copycatPlaceTargetReached(countAfterAccept));
    }
}