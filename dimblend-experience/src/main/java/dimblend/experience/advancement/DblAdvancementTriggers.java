package dimblend.experience.advancement;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class DblAdvancementTriggers {
    private static final Set<ResourceLocation> COOKERY_BITES = Set.of(
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "slime_ball_meal"),
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "qingtuan_plate"));

    private DblAdvancementTriggers() {
    }

    public static void onCabinetPopBottle(Level level, BlockPos pos) {
        if (level instanceof ServerLevel serverLevel) {
            DblNearbyPlayers.forEachWithin(serverLevel, pos, 8.0,
                    player -> DblAdvancements.award(player, DblAdvancements.BAZOOOOKA,
                            DblAdvancements.CRITERION_CABINET_FIRED));
        }
    }

    /**
     * 岩浆融掉 Sable 载具上的方块：8 格内的玩家点亮「别动我的车！」。
     *
     * <p>传 <b>plot 坐标</b>（子层级本地坐标），让 {@link DblNearbyPlayers} 先解析所属
     * 子层级再投影；传已投影的世界坐标会丢子层级归属，玩家与载具的坐标口径也对不上。
     * 调用点在 {@code SableLavaMelt#meltBlock} 的 {@code level.removeBlock(plotPos, false)}
     * 之后一行（见 {@code .brief/W5_WIRING.md}）。</p>
     */
    public static void onSableLavaMelted(ServerLevel level, BlockPos plotPos) {
        DblNearbyPlayers.forEachWithin(level, plotPos, 8.0,
                player -> DblAdvancements.award(player, DblAdvancements.DONT_TOUCH_MY_CAR,
                        DblAdvancements.CRITERION_LAVA_MELTED_SABLE_BLOCK));
    }

    public static void onFoodBiteEaten(BlockState state, Player player) {
        if (player instanceof ServerPlayer serverPlayer
                && COOKERY_BITES.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()))) {
            DblAdvancements.award(serverPlayer, DblAdvancements.TASTY_AND_FLAMMABLE,
                    DblAdvancements.CRITERION_EAT_BITE);
        }
    }

    public static void onPortableEngineDestroyed(ServerLevel level, BlockPos pos) {
        DblNearbyPlayers.forEachWithin(level, pos, 4.0,
                player -> DblAdvancements.award(player, DblAdvancements.PORTABLE,
                        DblAdvancements.CRITERION_PORTABLE_ENGINE_SELF_DESTRUCT));
    }

    public static void onDieselEngineOverload(ServerLevel level, BlockPos pos) {
        DblNearbyPlayers.forEachWithin(level, pos, 8.0,
                player -> DblAdvancements.award(player, DblAdvancements.BOOM_BOOM_BOOM,
                        DblAdvancements.CRITERION_DIESEL_ENGINE_OVERLOAD));
    }

    public static void onElectricMotorOverload(ServerLevel level, BlockPos pos) {
        DblNearbyPlayers.forEachWithin(level, pos, 8.0,
                player -> DblAdvancements.award(player, DblAdvancements.MY_EARS,
                        DblAdvancements.CRITERION_ELECTRIC_MOTOR_OVERLOAD));
    }
}
