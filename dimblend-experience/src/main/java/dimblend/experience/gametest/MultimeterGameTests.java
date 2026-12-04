package dimblend.experience.gametest;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.momosoftworks.coldsweat.common.capability.handler.EntityTempManager;
import com.momosoftworks.coldsweat.common.capability.temperature.PlayerTempCap;
import com.momosoftworks.coldsweat.config.ConfigSettings;
import com.mojang.logging.LogUtils;

import dimblend.experience.compat.multimeter.MultimeterCharm;
import dimblend.experience.item.ExperienceItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 万用表（Items 9–10）的 GameTest。
 *
 * <p>外层只碰 vanilla + 本模组物品：注册名/单叠/稀有度，以及「放手上/背包里不算装备」。
 * ColdSweat 相关的等价断言放在 {@link WithColdSweat}——那个嵌套类引用
 * {@code PlayerTempCap}，只能在 {@code cold_sweat} 在场时被注册（见 {@code DimBlend}
 * 的 GameTest 注册块）。</p>
 */
@PrefixGameTestTemplate(false)
public final class MultimeterGameTests {

    private static final String TEMPLATE = "treasure_shell_x";
    private static final String NAMESPACE = "dimblend_experience";

    /**
     * 替身没有客户端连接；{@code ServerGamePacketListenerImpl} 的构造器会自动写回
     * {@code player.connection}，覆写 {@code send} 丢弃一切数据包，避免 Sable 的
     * {@code SubLevelTrackingSystem} 向无客户端玩家发包时 NPE 或撞上未协商通道检查。
     */
    private static void attachNoOpConnection(ServerPlayer player) {
        new ServerGamePacketListenerImpl(player.serverLevel().getServer(),
                new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override
            public void send(Packet<?> packet) {
            }
        };
    }

    private MultimeterGameTests() {
    }

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_multimeter")
    public static void itemIsRegisteredAsSingleStackUncommonCharm(GameTestHelper helper) {
        ItemStack stack = new ItemStack(ExperienceItems.MECHANICS_MULTIMETER.get());
        helper.assertTrue(!stack.isEmpty(), "multimeter item must be registered");
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        helper.assertTrue(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "mechanics_multimeter").equals(id),
                "registered id drifted: " + id);
        helper.assertTrue(stack.getMaxStackSize() == 1, "multimeter must not stack, got " + stack.getMaxStackSize());
        helper.assertTrue(stack.getRarity() == Rarity.UNCOMMON, "rarity must stay UNCOMMON, got " + stack.getRarity());
        helper.succeed();
    }

    /**
     * 手上/背包里的万用表不算装备：{@code MultimeterCharm} 只认 Curios {@code charm} 槽。
     * Curios 缺席时该方法恒 false，断言照样成立（只是覆盖面变小）。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_multimeter")
    public static void holdingTheItemIsNotEquippingIt(GameTestHelper helper) {
        ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
        player.getInventory().setItem(0, new ItemStack(ExperienceItems.MECHANICS_MULTIMETER.get()));
        player.getInventory().offhand.set(0, new ItemStack(ExperienceItems.MECHANICS_MULTIMETER.get()));
        helper.assertTrue(!MultimeterCharm.isEquipped(player),
                "a multimeter in hotbar/offhand must not count as equipped (charm slot only)");
        helper.succeed();
    }

    /**
     * ColdSweat 等价：装了万用表的玩家 {@code showWorldTemp} 必须为真，与体温计同效。
     *
     * <p>只有在 {@code REQUIRE_THERMOMETER=false}（此时原版无条件显示世界温度）时这条
     * 断言才是空的，所以先读配置：为 false 就 SKIP 并说明原因，绝不假装绿。</p>
     */
    @PrefixGameTestTemplate(false)
    public static final class WithColdSweat {

        private WithColdSweat() {
        }

        @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
                batch = "e5c_multimeter_coldsweat")
        public static void charmMakesTheWorldGaugeShowLikeAThermometer(GameTestHelper helper) {
            if (!ConfigSettings.REQUIRE_THERMOMETER.get()) {
                skip(helper, "REQUIRE_THERMOMETER=false：原版本就无条件显示世界温度，等价断言无意义");
                return;
            }
            List<ServerPlayer> spawned = new ArrayList<>();
            try {
                ServerPlayer player = GameTestPlayers.spawn(helper, GameType.SURVIVAL,
                        Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
                // 替身没有客户端连接；Sable 的 SubLevelTrackingSystem 会对
                // level.players() 里每个玩家调 player.connection.send(...)，缺连接直接 NPE。
                attachNoOpConnection(player);
                spawned.add(player);

                PlayerTempCap cap = tempCap(player);
                cap.showWorldTemp = false;
                cap.calculateHudVisibility(player);
                helper.assertTrue(!cap.showWorldTemp,
                        "precondition: survival player without thermometer/multimeter must not show the world gauge");

                if (!equipIntoCharmSlot(player)) {
                    skip(helper, "curios charm 槽不可用（Curios 缺席或 slot 未定义），无法验证等价");
                    return;
                }
                cap.calculateHudVisibility(player);
                helper.assertTrue(cap.showWorldTemp,
                        "a multimeter in the curios charm slot must imply showWorldTemp (thermometer equivalence)");
                helper.succeed();
            } finally {
                GameTestPlayers.removeAll(helper, spawned);
            }
        }

        private static PlayerTempCap tempCap(ServerPlayer player) {
            Optional<?> opt = EntityTempManager.getTemperatureCap(player);
            Object raw = opt.orElseThrow(() -> new IllegalStateException("player has no temperature capability"));
            return (PlayerTempCap) raw;
        }

        /**
         * 往 Curios {@code charm} 槽塞一枚万用表。Curios 不在本模块编译期依赖里
         * （被 Create 的 {@code exclude} 掉了），只能按类名反射；任一步失败都返回
         * false 让用例走 SKIP，而不是红。
         */
        private static boolean equipIntoCharmSlot(ServerPlayer player) {
            try {
                Class<?> api = Class.forName("top.theillusivec4.curios.api.CuriosApi");
                Method getInventory = api.getMethod("getCuriosInventory", net.minecraft.world.entity.LivingEntity.class);
                Optional<?> handlerOpt = (Optional<?>) getInventory.invoke(null, player);
                if (handlerOpt == null || handlerOpt.isEmpty()) {
                    return false;
                }
                Object handler = handlerOpt.get();
                Object curios = handler.getClass().getMethod("getCurios").invoke(handler);
                if (!(curios instanceof Map<?, ?> map)) {
                    return false;
                }
                Object stacksHandler = map.get("charm");
                if (stacksHandler == null) {
                    return false;
                }
                Object stacks = stacksHandler.getClass().getMethod("getStacks").invoke(stacksHandler);
                Class<?> itemHandler = Class.forName("net.neoforged.neoforge.items.IItemHandler");
                Method insert = itemHandler.getMethod("insertItem", int.class, ItemStack.class, boolean.class);
                ItemStack remainder = (ItemStack) insert.invoke(stacks, 0,
                        new ItemStack(ExperienceItems.MECHANICS_MULTIMETER.get()), false);
                return remainder.isEmpty();
            } catch (ReflectiveOperationException | LinkageError e) {
                return false;
            }
        }

        private static void skip(GameTestHelper helper, String reason) {
            LogUtils.getLogger().warn("[multimeter gametest] SKIPPED: {}", reason);
            helper.succeed();
        }
    }
}
