package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/**
 * 复用 Create {@link RotationPropagator} 内部规则（6.0.10 字节码核实）：
 * <ul>
 *   <li>{@code getPotentialNeighbourLocations}：六向相邻且已加载 + 大齿轮斜向/链传动等附加位置；</li>
 *   <li>{@code getAxisModifier}：齿轮箱与分轴设备（离合器/反转齿轮箱等）沿指定端面的方向/断联修正；</li>
 *   <li>{@code getRotationSpeedModifier}：两动力学 BE 间真实传动速比（0 表示未连通或端面断开）。</li>
 * </ul>
 */
@Mixin(RotationPropagator.class)
public interface RotationPropagatorInvoker {

    @Invoker(value = "getPotentialNeighbourLocations", remap = false)
    static List<BlockPos> dimblend$getPotentialNeighbourLocations(KineticBlockEntity be) {
        throw new AssertionError("RotationPropagatorInvoker mixin not applied");
    }

    @Invoker(value = "getAxisModifier", remap = false)
    static float dimblend$getAxisModifier(KineticBlockEntity be, Direction direction) {
        throw new AssertionError("RotationPropagatorInvoker mixin not applied");
    }

    @Invoker(value = "getRotationSpeedModifier", remap = false)
    static float dimblend$getRotationSpeedModifier(KineticBlockEntity from, KineticBlockEntity to) {
        throw new AssertionError("RotationPropagatorInvoker mixin not applied");
    }
}
