package dimblend.experience.reward;

import java.util.ArrayList;
import java.util.List;

/**
 * One pass over a wagon's plot box: what stands there, and which of those blocks the dissolve
 * has to reach.
 *
 * <p><b>Plot coordinates, never world coordinates.</b> A Sable sub-level's blocks are stored in
 * a plot parked millions of blocks away. {@code car.boundingBox()} is where the wagon
 * <i>appears</i>; {@code car.getPlot().getBoundingBox()} is where its blocks <i>are</i>. This
 * class walks the second, which needs no pose transform and no ownership test: the plot box
 * already holds this sub-level's blocks and nothing else.
 *
 * <p>The reading itself is handed in as a {@link Lookup}, so the rules below are testable with
 * no game running.
 */
public final class RewardWagonPlotScan {
    /**
     * The widest box this will walk on any axis.
     *
     * <p>The wagon is 9 x 3 x 4 blocks. A box wider than this is not a wagon — it is a plot
     * that has not been bounded yet, or another sub-level entirely — and deciding "the wagon is
     * empty" from it would delete something that was never read.
     */
    public static final int MAX_SPAN = 64;

    /** What one position holds, as far as the dissolve cares. */
    public enum Fill {
        AIR,
        /**
         * A deck brick: the clean copycat slab, and nothing else.
         *
         * <p>2026-12-14: the motor wagon's lever used to be folded in here, which classified
         * <b>every</b> {@code minecraft:lever} in <b>every</b> wagon as structure. That silently
         * neutered the dissolve: any player could park a lever on a wagon's deck, strip the ore,
         * and the wagon would still read as occupied — forever, because nothing else in the wagon
         * was left to remove. The lever is only structure in the one cell the ticker writes it to,
         * on one kind of wagon; see {@link #LEVER}.
         */
        SLAB,
        /**
         * A lever: structure <b>only</b> at the motor wagon's designated socket.
         *
         * <p>{@link #fillOfId} cannot answer this, because the answer depends on where the lever
         * stands and on whether the wagon is a motor wagon at all. So the id maps to this value
         * and {@link #scan} resolves it once the bogey (the socket's origin) is known:
         * at the socket on a motor wagon → {@link #SLAB} (structure, does not keep the wagon
         * alive); anywhere else → {@link #CONTENT} (the player put it there; keep the wagon).
         */
        LEVER,
        /** A deck brick that is also broken when the wagon dissolves. */
        COUPLER,
        /** A deck brick that is also the spot the dissolve's effects are pinned to. */
        BOGEY,
        /** A container with nothing in it; counts as taken. */
        EMPTY_CONTAINER,
        /** A container that still holds something; keeps the wagon alive. */
        FILLED_CONTAINER,
        /** Ore, a chest's contents, the sensor, TNT, the motor: anything the player came for. */
        CONTENT
    }

    /** A block position in the plot. Deliberately not Minecraft's {@code BlockPos}. */
    public record Pos(int x, int y, int z) {
    }

    /** Reads one position of the plot. */
    @FunctionalInterface
    public interface Lookup {
        Fill at(int x, int y, int z);
    }

    /**
     * Everything one pass found.
     *
     * @param occupants every non-air block, in the order the scan met it
     * @param couplers  the couplers, which the dissolve breaks before the wait
     * @param bogey     the first bogey met, or {@code null} when the wagon has none left
     */
    public record Result(List<RewardWagonDissolve.Occupant> occupants, List<Pos> couplers, Pos bogey) {
    }

    /** One filled cell while the socket is still unknown. */
    private record Entry(Fill fill, Pos pos) {
    }

    /**
     * Walks an inclusive box and collects what is in it, with no designated lever socket.
     *
     * <p>A lever met this way counts as {@link Fill#CONTENT}: without a socket there is no way to
     * tell the ticker's lever from the player's.
     *
     * @return the result, or {@code null} when the box cannot be trusted: inverted (nothing has
     *         been written yet, so the plot has no bounds) or wider than {@link #MAX_SPAN}
     * @throws IllegalArgumentException when {@code lookup} is null
     */
    public static Result scan(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, Lookup lookup) {
        return scan(minX, minY, minZ, maxX, maxY, maxZ, lookup, null);
    }

