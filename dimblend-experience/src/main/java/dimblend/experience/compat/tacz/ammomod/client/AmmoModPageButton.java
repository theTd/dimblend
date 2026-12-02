package dimblend.experience.compat.tacz.ammomod.client;

import com.mojang.blaze3d.systems.RenderSystem;
import javax.annotation.Nonnull;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** 「弹种」候选列表的翻页按钮（18×8，贴图与原版 {@code RefitTurnPageButton} 一致）。 */
public class AmmoModPageButton extends Button {

    private static final int PAGE_U_SIZE = 180;
    private static final int PAGE_V_SIZE = 80;
    private static final int PAGE_TEXTURE_WIDTH = 180;
    private static final int PAGE_TEXTURE_HEIGHT = 160;

    private final boolean upPage;

    public AmmoModPageButton(int x, int y, boolean upPage, OnPress onPress) {
        super(x, y, 18, 8, Component.empty(), onPress, Button.DEFAULT_NARRATION);
        this.upPage = upPage;
    }

    @Override
    public void renderWidget(@Nonnull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        int x = this.getX();
        int y = this.getY();
        float v = this.upPage ? 0.0F : PAGE_V_SIZE;
        if (this.isHoveredOrFocused()) {
            graphics.blit(AmmoModClientSupport.TURN_PAGE_TEXTURE, x, y,
                    this.width, this.height, 0.0F, v,
                    PAGE_U_SIZE, PAGE_V_SIZE, PAGE_TEXTURE_WIDTH, PAGE_TEXTURE_HEIGHT);
        } else {
            graphics.blit(AmmoModClientSupport.TURN_PAGE_TEXTURE, x + 1, y + 1,
                    this.width - 2, this.height - 2, 10.0F, v + 10.0F,
                    160, 60, PAGE_TEXTURE_WIDTH, PAGE_TEXTURE_HEIGHT);
        }
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();

        if (this.isHoveredOrFocused()) {
            Font font = Minecraft.getInstance().font;
            String key = this.upPage ? "tooltip.tacz.page.previous" : "tooltip.tacz.page.next";
            graphics.renderTooltip(font, Component.translatable(key), mouseX, mouseY);
        }
    }
}
