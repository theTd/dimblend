package dimblend.experience.mixin.exploration;

import dimblend.experience.exploration.VoidCropRegression;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 成熟作物的虚空倒退补扫（{@code VoidCropRandomTickMixin} 的必要补充，2026-12-12）。
 *
 * <p>原版随机刻循环只给 {@code blockstate.isRandomlyTicking()} 为真的格子派活，而
 * {@code CropBlock#isRandomlyTicking(state)} 是 {@code !isMaxAge(state)}、
 * {@code PitcherCropBlock} 是 {@code HALF == LOWER && !isMaxAge(state)}：<b>长到 100% 的作物
 * 一个随机刻都拿不到</b>，只挂 {@code BlockStateBase#randomTick} 的 HEAD 会让它停在 maxAge。
 * 所以这里在 {@code ServerLevel#tickChunk} 的 TAIL 补一遍「原版不会派活」的格子，
 * 倒退逻辑与判定仍然全在 {@link VoidCropRegression#tickMatureCrops}（普通包）。
 * 放在 TAIL 而不是 HEAD：同一拍里先让原版跑完，倒退才是最后生效的那一步。</p>
 *
 * <p>方法体 {@code private}（AGENTS.md mixin 纪律），注入点 {@code require = 1, allow = 1}。</p>
 */
@Mixin(ServerLevel.class)
public abstract class VoidCropMatureTickMixin {

    @Inject(method = "tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$regressMatureCropsInVoid(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
        VoidCropRegression.tickMatureCrops((ServerLevel) (Object) this, chunk, randomTickSpeed);
    }
}
