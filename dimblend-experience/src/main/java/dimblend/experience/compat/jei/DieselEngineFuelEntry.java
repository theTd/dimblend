package dimblend.experience.compat.jei;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluid;

/** 一种燃料在某台柴油引擎上的单台额定值；{@code burnPerTick} 单位 mB/t。 */
record DieselEngineFuelEntry(ResourceLocation id, List<Fluid> fluids, float speed, float strength,
        float burnPerTick) {}
