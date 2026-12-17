package dimblend.experience.compat.cookery;

import dimblend.experience.DimBlend;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 热水壶（{@code dimblend_experience:hot_kettle}）与浑浊的热水壶
 * （{@code dimblend_experience:muddy_hot_kettle}）的方块 / 物品 / 配方序列化器注册。
 *
 * <p><b>无条件注册</b>（不像 ObserverBlaze 那样按前置模组门控）：两个物品本身只用原版类型，
 * 不引用 Cookery / YAT 的任何类；与 Cookery 茶壶的关联只在运行时按注册名
 * {@link #TEAPOT_ID} 从 {@code BuiltInRegistries.ITEM} 现查（缺席时：倒水不换茶壶、
 * 合成余项不给茶壶，见 {@link HotKettleItem} / {@link HotKettleBottlingRecipe}）。</p>
 */
public final class HotKettleBlocks {
    public static final ResourceLocation HOT_KETTLE_ID = ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "hot_kettle");
    public static final ResourceLocation MUDDY_HOT_KETTLE_ID = ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "muddy_hot_kettle");
    /** Kaleidoscope Cookery 的空茶壶物品 id（运行时动态查，不硬依赖）。 */
    public static final ResourceLocation TEAPOT_ID = ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "teapot");

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(DimBlend.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(DimBlend.MODID);

    public static final DeferredBlock<HotKettleBlock> HOT_KETTLE = BLOCKS.registerBlock("hot_kettle",
            HotKettleBlock::new, HotKettleBlock.defaultProperties());
    public static final DeferredBlock<HotKettleBlock> MUDDY_HOT_KETTLE = BLOCKS.registerBlock("muddy_hot_kettle",
            HotKettleBlock::new, HotKettleBlock.defaultProperties());

    /** 与 Cookery {@code TeapotItem} 一样堆叠 1。 */
    public static final DeferredItem<HotKettleItem> HOT_KETTLE_ITEM = ITEMS.register("hot_kettle",
            () -> new HotKettleItem(HOT_KETTLE.get(), new Item.Properties().stacksTo(1),
                    HotKettlePourRules.KettleKind.HOT));
    public static final DeferredItem<HotKettleItem> MUDDY_HOT_KETTLE_ITEM = ITEMS.register("muddy_hot_kettle",
            () -> new HotKettleItem(MUDDY_HOT_KETTLE.get(), new Item.Properties().stacksTo(1),
                    HotKettlePourRules.KettleKind.MUDDY));

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        HotKettleBottlingRecipe.register(modBus);
    }

    /**
     * 空茶壶物品栈：按 {@link #TEAPOT_ID} 现查注册表；Cookery 缺席时返回 {@link ItemStack#EMPTY}。
     * 单测可先往 {@code BuiltInRegistries.ITEM} 里注册一个同名测试物品来验证这条路径。
     */
    public static ItemStack teapotStack() {
        return BuiltInRegistries.ITEM.getOptional(TEAPOT_ID)
                .map(Item::getDefaultInstance)
                .orElse(ItemStack.EMPTY);
    }

    /** 按注册名判断是不是两种热水壶之一（不要求 DeferredHolder 已绑定，便于单测）。 */
    public static boolean isHotKettle(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return HOT_KETTLE_ID.equals(id) || MUDDY_HOT_KETTLE_ID.equals(id);
    }

    /** 按注册名判断是不是浑浊的热水壶。 */
    public static boolean isMuddyHotKettle(ItemStack stack) {
        return !stack.isEmpty()
                && MUDDY_HOT_KETTLE_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private HotKettleBlocks() {
    }
}