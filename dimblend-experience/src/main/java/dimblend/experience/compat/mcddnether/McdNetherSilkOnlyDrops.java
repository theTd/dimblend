package dimblend.experience.compat.mcddnether;

import dimblend.experience.DimBlend;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

/**
 * {@code mcd_d_nether} 装饰植物仅精准采集掉落（批次 1220 R3-C）。
 *
 * <p>实现方式：{@link BlockDropsEvent} 监听器（{@code EventPriority.LOWEST}，在 loot table 已 roll
 * 完之后最后接管，见 {@code RailwayCasingRecovery#onDrops} 同款用法）。当被破坏方块 id 落在
 * {@link McdNetherSilkOnlyRules#SILK_ONLY_PLANTS}（31 个植物）内且工具没有 {@code silk_touch}
 * 时，直接 {@code event.getDrops().clear()} —— 无精准一律「什么都不掉」（不转掉种子/别的物品）。
 * 空手、剑/斧/锄等非精准工具、剪刀（默认口径不放行）、爆炸/活塞（{@code getTool()} 为空）全部命中拦截。</p>
 *
 * <p>精准采集判定用 NeoForge 21.1.249 的 {@code EnchantmentHelper.getTagEnchantmentLevel(Holder, ItemStack)}
 * （附魔注册表经 {@code event.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)}
 * 取 {@code Enchantments.SILK_TOUCH} 的 Holder）；不引入编译期 mcd_d_nether 依赖，完全按方块 id 字符串匹配。
 * 本类只在 {@code DimBlend} 构造器确认 {@code mcd_d_nether} 在场后注册到 {@code NeoForge.EVENT_BUS}。</p>
 */
public final class McdNetherSilkOnlyDrops {

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockDrops(BlockDropsEvent event) {
        if (event.getLevel() == null || event.getState() == null) {
            return;
        }
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(event.getState().getBlock());
        if (!McdNetherSilkOnlyRules.isSilkOnlyPlant(blockId)) {
            return;
        }
        ItemStack tool = event.getTool();
        boolean hasSilkTouch = hasSilkTouch(event, tool);
        boolean hasShears = tool != null && !tool.isEmpty() && tool.is(Items.SHEARS);
        if (McdNetherSilkOnlyRules.shouldSuppressDrops(blockId, hasSilkTouch, hasShears)) {
            event.getDrops().clear();
        }
    }

    /** 工具是否带 {@code minecraft:silk_touch}（空手/空栈直接 false，不碰注册表）。 */
    static boolean hasSilkTouch(BlockDropsEvent event, ItemStack tool) {
        if (tool == null || tool.isEmpty()) {
            return false;
        }
        Holder<Enchantment> silkTouch = event.getLevel()
                .registryAccess()
                .registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SILK_TOUCH);
        return EnchantmentHelper.getTagEnchantmentLevel(silkTouch, tool) > 0;
    }

    private McdNetherSilkOnlyDrops() {
    }
}