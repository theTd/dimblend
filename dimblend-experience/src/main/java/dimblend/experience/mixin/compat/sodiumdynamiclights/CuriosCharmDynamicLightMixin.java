package dimblend.experience.mixin.compat.sodiumdynamiclights;

import dimblend.experience.compat.sodiumdynamiclights.CuriosCharmDynamicLight;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import toni.sodiumdynamiclights.SodiumDynamicLights;

/**
 * 让 Curios {@code charm} 槽里的灯笼 / 万用表也参与 Sodium Dynamic Lights 的"身上物品"亮度。
 *
 * <p>目标方法按 {@code javap -p -c} 逐字核对（{@code sodiumdynamiclights-neoforge-1.0.10-1.21.1.jar}）：</p>
 * <pre>
 * public static int getLivingEntityLuminanceFromItems(LivingEntity);
 *    0: invokestatic  isEyeSubmergedInFluid(LivingEntity)Z   ; -&gt; waterSensitive
 *    5: iconst_0 / istore_2                                  ; luminance = 0
 *    7: LivingEntity.getAllSlots() 迭代，非空栈取 getLuminanceFromItemStack(stack, waterSensitive) 的 max
 *   60: ireturn                                               ; 全方法唯一的 ireturn
 * </pre>
 * <p>整个方法只有这一条 {@code ireturn}，所以 {@code @At("RETURN") require = 1, allow = 1} 是唯一的注入点，
 * 也必须是 {@code cancellable = true}（漏写只在踩到分支时抛
 * {@code The call ... is not cancellable}，单测与启动冒烟都抓不到）。</p>
 *
 * <p><b>为什么复刻水下判定而不是读 SDL 的局部变量：</b>{@code isEyeSubmergedInFluid} 是
 * {@code private static}，夹在 {@code getLivingEntityLuminanceFromItems} 的第一条指令里，返回值只落在
 * 局部变量 1 上。要拿它只能上 {@code LocalCapture}（失败即静默不注入）或 {@code @ModifyVariable}
 * 往静态字段塞状态（跨实体串味），两者都比"照抄这 8 条指令"危险。SDL 1.0.10 的实现是：</p>
 * <pre>
 * config.getWaterSensitiveCheck().get() == false            -&gt; false
 * !level.getFluidState(BlockPos.containing(x, eyeY, z)).isEmpty() 才是 true
 * </pre>
 * <p>注意它判的是<b>眼部那格有没有任何流体</b>（水、岩浆、模组流体都算），不是
 * {@code isEyeInFluid(FluidTags.WATER)}。想与 SDL 的"手持灯笼在水下熄灭"完全一致，就必须按这个口径写。</p>
 *
 * <p>{@code remap = false}：目标不是原版/NeoForge 类，描述符里的名字就是运行期名字。
 * 目标类缺失时由 {@code DimBlendMixinPlugin} 的 {@code isLoaded("sodiumdynamiclights")} 门控跳过。</p>
 */
@Pseudo
@Mixin(targets = "toni.sodiumdynamiclights.SodiumDynamicLights", remap = false)
public abstract class CuriosCharmDynamicLightMixin {

    @Inject(method = "getLivingEntityLuminanceFromItems(Lnet/minecraft/world/entity/LivingEntity;)I",
            at = @At("RETURN"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$mergeCharmLight(LivingEntity entity, CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(CuriosCharmDynamicLight.merge(
                cir.getReturnValueI(), entity, dimblend$waterSensitive(entity)));
    }

    /**
     * 复刻 SDL 1.0.10 的 {@code isEyeSubmergedInFluid}（见类注释）。
     *
     * <p>配置对象在客户端 setup 之前还没绑定，{@code BooleanValue#get()} 会抛
     * {@link IllegalStateException}；这时按"不熄灯"处理（动态光本来也还没跑起来）。</p>
     */
    @Unique
    private static boolean dimblend$waterSensitive(LivingEntity entity) {
        if (entity == null) {
            return false;
        }
        try {
            SodiumDynamicLights sdl = SodiumDynamicLights.get();
            if (sdl == null || sdl.config == null || !sdl.config.getWaterSensitiveCheck().get()) {
                return false;
            }
        } catch (RuntimeException configNotBoundYet) {
            return false;
        }
        BlockPos eye = BlockPos.containing(entity.getX(), entity.getEyeY(), entity.getZ());
        return !entity.level().getFluidState(eye).isEmpty();
    }
}
