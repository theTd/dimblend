package dimblend.experience.compat.tacz.ammomod;

import dimblend.experience.compat.gunsmith.GunsmithAccess;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * 弹种的<b>存储层</b>：只读写枪械 {@code CUSTOM_DATA} 里的 NBT，不依赖 TaCZ 的任何类型。
 *
 * <p>键位口径（与 TaCZ {@code Attachment<TYPE>} 完全同构，值是 {@code ItemStack#saveOptional}）：</p>
 * <ul>
 *   <li>新写入一律进独立键 {@link AmmoModRules#KEY_AMMO_MOD}；</li>
 *   <li>读取时独立键优先，缺失才回退旧存档里的 {@link AmmoModRules#KEY_LEGACY_EXTENDED_MAG}
 *       （且必须是 5 个弹种之一）；</li>
 *   <li>全程<b>只读回退</b>：不扫描背包、不在登录时批量改写存档，只在真正写入/销毁那一刻落库。</li>
 * </ul>
 */
public final class AmmoModStorage {

    /** 读枪上某键保存的配件 ItemStack；键不存在/解析失败返回 {@link ItemStack#EMPTY}。 */
    public static ItemStack readKey(ItemStack gun, String key, HolderLookup.Provider provider) {
        CompoundTag raw = rawKey(gun, key);
        if (raw == null || provider == null) {
            return ItemStack.EMPTY;
        }
        try {
            return ItemStack.parseOptional(provider, raw);
        } catch (RuntimeException ignored) {
            return ItemStack.EMPTY;
        }
    }

    /** 独立槽里的弹种。 */
    public static ItemStack independent(ItemStack gun, HolderLookup.Provider provider) {
        return readKey(gun, AmmoModRules.KEY_AMMO_MOD, provider);
    }

    /** 旧 {@code EXTENDED_MAG} 键里的弹种；若那里是真扩容弹匣则返回空。 */
    public static ItemStack legacy(ItemStack gun, HolderLookup.Provider provider) {
        ItemStack stack = readKey(gun, AmmoModRules.KEY_LEGACY_EXTENDED_MAG, provider);
        return AmmoModRules.isAmmoModId(attachmentIdString(stack)) ? stack : ItemStack.EMPTY;
    }

    /** 有效弹种（独立键优先，其次旧键）。 */
    public static ItemStack effective(ItemStack gun, HolderLookup.Provider provider) {
        ItemStack independent = independent(gun, provider);
        if (isAmmoMod(independent)) {
            return independent;
        }
        return legacy(gun, provider);
    }

    /** 有效弹种的 {@code AttachmentId} 字符串；没装弹种返回 {@code null}。 */
    public static String effectiveIdString(ItemStack gun) {
        AmmoModRules.Resolution resolution = resolve(gun);
        return resolution.present() ? resolution.id() : null;
    }

    /** 有效弹种解析（不解析 ItemStack，只读 NBT 里的 id，不需要 provider）。 */
    public static AmmoModRules.Resolution resolve(ItemStack gun) {
        return AmmoModRules.resolve(independentIdString(gun), legacyIdString(gun));
    }

    /** 独立键里的 {@code AttachmentId}；槽位为空返回 {@code null}。 */
    public static String independentIdString(ItemStack gun) {
        CompoundTag raw = rawKey(gun, AmmoModRules.KEY_AMMO_MOD);
        return raw == null ? null : savedAttachmentIdString(raw);
    }

    /** 旧 {@code EXTENDED_MAG} 键里的 {@code AttachmentId}；空缺返回 {@code null}。 */
    public static String legacyIdString(ItemStack gun) {
        CompoundTag raw = rawKey(gun, AmmoModRules.KEY_LEGACY_EXTENDED_MAG);
        return raw == null ? null : savedAttachmentIdString(raw);
    }

    /** 写入独立槽（会顺带清掉旧键里的弹种，避免同一件出现在两个槽）。 */
    public static void writeIndependent(ItemStack gun, ItemStack ammoMod, HolderLookup.Provider provider) {
        if (gun.isEmpty() || provider == null) {
            return;
        }
        Tag saved = ammoMod.saveOptional(provider);
        CustomData.update(DataComponents.CUSTOM_DATA, gun, tag -> {
            tag.put(AmmoModRules.KEY_AMMO_MOD, saved.copy());
            if (AmmoModRules.isAmmoModId(savedAttachmentIdString(tag.getCompound(AmmoModRules.KEY_LEGACY_EXTENDED_MAG)))) {
                tag.remove(AmmoModRules.KEY_LEGACY_EXTENDED_MAG);
            }
        });
    }

    /** The ordinary install path has validated the real magazine before reading the old slot. */
    public static void moveLegacyBeforeMagInstall(ItemStack gun, Object type) {
        if (!GunsmithAccess.isExtendedMag(type) || !isLegacyMagSlot(gun)) {
            return;
        }
        CustomData.update(DataComponents.CUSTOM_DATA, gun, AmmoModStorage::moveLegacyForMagInstall);
    }

    static void moveLegacyForMagInstall(CompoundTag tag) {
        CompoundTag legacy = tag.getCompound(AmmoModRules.KEY_LEGACY_EXTENDED_MAG);
        boolean independentEmpty = tag.getCompound(AmmoModRules.KEY_AMMO_MOD).isEmpty();
        if (AmmoModRules.shouldMoveLegacyOnMagInstall(independentEmpty, savedAttachmentIdString(legacy))) {
            tag.put(AmmoModRules.KEY_AMMO_MOD, legacy.copy());
            tag.remove(AmmoModRules.KEY_LEGACY_EXTENDED_MAG);
        }
    }

    public static boolean isLegacyMagSlot(ItemStack gun) {
        return AmmoModRules.shouldHideFromMagSlot(legacyIdString(gun));
    }

    /** Clear both ammo-mod keys so a shadowed legacy stack cannot become active again. */
    public static void clearEffective(ItemStack gun) {
        if (hasAmmoMod(gun)) {
            CustomData.update(DataComponents.CUSTOM_DATA, gun, AmmoModStorage::clearEffectiveTags);
        }
    }

    static void clearEffectiveTags(CompoundTag tag) {
        if (AmmoModRules.isAmmoModId(savedAttachmentIdString(tag.getCompound(AmmoModRules.KEY_AMMO_MOD)))) {
            tag.remove(AmmoModRules.KEY_AMMO_MOD);
        }
        if (AmmoModRules.isAmmoModId(savedAttachmentIdString(tag.getCompound(AmmoModRules.KEY_LEGACY_EXTENDED_MAG)))) {
            tag.remove(AmmoModRules.KEY_LEGACY_EXTENDED_MAG);
        }
    }

    /** 有效弹种所在的 NBT 键；没装弹种返回 {@code null}。 */
    public static String effectiveKey(ItemStack gun) {
        AmmoModRules.Resolution resolution = resolve(gun);
        return switch (resolution.source()) {
            case INDEPENDENT -> AmmoModRules.KEY_AMMO_MOD;
            case LEGACY_EXTENDED_MAG -> AmmoModRules.KEY_LEGACY_EXTENDED_MAG;
            default -> null;
        };
    }

    /** 配件 ItemStack 的 {@code AttachmentId}（读 {@code CUSTOM_DATA} 的原始标签，不依赖 TaCZ）。 */
    public static String attachmentIdString(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(AmmoModRules.TAG_ATTACHMENT_ID, Tag.TAG_STRING)
                ? tag.getString(AmmoModRules.TAG_ATTACHMENT_ID)
                : null;
    }

    /** 配件 ItemStack 的 {@code AttachmentId}。 */
    public static ResourceLocation attachmentId(ItemStack stack) {
        String id = attachmentIdString(stack);
        return id == null ? null : ResourceLocation.tryParse(id);
    }

    /** 是否是 5 个弹种之一（按 ItemStack 判定）。 */
    public static boolean isAmmoMod(ItemStack stack) {
        return AmmoModRules.isAmmoModId(attachmentIdString(stack));
    }

    /**
     * 从 {@code ItemStack#saveOptional} 的结果里取 {@code AttachmentId}。
     *
     * <p>路径：{@code components -> minecraft:custom_data -> AttachmentId}；
     * 这是 1.21.1 组件化存档的稳定形状（TaCZ 的 {@code getAttachmentTag} 也走这条路径）。</p>
     */
    public static String savedAttachmentIdString(CompoundTag stackTag) {
        if (stackTag == null || stackTag.isEmpty()) {
            return null;
        }
        CompoundTag components = stackTag.getCompound("components");
        CompoundTag custom = components.getCompound("minecraft:custom_data");
        if (custom.contains(AmmoModRules.TAG_ATTACHMENT_ID, Tag.TAG_STRING)) {
            return custom.getString(AmmoModRules.TAG_ATTACHMENT_ID);
        }
        return null;
    }

    /** 枪械 {@code CUSTOM_DATA} 里某键的原始复合标签；不存在返回 {@code null}。 */
    public static CompoundTag rawKey(ItemStack gun, String key) {
        if (gun == null || gun.isEmpty()) {
            return null;
        }
        CompoundTag tag = gun.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(key, Tag.TAG_COMPOUND) ? tag.getCompound(key) : null;
    }

    /** 枪械上是否还有弹种（任一来源）。 */
    public static boolean hasAmmoMod(ItemStack gun) {
        return resolve(gun).present();
    }

    private AmmoModStorage() {
    }
}
