package dimblend.experience.compat.water;

import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 批次 1220（Q5 锁定 {@code void_all_water_open_end}）：
 * 开口端流体管道（{@code com.simibubi.create.content.fluids.OpenEndedPipe}）向世界排<b>任何水</b>
 * （净水 + 带 {@code Purity} 标签的脏水）时的纯函数规则。
 *
 * <p>Create 6.0.10 的真实排水链路（{@code javap -p -c} 核验）：</p>
 * <ol>
 *   <li>{@code FluidNetwork#tick} 对每个端点先 {@code fill(stack, SIMULATE)} 做预算、再
 *       {@code fill(stack, EXECUTE)} 提交；</li>
 *   <li>{@code OpenEndedPipe$OpenEndFluidHandler#fill} 先 {@code provideFluidToSpace(resource, true)}
 *       判空位，再 {@code super.fill} 存进 1000 mB 内部罐；罐满（或该流体没有方块形态）时
 *       {@code provideFluidToSpace(contained, false)} 把流体倒进世界——
 *       对水就是 {@code world.setBlock(outputPos, 水源方块)}（或 {@code WATERLOGGED=true}），
 *       之后由原版流体逻辑向外流淌/刷水；</li>
 *   <li>抽水方向走 {@code drainInner → removeFluidFromSpace}（把世界水源/含水方块舀走），
 *       与 {@code fill} 互不相干，<b>绝不能改动</b>。</li>
 * </ol>
 *
 * <p>本批次把「开口端收到水」等价为「排入空的创造模式流体储罐」：{@code fill} 直接返回收到的
 * 全额（模拟与执行一致 → {@code FluidNetwork} 的 {@code accumulatedFill} 预算表保持满额，
 * 不叠压、不阻塞、不限 1000 mB 罐容），不写内部罐、不调 {@code provideFluidToSpace}、
 * 不放置任何水方块/含水状态，也不触发 {@code OpenPipeEffectHandler}。非水流体不受影响。</p>
 */
public final class OpenEndedPipeWaterVoidRules {

    private OpenEndedPipeWaterVoidRules() {
    }

    /**
     * 该流体是否属于「水」。净水与脏水都挂在 {@link Fluids#WATER} 上（脏水只多一个
     * {@code Purity} 自定义数据标签），所以一律用 {@link Fluid#isSame(Fluid)} 按流体本体判断；
     * 岩浆、原油、药水、酒等返回 {@code false}，仍走 Create 原版开口端逻辑。
     */
    public static boolean isWaterFluid(Fluid fluid) {
        return fluid != null && fluid.isSame(Fluids.WATER);
    }

    /** 该流体栈是否应在开口端 {@code fill} 时被直接销毁（净水与脏水都算）。 */
    public static boolean shouldVoidOpenEndFill(FluidStack resource) {
        return resource != null && !resource.isEmpty() && isWaterFluid(resource.getFluid());
    }

    /**
     * 开口端 {@code fill} 对水应返回的接收量（mB）：同排入空的创造模式流体储罐，来多少收多少
     * （模拟与执行同值，不设 1000 mB 罐容上限）。非水或空栈返回 0（调用方不应据此取消原版逻辑）。
     */
    public static int voidedFillAmount(FluidStack resource) {
        return shouldVoidOpenEndFill(resource) ? Math.max(0, resource.getAmount()) : 0;
    }
}