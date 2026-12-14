package dimblend.experience.water;

import javax.annotation.Nullable;

import dimblend.experience.compat.dirtywater.DirtyWaterCompat;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MobBucketItem;
import net.minecraft.world.item.component.CustomData;

/**
 * 生存 / 自动化模式下水桶不再制造含水方块（2026-12-14 用户口径）。
 *
 * <p>口径原文：「水桶不再制造含水方块」——不是「整手右键不算数」。所以这里<b>不再</b>在
 * {@code BucketItem#use} 的 HEAD 一刀切 pass，而是放行原版流程、只把「往世界里写水」那一步按掉：
 * 桶照样换成空桶、方块保持干燥、屏幕上不给任何文字提示。</p>
 *
 * <p>落点选择依据（NeoForge 21.1.249 补丁后的 {@code BucketItem}，
 * {@code javap -c} 已逐个偏移核对，见下表）：</p>
 *
 * <table border="1">
 *   <caption>{@code emptyContents} 里所有会写世界的位置</caption>
 *   <tr><th>偏移</th><th>调用</th><th>本规则</th></tr>
 *   <tr><td>402</td><td>{@code LiquidBlockContainer#placeLiquid}（含水方块分支）</td>
 *       <td>返回 {@code false}，方块保持干燥；原版紧接着照旧 {@code playEmptySound} + {@code return true}</td></tr>
 *   <tr><td>458</td><td>{@code Level#setBlock}(水源)</td>
 *       <td>仅生物桶：假装成功返回 {@code true}，不写水源</td></tr>
 *   <tr><td>440</td><td>{@code Level#destroyBlock}（可替换方块先被拆掉）</td>
 *       <td>仅生物桶：跳过，草/花/雪层原地留着，鱼直接落在地面上</td></tr>
 *   <tr><td>228</td><td>{@code DimensionType#ultraWarm}（下界蒸发分支）</td>
 *       <td>仅生物桶：包成 {@code false}，下界倒鱼也不蒸发</td></tr>
 * </table>
 *
 * <p>为什么不看 {@code BlockState#hasProperty(WATERLOGGED)}：双台阶也带这个属性，但
 * {@code SlabBlock#canPlaceLiquid} 对 {@link net.minecraft.world.level.block.state.properties.SlabType#DOUBLE}
 * 恒为 {@code false}（水该落到相邻那一格）；反过来已含水的方块 {@code canPlaceLiquid} 仍为 {@code true}
 * （{@code SimpleWaterloggedBlock#placeLiquid} 对已含水返回 {@code false} 且一个字节都不改，
 * 但 {@code emptyContents} 不看它的返回值，于是这一手照样算「倒水成功」）。两处都只能问
 * {@code canPlaceLiquid} 本身，所以判定留在了 mixin 的调用点，规则类只回答「这次该不该压水」。</p>
 *
 * <p>生物桶（{@link MobBucketItem}：鳕鱼 / 鲑鱼 / 河豚 / 热带鱼 / 美西螈 / 蝌蚪）另有一套口径：
 * 不出水、只有鱼在地上扑腾、手里变回<b>一桶肮脏水质的水桶</b>，再用这桶脏水右键鱼就能把鱼收回
 * （{@code Bucketable#bucketMobPickup} 只比 {@code itemstack.getItem() == Items.WATER_BUCKET}，
 * 是值相等而非组件相等，脏水桶照样命中）。</p>
 */
public final class SurvivalWaterlogRules {

    /** 脏水的水位（{@code DirtyWaterRules#isDirtyPurity} 认定 {@code purity == 0} 为脏）。 */
    public static final int DIRTY_PURITY = 0;

    /** YAT 的纯度键。{@code WaterItems#dirty} / {@code WaterRules#isDirtyContainer} 读的也是它。 */
    private static final String PURITY_KEY = "Purity";

    /**
     * 本次桶操作里水是否已被本规则压掉。
     *
     * <p>只有 {@code BucketItem#use} 一个入口会读：线程内单值即可，用 {@link ThreadLocal} 而不是静态布尔，
     * 免得客户端渲染线程与服务端主线程互相串味。生命周期由
     * {@link #beginBucketUse()}（{@code use} HEAD 清零）/
     * {@link #endBucketUse()}（成功路径 {@code getEmptySuccessItem} 出栈前清零）夹住；
     * 即便某条失败分支漏清，下一次 {@code use} 的 HEAD 也会先清，不会影响后面的任何一次右键。</p>
     */
    private static final ThreadLocal<Boolean> SUPPRESSED = ThreadLocal.withInitial(() -> Boolean.FALSE);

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
     * 这一次 {@code emptyContents} 该不该把水压掉：水桶 + 非创造。
     *
     * <p>位置维度不再进这里——含水判定留在 mixin 的 {@code placeLiquid} 调用点（那里才拿得到
     * {@code canPlaceLiquid} 的结论），本方法只回答「这个桶、这个主人，允不允许往世界里写水」。</p>
     */
    public static boolean suppressWaterlog(BucketItem bucket, @Nullable Player player) {
        return placesWater(bucket) && !Actor.of(player).exemptFromWaterlogBan();
    }

    /** 是不是「倒出来是条活物」的水桶（鳕鱼 / 鲑鱼 / 河豚 / 热带鱼 / 美西螈 / 蝌蚪，含第三方同款）。 */
    public static boolean isWaterMobBucket(BucketItem bucket) {
        return bucket instanceof MobBucketItem && placesWater(bucket);
    }

    /** 生物桶是否走「只出鱼不出水」那一套（创造模式照旧放水放鱼）。 */
    public static boolean suppressesMobBucketWater(BucketItem bucket, @Nullable Player player) {
        return isWaterMobBucket(bucket) && suppressWaterlog(bucket, player);
    }

    /** {@code use} HEAD 调用：本次桶操作还没压过水。 */
    public static void beginBucketUse() {
        SUPPRESSED.set(Boolean.FALSE);
    }

    /** {@code use} 成功路径调用：读完了就清，别把标记留到下一次交互。 */
    public static void endBucketUse() {
        SUPPRESSED.set(Boolean.FALSE);
    }

    /** 真的压掉了一次写水（{@code placeLiquid} / {@code setBlock} 被拦下）时置位。 */
    public static void markSuppressed() {
        SUPPRESSED.set(Boolean.TRUE);
    }

    /**
     * 本次 {@code use} 里水是否被压掉过。
     *
     * <p>{@code nope_water}（{@code minecraft:placed_block} + {@code match_tool.items = minecraft:water_bucket}）
     * 的触发点就在 {@code use} 里，靠这个标记区分「真放了水」和「桶空了但一滴水没写」。</p>
     */
    public static boolean wasSuppressed() {
        return SUPPRESSED.get();
    }

    /**
     * 生物桶倒空之后留在手里的东西：一桶肮脏水质的水桶。
     *
     * <p>打标口径与 YAT 的 {@code WaterPurity#addPurity} 等价（{@code CUSTOM_DATA.Purity = 0}），
     * 但不直接引用 YAT 的类：YAT 缺席时纯度概念不存在，退回普通空桶，不写任何组件——
     * 否则会给一桶本来干净的水桶打上「脏」的标记。</p>
     */
    public static ItemStack dirtyWaterBucket() {
        ItemStack bucket = new ItemStack(Items.WATER_BUCKET);
        if (DirtyWaterCompat.purityAvailable()) {
            CustomData.update(DataComponents.CUSTOM_DATA, bucket, tag -> tag.putInt(PURITY_KEY, DIRTY_PURITY));
        }
        return bucket;
    }

    private SurvivalWaterlogRules() {
    }
}
