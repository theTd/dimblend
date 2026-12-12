package dimblend.experience.compat.curios;

import dimblend.experience.item.creative.CreativeNvgItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 「创造模式白色夜视仪」与 hardcore_nvg 真品之间的身份对照表。
 *
 * <p>全部判定只按<b>注册名</b>比较，<b>零第三方类型引用</b>：hardcore_nvg 是
 * {@code compileOnly}，本类会被 {@code NvgGogglesCompat}、别名 Mixin 与单测同时加载，
 * 只要引用 {@code HardcoreNvgModItems} 就会在缺 hardcore_nvg 的实例里类加载即炸。
 * 物品本体那一侧走 {@link CreativeNvgItems#CREATIVE_WHITE_NVG} 的 DeferredItem，
 * 未注册（缺 Curios / hardcore_nvg）时恒为 {@code null}，所有判定安全返回 false。</p>
 */
public final class CreativeNvgIds {

    /** hardcore_nvg 的白色夜视仪（其余 7 色与本功能无关）。 */
    public static final ResourceLocation WHITE_NVG_ID =
            ResourceLocation.fromNamespaceAndPath("hardcore_nvg", "white_nvg");

    /** 本模组的创造模式白色夜视仪。 */
    public static final ResourceLocation CREATIVE_WHITE_NVG_ID =
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "creative_white_nvg");

    /** 注册名是否就是 hardcore_nvg 的白色夜视仪。 */
    public static boolean isWhiteNvgId(ResourceLocation id) {
        return WHITE_NVG_ID.equals(id);
    }

    /** 注册名是否就是本模组的创造模式白色夜视仪。 */
    public static boolean isCreativeWhiteNvgId(ResourceLocation id) {
        return CREATIVE_WHITE_NVG_ID.equals(id);
    }

    /** 物品实例是否就是 hardcore_nvg 的白色夜视仪（按注册名，不 import 对方类型）。 */
    public static boolean isWhiteNvg(Item item) {
        return item != null && WHITE_NVG_ID.equals(BuiltInRegistries.ITEM.getKey(item));
    }

    /** 饰品栈是否是本模组的创造模式白色夜视仪；未注册时恒 false。 */
    public static boolean isCreativeWhiteNvg(ItemStack stack) {
        return CreativeNvgItems.CREATIVE_WHITE_NVG != null
                && !stack.isEmpty()
                && stack.is(CreativeNvgItems.CREATIVE_WHITE_NVG.get());
    }

    private CreativeNvgIds() {
    }
}
