package dimblend.experience.compat.connected;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

public final class BasicBurnerFluidVessel {
    private static final ResourceLocation VESSEL = ResourceLocation.parse("create_connected:fluid_vessel");

    public static boolean accepts(BlockState above) {
        return accepts(BuiltInRegistries.BLOCK.getKey(above.getBlock()));
    }

    static boolean accepts(ResourceLocation id) {
        return VESSEL.equals(id);
    }

    private BasicBurnerFluidVessel() {}
}
