package dimblend.experience.compat.create;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

public final class PlatinumFluidTankBoilerRules {
    private static final ResourceLocation PLATINUM = ResourceLocation.parse("createpropulsion:platinum_fluid_tank");

    public static boolean isPlatinum(BlockState state) {
        return isPlatinum(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    static boolean isPlatinum(ResourceLocation id) {
        return PLATINUM.equals(id);
    }

    private PlatinumFluidTankBoilerRules() {}
}
