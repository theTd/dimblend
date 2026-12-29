package dimblend.blocks.power.client.isotope;

import org.jetbrains.annotations.Nullable;

import dimblend.blocks.power.isotope.IsotopeGeneratorBlockItem;
import dimblend.blocks.power.isotope.IsotopeGeneratorLayout;
import net.createmod.catnip.outliner.Outliner;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/**
 * 同位素发电机在客户端的放置失败反馈：红色 3×3×3 线框 + 红色 actionbar 提示。
 *
 * <p>由 {@link IsotopeGeneratorBlockItem#useOn} 仅在 {@code level.isClientSide} 分支触达，
 * dedicated server 永不加载本类。线框通过 catnip {@link Outliner}（随 Create/Ponder 提供，
 * 由 {@code PonderClient} 每 tick 驱动）绘制，TTL 默认 1 tick + 8 tick 淡出。</p>
 */
public final class IsotopeGeneratorClientFeedback {
    /** Outliner 槽位键（固定字符串：同一时刻只显示一个失败框，重复调用会刷新该槽位）。 */
    public static final String KEY_NO_SPACE = "dimblend_blocks:isotope_generator_no_space";
    /** 失败/预览统一使用的红色（ARGB，同 Create LargeWaterWheelBlockItem）。 */
    public static final int COLOR_ERROR = 0xFF_FF5D6C;
    /** 线宽（1/16 方块 = Create 默认线宽）。 */
    public static final float LINE_WIDTH = 1.0F / 16.0F;

    private IsotopeGeneratorClientFeedback() {
    }

    /** 画红框并按需弹红色 actionbar 提示（同 Create LargeWaterWheelBlockItem，仅放置受阻时闪一次）。 */
    public static void showNoSpace(BlockPos corePos, @Nullable Player player) {
        if (dimblend.blocks.power.PowerCompat.createLoaded()) {
            Outliner.getInstance()
                    .showAABB(net.createmod.catnip.data.Pair.of(KEY_NO_SPACE, corePos),
                            IsotopeGeneratorLayout.cubeAabb(corePos))
                    .colored(COLOR_ERROR)
                    .lineWidth(LINE_WIDTH);
        }
        if (player != null) {
            player.displayClientMessage(
                    Component.translatable(IsotopeGeneratorBlockItem.MESSAGE_NO_SPACE).withStyle(ChatFormatting.RED),
                    true);
        }
    }
}