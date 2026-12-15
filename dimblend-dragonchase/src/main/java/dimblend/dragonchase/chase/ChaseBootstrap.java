package dimblend.dragonchase.chase;

import dimblend.api.BandNextLaneReveal;
import dimblend.api.NonCrewCarriages;
import dimblend.dragonchase.api.DragonChaseTuning;
import dimblend.dragonchase.command.DragonChaseCommand;
import dimblend.dragonchase.entity.ChaseDragons;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Wires the chase: the dragon listener, the per-level director tick, the spawn pause, the debug
 * command and the shutdown marker cleanup.
 *
 * <p>The mod bus is taken for symmetry with the other bootstraps but nothing here is a mod-bus
 * event: all of them are game-bus events, so they are added to {@link NeoForge#EVENT_BUS}.
 *
 * <p>Cross-mod wiring: {@code NonCrewCarriages.installUnticketGuard} answers "this sub-level keeps
 * its loading tickets" for the nest, so {@code dimblend}'s region purge cannot unticket a
 * {@code WAITING}/{@code ACTIVE} nest and silently abandon the chase. The id set the speed floor
 * reads is a different question and is installed by {@code CarriageBootstrap}, next to the registry
 * it answers from. {@code BandNextLaneReveal} is the HUD's reveal switch: this mod owns the tune
 * ({@code reveal_end_region}, default on) and installs a live lookup, so a save without this mod
 * keeps the old "未知" behaviour.
 */
public final class ChaseBootstrap {
    public static void init(IEventBus modEventBus) {
        ChaseDragons.setListener(new ChaseListener());
        NeoForge.EVENT_BUS.addListener(ChaseDirector::onLevelTick);
        NeoForge.EVENT_BUS.addListener(ChaseWorldCrystals::onEntityLeave);
        NeoForge.EVENT_BUS.addListener(ChaseWorldCrystals::onEntityJoin);
        // LOWEST: no later listener may re-enable a spawn this rule denied (§4).
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ChaseSpawnRule::onFinalizeSpawn);
        NeoForge.EVENT_BUS.addListener(ChaseSpawnRule::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(ChaseSpawnRule::onServerStopping);
        NeoForge.EVENT_BUS.addListener(ChaseDirector::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(ChaseDirector::onServerStopping);
        NeoForge.EVENT_BUS.addListener(ChaseDirector::onServerStopped);
        // Chase BGM sync: a reconnect or a dimension change must start/stop the current track on
        // that player's client without waiting for the next phase transition.
        NeoForge.EVENT_BUS.addListener(ChaseDirector::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(ChaseDirector::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(ChaseDirector::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(ChaseDirector::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(DragonChaseCommand::register);
        NonCrewCarriages.installUnticketGuard(ChaseDirector::isNestForceLoadProtected);
        // HUD 的随机末地揭示开关由本 mod 的 reveal_end_region 调参持有，面板改完下一 tick 就生效。
        BandNextLaneReveal.install(DragonChaseTuning::revealEndRegion);
    }

    private ChaseBootstrap() {
    }
}
