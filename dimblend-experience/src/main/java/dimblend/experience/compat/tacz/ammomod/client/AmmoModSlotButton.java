package dimblend.experience.compat.tacz.ammomod.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import javax.annotation.Nonnull;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * 最左端那个「弹种」槽位按钮：外观、图标、悬停名称与原版 {@code GunAttachmentSlot} 完全同构，
 * 但读取的是独立键（并回退旧 {@code EXTENDED_MAG} 里的 5 ID），不经过 TaCZ 的槽位枚举。
 */
public class AmmoModSlotButton extends Button {

    private final Inventory inventory;
    private final int gunItemIndex;
    private boolean selected;
    private boolean allowed = true;
    private ItemStack attachmentItem = ItemStack.EMPTY;

    public AmmoModSlotButton(int x, int y, int gunItemIndex, Inventory inventory, OnPress onPress) {
        super(x, y, 18, 18, Component.empty(), onPress, Button.DEFAULT_NARRATION);
        this.inventory = inventory;
        this.gunItemIndex = gunItemIndex;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    /** 该枪的 tag 是否放行 5 个弹种之一；不放行时画一层灰罩。 */
    public void setAllowed(boolean allowed, boolean hasInstalledAmmoMod) {
        this.allowed = allowed;
        this.active = AmmoModRules.isAmmoSlotInteractive(allowed, hasInstalledAmmoMod);
    }

    @Override
    public void renderWidget(@Nonnull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        if (this.isHoveredOrFocused()) {
            int yOffset = this.getY() + 20;
            if (this.selected && !this.attachmentItem.isEmpty()) {
                yOffset = this.getY() + 30;
            }
            graphics.drawCenteredString(font, AmmoModClientSupport.slotName(),
                    this.getX() + this.getWidth() / 2, yOffset, 0xFFFFFF);
        }

        ItemStack gunItem = this.inventory.getItem(this.gunItemIndex);
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        int x = this.getX();
        int y = this.getY();
        if (!this.isHoveredOrFocused() && !this.selected) {
            graphics.blit(AmmoModClientSupport.SLOT_TEXTURE, x + 1, y + 1, 1.0F, 1.0F,
                    this.width - 2, this.height - 2, 18, 18);
        } else {
            graphics.blit(AmmoModClientSupport.SLOT_TEXTURE, x, y, 0.0F, 0.0F,
                    this.width, this.height, 18, 18);
        }

        this.attachmentItem = AmmoModClientSupport.effectiveAmmoMod(gunItem);
        if (!this.attachmentItem.isEmpty()) {
            graphics.renderItem(this.attachmentItem, x + 1, y + 1);
        } else {
            graphics.blit(AmmoModClientSupport.ICONS_TEXTURE, x + 2, y + 2, this.width - 4, this.height - 4,
                    AmmoModClientSupport.EXTENDED_MAG_ICON_U, 0.0F,
                    AmmoModClientSupport.ICON_UV_SIZE, AmmoModClientSupport.ICON_UV_SIZE,
                    AmmoModClientSupport.ICONS_TEXTURE_WIDTH, AmmoModClientSupport.ICON_UV_SIZE);
        }

        if (!this.allowed) {
            graphics.fill(x, y, x + this.width, y + this.height, 0x66000000);
        }

        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();

        if (this.isHoveredOrFocused() && !this.attachmentItem.isEmpty()) {
            graphics.renderTooltip(font, this.attachmentItem, mouseX, mouseY);
        }
    }
}
