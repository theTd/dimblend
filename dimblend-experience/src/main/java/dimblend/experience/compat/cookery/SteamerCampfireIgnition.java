package dimblend.experience.compat.cookery;

import dimblend.experience.compat.cdg.LighterParity;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ignition parity for the steamer campfire: same igniters, sounds, durability/item consumption and
 * slime-ball callback as cookery stoves ({@code StoveBlockMixin} + {@code CookeryStoveLighterMixin}),
 * but igniting enters the smoldering state ({@code lit=false, smoldering=true}) exactly like stoves.
 */
public final class SteamerCampfireIgnition {

    public static final TagKey<Item> LIT_STOVE_TAG = TagKey.create(
            Registries.ITEM, ResourceLocation.parse("kaleidoscope_cookery:lit_stove"));

    public static boolean isIgniter(ItemStack held, Level level) {
        if (held == null || held.isEmpty()) {
            return false;
        }
        if (StoveSlimeIgnition.isSlimeIgniter(held)) {
            return true;
        }
        if (LighterParity.isLighter(held)) {
            return LighterParity.isLitLighter(held, level);
        }
        return held.is(LIT_STOVE_TAG) || held.is(Items.FLINT_AND_STEEL) || held.is(Items.FIRE_CHARGE);
    }

    /**
     * Ignites an extinguished (not smoldering) steamer campfire into the smoldering state.
     * Returns {@code null} when the block is already active or the held item is not an igniter.
     */
    @Nullable
    public static ItemInteractionResult tryIgnite(
            BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand) {
        if (!state.hasProperty(SteamerCampfireBlock.LIT) || !state.hasProperty(SteamerCampfireBlock.SMOLDERING)) {
            return null;
        }
        if (StoveSmolderProperty.isLit(state) || StoveSmolderProperty.isSmoldering(state)) {
            return null;
        }
        ItemStack held = player.getItemInHand(hand);
        if (!isIgniter(held, level)) {
            return null;
        }
        if (!level.isClientSide) {
            boolean isSlime = StoveSlimeIgnition.isSlimeIgniter(held);
            boolean isFireCharge = held.is(Items.FIRE_CHARGE);
            if (LighterParity.isLighter(held)) {
                level.playSound(null, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS,
                        1.0F, level.getRandom().nextFloat() * 0.4F + 0.8F);
                LighterParity.consumeIgniteFuel(held, level, player);
            } else if (isFireCharge || isSlime) {
                level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS,
                        1.0F, level.getRandom().nextFloat() * 0.4F + 0.8F);
                if (!player.hasInfiniteMaterials()) {
                    held.shrink(1);
                }
            } else {
                level.playSound(null, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS,
                        1.0F, level.getRandom().nextFloat() * 0.4F + 0.8F);
                held.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
            }
            boolean success = level.setBlockAndUpdate(pos, StoveSmolderProperty.toSmoldering(state));
            if (success && isSlime) {
                StoveSlimeIgnition.onSlimeIgnited(player);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    private SteamerCampfireIgnition() {
    }
}