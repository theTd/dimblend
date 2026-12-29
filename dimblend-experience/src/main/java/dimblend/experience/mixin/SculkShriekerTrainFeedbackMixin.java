package dimblend.experience.mixin;

import dimblend.experience.compat.create.TrainSculkAttribution;
import dimblend.experience.compat.sable.TrainSculkShriekerHelper;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.SculkShriekerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 批次 1229 N7/N8：
 * <ol>
 *   <li>当列车汽笛/柴油机（或车上玩家）触发尖啸器时，记住归属玩家并将超距尖啸音、黑暗与回复音
 *       同步至 40~128 格外的车上归属/同编组乘客；</li>
 *   <li>召唤监守者时严格避开全部 Sable 列车禁区，并在车上玩家周围实心地面破土生成。</li>
 * </ol>
 */
@Mixin(SculkShriekerBlockEntity.class)
public abstract class SculkShriekerTrainFeedbackMixin extends BlockEntity {

    @Shadow
    private int warningLevel;

    @Unique
    @Nullable
    private UUID dimblend$lastShriekPlayerId;

    @Unique
    private boolean dimblend$lastShriekFromTrain;

    protected SculkShriekerTrainFeedbackMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "tryShriek",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/SculkShriekerBlockEntity;shriek(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;)V"),
            require = 1, allow = 1)
    private void dimblend$recordShriekAttribution(ServerLevel level, @Nullable ServerPlayer player, CallbackInfo ci) {
        this.dimblend$lastShriekPlayerId = player == null ? null : player.getUUID();
        this.dimblend$lastShriekFromTrain = player != null
                && TrainSculkAttribution.isTrainRelatedShriek(level, this.worldPosition, player);
    }

    @Inject(method = "shriek", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$relayRemoteShriekSound(ServerLevel level, @Nullable Entity sourceEntity, CallbackInfo ci) {
        if (this.dimblend$lastShriekFromTrain && this.dimblend$lastShriekPlayerId != null) {
            TrainSculkShriekerHelper.relayShriekSound(level, this.worldPosition, this.dimblend$lastShriekPlayerId);
        }
    }

    @Inject(method = "tryRespond", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$relayRemoteDarknessAndReply(ServerLevel level, CallbackInfo ci) {
        if (this.warningLevel > 0 && this.dimblend$lastShriekFromTrain && this.dimblend$lastShriekPlayerId != null) {
            TrainSculkShriekerHelper.relayRespondEffects(
                    level, this.worldPosition, this.warningLevel, this.dimblend$lastShriekPlayerId, true);
        }
    }

    @Inject(method = "trySummonWarden", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$summonWardenClearOfTrains(ServerLevel level, CallbackInfoReturnable<Boolean> cir) {
        if (this.warningLevel < 4) {
            return;
        }
        Optional<Boolean> handled = TrainSculkShriekerHelper.trySummonWardenSafely(
                level, this.worldPosition, this.dimblend$lastShriekPlayerId, this.dimblend$lastShriekFromTrain);
        handled.ifPresent(cir::setReturnValue);
    }
}
