package dimblend.experience.mixin.compat.railways;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import dimblend.experience.compat.railways.WideGaugeTrackCollisionRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 批次 1229 N5：宽轨（{@code WideGaugeTrackBlock}）非空碰撞箱横向扩宽至三格，厚度不变；
 * 原本空碰撞箱（坡道、无碰撞基底等）维持空形状。
 */
@Pseudo
@Mixin(targets = "com.railwayteam.railways.content.custom_tracks.wide_gauge.WideGaugeTrackBlock", remap = false)
public abstract class WideGaugeTrackCollisionMixin {

    @ModifyReturnValue(
            method = "getCollisionShape(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("RETURN"),
            require = 2, allow = 2)
    private VoxelShape dimblend$widenTrackCollision(
            VoxelShape original, BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (original == null || original.isEmpty() || !state.hasProperty(TrackBlock.SHAPE)) {
            return original;
        }
        TrackShape shape = state.getValue(TrackBlock.SHAPE);
        return WideGaugeTrackCollisionRules.expandIfNonEmpty(original, shape);
    }
}
