package dimblend.experience.compat.starlight.alloyfurnace.client;

import cn.leolezury.eternalstarlight.common.client.gui.screen.AlloyFurnaceScreen;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * 合金炉界面右上角的「自动模式」按钮（25×22，未开启自动时可见）。
 * 点击发送菜单按钮 id 0；开启后由 Screen mixin 隐藏并禁用（单向）。
 */
public final class AlloyFurnaceAutoButton extends AbstractWidget {

    private final AlloyFurnaceScreen screen;

    public AlloyFurnaceAutoButton(AlloyFurnaceScreen screen) {
        super(
                screen.getGuiLeft() + AlloyFurnaceAutoRules.AUTO_BUTTON_OFFSET_X,
                screen.getGuiTop() + AlloyFurnaceAutoRules.AUTO_BUTTON_OFFSET_Y,
                AlloyFurnaceAutoRules.AUTO_BUTTON_WIDTH,
                AlloyFurnaceAutoRules.AUTO_BUTTON_HEIGHT,
                Component.translatable(AlloyFurnaceAutoRules.GUI_BUTTON_LINE1_KEY));
        this.screen = screen;
        this.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                Component.translatable(AlloyFurnaceAutoRules.GUI_BUTTON_TOOLTIP_KEY)));
    }

    private static final int BORDER_COLOR = 0xFF000000;
    private static final int BODY_COLOR = 0xFFC6C6C6;
    private static final int BODY_COLOR_HOVERED = 0xFFD6D6D6;
    private static final int HIGHLIGHT_COLOR = 0xFFFFFFFF;
    private static final int SHADOW_COLOR = 0xFF555555;
    private static final int TEXT_COLOR = 0xFF3F3F3F;

    @Override
    protected void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        int x = this.getX();
        int y = this.getY();
        int w = this.width;
        int h = this.height;
        boolean hovered = this.isHoveredOrFocused();
        guiGraphics.fill(x, y, x + w, y + h, BORDER_COLOR);
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, hovered ? BODY_COLOR_HOVERED : BODY_COLOR);
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + 2, HIGHLIGHT_COLOR);
        guiGraphics.fill(x + 1, y + 1, x + 2, y + h - 1, HIGHLIGHT_COLOR);
        guiGraphics.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, SHADOW_COLOR);
        guiGraphics.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, SHADOW_COLOR);
        Font font = Minecraft.getInstance().font;
        Component line1 = Component.translatable(AlloyFurnaceAutoRules.GUI_BUTTON_LINE1_KEY);
        Component line2 = Component.translatable(AlloyFurnaceAutoRules.GUI_BUTTON_LINE2_KEY);
        int centerX = x + w / 2;
        if (line2.getString().isEmpty()) {
            drawCentered(guiGraphics, font, line1, centerX, y + (h - 8) / 2);
        } else {
            drawCentered(guiGraphics, font, line1, centerX, y + 2);
            drawCentered(guiGraphics, font, line2, centerX, y + 12);
        }
    }

    private static void drawCentered(GuiGraphics guiGraphics, Font font, Component text, int centerX, int y) {
        int textWidth = font.width(text);
        int maxWidth = AlloyFurnaceAutoRules.AUTO_BUTTON_WIDTH - 3;
        if (textWidth <= maxWidth) {
            guiGraphics.drawString(font, text, centerX - textWidth / 2, y, TEXT_COLOR, false);
            return;
        }
        float scale = (float) maxWidth / (float) textWidth;
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(centerX, y, 0.0F);
        guiGraphics.pose().scale(scale, scale, 1.0F);
        guiGraphics.drawString(font, text, -Math.round(textWidth / 2.0F), 0, TEXT_COLOR, false);
        guiGraphics.pose().popPose();
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gameMode == null) {
            return;
        }
        this.playDownSound(minecraft.getSoundManager());
        minecraft.gameMode.handleInventoryButtonClick(
                this.screen.getMenu().containerId, AlloyFurnaceAutoRules.BUTTON_ID_AUTO_MODE);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narrationElementOutput) {
        this.defaultButtonNarrationText(narrationElementOutput);
    }
}