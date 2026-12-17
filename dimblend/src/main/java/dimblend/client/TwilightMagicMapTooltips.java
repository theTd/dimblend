package dimblend.client;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 暮色森林魔法地图的说明文案。
 *
 * <p>只按物品注册键匹配（{@code twilightforest:filled_magic_map} 魔法地图与
 * {@code twilightforest:magic_map} 空白魔法地图），不引用任何暮色森林类：暮色森林缺席时
 * 本类照常加载，只是永远不会命中。</p>
 */
public final class TwilightMagicMapTooltips {
    /** 受影响的物品注册键 → 追加的文案键（按显示顺序）。 */
    private static final Map<ResourceLocation, List<String>> TOOLTIP_KEYS = build();

    private TwilightMagicMapTooltips() {}

    public static Map<ResourceLocation, List<String>> tooltipKeys() {
        return TOOLTIP_KEYS;
    }

    public static void onItemTooltip(ItemTooltipEvent event) {
        List<String> keys = TOOLTIP_KEYS.get(BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem()));
        if (keys == null) {
            return;
        }
        for (String key : keys) {
            event.getToolTip().add(Component.translatable(key).withStyle(ChatFormatting.GRAY));
        }
    }

    private static Map<ResourceLocation, List<String>> build() {
        List<String> lines = List.of(
                "tooltip.dimblend.magic_map.twilight_terrain",
                "tooltip.dimblend.magic_map.outside_spyglass");
        Map<ResourceLocation, List<String>> keys = new LinkedHashMap<>();
        keys.put(ResourceLocation.fromNamespaceAndPath("twilightforest", "filled_magic_map"), lines);
        keys.put(ResourceLocation.fromNamespaceAndPath("twilightforest", "magic_map"), lines);
        return Collections.unmodifiableMap(keys);
    }
}