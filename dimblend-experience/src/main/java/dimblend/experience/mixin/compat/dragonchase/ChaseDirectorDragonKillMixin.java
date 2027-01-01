package dimblend.experience.mixin.compat.dragonchase;

import dimblend.experience.exploration.DepthCurse;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 追逐末影龙击杀胜利钩子（Batch 0101）：
 * {@code ChaseDragon} 重写了受伤与死亡结算路径，不触发原版 {@code LivingDeathEvent}，
 * 而是经 {@code ChaseDirector#killChase} 完成唯一胜利落盘并向在场玩家发奖。
 * 本 mixin 在 {@code ChaseAdvancements#grantTo}（紧随 {@code checkpointVictory} 之后）处回调
 * {@link DepthCurse#onEnderDragonDefeated(ServerLevel, List)}，确保击杀追逐末影龙同样触发
 * 首杀跳过远行限制首次 -25% 并授予「远行限制II」，且不会在序章飞走（{@code onDeparted}）时误触。
 */
@Pseudo
@Mixin(targets = "dimblend.dragonchase.chase.ChaseAdvancements", remap = false)
public abstract class ChaseDirectorDragonKillMixin {

    private static final ResourceLocation RESPAWN_DRAGON_ID = ResourceLocation.withDefaultNamespace("end/respawn_dragon");

    @Inject(
            method = "grantTo(Lnet/minecraft/server/level/ServerLevel;Ljava/util/List;"
                    + "Lnet/minecraft/resources/ResourceLocation;Ljava/lang/String;)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1,
            remap = false
    )
    private static void dimblend$onChaseDragonKilled(ServerLevel level, List<ServerPlayer> recipients,
            ResourceLocation advancement, String criterion, CallbackInfo ci) {
        if (RESPAWN_DRAGON_ID.equals(advancement)) {
            DepthCurse.onEnderDragonDefeated(level, recipients);
        }
    }
}
