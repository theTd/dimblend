package dimblend.coop;

import dev.ryanhcode.sable.companion.SableCompanion;
import dimblend.DimBlendRegistries;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Sends a player back to their respawn point when they leave a warp gate.
 *
 * <p>Two blocks feed this handler, and both share one cooldown, one pending queue and one
 * return path:</p>
 * <ul>
 *   <li>{@link dimblend.block.WarpGateBlock} — the built corridor cross-section. Only a
 *       pedestrian may use it: flying in creative or riding a Sable sub-level would otherwise
 *       drop the player out of the world at the far end of a region. See
 *       {@link #onPlayerTouchGate}.</li>
 *   <li>A naturally generated {@code minecraft:end_gateway} in {@code dimblend:rotating}, via
 *       {@link #onWildGatewayContact}. Vanilla gives every wild gateway an exit of
 *       {@code (100, 50, 0)}, so both walking in and throwing an ender pearl in are redirected
 *       here. These entries are <em>not</em> restricted by game mode or by riding a Sable
 *       sub-level: a wild gateway is essentially pearl-only in practice, so reaching one is an
 *       explicit request, and a rejected request would still strand the player at (or pull
 *       them into) the vanilla exit. Only {@code alive && !spectator} is required — see
 *       {@link #onPlayerWildGateway} and {@link #onPlayerPearlGateway}.</li>
 * </ul>
 *
 * <p>A request is collected while {@code entityInside} runs and applied on
 * {@link ServerTickEvent.Post}, after both the entity and its level have ticked, so the source
 * tick cannot overwrite the teleport. Each pending entry remembers which predicate admitted it
 * and is re-validated with that same predicate: a pearl return accepted from a creative player
 * (or from a Sable train) must not be dropped one tick later by the pedestrian rule.</p>
 */
public final class WarpGateReturnHandler {
    private static final int COOLDOWN_TICKS = 20;
    private static final Map<ServerPlayer, PendingReturn> PENDING = new HashMap<>();
    private static final Map<UUID, Integer> LAST_RETURN = new HashMap<>();

    private WarpGateReturnHandler() {}

    public static void register(IEventBus bus) {
        bus.addListener(WarpGateReturnHandler::onServerTick);
        bus.addListener(WarpGateReturnHandler::onLogout);
        bus.addListener(WarpGateReturnHandler::onServerStopping);
    }

    /**
     * Request a return for a pedestrian that stepped into a warp gate.
     *
     * @return {@code true} only when this call is the one that put the player into
     *     {@link #PENDING}; callers may use that to arm the gateway cooldown exactly once
     */
    public static boolean onPlayerTouchGate(ServerPlayer player) {
        return requestReturn(player, true);
    }

    /**
     * Request a return for a player who entered a wild end gateway in
     * {@code dimblend:rotating} in person.
     *
     * <p>The wild-gateway rule ignores creative mode and Sable sub-levels on purpose: a wild
     * gateway sits in the middle of nothing, so walking into one is a deliberate request. Only
     * {@link #isWildGatewayEligible} applies.</p>
     *
     * @return {@code true} only when this call is the one that put the player into
     *     {@link #PENDING}; callers may use that to arm the gateway cooldown exactly once
     */
    public static boolean onPlayerWildGateway(ServerPlayer player) {
        return requestReturn(player, false);
    }

    /**
     * Request a return for the owner of an ender pearl that flew into a wild end gateway in
     * {@code dimblend:rotating}.
     *
     * <p>Eligibility is the same {@link #isWildGatewayEligible} as the in-person path: alive and
     * not a spectator. Creative players and players riding a Sable sub-level are accepted, which
     * is the point — the throw is explicit, and a pearl that is ignored would otherwise emerge at
     * the vanilla exit and drag its owner after it.</p>
     *
     * @return {@code true} only when this call is the one that put the player into
     *     {@link #PENDING}; the caller must then discard the pearl, otherwise it emerges at the
     *     vanilla exit and drags the owner after it
     */
    public static boolean onPlayerPearlGateway(ServerPlayer player) {
        return requestReturn(player, false);
    }

    private static boolean requestReturn(ServerPlayer player, boolean requirePedestrian) {
        ServerLevel origin = player.serverLevel();
        int now = origin.getServer().getTickCount();
        boolean eligible = requirePedestrian ? canReturn(player) : canReturnFromWildGateway(player);
        if (!acceptsNewRequest(LAST_RETURN.get(player.getUUID()), now, eligible, PENDING.containsKey(player))) {
            return false;
        }
        PENDING.put(player, new PendingReturn(origin, requirePedestrian));
        return true;
    }

    private static boolean canReturn(ServerPlayer player) {
        return isPedestrian(player.isAlive(), player.isCreative(), player.isSpectator(),
                () -> SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) != null);
    }

    static boolean canReturnFromWildGateway(ServerPlayer player) {
        return isWildGatewayEligible(player.isAlive(), player.isSpectator());
    }

    static boolean isPedestrian(boolean alive, boolean creative, boolean spectator, BooleanSupplier onSable) {
        return alive && !creative && !spectator && !onSable.getAsBoolean();
    }

    /**
     * A wild gateway is pearl-only in practice, so any deliberate entry only needs a living,
     * non-spectating player: game mode and Sable sub-levels are deliberately not consulted.
     */
    static boolean isWildGatewayEligible(boolean alive, boolean spectator) {
        return alive && !spectator;
    }

    static boolean cooldownElapsed(@Nullable Integer last, int now) {
        return last == null || now - last >= COOLDOWN_TICKS;
    }

    /** Cooldown, eligibility and de-duplication of a new request, in that order. */
    static boolean acceptsNewRequest(@Nullable Integer last, int now, boolean eligible, boolean alreadyPending) {
        return cooldownElapsed(last, now) && eligible && !alreadyPending;
    }

    /**
     * Pick the predicate a pending request must keep satisfying on the next server tick.
     *
     * <p>{@code requirePedestrian} is {@code true} only for the built warp gate; both wild
     * entries (in person and via pearl) pass {@code false}. Kept pure so the "an entry accepted
     * from creative/on-train is not re-checked as a pedestrian" invariant is unit-testable.</p>
     */
    static boolean pendingStillEligible(boolean requirePedestrian, BooleanSupplier pedestrian, BooleanSupplier wild) {
        return requirePedestrian ? pedestrian.getAsBoolean() : wild.getAsBoolean();
    }

    /** What the wild-gateway routing decided for one entity. */
    enum WildGatewayAction {
        /** No return request; vanilla is still cancelled, the entity simply passes through. */
        PASS_THROUGH,
        /** A player stepped in: return them to spawn and arm the cooldown. */
        RETURN_PLAYER,
        /** An ender pearl of a same-level player flew in: discard it and return the owner. */
        RETURN_PEARL_OWNER
    }

    /** Which kind of entity reached the gateway. */
    enum WildGatewayEntity {
        PLAYER,
        ENDER_PEARL,
        OTHER
    }

    /**
     * Everything the wild-gateway routing depends on, with no engine object in it so the whole
     * matrix is unit-testable.
     *
     * @param rotatingDimension the gateway sits in {@code dimblend:rotating}
     * @param vanillaEndGateway the block is {@code minecraft:end_gateway}, not a warp gate
     * @param coolingDown the gateway block entity is inside its 40-tick teleport cooldown
     * @param entity what entered the block
     * @param pearlRemoved the pearl was already discarded (hit the ground, owner died, ...)
     * @param pearlOwnerIsSameLevelPlayer the pearl is still in flight with a {@link ServerPlayer}
     *     owner standing in the same level
     */
    record GatewayContact(
            boolean rotatingDimension,
            boolean vanillaEndGateway,
            boolean coolingDown,
            WildGatewayEntity entity,
            boolean pearlRemoved,
            boolean pearlOwnerIsSameLevelPlayer) {}

    static WildGatewayAction planWildGatewayContact(GatewayContact contact) {
        if (!contact.rotatingDimension() || !contact.vanillaEndGateway() || contact.coolingDown()) {
            return WildGatewayAction.PASS_THROUGH;
        }
        return switch (contact.entity()) {
            case PLAYER -> WildGatewayAction.RETURN_PLAYER;
            case ENDER_PEARL -> contact.pearlRemoved() || !contact.pearlOwnerIsSameLevelPlayer()
                    ? WildGatewayAction.PASS_THROUGH
                    : WildGatewayAction.RETURN_PEARL_OWNER;
            case OTHER -> WildGatewayAction.PASS_THROUGH;
        };
    }

    /**
     * Entry point for a wild end gateway in {@code dimblend:rotating}. Called from
     * {@code EndGatewayBlockMixin#entityInside} before vanilla can arm the hardcoded
     * {@code end_gateway_return}; the mixin then cancels vanilla's own {@code entityInside}, so
     * mobs, items, cooling gateways and rejected pearls never reach the {@code (100, 50, 0)}
     * teleport either.
     *
     * <p>Both wild entries go through the unrestricted {@link #isWildGatewayEligible} rule; the
     * built {@link dimblend.block.WarpGateBlock} keeps {@link #onPlayerTouchGate}'s pedestrian
     * rule.</p>
     */
    public static void onWildGatewayContact(ServerLevel level, BlockPos pos, BlockState state, Entity entity) {
        if (!(level.getBlockEntity(pos) instanceof TheEndGatewayBlockEntity gateway)) {
            return;
        }
        WildGatewayEntity kind;
        boolean pearlRemoved = false;
        boolean sameLevelPlayerOwner = false;
        if (entity instanceof ServerPlayer) {
            kind = WildGatewayEntity.PLAYER;
        } else if (entity instanceof ThrownEnderpearl pearl) {
            kind = WildGatewayEntity.ENDER_PEARL;
            pearlRemoved = pearl.isRemoved();
            sameLevelPlayerOwner = !pearlRemoved
                    && pearl.getOwner() instanceof ServerPlayer owner
                    && owner.serverLevel() == level;
        } else {
            kind = WildGatewayEntity.OTHER;
        }
        GatewayContact contact = new GatewayContact(
                level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL),
                state.is(Blocks.END_GATEWAY),
                gateway.isCoolingDown(),
                kind,
                pearlRemoved,
                sameLevelPlayerOwner);
        switch (planWildGatewayContact(contact)) {
            case RETURN_PLAYER -> {
                if (entity instanceof ServerPlayer player && onPlayerWildGateway(player)) {
                    TheEndGatewayBlockEntity.triggerCooldown(level, pos, state, gateway);
                }
            }
            case RETURN_PEARL_OWNER -> {
                if (entity instanceof ThrownEnderpearl pearl
                        && pearl.getOwner() instanceof ServerPlayer owner
                        && onPlayerPearlGateway(owner)) {
                    // Discard in the same tick the request is accepted. A pearl that survives
                    // would keep its flight and emerge at the exit, pulling the owner after it
                    // and applying vanilla's 5 fall damage.
                    pearl.discard();
                    TheEndGatewayBlockEntity.triggerCooldown(level, pos, state, gateway);
                }
            }
            case PASS_THROUGH -> {
                // Vanilla is still cancelled by the caller; nothing to do here.
            }
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) {
            return;
        }
        // entityInside may run mid-move, including for packet-driven moves. Teleport once both
        // entity and level ticks have finished so the source tick cannot overwrite the move.
        var requests = Map.copyOf(PENDING);
        PENDING.clear();
        requests.forEach((player, pending) -> {
            if (pending.origin().getServer() != event.getServer() || !pending.accepts(player)) {
                return;
            }
            LAST_RETURN.put(player.getUUID(), event.getServer().getTickCount());
            returnToSpawn(player);
        });
    }

    /** The whole effect of a warp gate. Also used by {@link TrainRelogRecovery}. */
    static void returnToSpawn(ServerPlayer player) {
        DimensionTransition personal = CoopPlayerSpawning.hasPersonalSpawn(player) ? personalSpawn(player) : null;
        player.stopRiding();
        // Sable's ServerPlayer#tick HEAD replays the tracked sub-level's pose delta onto whatever
        // position the player holds, so a train the player just left must be dropped before the
        // teleport; otherwise the first tick at spawn shoves them by the train's movement. Both
        // branches below (connection.teleport for one level, changeDimension across levels) leave
        // trackingSubLevel untouched, hence the explicit clear. A moving destination bed is
        // re-attached afterwards by the freeze callback inside MovingSpawn.resolve.
        if (ModList.get().isLoaded("sable")) {
            MovingSpawn.clearTrackingSubLevel(player);
        }
        if (usablePersonalSpawn(personal != null, personal != null && personal.missingRespawnBlock())
                && player.changeDimension(personal) != null) {
            CoopPlayerSpawning.resetMotion(player);
            return;
        }

        // A server travel rule may decline a cross-dimension personal spawn. A rotating ground
        // landing still lets the pedestrian leave the gate safely in that case.
        ServerLevel rotating = CoopPlayerSpawning.rotatingLevel(player);
        Optional<Vec3> ground = CoopTrainSpawnLocator.findLanding(rotating)
                .or(() -> CoopTrainSpawnLocator.findDepotLanding(rotating));
        DimensionTransition fallback = rotating != null && ground.isPresent()
                ? new DimensionTransition(rotating, ground.get(), Vec3.ZERO, player.getYRot(), 0.0F,
                        DimensionTransition.DO_NOTHING)
                : new DimensionTransition(player.serverLevel().getServer().overworld(), player,
                        DimensionTransition.DO_NOTHING);
        if (player.changeDimension(fallback) == null) {
            player.changeDimension(new DimensionTransition(player.serverLevel(), player, DimensionTransition.DO_NOTHING));
        }
        CoopPlayerSpawning.resetMotion(player);
    }

    static boolean usablePersonalSpawn(boolean hasRespawnPoint, boolean missingRespawnBlock) {
        return hasRespawnPoint && !missingRespawnBlock;
    }

    @Nullable
    private static DimensionTransition personalSpawn(ServerPlayer player) {
        if (ModList.get().isLoaded("sable") && MovingSpawn.hasTrackingPoint(player)) {
            return MovingSpawn.resolve(player);
        }
        // NeoForge only spends an anchor charge when keepInventory is false.
        return player.findRespawnPositionAndUseSpawnBlock(true, DimensionTransition.DO_NOTHING);
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity());
        LAST_RETURN.remove(event.getEntity().getUUID());
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        PENDING.clear();
        LAST_RETURN.clear();
    }

    /**
     * One accepted request. {@code requirePedestrian} remembers which predicate admitted it
     * ({@code true} = built warp gate's pedestrian rule, {@code false} = wild gateway rule) so
     * the tick re-validation cannot disagree with the admission.
     */
    private record PendingReturn(ServerLevel origin, boolean requirePedestrian) {
        boolean accepts(ServerPlayer player) {
            return player.serverLevel() == this.origin
                    && pendingStillEligible(this.requirePedestrian, () -> canReturn(player),
                            () -> canReturnFromWildGateway(player));
        }
    }
}
