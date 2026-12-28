package dimblend.experience.client.sable;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dimblend.experience.compat.connected.LinkedTransmitterDebugSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Vector3d;
import toni.sodiumdynamiclights.DynamicLightSource;
import toni.sodiumdynamiclights.SodiumDynamicLights;

/** One additional SDL source in absolute plot coordinates, only for the local player. */
public final class SablePlayerDynamicLight implements DynamicLightSource {
    private final SablePlayerDynamicLightController<ClientSubLevel> controller =
            new SablePlayerDynamicLightController<>();
    private ClientLevel level;
    private boolean riding;

    private SablePlayerDynamicLight() {}

    public static void register() {
        var mirror = new SablePlayerDynamicLight();
        NeoForge.EVENT_BUS.addListener(mirror::tick);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> mirror.remove());
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof ClientLevel closing && closing == mirror.level) {
                mirror.remove();
            }
        });
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (level != null && level != mc.level) {
            remove();
        }
        var player = mc.player;
        if (!LinkedTransmitterDebugSettings.sablePlayerDynamicLight() || mc.level == null
                || player == null || player.level() != mc.level || !player.isAlive() || player.isRemoved()
                || !(player instanceof DynamicLightSource source) || !source.sdl$isDynamicLightEnabled()) {
            remove();
            return;
        }
        int light = source.sdl$getLuminance();
        if (light <= 0) {
            remove();
            return;
        }

        var attached = SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);
        ClientSubLevel last = controller.carriage();
        boolean jumping = attached == null && last != null && !last.isRemoved() && !player.onGround()
                && !riding && !player.isPassenger()
                && SablePlayerDynamicLightController.isNearCarriage(last.boundingBox(), player.getBoundingBox());
        ClientSubLevel current = controller.resolve(attached instanceof ClientSubLevel sub ? sub : null, jumping);
        if (current == null || current.isRemoved() || current.getLevel() != mc.level) {
            remove();
            return;
        }

        var eye = current.logicalPose().transformPositionInverse(new Vector3d(player.getX(), player.getEyeY(), player.getZ()));
        var box = current.getPlot().getBoundingBox();
        var plot = new SablePlayerDynamicLightController.Bounds(box.minX(), box.minY(), box.minZ(),
                box.maxX(), box.maxY(), box.maxZ());
        level = mc.level;
        riding = player.isPassenger();
        controller.update(current, plot, eye.x, eye.y, eye.z, light);
        if (!sdl$isDynamicLightEnabled()) {
            SodiumDynamicLights.get().addLightSource(this);
        }
    }

    private void remove() {
        if (level == null) {
            return;
        }
        controller.clear();
        // SDL removes under its write lock and calls scheduleTrackedChunksRebuild. Flush also
        // covers a source already evicted by SDL during a level transition.
        SodiumDynamicLights.get().removeLightSource(this);
        sodiumdynamiclights$scheduleTrackedChunksRebuild(Minecraft.getInstance().levelRenderer);
        level = null;
        riding = false;
    }

    @Override public double sdl$getDynamicLightX() { return controller.sample().x(); }
    @Override public double sdl$getDynamicLightY() { return controller.sample().y(); }
    @Override public double sdl$getDynamicLightZ() { return controller.sample().z(); }
    @Override public Level sdl$getDynamicLightLevel() { return level; }
    @Override public int sdl$getLuminance() { return controller.sample().light(); }
    @Override public void sdl$resetDynamicLight() { controller.clear(); }
    @Override public void sdl$dynamicLightTick() {} // Driven by ClientTickEvent.Post.
    @Override public boolean sdl$shouldUpdateDynamicLight() { return controller.dirty(); }

    @Override
    public boolean sodiumdynamiclights$updateDynamicLight(LevelRenderer renderer) {
        // updateAll holds SDL's read lock. Never add/remove a source in this callback.
        return controller.flush(s -> SodiumDynamicLights.scheduleChunkRebuild(renderer, s.x(), s.y(), s.z()));
    }

    @Override
    public void sodiumdynamiclights$scheduleTrackedChunksRebuild(LevelRenderer renderer) {
        controller.clear();
        sodiumdynamiclights$updateDynamicLight(renderer);
    }
}
