package dimblend.experience.compat.jei;

import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluid;

record BurnerFuelEntry(ResourceLocation id, List<Fluid> fluids, HeatLevel heatLevel) {}
