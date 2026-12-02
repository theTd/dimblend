package dimblend.experience.mixin.compat.tacz;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.ammomod.AmmoModAccess;
import dimblend.experience.compat.tacz.ammomod.AmmoModRefitPayload;
import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;
import dimblend.experience.compat.tacz.ammomod.AmmoModUnloadPayload;
import dimblend.experience.compat.tacz.ammomod.client.AmmoModClientSupport;
import dimblend.experience.compat.tacz.ammomod.client.AmmoModInventorySlot;
import dimblend.experience.compat.tacz.ammomod.client.AmmoModPageButton;
import dimblend.experience.compat.tacz.ammomod.client.AmmoModSlotButton;
import dimblend.experience.compat.tacz.ammomod.client.AmmoModUnloadButton;

/** Adds the ammo-mod slot and its inventory controls to the refit screen. */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gui.GunRefitScreen", remap = false)
public abstract class AmmoModGunRefitScreenMixin extends Screen {

    @Unique
    private static final int DIMBLEND_AMMO_MOD_PER_PAGE = 8;
    @Unique
    private static final int DIMBLEND_LIST_START_Y = 50;

    @Unique
    private boolean dimblend$ammoModSelected;

    @Unique
    private int dimblend$ammoModPage;

    protected AmmoModGunRefitScreenMixin(Component title) {
        super(title);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || !this.dimblend$ammoModSelected
                || this.children().stream().noneMatch(child ->
                        AmmoModClientSupport.isOrdinaryAttachmentSlotAt(child, mouseX, mouseY))) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        GuiEventListener oldAmmoSlot = this.children().stream()
                .filter(AmmoModSlotButton.class::isInstance).findFirst().orElse(null);
        this.dimblend$ammoModSelected = false;
        super.mouseClicked(mouseX, mouseY, button);
        if (oldAmmoSlot != null && this.children().contains(oldAmmoSlot)) {
            // A disabled ordinary slot may leave the view at NONE without rebuilding.
            this.init();
        }
        return true;
    }

    @Inject(method = "init()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$addAmmoModSlot(CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ItemStack gun = player.getMainHandItem();
        if (gun.isEmpty()) {
            return;
        }
        // 一旦玩家切到任一真实槽位视角，弹种面板收起（两者互斥）。
        if (!AmmoModClientSupport.isNoneView()) {
            this.dimblend$ammoModSelected = false;
        }

        Inventory inventory = player.getInventory();
        int slotX = this.width - AmmoModRules.SLOT_X_FROM_RIGHT;
        int slotY = AmmoModRules.SLOT_Y;
        boolean supported = AmmoModClientSupport.supportsAmmoSlot(gun);
        ItemStack installed = AmmoModClientSupport.effectiveAmmoMod(gun);

        AmmoModSlotButton slot = new AmmoModSlotButton(slotX, slotY, inventory.selected, inventory, button -> {
            if (!this.dimblend$ammoModSelected) {
                if (!AmmoModClientSupport.isNoneView() && !AmmoModClientSupport.selectNoneView()) {
                    return;
                }
                this.dimblend$ammoModSelected = true;
                this.dimblend$ammoModPage = 0;
            } else {
                this.dimblend$ammoModSelected = false;
            }
            this.init();
        });
        slot.setAllowed(supported, !installed.isEmpty());
        if (!slot.active) {
            this.dimblend$ammoModSelected = false;
        }
        slot.setSelected(this.dimblend$ammoModSelected);
        this.addRenderableWidget(slot);

        if (!this.dimblend$ammoModSelected) {
            return;
        }

        if (!installed.isEmpty()) {
            this.addRenderableWidget(new AmmoModUnloadButton(slotX + 5, slotY + 20, button ->
                    PacketDistributor.sendToServer(new AmmoModUnloadPayload(inventory.selected))));
        }

        if (supported) {
            this.dimblend$addAmmoModCandidates(gun, inventory);
        }
    }

    @Unique
    private void dimblend$addAmmoModCandidates(ItemStack gun, Inventory inventory) {
        List<Integer> matches = new ArrayList<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            String id = dimblend$ammoModId(inventory.getItem(i));
            if (AmmoModRules.canInstallIntoAmmoSlot(id, AmmoModAccess.gunAllowsAmmoMod(gun, id))) {
                matches.add(i);
            }
        }
        if (matches.isEmpty()) {
            return;
        }

        int totalPage = (matches.size() - 1) / DIMBLEND_AMMO_MOD_PER_PAGE;
        if (this.dimblend$ammoModPage > totalPage) {
            this.dimblend$ammoModPage = totalPage;
        }
        int startX = this.width - 30;
        int pageStart = this.dimblend$ammoModPage * DIMBLEND_AMMO_MOD_PER_PAGE;
        int y = DIMBLEND_LIST_START_Y;
        for (int k = pageStart; k < matches.size() && k < pageStart + DIMBLEND_AMMO_MOD_PER_PAGE; k++) {
            int slotIndex = matches.get(k);
            this.addRenderableWidget(new AmmoModInventorySlot(startX, y, slotIndex, inventory, button ->
                    PacketDistributor.sendToServer(
                            new AmmoModRefitPayload(slotIndex, inventory.selected))));
            y += 18;
        }

        if (this.dimblend$ammoModPage < totalPage) {
            this.addRenderableWidget(new AmmoModPageButton(startX, DIMBLEND_LIST_START_Y + 144 + 2, false, button -> {
                this.dimblend$ammoModPage++;
                this.init();
            }));
        }
        if (this.dimblend$ammoModPage > 0) {
            this.addRenderableWidget(new AmmoModPageButton(startX, DIMBLEND_LIST_START_Y - 10, true, button -> {
                this.dimblend$ammoModPage--;
                this.init();
            }));
        }
    }

    @Unique
    private static String dimblend$ammoModId(ItemStack stack) {
        return AmmoModStorage.attachmentIdString(stack);
    }
}
