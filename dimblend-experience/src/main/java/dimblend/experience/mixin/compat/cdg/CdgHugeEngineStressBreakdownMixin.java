package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.IEngine;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.PoweredEngineShaftBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.foundation.utility.CreateLang;
import dimblend.experience.compat.cdg.CdgStressMath;
import java.util.List;
import net.createmod.catnip.lang.LangBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * B13（Item 29）巨型柴油机护目镜「应力量」拆成「最大应力量 + 实际应力量」两行。
 *
 * <p><b>只在客户端</b>（与 {@link CdgEngineStressBreakdownMixin} 同批进
 * {@code dimblend_experience.mixins.json} 的 {@code "client"} 数组）：本类用
 * {@code forGoggles} 排版，而 {@code LangBuilder#forGoggles} 内部取
 * {@code Minecraft.getInstance()} 的 Font 算缩进，common 数组会在专用服务器上链接客户端类。</p>
 *
 * <p><b>字节码落点</b>（{@code HugeDieselEngineBlockEntity.javap.txt}，create 6.0.10-281 /
 * CDG 1.3.15）：{@code addToGoggleTooltip} 里 {@code forGoggles(List)} 共 4 处——
 * offset 24 过载标题、offset 92 过载提示按行循环、offset 199 容量块表头
 * （{@code gui.goggles.generator_stats}）、offset 219 容量标签
 * （{@code tooltip.capacityProvided}）——故标签那一次是 {@code ordinal = 3}；
 * 数值行的 {@code CreateLang.number(D)} 在 offset 228（方法内唯一一处）。
 * 过载分支在 offset 111 就 {@code ireturn}，到不了容量块，所以本 handler 只在
 * 「未过载 + 有油（{@code enabled()}）+ throttle &gt; 0 + shaft 非空 + stressBase 非 0」
 * 的容量块里执行。</p>
 *
 * <p><b>CreateLang 前缀陷阱</b>：{@code CreateLang.translate("dimblend_experience...")}
 * 会拼成 {@code create.dimblend_experience...}（见 {@code LangBuilder.translate} 的
 * namespace 拼接），因此两个自定义标签一律走
 * {@code CreateLang.builder().add(Component.translatable(...))}；原版
 * {@code tooltip.capacityProvided} 那行直接由「实际」标签整体替代，不经过 translate。</p>
 *
 * <p><b>数值口径</b>（{@link CdgStressMath}）：</p>
 * <ul>
 * <li>容量 = {@code upgrade.getCapacity(getFuelCapacity(), be)}（SU/RPM，巨型单格口径）；</li>
 * <li>最大 = |容量 × 额定|，额定 =
 * {@code upgrade.getSpeed(getFuelSpeed(), be) × getThrottle()}，与上游
 * {@code stressBase = getCapacity(getFuelCapacity()) × getSpeed(getFuelSpeed()) × throttle}
 * 完全同式（柴油 224 rpm / 16384 → 16384 su）；</li>
 * <li>实际 = |容量 × {@code shaft.getSpeed()}|。巨型机自己不是 KineticBlockEntity，
 * 转速在 {@code PoweredEngineShaftBlockEntity}：B5 的爬梯/波动替换的是
 * {@code shaft.update(pos, dir, capacity, speed)} 的 speed 实参，轴再同步
 * {@code Speed} 给客户端，所以客户端读到的就是爬梯后的实时转速；
 * 过载闩锁 / 引信期该实参给 0，{@code getSpeed()} 归 0 → 显示 {@code 0 su}。</li>
 * <li>{@code shaft == null}（chunk 未加载）时 {@code @ModifyArg} 回退原值：容量块本来
 * 就要求条件里 {@code getShaft() != null}，这里只是防御式兜底，绝不写假 0。</li>
 * </ul>
 */
@Mixin(HugeDieselEngineBlockEntity.class)
public abstract class CdgHugeEngineStressBreakdownMixin {

    /** 最大应力量标签（P3-E 同步写入三份 lang，键名为 {@code tooltip.dimblend_experience.*} 扁平键，勿改 lang 文件）。 */
    private static final String dimblend$STRESS_MAX_KEY = "tooltip.dimblend_experience.diesel_stress_max";
    /** 实际应力量标签（同上）。 */
    private static final String dimblend$STRESS_ACTUAL_KEY = "tooltip.dimblend_experience.diesel_stress_actual";

    /** 在容量标签的 forGoggles 处接管整行：先补「最大」两行，再补「实际」标签替代原标签。 */
    @WrapOperation(
            method = "addToGoggleTooltip(Ljava/util/List;Z)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/createmod/catnip/lang/LangBuilder;forGoggles(Ljava/util/List;)V",
                    ordinal = 3,
                    remap = false),
            require = 1,
            allow = 1,
            remap = false)
    private void dimblend$replaceCapacityLabel(LangBuilder labelBuilder, List<Component> tooltip,
            Operation<Void> original) {
        IEngine engine = (IEngine) (Object) this;
        float capacity = engine.getUpgrade().getCapacity(engine.getFuelCapacity(), engine);
        float ratedSpeed = Math.abs(
                engine.getUpgrade().getSpeed(engine.getFuelSpeed(), engine) * engine.getThrottle());
        float maxStress = CdgStressMath.maxStress(capacity, ratedSpeed);

        CreateLang.builder()
                .add(Component.translatable(dimblend$STRESS_MAX_KEY))
                .style(ChatFormatting.GRAY)
                .forGoggles(tooltip);
        CreateLang.number(maxStress)
                .translate("generic.unit.stress")
                .style(ChatFormatting.AQUA)
                .forGoggles(tooltip, 1);
        CreateLang.builder()
                .add(Component.translatable(dimblend$STRESS_ACTUAL_KEY))
                .style(ChatFormatting.GRAY)
                .forGoggles(tooltip);
        // 原 labelBuilder（create.tooltip.capacityProvided）不再渲染，由上面的「实际」标签替代
    }

    /** 把数值行的 {@code CreateLang.number(D)} 实参从额定 stressBase 换成实际应力量。 */
    @ModifyArg(
            method = "addToGoggleTooltip(Ljava/util/List;Z)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/foundation/utility/CreateLang;number(D)Lnet/createmod/catnip/lang/LangBuilder;",
                    remap = false),
            index = 0,
            require = 1,
            allow = 1,
            remap = false)
    private double dimblend$actualStressValue(double original) {
        HugeDieselEngineBlockEntity self = (HugeDieselEngineBlockEntity) (Object) this;
        IEngine engine = (IEngine) (Object) this;
        PoweredEngineShaftBlockEntity shaft = self.getShaft();
        if (shaft == null) {
            // chunk 未加载：容量块条件本已要求 shaft 非空，防御式回退原值，不写假 0
            return original;
        }
        float capacity = engine.getUpgrade().getCapacity(engine.getFuelCapacity(), engine);
        return CdgStressMath.actualStress(capacity, shaft.getSpeed());
    }
}
