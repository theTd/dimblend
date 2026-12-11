package dimblend.experience.compat.cookery;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 黏液球当打火石用：右键森罗厨房的灶台可以点火。
 *
 * <p>只提供「判定 + 服务端事件通知」两件事，真正的注入在
 * {@code CookeryStoveLighterMixin}（灶台 {@code StoveBlock#useItemOn} 的
 * {@code ItemStack#is(TagKey)} 与 {@code ItemStack#shrink(I)} 两个 {@code @WrapOperation}）。</p>
 *
 * <p>为什么不是「再加一条物品标签」：{@code LIT_STOVE} 是厨房自己的物品标签，本 mod
 * 不改别人的数据包，只在 {@code useItemOn} 的判定口把黏液球并入「能点火的物品」。</p>
 *
 * <p>为什么消耗要走 {@code shrink} 而不在判定口自己扣：灶台原有的「火焰弹」分支本来就会
 * {@code held.shrink(1)}，我们只是让黏液球走进同一分支（含
 * {@code SoundEvents.FIRECHARGE_USE} 与厨房 {@code lit_the_stove} 进度触发器）；创造模式
 * 由 mixin 里的 {@code hasInfiniteMaterials()} 判据跳过扣除，与 {@code ImmersiveBowlReturnMixin}
 * 的做法一致。</p>
 *
 * <p>监听器留给后续批次接「美味又易燃」进度，目前只有注册 / 通知两条 API 与单测在用。</p>
 */
public final class StoveSlimeIgnition {

    /** 监听器在服务端主线程注册、也只在主线程触发；CopyOnWrite 只是为了不改动遍历中的表。 */
    private static final List<Consumer<ServerPlayer>> LISTENERS = new CopyOnWriteArrayList<>();

    /** 黏液球才算燃料；空栈 / {@code null} 一律 false（{@code Items} 也不会被提前载入）。 */
    public static boolean isSlimeIgniter(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.is(Items.SLIME_BALL);
    }

    /** 注册「灶台被黏液球点燃」的回调；服务端线程调用，回调参数是点火的玩家。 */
    public static void registerIgniteListener(Consumer<ServerPlayer> listener) {
        if (listener != null) {
            LISTENERS.add(listener);
        }
    }

    /**
     * 灶台真的被黏液球点燃后调用（mixin 的 {@code shrink} 包装里，扣完数量之后）。
     *
     * <p>只有 {@link ServerPlayer} 才分发：进度 / 统计这类落点是服务端权威状态，客户端
     * 玩家对象在专用服务器上根本不存在。</p>
     */
    public static void onSlimeIgnited(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            notifyIgnited(serverPlayer);
        }
    }

    /**
     * 分发本体，包级可见：普通 JUnit 里没有 {@code ServerPlayer} 夹具（构造它要
     * {@code MinecraftServer} + 连接 + 维度），单测用这个口子验证「注册了就会收到通知」。
     */
    static void notifyIgnited(ServerPlayer player) {
        for (Consumer<ServerPlayer> listener : LISTENERS) {
            listener.accept(player);
        }
    }

    private StoveSlimeIgnition() {
    }
}
