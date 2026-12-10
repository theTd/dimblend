package dimblend.experience.compat.cdg;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dimblend.experience.DimBlend;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Locale;

public final class LighterSkinRecipe extends ShapelessRecipe {
    private static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, DimBlend.MODID);
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, DimBlend.MODID);

    public static final DataComponentType<String> LIGHTER_SKIN = DataComponentType.<String>builder()
            .persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8).build();
    private static final DeferredHolder<RecipeSerializer<?>, Serializer> SERIALIZER =
            SERIALIZERS.register("lighter_skin", Serializer::new);

    static {
        COMPONENTS.register("lighter_skin", () -> LIGHTER_SKIN);
    }

    static final String NAME_KEY = "item.dimblend_experience.lighter_skin_name";
    private final String skinId;
    private final Component skinName;

    public static void register(IEventBus bus) {
        COMPONENTS.register(bus);
        SERIALIZERS.register(bus);
    }

    public LighterSkinRecipe(String group, CraftingBookCategory category, ItemStack result,
                             NonNullList<Ingredient> ingredients, String skinId) {
        super(group, category, result, ingredients);
        this.skinId = skinId;
        this.skinName = Component.translatable(NAME_KEY, capitalize(skinId));
    }

    @Override
    public RecipeSerializer<LighterSkinRecipe> getSerializer() {
        return SERIALIZER.get();
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        var lighter = super.getResultItem(registries).getItem();
        for (ItemStack stack : input.items()) {
            if (stack.is(lighter)) {
                return applySkin(stack);
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return applySkin(super.getResultItem(registries));
    }

    private ItemStack applySkin(ItemStack stack) {
        ItemStack result = stack.copyWithCount(1);
        result.set(LIGHTER_SKIN, skinId);
        result.set(DataComponents.ITEM_NAME, skinName);
        result.remove(DataComponents.CUSTOM_NAME);
        return result;
    }

    static String capitalize(String skinId) {
        return skinId.substring(0, 1).toUpperCase(Locale.ROOT) + skinId.substring(1);
    }

    static final class Serializer implements RecipeSerializer<LighterSkinRecipe> {
        private static final Codec<String> SKIN_ID_CODEC = Codec.STRING.validate(id -> id.isEmpty()
                ? DataResult.error(() -> "Missing lighter skin ID") : DataResult.success(id));
        private static final MapCodec<LighterSkinRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                RecipeSerializer.SHAPELESS_RECIPE.codec().forGetter(recipe -> recipe),
                SKIN_ID_CODEC.fieldOf("skin").forGetter(recipe -> recipe.skinId)
        ).apply(instance, Serializer::withSkin));
        private static final StreamCodec<RegistryFriendlyByteBuf, LighterSkinRecipe> STREAM_CODEC = StreamCodec.composite(
                RecipeSerializer.SHAPELESS_RECIPE.streamCodec(), recipe -> recipe,
                ByteBufCodecs.STRING_UTF8, recipe -> recipe.skinId,
                Serializer::withSkin);

        private static LighterSkinRecipe withSkin(ShapelessRecipe recipe, String skinId) {
            return new LighterSkinRecipe(recipe.getGroup(), recipe.category(), recipe.getResultItem(RegistryAccess.EMPTY),
                    recipe.getIngredients(), skinId);
        }

        @Override
        public MapCodec<LighterSkinRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, LighterSkinRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
