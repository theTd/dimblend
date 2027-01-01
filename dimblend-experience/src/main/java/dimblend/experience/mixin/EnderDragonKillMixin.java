package dimblend.experience.mixin;

import dimblend.experience.exploration.DepthCurse;
import dimblend.experience.exploration.DepthCurseRules;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 原版末影龙直接 {@link EnderDragon#kill()} 钩子（Batch 0101）：
 * 补齐无 {@code EndDragonFight}（如通过指令在非末地生成的原版末影龙）被直接 {@code /kill} 时
 * 绕过 {@code LivingDeathEvent} 的路径；严格以 {@link DepthCurseRules#isVanillaEnderDragonType}
 * 排除 {@code ChaseDragon}，避免序章追逐龙清理误触。
 */
@Mixin(EnderDragon.class)
public abstract class EnderDragonKillMixin {

    @Inject(method = "kill()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$onVanillaDragonDirectKill(CallbackInfo ci) {
        EnderDragon self = (EnderDragon) (Object) this;
        if (DepthCurseRules.isVanillaEnderDragonType(self.getType())
                && self.level() instanceof ServerLevel level) {
            DepthCurse.onEnderDragonDefeated(level, level.players());
        }
    }
}
