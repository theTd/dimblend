package dimblend.experience.compat.cookery;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dimblend.experience.DimBlend;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 热水壶 / 浑浊热水壶的“手工瓶装”工作台无序配方：继承 {@link ShapelessRecipe} 以保留
 * 原版无序配方的匹配 / JEI 展示 / 配方书，只改写产物与余项：
 *
 * <ul>
 *   <li>{@link #assemble}：产出“水瓶-纯净”——{@code minecraft:potion} +
 *       {@code POTION_CONTENTS = PotionContents(Potions.WATER)} + {@code custom_data {Purity: 3}}
 *       （YAT 纯净水口径），数量取配方 JSON 的 {@code bottles} 字段
 *       （{@code hot_kettle_bottling_manual_only} = 3；{@code muddy_hot_kettle_bottling_manual_only} = 1）。
 *       注意 JSON 的 {@code result} 只能写 1 个 {@code minecraft:potion}（原版 {@code ItemStack.STRICT_CODEC}
 *       拒绝 count 超过该物品最大堆叠数 1 的产物），所以真实瓶数放在自定义字段 {@code bottles} 里；</li>
 *   <li>{@link #getRemainingItems}：放热水壶 / 浑浊热水壶的那一格留下
 *       {@code kaleidoscope_cookery:teapot} 空茶壶（按注册名动态查，Cookery 缺席时该格为空）。</li>
 * </ul>
 *
 * <p><b>不支持机械合成</b>（Create 机械混合器 / 动力合成器）：两道配方文件名都以
 * {@code _manual_only} 结尾（Create 按此后缀跳过），序列化器 id {@code dimblend_experience:hot_kettle_bottling}
 * 另外写进 {@code data/create/tags/recipe_serializer/automation_ignore.json} 作为第二层保险。</p>
 *
 * <p>泥土掉落不在这里：浑浊配方靠 {@link HotKettleCraftingEvents} 监听
 * {@code PlayerEvent.ItemCraftedEvent} 在服务端掉 1 个泥土（每次合成掉一次，含 Shift 批量合成）。</p>
 */
public final class HotKettleBottlingRecipe extends ShapelessRecipe {
    public static final String SERIALIZER_NAME = "hot_kettle_bottling";
    public static final String MANUAL_ONLY_SUFFIX = "_manual_only";
    /** 配方 JSON 里的自定义字段：这次合成产出几瓶纯净水（原版 result.count 受物品最大堆叠数 1 限制写不了 3）。 */
    public static final String BOTTLES_FIELD = "bottles";

    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, DimBlend.MODID);
    private static final DeferredHolder<RecipeSerializer<?>, Serializer> SERIALIZER =
            SERIALIZERS.register(SERIALIZER_NAME, Serializer::new);

    private final int bottles;

    public HotKettleBottlingRecipe(String group, CraftingBookCategory category, ItemStack result,
            NonNullList<Ingredient> ingredients, int bottles) {
        super(group, category, result, ingredients);
        this.bottles = bottles;
    }

    /** 这次合成实际产出的纯净水瓶数量（{@code hot_kettle_bottling_manual_only} = 3，浑浊 = 1）。 */
    public int bottles() {
        return this.bottles;
    }

    public static void register(IEventBus modBus) {
        SERIALIZERS.register(modBus);
    }

    @Override
    public RecipeSerializer<HotKettleBottlingRecipe> getSerializer() {
        return SERIALIZER.get();
    }

    /** 合成产物：纯净水瓶，数量 = {@link #bottles()}（热水壶 3 / 浑浊 1）。 */
    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        return purifiedWaterBottle(this.bottles);
    }

    /** JEI / 配方书预览也显示带 Purity 的纯净水瓶，而不是没打纯度的原版水瓶。 */
    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return purifiedWaterBottle(this.bottles);
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> remaining = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (HotKettleBlocks.isHotKettle(stack)) {
                ItemStack teapot = HotKettleBlocks.teapotStack();
                if (!teapot.isEmpty()) {
                    remaining.set(i, teapot);
                }
            } else if (stack.hasCraftingRemainingItem()) {
                remaining.set(i, stack.getCraftingRemainingItem());
            }
        }
        return remaining;
    }

    /**
     * “水瓶-纯净”：{@code minecraft:potion} + 水瓶药水内容 + {@code custom_data {Purity: 3}}。
     * 只用原版类型，不引用 YAT 的类（YAT 缺席时照样是一瓶带 Purity 标签的水瓶）。
     */
    public static ItemStack purifiedWaterBottle(int count) {
        if (count <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack bottle = new ItemStack(Items.POTION, count);
        bottle.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.WATER));
        CompoundTag tag = new CompoundTag();
        tag.putInt(HotKettlePourRules.PURITY_TAG, HotKettlePourRules.PURIFIED_WATER_PURITY);
        bottle.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return bottle;
    }

    /** 是否“水瓶-纯净”：水瓶 + 水药水内容 + Purity ≥ 3（用于泥土落地的联动判定）。 */
    public static boolean isPurifiedWaterBottle(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.POTION)) {
            return false;
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null || !contents.is(Potions.WATER)) {
            return false;
        }
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).getUnsafe();
        return tag.contains(HotKettlePourRules.PURITY_TAG)
                && tag.getInt(HotKettlePourRules.PURITY_TAG) >= HotKettlePourRules.PURIFIED_WATER_PURITY;
    }

    /** 两道配方 id 都以 {@code _manual_only} 结尾（Create 6.0.10 按此后缀跳过自动化）。 */
    public static boolean isManualOnlyId(String path) {
        return path != null && path.endsWith(MANUAL_ONLY_SUFFIX);
    }

    /** 所有会进这个序列化器的配方 id 列表（供测试与数据核对）。 */
    public static List<String> recipePaths() {
        return List.of("hot_kettle_bottling_manual_only", "muddy_hot_kettle_bottling_manual_only");
    }

    static final class Serializer implements RecipeSerializer<HotKettleBottlingRecipe> {
        private static final MapCodec<HotKettleBottlingRecipe> CODEC = RecordCodecBuilder.mapCodec(instance ->
                instance.group(
                        RecipeSerializer.SHAPELESS_RECIPE.codec().forGetter(recipe -> recipe),
                        Codec.intRange(1, 64).optionalFieldOf(BOTTLES_FIELD, 1).forGetter(recipe -> recipe.bottles)
                ).apply(instance, Serializer::fromShapeless));

        private static final StreamCodec<RegistryFriendlyByteBuf, HotKettleBottlingRecipe> STREAM_CODEC =
                StreamCodec.composite(
                        RecipeSerializer.SHAPELESS_RECIPE.streamCodec(), recipe -> recipe,
                        ByteBufCodecs.VAR_INT, recipe -> recipe.bottles,
                        Serializer::fromShapeless);

        private static HotKettleBottlingRecipe fromShapeless(ShapelessRecipe recipe, int bottles) {
            return new HotKettleBottlingRecipe(recipe.getGroup(), recipe.category(),
                    recipe.getResultItem(RegistryAccess.EMPTY).copy(), recipe.getIngredients(), bottles);
        }

        @Override
        public MapCodec<HotKettleBottlingRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, HotKettleBottlingRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}