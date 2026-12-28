package dimblend.experience.mixin.compat.simulated;

import dev.ryanhcode.sable.api.physics.force.ForceGroup;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup.PointForce;
import java.util.List;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * simulated 1.3.0 {@code DiagramDataPacket}（record）的 {@code private final Map forces}。
 * 只换引用、不改原表：单人游戏里同一个包对象可能还在给局域网玩家编码。
 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.network.packets.contraption_diagram.DiagramDataPacket", remap = false)
public interface DiagramDataPacketAccessor {

    @Accessor(value = "forces", remap = false)
    Map<ForceGroup, List<PointForce>> dimblend$forces();

    @Mutable
    @Accessor(value = "forces", remap = false)
    void dimblend$setForces(Map<ForceGroup, List<PointForce>> forces);
}
