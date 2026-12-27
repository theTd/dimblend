package dimblend.experience.compat.coldsweat;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.fluids.FluidStack;

/** 只补智能集水器通电时的岩浆热量。缓存 CCS 1.1.2 的入口，配置值随重载读取。 */
record PoweredGutterHeat(BooleanSupplier liquids, IntSupplier range, Method liquidHeat) {
    static PoweredGutterHeat resolve() {
        BooleanSupplier liquids = () -> true;
        IntSupplier range = () -> 8;
        try {
            Class<?> type = Class.forName("net.orion.create_cold_sweat.Config");
            Object config = type.getField("CONFIG").get(null);
            var enabled = (ModConfigSpec.BooleanValue) type.getField("liquidTemperature").get(config);
            liquids = enabled::get;
            var distance = (ModConfigSpec.IntValue) type.getField("maxFluidContainerDistance").get(config);
            range = distance::get;
        } catch (ReflectiveOperationException | LinkageError | ClassCastException ignored) {
            // 字段变更时保留已经解析到的开关，其余沿用整合包默认值。
        }

        Method liquidHeat = null;
        try {
            Method method = Class.forName("net.orion.create_cold_sweat.utils.HeatUtils")
                    .getMethod("getTemperatureFromDistanceAndFluidStack", Level.class, double.class, FluidStack.class);
            if (Modifier.isStatic(method.getModifiers()) && method.getReturnType() == double.class) {
                liquidHeat = method;
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // 下方按整合包岩浆数据回退。
        }
        return new PoweredGutterHeat(liquids, range, liquidHeat);
    }

    double temperature(Level level, BlockState state, double distance, Supplier<FluidStack> tank) {
        if (!state.hasProperty(POWERED) || !state.getValue(POWERED) || !liquids.getAsBoolean()) {
            return 0.0;
        }
        FluidStack stack = tank.get();
        if (stack.isEmpty() || stack.getFluid() != Fluids.LAVA) {
            return 0.0;
        }
        if (liquidHeat != null) {
            try {
                return (double) liquidHeat.invoke(null, level, distance, stack);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // 调用失败时才回退，正常返回的 0（如数据包关闭岩浆热量）必须保留。
            }
        }
        // 8 °C = 0.32 MC。这里只算 CCS 的液体衰减，Cold Sweat 自行处理方块范围和遮挡。
        int radius = range.getAsInt();
        return 0.32 * Math.clamp((radius - distance) / (radius - 0.5), 0.0, 1.0);
    }
}
