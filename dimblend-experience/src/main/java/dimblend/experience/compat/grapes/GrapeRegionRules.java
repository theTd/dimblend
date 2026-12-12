package dimblend.experience.compat.grapes;

import java.util.Map;
import java.util.Set;

import dimblend.experience.exploration.RotatingGrowthRegion;
import dimblend.experience.exploration.VoidGrowthRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/** The same region rules drive natural growth, drain targeting and Jade. */
public final class GrapeRegionRules {

    private static final Set<String> ICE_GRAPE_LANES = Set.of("deeperdarker", "starlight", "twilight", "aether");
    private static final boolean JADE_INCLUDE_GRAPE_CROPS = true;

    private enum Grape {
        ORDINARY, GOLD, ICE, NETHER;

        boolean growsIn(String lane) {
            return switch (this) {
                // 下界对非下界作物是全局封禁：只有绯红/诡异葡萄（NETHER）在下界带生长
                case ORDINARY -> !lane.equals("voidscape") && !lane.equals("nether");
                case GOLD -> lane.equals("surface") || lane.equals("underground");
                case ICE -> ICE_GRAPE_LANES.contains(lane);
                case NETHER -> lane.equals("nether");
            };
        }
    }

    private static final Map<ResourceLocation, Grape> GRAPES = Map.of(
            id("kaleidoscope_tavern:grapevine_trellis"), Grape.ORDINARY,
            id("kaleidoscope_tavern:grape_crop"), Grape.ORDINARY,
            id("kaleidoscope_tavern:gold_grapevine_trellis"), Grape.GOLD,
            id("kaleidoscope_tavern:gold_grape_crop"), Grape.GOLD,
            id("kaleidoscope_tavern:ice_grapevine_trellis"), Grape.ICE,
            id("kaleidoscope_tavern:ice_grape_crop"), Grape.ICE,
            id("kaleidoscope_dim_wine:crimson_grapevine_trellis"), Grape.NETHER,
            id("kaleidoscope_dim_wine:crimson_grape_crop"), Grape.NETHER,
            id("kaleidoscope_dim_wine:warped_grapevine_trellis"), Grape.NETHER,
            id("kaleidoscope_dim_wine:warped_grape_crop"), Grape.NETHER);

    private static final Map<ResourceLocation, String> NATIVE_LANES = Map.of(
            id("minecraft:overworld"), "surface",
            id("minecraft:the_nether"), "nether",
            id("minecraft:the_end"), "end",
            VoidGrowthRules.NATIVE_VOID_DIMENSION, "voidscape",
            id("deeperdarker:otherside"), "deeperdarker",
            id("aether:the_aether"), "aether",
            id("eternal_starlight:starlight"), "starlight",
            id("twilightforest:twilight_forest"), "twilight");

    public static boolean isUnsuitable(ResourceLocation blockId, String lane) {
        return isUnsuitable(GRAPES.get(blockId), lane);
    }

    /**
     * 是否本规则管辖的葡萄方块（10 种作物/棚架，见 {@link #GRAPES}）。
     *
     * <p>供虚空区倒退与下界全局规则识别「葡萄这一族」：葡萄作物/棚架不是原版
     * {@code CropBlock}（{@code GrapeCropBlock}/{@code GrapevineTrellisBlock} 只 extends
     * {@code Block} 并实现 {@code BonemealableBlock}），按类名认不出来，只能按注册 id 认。</p>
     */
    public static boolean isTrackedGrape(BlockState state) {
        return state != null && GRAPES.containsKey(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    /** 是否下界原生葡萄（绯红/诡异，仅在下界带生长）。 */
    public static boolean isNetherNativeGrape(BlockState state) {
        return state != null && GRAPES.get(BuiltInRegistries.BLOCK.getKey(state.getBlock())) == Grape.NETHER;
    }

    public static boolean isUnsuitable(ServerLevel level, BlockPos pos, BlockState state) {
        Grape grape = GRAPES.get(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        return grape != null && isUnsuitable(grape, laneAt(level, pos));
    }

    public static boolean showsJadeHint(ResourceLocation blockId) {
        return GRAPES.containsKey(blockId)
                && (JADE_INCLUDE_GRAPE_CROPS || blockId.getPath().endsWith("grapevine_trellis"));
    }

    static String nativeLane(ResourceLocation dimension) {
        return NATIVE_LANES.getOrDefault(dimension, "");
    }

    private static boolean isUnsuitable(Grape grape, String lane) {
        return grape != null && !lane.isEmpty() && !grape.growsIn(lane);
    }

    private static String laneAt(ServerLevel level, BlockPos pos) {
        ResourceLocation dimension = level.dimension().location();
        // Core is compile-only. Its lookup is only needed in the rotating dimension.
        if (dimension.equals(VoidGrowthRules.ROTATING_DIMENSION) && ModList.get().isLoaded("dimblend")) {
            return RotatingGrowthRegion.laneAt(level, pos);
        }
        return nativeLane(dimension);
    }

    private static ResourceLocation id(String id) {
        return ResourceLocation.parse(id);
    }

    private GrapeRegionRules() {
    }
}
