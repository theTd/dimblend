package dimblend.experience.reward;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Which reward wagons exist, which have been built, and which have already dissolved.
 *
 * <p><b>Persisted because the alternative is a duplicate.</b> Without a record, every
 * server start would walk past the same region end and build a second wagon on top of the
 * first. The record is keyed by the wagon's centre X, so a save written before this feature
 * simply starts with no entries and grows them on the next visit.
 *
 * <p><b>A dissolved wagon stays dissolved.</b> The player removed its contents on purpose;
 * rebuilding it would hand them a second helping every time they come back. So the record
 * keeps the centre and a flag rather than deleting the entry.
 *
 * <p><b>Nothing about the blocks is stored.</b> Whether a wagon is still there is read from
 * the world, so a save that was edited or restored cannot be told a wagon exists that does
 * not.
 */
public final class RewardWagonSites extends SavedData {
    private static final String FILE_ID = "dimblend_reward_wagons";
    private static final Factory<RewardWagonSites> FACTORY =
            new Factory<>(RewardWagonSites::new, (tag, registries) -> load(tag), null);

    /** One wagon this world has seen. */
    public static final class Site {
        /** Centre block X on the corridor line. */
        public final int centerX;
        public boolean built;
        /** The sub-level this site assembled into, so a wagon is recognised by identity rather than by block ids. */
        public java.util.UUID subLevelId;
        public boolean dissolved;
        /** Failed build attempts, so a broken site is given up instead of retried forever. */
        public int attempts;
        /** Game time at which the sub-level must be removed; 0 when no dissolve is pending. Persisted as game time rather than a countdown so the half second is real time, not visit count. */
        public long dissolveDeadline;
        /** Whether the dissolve's particles and sound have already played. */
        public boolean effectsPlayed;
        /**
         * Whether the aether wagon's lever has been put on its clutch.
         *
         * <p>2026-12-14: the lever must not exist on a freshly assembled wagon and must appear
         * once the wagon is coupled, but it must <b>not</b> come back after a player breaks it.
         * That "once" is this flag, and it is persisted: without it a reload would hand the
         * player a new lever, which is a free redstone lever from a wagon they already took
         * apart. A save written before this field reads as {@code false}, which is the honest
         * answer — such a wagon never had one placed by the ticker.
         */
        public boolean leverPlaced;

        /**
         * Whether this site's wagon is the aether motor wagon.
         *
         * <p>2026-12-14 audit: the ticker needs this for two decisions that no longer read the
         * plan — where the lever socket is (so a standing lever can be classified structure or
         * content) and whether a lever may be placed at all. It is persisted so a loaded site never
         * depends on the planner still answering for its band; {@code planFor} can legitimately
         * return {@code null} for a band whose layout has moved on.
         */
        public boolean motorWagon;

        /**
         * A record written before {@code motor_wagon} existed.
         *
         * <p>Transient, never persisted: set on read, cleared the first time the ticker derives the
         * value from the plan. Without this a legacy save would read every wagon as "not a motor
         * wagon" and silently stop placing levers on aether wagons.
         */
        public boolean motorWagonUnknown;

        Site(int centerX) {
            this.centerX = centerX;
        }
    }

    private final Map<Integer, Site> sites = new LinkedHashMap<>();

    private RewardWagonSites() {
    }

