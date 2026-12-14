package dimblend.experience.compat.sable;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.GrowingPlantBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WaterlilyBlock;
import net.neoforged.fml.ModList;

/**
 * Sable 子层级里的「作物」放置预测口径（2026-12-14 用户口径，方案名 {@code forbid_clean_no_ghost}）。
 *
 * <p>现象：在列车（Sable 子层级）的暗处种作物时，客户端先按自己的光照/邻接算出
 * {@code canSurvive == true} 就地摆一个方块，服务端算出来的却是 {@code false}，于是
 * 方块闪一下随即被服务端校正掉（幽灵方块），而客户端 {@code BlockItem#place} 里那句
 * {@code stack.shrink(1)} 已经扣过种子，服务端又不会因为「什么都没发生」而回同步，
 * 手里就少了一颗（种子隐形消耗）。</p>
 *
 * <p>修法分两半，本类只提供判定：</p>
 * <ul>
 *   <li><b>客户端</b>：{@code BlockItem#place} 在子层级里直接不做预测
 *       （{@code SableCropClientPredictMixin} 返回 {@code InteractionResult.FAIL}）。
 *       {@code Minecraft#startUseItem} 对 {@code FAIL} 是立即 {@code return}，
 *       所以既不摆幽灵方块、也不本地扣种子、也不会掉到 {@code gameMode.useItem} 去试副手；
 *       服务端包（{@code ServerboundUseItemOnPacket}）在 {@code MultiPlayerGameMode#startPrediction}
 *       里先于预测构造、预测返回后无条件发出，所以真放置照旧由服务端完成。</li>
 *   <li><b>服务端</b>：{@code ServerPlayerGameMode#useItemOn} 返回时按单槽回同步手持物
 *       （{@code ServerUseItemOnResyncMixin}），防止任何一次被服务端否掉的放置留下本地扣数。</li>
 * </ul>
 *
 * <p>只对「放下去要问环境」的方块生效：普通方块（石头、木板、机器）在子层级里客户端与服务端
 * 结论一致，没必要为了它们把每一次放置都变成一次服务端往返。判断按<b>类层级</b>做，
 * 所以森罗的 {@code BaseCropBlock extends CropBlock extends BushBlock} 之类模组作物自动命中。</p>
 *
 * <p>名字沿用 {@code isLightSensitive}：主要成因确实是光照（{@code CropBlock#canSurvive} 要
 * {@code getRawBrightness(pos, 0) >= 8}），但甘蔗/仙人掌/竹子/藤/睡莲/发光地衣这几类问的是
 * 「邻接的水/方块面/流体」——同样是「跨端可能算出不同结论」的环境查询，一并归进这一档。</p>
 */
public final class SableCropPlacementRules {

    /**
     * 这个方块是不是「放下去要问环境」的那一类。
     *
     * <p>{@code instanceof BushBlock} 一口气覆盖 {@code CropBlock}（小麦/胡萝卜/马铃薯/甜菜/火把花）、
     * {@code StemBlock}（南瓜/西瓜梗）、{@code SaplingBlock}、{@code FlowerBlock}、{@code MushroomBlock}、
     * {@code TallGrassBlock}、{@code WaterlilyBlock}；剩下几类在原版里不继承 {@code BushBlock}，
     * 单列出来。</p>
     */
    public static boolean isLightSensitive(@Nullable Block block) {
        return block != null && isEnvironmentDependent(block.getClass());
    }

    /**
     * 类层级版本（单测直接打这个：{@code Bootstrap} 起不来时不碰 {@code Blocks.*} 实例）。
     */
    public static boolean isEnvironmentDependent(@Nullable Class<?> blockType) {
        if (blockType == null) {
            return false;
        }
        return BushBlock.class.isAssignableFrom(blockType)
                || GrowingPlantBlock.class.isAssignableFrom(blockType)
                || SugarCaneBlock.class.isAssignableFrom(blockType)
                || CactusBlock.class.isAssignableFrom(blockType)
                || BambooStalkBlock.class.isAssignableFrom(blockType)
                || BambooSaplingBlock.class.isAssignableFrom(blockType)
                || ChorusFlowerBlock.class.isAssignableFrom(blockType)
                || CocoaBlock.class.isAssignableFrom(blockType)
                || VineBlock.class.isAssignableFrom(blockType)
                || WaterlilyBlock.class.isAssignableFrom(blockType)
                || MultifaceBlock.class.isAssignableFrom(blockType);
    }

    /** 纯布尔核心：两个条件缺一不可（单测钉死这一格代数）。 */
    public static boolean shouldDefer(boolean inSubLevel, boolean lightSensitive) {
        return inSubLevel && lightSensitive;
    }

    /** 客户端 {@code BlockItem#place} 该不该放弃预测。 */
    public static boolean shouldDeferClientPlacement(Level level, BlockPos clickedPos, ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem blockItem)) {
            return false;
        }
        return shouldDefer(isInsideSubLevel(level, clickedPos), isLightSensitive(blockItem.getBlock()));
    }

    /**
     * 该位置是否落在任一 Sable 子层级（载具 plot）里。
     *
     * <p>对 Sable 的引用放在惰性内部类里：Sable 缺席时类初始化阶段不会去解析
     * {@code dev.ryanhcode.sable.Sable}，不会 {@code NoClassDefFoundError}
     * （与 {@link SablePlacementBanRules} 同一范式）。{@code BlockPos} 走 {@code Vec3i} 重载，
     * 内部按 {@code x >> 4, z >> 4} 查 {@code LevelPlot}。</p>
     */
    public static boolean isInsideSubLevel(@Nullable Level level, @Nullable BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        if (ModList.get() == null || !ModList.get().isLoaded("sable")) {
            return false;
        }
        return SubLevelAccess.contains(level, pos);
    }

    /** Only resolved once the sable gate has passed, so the type never loads without Sable. */
    private static final class SubLevelAccess {
        private static boolean contains(Level level, BlockPos pos) {
            return dev.ryanhcode.sable.Sable.HELPER.getContaining(level, pos) != null;
        }
    }

    private SableCropPlacementRules() {
    }
}
