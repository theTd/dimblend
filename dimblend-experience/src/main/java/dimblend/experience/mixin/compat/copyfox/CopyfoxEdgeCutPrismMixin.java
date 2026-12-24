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
 * CopyFox 切边棱柱 {@code CopyFoxEdgeCutPrismBlock} 的扳手拆除修复（需求 5，零编译依赖）。
 *
 * <p>目标类继承 {@code MultiStateCopycatBlock}，不在编译类路径上，因此走
 * {@code @Pseudo + targets}；由 {@code DimBlendMixinPlugin} 按
 * {@code isLoaded("copyfoxies") && classPresent(...)} 门控。几何/属性读取全部委托普通包的
 * {@link CopyfoxPrismRules}（mixin 包内不放任何 helper）。</p>
 *
 * <p>两处注入（均已用 {@code javap -c} 对 {@code copyfoxies-2.0.0.jar} 核实）：</p>
 * <ul>
 *   <li>{@code private static boolean areProfileCleared(BlockState)}（全类仅被
 *       {@code onSneakWrenched} 调用 2 次）：HEAD 处把判据从 {@code u<=0 && v<=0} 改为
 *       {@code u<=0 || v<=0}（任意一边归零即算轮廓清空），潜行右键扳手一次即彻底拆除，
 *       不再写入“单边归零”的退化态。目标方法是 {@code static}，handler 必须是
 *       {@code private static}；{@code remap = false}（copyfoxies 私有方法名不参与映射）。</li>
 *   <li>{@code public VoxelShape getShape(BlockState, BlockGetter, BlockPos, CollisionContext)}
 *       （原版 {@code BlockBehaviour#getShape} 的覆写，Mojmap 名 {@code getShape}，
 *       方法体内恰有 2 个 {@code areturn}：{@code FACE == UP} 早退 + 旋转缓存返回）：
 *       RETURN 处（{@code require = 2, allow = 2}）兜底旧存档里已经卡死的退化空形状方块——
 *       返回值 {@code isEmpty()} 时改返回贴底面起的薄片选中框，玩家能立刻选中再用扳手拆除。</li>
 * </ul>
 */
@Pseudo
@Mixin(targets = "com.verr1.copyfoxies.content.copycat.edge_cut_prism.CopyFoxEdgeCutPrismBlock")
public abstract class CopyfoxEdgeCutPrismMixin {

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
            cir.setReturnValue(CopyfoxPrismRules.fallbackThinSheetShape(state, false));
        }
    }
}