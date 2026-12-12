package dimblend.experience.mixin.compat.create;

import java.util.Optional;
import java.util.function.Predicate;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.simibubi.create.content.fluids.FlowSource;
import com.simibubi.create.content.fluids.FluidNetwork;
import com.simibubi.create.content.fluids.PipeConnection;

import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * P1 第二步：让存活的 {@link FluidNetwork} 跟着端点换代的 {@link FlowSource} 走
 *（2026-12-12，Create 6.0.10 字节码核验）。
 *
 * <p>根因：{@code PipeConnection#manageFlows} 建网络时把
 * {@code flowSource::provideHandler} 作为 {@code sourceSupplier} 塞进
 * {@link FluidNetwork}，这个方法引用把<b>当时的 FlowSource 实例</b>焊死在网络里。
 * {@code wipePressure()} 只把 connection 的 {@code source} 挪进 {@code previousSource}，
 * {@code determineSource} 下拍新建一个 {@code FlowSource.FluidHandler}（只有
 * {@code OpenEndedPipe} 会复用旧实例），旧实例只剩网络这一个引用；一旦
 * {@code Level#invalidateCapabilities} 打在源坐标上，旧实例的
 * {@code fluidHandlerCache} 被清成 null 且再没人调它的 {@code manageSource}，
 * {@code sourceSupplier.get()} 恒 null —— 网络永久断粮。现有的
 * {@code FluidNetworkSourceRefreshMixin} 只能“顺着同一 supplier 重读”，救不了换实例。</p>
 *
 * <p>注入点（字节码锁定）：{@code manageFlows} 返回 {@code boolean}，其中
 * {@code network} 字段共被读两次——偏移 1（{@code ordinal = 0}，取“上一拍留下的网络”）
 * 与偏移 427（{@code ordinal = 1}，即 {@code network = retainedNetwork} / 新建网络之后、
 * {@code network.get().tick()} 之前）。注入点取 <b>ordinal = 1 的
 * {@code GETFIELD PipeConnection.network}</b>，此刻字段正是本拍要 tick 的那个网络。</p>
 *
 * <p>本注入在 {@code tick()} 前比较“网络绑的 FlowSource”与 connection 当前的
 * {@code source}：同一对象什么都不做（<b>零每拍开销</b>）；
 * 换了实例才用当前 source 重建一个网络（旧的 targets 已经失效，Create 自己
 * {@code reset()} 也是清空重搜，代价相同）。每次注入只做两次引用比较，不分配对象。</p>
 */
@Mixin(value = PipeConnection.class, remap = false)
public abstract class PipeConnectionSourceRebindMixin {

    @Shadow
    private Optional<FluidNetwork> network;

    @Shadow
    private Optional<FlowSource> source;

    /** 上次为哪个网络记的账（强引用：网络要么就是当前 network，要么已被替换）。 */
    @Unique
    private FluidNetwork dimblend$boundNetwork;

    /** 该网络创建时焊死的 FlowSource 实例。 */
    @Unique
    private FlowSource dimblend$boundSource;

    @Inject(
            method = "manageFlows(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/neoforged/neoforge/fluids/FluidStack;Ljava/util/function/Predicate;)Z",
            at = @At(value = "FIELD",
                    target = "Lcom/simibubi/create/content/fluids/PipeConnection;network:Ljava/util/Optional;",
                    opcode = Opcodes.GETFIELD,
                    ordinal = 1),
            require = 1, allow = 1)
    private void dimblend$rebindStaleNetwork(Level world, BlockPos pos, FluidStack internalFluid,
            Predicate<FluidStack> extractionPredicate, CallbackInfoReturnable<Boolean> cir) {
        FlowSource current = source.orElse(null);
        FluidNetwork bound = network.orElse(null);
        if (current == null || bound == null) {
            return;
        }
        if (dimblend$boundNetwork != bound) {
            // Create just created or restored this network for the current endpoint: adopt it.
            dimblend$boundNetwork = bound;
            dimblend$boundSource = current;
            return;
        }
        if (dimblend$boundSource == current) {
            return;
        }
        Direction side = ((SideAccess) (Object) this).dimblend$getSide();
        FluidNetwork rebuilt = new FluidNetwork(world, new BlockFace(pos, side), current::provideHandler);
        network = Optional.of(rebuilt);
        dimblend$boundNetwork = rebuilt;
        dimblend$boundSource = current;
    }

    /** {@code PipeConnection#side} 是 public 字段，但 shadow 公开字段易触发可见性校验，用 accessor 更稳。 */
    @Mixin(value = PipeConnection.class, remap = false)
    public interface SideAccess {

        @Accessor("side")
        Direction dimblend$getSide();
    }
}
