package dimblend.experience.loot;

/**
 * 玩家拾取/背包里 {@code minecraft:ice} → 脆冰的纯判定（不碰注册表、不碰 Minecraft 类型，
 * 便于无服单测）。
 *
 * <p>与 {@link FragileIceLootRules} 同一口径：只有精确的 {@code minecraft:ice} 会被换，
 * 浮冰 / 蓝冰 / 脆冰本身一律不动；脆冰未注册（只装 experience 的服务器）时保持原物品，
 * 绝不把冰变成空气。唯一的额外维度是创造模式：建造者/管理员必须还能拿着并放置自然冰，
 * 所以创造模式整条链路跳过（{@code Player#hasInfiniteMaterials()} = {@code abilities.instabuild}）。</p>
 */
public final class FragileIcePickupRules {

    /**
     * 这堆物品是否应换成脆冰。
     *
     * @param itemId               {@code BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()}，
     *                             调用方只在 {@code stack.is(Items.ICE)} 命中后才取（热路径零分配）
     * @param fragileIceRegistered {@code dimblend_blocks:fragile_ice} 是否已在物品注册表里
     * @param infiniteMaterials    玩家是否创造模式（{@code Player#hasInfiniteMaterials()}）
     */
    public static boolean shouldConvert(String itemId, boolean fragileIceRegistered, boolean infiniteMaterials) {
        return !infiniteMaterials && FragileIceLootRules.shouldReplace(itemId, fragileIceRegistered);
    }

    private FragileIcePickupRules() {
    }
}
