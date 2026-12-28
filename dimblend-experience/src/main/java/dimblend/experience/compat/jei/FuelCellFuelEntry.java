package dimblend.experience.compat.jei;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluid;

/** 一种 CDG 燃料在燃料电池（createpropulsion:coral_generator）上的实时产电（FE/s，已含额外折损）。 */
record FuelCellFuelEntry(ResourceLocation id, List<Fluid> fluids, double fePerSec) {
}