    public static RewardWagonSites get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, FILE_ID);
    }

    /** The record for one centre X, creating it when absent. */
    public Site site(int centerX) {
        Site existing = sites.get(centerX);
        if (existing != null) {
            return existing;
        }
        Site created = new Site(centerX);
        sites.put(centerX, created);
        setDirty();
        return created;
    }

    public Site find(int centerX) {
        return sites.get(centerX);
    }

    /** A snapshot, so a tick loop can mutate while iterating. */
    public List<Site> snapshot() {
        return new ArrayList<>(sites.values());
    }

    /**
     * The site whose sub-level this is, or {@code null}.
     *
     * <p>This is how everything else recognises a wagon: by the identity of the sub-level it
     * assembled into, not by which block ids it happens to contain. The block-id test would
     * miss a motor wagon's motor, clutch and lever, leaving that whole side of the deck
     * unprotected against placement.
     */
    public Site findBySubLevel(java.util.UUID subLevelId) {
        if (subLevelId == null) {
            return null;
        }
        for (Site site : sites.values()) {
            if (subLevelId.equals(site.subLevelId)) {
                return site;
            }
        }
        return null;
    }

    /**
     * Every sub-level this world built as a reward wagon.
     *
     * <p>Other systems need to recognise a wagon as a <i>set</i> rather than one lookup at a time:
     * the unattended-brake scan walks every bogey once per check and asks whether its carriage is a
     * wagon, and an {@code O(sites)} search per bogey would turn one scan into sites × bogeys. A
     * dissolved wagon's identity stays in the set; it names a sub-level that no longer exists, so
     * nothing matches it.
     */
    public java.util.Set<java.util.UUID> subLevelIds() {
        java.util.Set<java.util.UUID> out = new java.util.HashSet<>();
        for (Site site : sites.values()) {
            if (site.subLevelId != null) {
                out.add(site.subLevelId);
            }
        }
        return out;
    }

    /** Forgets every record. Used by the tests and by a config reset, never at runtime. */
    public void clear() {
        sites.clear();
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Site site : sites.values()) {
            list.add(writeSite(site));
        }
        tag.put("wagons", list);
        return tag;
    }

    /**
     * One record as NBT.
     *
     * <p>Package-private rather than private so the round-trip test can exercise it without a
     * level: the flags are the contract that outlives a server restart, and a test that needs a
     * {@code ServerLevel} to check them would not run.
     */
    static CompoundTag writeSite(Site site) {
        CompoundTag entry = new CompoundTag();
        entry.putInt("center_x", site.centerX);
        entry.putBoolean("built", site.built);
        if (site.subLevelId != null) {
            entry.putUUID("sub_level_id", site.subLevelId);
        }
        entry.putBoolean("dissolved", site.dissolved);
        entry.putInt("attempts", site.attempts);
        entry.putLong("dissolve_deadline", site.dissolveDeadline);
        entry.putBoolean("effects_played", site.effectsPlayed);
        // A missing key reads as false, which is what every save written before the lever
        // existed means: no lever was ever placed by the ticker.
        entry.putBoolean("lever_placed", site.leverPlaced);
        // 2026-12-14 R2 audit: a site that has not derived its motor flag yet must not gain the
        // key. Writing "false" here would freeze the transient "unknown" into a hard no, and the
        // reload would then see the key present and skip the one derivation that repairs a legacy
        // wagon — a silent regression, because the wagon simply never gets its lever. Missing in,
        // missing out.
        if (!site.motorWagonUnknown) {
            entry.putBoolean("motor_wagon", site.motorWagon);
        }
        return entry;
    }

    /** The inverse of {@link #writeSite}, including the repair described below. */
    static Site readSite(CompoundTag entry) {
        Site site = new Site(entry.getInt("center_x"));
        site.built = entry.getBoolean("built");
        if (entry.hasUUID("sub_level_id")) {
            site.subLevelId = entry.getUUID("sub_level_id");
        }
        boolean dissolved = entry.getBoolean("dissolved");
        site.attempts = entry.getInt("attempts");
        site.dissolveDeadline = entry.getLong("dissolve_deadline");
        site.effectsPlayed = entry.getBoolean("effects_played");
        site.leverPlaced = entry.getBoolean("lever_placed");
        // Missing key = a save written before the motor wagon had a persisted flag. Deriving it
        // from the plan once (see RewardWagonTicker#advance) keeps upgraded worlds working.
        site.motorWagonUnknown = !entry.contains("motor_wagon");
        site.motorWagon = entry.getBoolean("motor_wagon");
        site.dissolved = dissolved && !wasRetiredWithoutDissolving(dissolved, site.effectsPlayed);
        return site;
    }

    private static RewardWagonSites load(CompoundTag tag) {
        RewardWagonSites data = new RewardWagonSites();
        ListTag list = tag.getList("wagons", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            Site site = readSite(list.getCompound(i));
            data.sites.put(site.centerX, site);
        }
        return data;
    }

    /**
     * Whether a record was closed without a dissolve ever running.
     *
     * <p><b>This is a repair, and it runs once per load.</b> A dissolve always sets
     * {@code effectsPlayed}, so that flag is what separates a wagon the player emptied from one
     * the old sub-level lookup gave up on. Every existing save has wagons of the second kind:
     * they were marked dissolved one tick after they were built, and a dissolved site is never
     * looked at again, so no amount of emptying could make them vanish. Such a record is reopened
     * so the fixed ticker can look at the wagon once more; one that really is gone is retired
     * again on that visit, this time only after a loaded-chunk check.
     */
    static boolean wasRetiredWithoutDissolving(boolean dissolved, boolean effectsPlayed) {
        return dissolved && !effectsPlayed;
    }

    /** Whether any site still needs work, so an idle server can skip the whole pass. */
    public boolean hasLiveSites() {
        for (Site site : sites.values()) {
            if (!site.dissolved) {
                return true;
            }
        }
        return false;
    }

    /** The block position of a wagon's centre for a given centre X. */
    public static BlockPos centerOf(int centerX) {
        return RewardWagonBuilder.center(centerX);
    }
}
