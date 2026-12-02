package dimblend.experience.compat.tacz.ammomod;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 「弹种」槽位的<b>纯规则层</b>：只做字符串/布尔判定，不引用任何 Minecraft 或 TaCZ 类型。
 *
 * <p>所有判定都以代码级 5 个 {@code AttachmentId} 硬白名单为准（资源包改 tag / 改 index
 * {@code type} 都不能把弹种塞回普通弹匣槽）。把规则集中在这里的目的，是让边界分支能被
 * 纯 JUnit 覆盖——Mixin 注入点本身单测抓不到（见仓库 AGENTS.md 的 mixin 纪律）。</p>
 */
public final class AmmoModRules {

    /** 燃烧弹。 */
    public static final String ID_I = "tacz:ammo_mod_i";
    /** 空尖弹。 */
    public static final String ID_HP = "tacz:ammo_mod_hp";
    /** 高爆弹。 */
    public static final String ID_HE = "tacz:ammo_mod_he";
    /** 独头弹。 */
    public static final String ID_SLUG = "tacz:ammo_mod_slug";
    /** 全金属被甲弹。 */
    public static final String ID_FMJ = "tacz:ammo_mod_fmj";

    /** 5 个弹种 ID，顺序固定（UI 列表与测试都依赖这个顺序）。 */
    public static final List<String> AMMO_MOD_IDS = List.of(ID_I, ID_HP, ID_HE, ID_SLUG, ID_FMJ);

    /** 硬白名单集合；判定一律走它。 */
    private static final Set<String> AMMO_MOD_ID_SET = Set.copyOf(AMMO_MOD_IDS);

    /** 枪械 NBT 里弹种独立槽的键（与非枚举 key 同构于 TaCZ 的 {@code Attachment<TYPE>}）。 */
    public static final String KEY_AMMO_MOD = "AttachmentDimBlendAmmoMod";
    /** 旧存档里弹种仍躺着的扩容弹匣键。 */
    public static final String KEY_LEGACY_EXTENDED_MAG = "AttachmentEXTENDED_MAG";
    /** 配件 ItemStack 内的 AttachmentId 标签。 */
    public static final String TAG_ATTACHMENT_ID = "AttachmentId";
    /** 配件 ItemStack 内保存耐久的组件键。 */
    public static final String TAG_DAMAGE = "minecraft:damage";

    /** 弹种最大耐久（原扩容弹匣 1500 的一半）。 */
    public static final int MAX_DURABILITY = 750;

    /** 独头/高爆在霰弹枪上收敛为单发弹丸所用的 intrinsic tag。 */
    public static final String SLUG_TAG = "tacz:intrinsic/slug";

    /** TaCZ {@code GunProperties.BULLET_AMOUNT} 的属性 id。 */
    public static final String PROPERTY_BULLET_AMOUNT = "bullet_amount";

    /** 「弹种」槽位名本地化键（TaCZ 原本没有这个键）。 */
    public static final String LANG_SLOT_NAME = "tooltip.tacz.attachment.ammo_mod";

    /** 槽位几何：紧贴最左侧 EXTENDED_MAG 槽（{@code width - 120}）左侧一格。 */
    public static final int SLOT_SIZE = 18;
    public static final int SLOT_X_FROM_RIGHT = 138;
    public static final int SLOT_Y = 10;

    /** {@code ClientAttachmentItemTooltip} 里「弹药容量 I/II/III」三行。 */
    private static final Set<String> CAPACITY_LINE_KEYS = Set.of(
            "tooltip.tacz.attachment.extended_mag_level_1",
            "tooltip.tacz.attachment.extended_mag_level_2",
            "tooltip.tacz.attachment.extended_mag_level_3");

    /** 弹种 ItemStack 的来源。 */
    public enum Source {
        /** 没有装弹种。 */
        NONE,
        /** 从独立键 {@code AttachmentDimBlendAmmoMod} 读出。 */
        INDEPENDENT,
        /** 旧存档仍在 {@code AttachmentEXTENDED_MAG} 里。 */
        LEGACY_EXTENDED_MAG
    }

    /** 有效弹种的解析结果。{@code id} 为 {@code null} 当且仅当 {@code source == NONE}。 */
    public record Resolution(Source source, String id) {

        public static final Resolution NONE = new Resolution(Source.NONE, null);

        public boolean present() {
            return source != Source.NONE && id != null;
        }
    }

    // ------------------------------------------------------------------ 白名单

    /** 是否是 5 个弹种之一（精确匹配、大小写不敏感、null 安全）。 */
    public static boolean isAmmoModId(String attachmentId) {
        if (attachmentId == null || attachmentId.isEmpty()) {
            return false;
        }
        return AMMO_MOD_ID_SET.contains(attachmentId.toLowerCase(Locale.ROOT));
    }

    /** 5 个 ID 里是否有任意一个能被该枪接受（P90 这类没有 {@code extended_mag} 槽的枪也能有「弹种」槽）。 */
    public static boolean anyAmmoModAccepted(java.util.function.Predicate<String> gunAccepts) {
        if (gunAccepts == null) {
            return false;
        }
        for (String id : AMMO_MOD_IDS) {
            if (gunAccepts.test(id)) {
                return true;
            }
        }
        return false;
    }

