package dimblend.experience.mixin.compat.water;

import java.util.List;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.minhnh.yetanotherthirst.core.purity.WaterPurity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.mikoalopex.createfirefightingadd.content.fluids.water_intake.WaterIntakeBlockEntity", remap = false)
public abstract class IntakeGogglesWaterMixin extends KineticBlockEntity {

    private IntakeGogglesWaterMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        super.addToGoggleTooltip(tooltip, sneaking);
        tooltip.add(Component.literal("    ").append(WaterPurity.purityComponent(0)));
        return true;
    }
}
