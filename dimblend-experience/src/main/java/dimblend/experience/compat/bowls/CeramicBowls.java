package dimblend.experience.compat.bowls;

import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Optional;

public final class CeramicBowls {
    public static final ResourceLocation EMPTY_BOWL = ResourceLocation.parse("yet_another_thirst:terracotta_bowl");
    public static final TagKey<Item> BOWLS = TagKey.create(Registries.ITEM, ResourceLocation.parse("c:bowls"));

    private static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, "dimblend_experience");
    private static final DataComponentType<Boolean> CERAMIC = DataComponentType.<Boolean>builder()
            .persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL).build();

    static {
        COMPONENTS.register("ceramic_bowl", () -> CERAMIC);
    }

    private CeramicBowls() {}

    public static void register(IEventBus bus) {
        COMPONENTS.register(bus);
    }

    public static boolean isEmptyCeramic(ItemStack stack) {
        return !stack.isEmpty() && isCeramicItem(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    static boolean isCeramicItem(ResourceLocation item) {
        return EMPTY_BOWL.equals(item);
    }

    public static boolean isBowl(ItemStack stack) {
        return stack.is(Items.BOWL) || isEmptyCeramic(stack) || stack.is(BOWLS);
    }

    public static Ingredient ingredient() {
        return BuiltInRegistries.ITEM.getTag(BOWLS).isPresent() ? Ingredient.of(BOWLS)
                : Ingredient.of(Items.BOWL.getDefaultInstance(), emptyBowl(1));
    }

    public static boolean matchesLegacyCarrier(Ingredient carrier, ItemStack held) {
        return !held.is(Items.BOWL) && isBowl(held) && carrier.test(Items.BOWL.getDefaultInstance());
    }

    public static ItemStack emptyBowl(int count) {
        return BuiltInRegistries.ITEM.getOptional(EMPTY_BOWL)
                .map(item -> new ItemStack(item, count)).orElse(ItemStack.EMPTY);
    }

    public static boolean isMarked(ItemStack stack) {
        return !stack.isEmpty() && Boolean.TRUE.equals(stack.get(CERAMIC));
    }

    public static boolean bringsCeramic(ItemStack stack) {
        return isMarked(stack) || isEmptyCeramic(stack);
    }

    public static ItemStack mark(ItemStack stack) {
        if (stack.isEmpty() || isMarked(stack)) {
            return stack;
        }
        ItemStack copy = stack.copy();
        copy.set(CERAMIC, true);
        return copy;
    }

    public static ItemStack withoutMarker(ItemStack stack) {
        if (!isMarked(stack)) {
            return stack;
        }
        ItemStack copy = stack.copy();
        copy.remove(CERAMIC);
        return copy;
    }

    public static ItemStack serve(ItemStack stack, ItemStack carrier) {
        return bringsCeramic(carrier) ? mark(stack) : stack;
    }

    public static boolean convertsToWood(FoodProperties food) {
        return food.usingConvertsTo().filter(stack -> stack.is(Items.BOWL)).isPresent();
    }

    public static FoodProperties withoutWoodReturn(FoodProperties food) {
        return convertsToWood(food) ? new FoodProperties(food.nutrition(), food.saturation(),
                food.canAlwaysEat(), food.eatSeconds(), Optional.empty(), food.effects()) : food;
    }

    public static ItemStack returnBowl(ItemStack remainder, LivingEntity eater, boolean ceramic) {
        if (!ceramic || eater.hasInfiniteMaterials()) {
            return remainder;
        }
        ItemStack bowl = emptyBowl(1);
        if (bowl.isEmpty()) {
            return remainder;
        }
        if (remainder.isEmpty()) {
            return bowl;
        }
        if (!eater.level().isClientSide()) {
            if (eater instanceof Player player) {
                if (!player.getInventory().add(bowl)) {
                    player.drop(bowl, false);
                }
            } else {
                eater.spawnAtLocation(bowl);
            }
        }
        return remainder;
    }
}
