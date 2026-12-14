package dimblend.experience.mixin.compat.createsabers;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dimblend.experience.ModSounds;
import dimblend.experience.compat.createsabers.SaberBlockCompat;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 光剑招架音（{@code q5_block_sfx = ARC}）：把「盾牌被敲」换成光剑碰击声。
 *
 * <p>两处注入都在 {@code LivingEntity#hurt}（NeoForge 21.1.249 补丁源 1142-1297 行），
 * 已用 {@code javap -c} 对 {@code neoforge-21.1.249-merged.jar} 核对过调用次数：</p>
 * <ul>
 *   <li>{@code CommonHooks.onDamageBlock(LivingEntity, DamageContainer, Z)LivingShieldBlockEvent}
 *       —— 方法体内<b>唯一</b>一次（字节码 offset 159）；</li>
 *   <li>{@code Level.broadcastEntityEvent(Entity, B)B} —— 方法体内<b>唯一</b>一次
 *       （字节码 offset 678，即源 1232 行的 {@code (byte) 29}）。</li>
 * </ul>
 * <p>{@code require = 1, allow = 1} 因此可以钉死。</p>
 *
 * <h2>为什么是「逐击来源标记」而不是广播时再问一次</h2>
 * <p>到了广播那一刻，盾牌可能已经在这同一次 {@code hurt()} 里爆掉（{@code Player.java:1004}）
 * 或被斧头破掉（{@code Player.java:1430}），两条路径都会 {@code stopUsingItem()}，
 * 于是 {@code isBlocking()} 变成 false——旧判据把「举着打爆的盾、副手还亮着剑」
 * 误判成光剑招架，吃掉了本该由原版播的盾牌音。现在在 {@code onDamageBlock} 返回处
 * 用 {@link SaberBlockCompat#classifyShieldBlockOutcome} 一次判清来源并存进
 * {@code @Share} 局部变量，广播处只读这个标记。</p>
 *
 * <h2>为什么用 {@code @Share} 的 {@code LocalBooleanRef}</h2>
 * <p>它是 {@code hurt()} 栈帧里的局部变量，而不是静态字段：{@code hurt()} 会被递归/重入
 * （荆棘反伤、反射伤害、一次 tick 里多个实体同时受击），静态字段会互相覆盖；
 * 局部变量天然按调用栈隔离。{@code LocalBooleanRef} 的默认值是 {@code false}，
 * 所以即使 {@code byte 29} 从某条不经过 {@code onDamageBlock} 的路径到达
 * （核对结果是<b>没有</b>这条路径：{@code flag} 只在 {@code getBlocked()} 为真时置位），
 * 判据也只会放行原版音，不会误吃事件。</p>
 *
 * <h2>门槛与放行</h2>
 * <p>判据与放行全部收在 {@link SaberBlockCompat#shouldReplaceShieldBlockEvent}：
 * 只有「事件 id 29 + 广播实体是自己 + 这一击是光剑挡下的」才吃掉事件并改播
 * {@link ModSounds#SABER_BLOCK}；其余情况（原版盾牌、普通受击、{@code create_sabers}
 * 缺席）一律 {@code original.call}，行为逐字不变。</p>
 *
 * <p>注意 gamerule：{@code create_sabers:saberSound == false} 时，<b>真实的</b>光剑招架
 * 保持安静（而不是退回木质盾牌音）——这是有意的：那条规则的意思就是「别放光剑声」。
 * 反过来，原版盾牌格挡永远是 {@code originalBlocked == true}，来源判据本来就把它排除，
 * 所以它一定走 {@code original.call}，不受本 gamerule 影响。</p>
 *
 * <p>这个 mixin 在 {@code "mixins"}（公共）段注册、不在 {@code "client"} 段：
 * {@code LivingEntity#hurt} 跑在逻辑服务端，客户端根本没有这条路径。{@code DimBlendMixinPlugin}
 * 另按 {@code create_sabers} 在场性 + 目标类字节码存在性门控。</p>
 */
@Mixin(LivingEntity.class)
public abstract class SaberMeleeBlockSoundMixin {

    @WrapOperation(
            method = "hurt",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/common/CommonHooks;onDamageBlock("
                            + "Lnet/minecraft/world/entity/LivingEntity;"
                            + "Lnet/neoforged/neoforge/common/damagesource/DamageContainer;"
                            + "Z)Lnet/neoforged/neoforge/event/entity/living/LivingShieldBlockEvent;"
            ),
            require = 1,
            allow = 1
    )
    private LivingShieldBlockEvent dimblend$recordShieldBlockProvenance(
            LivingEntity blocker, DamageContainer container, boolean originalBlocked,
            Operation<LivingShieldBlockEvent> original,
            @Share("dimblendSaberParry") LocalBooleanRef saberParry) {
        LivingShieldBlockEvent result = original.call(blocker, container, originalBlocked);
        saberParry.set(SaberBlockCompat.classifyShieldBlockOutcome(
                result.getOriginalBlock(),
                result.getBlocked(),
                SaberBlockCompat.isSaberBlocking(blocker)));
        return result;
    }

    @WrapOperation(
            method = "hurt",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;broadcastEntityEvent("
                            + "Lnet/minecraft/world/entity/Entity;B)V"
            ),
            require = 1,
            allow = 1
    )
    private void dimblend$saberParrySound(Level level, Entity entity, byte state, Operation<Void> original,
            @Share("dimblendSaberParry") LocalBooleanRef saberParry) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (SaberBlockCompat.shouldReplaceShieldBlockEvent(self, entity, state, saberParry.get())) {
            if (SaberBlockCompat.isSaberSoundEnabled(level)) {
                // 0.92 - 1.08 随机音调：连续招架不会听起来像同一份采样在打碟。
                float pitch = 0.92F + self.getRandom().nextFloat() * 0.16F;
                level.playSound(null, self.getX(), self.getY(), self.getZ(),
                        ModSounds.SABER_BLOCK.get(), SoundSource.PLAYERS,
                        SaberBlockCompat.SABER_BLOCK_VOLUME, pitch);
            }
            return;
        }
        original.call(level, entity, state);
    }
}
