package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlock;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.cdg.SmallDieselTopInputRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 批次 1229 N2：水平小型柴油机顶部存在流体输入源时，把顶部 13..16px 连接管段补进轮廓/碰撞盒。
 */
@Mixin(DieselEngineBlock.class)
public abstract class DieselEngineTopShapeMixin {

    @ModifyReturnValue(method = "getShape", at = @At("RETURN"), require = 4, allow = 4)
    private VoxelShape dimblend$includeTopPipeSegment(
            VoxelShape original, BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (SmallDieselTopInputRules.hasTopFluidSource(level, pos, state)) {
            return Shapes.or(original, SmallDieselTopInputRules.TOP_PIPE_SHAPE);
        }
        return original;
    }
}