    /** 弹种能否装进这把枪的「弹种」槽：既要在白名单里，也要被枪的 allow_attachments tag 接受。 */
    public static boolean canInstallIntoAmmoSlot(String attachmentId, boolean gunAccepts) {
        return isAmmoModId(attachmentId) && gunAccepts;
    }

    // ------------------------------------------------------- 旧存档 / 防双叠加

    /**
     * 有效弹种解析（独立键优先，其次回退旧 {@code EXTENDED_MAG} 里的 5 ID）。
     *
     * <p>旧键里若不是 5 ID（真扩容弹匣），绝不当作弹种。</p>
     */
    public static Resolution resolve(String independentId, String legacyExtendedMagId) {
        if (isAmmoModId(independentId)) {
            return new Resolution(Source.INDEPENDENT, independentId);
        }
        if (isAmmoModId(legacyExtendedMagId)) {
            return new Resolution(Source.LEGACY_EXTENDED_MAG, legacyExtendedMagId);
        }
        return Resolution.NONE;
    }

    /** Property enumeration hides legacy ammo mods and appends this effective ID once. */
    public static String extraSlotIdFor(String independentId, String legacyAmmoModId) {
        return resolve(independentId, legacyAmmoModId).id();
    }

    /** Preserve the legacy stack only if the dedicated slot is empty. */
    public static boolean shouldMoveLegacyOnMagInstall(boolean independentSlotEmpty, String legacyId) {
        return independentSlotEmpty && isAmmoModId(legacyId);
    }

    public static boolean isSelectedGunSlot(int gunSlot, int selectedSlot) {
        return gunSlot >= 0 && gunSlot < 9 && gunSlot == selectedSlot;
    }

    /** The source slot can receive the old stack only when installing its last item. */
    public static int replacementSlot(int sourceSlot, int sourceCount, int emptySlot) {
        return sourceCount == 1 ? sourceSlot : emptySlot;
    }

    /** Search only the main inventory, including the hotbar. */
    public static int firstEmptyMainSlot(java.util.function.IntPredicate isEmpty) {
        for (int slot = 0; slot < 36; slot++) {
            if (isEmpty.test(slot)) {
                return slot;
            }
        }
        return -1;
    }

    public static boolean isAmmoSlotInteractive(boolean supported, boolean installed) {
        return supported || installed;
    }

    // -------------------------------------------------------------- 弹匣槽语义

    /** 弹种一律不给弹药容量加成（真扩容弹匣原样返回）。 */
    public static int magExtendLevelFor(String extendedMagId, int reportedLevel) {
        if (isAmmoModId(extendedMagId)) {
            return 0;
        }
        if (reportedLevel <= 0) {
            return 0;
        }
        return Math.min(reportedLevel, 3);
    }

    /** 旧存档里的弹种要从弹匣槽 UI / 枪模型里藏起来（只在最左端「弹种」槽显示）。 */
    public static boolean shouldHideFromMagSlot(String extendedMagId) {
        return isAmmoModId(extendedMagId);
    }

    // -------------------------------------------------------------------- 耐久

    /** Settle once after all projectiles from the ammo-consuming shot have been processed. */
    public static void afterSuccessfulShot(boolean consumeAmmo, boolean spawnedProjectile, Runnable wear) {
        if (consumeAmmo && spawnedProjectile) {
            wear.run();
        }
    }

    /** 每开一枪 +1。 */
    public static int nextDurability(int currentDamage) {
        return Math.clamp(currentDamage, 0, Integer.MAX_VALUE - 1) + 1;
    }

    /** 达到 750 即当场损毁（不回背包、不掉子弹）。 */
    public static boolean shouldBreak(int damageAfterUse) {
        return damageAfterUse >= MAX_DURABILITY;
    }

    /**
     * 最大耐久：只有 5 个弹种是 750，其余配件沿用 TaCZ/gundb 原值。
     *
     * @param fallback 目标方法原本会返回的值
     */
    public static int maxDurabilityFor(String attachmentId, int fallback) {
        return isAmmoModId(attachmentId) ? MAX_DURABILITY : fallback;
    }

    // ----------------------------------------------------------------- Tooltip

    /** 是否是「弹药容量 I/II/III」那一行。 */
    public static boolean isCapacityLineKey(String translationKey) {
        return translationKey != null && CAPACITY_LINE_KEYS.contains(translationKey);
    }

    /** 只有 5 个弹种才隐藏「弹药容量」行，真扩容弹匣照旧显示。 */
    public static boolean shouldHideCapacityLines(String attachmentId) {
        return isAmmoModId(attachmentId);
    }

    // ------------------------------------------------------------------- 单发弹丸

    /**
     * 霰弹枪是否应按单发弹丸结算（{@code bullet_amount = 1}）。
     *
     * @param ammoModId      有效弹种 ID（可能为 {@code null}）
     * @param tagMatchSlugs  该 ID 是否命中 {@code tacz:intrinsic/slug}（含 HE + slug）
     */
    public static boolean shouldCollapseToSingleProjectile(String ammoModId, boolean tagMatchSlugs) {
        return isAmmoModId(ammoModId) && tagMatchSlugs;
    }

    private AmmoModRules() {
    }
}
