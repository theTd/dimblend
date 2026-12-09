package dimblend.experience.compat.cdg;

import com.jesz.createdieselgenerators.content.canister.CanisterBlockEntity;
import dimblend.experience.DimBlend;
import dimblend.experience.ignition.IgnitionRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import javax.annotation.Nullable;

public final class ExplosiveCanisters {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, DimBlend.MODID);
    public static final DeferredHolder<EntityType<?>, EntityType<PrimedCanisterEntity>> PRIMED_CANISTER =
            ENTITIES.register("primed_canister", () -> EntityType.Builder.of(PrimedCanisterEntity::new, MobCategory.MISC)
                    .sized(0.98F, 0.98F).eyeHeight(0.15F).fireImmune().clientTrackingRange(10).updateInterval(10)
                    .build("dimblend_experience:primed_canister"));

    private ExplosiveCanisters() {}

    public static float radiusAt(Level level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof CanisterBlockEntity canister)) {
            return 0.0F;
        }
        var tank = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, canister.getBlockState(), canister, null);
        FluidStack fluid = tank == null ? FluidStack.EMPTY : tank.getFluidInTank(0);
        return fluid.isEmpty() ? 0.0F : IgnitionRules.explosionRadius(
                fluid.getAmount(), LighterParity.Cdg.fuelType(level.registryAccess(), fluid).burnerStrength());
    }

    public static boolean prime(ServerLevel level, BlockPos pos, BlockState state, float radius,
                                @Nullable LivingEntity igniter, boolean chain) {
        if (radius <= 0.0F || level.getBlockState(pos) != state) {
            return false;
        }
        int fuse = chain ? IgnitionRules.chainFuse(radius, 10 + level.random.nextInt(20)) : IgnitionRules.directFuse(radius);
        var canister = new PrimedCanisterEntity(PRIMED_CANISTER.get(), level);
        canister.prime(pos, state, radius, fuse, igniter);
        if (!level.addFreshEntity(canister)) {
            return false;
        }
        if (level.getBlockState(pos) != state || !level.setBlock(pos, state.getFluidState().createLegacyBlock(), 11)) {
            canister.discard();
            return false;
        }
        if (!chain) {
            level.playSound(null, canister.getX(), canister.getY(), canister.getZ(),
                    SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 1.0F, 1.0F);
            level.gameEvent(igniter, GameEvent.PRIME_FUSE, pos);
        }
        return true;
    }
}
