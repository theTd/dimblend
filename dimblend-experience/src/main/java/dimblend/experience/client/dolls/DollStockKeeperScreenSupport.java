package dimblend.experience.client.dolls;

import com.simibubi.create.content.logistics.stockTicker.StockTickerBlockEntity;
import dimblend.experience.compat.dolls.DollKeeperSeatBlockEntity;
import dimblend.experience.compat.dolls.DollStockKeeperInteraction;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/** Client-only helpers stay outside the mixin declaration package. */
public final class DollStockKeeperScreenSupport {
    public static boolean hasKeeper(StockTickerBlockEntity ticker) {
        return !ticker.isRemoved() && ticker.getLevel() != null
                && DollStockKeeperInteraction.keeperFor(ticker.getLevel(), ticker.getBlockPos()) != null;
    }

    /** Upstream proxy keeper preview: the installed doll item drawn at 2x in the keeper corner. */
    public static void renderKeeper(GuiGraphics graphics, StockTickerBlockEntity ticker, int left, int bottom) {
        if (ticker.isRemoved() || ticker.getLevel() == null) {
            return;
        }
        DollKeeperSeatBlockEntity keeper = DollStockKeeperInteraction.keeperFor(ticker.getLevel(), ticker.getBlockPos());
        if (keeper == null) {
            return;
        }
        renderCornerIcon(graphics, keeper.doll(), left, bottom);
    }

    /**
     * Real {@code kaleidoscope_doll:doll} entity preview: use its own pick result (the doll entity item
     * carrying the same block state / custom doll id), falling back to drawing nothing when empty.
     */
    public static void renderDollKeeper(GuiGraphics graphics, Entity doll, int left, int bottom) {
        if (doll == null) {
            return;
        }
        renderCornerIcon(graphics, doll.getPickResult(), left, bottom);
    }

    /** Shared 2x corner anchor used by both keeper models so the icon sits right below the banner. */
    private static void renderCornerIcon(GuiGraphics graphics, ItemStack stack, int left, int bottom) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(left - 51, bottom - 63, 50);
        graphics.pose().scale(2, 2, 1);
        graphics.renderItem(stack, 0, 0);
        graphics.pose().popPose();
    }

    private DollStockKeeperScreenSupport() {}
}
