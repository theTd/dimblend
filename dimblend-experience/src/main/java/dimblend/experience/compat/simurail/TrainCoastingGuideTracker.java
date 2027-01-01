package dimblend.experience.compat.simurail;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.compat.sable.SableWorldPosition;
import dimblend.experience.mixin.compat.simurail.AutomaticCouplerPartnerAccessor;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 列车指南「空档滑行」（{@code guide/train/coasting}）服务端追踪器（Batch 0101）。
 *
 * <p>仅在玩家已完成「威胁-龙息」（{@link GuideAdvancements#END_ENDER_BRAKE}）且尚未解锁本卡时采样，
 * 避免前置未达成前提前追踪或带来任何额外开销。</p>
 */
public final class TrainCoastingGuideTracker {

    public static final ResourceLocation COASTING_CARD = GuideAdvancements.id("guide/train/coasting");

    private static final class CoastState {
        ResourceKey<Level> dimension;
        UUID subLevelId;
        BlockPos anchorBlockPos;
        Vec3 lastAnchorWorldPos;
        double accumulatedDistance;

        CoastState(ResourceKey<Level> dimension, UUID subLevelId, BlockPos anchorBlockPos, Vec3 worldPos) {
            this.dimension = dimension;
            this.subLevelId = subLevelId;
            this.anchorBlockPos = anchorBlockPos.immutable();
            this.lastAnchorWorldPos = worldPos;
            this.accumulatedDistance = 0.0D;
        }
    }

    private static final Map<UUID, CoastState> PLAYER_STATES = new HashMap<>();
    private static boolean registered;

    private TrainCoastingGuideTracker() {
    }

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(TrainCoastingGuideTracker::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(TrainCoastingGuideTracker::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(TrainCoastingGuideTracker::onChangedDimension);
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> PLAYER_STATES.clear());
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID playerId = player.getUUID();
        if (!player.isAlive() || player.isSpectator()) {
            PLAYER_STATES.remove(playerId);
            return;
        }
        // 严格门控：必须先完成「威胁-龙息」并出现后才开始追踪，绝不提前累计或完成。
        if (!GuideAdvancements.isDone(player, GuideAdvancements.END_ENDER_BRAKE)
                || !GuideAdvancements.isPending(player, COASTING_CARD)) {
            PLAYER_STATES.remove(playerId);
            return;
        }

        ServerLevel level = player.serverLevel();
        ServerSubLevel sub = resolvePlayerSubLevel(player);
        if (sub == null || sub.isRemoved()) {
            PLAYER_STATES.remove(playerId);
            return;
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            PLAYER_STATES.remove(playerId);
            return;
        }
        Set<ServerSubLevel> forceLoaded = new HashSet<>(container.collectForceLoadedSubLevels());
        if (!forceLoaded.contains(sub)) {
            PLAYER_STATES.remove(playerId);
            return;
        }

        // 沿自动车钩收集相连的强加载车厢编组（单节未联挂车厢即为 {sub} 自身）：
        // 这样既支持单节 >4 转向架，也支持多节联挂编组，且不会被动力车头推着的无动力车厢误判为空档。
        Set<ServerSubLevel> consist = collectForceLoadedConsist(sub, container, forceLoaded);
        int bogeyCount = 0;
        boolean anyPropelled = false;
        boolean anyBraked = false;
        BlockPos anchorBogeyPos = null;

        for (ServerSubLevel car : consist) {
            for (var actor : car.getPlot().getBlockEntityActors()) {
                if (!(actor instanceof PhysicsBogeyBlockEntity bogey) || bogey.isRemoved()) {
                    continue;
                }
                bogeyCount++;
                if (car == sub && anchorBogeyPos == null) {
                    anchorBogeyPos = bogey.getBlockPos();
                }
                if (TrainCoastingGuideRules.isBogeyPropelling(bogey.getSpeed(), bogey.isOverStressed())) {
                    anyPropelled = true;
                }
                if (TrainCoastingGuideRules.isBogeyBraking(
                        bogey.getBrakeStrength(), TrainDeadmanBrake.isLatched(bogey))) {
                    anyBraked = true;
                }
            }
        }
        if (anchorBogeyPos == null) {
            // 若玩家当前站在编组内无转向架的车厢上，取该车厢内一个固定方块坐标作为锚点。
            anchorBogeyPos = pickSubLevelAnchor(sub);
        }
        if (anchorBogeyPos == null
                || !TrainCoastingGuideRules.qualifiesForCoasting(true, bogeyCount, anyPropelled, anyBraked)) {
            PLAYER_STATES.remove(playerId);
            return;
        }

        // 投影车厢自身固定锚点方块的世界坐标：玩家在静止车厢上走动位移恒为 0，随车滑行才累计真实位移。
        Vec3 worldPos = SableWorldPosition.project(level, Vec3.atCenterOf(anchorBogeyPos));
        UUID subId = sub.getUniqueId();
        CoastState state = PLAYER_STATES.get(playerId);
        if (state == null
                || !level.dimension().equals(state.dimension)
                || !subId.equals(state.subLevelId)
                || !anchorBogeyPos.equals(state.anchorBlockPos)) {
            PLAYER_STATES.put(playerId, new CoastState(level.dimension(), subId, anchorBogeyPos, worldPos));
            return;
        }
        double step = worldPos.distanceTo(state.lastAnchorWorldPos);
        state.lastAnchorWorldPos = worldPos;
        state.accumulatedDistance = TrainCoastingGuideRules.accumulateStep(state.accumulatedDistance, step);
        if (TrainCoastingGuideRules.hasReachedDistance(state.accumulatedDistance)) {
            PLAYER_STATES.remove(playerId);
            GuideAdvancements.grant(player, COASTING_CARD);
        }
    }

    @Nullable
    private static ServerSubLevel resolvePlayerSubLevel(ServerPlayer player) {
        SubLevel sub = Sable.HELPER.getTrackingOrVehicleSubLevel(player);
        if (sub == null) {
            sub = Sable.HELPER.getContaining(player);
        }
        return sub instanceof ServerSubLevel serverSub ? serverSub : null;
    }

    private static Set<ServerSubLevel> collectForceLoadedConsist(ServerSubLevel seed,
            ServerSubLevelContainer container, Set<ServerSubLevel> forceLoaded) {
        Set<ServerSubLevel> result = new HashSet<>();
        ArrayDeque<ServerSubLevel> queue = new ArrayDeque<>();
        result.add(seed);
        queue.add(seed);
        while (!queue.isEmpty() && result.size() < 64) {
            ServerSubLevel cur = queue.poll();
            for (var actor : cur.getPlot().getBlockEntityActors()) {
                if (actor instanceof AutomaticCouplerBlockEntity coupler && !coupler.isRemoved()) {
                    UUID partnerId = ((AutomaticCouplerPartnerAccessor) coupler).dimblend$getPartnerSubLevelId();
                    if (partnerId == null) {
                        continue;
                    }
                    SubLevel partner = container.getSubLevel(partnerId);
                    if (partner instanceof ServerSubLevel serverPartner
                            && !serverPartner.isRemoved()
                            && forceLoaded.contains(serverPartner)
                            && result.add(serverPartner)) {
                        queue.add(serverPartner);
                    }
                }
            }
        }
        return result;
    }

    @Nullable
    private static BlockPos pickSubLevelAnchor(ServerSubLevel sub) {
        for (var actor : sub.getPlot().getBlockEntityActors()) {
            if (actor instanceof net.minecraft.world.level.block.entity.BlockEntity be && !be.isRemoved()) {
                return be.getBlockPos();
            }
        }
        return null;
    }

    private static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PLAYER_STATES.remove(player.getUUID());
        }
    }

    private static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PLAYER_STATES.remove(player.getUUID());
        }
    }
}
