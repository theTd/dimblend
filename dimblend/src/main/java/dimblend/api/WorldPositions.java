package dimblend.api;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * One coordinate bridge for every caller that has to know whether a position is already in world
 * space or still parked in a Sable sub-level's plot.
 *
 * <p><b>Why this exists.</b> A Sable sub-level keeps its blocks in a plot grid far outside the
 * normal coordinate range and only its bounding box moves through the parent level. A player
 * standing on a deck therefore holds a plot-space position, while a player standing on the ground
 * next to it already holds a world-space one. Projecting every position unconditionally would
 * multiply the grounded one through a pose it never belonged to; not projecting would leave the
 * deck passenger's scan window a few tens of millions of blocks away from their train. The
 * companion answers the per-position question ("which plot contains this position?"), so callers
 * ask it instead of guessing from an entity's tracking state.
 *
 * <p><b>Safe to call anywhere.</b> The Sable companion API ({@code dev.ryanhcode.sable.companion})
 * is jar-in-jar'd into this mod, so its classes are always present: without Sable installed the
 * service loader binds {@code DefaultSableCompanion}, whose projection is the identity. That is
 * also the answer for a dedicated server with no sub-levels and for a position outside any plot.
 * A {@code null} level or position is returned unchanged rather than throwing, because callers are
 * per-tick sweeps that must not fail on a transient state.
 *
 * <p><b>Server and client.</b> The implementation reads {@code Level} through the companion's
 * {@code logicalPose()} on the server and the player-visible pose on the client; this class itself
 * must never reference a client-only type, so the same bridge can be linked from common code and
 * from a dedicated server.
 */
public final class WorldPositions {
    private static final Logger LOGGER = LogUtils.getLogger();

    private WorldPositions() {
    }

    /**
     * Projects {@code position} out of whichever Sable sub-level plot contains it.
     *
     * <p>A position that no plot contains — a grounded player, a block position in the parent
     * level, or any position while Sable is absent — is returned unchanged. Callers may treat the
     * result as the world-space position for distance, region and chunk-window decisions.
     *
     * @param level    the parent level the position lives in (may be {@code null}); the caller's
     *                 own dimension, never a guessed one
     * @param position the raw position to project, usually an entity's {@code position()}
     * @return the world-space position; the same instance when nothing had to be projected
     */
    public static Vec3 projectToWorld(Level level, Vec3 position) {
        if (level == null || position == null) {
            return position;
        }
        try {
            return SableCompanion.INSTANCE.projectOutOfSubLevel(level, position);
        } catch (RuntimeException failure) {
            // A sub-level that is mid-assembly or already removed must not break the caller's
            // per-tick sweep. The raw position is what the no-Sable fallback would have returned;
            // debug keeps this diagnosable without spamming a production log.
            LOGGER.debug("Sable projection failed for {}: {}", position, failure.toString());
            return position;
        }
    }
}
