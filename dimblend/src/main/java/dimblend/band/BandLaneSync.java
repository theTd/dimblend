package dimblend.band;

import dimblend.DimBlendRegistries;
import dimblend.api.BandNextLaneReveal;
import dimblend.api.RegionOverrides;
import dimblend.worldgen.BandLayout;
import dimblend.worldgen.RotatingChunkGenerator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Server side of the per-player band-lane push: each player in the rotating
 * dimension is told the {@link BandLayout#laneName} of the band they stand in,
 * plus the outward neighbor's lane when that neighbor is scripted (fixed
 * 0–20/32–33 or the forced closer of a freshly opened surface run) — random
 * draws are pushed as "" so the HUD shows "未知" without ever leaking the
 * seeded outcome. Creative players are the exception: they get the real lane
 * name of a random-drawn neighbor (build/debug view wants the spoiler), and the
 * dedupe key carries the creative flag so an in-place gamemode switch re-sends
 * and neither leaks the name into survival nor leaves a stale "未知" in
 * region. The client cannot derive lanes itself — band assignment for random
 * regions depends on the world seed, which is never synced — hence this push.
 * Sent only when the player's region, creative flag, the override state of
 * the region/its outward neighbor, or the reveal switch changes (lane and
 * next-lane are pure functions of those), so this is silent while a player
 * stays in one band in one gamemode. A region forced to a barren End by the
 * dragon chase is named 「末地」 ahead even for survival players: the forced lane
 * is public knowledge, not the seeded draw it replaced. A <b>randomly drawn</b>
 * End region stays 「未知」 unless {@link BandNextLaneReveal} says otherwise
 * (the dragon chase's {@code reveal_end_region} tune, default on) — fixed
 * 32–33 End regions are scripted and always named.
 */
public final class BandLaneSync {
    private final Map<UUID, Integer> sent = new HashMap<>();

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        sync(player, false);
    }

    public void pushBaseline(ServerPlayer player) {
        sync(player, true);
    }

    private void sync(ServerPlayer player, boolean baseline) {
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL)
                || !(level.getChunkSource().getGenerator() instanceof RotatingChunkGenerator rotating)) {
            forget(player.getUUID());
            if (baseline) {
                player.connection.send(new ClientboundCustomPayloadPacket(new BandLanePayload("unknown", "")));
            }
            return;
        }
        int region = BandLayout.regionOfBlockX(player.getBlockX(), rotating.bandSize());
        boolean creative = player.isCreative();
        // 实时读调参：面板里原地切「揭示前方的末地区域」必须立刻刷新所有人 HUD，所以它也是 key 的一位。
        boolean revealEnd = BandNextLaneReveal.revealEndRegion();
        // 去重 key 带创造位：原地切模式要重发，否则创造切生存会把真实区域名留在 HUD 上。
        // 也带“本区/前方区是否被强制改道”位：追逐中下一区被写成荒岛末地时玩家可能原地不动，
        // key 不变就不重发，「前方到达」会一直停在「未知」。
        int next = region + (region < 0 ? -1 : 1);
        int key = pushKey(region, creative, revealEnd,
                RegionOverrides.isBarren(region), RegionOverrides.isBarren(next));
        Integer previous = this.sent.put(player.getUUID(), key);
        if (previous != null && previous == key) {
            return;
        }
        String lane = laneAt(level, player.getBlockX());
        player.connection.send(new ClientboundCustomPayloadPacket(
                new BandLanePayload(lane, nextLaneAt(rotating, region, creative, revealEnd))));
    }

    public void forget(UUID playerId) {
        this.sent.remove(playerId);
    }

    public void reset() {
        this.sent.clear();
    }

    /** Lane of the band owning {@code blockX}, same resolution as chunk generation. Shared with the weather lock. */
    public static String laneAt(ServerLevel level, int blockX) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        if (!(generator instanceof RotatingChunkGenerator rotating)) {
            return "unknown";
        }
        int delegate = rotating.delegateIndexForBlockX(blockX);
        return BandLayout.laneName(rotating.delegates().get(delegate));
    }

    /**
     * Dedupe key: region, creative flag, the reveal switch and the override state of the region
     * and its outward neighbor. Every flag is needed: an override written while a player already
     * stands in the previous region must re-send, clearing it must re-send back to "未知", and
     * flipping the reveal tune must refresh the HUD in place.
     * Injective for realistic region indexes (region * 2 already multiplies).
     */
    static int pushKey(int region, boolean creative, boolean revealEnd, boolean barrenHere, boolean barrenNext) {
        return BandTrainMath.lanePushKey(region, creative) * 8
                + (barrenHere ? 1 : 0)
                + (barrenNext ? 2 : 0)
                + (revealEnd ? 4 : 0);
    }

    /**
     * Outward-neighbor lane: scripted neighbors give their name; a random draw gives "" for
     * survival/adventure (HUD 显示「未知」, 不剧透抽选结果). A forced barren End region counts as
     * known ({@link BandLayout#scriptedOutwardLaneName} returns "end"), because the chase must
     * announce 「末地」 ahead, and the fixed 0–20/32–33 scripted lanes are public too. The two
     * exceptions to "random draws stay unknown": creative players get the real lane name
     * (build/debug view wants the spoiler), and a random draw that lands on End is named when the
     * {@code reveal_end_region} tune ({@link BandNextLaneReveal}) is on.
     */
    private static String nextLaneAt(RotatingChunkGenerator rotating, int region, boolean creative, boolean revealEnd) {
        BandLayout layout = rotating.layoutOrNull();
        if (layout == null) {
            return "";
        }
        String lane = layout.scriptedOutwardLaneName(region);
        if (lane != null) {
            return lane;
        }
        if (!creative && !revealEnd) {
            return "";
        }
        // 下一格按“离出生点更远一格”解析出真实区域名。
        int next = region + (region < 0 ? -1 : 1);
        String drawn = BandLayout.laneName(layout.delegate(next));
        if (creative || (revealEnd && "end".equals(drawn))) {
            return drawn;
        }
        return "";
    }
}
