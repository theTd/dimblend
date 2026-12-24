package dimblend.experience.mixin.compat.copyfox;

import dimblend.experience.compat.copyfox.CopyfoxPrismRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * CopyFox 居中切边棱柱 {@code CopyFoxEdgeCutCenteredPrismBlock} 的扳手拆除修复（需求 5，零编译依赖）。
 *
 * <p>与 {@link CopyfoxEdgeCutPrismMixin} 同构（两个目标类均继承 {@code MultiStateCopycatBlock}，
 * 各自声明同名的私有静态 {@code areProfileCleared(BlockState)} 与 {@code getShape} 覆写），
 * 差别只在兜底薄片沿 {@code face} 轴<b>居中</b>（{@code [0.5 - thickness/16, 0.5 + thickness/16]}，
 * 对应 8-thickness 到 8+thickness 像素），因此 {@code centered = true}。</p>
 *
 * <p>两处注入（按 {@code copyfoxies-2.0.0.jar} 的 {@code javap -c} 核实）：</p>
 * <ul>
 *   <li>{@code private static boolean areProfileCleared(BlockState)}：HEAD 改为
 *       {@code U_POINT <= 0 || V_POINT <= 0}，任意一边归零即算轮廓清空（handler 必须是
 *       {@code private static}，{@code remap = false}）。</li>
 *   <li>{@code getShape(BlockState, BlockGetter, BlockPos, CollisionContext)}（恰 2 个
 *       {@code areturn}）：RETURN 处当返回值为空形状时改返回居中薄片选中框，挽救旧存档退化方块。</li>
 * </ul>
 */
@Pseudo
@Mixin(targets = "com.verr1.copyfoxies.content.copycat.edge_cut_centered_prism.CopyFoxEdgeCutCenteredPrismBlock")
public abstract class CopyfoxEdgeCutCenteredPrismMixin {

    @Inject(
            method = "areProfileCleared(Lnet/minecraft/world/level/block/state/BlockState;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1,
            remap = false
    )
    private static void dimblend$profileClearedWhenEitherSideZero(
            BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (CopyfoxPrismRules.isProfileCleared(state)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(
            method = "getShape(Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/BlockGetter;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/phys/shapes/CollisionContext;)"
                    + "Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("RETURN"),
            cancellable = true,
            require = 2,
            allow = 2
    )
    private void dimblend$fallbackThinSheetWhenShapeEmpty(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context,
            CallbackInfoReturnable<VoxelShape> cir) {
        VoxelShape shape = cir.getReturnValue();
        if (shape != null && shape.isEmpty()) {
            cir.setReturnValue(CopyfoxPrismRules.fallbackThinSheetShape(state, true));
        }
    }
}