package dimblend.experience.mixin.client.compat.create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.simpleRelays.encased.EncasedCogRenderer;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dimblend.experience.client.compat.create.EncasedCogwheelPartialModels;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 套壳小齿轮 BER 回退渲染防穿模（2026-12-30）：仅当模型为 {@code SHAFTLESS_COGWHEEL}（小齿轮）时
 * 替换为径向 0.865× 内缩模型，与 {@link EncasedCogVisualMixin} 在 Flywheel 开关下表现一致。
 */
@Mixin(value = EncasedCogRenderer.class, remap = false)
public abstract class EncasedCogRendererMixin {

    @WrapOperation(
            method = "getRotatedModel(Lcom/simibubi/create/content/kinetics/simpleRelays/SimpleKineticBlockEntity;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/createmod/catnip/render/SuperByteBuffer;",
            at = @At(value = "INVOKE",
                    target = "Lnet/createmod/catnip/render/CachedBuffers;partialFacingVertical(Ldev/engine_room/flywheel/lib/model/baked/PartialModel;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Lnet/createmod/catnip/render/SuperByteBuffer;"),
            require = 1,
            allow = 1)
    private SuperByteBuffer dimblend$useTrimmedSmallCogModel(
            PartialModel partial, BlockState state, Direction facing, Operation<SuperByteBuffer> original) {
        return original.call(EncasedCogwheelPartialModels.resolveSmallEncasedModel(partial), state, facing);
    }
}
