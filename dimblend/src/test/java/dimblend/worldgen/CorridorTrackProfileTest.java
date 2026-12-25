package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * B4：深暗（Otherside）预生成宽轨由标准宽轨改为乌木列车宽轨
 * （{@code railways:track_byg_ebony_wide}）的纯参数 / 解析 / 兼容断言。
 *
 * <p>{@link CorridorTrackProfile} 刻意不碰注册表：解析走
 * {@link CorridorTrackProfile#resolveTrackId(java.util.function.Predicate)} 的纯谓词，
 * 所以这里不需要 bootstrap 过的方块注册表。
 */
class CorridorTrackProfileTest {
    private static final ResourceLocation EBONY_WIDE =
            ResourceLocation.fromNamespaceAndPath("railways", "track_byg_ebony_wide");
    private static final ResourceLocation ANDESITE_WIDE =
            ResourceLocation.fromNamespaceAndPath("railways", "track_create_andesite_wide");
    private static final ResourceLocation PHANTOM_WIDE =
            ResourceLocation.fromNamespaceAndPath("railways", "track_phantom_wide");
    private static final ResourceLocation POLISHED_DEEPSLATE =
            ResourceLocation.withDefaultNamespace("polished_deepslate");

    @Test
    void othersidePrimaryTrackIsBygEbonyWideWithUnchangedRoadbed() {
        CorridorTrackProfile profile = CorridorTrackProfile.OTHERSIDE;
        assertEquals(EBONY_WIDE, profile.trackId(),
                "深暗 lane 新生成轨道必须是 railways:track_byg_ebony_wide（乌木列车宽轨）");
        assertEquals("railways:track_byg_ebony_wide", profile.trackId().toString(),
                "wide() 拼出的 id 不能多出 track_ 前缀或重复命名空间");
        assertEquals(POLISHED_DEEPSLATE, profile.foundationBlockId(),
                "深暗 lane 路基材质不变，仍是 minecraft:polished_deepslate");
        assertEquals(1, profile.foundationWidth(), "深暗 lane 路基宽度不变，仍是 1 格");
        assertEquals(0, profile.foundationHalfWidth(), "1 格宽 = 半宽 0");
        assertTrue(profile.hasFoundation(), "深暗 lane 仍有路基");
    }

    @Test
    void othersideDeclaresAndesiteWideAsFallbackAndLegacyId() {
        CorridorTrackProfile profile = CorridorTrackProfile.OTHERSIDE;
        assertEquals(ANDESITE_WIDE, profile.fallbackTrackId(),
                "缺 BYG 时的回退 id 是旧的标准宽轨 railways:track_create_andesite_wide");
        assertEquals(Set.of(EBONY_WIDE, ANDESITE_WIDE), profile.acceptedTrackIds(),
                "深暗 lane 接受的生成轨道 id = 乌木宽轨 + 旧安山岩宽轨");
    }

    @Test
    void baseSteamNRailsLanesHaveNoFallback() {
        for (CorridorTrackProfile profile : CorridorTrackProfile.values()) {
            if (profile == CorridorTrackProfile.OTHERSIDE) {
                continue;
            }
            assertNull(profile.fallbackTrackId(), "无可选 mod 门控的 lane 不应声明回退 id：" + profile);
            assertEquals(Set.of(profile.trackId()), profile.acceptedTrackIds(),
                    "其它 lane 只接受自己的主轨道 id：" + profile);
        }
    }

    @Test
    void resolutionPrefersPrimaryWhenRegistered() {
        assertEquals(EBONY_WIDE, CorridorTrackProfile.OTHERSIDE.resolveTrackId(id -> true),
                "注册表里有乌木宽轨（生产带 BYG）时必须写 railways:track_byg_ebony_wide");
        assertEquals(EBONY_WIDE, CorridorTrackProfile.OTHERSIDE.resolveTrackId(id -> id.equals(EBONY_WIDE)),
                "只要主 id 已注册就选主 id");
    }

    @Test
    void resolutionFallsBackToAndesiteWideWhenBygAbsent() {
        assertEquals(ANDESITE_WIDE,
                CorridorTrackProfile.OTHERSIDE.resolveTrackId(id -> !id.equals(EBONY_WIDE)),
                "BYG 缺席（dev / GameTest / 裁包）时回退 railways:track_create_andesite_wide");
        assertEquals(ANDESITE_WIDE,
                CorridorTrackProfile.OTHERSIDE.resolveTrackId(id -> id.equals(ANDESITE_WIDE)),
                "注册表只有回退 id 时选回退 id");
    }

    @Test
    void resolutionStillReturnsFallbackWhenFallbackIsMissingToo() {
        assertEquals(ANDESITE_WIDE, CorridorTrackProfile.OTHERSIDE.resolveTrackId(id -> false),
                "连回退 id 也不在注册表时返回回退 id，让调用方的硬失败报出真正缺的那个 id");
        for (CorridorTrackProfile profile : CorridorTrackProfile.values()) {
            if (profile == CorridorTrackProfile.OTHERSIDE) {
                continue;
            }
            assertEquals(profile.trackId(), profile.resolveTrackId(id -> false),
                    "没有回退的 lane 始终返回主 id，缺了照旧抛错：" + profile);
            assertEquals(profile.trackId(), profile.resolveTrackId(id -> true),
                    "已注册的 lane 返回主 id：" + profile);
        }
    }

    @Test
    void othersideLegacyRecognitionAcceptsBothEbonyAndAndesiteWide() {
        CorridorTrackProfile profile = CorridorTrackProfile.OTHERSIDE;
        assertTrue(profile.matchesGeneratedTrackId(EBONY_WIDE), "乌木宽轨必须被认作深暗主线");
        assertTrue(profile.matchesGeneratedTrackId(ANDESITE_WIDE), "旧区块的安山岩宽轨必须继续被认作深暗主线");
        assertFalse(profile.matchesGeneratedTrackId(PHANTOM_WIDE), "无关轨道 id 不得被认作深暗主线");
        assertFalse(profile.matchesGeneratedTrackId(POLISHED_DEEPSLATE), "路基方块不是轨道");
        assertFalse(profile.matchesGeneratedTrackId(null), "null 一律不匹配");
    }

    @Test
    void onlyOthersideLaneAcceptsBygEbonyWide() {
        for (CorridorTrackProfile profile : CorridorTrackProfile.values()) {
            if (profile == CorridorTrackProfile.OTHERSIDE) {
                assertTrue(profile.matchesGeneratedTrackId(EBONY_WIDE));
                continue;
            }
            assertFalse(profile.matchesGeneratedTrackId(EBONY_WIDE),
                    "非深暗 lane 不得因为深暗换轨而被放宽接受乌木宽轨：" + profile);
            assertFalse(profile.acceptedTrackIds().contains(EBONY_WIDE),
                    "非深暗 lane 的接受集合不含乌木宽轨：" + profile);
        }
    }

    @Test
    void nonOthersideLanesKeepTheirOriginalAcceptance() {
        // 原口径就是安山岩宽轨的 lane 维持只认安山岩宽轨；其它 lane 不接受安山岩宽轨。
        Set<CorridorTrackProfile> andesiteLanes = Set.of(CorridorTrackProfile.TWILIGHT,
                CorridorTrackProfile.STARLIGHT, CorridorTrackProfile.OTHERSIDE, CorridorTrackProfile.MOD);
        for (CorridorTrackProfile profile : CorridorTrackProfile.values()) {
            assertEquals(andesiteLanes.contains(profile), profile.matchesGeneratedTrackId(ANDESITE_WIDE),
                    "安山岩宽轨的接受范围不能被放宽：" + profile);
        }
        assertFalse(CorridorTrackProfile.SURFACE.matchesGeneratedTrackId(ANDESITE_WIDE));
        assertTrue(CorridorTrackProfile.STARLIGHT.matchesGeneratedTrackId(ANDESITE_WIDE));
        assertFalse(CorridorTrackProfile.STARLIGHT.matchesGeneratedTrackId(EBONY_WIDE));
    }

    @Test
    void neighborRecarvePreservesLegacyDeepDarkTrackButFirstGenerationWritesNewOne() {
        assertTrue(OakTrackCorridor.preservesLegacyTrack(
                        true, CorridorTrackProfile.OTHERSIDE, ANDESITE_WIDE, EBONY_WIDE),
                "邻块重刻碰到已生成深暗老区块的安山岩宽轨时必须原样保留，不重写旧区块");
        assertFalse(OakTrackCorridor.preservesLegacyTrack(
                        false, CorridorTrackProfile.OTHERSIDE, ANDESITE_WIDE, EBONY_WIDE),
                "首轮生成 / mirage 不保留，照当前解析结果写");
        assertFalse(OakTrackCorridor.preservesLegacyTrack(
                        true, CorridorTrackProfile.OTHERSIDE, EBONY_WIDE, EBONY_WIDE),
                "已是目标轨道 id 不属于旧轨道保留（由 writer 的更早分支幂等处理）");
        assertFalse(OakTrackCorridor.preservesLegacyTrack(
                        true, CorridorTrackProfile.OTHERSIDE, PHANTOM_WIDE, EBONY_WIDE),
                "不是该 lane 生成的轨道照常覆写");
        assertFalse(OakTrackCorridor.preservesLegacyTrack(
                        true, CorridorTrackProfile.STARLIGHT, EBONY_WIDE, ANDESITE_WIDE),
                "旧轨道保留不得把非深暗 lane 的接受范围放宽到乌木宽轨");
    }
}