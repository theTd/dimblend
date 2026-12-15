package dimblend.experience.compat.firefighting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

/**
 * {@link WaterIntakeVoidPipes.PendingReleaseData} 与 {@link WaterIntakeVoidPipes.PressureTracker}
 * 的 NBT 往返契约。
 *
 * <p>待释放表必须在区块卸载 / 存档重启后仍保留逐面归因与压力纪元：同一个管道位置、同一个面、
 * 同一方向、同一纪元的多次贡献合并求和；不同纪元或不同方向要分开存。丢掉其中任何一项，
 * 重启后补释放时就会按错误的纪元去减，或把普通 Create 机械泵的压力一起减掉。</p>
 *
 * <p>抽水机自己的 tracker 同样随 BE 的 NBT 落盘（{@code DimBlendVoidPipeApplied}），
 * 重载后无需任何整网 wipe 回退就能按 {@code (pos, face, inward, pressure, epoch)} 精确释放。</p>
 */
class WaterIntakeVoidPipesTest {

    @Test
    void pendingReleaseDataRoundTripsPerFaceContributionsWithEpochs() {
        BlockPos pipePos = new BlockPos(160, 80, 516);
        BlockPos otherPipePos = new BlockPos(161, 80, 516);
        BlockFace westFace = new BlockFace(pipePos, Direction.WEST);
        BlockFace eastFace = new BlockFace(otherPipePos, Direction.EAST);

        WaterIntakeVoidPipes.PendingReleaseData data = new WaterIntakeVoidPipes.PendingReleaseData();
        assertTrue(data.isEmpty(), "a fresh pending release table must be empty");
        // 两台虚空抽水机同一纪元先后释放到同一个未加载的面上：必须合并为一项求和，而不是覆盖。
        // 纪元是 64 位随机非零 token，负值同样合法。
        data.addContribution(westFace, true, 100.0F, -42L);
        data.addContribution(westFace, true, 156.0F, -42L);
        // 同一位置同一面但方向（inward=false）不同，必须是独立的一项。
        data.addContribution(westFace, false, 16.0F, -42L);
        data.addContribution(eastFace, false, 128.0F, 8L);
        // 同一 (pos, face, inward) 但压力纪元不同：必须保留为独立一项，不能跨纪元求和。
        data.addContribution(westFace, true, 64.0F, 8L);
        data.addContribution(westFace, true, 0.005F, -42L); // 低于 0.01F 阈值：忽略

        assertFalse(data.isEmpty());
        CompoundTag saved = data.save(new CompoundTag(), null);
        WaterIntakeVoidPipes.PendingReleaseData restored =
                WaterIntakeVoidPipes.PendingReleaseData.load(saved, null);

        assertFalse(restored.isEmpty(), "loaded pending release table must not be empty");
        assertEquals(4, restored.contributions().size(),
                "per-face entries must keep face, inward and epoch attribution separately");
        assertEquals(256.0F, restored.contributions().get(
                new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                        pipePos, Direction.WEST, true, -42L)).floatValue(), 0.0F);
        assertEquals(64.0F, restored.contributions().get(
                new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                        pipePos, Direction.WEST, true, 8L)).floatValue(), 0.0F);
        assertEquals(16.0F, restored.contributions().get(
                new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                        pipePos, Direction.WEST, false, -42L)).floatValue(), 0.0F);
        assertEquals(128.0F, restored.contributions().get(
                new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                        otherPipePos, Direction.EAST, false, 8L)).floatValue(), 0.0F);

        // 空表也能安全往返，且不产生脏数据。
        WaterIntakeVoidPipes.PendingReleaseData empty = WaterIntakeVoidPipes.PendingReleaseData.load(
                new WaterIntakeVoidPipes.PendingReleaseData().save(new CompoundTag(), null), null);
        assertTrue(empty.isEmpty());

        // 逐项移除后能回到可清理的空表状态。
        restored.removeContribution(new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                pipePos, Direction.WEST, true, -42L));
        restored.removeContribution(new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                pipePos, Direction.WEST, true, 8L));
        restored.removeContribution(new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                pipePos, Direction.WEST, false, -42L));
        restored.removeContribution(new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                otherPipePos, Direction.EAST, false, 8L));
        assertTrue(restored.contributions().isEmpty());
        assertTrue(restored.isEmpty());
    }

    @Test
    void pressureTrackerRoundTripsOutFaceAndContributionsWithEpoch() {
        BlockPos pipePos = new BlockPos(160, 80, 516);
        BlockFace westFace = new BlockFace(pipePos, Direction.WEST);
        BlockFace southFace = new BlockFace(pipePos, Direction.SOUTH);

        CompoundTag raw = new CompoundTag();
        raw.putInt("outFace", Direction.EAST.get3DDataValue());
        ListTag contributions = new ListTag();
        contributions.add(contributionEntry(pipePos, Direction.WEST, true, 192.0F, -42L));
        contributions.add(contributionEntry(pipePos, Direction.SOUTH, false, 64.0F, 8L));
        raw.put("contributions", contributions);

        WaterIntakeVoidPipes.PressureTracker tracker = new WaterIntakeVoidPipes.PressureTracker();
        tracker.loadFromTag(raw);
        assertTrue(tracker.hasApplied(), "a tracker loaded with contributions must report applied");
        assertEquals(Direction.EAST, tracker.lastOutFace());
        assertEquals(2, tracker.contributions().size());
        assertEquals(new WaterIntakeVoidPipes.AppliedContribution(true, 192.0F, -42L),
                tracker.contributions().get(westFace));
        assertEquals(new WaterIntakeVoidPipes.AppliedContribution(false, 64.0F, 8L),
                tracker.contributions().get(southFace));

        CompoundTag saved = tracker.saveToTag();
        assertEquals(Direction.EAST.get3DDataValue(), saved.getInt("outFace"));
        ListTag savedList = saved.getList("contributions", Tag.TAG_COMPOUND);
        assertEquals(2, savedList.size());

        WaterIntakeVoidPipes.PressureTracker restored = new WaterIntakeVoidPipes.PressureTracker();
        restored.loadFromTag(saved);
        assertTrue(restored.hasApplied());
        assertEquals(Direction.EAST, restored.lastOutFace());
        assertEquals(tracker.contributions(), restored.contributions());
        assertEquals(new WaterIntakeVoidPipes.AppliedContribution(true, 192.0F, -42L),
                restored.contributions().get(westFace));
        assertEquals(new WaterIntakeVoidPipes.AppliedContribution(false, 64.0F, 8L),
                restored.contributions().get(southFace));

        // 空标签 / 缺省标签重置 tracker，不残留旧出口面或旧贡献。
        restored.loadFromTag(new CompoundTag());
        assertFalse(restored.hasApplied());
        assertNull(restored.lastOutFace());
        assertTrue(restored.contributions().isEmpty());
        assertTrue(restored.saveToTag().isEmpty());
    }

    @Test
    void epochlessOrZeroEpochContributionsAreSkippedOnLoad() {
        BlockPos pipePos = new BlockPos(160, 80, 516);
        BlockFace westFace = new BlockFace(pipePos, Direction.WEST);
        BlockFace southFace = new BlockFace(pipePos, Direction.SOUTH);
        BlockFace eastFace = new BlockFace(pipePos, Direction.EAST);

        CompoundTag missingEpoch = contributionEntry(pipePos, Direction.WEST, true, 128.0F, 0L);
        missingEpoch.remove("epoch");
        CompoundTag zeroEpoch = contributionEntry(pipePos, Direction.SOUTH, true, 64.0F, 0L);
        CompoundTag validEpoch = contributionEntry(pipePos, Direction.EAST, true, 32.0F, 7L);

        CompoundTag pendingTag = new CompoundTag();
        ListTag pendingList = new ListTag();
        pendingList.add(missingEpoch.copy());
        pendingList.add(zeroEpoch.copy());
        pendingList.add(validEpoch.copy());
        pendingTag.put("contributions", pendingList);

        WaterIntakeVoidPipes.PendingReleaseData loadedPending =
                WaterIntakeVoidPipes.PendingReleaseData.load(pendingTag, null);
        assertEquals(1, loadedPending.contributions().size(),
                "pending load must skip contributions with missing or zero epoch");
        assertNull(loadedPending.contributions().get(
                new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                        pipePos, Direction.WEST, true, 0L)));
        assertNull(loadedPending.contributions().get(
                new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                        pipePos, Direction.SOUTH, true, 0L)));
        assertEquals(32.0F, loadedPending.contributions().get(
                new WaterIntakeVoidPipes.PendingReleaseData.PendingKey(
                        pipePos, Direction.EAST, true, 7L)).floatValue(), 0.0F);

        CompoundTag onlyInvalidPending = new CompoundTag();
        ListTag onlyInvalidList = new ListTag();
        onlyInvalidList.add(missingEpoch.copy());
        onlyInvalidList.add(zeroEpoch.copy());
        onlyInvalidPending.put("contributions", onlyInvalidList);
        assertTrue(WaterIntakeVoidPipes.PendingReleaseData.load(onlyInvalidPending, null).isEmpty(),
                "a pending table with only epochless entries must load empty");

        CompoundTag trackerTag = new CompoundTag();
        trackerTag.putInt("outFace", Direction.WEST.get3DDataValue());
        ListTag trackerList = new ListTag();
        trackerList.add(missingEpoch.copy());
        trackerList.add(zeroEpoch.copy());
        trackerList.add(validEpoch.copy());
        trackerTag.put("contributions", trackerList);

        WaterIntakeVoidPipes.PressureTracker tracker = new WaterIntakeVoidPipes.PressureTracker();
        tracker.loadFromTag(trackerTag);
        assertEquals(1, tracker.contributions().size(),
                "tracker load must skip contributions with missing or zero epoch");
        assertFalse(tracker.contributions().containsKey(westFace));
        assertFalse(tracker.contributions().containsKey(southFace));
        assertEquals(new WaterIntakeVoidPipes.AppliedContribution(true, 32.0F, 7L),
                tracker.contributions().get(eastFace));

        CompoundTag onlyInvalidTracker = new CompoundTag();
        onlyInvalidTracker.putInt("outFace", Direction.WEST.get3DDataValue());
        ListTag onlyInvalidTrackerList = new ListTag();
        onlyInvalidTrackerList.add(contributionEntry(pipePos, Direction.WEST, true, 128.0F, 0L));
        onlyInvalidTracker.put("contributions", onlyInvalidTrackerList);
        WaterIntakeVoidPipes.PressureTracker emptyTracker = new WaterIntakeVoidPipes.PressureTracker();
        emptyTracker.loadFromTag(onlyInvalidTracker);
        assertFalse(emptyTracker.hasApplied(), "epochless tracker contributions must not count as applied");
        assertTrue(emptyTracker.contributions().isEmpty());
    }

    private static CompoundTag contributionEntry(BlockPos pos, Direction face, boolean inward,
            float pressure, long epoch) {
        CompoundTag entry = new CompoundTag();
        entry.putInt("x", pos.getX());
        entry.putInt("y", pos.getY());
        entry.putInt("z", pos.getZ());
        entry.putInt("face", face.get3DDataValue());
        entry.putBoolean("inward", inward);
        entry.putFloat("pressure", pressure);
        entry.putLong("epoch", epoch);
        return entry;
    }
}
