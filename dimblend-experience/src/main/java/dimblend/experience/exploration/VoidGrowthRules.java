package dimblend.experience.exploration;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.grapes.GrapeRegionRules;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.BonemealEvent;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;

@EventBusSubscriber(modid = DimBlend.MODID)
public final class VoidGrowthRules {

    public static final ResourceLocation ROTATING_DIMENSION = ResourceLocation.fromNamespaceAndPath("dimblend", "rotating");
    // Same id as VoidscapeBand.VOIDSCAPE_LEVEL, available when the core mod is absent.
    public static final ResourceLocation NATIVE_VOID_DIMENSION = ResourceLocation.fromNamespaceAndPath("voidscape", "void");

    private static final boolean INCLUDE_NATIVE_VOID_DIMENSION = true;
    private static final boolean BLOCK_CROP_GROW_EVENTS = true;
    private static final boolean BLOCK_PITCHER_RANDOM_TICKS = true;
    private static final boolean PAUSE_DRAIN_GROWTH_IN_VOID = true;
    private static final boolean BLOCK_FAKE_PLAYER_BONEMEAL_IN_VOID = false;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCropGrow(CropGrowEvent.Pre event) {
        if (event.getLevel() instanceof ServerLevel level
                && ((BLOCK_CROP_GROW_EVENTS && isVoidRegion(level, event.getPos()))
                        || GrapeRegionRules.isUnsuitable(level, event.getPos(), event.getState()))) {
            event.setResult(CropGrowEvent.Pre.Result.DO_NOT_GROW);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBonemeal(BonemealEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var player = event.getPlayer();
            // Dispenser crop growth calls applyBonemeal with a null player.
            if (blocksBonemeal(isVoidRegion(level, event.getPos()), player != null, player instanceof FakePlayer)) {
                event.setCanceled(true);
            }
        }
    }

    public static boolean isVoidRegion(ServerLevel level, BlockPos pos) {
        ResourceLocation dimension = level.dimension().location();
        boolean rotatingVoid = dimension.equals(ROTATING_DIMENSION) && ModList.get().isLoaded("dimblend")
                && RotatingGrowthRegion.isVoid(level, pos);
        return isVoidRegion(dimension, rotatingVoid);
    }

    static boolean isVoidRegion(ResourceLocation dimension, boolean rotatingVoid) {
        return rotatingVoid || (INCLUDE_NATIVE_VOID_DIMENSION && dimension.equals(NATIVE_VOID_DIMENSION));
    }

    /**
     * 维度级预筛（不算具体带位）：该维度是否<b>可能</b>含虚空区。
     *
     * <p>供逐区块的成熟作物补扫先短路（见 {@code VoidCropRegression#tickMatureCrops}）：
     * 主世界等无关维度只付两次字符串比较，不进区块与群系查询。</p>
     */
    public static boolean isVoidDimension(ServerLevel level) {
        return isVoidDimension(level.dimension().location());
    }

    static boolean isVoidDimension(ResourceLocation dimension) {
        return dimension.equals(ROTATING_DIMENSION)
                || (INCLUDE_NATIVE_VOID_DIMENSION && dimension.equals(NATIVE_VOID_DIMENSION));
    }

    static boolean blocksBonemeal(boolean voidRegion, boolean hasPlayer, boolean fakePlayer) {
        return BLOCK_FAKE_PLAYER_BONEMEAL_IN_VOID && voidRegion && (!hasPlayer || fakePlayer);
    }

    public static boolean blocksPitcherRandomTick(ServerLevel level, BlockPos pos) {
        return BLOCK_PITCHER_RANDOM_TICKS && isVoidRegion(level, pos);
    }

    public static boolean pausesDrainGrowth(ServerLevel level, BlockPos pos) {
        return PAUSE_DRAIN_GROWTH_IN_VOID && isVoidRegion(level, pos);
    }

    private VoidGrowthRules() {
    }
}
