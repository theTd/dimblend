package dimblend.experience.chassis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.worldgen.CorridorTrackProfile;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class ChassisLaneRuleTest {
    private static final ResourceLocation EBONY_WIDE =
            ResourceLocation.fromNamespaceAndPath("railways", "track_byg_ebony_wide");
    private static final ResourceLocation ANDESITE_WIDE =
            ResourceLocation.fromNamespaceAndPath("railways", "track_create_andesite_wide");
    private static final ResourceLocation PHANTOM_WIDE =
            ResourceLocation.fromNamespaceAndPath("railways", "track_phantom_wide");

    @Test
    void knownLanesMatchTheServerProfileSwitch() {
        assertEquals(CorridorTrackProfile.SURFACE.trackId(), ChassisLaneRule.trackId("surface"));
        assertEquals(CorridorTrackProfile.UNDERGROUND.trackId(), ChassisLaneRule.trackId("underground"));
        assertEquals(CorridorTrackProfile.NETHER.trackId(), ChassisLaneRule.trackId("nether"));
        assertEquals(CorridorTrackProfile.END.trackId(), ChassisLaneRule.trackId("end"));
        assertEquals(CorridorTrackProfile.TWILIGHT.trackId(), ChassisLaneRule.trackId("twilight"));
        assertEquals(CorridorTrackProfile.STARLIGHT.trackId(), ChassisLaneRule.trackId("starlight"));
        assertEquals(CorridorTrackProfile.OTHERSIDE.trackId(), ChassisLaneRule.trackId("deeperdarker"));
        assertEquals(CorridorTrackProfile.AETHER.trackId(), ChassisLaneRule.trackId("aether"));
        assertEquals(CorridorTrackProfile.VOIDSCAPE.trackId(), ChassisLaneRule.trackId("voidscape"));
        assertEquals(CorridorTrackProfile.OTHERSIDE, ChassisLaneRule.profile("deeperdarker"));
    }

    @Test
    void unknownModdedLaneUsesTheModFallback() {
        assertEquals(CorridorTrackProfile.MOD.trackId(), ChassisLaneRule.trackId("some_modded_lane"));
        assertEquals(CorridorTrackProfile.MOD.trackId(), ChassisLaneRule.trackId("mod"));
    }

    @Test
    void unsyncedLaneNeverGuesses() {
        assertNull(ChassisLaneRule.trackId(null));
        assertNull(ChassisLaneRule.trackId(""));
        assertNull(ChassisLaneRule.trackId("unknown"));
        assertNull(ChassisLaneRule.profile(null));
        assertNull(ChassisLaneRule.profile(""));
        assertNull(ChassisLaneRule.profile("unknown"));
        assertFalse(ChassisLaneRule.matches(null, EBONY_WIDE));
        assertFalse(ChassisLaneRule.matches("", ANDESITE_WIDE));
        assertFalse(ChassisLaneRule.matches("unknown", EBONY_WIDE));
        assertNull(ChassisLaneRule.resolvedTrackId(null, id -> true));
        assertNull(ChassisLaneRule.resolvedTrackId("unknown", id -> true));
    }

    @Test
    void deeperdarkerLaneUsesEbonyWideAndAcceptsLegacyAndesiteWide() {
        assertEquals(EBONY_WIDE, ChassisLaneRule.trackId("deeperdarker"),
                "深暗 lane 的主轨道是 railways:track_byg_ebony_wide（乌木列车宽轨）");
        assertTrue(ChassisLaneRule.matches("deeperdarker", EBONY_WIDE),
                "底盘校验必须接受新生成的乌木宽轨");
        assertTrue(ChassisLaneRule.matches("deeperdarker", ANDESITE_WIDE),
                "已生成旧深暗区块的 railways:track_create_andesite_wide 必须继续被接受");
        assertFalse(ChassisLaneRule.matches("deeperdarker", PHANTOM_WIDE),
                "其它轨道（如末地幻纱宽轨）不得在深暗 lane 被认作主线");
        assertFalse(ChassisLaneRule.matches("deeperdarker", null));
    }

    @Test
    void deeperdarkerResolvedTrackFollowsBlockRegistryLikeTheServerWriter() {
        assertEquals(EBONY_WIDE, ChassisLaneRule.resolvedTrackId("deeperdarker", id -> true),
                "注册表有乌木宽轨（带 BYG）时解析到 railways:track_byg_ebony_wide");
        assertEquals(ANDESITE_WIDE,
                ChassisLaneRule.resolvedTrackId("deeperdarker", id -> !id.equals(EBONY_WIDE)),
                "注册表缺乌木宽轨（无 BYG）时解析到回退的 railways:track_create_andesite_wide");
        assertEquals(CorridorTrackProfile.OTHERSIDE.resolveTrackId(id -> true),
                ChassisLaneRule.resolvedTrackId("deeperdarker", id -> true),
                "客户端 lane 规则与服务端 profile 必须走同一解析");
        assertEquals(CorridorTrackProfile.SURFACE.trackId(),
                ChassisLaneRule.resolvedTrackId("surface", id -> false),
                "无回退的 lane 解析结果始终是主 id");
    }

    @Test
    void otherLanesDoNotAcceptBygEbonyWide() {
        String[] otherLanes = {
                "surface", "underground", "nether", "end", "twilight", "starlight",
                "aether", "voidscape", "some_modded_lane"
        };
        for (String lane : otherLanes) {
            assertFalse(ChassisLaneRule.matches(lane, EBONY_WIDE),
                    "非深暗 lane 不得接受乌木宽轨：" + lane);
            assertTrue(ChassisLaneRule.matches(lane, ChassisLaneRule.trackId(lane)),
                    "各 lane 自己的主轨道 id 必须被接受：" + lane);
        }
        assertTrue(ChassisLaneRule.matches("starlight", ANDESITE_WIDE),
                "星光 lane 本来就是安山岩宽轨");
        assertTrue(ChassisLaneRule.matches("twilight", ANDESITE_WIDE),
                "暮色 lane 本来就是安山岩宽轨");
        assertFalse(ChassisLaneRule.matches("surface", ANDESITE_WIDE),
                "地表 lane 是桦木宽轨，不接受安山岩宽轨");
    }
}