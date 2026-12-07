package dimblend.experience.exploration;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * 批次 1207 条目 5：G3 冰放置禁令已解除，本类保留为历史入口以兼容旧测试/引用。
 *
 * <p>2026-12-07 之前这里按旋转维度 + 生存模式 + Create 机械手拦冰/浮冰/蓝冰；
 * 现口径是三种冰全部可放置（机械手也可），只保留 {@link #isBannedIce} 给测试做
 * “三种原版冰”分类，{@link #shouldBlock} 恒 false。配置键
 * {@code icePlacementBan} 也保留但不再读取，避免旧配置报错。</p>
 */
public final class IcePlacementRules {

    public static boolean isBannedIce(Block block) {
        return block == Blocks.ICE || block == Blocks.PACKED_ICE || block == Blocks.BLUE_ICE;
    }

    /** 禁令已停用：任何模式、任何放置者（含 Deployer）都放行。 */
    public static boolean shouldBlock(BlockItem item, BlockPlaceContext context) {
        return false;
    }

    private IcePlacementRules() {
    }
}
