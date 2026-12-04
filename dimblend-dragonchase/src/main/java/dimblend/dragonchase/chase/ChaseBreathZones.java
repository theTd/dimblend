package dimblend.dragonchase.chase;

import dimblend.api.TrainBrakeService;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;

/**
 * §3.4: after a breath animation the track carries a lingering breath cloud about 40 blocks long.
 * It is a plain world AABB plus particles, not an entity: a Sable sub-level never calls block or
 * entity callbacks while it moves, so the only reliable crossing test is the sub-level's world box
 * against the zone each tick (the same reason {@code WarpGateSableCrossing} is a sweep).
 *
 * <p><b>Two geometries, two jobs.</b> The brake latch keeps the original car-sized box
 * ({@link ChaseMath#BREATH_HALF_WIDTH}, {@link ChaseMath#BREATH_MIN_Y}..{@link
 * ChaseMath#BREATH_MAX_Y}), because widening it would brake neighbouring cars beside the corridor.
 * The particles get their own geometry: a thin vertical curtain across the tunnel at the zone's
 * leading edge ({@code minX}, the end the train reaches first, so the visible wall stands exactly
 * where the latch fires), clamped row by row to the carved octagon
 * ({@link ChaseMath#inBreathCurtain}) instead of the nominal {@code z +-16, y 64..96}, which would
 * waste roughly two thirds of the cloud inside solid rock.
 *
 * <p>Zones accumulate: every breath adds one, and each survives until its own car crosses it. The
 * first target-consist car whose box enters a zone latches the ender brake on its consist and
 * that zone disappears, whether or not the service is installed (the latch call returns false
 * without an implementation; the requirement's outcome is "the zone is consumed"). The nest is
 * skipped: it flies ahead of the train and must never eat its own dragon's cloud.
 *
 * <p><b>The consumed wall keeps standing (§3.4, batch 1204).</b> The trigger box is combat, but
 * the wall's world plane ({@code zone.minX}) is where the train actually crossed. When the latch
 * really fired and the service reports a non-zero generation token, the zone is also handed to
 * {@link HeldBreathCurtains} at that same plane with the same octagon cross-section: the particles
 * keep falling (at double density) until the brake is released, without any second trigger.
 *
 * <p>Particles are sent per player with {@code overrideLimiter = true}, so the cloud stays visible
 * out to 512 blocks instead of being culled at vanilla's 32-block particle range.
 */
final class ChaseBreathZones {
    /** Horizontal reach of the curtain's own particles (the client's far-particle limit is 512). */
    static final double PARTICLE_RADIUS = 256.0D;

    static void tick(ServerLevel level, DragonChaseSavedData data, List<ChaseTrackScan.Car> consist,
            Set<UUID> participants) {
        if (data.breathZones.isEmpty()) {
            return;
        }
        Iterator<DragonChaseSavedData.BreathZone> iterator = data.breathZones.iterator();
        while (iterator.hasNext()) {
            DragonChaseSavedData.BreathZone breath = iterator.next();
            emitCurtain(level, breath.minX(), participants);
            AABB trigger = new AABB(breath.minX(), ChaseMath.BREATH_MIN_Y, -ChaseMath.BREATH_HALF_WIDTH,
                    breath.maxX(), ChaseMath.BREATH_MAX_Y, ChaseMath.BREATH_HALF_WIDTH);
            for (ChaseTrackScan.Car car : consist) {
                if (car.id().equals(data.nestId) || ChaseTrackScan.isIdleDepotCar(level, car.id())) {
                    continue;
                }
                if (!trigger.intersects(car.box())) {
                    continue;
                }
                // §3.4 batch 1204: the latch must land BEFORE the combat zone is consumed; only a
                // real latch with a live generation may leave a visual wall behind. A false return
                // (service absent, consist not found) or a 0 token keeps today's "consume and stop".
                boolean latched = TrainBrakeService.get().latch(level, car.id());
                iterator.remove();
                data.setDirty();
                if (latched) {
                    HeldBreathCurtains.register(level, breath.minX(), car.id(),
                            TrainBrakeService.get().enderBrakeToken(level, car.id()));
                }
                break;
            }
        }
    }

    /** Lays one more zone from the breath callback's segment. */
    static void place(DragonChaseSavedData data, double fromX, double toX) {
        data.breathZones.add(new DragonChaseSavedData.BreathZone(fromX, toX));
        data.setDirty();
    }

    /**
     * One tick of the curtain at {@code planeX}: sample block cells of the carved cross-section
     * (random {@code dz}/{@code dy} inside the octagon, rejected otherwise) and jitter inside the
     * chosen cell, so coverage follows the tunnel silhouette instead of filling a rectangle whose
     * corners sit in stone.
     */
    private static void emitCurtain(ServerLevel level, double planeX, Set<UUID> participants) {
        RandomSource random = level.random;
        int dzSpan = (int) ChaseMath.BREATH_VISUAL_HALF_WIDTH; // cells -9..+9
        int dySpan = (int) (ChaseMath.BREATH_VISUAL_MAX_Y - ChaseMath.BREATH_VISUAL_MIN_Y) + 1; // cells 0..17
        for (ServerPlayer player : level.players()) {
            if (!participants.contains(player.getUUID())
                    || !ChaseMath.withinRadius(player.getX(), player.getZ(), planeX, 0.0D, PARTICLE_RADIUS)) {
                continue;
            }
            int emitted = 0;
            for (int attempt = 0; attempt < ChaseMath.BREATH_VISUAL_PARTICLES_PER_TICK * 3
                    && emitted < ChaseMath.BREATH_VISUAL_PARTICLES_PER_TICK; attempt++) {
                int dz = random.nextInt(dzSpan * 2 + 1) - dzSpan;
                int dy = random.nextInt(dySpan);
                if (!ChaseMath.inBreathCurtain(dz, dy)) {
                    continue;
                }
                double x = planeX + (random.nextDouble() * 2.0D - 1.0D) * ChaseMath.BREATH_VISUAL_HALF_THICKNESS;
                double y = ChaseMath.BREATH_VISUAL_MIN_Y + dy + random.nextDouble();
                double z = dz + random.nextDouble();
                level.sendParticles(player, ParticleTypes.DRAGON_BREATH, true, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
                emitted++;
            }
        }
    }

    private ChaseBreathZones() {
    }
}
