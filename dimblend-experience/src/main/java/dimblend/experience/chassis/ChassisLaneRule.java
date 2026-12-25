package dimblend.experience.chassis;

import dimblend.worldgen.CorridorTrackProfile;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端可用的 lane → 轨道材质映射，口径与 {@link CorridorTrackProfile#forDelegate} 一致：
 * surface/underground 由 SlicedOverworld 决定，twilight/voidscape 走专门分支，其余已知
 * lane 按名字匹配，未知 modded lane 落到 {@link CorridorTrackProfile#MOD}。
 *
 * <p>"unknown" 或空串表示客户端还没收到 {@code BandLaneSync} 的当前 lane，返回 null；
 * 调用方必须放行点击，不能猜一个 MOD 轨道去取消。</p>
 *
 * <p>2026-12-25 深暗 lane 改铺 {@code railways:track_byg_ebony_wide}：自然主线校验不再按单一 id
 * 精确相等，而是走 {@link CorridorTrackProfile#matchesGeneratedTrackId}（主 id / 可选回退 id /
 * 已生成区块的 legacy id 都接受，深暗同时接受乌木宽轨与旧的安山岩宽轨）；需要「注册表里实际
 * 会用哪个 id」时走 {@link #resolvedTrackId}，与服务端 {@code OakTrackCorridor.trackBlock}
 * 同一套 {@link CorridorTrackProfile#resolveTrackId} 解析。</p>
 */
public final class ChassisLaneRule {
    /** Lane name → profile；客户端尚未同步 lane 时返回 null（调用方必须放行）。 */
    @Nullable
    public static CorridorTrackProfile profile(@Nullable String lane) {
        if (lane == null || lane.isEmpty() || "unknown".equals(lane)) {
            return null;
        }
        return switch (lane) {
            case "surface" -> CorridorTrackProfile.SURFACE;
            case "underground" -> CorridorTrackProfile.UNDERGROUND;
            case "nether" -> CorridorTrackProfile.NETHER;
            case "end" -> CorridorTrackProfile.END;
            case "twilight" -> CorridorTrackProfile.TWILIGHT;
            case "starlight" -> CorridorTrackProfile.STARLIGHT;
            case "deeperdarker" -> CorridorTrackProfile.OTHERSIDE;
            case "aether" -> CorridorTrackProfile.AETHER;
            case "voidscape" -> CorridorTrackProfile.VOIDSCAPE;
            default -> CorridorTrackProfile.MOD;
        };
    }

    /**
     * The lane profile's primary track id (what new chunks aim to write); null when unsynced.
     * For {@code deeperdarker} this is {@code railways:track_byg_ebony_wide}.
     */
    @Nullable
    public static ResourceLocation trackId(@Nullable String lane) {
        CorridorTrackProfile profile = profile(lane);
        return profile == null ? null : profile.trackId();
    }

    /**
     * Registry-resolved track id for the lane: the primary id when {@code isRegistered} accepts
     * it, otherwise the profile's optional fallback (Deep Dark without BYG → andesite wide).
     * Same resolution the server's corridor writer uses, so both sides agree on what gets placed.
     */
    @Nullable
    public static ResourceLocation resolvedTrackId(@Nullable String lane, Predicate<ResourceLocation> isRegistered) {
        CorridorTrackProfile profile = profile(lane);
        return profile == null ? null : profile.resolveTrackId(isRegistered);
    }

    /**
     * True when {@code blockId} is an accepted generated main-line track for this lane: primary,
     * fallback or legacy id. Deep Dark accepts both {@code railways:track_byg_ebony_wide} and the
     * legacy {@code railways:track_create_andesite_wide}; other lanes only accept their own id,
     * so a BYG ebony track never qualifies on a non-Deep-Dark lane. Unsynced lanes return false.
     */
    public static boolean matches(@Nullable String lane, @Nullable ResourceLocation blockId) {
        CorridorTrackProfile profile = profile(lane);
        return profile != null && profile.matchesGeneratedTrackId(blockId);
    }

    private ChassisLaneRule() {
    }
}