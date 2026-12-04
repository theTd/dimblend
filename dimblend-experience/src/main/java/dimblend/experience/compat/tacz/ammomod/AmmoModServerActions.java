package dimblend.experience.compat.tacz.ammomod;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import dimblend.experience.compat.gunsmith.GunsmithAccess;
import dimblend.experience.compat.gunsmith.GunsmithRuntime;

/**
 * 弹种槽的<b>服务端权威动作</b>：装配、卸载、以及每开一枪的耐久推进。
 *
 * <p>服务端一律重新解析目标枪与来源格，客户端只能提交下标，不能指定物品 id。</p>
 */
public final class AmmoModServerActions {

    /** Install one ammo mod and return the previous stack to the inventory. */
    public static boolean install(ServerPlayer player, int attachmentSlotIndex, int gunSlotIndex) {
        if (player == null || player.isSpectator()) {
            return false;
        }
        if (dimblend.experience.compat.tacz.UnderwaterGunHands.isUnderwaterWithGun(player)) {
            return false;
        }
        Inventory inventory = player.getInventory();
        int containerSize = inventory.getContainerSize();
        if (attachmentSlotIndex < 0 || attachmentSlotIndex >= containerSize) {
            return false;
        }
        if (!AmmoModRules.isSelectedGunSlot(gunSlotIndex, inventory.selected)) {
            return false;
        }
        if (attachmentSlotIndex == gunSlotIndex) {
            return false;
        }
        ItemStack gun = inventory.getItem(gunSlotIndex);
        if (!GunsmithAccess.isGun(gun) || isAttachmentLocked(gun)) {
            return false;
        }
        ItemStack incoming = inventory.getItem(attachmentSlotIndex);
        String ammoModId = AmmoModStorage.attachmentIdString(incoming);
        if (!GunsmithAccess.isAttachmentItem(incoming)
                || !AmmoModRules.canInstallIntoAmmoSlot(ammoModId, AmmoModAccess.gunAllowsAmmoMod(gun, ammoModId))) {
            return false;
        }

        HolderLookup.Provider lookup = player.level().registryAccess();
        ItemStack previous = AmmoModStorage.effective(gun, lookup);
        int replacementSlot = -1;
        if (!previous.isEmpty()) {
            int emptySlot = incoming.getCount() > 1 ? firstEmptyMainSlot(inventory) : -1;
            replacementSlot = AmmoModRules.replacementSlot(attachmentSlotIndex, incoming.getCount(), emptySlot);
            if (replacementSlot < 0) {
                sendNoSpace(player);
                return false;
            }
        }

        AmmoModStorage.writeIndependent(gun, incoming.copyWithCount(1), lookup);
        if (incoming.getCount() == 1) {
            inventory.setItem(attachmentSlotIndex, previous.copy());
        } else {
            incoming.shrink(1);
            if (replacementSlot >= 0) {
                inventory.setItem(replacementSlot, previous.copy());
            }
        }

        inventory.setChanged();
        AmmoModAccess.postChange(player, gun);
        player.inventoryMenu.broadcastChanges();
        AmmoModAccess.sendRefitRefresh(player);
        return true;
    }

    /** 把主手枪上的有效弹种取回背包；背包塞不下时拒绝并提示（不在枪上销毁）。 */
    public static boolean unload(ServerPlayer player, int gunSlotIndex) {
        if (player == null || player.isSpectator()) {
            return false;
        }
        if (dimblend.experience.compat.tacz.UnderwaterGunHands.isUnderwaterWithGun(player)) {
            return false;
        }
        Inventory inventory = player.getInventory();
        if (!AmmoModRules.isSelectedGunSlot(gunSlotIndex, inventory.selected)) {
            return false;
        }
        ItemStack gun = inventory.getItem(gunSlotIndex);
        if (!GunsmithAccess.isGun(gun) || isAttachmentLocked(gun)) {
            return false;
        }
        HolderLookup.Provider lookup = player.level().registryAccess();
        ItemStack current = AmmoModStorage.effective(gun, lookup);
        if (current.isEmpty()) {
            return false;
        }
        int emptySlot = firstEmptyMainSlot(inventory);
        if (emptySlot < 0) {
            sendNoSpace(player);
            return false;
        }
        inventory.setItem(emptySlot, current.copy());
        AmmoModStorage.clearEffective(gun);
        inventory.setChanged();
        AmmoModAccess.postChange(player, gun);
        player.inventoryMenu.broadcastChanges();
        AmmoModAccess.sendRefitRefresh(player);
        return true;
    }

    /**
     * 每开一枪让有效弹种 +1 耐久；到 750 当场从枪上消失（不回背包、不掉子弹、播原版破裂音）。
     *
     * <p>只有服务端执行；旧键里的弹种也按同一口径推进（写回原键，不做键位迁移）。</p>
     */
    public static void wearOnShot(ItemStack gun, LivingEntity shooter) {
        if (gun == null || gun.isEmpty() || shooter == null || shooter.level().isClientSide()) {
            return;
        }
        String key = AmmoModStorage.effectiveKey(gun);
        if (key == null) {
            return;
        }
        HolderLookup.Provider lookup = shooter.level().registryAccess();
        ItemStack current = AmmoModStorage.readKey(gun, key, lookup);
        if (current.isEmpty()) {
            return;
        }
        int nextDamage = AmmoModRules.nextDurability(current.getDamageValue());
        if (AmmoModRules.shouldBreak(nextDamage)) {
            AmmoModStorage.clearEffective(gun);
            AmmoModAccess.postChange(shooter, gun);
            if (shooter instanceof Player player) {
                player.inventoryMenu.broadcastChanges();
            }
            GunsmithRuntime.playBreakSound(shooter);
            return;
        }
        GunsmithRuntime.writeAttachmentDamage(gun, key, nextDamage);
    }

    private static int firstEmptyMainSlot(Inventory inventory) {
        return AmmoModRules.firstEmptyMainSlot(slot -> inventory.getItem(slot).isEmpty());
    }

    private static void sendNoSpace(ServerPlayer player) {
        player.sendSystemMessage(Component.translatable("gui.tacz.gun_refit.unload.no_space"));
    }

    /** 枪是否被扳手锁定（锁定后禁止装卸，语义同 TaCZ 的 {@code AttachmentLock}）。 */
    public static boolean isAttachmentLocked(ItemStack gun) {
        if (gun == null || gun.isEmpty()) {
            return false;
        }
        CompoundTag tag = gun.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains("AttachmentLock", CompoundTag.TAG_BYTE) && tag.getBoolean("AttachmentLock");
    }

    private AmmoModServerActions() {
    }
}
