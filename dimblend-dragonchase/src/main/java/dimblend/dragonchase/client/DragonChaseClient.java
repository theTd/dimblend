package dimblend.dragonchase.client;

import dimblend.dragonchase.DragonChaseClientReceivers;
import dimblend.dragonchase.DragonChaseRegistries;
import dimblend.dragonchase.client.music.ClientChaseMusicController;
import net.minecraft.client.renderer.entity.DragonFireballRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.projectile.DragonFireball;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * Client-only wiring: renderers for both entity types plus resetting the crystal-beam cache on
 * logout. Only called on the physical client ({@code DimBlendDragonChase}).
 */
public final class DragonChaseClient {
    public static void init(IEventBus modEventBus) {
        ClientChaseMusicController.init();
        DragonChaseClientReceivers.install(new DragonChaseClientReceivers(
                ClientCrystalBeams::accept, ClientCrystalMounts::accept,
                payload -> ClientChaseMusicController.accept(payload.phase(), payload.track(), payload.crossfade()),
                ClientWorldCrystalPillars::accept));
        modEventBus.addListener(DragonChaseClient::onRegisterRenderers);
        NeoForge.EVENT_BUS.addListener(ClientCrystalMounts::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientCrystalMounts::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(WorldCrystalPillarRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel().isClientSide()) {
                ClientCrystalBeams.reset();
                ClientCrystalMounts.reset();
                ClientWorldCrystalPillars.reset();
            }
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            ClientCrystalBeams.reset();
            ClientCrystalMounts.reset();
            ClientWorldCrystalPillars.reset();
        });
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        // The dragon and its fireball are EnderDragon / DragonFireball subclasses, so the vanilla
        // renderers apply unchanged (the dragon one is wrapped to add the per-crystal beams).
        EntityRendererProvider<EnderDragon> dragonRenderer = ChaseDragonRenderer::new;
        event.registerEntityRenderer(DragonChaseRegistries.CHASE_DRAGON.get(), dragonRenderer);
        EntityRendererProvider<DragonFireball> fireballRenderer = DragonFireballRenderer::new;
        event.registerEntityRenderer(DragonChaseRegistries.DRAGON_FIREBALL.get(), fireballRenderer);
    }

    private DragonChaseClient() {
    }
}
