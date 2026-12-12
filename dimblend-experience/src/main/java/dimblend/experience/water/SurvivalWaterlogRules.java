package dimblend.experience.water;

import java.util.Map;
import java.util.WeakHashMap;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * 生存模式禁止用水桶在任何地方制造含水方块（全维度、全部注水路径）。
 *
 * <p>口径来源（NeoForge 21.1.249 补丁后的 {@code BucketItem}，见
 * {@code neoforge-21.1.249-sources}）：</p>
 * <ol>
 *   <li>{@code use} 先算 {@code blockpos = hit.getBlockPos()}、{@code blockpos1 = blockpos.relative(hit.getDirection())}，
 *       再用 {@code canBlockContainFluid(player, level, blockpos, hitState) ? blockpos : blockpos1} 得到真正的落水格
 *       {@code blockpos2}，最后 5 参 {@code emptyContents(player, level, blockpos2, hit, stack)}。</li>
 *   <li>{@code emptyContents} 在 {@code pos} 上重算 {@code canPlaceLiquid}，失败且 {@code result != null} 时
 *       递归到 {@code result.getBlockPos().relative(result.getDirection())}。</li>
 *   <li>发射器走 4 参 {@code emptyContents(null, level, blockpos, null)}（{@code DispenseItemBehavior}），
 *       4 参只是转调 5 参。</li>
 *   <li>Create 机械手走 {@code Item#use}（{@code DeployerHandler}，6.0.10 字节码已核）。</li>
 * </ol>
 *
 * <p>因此「能不能含水」只能问 {@code LiquidBlockContainer#canPlaceLiquid}，不能用
 * {@code BlockState#hasProperty(WATERLOGGED)}：双台阶同时带 {@code WATERLOGGED} 属性，但
 * {@code SlabBlock#canPlaceLiquid} 对 {@link net.minecraft.world.level.block.state.properties.SlabType#DOUBLE}
 * 恒为 {@code false}（实心满块，水该落到相邻的 {@code blockpos1}）；反过来，
 * {@code SimpleWaterloggedBlock#canPlaceLiquid} 对水恒为 {@code true}，已经含水的方块也算「会含水」。</p>
 *
 * <p>已含水的方块要特别说清：{@code emptyContents} 在 {@code canPlaceLiquid} 通过之后只调一次
 * {@code placeLiquid} 就 {@code return true}，不看它的返回值。而
 * {@code SimpleWaterloggedBlock#placeLiquid} 对已经 {@code WATERLOGGED=true} 的方块返回 {@code false}
 * 且一个字节都不改，于是这一手在游戏里照样算「倒水成功」（水桶被换成空桶），
 * 既不会掉到后面 {@code setBlock(pos, 水)} 把方块整块替换掉的那条分支，也不会报任何错。
 * 所以拦截只能靠 {@code canPlaceLiquid}——它恰好把「已经含水」也判成「会含水」。</p>
 */
public final class SurvivalWaterlogRules {

    /** 服务端 actionbar（hotbar）提示的翻译键；lang 文件需同步补齐中英繁三份。 */
    public static final String MESSAGE_KEY = "message.dimblend_experience.cannot_waterlog";

    /**
     * 每个玩家上一次发出提示的 {@code gameTime}，用于同一 tick 去重。
     *
     * <p>弱键：{@link net.minecraft.world.entity.Entity#equals} 按实体 id 比、{@code hashCode} 就是 id，
     * 所以一对一不串号；玩家退出后对象被回收，条目自动清掉。</p>
     */
    private static final Map<ServerPlayer, Long> LAST_NOTICE_TICK = new WeakHashMap<>();

    /** 谁在尝试放水。{@link #AUTOMATION} 覆盖发射器与任何拿不到玩家的自动化。 */
    public enum Actor {
        /** 没有玩家：发射器、以及其它把 {@code player} 传 {@code null} 的自动化。 */
        AUTOMATION,
        /** 生存 / 冒险。 */
        SURVIVAL,
        /** 旁观：永远不会被放行，也不吃创造豁免。 */
        SPECTATOR,
        /** 创造：唯一豁免。 */
        CREATIVE;

        public static Actor of(@Nullable Player player) {
            if (player == null) {
                return AUTOMATION;
            }
            if (player.isSpectator()) {
                return SPECTATOR;
            }
            return player.hasInfiniteMaterials() ? CREATIVE : SURVIVAL;
        }

        public boolean exemptFromWaterlogBan() {
            return this == CREATIVE;
        }
    }

    /**
     * 保留的三布尔口径（{@code Batch1115FluidAndPumpRulesTest} 钉死签名与语义）：
     * 只有「非创造 + 水桶 + 目标会含水」三者同时成立才拦。
     */
    public static boolean shouldBlockWaterlog(boolean hasInfiniteMaterials, boolean isWaterBucket,
            boolean isWaterloggableTarget) {
        return !hasInfiniteMaterials && isWaterBucket && isWaterloggableTarget;
    }

    /** 覆盖全部来路（含 {@code null} 玩家）的判定，与三布尔版语义一致：只有创造豁免。 */
    public static boolean shouldBlockWaterlog(Actor actor, boolean isWaterBucket, boolean isWaterloggableTarget) {
        return shouldBlockWaterlog(actor.exemptFromWaterlogBan(), isWaterBucket, isWaterloggableTarget);
    }

    /** 桶里装的是不是水（岩浆桶 / 空桶 / 细雪桶全部放行）。{@code Fluid#is(TagKey)} 已废弃，走流体状态判标签。 */
    public static boolean placesWater(BucketItem bucket) {
        return bucket.content.defaultFluidState().is(FluidTags.WATER);
    }

    /**
     * 原版 {@code BucketItem#canBlockContainFluid} 的等价实现（该方法是 {@code protected}，mixin 里调不到）。
     */
    public static boolean canBlockContainFluid(@Nullable Player player, Level level, BlockPos pos, BlockState state,
            Fluid content) {
        return state.getBlock() instanceof LiquidBlockContainer container
                && container.canPlaceLiquid(player, level, pos, state, content);
    }

    /**
     * 原版 {@code BucketItem#use} 的落水格：命中的方块自己就能装液体时落在它身上，否则落到相邻那一格。
     *
     * <p>必须与 {@code canBlockContainFluid} 的 {@code canPlaceLiquid} 口径完全一致，否则
     * {@code use} 与 {@code emptyContents} 两个注入点会各判一次、给出不同结论（双台阶就是这条分岔）。</p>
     */
    public static BlockPos landingPos(boolean clickedBlockCanContainFluid, BlockPos clickedPos, BlockPos adjacentPos) {
        return clickedBlockCanContainFluid ? clickedPos : adjacentPos;
    }

    /**
     * 落水格 {@code pos} 是不是「会变成含水方块」的位置。
     *
     * @param bucket 触发这次放水的桶（只看它的流体是不是水）
     * @param player 归属玩家；{@code null} 表示发射器一类的无玩家自动化
     */
    public static boolean shouldBlockAt(BucketItem bucket, @Nullable Player player, Level level, BlockPos pos) {
        if (!placesWater(bucket)) {
            return false;
        }
        Actor actor = Actor.of(player);
        if (actor.exemptFromWaterlogBan()) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        return shouldBlockWaterlog(actor, true, canBlockContainFluid(player, level, pos, state, bucket.content));
    }

    /**
     * 同一玩家同一 tick 最多放行一条提示（纯判定层，单测直接覆盖）。
     *
     * <p>只拒绝「上次就发在这个 tick」这一种情况：{@code lastSentTick == null} 一定放行；
     * gameTime 被读档/指令往回拨时值不相等，也照常放行——宁可多发一条，也不要整段哑掉。</p>
     *
     * @param lastSentTick 上一次发提示时的 {@code gameTime}；{@code null} 表示还没发过
     * @param currentTick  这一次的 {@code gameTime}
     */
    public static boolean shouldSendNotice(@Nullable Long lastSentTick, long currentTick) {
        return lastSentTick == null || lastSentTick.longValue() != currentTick;
    }

    /**
     * 给拦下来的真实玩家发一次 hotbar 提示，同一玩家同一 tick 最多一条。
     *
     * <p>只有真玩家才发：发射器等自动化路径 {@code player == null} 直接跳过；{@code FakePlayer}
     * （Create 机械手 / 各类自动化）也显式跳过。注意它其实不会 NPE——NeoForge 21.1.249 的
     * {@code FakePlayer} 构造期就把 {@code connection} 换成 {@code FakePlayerNetHandler}
     * （内部挂一个 {@code FakeConnection} 假连接，{@code send} 全是空实现），并且自己覆写了
     * {@code displayClientMessage} 成空方法（{@code FakePlayer.java:100}、{@code :104}、{@code :196}）；
     * 所以发出去既不会崩、也不会有任何人看到，这里显式跳过只是为了把意图写在代码里。</p>
     *
     * <p>去重口径按 {@code (ServerPlayer, gameTime)}。双手各持一桶水、同一 tick 先后点同一格干燥台阶时，
     * {@code MAIN_HAND} 与 {@code OFF_HAND} 两次 {@code use} 都会 {@code pass}，原本会把同一句 actionbar
     * 刷两遍；记一笔之后就只发一条。状态是 {@link WeakHashMap}（键弱引用），玩家退出后被回收，
     * 条目随之消失，不会像强引用表那样攒着不掉。写入只发生在服务端线程
     * （{@code use} / {@code dispenseFrom} / 机械手全在主线程），不需要额外加锁。</p>
     */
    public static void notifyBlocked(@Nullable Player player, Level level) {
        if (level.isClientSide) {
            return;
        }
        if (!(player instanceof ServerPlayer serverPlayer) || player instanceof FakePlayer) {
            return;
        }
        long now = level.getGameTime();
        if (!shouldSendNotice(LAST_NOTICE_TICK.get(serverPlayer), now)) {
            return;
        }
        LAST_NOTICE_TICK.put(serverPlayer, now);
        serverPlayer.displayClientMessage(Component.translatable(MESSAGE_KEY), true);
    }

    private SurvivalWaterlogRules() {
    }
}
