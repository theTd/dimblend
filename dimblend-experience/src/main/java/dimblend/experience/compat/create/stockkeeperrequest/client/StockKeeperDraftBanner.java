package dimblend.experience.compat.create.stockkeeperrequest.client;

import com.simibubi.create.foundation.gui.AllGuiTextures;
import net.createmod.catnip.gui.UIRenderHelper;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * 「已加载缓存」横幅：整段照抄 Create 自带「请求已发送」横幅的三段式皮肤与内缩，
 * 只换文字与锚点，玩家看起来就是同一条横幅换了内容。
 *
 * <p>三段皮肤是 8x16 + 1x16 + 8x16：左右两帽固定 8px 宽，中间靠 {@code drawStretched}
 * 横向拉伸，所以横幅宽度跟着文字长度走而圆角不变形。绘制顺序与坐标完全对应
 * {@code StockKeeperRequestScreen#renderBg} 里 {@code justSent} 分支的五行。
 */
public final class StockKeeperDraftBanner {

    /** 「已加载缓存」横幅文案的 lang 键。 */
    public static final String LANG_KEY = "gui.dimblend_experience.stock_keeper.draft_loaded";

    /** 「长按编辑」横幅文案的 lang 键。 */
    public static final String HOLD_TO_EDIT_LANG_KEY = "gui.dimblend_experience.stock_keeper.hold_to_edit";

    /** 横幅文字色：与 Create 自带横幅同一个木色（{@code 0x8C5D4B}）。 */
    public static final int TEXT_COLOR = 0xFF8C5D4B;

    /** 横幅条带高度（皮肤高 16）。 */
    public static final int HEIGHT = 16;

    /** 文字相对条带左侧的内缩（Create 用 5）。 */
    private static final int TEXT_INSET_X = 5;

    /** 文字相对条带顶部的内缩（Create 用 4）。 */
    private static final int TEXT_INSET_Y = 4;

    private StockKeeperDraftBanner() {
    }

    /**
     * 画一条横幅。
     *
     * @param left 文字起点左侧（对应 Create 的 {@code msgX}），左帽会画到 {@code left - 8}
     * @param top  横幅条带顶部（对应 Create 的 {@code msgY - 4}）
     */
    public static void render(GuiGraphics graphics, Font font, Component message, int left, int top) {
        int textWidth = font.width(message);
        AllGuiTextures.STOCK_KEEPER_REQUEST_BANNER_L.render(graphics, left - 8, top);
        UIRenderHelper.drawStretched(graphics, left, top, textWidth + 14, HEIGHT, 0,
                AllGuiTextures.STOCK_KEEPER_REQUEST_BANNER_M);
        AllGuiTextures.STOCK_KEEPER_REQUEST_BANNER_R.render(graphics, left + textWidth + 10, top);
        graphics.drawString(font, message, left + TEXT_INSET_X, top + TEXT_INSET_Y, TEXT_COLOR, false);
    }

    /** 横幅整体宽度（左帽 8 + 中段 + 右帽 8，与三段实际覆盖范围一致）。 */
    public static int widthFor(Font font, Component message) {
        return font.width(message) + 10;
    }
}
