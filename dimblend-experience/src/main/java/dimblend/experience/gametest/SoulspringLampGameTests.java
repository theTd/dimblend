package dimblend.experience.gametest;

import java.util.ArrayList;
import java.util.List;

import com.momosoftworks.coldsweat.common.item.SoulspringLampItem;
import com.momosoftworks.coldsweat.core.init.ModItemComponents;
import com.momosoftworks.coldsweat.core.init.ModItems;
import com.momosoftworks.coldsweat.data.item_component.SoulspringLampData;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 灵魂之泉灯回到原版 64 容量（Item 13）的 GameTest。
 *
 * <p>三条断言分别对应 {@code SoulspringLampItemMixin} 的三个代表：写入夹
 * （{@code setFuel}）、读取夹（{@code getFuel}）、老存档写回（{@code inventoryTick}
 * 服务端 HEAD）。引用 ColdSweat 类型，只在 {@code cold_sweat} 在场时注册。</p>
 */
@PrefixGameTestTemplate(false)
public final class SoulspringLampGameTests {

    private static final String TEMPLATE = "item_drain_refill";
    private static final String NAMESPACE = "dimblend_experience";
    private static final double CAPACITY = 64.0D;

    private SoulspringLampGameTests() {
    }

    /** 写入口：{@code setFuel} 的入参被夹到 [0, 64]，NaN/±Inf 归 0。 */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_soulspring_lamp")
    public static void setFuelClampsAboveCapacity(GameTestHelper helper) {
        ItemStack stack = lampWith(0.0D, false);
        SoulspringLampItem.setFuel(stack, 300.0D);
        helper.assertTrue(SoulspringLampItem.getFuel(stack) == CAPACITY,
                "setFuel(300) must land on 64, got " + SoulspringLampItem.getFuel(stack));

        SoulspringLampItem.setFuel(stack, -12.0D);
        helper.assertTrue(SoulspringLampItem.getFuel(stack) == 0.0D,
                "setFuel(-12) must land on 0, got " + SoulspringLampItem.getFuel(stack));

        SoulspringLampItem.setFuel(stack, Double.NaN);
        helper.assertTrue(SoulspringLampItem.getFuel(stack) == 0.0D,
                "setFuel(NaN) must land on 0 (otherwise the fuel bar turns NaN), got "
                        + SoulspringLampItem.getFuel(stack));
        helper.succeed();
    }

    /** 读出口：组件里已经躺着 300 的老灯，{@code getFuel} 也必须只报 64。 */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_soulspring_lamp")
    public static void getFuelClampsLegacyOverCapacityValues(GameTestHelper helper) {
        ItemStack stack = lampWith(300.0D, true);
        helper.assertTrue(SoulspringLampItem.getFuel(stack) == CAPACITY,
                "getFuel on a 300-fuel legacy lamp must read 64, got " + SoulspringLampItem.getFuel(stack));

        ItemStack nan = lampWith(Double.POSITIVE_INFINITY, true);
        helper.assertTrue(SoulspringLampItem.getFuel(nan) == 0.0D,
                "infinite fuel must read 0, got " + SoulspringLampItem.getFuel(nan));
        helper.succeed();
    }

    /**
     * 老存档迁移：服务端 {@code inventoryTick} 把组件里的 300 一次性写回 64，且
     * {@code lit} 原样保留。
     *
     * <p>替身玩家的 {@code tickCount} 置 1，让原版方法体在 {@code tickCount % 5 != 0}
     * 处提前返回——只留我们的 HEAD 写回，避免在 GameTest 里跑整套燃料/音效逻辑。</p>
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_soulspring_lamp")
    public static void legacyOverCapacityIsRewrittenOnServerTick(GameTestHelper helper) {
        ItemStack stack = lampWith(300.0D, true);
        List<ServerPlayer> spawned = new ArrayList<>();
        try {
            ServerPlayer player = GameTestPlayers.spawn(helper, GameType.SURVIVAL,
                    Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
            // 替身没有客户端连接；Sable 的 SubLevelTrackingSystem 会对
            // level.players() 里每个玩家调 player.connection.send(...)，缺连接直接 NPE。
            attachNoOpConnection(player);
            spawned.add(player);
            player.tickCount = 1;

            // 走 item 虚方法（不做强转：SOULSPRING_LAMP 的静态类型是 Item，强转成
            // SoulspringLampItem 只是"碰巧成立"，虚调用语义上完全等价）
            stack.getItem().inventoryTick(stack, helper.getLevel(), player, 0, false);

            SoulspringLampData data = stack.get(ModItemComponents.SOULSPRING_LAMP_DATA.get());
            helper.assertTrue(data != null, "lamp data component must survive the rewrite");
            helper.assertTrue(data.fuel() == CAPACITY,
                    "server-side inventoryTick must rewrite 300 -> 64, got " + data.fuel());
            helper.assertTrue(data.lit(), "lit flag must be preserved by the rewrite");
            helper.succeed();
        } finally {
            GameTestPlayers.removeAll(helper, spawned);
        }
    }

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

    private static ItemStack lampWith(double fuel, boolean lit) {
        ItemStack stack = new ItemStack(ModItems.SOULSPRING_LAMP.get());
        stack.set(ModItemComponents.SOULSPRING_LAMP_DATA.get(), new SoulspringLampData(fuel, lit));
        return stack;
    }
}
