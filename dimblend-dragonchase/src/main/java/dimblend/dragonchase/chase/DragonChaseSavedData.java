package dimblend.dragonchase.chase;

import dimblend.dragonchase.DimBlendDragonChase;
import dimblend.dragonchase.entity.ChaseFireball;
import dimblend.dragonchase.music.ChaseMusicPhase;
import dimblend.dragonchase.structure.CarKind;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

/**
 * The chase's whole memory: phase, the one prologue, the nest, the dragon, the live breath zones and
 * the regions already used. Persisted per level so a restart resumes the chase (requirements.md
 * §2.7, §3.3-§3.6).
 *
 * <p>Config is not stored here: tuning values are read through {@code api.DragonChaseTuning} each
 * time they are needed, so a changed panel value takes effect without a world reload.
 *
 * <p>Everything is server-thread state. Grace and attendance timers re-arm on load, the marker
 * and ticket flags mirror state the world owns, and the retry clocks only pace build attempts.
 */
public final class DragonChaseSavedData extends SavedData {
    /** §3.2-§3.6: the chase state machine. There is one chase per level and only one per server. */
    public enum Phase {
        /** No prologue running, no nest: the director watches for both triggers. */
        IDLE,
        /** A nest is queued or standing; it waits for the train to come within 128 blocks (§3.3). */
        WAITING,
        /** The chase dragon is alive and the nest flees (§3.4). */
        ACTIVE,
        /** The victory was checkpointed. The shared reward nest can remain until the gate. */
        WON
    }

    private static final String FILE_ID = "dimblend_dragon_chase";
    private static final Factory<DragonChaseSavedData> FACTORY =
            new Factory<>(DragonChaseSavedData::new, (tag, registries) -> load(tag), null);

    public Phase phase = Phase.IDLE;

    /** §3.6: bumped on every kill, per world. */
    public int generation = 1;

    /** §3.2 decision prologue-repeat: the prologue spawns once per world. */
    public boolean prologueUsed;
    public UUID prologueDragonId;
    public boolean prologueDeparting;
    /** Set by {@link ChaseListener#onDamageTaken}: any damage ends the prologue (§3.2). */
    public boolean prologueDamageTaken;
    public long prologueSpawnTime;
    public int prologueSlowTicks;
    /** Last orbit centre, kept for the 512-block advancement radius when the dragon departs. */
    public double orbitX;
    public double orbitZ;

    /** §3.3: regions that already carried a nest; a region is never reused. */
    public final Set<Integer> usedNestRegions = new LinkedHashSet<>();
    /** Queued nest X, null when none is queued. The nest is built once its footprint chunks are loaded. */
    public Integer pendingNestX;
    public int nestRegion;
    public UUID nestId;
    /** The nest's placement X (region local 512); the live centre is read from the sub-level. */
    public int nestCenterX;
    /** The initiating car anchors the chase to its coupled consist across ticks and reloads. */
    public UUID targetCarId;
    public double targetX = Double.NaN;
    /** Generation claimed by this encounter, or zero before victory. */
    int settledGeneration;
    /** A missing target or crew starts a fresh timeout when the world loads. */
    long unattendedSince = Long.MIN_VALUE;

    public UUID dragonId;
    /** §2.8: the health pool fixed at spawn, kept so a reload still reports what this chase rolled. */
    public float maxHealth;
    /** §3.4: blocks the nest has travelled since the chase started. */
    public double nestDistance;
    /** Nest centre X of the previous tick, NaN before the chase starts. */
    public double lastNestCenterX = Double.NaN;
    public long startedAt;

    /** §3.4: regions already forced to barren End, so each is forced once. */
    public final Set<Integer> forcedEndRegions = new LinkedHashSet<>();
    public double fireballAccumulator;
    public long fireballCooldownUntil;
    /** §3.4: one flag per {@link ChaseMath#HEALTH_THRESHOLDS} entry, so each breath fires once. */
    public final boolean[] breathFired = new boolean[ChaseMath.HEALTH_THRESHOLDS.length];

