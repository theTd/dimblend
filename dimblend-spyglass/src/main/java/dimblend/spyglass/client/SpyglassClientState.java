package dimblend.spyglass.client;

import dimblend.api.RegionLanes;
import dimblend.api.WorldPositions;
import dimblend.spyglass.DimBlendSpyglass;
import dimblend.spyglass.net.SpyglassBusyHandlers;
import dimblend.spyglass.net.SpyglassOtherMarksPayload;
import dimblend.spyglass.net.SpyglassSetMarkPayload;
import dimblend.spyglass.net.SpyglassSnapshotPayload;
import dimblend.spyglass.structure.SpyglassDistance;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * Latest structure snapshot for the current client level.
 *
 * <p>Fed from {@link dimblend.spyglass.net.SpyglassSnapshotHandlers} — common code never references
 * this class; {@link SpyglassClientSetup} installs {@link #apply} on the client. The server sends a
 * padded outer edge (see {@link dimblend.spyglass.structure.SpyglassDistance#withinSnapshotOuterEdge});
 * this class filters it down to the {@code <= 1024} outer edge around the player's <b>live</b>
 * position on every frame.
 *
 * <p>There is no inner edge: approaching a structure never hides its {@code ?}/{@code !} glyph.
 * {@link SpyglassRevealState} still gates drawing: while the eye is blind or in darkness, the ring
 * is empty and nothing is drawn.
 *
 * <p>All positions here are <b>world</b> positions: {@link WorldPositions#projectToWorld} is called
 * once per frame, so a player riding a Sable sub-level is measured from the world point the plot is
 * posed at, the same point the server's snapshot was built around.
 */
@EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
public final class SpyglassClientState {
    private static ResourceLocation dimension;
    private static long sequence;
    private static List<StructureOutline> structures = List.of();
    private static final Set<StructureKey> otherMarks = new HashSet<>();
    private static ClientLevel otherMarksLevel;
    /** Last nonempty selection sent on this connection. */
    private static SpyglassSetMarkPayload publishedMark;
    /** Memo of the last {@link #currentStructures()} filter; the mark publisher uses it per frame. */
    private static long memoFrame = Long.MIN_VALUE;
    private static List<StructureOutline> memoSnapshot = List.of();
    private static double memoPlayerX;
    private static double memoPlayerZ;
    private static boolean memoRevealEnabled;
    /** Region width the memo was built with; a sync/change of the band size must re-filter. */
    private static int memoBandSize;
    private static List<StructureOutline> memoStructures = List.of();

    public static void apply(SpyglassSnapshotPayload payload) {
        DimBlendSpyglass.LOGGER.debug("Spyglass snapshot received dimension={} structures={} sequence={}",
                payload.dimension(), payload.structures().size(), payload.sequence());
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            clear();
            return;
        }

        ResourceLocation currentDimension = minecraft.level.dimension().location();
        if (dimension != null && !dimension.equals(currentDimension)) {
            clear();
        }
        if (!currentDimension.equals(payload.dimension())) {
            return;
        }
        if (dimension != null && payload.sequence() <= sequence) {
            return;
        }

        dimension = currentDimension;
        sequence = payload.sequence();
        structures = payload.structures();
    }

    static void applyOtherMarks(SpyglassOtherMarksPayload payload) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().equals(payload.dimension())) {
            return;
        }
        if (!payload.append()) {
            otherMarks.clear();
            otherMarksLevel = level;
        }
        if (otherMarksLevel == level) {
            otherMarks.addAll(payload.keys());
        }
    }

    static boolean markedByAnotherPlayer(ClientLevel level, StructureKey key) {
        return level != null && otherMarksLevel == level && otherMarks.contains(key);
    }

    /** Selection metadata can change as outlines refresh. Publish only key or dimension changes. */
    static void publishSelection() {
        Minecraft minecraft = Minecraft.getInstance();
        StructureSelection.Entry selected = StructureSelection.current();
        SpyglassSetMarkPayload update;
        if (selected == null || minecraft.level == null) {
            if (publishedMark == null) {
                return;
            }
            update = new SpyglassSetMarkPayload(publishedMark.dimension(), Optional.empty());
        } else {
            ResourceKey<Level> currentDimension = minecraft.level.dimension();
            if (publishedMark != null && publishedMark.dimension().equals(currentDimension)
                    && publishedMark.key().orElseThrow().equals(selected.key())) {
                return;
            }
            update = new SpyglassSetMarkPayload(currentDimension, Optional.of(selected.key()));
        }
        ClientPacketListener connection = minecraft.getConnection();
        if (connection == null || !connection.getConnection().isConnected()
                || !NetworkRegistry.hasChannel(connection, SpyglassSetMarkPayload.TYPE.id())) {
            return;
        }
        PacketDistributor.sendToServer(update);
        publishedMark = update.key().isPresent() ? update : null;
    }

    /**
     * Structures inside the {@code <= 1024} outer edge of the player's live position and reveal
     * distance, for the current frame. A structure is eligible when its union-bounds center is at
     * most {@link SpyglassDistance#MAX_BLOCKS} away; there is no inner edge, so a structure the
     * player approaches (even to {@code 0} blocks) keeps its {@code ?}/{@code !} glyph. Callers
     * must gate on {@link SpyglassScopeGate#isScoping} themselves.
     *
     * <p>The mark publisher needs this list every frame, so the result is memoized on the frame
     * stamp, the snapshot identity, the live player position and the reveal distance.
     */
    public static List<StructureOutline> currentStructures() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            clear();
            return List.of();
        }
        ResourceLocation currentDimension = minecraft.level.dimension().location();
        if (dimension == null) {
            // No snapshot for this level yet (first frames after joining). Do not clear every frame:
            // that would also reset the "last sent" memo before the first snapshot arrives.
            return List.of();
        }
        if (!dimension.equals(currentDimension)) {
            clear();
            return List.of();
        }

        boolean revealEnabled = SpyglassRevealState.isEnabled();
        // One projection for this frame: the ring, the region lane and the selection guard all
        // measure from the same world point, which is what the server built the snapshot around. On
        // a Sable sub-level {@code player.getX()} is a plot coordinate and would put the whole ring
        // in the wrong place.
        Vec3 world = worldPosition(minecraft.level, minecraft.player.position());
        double playerX = world.x;
        double playerZ = world.z;
        int bandSize = RegionLanes.regionBandSize(minecraft.level);
        long frame = minecraft.getFrameTimeNs();
        if (frame == memoFrame
                && structures == memoSnapshot
                && playerX == memoPlayerX
                && playerZ == memoPlayerZ
                && bandSize == memoBandSize
                && revealEnabled == memoRevealEnabled) {
            return memoStructures;
        }
        List<StructureOutline> visible;
        if (!revealEnabled) {
            // The eye is blind or in darkness: the ring would claim to show what the player cannot
            // perceive, so nothing is drawn.
            visible = List.of();
        } else {
            int playerBlockX = Mth.floor(playerX);
            visible = structures.stream()
                    .filter(structure -> SpyglassDistance.withinOuterEdge(
                            SpyglassDistance.horizontal(playerX, playerZ, structure)))
                    // Region rule, mirrored from the server: an outline from another rotating lane
                    // names a place the player cannot reach without the world rotating under them,
                    // so it must not be drawn as if it were nearby. Outside the rotating dimension
                    // the band size is 0 and this filter is the identity.
                    .filter(structure -> bandSize <= 0
                            || RegionLanes.sameRegion(
                                    bandSize,
                                    Mth.floor(structure.bounds().centerX()),
                                    playerBlockX))
                    .toList();
        }
        memoFrame = frame;
        memoSnapshot = structures;
        memoPlayerX = playerX;
        memoPlayerZ = playerZ;
        memoBandSize = bandSize;
        memoRevealEnabled = revealEnabled;
        memoStructures = visible;
        return visible;
    }

    public static void clear() {
        dimension = null;
        sequence = 0L;
        structures = List.of();
        otherMarks.clear();
        otherMarksLevel = null;
        memoFrame = Long.MIN_VALUE;
        memoSnapshot = List.of();
        memoStructures = List.of();
        memoRevealEnabled = false;
        // A scan flag belongs to the level it was requested for; never let the measuring line survive
        // a dimension change or a disconnect.
        SpyglassBusyHandlers.reset();
        // A selection belongs to the level it was made in: never let it point into another dimension,
        // and never let a held mouse button survive a disconnect as an armed latch.
        StructureSelection.clear();
        publishSelection();
        MarkFrame.publish(null);
        MarkScreenFrame.reset();
        StructureMarkInput.reset();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        publishedMark = null;
        clear();
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        // The integrated server also posts Unload for its own levels, on the server thread, typically
        // after the client already dropped its level (minecraft.level == null); those must not touch
        // the client caches.
        if (!event.getLevel().isClientSide()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || event.getLevel() == minecraft.level) {
            clear();
        }
    }

    /** Size of the accepted snapshot, for the client pipeline DEBUG line. */
    static int snapshotSize() {
        return structures.size();
    }

    /**
     * The one client-side projection, shared by the snapshot filter, the mark publisher and the
     * click guard.
     *
     * <p>{@link WorldPositions} maps a Sable sub-level ("plot") position to the world point its
     * plot is posed at and returns the input untouched for an ordinary entity; a non-finite result
     * would poison every distance, so it falls back to the raw position.
     */
    static Vec3 worldPosition(@Nullable Level level, Vec3 position) {
        if (level == null) {
            return position;
        }
        Vec3 projected = WorldPositions.projectToWorld(level, position);
        if (projected == null
                || !Double.isFinite(projected.x)
                || !Double.isFinite(projected.y)
                || !Double.isFinite(projected.z)) {
            return position;
        }
        return projected;
    }

    private SpyglassClientState() {
    }
}
