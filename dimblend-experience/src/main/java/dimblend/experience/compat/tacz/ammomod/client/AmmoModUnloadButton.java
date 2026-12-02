package dimblend.experience.compat.tacz.ammomod.client;

import com.mojang.blaze3d.systems.RenderSystem;
import javax.annotation.Nonnull;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** 「弹种」槽的卸载小按钮（8×8，两态贴图与原版 {@code RefitUnloadButton} 一致）。 */
public class AmmoModUnloadButton extends Button {

    private static final int UNLOAD_U_SIZE = 80;
    private static final int UNLOAD_TEXTURE_WIDTH = 160;
    private static final int UNLOAD_TEXTURE_HEIGHT = 80;

    public AmmoModUnloadButton(int x, int y, OnPress onPress) {
        super(x, y, 8, 8, Component.empty(), onPress, Button.DEFAULT_NARRATION);
    }

    @Override
    public void renderWidget(@Nonnull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        float u = this.isHoveredOrFocused() ? 0.0F : UNLOAD_U_SIZE;
        graphics.blit(AmmoModClientSupport.UNLOAD_TEXTURE, this.getX(), this.getY(),
                this.width, this.height, u, 0.0F,
                UNLOAD_U_SIZE, UNLOAD_U_SIZE, UNLOAD_TEXTURE_WIDTH, UNLOAD_TEXTURE_HEIGHT);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();

        if (this.isHoveredOrFocused()) {
            Font font = Minecraft.getInstance().font;
            graphics.renderTooltip(font, Component.translatable("tooltip.tacz.refit.unload"), mouseX, mouseY);
        }
    }
}