    /**
     * Phase of the chase BGM (Phase A on {@code startChase}, Phase B at the first drop below 50% HP,
     * {@link ChaseMusicPhase#IDLE} once the chase ends). Persisted so a restart mid-chase resumes the
     * same phase and track and every reconnect gets the same answer.
     */
    public ChaseMusicPhase musicPhase = ChaseMusicPhase.IDLE;
    /** Index 0..3 of the rolled Phase A track; -1 before the chase starts. */
    public int phaseATrack = -1;
    /** Index 0..3 of the rolled Phase B track; -1 until the 50% drop. */
    public int phaseBTrack = -1;
    /**
     * One-way Phase B latch: set at the first drop below 50% HP and never cleared while the chase
     * runs, so crystal healing back above 50% can neither revert Phase A nor re-trigger Phase B.
     */
    public boolean phaseBTriggered;
    boolean phaseBShowcaseDone;
    double showcaseQueuedBreathFraction = 1.0D;
    long phaseBShowcaseStartTick = -1L;
    // A nullable chunk key avoids reserving a real X/Z pair as a sentinel.
    Long lastNestChunk;
    /** Loaded world-crystal ids; transient — world crystals vanish on unload/restart. */
    final Set<UUID> worldCrystalIds = new LinkedHashSet<>();
    /** Transient: spawn game-time of each live world crystal, for the 8 s lifetime and pillars. */
    final Map<UUID, Long> worldCrystalSpawnTicks = new LinkedHashMap<>();
    /**
     * Transient: crystal-drop fireballs currently in flight, keyed by entity id and counted toward
     * the cap. The live instance lets a hidden (visibility-lost) drop stay counted: the section
     * manager keeps it alive, and NeoForge resumes it without another join event.
     */
    final Map<UUID, ChaseFireball> crystalDropFireballs = new LinkedHashMap<>();
    /** Transient: crystals whose leave arrived mid-section-iteration; discarded on the next tick. */
    final List<EndCrystal> pendingWorldCrystalDiscards = new ArrayList<>();
    /** 0.1.0 saved untagged crystal ids; persisted only until each is purged on join. */
    final Set<UUID> legacyWorldCrystalIds = new LinkedHashSet<>();

    /** §3.4: one lingering breath cloud on the track, until a car (never the nest) crosses it. */
    public record BreathZone(double minX, double maxX) {
        public BreathZone {
            if (minX > maxX) {
                double tmp = minX;
                minX = maxX;
                maxX = tmp;
            }
        }
    }

    /** §3.4: every breath cloud still on the track, in the order they were laid. */
    public final List<BreathZone> breathZones = new ArrayList<>();

    /** §3.4: a car dropped by a fireball, waiting for its footprint to load. */
    public CarKind pendingCarKind;
    public int pendingCarX;
    public double pendingCarVx;
    public long pendingCarDeadline;

    /** Ticks until lose checks and the prologue slow rule resume (§2.7). Transient: re-arms on load. */
    public long graceUntil = Long.MIN_VALUE;
    /** Retry clocks for the two deferred builds; transient because they only pace attempts. */
    public long pendingNestRetryAt;
    public long pendingCarRetryAt;
    /** Whether this director currently owns {@code BandTrainMarker}'s override. Transient. */
    public boolean markerSet;
    /**
     * Whether this chase has confirmed the nest's {@code COMMAND_FORCED} ticket since loading.
     * Transient: the director checks the ticket again when it first sees the nest after restart.
     */
    public boolean nestTicketEnsured;

    /** Previously governed cars, so victory can release departing coupler members on the next tick. */
    final Set<UUID> floorCars = new HashSet<>();

