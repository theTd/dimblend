package dimblend.experience.advancement;

import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

final class DblCarwashCriteria {
    /**
     * 水桶 / 湿海绵的「在场」半径（格）：车架包围盒到玩家的距离上限。
     *
     * <p>这两种工具只能清洗自己身边 5x5x5 的车架，玩家必须真的在车旁；24 格给「站在车上 /
     * 车旁 / 正走过去」留足余量，同时让世界另一头的玩家（哪怕只是碰巧离这台车架最近）不会被
     * 远处的一次清洗点亮成就。</p>
     */
    static final double MAX_AWARD_DISTANCE = 24.0;

    /**
     * 喷淋水枪的「在场」半径（格）：喷枪/固定喷头的命中点由弹道决定，玩家与车架可以隔开。
     *
     * <p>createfirefightingadd 的默认最大射程是锥形 50 / 扇形 35 格（配置可调到 512，但没有公开
     * 读取接口），取默认锥形 + 4 格余量，保证「对着车架喷水」的玩家不被距离闸门误伤。</p>
     */
    static final double MAX_NOZZLE_AWARD_DISTANCE = 54.0;

    private static final ResourceLocation NOZZLE_CONTROLLER =
            ResourceLocation.fromNamespaceAndPath("createfirefightingadd", "handheld_nozzle_controller");

    private static final Set<ResourceLocation> WASH_TOOLS = Set.of(
            ResourceLocation.withDefaultNamespace("water_bucket"),
            ResourceLocation.withDefaultNamespace("wet_sponge"),
            NOZZLE_CONTROLLER);

    private DblCarwashCriteria() {
    }

    /** 车架包围盒到玩家的<b>平方</b>距离是否在给定半径内（含边界）。 */
    static boolean isWithinAwardDistance(double distanceSquared, double maxDistance) {
        return distanceSquared <= maxDistance * maxDistance;
    }

    /** 按玩家手里的清洗工具取「在场」半径：水枪按弹道射程，桶/海绵按贴身清洗。 */
    static double maxAwardDistance(ServerPlayer player) {
        return holdsNozzleController(player) ? MAX_NOZZLE_AWARD_DISTANCE : MAX_AWARD_DISTANCE;
    }

    static boolean isHoldingWashTool(ServerPlayer player) {
        return isWashTool(player.getMainHandItem()) || isWashTool(player.getOffhandItem());
    }

    private static boolean holdsNozzleController(ServerPlayer player) {
        return isNozzleController(player.getMainHandItem()) || isNozzleController(player.getOffhandItem());
    }

    private static boolean isNozzleController(ItemStack stack) {
        return !stack.isEmpty() && NOZZLE_CONTROLLER.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private static boolean isWashTool(ItemStack stack) {
        return !stack.isEmpty() && isWashTool(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    static boolean isWashTool(ResourceLocation itemId) {
        return WASH_TOOLS.contains(itemId);
    }
}
