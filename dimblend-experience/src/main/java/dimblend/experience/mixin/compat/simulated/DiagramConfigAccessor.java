package dimblend.experience.mixin.compat.simulated;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** simulated 1.3.0 {@code DiagramConfig} 的 {@code private final List enabledForceGroups}。 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.entities.diagram.DiagramConfig", remap = false)
public interface DiagramConfigAccessor {

    @Accessor(value = "enabledForceGroups", remap = false)
    List<ResourceLocation> dimblend$enabledForceGroups();

    @Mutable
    @Accessor(value = "enabledForceGroups", remap = false)
    void dimblend$setEnabledForceGroups(List<ResourceLocation> groups);
}
