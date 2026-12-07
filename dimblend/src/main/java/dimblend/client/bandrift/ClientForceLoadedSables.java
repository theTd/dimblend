package dimblend.client.bandrift;

import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;

/**
 * The client's copy of "which Sable sub-levels the server is force-loading", fed by
 * {@code ForceLoadedSablePayload} every 10–20 ticks.
 *
 * <p><b>Why this exists.</b> The D2 Sable trigger must open a doorway on a train that is
 * <em>approaching</em> the seam — possibly 80 blocks away and nowhere near the player's own
 * camera. {@code SableCompanion#getTrackingOrVehicleSubLevel} only answers for the carriage the
 * player stands on, and the client cannot ask the server per frame. The server already knows the
 * truth (it force-loads every sub-level that is moving or occupied) and pushes the UUID set.</p>
 *
 * <p><b>Why UUIDs and not boxes.</h2> {@code ClientSubLevel#boundingBox()} is the swept box Sable
 * maintains for every client sub-level, updated each tick with the interpolated pose. Sending boxes
 * from the server would be a tick of motion stale and would have to be extrapolated; sending ids
 * lets the renderer read the box the client is actually drawing, which is the same box that
 * decided the train's last screen position.</p>
 *
 * <p><b>Reset.</b> The set belongs to one connection: {@code BandRiftRenderer#reset} clears it on
 * logout and level unload, so a re-join never opens a doorway on a train from the previous world.
 * A sub-level that unloads or dies between two syncs simply fails the {@code getSubLevel} lookup
 * and disappears from the window until the next packet (≤ 20 ticks), which is far faster than the
 * 88-block spring can close.</p>
 *
 * <p>Every Sable type is quarantined in {@link SableLookup} (loaded on first use, behind the
 * {@code ModList} check) so a pack without Sable never links this class's Sable paths.</p>
 */
public final class ClientForceLoadedSables {

    /**
     * One force-loaded sub-level's box, in world coordinates.
     *
     * @param id      stable identity fingerprint of the sub-level UUID, used to notice "a different
     *                train took over the window" without keeping the UUID in the renderer
     * @param minX    swept box minimum X
     * @param maxX    swept box maximum X
     * @param centerY box centre Y: the doorway's vertical centre
     * @param centerZ box centre Z: the doorway's lateral centre
     */
    public record Box(long id, double minX, double maxX, double centerY, double centerZ) {
        /**
         * This box's doorway, centred exactly on the box (no track snapping): a train on a curve
         * or stopped off the corridor centre line must still open its hole where it actually is.
         *
         * @param open  the spring's opening factor for the window the box is in
         * @param scale aperture scale of that window (both Sable profiles are full size)
         */
        VolumetricRiftMath.Aperture aperture(double open, double scale) {
            return new VolumetricRiftMath.Aperture(centerY, centerZ, open, scale);
        }

        /** Box centre X, for the approach-speed derivative. */
        public double centerX() {
            return (this.minX + this.maxX) * 0.5;
        }

        /** Empty space between this box and the restored wall column {@code [slabX, slabX+1]}. */
        public double gapToWall(int slabX) {
            double wallMin = slabX;
            double wallMax = slabX + 1.0;
            if (this.maxX < wallMin) {
                return wallMin - this.maxX;
            }
            if (this.minX > wallMax) {
                return this.minX - wallMax;
            }
            return 0.0;
        }
    }

    private static volatile List<UUID> ids = List.of();

    private ClientForceLoadedSables() {
    }

    /** Client thread, from the payload handler: replaces the whole set. */
    public static void apply(List<UUID> forceLoaded) {
        ids = forceLoaded == null ? List.of() : List.copyOf(forceLoaded);
    }

    /** Dropped on logout / level unload so stale ids never match. */
    public static void reset() {
        ids = List.of();
    }

    /** How many sub-levels the last packet listed (for {@code /dimblendrift diag}). */
    public static int size() {
        return ids.size();
    }

    /**
     * The closest force-loaded box to the wall column, or {@code null} when none is within
     * {@code maxDistance} (or Sable is absent, or no packet has arrived yet).
     */
    @Nullable
    public static Box nearest(@Nullable ClientLevel level, int slabX, double maxDistance) {
        List<UUID> snapshot = ids;
        if (snapshot.isEmpty() || level == null) {
            return null;
        }
        if (!ModList.get().isLoaded("sable")) {
            return null;
        }
        return SableLookup.nearest(level, snapshot, slabX, maxDistance);
    }

    /** The only place Sable types are named, so the class only links when Sable is installed. */
    private static final class SableLookup {

        private SableLookup() {
        }

        @Nullable
        static Box nearest(ClientLevel level, List<UUID> forceLoaded, int slabX, double maxDistance) {
            ClientSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                return null;
            }
            Box best = null;
            double bestGap = maxDistance;
            for (UUID uuid : forceLoaded) {
                // SubLevelContainer#getSubLevel(UUID) returns SubLevel, not ClientSubLevel; the swept
                // bounding box the client draws with lives on the base class, so no cast is needed.
                SubLevel subLevel = container.getSubLevel(uuid);
                if (subLevel == null || subLevel.isRemoved()) {
                    continue;
                }
                AABB bounds = subLevel.boundingBox().toMojang();
                Box candidate = new Box(
                        uuid.getMostSignificantBits() ^ uuid.getLeastSignificantBits(),
                        bounds.minX, bounds.maxX,
                        (bounds.minY + bounds.maxY) * 0.5,
                        (bounds.minZ + bounds.maxZ) * 0.5);
                double gap = candidate.gapToWall(slabX);
                if (gap <= bestGap) {
                    bestGap = gap;
                    best = candidate;
                }
            }
            return best;
        }
    }
}
