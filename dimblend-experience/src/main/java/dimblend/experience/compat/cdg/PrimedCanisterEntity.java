package dimblend.experience.compat.cdg;

import dimblend.experience.ignition.IgnitionRules;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.EventHooks;

import javax.annotation.Nullable;

public final class PrimedCanisterEntity extends PrimedTnt {
    private float explosionRadius = 4.0F;
    @Nullable
    private LivingEntity igniter;

    public PrimedCanisterEntity(EntityType<? extends PrimedTnt> type, Level level) {
        super(type, level);
    }

    void prime(BlockPos pos, BlockState state, float radius, int fuse, @Nullable LivingEntity igniter) {
        double x = pos.getX() + 0.5D;
        double y = pos.getY();
        double z = pos.getZ() + 0.5D;
        setPos(x, y, z);
        double angle = level().random.nextDouble() * 2.0D * Math.PI;
        setDeltaMovement(-Math.sin(angle) * 0.02D, 0.2D, -Math.cos(angle) * 0.02D);
        xo = x;
        yo = y;
        zo = z;
        setBlockState(state);
        setFuse(fuse);
        this.explosionRadius = radius;
        this.igniter = igniter;
    }

    @Override
    @Nullable
    public LivingEntity getOwner() {
        return igniter;
    }

    @Override
    public void restoreFrom(Entity other) {
        super.restoreFrom(other);
        if (other instanceof PrimedCanisterEntity canister) {
            igniter = canister.igniter;
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("ExplosionRadius", explosionRadius);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("ExplosionRadius")) {
            float radius = tag.getFloat("ExplosionRadius");
            if (Float.isFinite(radius)) {
                explosionRadius = Math.clamp(radius, IgnitionRules.MIN_EXPLOSION_RADIUS,
                        IgnitionRules.MAX_EXPLOSION_RADIUS);
            }
        }
    }

    @Override
    protected void explode() {
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        double x = getX();
        double y = getY(0.0625D);
        double z = getZ();
        // DESTROY omits EXPLOSION_RADIUS from the block loot context, disabling explosion decay.
        Explosion explosion = new Explosion(level, this, x, y, z, explosionRadius,
                false, Explosion.BlockInteraction.DESTROY);
        if (EventHooks.onExplosionStart(level, explosion)) {
            return;
        }
        explosion.explode();
        explosion.finalizeExplosion(true);
        for (var player : level.players()) {
            if (player.distanceToSqr(x, y, z) < 4096.0D) {
                player.connection.send(new ClientboundExplodePacket(x, y, z, explosionRadius,
                        explosion.getToBlow(), explosion.getHitPlayers().get(player), explosion.getBlockInteraction(),
                        explosion.getSmallExplosionParticles(), explosion.getLargeExplosionParticles(), explosion.getExplosionSound()));
            }
        }
    }
}
