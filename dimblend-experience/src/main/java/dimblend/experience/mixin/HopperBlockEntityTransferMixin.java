package dimblend.experience.mixin;

import dimblend.experience.compat.hopper.HopperTargetProbe;
import dimblend.experience.compat.hopper.HopperTransferRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 原版漏斗「禁止往漏斗里传」（2026-11-29）：漏斗之间的推送与抽取两个入口都在 HEAD 早退，
 * 覆盖原版漏斗方块、所有 {@code HopperBlock} 子类与漏斗矿车。
 *
 * <p>纯谓词在 {@link HopperTransferRules}，世界查询在 {@link HopperTargetProbe}（都是普通包）
 * ——mixin 包里只有这个 mixin 类。</p>
 *
 * <p>为什么两个都要堵，见 {@link HopperTransferRules} 的类注释（NeoForge 能力钩子优先、
 * {@code suckInItems} 固定吸上方）。{@code require = 1, allow = 1}：两个方法在当前版本各只有一份实现。</p>
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperBlockEntityTransferMixin {

    /**
     * 推：朝向前方那格是漏斗方块 / 漏斗矿车时直接返回 {@code false}。
     *
     * <p>放在 HEAD 能一次性拦掉 {@code insertHook}（能力钩子）与 {@code getAttachedContainer}
     * （{@code Container}）两条路径。朝向取 {@code HopperBlock.FACING}：{@code HopperBlockEntity#facing}
     * 只在构造器与 {@code setBlockState} 里由这个方块状态写入，两者恒等。</p>
     */
    @Inject(method = "ejectItems", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$blockHopperPush(
            Level level, BlockPos pos, HopperBlockEntity blockEntity, CallbackInfoReturnable<Boolean> cir) {
        Direction facing = blockEntity.getBlockState().getValue(HopperBlock.FACING);
        BlockPos target = pos.relative(facing);
        boolean hopperBlock = HopperTargetProbe.isHopperBlockAt(level, target);
        boolean hopperMinecart = !hopperBlock && HopperTargetProbe.hasHopperMinecartAt(level, target);
        if (HopperTransferRules.blocksPush(hopperBlock, hopperMinecart)) {
            cir.setReturnValue(false);
        }
    }

    /**
     * 吸：正上方那格是漏斗方块 / 漏斗矿车时直接返回 {@code false}。
     *
     * <p>正上方的取法与 {@code suckInItems} 内一致：{@code BlockPos.containing(x, y + 1.0, z)}。
     * 上方不是漏斗时完全不干预（箱子/溜槽/空气上的散落物照旧）。</p>
     */
    @Inject(method = "suckInItems", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$blockHopperSuck(
            Level level, Hopper hopper, CallbackInfoReturnable<Boolean> cir) {
        BlockPos above = BlockPos.containing(hopper.getLevelX(), hopper.getLevelY() + 1.0D, hopper.getLevelZ());
        boolean hopperBlock = HopperTargetProbe.isHopperBlockAt(level, above);
        boolean hopperMinecart = !hopperBlock && HopperTargetProbe.hasHopperMinecartAt(level, above);
        if (HopperTransferRules.blocksSuck(hopperBlock, hopperMinecart)) {
            cir.setReturnValue(false);
        }
    }
}
