package dimblend.blocks.power.client.isotope;

import dimblend.blocks.power.isotope.IsotopeGeneratorBlockItem;
import dimblend.blocks.power.isotope.IsotopeGeneratorLayout;
import net.createmod.catnip.outliner.Outliner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 手持同位素发电机物品时的放置预览：每 tick 按准星命中的方块/面算出候选核心位
 * （{@link IsotopeGeneratorLayout#candidateCore}），当 3×3×3 空间不足时用 catnip {@link Outliner}
 * 持续画红色线框（key 固定，每 tick 刷新即常亮；视线移开或空间足够时移除）。
 *
 * <p>与 {@link IsotopeGeneratorClientFeedback} 共用同一渲染口径（红框 + 1/16 线宽）。</p>
 */
public final class IsotopeGeneratorPreviewClient {
    /** Outliner 槽位键：放置预览框。 */
    public static final String KEY_PREVIEW = "dimblend_blocks:isotope_generator_preview";

    private IsotopeGeneratorPreviewClient() {
    }

    /** 由 {@code PowerClient} 在 {@code ClientTickEvent.Post} 调用。 */
    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null) {
            clear();
            return;
        }
        ItemStack held = heldGeneratorStack(player);
        if (held.isEmpty() || !(minecraft.hitResult instanceof BlockHitResult hit)) {
            clear();
            return;
        }
        BlockPos clickedPos = hit.getBlockPos();
        BlockPos corePos = IsotopeGeneratorLayout.candidateCore(clickedPos, hit.getDirection());
        boolean clear = IsotopeGeneratorLayout.isPlacementClear(corePos, level.getMinBuildHeight(),
                level.getMaxBuildHeight(), candidate -> {
                    BlockState state = level.getBlockState(candidate);
                    return state.canBeReplaced();
                });
        if (clear) {
            clear();
            return;
        }
        Outliner.getInstance()
                .showAABB(KEY_PREVIEW, IsotopeGeneratorLayout.cubeAabb(corePos))
                .colored(IsotopeGeneratorClientFeedback.COLOR_ERROR)
                .lineWidth(IsotopeGeneratorClientFeedback.LINE_WIDTH);
    }

    private static ItemStack heldGeneratorStack(LocalPlayer player) {
        ItemStack mainHand = player.getMainHandItem();
        if (mainHand.getItem() instanceof IsotopeGeneratorBlockItem) {
            return mainHand;
        }
        ItemStack offHand = player.getOffhandItem();
        if (offHand.getItem() instanceof IsotopeGeneratorBlockItem) {
            return offHand;
        }
        return ItemStack.EMPTY;
    }

    private static void clear() {
        Outliner.getInstance().remove(KEY_PREVIEW);
    }
}