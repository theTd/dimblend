package dimblend.experience.loot;

/** 脆冰替代自然冰的纯判定（便于无注册表单测）。 */
public final class FragileIceLootRules {

    public static final String NATURAL_ICE_ID = "minecraft:ice";
    public static final String FRAGILE_ICE_ID = "dimblend_blocks:fragile_ice";

    /** 只有自然冰且脆冰已注册时才替换；浮冰/蓝冰/其它物品一律不动。 */
    public static boolean shouldReplace(String itemId, boolean fragileIceRegistered) {
        return fragileIceRegistered && NATURAL_ICE_ID.equals(itemId);
    }

    private FragileIceLootRules() {
    }
}
