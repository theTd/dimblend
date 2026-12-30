package dimblend.experience.client.compat.coldsweat;

import com.momosoftworks.coldsweat.core.init.ModParticleTypes;
import dimblend.blocks.compat.rail.TrainTubeActiveVent;
import dimblend.blocks.compat.rail.TrainTubeClimateBridge;
import dimblend.blocks.compat.rail.TrainTubeClimateMode;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * 列车加压管道活跃出风口的客户端烟囱粒子（对齐 Cold Sweat {@code HearthBlockEntity#tickParticles}）。
 */
public final class TrainHvacClientParticles {

    @Nullable
    private static ResourceKey<Level> currentDimension;
    private static List<TrainTubeActiveVent> activeVents = List.of();

    private TrainHvacClientParticles() {
    }

    public static void register() {
        TrainTubeClimateBridge.installClientVentListener((dimension, vents) -> {
            currentDimension = dimension;
            activeVents = vents == null ? List.of() : List.copyOf(vents);
        });
        NeoForge.EVENT_BUS.addListener(TrainHvacClientParticles::onClientTickPost);
    }

    private static void onClientTickPost(ClientTickEvent.Post event) {
        if (activeVents.isEmpty() || currentDimension == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null || mc.isPaused() || !level.dimension().location().equals(currentDimension.location())) {
            return;
        }
        if (mc.options.particles().get() == ParticleStatus.MINIMAL) {
            return;
        }
        RandomSource rand = level.random;
        for (TrainTubeActiveVent vent : activeVents) {
            if (rand.nextDouble() >= 0.16) {
                continue;
            }
            BlockPos airPos = vent.airPos();
            Direction face = vent.outletFace().getOpposite();
            double x = airPos.getX() + 0.5 + face.getStepX() * 0.35 + (rand.nextDouble() - 0.5) / 4.0;
            double y = airPos.getY() + 0.5 + face.getStepY() * 0.35 + (rand.nextDouble() - 0.5) / 4.0;
            double z = airPos.getZ() + 0.5 + face.getStepZ() * 0.35 + (rand.nextDouble() - 0.5) / 4.0;
            if (vent.mode() == TrainTubeClimateMode.HOT) {
                level.addParticle(ModParticleTypes.SMOKESTACK_WARM.get(), x, y, z, 0.0, 0.0, 0.0);
            } else if (vent.mode() == TrainTubeClimateMode.COLD) {
                level.addParticle(ModParticleTypes.SMOKESTACK_COLD.get(), x, y, z, 0.0, 0.04, 0.0);
            }
        }
    }
}
