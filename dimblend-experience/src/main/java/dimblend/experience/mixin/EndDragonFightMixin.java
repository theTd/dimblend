package dimblend.experience.mixin;

import dimblend.experience.exploration.DepthCurse;
import dimblend.experience.exploration.DepthCurseRules;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 原版末地龙战权威击杀钩子（Batch 0101）：
 * 覆盖 {@link EnderDragon#tickDeath()} 与直接 {@link EnderDragon#kill()} 两条都会汇入的
 * {@link EndDragonFight#setDragonKilled(EnderDragon)} 状态转换，避免绕过 {@code LivingDeathEvent}
 * 时漏记首杀末影龙标记与「远行限制II」。
 */
@Mixin(EndDragonFight.class)
public abstract class EndDragonFightMixin {

    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    @Nullable
    private UUID dragonUUID;

    @Shadow
    private boolean dragonKilled;

    @Inject(
            method = "setDragonKilled(Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1
    )
    private void dimblend$onVanillaDragonFightVictory(EnderDragon dragon, CallbackInfo ci) {
        boolean isVanilla = dragon != null && DepthCurseRules.isVanillaEnderDragonType(dragon.getType());
        boolean matchesUuid = dragon != null && dragon.getUUID().equals(this.dragonUUID);
        if (DepthCurseRules.shouldSettleVanillaDragonFightVictory(isVanilla, matchesUuid, this.dragonKilled)) {
            DepthCurse.onEnderDragonDefeated(this.level, this.level.players());
        }
    }
}
