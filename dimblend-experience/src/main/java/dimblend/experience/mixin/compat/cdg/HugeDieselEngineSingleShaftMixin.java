package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlock;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.PoweredEngineShaftBlockEntity;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.cdg.HugeEngineShaftOwnership;

/**
 * 巨型柴油机侧的单轴归属闸门（2026-12-07 需求）：{@code getShaft()} 返回前再判一次
 * 「这台机是不是本格曲轴的唯一 owner」，不是就返回 {@code null}。
 *
 * <p><b>为什么改 {@code getShaft()} 一个点就够</b>（CDG 1.21.1-1.3.15 全类核对）：
 * <ul>
 * <li>{@code tick()} 每一处行为都以 {@code shaft == null} 为总闸：不 {@code update}
 *（不出力/不写登记表）、不扣油（扣油块在 {@code if (shaft == null) return;} 之后）、
 * {@code overStressed} 恒 false、不进过载引信；</li>
 * <li>{@code tickClient()} 要求 {@code getShaft() != null} 才 keepAlive 运转音，否则
 * {@code fadeOut()} —— 不发声自动成立；</li>
 * <li>{@code addToGoggleTooltip()} 的应力块整段以 {@code (shaft = getShaft()) != null} 为前提 ——
 * 护目镜自然不显示容量（与 {@code CdgHugeEngineStressBreakdownMixin} 的 {@code getShaft()} 取值
 * 天然协同，不需要额外开关）；</li>
 * <li>渲染：{@code getTargetAngle()} 内部先取 {@code getShaft()}，为 null 直接返回 null ——
 * {@code HugeDieselEngineRenderer} 与 flywheel 的 {@code HugeDieselEngineInstance} 的
 * {@code angle == null} 分支都只画静态活塞、把 linkage / connector 归零，所以「不渲染连杆」
 * 不需要客户端 mixin，也不存在绕过 {@code getShaft()} 直接查方块的路径。</li>
 * </ul></p>
 *
 * <p><b>清除范围只有 {@code target}</b>：判定失败时只把 {@code getShaft()} 自己的
 * {@link WeakReference} 缓存置空（下次重新解析），不碰 {@code engines} 登记表、
 * 不碰 fuel / overStressed / analogSignal —— 登记表的裁剪全部由曲轴侧
 * {@code PoweredEngineShaftSingleEngineMixin} 负责，避免两端互相改状态打架。</p>
 *
 * <p><b>{@code remove()} 陷阱</b>：{@code SmartBlockEntity#setRemoved()} 会调 {@code remove()}，
 * 而 {@code remove()} 里也调 {@code getShaft()} 去 {@code removeGenerator}；那时方块可能已经是空气，
 * 「有效性探针」会说这台机已陈旧。所以 {@link HugeEngineShaftOwnership#mayOwn} 的第一条规则是
 * 「只要自己还排在登记表第一位就继续认领」，否则 owner 拆除后永远清不掉自己的登记。</p>
 */
@Mixin(HugeDieselEngineBlockEntity.class)
public abstract class HugeDieselEngineSingleShaftMixin {

    @Shadow(remap = false)
    private WeakReference<PoweredEngineShaftBlockEntity> target;

    @Inject(
            method = "getShaft()Lcom/jesz/createdieselgenerators/content/diesel_engine/huge/PoweredEngineShaftBlockEntity;",
            at = @At("RETURN"),
            cancellable = true,
            require = 1,
            allow = 1,
            remap = false)
    private void dimblend$singleOwnerOnly(CallbackInfoReturnable<PoweredEngineShaftBlockEntity> cir) {
        HugeDieselEngineBlockEntity self = (HugeDieselEngineBlockEntity) (Object) this;
        PoweredEngineShaftBlockEntity shaft = cir.getReturnValue();
        if (shaft == null) {
            return;
        }

        boolean connectorPrimary = shaft.getLevel() != null
                && shaft.isEngineForConnectorDisplay(self.getBlockPos());
        boolean allowed = HugeEngineShaftOwnership.mayOwn(
                dimblend$ownerPositions(shaft.engines),
                pos -> dimblend$isValidOwner(shaft, pos),
                self.getBlockPos(),
                connectorPrimary);
        if (!allowed) {
            this.target = new WeakReference<>(null);
            cir.setReturnValue(null);
        }
    }

    /** 登记表的坐标视图（条目可能为 null，保留占位以维持下标对齐）。 */
    private static List<BlockPos> dimblend$ownerPositions(@Nullable List<Pair<BlockPos, Couple<Float>>> engines) {
        if (engines == null) {
            return List.of();
        }
        List<BlockPos> owners = new ArrayList<>(engines.size());
        for (Pair<BlockPos, Couple<Float>> engine : engines) {
            owners.add(engine == null ? null : engine.getFirst());
        }
        return owners;
    }

    /**
     * 登记位是否仍是「朝向本格曲轴」的巨型机：按方块状态 + {@code FACING} 判，
     * 不看 BE 是否还在（{@code remove()} 里 BE 已经 {@code setRemoved}）。
     */
    private static boolean dimblend$isValidOwner(PoweredEngineShaftBlockEntity shaft, @Nullable BlockPos ownerPos) {
        if (ownerPos == null) {
            return false;
        }
        Level level = shaft.getLevel();
        if (level == null) {
            return true;
        }
        BlockState state = level.getBlockState(ownerPos);
        if (!(state.getBlock() instanceof HugeDieselEngineBlock)) {
            return false;
        }
        return ownerPos.relative(state.getValue(HugeDieselEngineBlock.FACING), 2).equals(shaft.getBlockPos());
    }
}