    /**
     * Walks an inclusive box and resolves the motor wagon's lever against its socket.
     *
     * <p><b>Two passes, because the socket is relative to the bogey.</b> The socket is
     * {@code bogey + offset}, and the bogey is only known once it has been met during the walk, so
     * the fills are collected first and classified afterwards. With {@code leverSocket == null}
     * (a non-motor wagon) every lever falls through to {@link Fill#CONTENT}.
     *
     * @param leverSocket the lever cell's offset from the bogey, or {@code null} when this wagon
     *                    is not a motor wagon and therefore has no socket at all
     */
    public static Result scan(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, Lookup lookup,
            RewardWagonLeverRules.Offset leverSocket) {
        if (lookup == null) {
            throw new IllegalArgumentException("A scan needs a lookup");
        }
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            return null;
        }
        // long arithmetic: an unbounded plot reports Integer.MAX_VALUE / MIN_VALUE, and the span
        // of that pair overflows int to a negative number, which would read as "small".
        if ((long) maxX - minX >= MAX_SPAN || (long) maxY - minY >= MAX_SPAN || (long) maxZ - minZ >= MAX_SPAN) {
            return null;
        }
        List<Entry> entries = new ArrayList<>();
        Pos bogey = null;
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Fill fill = lookup.at(x, y, z);
                    if (fill == null || fill == Fill.AIR) {
                        continue;
                    }
                    Pos pos = new Pos(x, y, z);
                    if (fill == Fill.BOGEY && bogey == null) {
                        bogey = pos;
                    }
                    entries.add(new Entry(fill, pos));
                }
            }
        }
        Pos socket = leverSocket == null || bogey == null
                ? null
                : new Pos(bogey.x() + leverSocket.dx(), bogey.y() + leverSocket.dy(), bogey.z() + leverSocket.dz());
        List<RewardWagonDissolve.Occupant> occupants = new ArrayList<>(entries.size());
        List<Pos> couplers = new ArrayList<>();
        for (Entry entry : entries) {
            Fill fill = entry.fill();
            if (fill == Fill.LEVER) {
                // At the socket: the deck brick the ticker wrote, i.e. structure.
                // Anywhere else: a lever the player placed on a stripped wagon — content, so the
                // wagon stays alive rather than vanishing under a build of theirs.
                fill = entry.pos().equals(socket) ? Fill.SLAB : Fill.CONTENT;
            }
            occupants.add(occupantOf(fill));
            if (entry.fill() == Fill.COUPLER) {
                couplers.add(entry.pos());
            }
        }
        return new Result(List.copyOf(occupants), List.copyOf(couplers), bogey);
    }

    /** How one filled position counts for {@link RewardWagonDissolve#isEmpty}. */
    public static RewardWagonDissolve.Occupant occupantOf(Fill fill) {
        return switch (fill) {
            case AIR -> throw new IllegalArgumentException("Air is not an occupant");
            case SLAB, COUPLER, BOGEY -> RewardWagonDissolve.Occupant.STRUCTURE;
            // Unresolved lever: without a socket to compare it against, the safe reading is
            // "someone put this here" — a wagon is never dissolved on a guess.
            case LEVER -> RewardWagonDissolve.Occupant.CONTENT;
            case EMPTY_CONTAINER -> RewardWagonDissolve.Occupant.EMPTY_CONTAINER;
            case FILLED_CONTAINER -> RewardWagonDissolve.Occupant.FILLED_CONTAINER;
            case CONTENT -> RewardWagonDissolve.Occupant.CONTENT;
        };
    }

    /**
     * What a block id counts as, for every non-air block that is not a container.
     *
     * <p><b>This mapping lives here, and not in the ticker, for one reason.</b> It decides
     * whether a wagon is empty, and 2026-12-14 added a block that must <i>not</i> keep one alive:
     * the motor wagon's lever. It is written by the ticker to make the wagon drivable and it stays
     * behind when the player takes the motor and the clutch out; if it counted as content, a wagon
     * whose drive train was removed could never read as empty and could never dissolve.</p>
     *
     * <p><b>But only at its socket (2026-12-14 audit).</b> Classifying the id as structure
     * unconditionally meant a lever a player placed anywhere on any wagon also counted as
     * structure — a stripped wagon then never dissolved. So the id maps to {@link Fill#LEVER} and
     * {@link #scan} decides: structure at the socket of a motor wagon, content everywhere else.
     * Keeping the id table pure lets the test assert both halves without a level.</p>
     *
     * @param blockId the registry id, e.g. {@code minecraft:lever}; {@code null} is content
     */
    public static Fill fillOfId(String blockId) {
        if (RewardWagonBlocks.COUPLER.equals(blockId)) {
            return Fill.COUPLER;
        }
        if (RewardWagonBlocks.BOGEY.equals(blockId)) {
            return Fill.BOGEY;
        }
        if (RewardWagonBlocks.COPYCAT_SLAB.equals(blockId)) {
            return Fill.SLAB;
        }
        if (RewardWagonBlocks.LEVER.equals(blockId)) {
            return Fill.LEVER;
        }
        return Fill.CONTENT;
    }

    private RewardWagonPlotScan() {
    }
}