    public static DragonChaseSavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, FILE_ID);
    }

    boolean isNestForceLoadProtected(UUID subLevelId) {
        return this.nestId != null && this.nestId.equals(subLevelId)
                && this.phase != Phase.IDLE;
    }

    /** §2.7: the first tick after a load starts the 10 s grace. */
    public void beginGrace(long gameTime) {
        if (this.graceUntil == Long.MIN_VALUE) {
            this.graceUntil = gameTime + ChaseMath.LOAD_GRACE_TICKS;
        }
    }

    public boolean graceElapsed(long gameTime) {
        return gameTime >= this.graceUntil;
    }

    /**
     * Forgets the running chase but keeps what the world remembers: generation, the prologue, the
     * regions already used and the region overrides already written.
     */
    public void forgetChase() {
        this.phase = Phase.IDLE;
        this.pendingNestX = null;
        this.nestRegion = 0;
        this.nestId = null;
        this.nestCenterX = 0;
        this.targetCarId = null;
        this.targetX = Double.NaN;
        this.settledGeneration = 0;
        this.unattendedSince = Long.MIN_VALUE;
        this.dragonId = null;
        this.maxHealth = 0.0F;
        this.nestDistance = 0.0D;
        this.lastNestCenterX = Double.NaN;
        this.startedAt = 0L;
        this.fireballAccumulator = 0.0D;
        this.fireballCooldownUntil = 0L;
        java.util.Arrays.fill(this.breathFired, false);
        this.musicPhase = ChaseMusicPhase.IDLE;
        this.phaseATrack = -1;
        this.phaseBTrack = -1;
        this.phaseBTriggered = false;
        resetPhaseBShowcase();
        this.breathZones.clear();
        this.pendingCarKind = null;
        this.pendingCarX = 0;
        this.pendingCarVx = 0.0D;
        this.pendingCarDeadline = 0L;
        this.pendingNestRetryAt = 0L;
        this.pendingCarRetryAt = 0L;
        this.nestTicketEnsured = false;
        setDirty();
    }

    /** Debug {@code /dragonchase reset}: also forgets generation, the prologue and which regions were used. */
    public void forgetEverything() {
        forgetChase();
        this.generation = 1;
        this.prologueUsed = false;
        this.prologueDragonId = null;
        this.prologueDeparting = false;
        this.prologueDamageTaken = false;
        this.prologueSpawnTime = 0L;
        this.prologueSlowTicks = 0;
        this.orbitX = 0.0D;
        this.orbitZ = 0.0D;
        this.usedNestRegions.clear();
        this.forcedEndRegions.clear();
        this.graceUntil = Long.MIN_VALUE;
        setDirty();
    }

    /**
     * Use the same synchronous writer for periodic saves and victory. NeoForge's default writer
     * queues an asynchronous snapshot that could otherwise overwrite a newer victory checkpoint.
     */
    @Override
    public void save(File file, HolderLookup.Provider registries) {
        if (isDirty()) {
            try {
                writeSnapshot(file.toPath(), save(new CompoundTag(), registries));
                setDirty(false);
            } catch (IOException error) {
                DimBlendDragonChase.LOGGER.error("Cannot save Dragon Chase data", error);
            }
        }
    }

    void resetPhaseBShowcase() {
        this.phaseBShowcaseDone = false;
        this.showcaseQueuedBreathFraction = 1.0D;
        this.phaseBShowcaseStartTick = -1L;
        this.lastNestChunk = null;
        this.worldCrystalIds.clear();
        this.crystalDropFireballs.clear();
    }

    boolean showcasePending() {
        return this.phase == Phase.ACTIVE && this.phaseBTriggered && !this.phaseBShowcaseDone;
    }

    void finishPhaseBShowcase(long now) {
        if (!showcasePending() || this.phaseBShowcaseStartTick < 0L) {
            return;
        }
        long pausedTicks = Math.max(0L, now - this.phaseBShowcaseStartTick);
        if (this.pendingCarKind != null) {
            this.pendingCarDeadline += pausedTicks;
            if (this.pendingCarRetryAt > this.phaseBShowcaseStartTick) {
                this.pendingCarRetryAt += pausedTicks;
            }
        }
        if (this.fireballCooldownUntil > this.phaseBShowcaseStartTick) {
            this.fireballCooldownUntil += pausedTicks;
        }
        this.phaseBShowcaseDone = true;
        setDirty();
    }

    /** Commit the original generation and the WON state together before touching the reward plot. */
    void checkpointVictory(ServerLevel level) throws IOException {
        // ServerChunkCache uses the dimension path's data directory for DimensionDataStorage.
        Path root = level.getServer().getWorldPath(LevelResource.ROOT);
        Path file = DimensionType.getStorageFolder(level.dimension(), root).resolve("data").resolve(FILE_ID + ".dat");
        writeSnapshot(file, victorySnapshot(level.registryAccess()));

        this.phase = Phase.WON;
        this.worldCrystalIds.clear();
        this.settledGeneration = this.generation;
        this.generation = ChaseSettlement.nextGeneration(this.generation);
        this.unattendedSince = Long.MIN_VALUE;
        setDirty();
    }

    CompoundTag victorySnapshot(HolderLookup.Provider registries) {
        CompoundTag snapshot = save(new CompoundTag(), registries);
        snapshot.putString("phase", Phase.WON.name());
        snapshot.putInt("settled_generation", this.generation);
        snapshot.putInt("generation", ChaseSettlement.nextGeneration(this.generation));
        snapshot.putString("music_phase", ChaseMusicPhase.IDLE.name());
        snapshot.remove("pending_car");
        // save() writes only still-pending 0.1.0 legacy ids under "world_crystals"; keep them so a
        // crash before the next normal save does not lose the join-time cleanup list.
        snapshot.put("breath_zones", new ListTag());
        return snapshot;
    }

    private static void writeSnapshot(Path file, CompoundTag snapshot) throws IOException {
        CompoundTag envelope = new CompoundTag();
        envelope.put("data", snapshot);
        NbtUtils.addCurrentDataVersion(envelope);
        ChaseSettlement.writeCheckpoint(file, pending -> NbtIo.writeCompressed(envelope, pending));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("phase", this.phase.name());
        tag.putInt("generation", this.generation);

        tag.putBoolean("prologue_used", this.prologueUsed);
        tag.putBoolean("prologue_departing", this.prologueDeparting);
        tag.putBoolean("prologue_damaged", this.prologueDamageTaken);
        tag.putLong("prologue_spawn_time", this.prologueSpawnTime);
        tag.putInt("prologue_slow_ticks", this.prologueSlowTicks);
        tag.putDouble("orbit_x", this.orbitX);
        tag.putDouble("orbit_z", this.orbitZ);
        if (this.prologueDragonId != null) {
            tag.putUUID("prologue_dragon", this.prologueDragonId);
        }

        tag.putIntArray("used_nest_regions", intArray(this.usedNestRegions));
        if (this.pendingNestX != null) {
            tag.putInt("pending_nest_x", this.pendingNestX);
        }
        tag.putInt("nest_region", this.nestRegion);
        tag.putInt("nest_center_x", this.nestCenterX);
        if (this.targetCarId != null) {
            tag.putUUID("target_car", this.targetCarId);
            tag.putDouble("target_x", this.targetX);
        }
        tag.putInt("settled_generation", this.settledGeneration);
        if (this.nestId != null) {
            tag.putUUID("nest_id", this.nestId);
        }

        if (this.dragonId != null) {
            tag.putUUID("dragon_id", this.dragonId);
        }
        tag.putFloat("max_health", this.maxHealth);
        tag.putDouble("nest_distance", this.nestDistance);
        if (!Double.isNaN(this.lastNestCenterX)) {
            tag.putDouble("last_nest_center_x", this.lastNestCenterX);
        }
        tag.putLong("started_at", this.startedAt);

        tag.putIntArray("forced_end_regions", intArray(this.forcedEndRegions));
        tag.putDouble("fireball_accumulator", this.fireballAccumulator);
        tag.putLong("fireball_cooldown_until", this.fireballCooldownUntil);
        CompoundTag thresholds = new CompoundTag();
        for (int i = 0; i < this.breathFired.length; i++) {
            thresholds.putBoolean(Integer.toString(i), this.breathFired[i]);
        }
        tag.put("breath_fired", thresholds);

        tag.putString("music_phase", this.musicPhase.name());
        tag.putInt("music_phase_a_track", this.phaseATrack);
        tag.putInt("music_phase_b_track", this.phaseBTrack);
        tag.putBoolean("music_phase_b_triggered", this.phaseBTriggered);
        tag.putBoolean("phase_b_showcase_done", this.phaseBShowcaseDone);
        tag.putDouble("showcase_queued_breath_fraction", this.showcaseQueuedBreathFraction);
        tag.putLong("phase_b_showcase_start", this.phaseBShowcaseStartTick);
        if (this.lastNestChunk != null) {
            tag.putLong("phase_b_nest_chunk", this.lastNestChunk);
        }
        ListTag zones = new ListTag();
        for (BreathZone zone : this.breathZones) {
            CompoundTag entry = new CompoundTag();
            entry.putDouble("min_x", zone.minX());
            entry.putDouble("max_x", zone.maxX());
            zones.add(entry);
        }
        tag.put("breath_zones", zones);

        if (!this.legacyWorldCrystalIds.isEmpty()) {
            ListTag legacyCrystals = new ListTag();
            for (UUID id : this.legacyWorldCrystalIds) {
                legacyCrystals.add(NbtUtils.createUUID(id));
            }
            tag.put("world_crystals", legacyCrystals);
        }

        if (this.pendingCarKind != null) {
            CompoundTag car = new CompoundTag();
            car.putString("kind", this.pendingCarKind.name());
            car.putInt("x", this.pendingCarX);
            car.putDouble("vx", this.pendingCarVx);
            car.putLong("deadline", this.pendingCarDeadline);
            car.putLong("retry_at", this.pendingCarRetryAt);
            tag.put("pending_car", car);
        }
        return tag;
    }

    /** Package-private so the unit test can round-trip a tag without a running server. */
    static DragonChaseSavedData load(CompoundTag tag) {
        DragonChaseSavedData data = new DragonChaseSavedData();
        data.phase = phaseOf(tag.getString("phase"));
        data.generation = Math.max(1, tag.getInt("generation"));

        data.prologueUsed = tag.getBoolean("prologue_used");
        data.prologueDeparting = tag.getBoolean("prologue_departing");
        data.prologueDamageTaken = tag.getBoolean("prologue_damaged");
        data.prologueSpawnTime = tag.getLong("prologue_spawn_time");
        data.prologueSlowTicks = tag.getInt("prologue_slow_ticks");
        data.orbitX = tag.getDouble("orbit_x");
        data.orbitZ = tag.getDouble("orbit_z");
        if (tag.hasUUID("prologue_dragon")) {
            data.prologueDragonId = tag.getUUID("prologue_dragon");
        }

        for (int region : tag.getIntArray("used_nest_regions")) {
            data.usedNestRegions.add(region);
        }
        if (tag.contains("pending_nest_x")) {
            data.pendingNestX = tag.getInt("pending_nest_x");
        }
        data.nestRegion = tag.getInt("nest_region");
        data.nestCenterX = tag.getInt("nest_center_x");
        if (tag.hasUUID("target_car")) {
            data.targetCarId = tag.getUUID("target_car");
            data.targetX = tag.getDouble("target_x");
        }
        data.settledGeneration = tag.contains("settled_generation") ? tag.getInt("settled_generation")
                : data.phase == Phase.WON ? Math.max(1, data.generation - 1) : 0;
        if (tag.hasUUID("nest_id")) {
            data.nestId = tag.getUUID("nest_id");
        }

        if (tag.hasUUID("dragon_id")) {
            data.dragonId = tag.getUUID("dragon_id");
        }
        data.maxHealth = tag.getFloat("max_health");
        data.nestDistance = tag.getDouble("nest_distance");
        data.lastNestCenterX = tag.contains("last_nest_center_x") ? tag.getDouble("last_nest_center_x") : Double.NaN;
        data.startedAt = tag.getLong("started_at");

        for (int region : tag.getIntArray("forced_end_regions")) {
            data.forcedEndRegions.add(region);
        }
        data.fireballAccumulator = tag.getDouble("fireball_accumulator");
        data.fireballCooldownUntil = tag.getLong("fireball_cooldown_until");
        CompoundTag thresholds = tag.getCompound("breath_fired");
        for (int i = 0; i < data.breathFired.length; i++) {
            data.breathFired[i] = thresholds.getBoolean(Integer.toString(i));
        }

        data.musicPhase = musicPhaseOf(tag.getString("music_phase"));
        // Pre-music saves carry neither key; -1 (not 0) is "no track rolled yet".
        data.phaseATrack = tag.contains("music_phase_a_track") ? tag.getInt("music_phase_a_track") : -1;
        data.phaseBTrack = tag.contains("music_phase_b_track") ? tag.getInt("music_phase_b_track") : -1;
        data.phaseBTriggered = tag.getBoolean("music_phase_b_triggered");
        data.phaseBShowcaseDone = tag.getBoolean("phase_b_showcase_done");
        if (tag.contains("showcase_queued_breath_fraction")) {
            data.showcaseQueuedBreathFraction = tag.getDouble("showcase_queued_breath_fraction");
        }
        data.phaseBShowcaseStartTick = tag.contains("phase_b_showcase_start") ? tag.getLong("phase_b_showcase_start") : -1L;
        if (tag.contains("phase_b_nest_chunk")) {
            data.lastNestChunk = tag.getLong("phase_b_nest_chunk");
        }
        ListTag zones = tag.getList("breath_zones", Tag.TAG_COMPOUND);
        for (int i = 0; i < zones.size(); i++) {
            CompoundTag entry = zones.getCompound(i);
            data.breathZones.add(new BreathZone(entry.getDouble("min_x"), entry.getDouble("max_x")));
        }
        if (data.breathZones.isEmpty() && tag.getBoolean("breath_zone")) {
            // Pre-multi-zone saves carried one zone as a boolean plus its two edges.
            data.breathZones.add(new BreathZone(tag.getDouble("breath_min_x"), tag.getDouble("breath_max_x")));
        }

        CompoundTag car = tag.getCompound("pending_car");
        if (!car.isEmpty()) {
            data.pendingCarKind = kindOf(car.getString("kind"));
            data.pendingCarX = car.getInt("x");
            data.pendingCarVx = car.getDouble("vx");
            data.pendingCarDeadline = car.getLong("deadline");
            data.pendingCarRetryAt = car.getLong("retry_at");
        }
        ListTag legacyCrystals = tag.getList("world_crystals", Tag.TAG_INT_ARRAY);
        for (int i = 0; i < legacyCrystals.size(); i++) {
            Tag entry = legacyCrystals.get(i);
            if (entry instanceof IntArrayTag array && array.getAsIntArray().length == 4) {
                data.legacyWorldCrystalIds.add(NbtUtils.loadUUID(entry));
            }
        }
        return data;
    }

    private static Phase phaseOf(String name) {
        try {
            return Phase.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return Phase.IDLE;
        }
    }

    private static ChaseMusicPhase musicPhaseOf(String name) {
        try {
            return ChaseMusicPhase.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return ChaseMusicPhase.IDLE;
        }
    }

    private static CarKind kindOf(String name) {
        try {
            return CarKind.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private static int[] intArray(Set<Integer> values) {
        int[] out = new int[values.size()];
        int index = 0;
        for (int value : values) {
            out[index++] = value;
        }
        return out;
    }
}
