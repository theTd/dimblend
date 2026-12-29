package dimblend.experience.compat.dolls;

import dimblend.experience.DimBlend;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 所有可丢出玩偶（{@code kaleidoscope_doll:doll_entity_item}）在合成格里直接变回对应的
 * 不可丢出方块玩偶（原版/赞助者玩偶方块物品，或 {@code kaleidoscope_doll:custom_doll}）
 * （2026-12-29，N9）。
 *
 * <p>零编译期三方依赖：通过 {@link BuiltInRegistries#ITEM} 与
 * {@link BuiltInRegistries#DATA_COMPONENT_TYPE} 按精确注册名读取组件，
 * {@code kaleidoscope_doll} 缺席时安全返回 {@code false}/{@link ItemStack#EMPTY}。</p>
 */
public final class DollEntityToBlockRecipe extends CustomRecipe {

    public static final ResourceLocation DOLL_ENTITY_ITEM_ID =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_doll", "doll_entity_item");
    public static final ResourceLocation CUSTOM_DOLL_ITEM_ID =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_doll", "custom_doll");
    public static final ResourceLocation TAG_DOLL_ENTITY_ID =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_doll", "doll_entity");
    public static final ResourceLocation TAG_CUSTOM_DOLL_ID =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_doll", "custom_doll_id");

    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, DimBlend.MODID);
    private static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<DollEntityToBlockRecipe>> SERIALIZER =
            SERIALIZERS.register("doll_entity_to_block",
                    () -> new SimpleCraftingRecipeSerializer<>(DollEntityToBlockRecipe::new));

    public static void register(IEventBus modEventBus) {
        SERIALIZERS.register(modEventBus);
    }

    public DollEntityToBlockRecipe(CraftingBookCategory category) {
        super(category);
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        ItemStack candidate = singleNonEmptyStack(input);
        if (candidate.isEmpty()) {
            return false;
        }
        return !convertToBlockDoll(candidate).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        ItemStack candidate = singleNonEmptyStack(input);
        if (candidate.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return convertToBlockDoll(candidate);
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 1;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return SERIALIZER.get();
    }

    /** 检查合成格内是否恰好只有 1 个非空物品栈；否则返回 EMPTY。 */
    public static ItemStack singleNonEmptyStack(CraftingInput input) {
        ItemStack found = ItemStack.EMPTY;
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (!found.isEmpty()) {
                return ItemStack.EMPTY;
            }
            found = stack;
        }
        return found;
    }

    /**
     * 把可丢出玩偶物品栈还原为对应的不可丢出方块玩偶物品栈；非可丢出玩偶或数据不合法时返回 EMPTY。
     */
    @SuppressWarnings("unchecked")
    public static ItemStack convertToBlockDoll(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!DOLL_ENTITY_ITEM_ID.equals(itemId)) {
            return ItemStack.EMPTY;
        }
        DataComponentType<?> rawEntityComp = BuiltInRegistries.DATA_COMPONENT_TYPE.get(TAG_DOLL_ENTITY_ID);
        if (rawEntityComp == null) {
            return ItemStack.EMPTY;
        }
        Object rawValue = stack.get(rawEntityComp);
        if (!(rawValue instanceof CompoundTag entityTag)) {
            return ItemStack.EMPTY;
        }

        // 1) 自定义基岩模型玩偶：带非空 custom_doll_id -> kaleidoscope_doll:custom_doll
        String customId = extractCustomDollId(entityTag);
        if (customId != null) {
            Item customItem = BuiltInRegistries.ITEM.get(CUSTOM_DOLL_ITEM_ID);
            DataComponentType<?> rawCustomComp = BuiltInRegistries.DATA_COMPONENT_TYPE.get(TAG_CUSTOM_DOLL_ID);
            if (customItem == Items.AIR || rawCustomComp == null) {
                return ItemStack.EMPTY;
            }
            ItemStack out = new ItemStack(customItem);
            out.set((DataComponentType<String>) rawCustomComp, customId);
            return out;
        }

        // 2) 原版/赞助者方块玩偶：带 doll_block_state -> 对应方块物品
        if (entityTag.contains("doll_block_state", CompoundTag.TAG_COMPOUND)) {
            Block block = NbtUtils.readBlockState(
                    BuiltInRegistries.BLOCK.asLookup(), entityTag.getCompound("doll_block_state")).getBlock();
            if (block == Blocks.AIR) {
                return ItemStack.EMPTY;
            }
            Item blockItem = block.asItem();
            if (blockItem == Items.AIR || DOLL_ENTITY_ITEM_ID.equals(BuiltInRegistries.ITEM.getKey(blockItem))) {
                return ItemStack.EMPTY;
            }
            return new ItemStack(blockItem);
        }
        return ItemStack.EMPTY;
    }

    /** 纯辅助：读取非空、非全空白的 {@code custom_doll_id}。 */
    public static String extractCustomDollId(CompoundTag entityTag) {
        if (entityTag == null || !entityTag.contains("custom_doll_id", CompoundTag.TAG_STRING)) {
            return null;
        }
        String value = entityTag.getString("custom_doll_id");
        return value.isBlank() ? null : value;
    }
}
