package dimblend.experience.compat.cookery;

import java.lang.reflect.Method;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Shared interaction logic for all five Kaleidoscope stoves:
 * <ul>
 *   <li>Shovel extinguish on both {@code SMOLDERING} and {@code LIT} states (including clearing
 *       stored fuel and wiping oil off {@code kaleidoscope_cookery:kitchen_shovel}).</li>
 *   <li>Fuel insertion on both {@code SMOLDERING} and {@code LIT} states following
 *       {@link StoveFuelRules}.</li>
 * </ul>
 */
public final class StoveInteractionHelper {

    public static final TagKey<Item> EXTINGUISH_STOVE_TAG = TagKey.create(
            Registries.ITEM, ResourceLocation.parse("kaleidoscope_cookery:extinguish_stove"));
    private static final ResourceLocation KITCHEN_SHOVEL_ID =
            ResourceLocation.parse("kaleidoscope_cookery:kitchen_shovel");
    private static final String KITCHEN_SHOVEL_CLASS =
            "com.github.ysbbbbbb.kaleidoscopecookery.item.KitchenShovelItem";

    private static volatile boolean kitchenShovelLookupDone;
    private static Method kitchenShovelHasOil;
    private static Method kitchenShovelSetHasOil;

    public static boolean isShovelExtinguisher(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && (stack.is(ItemTags.SHOVELS) || stack.is(EXTINGUISH_STOVE_TAG));
    }

    /**
     * Handles shovel extinguish and fuel insertion when a stove is {@code SMOLDERING} or {@code LIT}.
     * Returns {@code null} when the interaction is neither a shovel extinguish nor a fuel feed.
     */
    @Nullable
    public static ItemInteractionResult tryHandleActiveStoveUse(
            BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand) {
        if (!StoveSmolderProperty.isActive(state)) {
            return null;
        }
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) {
            return null;
        }
        if (isShovelExtinguisher(held)) {
            return extinguishWithShovel(state, level, pos, player, hand, held);
        }
        return tryFeedFuel(state, level, pos, player, hand, held);
    }

    private static ItemInteractionResult extinguishWithShovel(
            BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, ItemStack held) {
        if (!level.isClientSide) {
            cleanOiledKitchenShovel(held);
            if (level instanceof ServerLevel serverLevel) {
                StoveFuelTracker.clearFuel(serverLevel, pos);
            }
            level.setBlockAndUpdate(pos, StoveSmolderProperty.toExtinguished(state));
            level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS,
                    0.5f, 2.6f + (level.random.nextFloat() - level.random.nextFloat()) * 0.8f);
            held.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Nullable
    private static ItemInteractionResult tryFeedFuel(
            BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, ItemStack held) {
        int burnTime = StoveFuelRules.resolveFuelBurnTime(held);
        if (burnTime <= 0) {
            return null;
        }
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return null;
        }
        int current = StoveSmolderProperty.isLit(state)
                ? StoveFuelTracker.getRemainingTicks(serverLevel, pos)
                : 0;
        boolean forceOverflow = !(player instanceof FakePlayer);
        StoveFuelRules.FuelInsertResult result = StoveFuelRules.tryAddFuel(current, burnTime, forceOverflow);
        if (!result.accepted()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        StoveFuelTracker.setRemainingTicks(serverLevel, pos, result.newRemainingTicks());
        if (!StoveSmolderProperty.isLit(state)) {
            serverLevel.setBlockAndUpdate(pos, StoveSmolderProperty.toLit(state));
        }

        if (!player.isCreative()) {
            ItemStack remainder = held.getCraftingRemainingItem();
            held.shrink(1);
            if (!remainder.isEmpty()) {
                if (held.isEmpty()) {
                    player.setItemInHand(hand, remainder);
                } else if (!player.getInventory().add(remainder)) {
                    player.drop(remainder, false);
                }
            }
        }

        serverLevel.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS,
                0.5f, 0.9f + serverLevel.random.nextFloat() * 0.3f);
        serverLevel.sendParticles(ParticleTypes.FLAME,
                pos.getX() + 0.5, pos.getY() + 0.85, pos.getZ() + 0.5,
                8, 0.25, 0.15, 0.25, 0.02);
        serverLevel.sendParticles(ParticleTypes.SMOKE,
                pos.getX() + 0.5, pos.getY() + 0.95, pos.getZ() + 0.5,
                5, 0.2, 0.1, 0.2, 0.02);
        return ItemInteractionResult.SUCCESS;
    }

    private static void cleanOiledKitchenShovel(ItemStack stack) {
        if (!KITCHEN_SHOVEL_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
            return;
        }
        ensureKitchenShovelMethods(stack.getItem().getClass().getClassLoader());
        if (kitchenShovelHasOil == null || kitchenShovelSetHasOil == null) {
            return;
        }
        try {
            if (Boolean.TRUE.equals(kitchenShovelHasOil.invoke(null, stack))) {
                kitchenShovelSetHasOil.invoke(null, stack, false);
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void ensureKitchenShovelMethods(ClassLoader loader) {
        if (kitchenShovelLookupDone) {
            return;
        }
        synchronized (StoveInteractionHelper.class) {
            if (kitchenShovelLookupDone) {
                return;
            }
            try {
                Class<?> clazz = Class.forName(KITCHEN_SHOVEL_CLASS, false, loader);
                kitchenShovelHasOil = clazz.getMethod("hasOil", ItemStack.class);
                kitchenShovelSetHasOil = clazz.getMethod("setHasOil", ItemStack.class, boolean.class);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                kitchenShovelHasOil = null;
                kitchenShovelSetHasOil = null;
            } finally {
                kitchenShovelLookupDone = true;
            }
        }
    }

    private StoveInteractionHelper() {
    }
}
