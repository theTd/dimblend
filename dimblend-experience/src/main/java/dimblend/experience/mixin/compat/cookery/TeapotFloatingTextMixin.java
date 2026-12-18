package dimblend.experience.mixin.compat.cookery;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.blaze3d.vertex.PoseStack;
import dimblend.experience.compat.cookery.TeapotFloatingTextRules;
import dimblend.experience.compat.cookery.TeapotWaterBoilingAccess;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 茶壶浮空字第二行的简明版（仅客户端）：
 *
 * <p>KC {@code TeapotBlockEntityRender#render} 在 {@code status == 0} 分支调用
 * {@code Component.translatable("tooltip.kaleidoscope_cookery.teapot.statue.fluid_ingredient", fluidText, itemText, count)}，
 * 在 {@code status == 2} 分支调用 {@code Component.translatable("tooltip.kaleidoscope_cookery.teapot.statue.result", ...)}。
 * 两处都走同一个 {@code (String, Object[])} 静态重载，所以用 {@code @WrapOperation} 钉
 * {@code require = 2, allow = 2}：key 为 {@code tooltip.kaleidoscope_cookery.teapot.statue.fluid_ingredient}
 * 时改写成 {@link TeapotFloatingTextRules#line2}；key 为 {@code tooltip.kaleidoscope_cookery.teapot.statue.result}
 * 且茶壶处于纯水烧开中或烧开完成态（{@link TeapotWaterBoilingAccess#dimblend$isWaterBoiled()} 或
 * {@link TeapotWaterBoilingAccess#dimblend$isBoilingWater()}）时返回空串（不显示「结果」行），
 * 其余（煮茶结果）原样放行。</p>
 *
 * <p>目标类与 {@code TeapotBlockEntity} 都不在编译期 classpath 上：{@code render} 的
 * {@code teapot} 形参用 {@code @Coerce Object} 接收并经 {@code @Share} 带给包装器，
 * 再通过 {@link TeapotWaterBoilingAccess} 读取茶汤 / 原料 / 纯度。</p>
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.client.render.block.TeapotBlockEntityRender", remap = false)
public abstract class TeapotFloatingTextMixin {

    private static final String RENDER_DESC =
            "render(Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/TeapotBlockEntity;"
                    + "FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V";

    @Inject(method = RENDER_DESC, at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$captureRenderingTeapot(
            @Coerce Object teapot, float partialTick, PoseStack poseStack,
            MultiBufferSource buffer, int packedLight, int packedOverlay,
            CallbackInfo ci,
            @Share("dimblend$teapot") LocalRef<Object> sharedTeapot) {
        sharedTeapot.set(teapot);
    }

    @WrapOperation(
            method = RENDER_DESC,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/chat/Component;translatable(Ljava/lang/String;[Ljava/lang/Object;)Lnet/minecraft/network/chat/MutableComponent;"),
            require = 2, allow = 2)
    private static MutableComponent dimblend$conciseFloatingLine2(
            String key, Object[] args, Operation<MutableComponent> original,
            @Share("dimblend$teapot") LocalRef<Object> sharedTeapot) {
        if (TeapotFloatingTextRules.FLUID_INGREDIENT_KEY.equals(key)
                && args != null && args.length >= 1 && args[0] instanceof Component fluidName
                && sharedTeapot.get() instanceof TeapotWaterBoilingAccess teapot) {
            return TeapotFloatingTextRules.line2(
                    teapot.dimblend$getTeapotFluidId(),
                    fluidName,
                    teapot.dimblend$getWaterPurity(),
                    teapot.dimblend$getTeapotInput());
        }
        if (TeapotFloatingTextRules.RESULT_KEY.equals(key)
                && sharedTeapot.get() instanceof TeapotWaterBoilingAccess teapot
                && TeapotFloatingTextRules.shouldHideResultLine(
                        teapot.dimblend$isWaterBoiled(), teapot.dimblend$isBoilingWater())) {
            return Component.empty();
        }
        return original.call(key, args);
    }
}