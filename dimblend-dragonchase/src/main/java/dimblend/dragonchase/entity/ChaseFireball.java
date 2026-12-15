package dimblend.dragonchase.entity;

import dimblend.dragonchase.DragonChaseRegistries;
import dimblend.dragonchase.carriage.CarEffects;
import dimblend.dragonchase.chase.ChaseWorldCrystals;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.DragonFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The chase dragon's breath shot (requirements.md §3.4).
 *
 * <p>Reuses vanilla {@code DragonFireball} so the vanilla fireball renderer and texture apply
 * (registered by {@code DragonChaseClient}), but none of its behaviour: the projectile flies a
 * straight line and lands <em>exactly</em> on the target point, plays an audiovisual burst and
 * discards itself. Only the ordinary chase shot reports {@link ChaseDragonListener#onFireballImpact}.
 * Showcase shots have no gameplay effect. Crystal drops place a vanilla crystal at their target.
 * The projectiles themselves deal no damage and create no area-effect cloud
 * (vanilla's cloud is {@code DragonFireball.onHit},
 * {@code E:\misc\mcsrc-1.21.1\net\minecraft\world\entity\projectile\DragonFireball.java:31-59}).
 */
public class ChaseFireball extends DragonFireball {
    /** Flight time of one shot in ticks; the speed follows from the distance. */
    public static final int TRAVEL_TICKS = 20;

    private static final int CRYSTAL_DESCENT_TICKS = 32;

    private boolean visualOnly;
    private UUID crystalChaseId;
    private UUID chaseOwnerId;
    private Vec3 clientTarget = Vec3.ZERO;
    private int clientLerpSteps;

    private Vec3 launchPos = Vec3.ZERO;
    private Vec3 targetPos = Vec3.ZERO;
    private int travelTicks = TRAVEL_TICKS;
    private int elapsedTicks;

    public ChaseFireball(EntityType<? extends ChaseFireball> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    /** Aims the shot; must be called on the server thread before the entity is added. */
    public void launch(Vec3 from, Vec3 target, int travelTicks) {
        this.launchPos = from;
        this.targetPos = target;
        this.travelTicks = Math.max(1, travelTicks);
        this.elapsedTicks = 0;
        this.setPos(from.x, from.y, from.z);
    }

    @Override
    public void tick() {
        this.baseTick();
        if (this.level().isClientSide) {
            if (this.clientLerpSteps > 0) {
                Vec3 next = this.position().lerp(this.clientTarget, 1.0D / this.clientLerpSteps--);
                this.setPos(next.x, next.y, next.z);
            }
            this.level().addParticle(ParticleTypes.DRAGON_BREATH, this.getX(), this.getY(), this.getZ(), 0.0D, 0.0D, 0.0D);
            return;
        }
        if (this.isRemoved()) {
            return;
        }
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        if (this.crystalChaseId != null) {
            if (!ChaseWorldCrystals.isCurrentChase(level, this.crystalChaseId)) {
                this.discard();
                return;
            }
            // Covers a drop restored into a hidden section whose onAddedToLevel ran untracked.
            ChaseWorldCrystals.onCrystalDropLoaded(level, this);
        }
        if (this.elapsedTicks == 0 || this.tickCount % 10 == 0) {
            ChaseEntityTickets.keepTicking(level, this);
        }

        Entity owner = this.getOwner();
        if (!this.visualOnly && this.crystalChaseId == null) {
            // A chunk can restore the shot before the dragon's entity is available.
            if (owner == null && ChaseWorldCrystals.isCurrentChase(level, this.chaseOwnerId)) {
                return;
            }
            if (owner instanceof ChaseDragon dragon) {
                if (dragon.mode() == ChaseDragonHandle.Mode.CHASE_SHOWCASE) {
                    return;
                }
                if (!dragon.isAlive() || dragon.isEncounterPaused()) {
                    this.discard();
                    return;
                }
            }
        }
        this.elapsedTicks++;
        Vec3 next = FireballPath.positionAt(this.launchPos, this.targetPos, this.elapsedTicks, this.travelTicks);
        this.setPos(next.x, next.y, next.z);
        if (FireballPath.arrived(this.elapsedTicks, this.travelTicks)) {
            this.impact(level);
        }
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        this.clientTarget = new Vec3(x, y, z);
        this.clientLerpSteps = Math.max(1, steps);
    }

    private void impact(ServerLevel level) {
        // volume 16 = 16 * 16 = 256 blocks of server broadcast and OpenAL range: the players sit
        // 128-160+ blocks behind the impact point, where vanilla's volume 4 (64 blocks) is silent.
        this.level()
                .playSound(null, this.targetPos.x, this.targetPos.y, this.targetPos.z, SoundEvents.DRAGON_FIREBALL_EXPLODE,
                        SoundSource.HOSTILE, this.visualOnly ? 6.0F : 16.0F, 1.0F);
        CarEffects.impactBurst(level, this.targetPos);
        if (this.crystalChaseId != null) {
            ChaseWorldCrystals.land(level, this.crystalChaseId, this.targetPos);
        } else if (!this.visualOnly && this.getOwner() instanceof ChaseDragonHandle dragon) {
            ChaseDragons.listener().onFireballImpact(dragon, this.targetPos);
        }
        this.discard();
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        // Only entered after ServerLevel.addEntity accepted the entity (or a chunk load
        // inserted it); registration never happens pre-insertion in EntityJoinLevelEvent.
        if (this.crystalChaseId != null && this.level() instanceof ServerLevel level) {
            ChaseWorldCrystals.onCrystalDropLoaded(level, this);
        }
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        super.remove(reason);
        if (this.level() instanceof ServerLevel level) {
            if (!reason.shouldSave()) {
                ChaseEntityTickets.releaseChase(level, this.getUUID());
            }
            if (this.crystalChaseId != null) {
                // Chunk unload calls Entity#setRemoved(UNLOADED_TO_CHUNK) directly (final method),
                // bypassing this override; ChaseWorldCrystals prunes those via the stored instance.
                ChaseWorldCrystals.onCrystalDropRemoved(level, this.getUUID());
            }
        }
    }

    /** Never hits anything: the shot is a scripted fly-through (no damage, no cloud). */
    @Override
    protected void onHit(HitResult result) {
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    protected boolean shouldBurn() {
        return false;
    }

    /**
     * Persists the scripted trajectory: without it a shot saved with the chunk would resume at the
     * world origin after a reload instead of finishing its line to the target.
     *
     * <p>{@code public} (vanilla's override is public in
     * {@code AbstractHurtingProjectile.java:143}) so the GameTest can round-trip it directly.
     */
    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putDouble("LaunchX", this.launchPos.x);
        tag.putDouble("LaunchY", this.launchPos.y);
        tag.putDouble("LaunchZ", this.launchPos.z);
        tag.putDouble("TargetX", this.targetPos.x);
        tag.putDouble("TargetY", this.targetPos.y);
        tag.putDouble("TargetZ", this.targetPos.z);
        tag.putInt("TravelTicks", this.travelTicks);
        tag.putInt("ElapsedTicks", this.elapsedTicks);
        tag.putBoolean("VisualOnly", this.visualOnly);
        if (this.crystalChaseId != null) {
            tag.putUUID("CrystalChase", this.crystalChaseId);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.visualOnly = tag.getBoolean("VisualOnly");
        this.crystalChaseId = tag.hasUUID("CrystalChase") ? tag.getUUID("CrystalChase") : null;
        this.chaseOwnerId = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        if (tag.contains("TargetX")) {
            this.launchPos = new Vec3(tag.getDouble("LaunchX"), tag.getDouble("LaunchY"), tag.getDouble("LaunchZ"));
            this.targetPos = new Vec3(tag.getDouble("TargetX"), tag.getDouble("TargetY"), tag.getDouble("TargetZ"));
            this.travelTicks = Math.max(1, tag.getInt("TravelTicks"));
            this.elapsedTicks = Math.max(0, tag.getInt("ElapsedTicks"));
        } else {
            // Trajectory written by a build without persistence: finish harmlessly in place rather
            // than fly to the world origin.
            this.launchPos = this.position();
            this.targetPos = this.position();
            this.travelTicks = 1;
            this.elapsedTicks = 1;
        }
    }

    /** Chase/dragon id this descending crystal-drop belongs to, or null for ordinary shots. */
    public UUID crystalChaseId() {
        return this.crystalChaseId;
    }

    /** Convenience for callers that already built a fireball for {@code dragon}. */
    static ChaseFireball spawn(Level level, ChaseDragon dragon, Vec3 from, Vec3 target, int travelTicks) {
        ChaseFireball fireball = new ChaseFireball(DragonChaseRegistries.DRAGON_FIREBALL.get(), level);
        fireball.setOwner(dragon);
        fireball.chaseOwnerId = dragon.getUUID();
        fireball.launch(from, target, travelTicks);
        return fireball;
    }

    static void spawnVisual(ServerLevel level, ChaseDragon dragon, Vec3 from, Vec3 target, int travelTicks) {
        ChaseFireball fireball = spawn(level, dragon, from, target, travelTicks);
        fireball.visualOnly = true;
        addShot(level, fireball);
    }

    public static void spawnCrystalDrop(ServerLevel level, UUID dragonId, Vec3 from, Vec3 target) {
        if (dragonId == null) {
            return;
        }
        ChaseFireball fireball = new ChaseFireball(DragonChaseRegistries.DRAGON_FIREBALL.get(), level);
        fireball.crystalChaseId = dragonId;
        fireball.launch(from, target, CRYSTAL_DESCENT_TICKS);
        if (level.addFreshEntity(fireball)) {
            ChaseEntityTickets.keepTicking(level, fireball);
            ChaseWorldCrystals.onCrystalDropSpawned(level, fireball);
        }
    }

    private static void addShot(ServerLevel level, ChaseFireball fireball) {
        if (level.addFreshEntity(fireball)) {
            ChaseEntityTickets.keepTicking(level, fireball);
        }
    }
}
