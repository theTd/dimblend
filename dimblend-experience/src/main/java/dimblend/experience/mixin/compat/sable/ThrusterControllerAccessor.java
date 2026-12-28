package dimblend.experience.mixin.compat.sable;

import dev.propulsionteam.propulsionsimulated.content.thruster.creative_thruster.CreativeThrusterBlockEntity;
import dev.propulsionteam.propulsionsimulated.content.thruster.thruster.ThrusterBlockEntity;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read the address before CP's getControllerBE can request a chunk. */
@Mixin(value = {ThrusterBlockEntity.class, CreativeThrusterBlockEntity.class}, remap = false)
public interface ThrusterControllerAccessor {
    @Accessor("controllerPos")
    BlockPos dimblend$controllerPos();
}
