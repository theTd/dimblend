package dimblend.experience.compat.grapes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GrapeRegionRulesTest {

    private static final List<String> LANES = List.of("surface", "underground", "end", "nether", "deeperdarker",
            "aether", "starlight", "voidscape", "twilight");

    @Test
    void allTrellisesAndCropsUseTheirVarietysRegionRules() {
        assertGrape("kaleidoscope_tavern:", Set.of("surface", "underground", "end", "deeperdarker",
                "aether", "starlight", "twilight"));
        assertGrape("kaleidoscope_tavern:gold_", Set.of("surface", "underground"));
        assertGrape("kaleidoscope_tavern:ice_", Set.of("deeperdarker", "aether", "starlight", "twilight"));
        assertGrape("kaleidoscope_dim_wine:crimson_", Set.of("nether"));
        assertGrape("kaleidoscope_dim_wine:warped_", Set.of("nether"));
    }

    @Test
    void netherBlocksOrdinaryGrapesButNotNetherNatives() {
        // 下界对所有非下界作物全局封禁：主世界葡萄搬进下界也不该长
        assertTrue(GrapeRegionRules.isUnsuitable(ResourceLocation.parse("kaleidoscope_tavern:grape_crop"), "nether"));
        assertTrue(GrapeRegionRules.isUnsuitable(
                ResourceLocation.parse("kaleidoscope_tavern:grapevine_trellis"), "nether"));
        assertFalse(GrapeRegionRules.isUnsuitable(
                ResourceLocation.parse("kaleidoscope_dim_wine:crimson_grape_crop"), "nether"));
        assertFalse(GrapeRegionRules.isUnsuitable(
                ResourceLocation.parse("kaleidoscope_dim_wine:warped_grape_crop"), "nether"));
    }

    private static void assertGrape(String prefix, Set<String> allowedLanes) {
        for (String kind : List.of("grapevine_trellis", "grape_crop")) {
            ResourceLocation block = ResourceLocation.parse(prefix + kind);
            assertTrue(GrapeRegionRules.showsJadeHint(block), block::toString);
            assertFalse(GrapeRegionRules.isUnsuitable(block, ""), "Unknown region must allow growth");
            for (String lane : LANES) {
                assertEquals(!allowedLanes.contains(lane), GrapeRegionRules.isUnsuitable(block, lane),
                        () -> block + " in " + lane);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
            "minecraft:overworld, surface",
            "minecraft:the_nether, nether",
            "minecraft:the_end, end",
            "voidscape:void, voidscape",
            "deeperdarker:otherside, deeperdarker",
            "aether:the_aether, aether",
            "eternal_starlight:starlight, starlight",
            "twilightforest:twilight_forest, twilight",
            "dimblend:rotating, ''",
            "other:unrecognized_dimension, ''"
    })
    void mapsNativeDimensionsToLanes(String dimension, String lane) {
        assertEquals(lane, GrapeRegionRules.nativeLane(ResourceLocation.parse(dimension)));
    }

    @Test
    void otherBlocksHaveNoGrapeRestrictionsOrHint() {
        for (String id : List.of("minecraft:wheat", "kaleidoscope_tavern:trellis", "other:ice_grape_crop")) {
            ResourceLocation block = ResourceLocation.parse(id);
            assertFalse(GrapeRegionRules.showsJadeHint(block));
            for (String lane : LANES) {
                assertFalse(GrapeRegionRules.isUnsuitable(block, lane));
            }
        }
    }
}
