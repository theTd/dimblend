package dimblend.experience.mixin.client;

import dimblend.experience.client.compat.copycat.MissingParticleTextureHelper;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 客户端材质丢失粒子兜底（2026-12-30）：
 * 任意方块粒子在构造或 {@code updateSprite} 后若落到 {@code MissingTextureAtlasSprite}，
 * 优先解析该位置伪装方块的真实伪装材质并重新染色，否则统一替换为 {@code create:block/copycat_base} 伪装底框材质。
 */
@Mixin(TerrainParticle.class)
public abstract class TerrainParticleMissingTextureMixin extends TextureSheetParticle {

    protected TerrainParticleMissingTextureMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    @Inject(
            method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDDLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V",
            at = @At("RETURN"),
            require = 1,
            allow = 1)
    private void dimblend$replaceMissingInitSprite(
            ClientLevel level, double x, double y, double z, double xSpeed, double ySpeed, double zSpeed,
            BlockState state, BlockPos pos, CallbackInfo ci) {
        this.dimblend$applyMissingFallback(state, pos);
    }

    @Inject(
            method = "updateSprite(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/client/particle/TerrainParticle;",
            at = @At("RETURN"),
            require = 1,
            allow = 1)
    private void dimblend$replaceMissingUpdatedSprite(
            BlockState state, BlockPos pos, CallbackInfoReturnable<TerrainParticle> cir) {
        this.dimblend$applyMissingFallback(state, pos);
    }

    @Unique
    private void dimblend$applyMissingFallback(BlockState state, BlockPos pos) {
        MissingParticleTextureHelper.Replacement replacement =
                MissingParticleTextureHelper.resolveIfMissing(this.level, state, pos, this.sprite);
        if (replacement != null) {
            this.setSprite(replacement.sprite());
            this.rCol = replacement.rCol();
            this.gCol = replacement.gCol();
            this.bCol = replacement.bCol();
        }
    }
}
