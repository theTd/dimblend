package dimblend.experience.mixin.compat.water;

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.logistics.depot.DepotBehaviour;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = DepotBehaviour.class, remap = false)
public interface DepotWaterAccessor {

    @Accessor("incoming")
    List<TransportedItemStack> dimblend$getIncoming();
}
