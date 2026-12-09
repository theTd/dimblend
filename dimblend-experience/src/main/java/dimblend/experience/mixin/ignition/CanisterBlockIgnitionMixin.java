package dimblend.experience.mixin.ignition;

import com.jesz.createdieselgenerators.content.canister.CanisterBlock;
import dimblend.experience.compat.cdg.ExplosiveCanisters;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

import javax.annotation.Nullable;

@Mixin(value = CanisterBlock.class, remap = false)
abstract class CanisterBlockIgnitionMixin extends Block {
    private CanisterBlockIgnitionMixin(Properties properties) {
        super(properties);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        boolean flint = stack.is(Items.FLINT_AND_STEEL);
        boolean charge = stack.is(Items.FIRE_CHARGE);
        if (flint || charge || LighterParity.isLitLighter(stack, level)) {
            float radius = ExplosiveCanisters.radiusAt(level, pos);
            if (radius > 0.0F) {
                if (level instanceof ServerLevel serverLevel) {
                    if (!ExplosiveCanisters.prime(serverLevel, pos, state, radius, player, false)) {
                        return ItemInteractionResult.FAIL;
                    }
                    if (flint) {
                        stack.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
                    } else if (charge) {
                        stack.consume(1, player);
                    } else {
                        LighterParity.consumeIgniteFuel(stack, level, player);
                    }
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide());
            }
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
        return level instanceof Level world && ExplosiveCanisters.radiusAt(world, pos) > 0.0F ? 5 : 0;
    }

    @Override
    public void onCaughtFire(BlockState state, Level level, BlockPos pos,
            @Nullable Direction face, @Nullable LivingEntity igniter) {
        if (level instanceof ServerLevel serverLevel) {
            ExplosiveCanisters.prime(serverLevel, pos, state, ExplosiveCanisters.radiusAt(level, pos), igniter, false);
        }
    }

    @Override
    protected void onProjectileHit(Level level, BlockState state, BlockHitResult hit, Projectile projectile) {
        BlockPos pos = hit.getBlockPos();
        if (projectile.isOnFire() && projectile.mayInteract(level, pos)) {
            LivingEntity igniter = projectile.getOwner() instanceof LivingEntity owner ? owner : null;
            onCaughtFire(state, level, pos, hit.getDirection(), igniter);
        }
    }

    @Override
    public boolean canDropFromExplosion(BlockState state, BlockGetter level, BlockPos pos, Explosion explosion) {
        // Vanilla asks for loot before it calls onBlockExploded. A priming canister cannot also drop itself.
        return !(level instanceof ServerLevel serverLevel && ExplosiveCanisters.radiusAt(serverLevel, pos) > 0.0F)
                && super.canDropFromExplosion(state, level, pos, explosion);
    }

    @Override
    public void onBlockExploded(BlockState state, Level level, BlockPos pos, Explosion explosion) {
        if (level instanceof ServerLevel serverLevel && ExplosiveCanisters.prime(serverLevel, pos, state,
                ExplosiveCanisters.radiusAt(level, pos), explosion.getIndirectSourceEntity(), true)) {
            return;
        }
        super.onBlockExploded(state, level, pos, explosion);
    }
}
