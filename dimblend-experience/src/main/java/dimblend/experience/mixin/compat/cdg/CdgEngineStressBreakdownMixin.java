package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.IEngine;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import com.simibubi.create.foundation.utility.CreateLang;
import dimblend.experience.compat.cdg.CdgStressMath;
import java.util.List;
import net.createmod.catnip.lang.LangBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * B13（Item 29）普通 / 组合式柴油机护目镜「应力量」拆成「最大应力量 + 实际应力量」两行。
 *
 * <p><b>只在客户端</b>：另一条同族 {@link CdgHugeEngineStressBreakdownMixin} 与本条都进
 * {@code dimblend_experience.mixins.json} 的 {@code "client"} 数组。原因是
 * {@code LangBuilder#forGoggles(List,int)} 内部 {@code invokestatic Minecraft.getInstance()}
 * 取 Font 算像素缩进（catnip 字节码 offset 14 核实），放 common 数组会让专用服务器
 * 加载客户端类；client 数组在 DS 上根本不加载、不应用。</p>
 *
 * <p><b>展示结构</b>（进入原有容量块时：有油、运行 / 过载闩锁期、未走巨型机的过载分支）：</p>
 * <ol>
 * <li>{@code 应力发生器状态：}（原版 {@code create.gui.goggles.generator_stats}，不动）</li>
 * <li>{@code 最大应力量：}（{@code tooltip.dimblend_experience.diesel_stress_max}，GRAY，无缩进）</li>
 * <li>{@code <maxSu> su}（AQUA，缩进 1，<b>不带</b>「当前速度应力值」尾注）</li>
 * <li>{@code 实际应力量：}（{@code tooltip.dimblend_experience.diesel_stress_actual}，GRAY，无缩进）</li>
 * <li>{@code <actualSu> su 当前速度应力值}（数字 + su AQUA，空格 + 原版
 *     {@code create.gui.goggles.at_current_speed} DARK_GRAY，缩进 1）</li>
 * </ol>
 *
 * <p>文案本身由 P3-E 的 lang 决定（当前 zh_cn：{@code 可承受最大应力} / {@code 实际应力}；
 * 键名为磁盘上的扁平键 {@code tooltip.dimblend_experience.diesel_stress_*}），本类只引用键。</p>
 *
 * <p><b>字节码落点</b>（运行 create 6.0.10-281 jar，{@code GeneratingKineticBlockEntity.javap.txt}）：
 * 容量块内 {@code LangBuilder#forGoggles(List)} 只出现两次——offset 42 是
 * {@code gui.goggles.generator_stats} 表头，offset 61 是 {@code tooltip.capacityProvided}
 * 标签（中间 offset 45 ldc / 51 {@code CreateLang.translate} / 54 {@code style(GRAY)}），
 * 故用 {@code ordinal = 1} 钉死标签那一次；数值行由 offset 112
 * {@code CreateLang.number(D)} 构造（方法内唯一一处）。</p>
 *
 * <p><b>为什么拦 forGoggles 而不是拦 translate</b>：{@code CreateLang.translate(key)} 会在
 * key 前拼 {@code "create."}（{@code CreateLang.translate → builder().translate(key)}，
 * {@code LangBuilder.translate} 用 namespace 字段做 {@code namespace + "." + key}），
 * 把 {@code tooltip.dimblend_experience.*} 这类扁平键（本仓库 lang 的既有写法，见
 * {@code tooltip.dimblend_experience.camera.line1} 等）传进去会变成
 * {@code create.tooltip.dimblend_experience.*} 而找不到键。本 handler 改用
 * {@code CreateLang.builder().add(Component.translatable("tooltip.dimblend_experience..."))}
 * （{@code LangBuilder.add(Component)} 直接挂组件、不碰 namespace）构造两个标签，
 * 完全绕开前缀陷阱。把「替换标签 + 插入两行」合并到标签的 {@code forGoggles} 这**一条**
 * 指令上，也避免了在 {@code translate} 指令上再压一个 {@code @Inject} 与
 * {@code @WrapOperation} 争同一节点（MixinExtras 的 wrap 会替换该指令，同点的其它
 * 注入器可能找不到目标）。</p>
 *
 * <p><b>取值口径</b>（{@link CdgStressMath}）：</p>
 * <ul>
 * <li>容量 = {@code this.calculateAddedStressCapacity()}（虚拟调用：普通/组合式各自的
 * 覆写；组合式已在方法内乘 {@code getHeight()}，这里不重复乘）；</li>
 * <li>最大 = |容量 × 额定转速|，额定 =
 * {@code upgrade.getSpeed(getFuelSpeed(), be) × getThrottle()}——显式按升级件算，
 * <b>不</b>依赖可能被别的 mixin 改写的 {@code getGeneratedSpeed()}；</li>
 * <li>实际 = |容量 × {@code getSpeed()}|（不是 {@code getTheoreticalSpeed()}：
 * {@code KineticBlockEntity#getSpeed()} 在 {@code overStressed} 或 tick 冻结时归 0，
 * 于是网络过载 / 过载闩锁停转时显示 {@code 0 su}）。</li>
 * </ul>
 *
 * <p><b>不伤其它动力源</b>：handler 以 instanceof 限定普通 / 组合式两款柴油机，水车、
 * 风车、蒸汽引擎、CCA 电动马达等一律 {@code original.call(...)} 原样透传。停机 / 无油 /
 * 活塞损坏时上游 {@code getGeneratedSpeed() != 0} 的门根本不进容量块，两行自然隐藏。</p>
 */
@Mixin(GeneratingKineticBlockEntity.class)
public abstract class CdgEngineStressBreakdownMixin {

    /** 最大应力量标签（P3-E 同步写入三份 lang，键名为 {@code tooltip.dimblend_experience.*} 扁平键，勿改 lang 文件）。 */
    private static final String dimblend$STRESS_MAX_KEY = "tooltip.dimblend_experience.diesel_stress_max";
    /** 实际应力量标签（同上）。 */
    private static final String dimblend$STRESS_ACTUAL_KEY = "tooltip.dimblend_experience.diesel_stress_actual";

    /**
     * 在「应力量：」标签的 forGoggles 处接管整行：柴油机先补「最大应力量：」标签与
     * {@code <maxSu> su}，再补「实际应力量：」标签替代原标签；非柴油机透传。
     */
    @WrapOperation(
            method = "addToGoggleTooltip(Ljava/util/List;Z)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/createmod/catnip/lang/LangBuilder;forGoggles(Ljava/util/List;)V",
                    ordinal = 1,
                    remap = false),
            require = 1,
            allow = 1,
            remap = false)
    private void dimblend$replaceCapacityLabel(LangBuilder labelBuilder, List<Component> tooltip,
            Operation<Void> original) {
        if (!dimblend$isCdgDieselEngine()) {
            original.call(labelBuilder, tooltip);
            return;
        }
        GeneratingKineticBlockEntity self = (GeneratingKineticBlockEntity) (Object) this;
        IEngine engine = (IEngine) (Object) this;
        float capacity = self.calculateAddedStressCapacity();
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

    /** 把数值行的 {@code CreateLang.number(D)} 实参从原版的折算值换成实际应力量。 */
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
        if (!dimblend$isCdgDieselEngine()) {
            return original;
        }
        GeneratingKineticBlockEntity self = (GeneratingKineticBlockEntity) (Object) this;
        float capacity = self.calculateAddedStressCapacity();
        return CdgStressMath.actualStress(capacity, self.getSpeed());
    }

    /**
     * 只认普通与组合式柴油机。组合式<b>不</b>继承普通机（反编译类声明核实：两者都直接
     * extends {@code GeneratingKineticBlockEntity}），所以必须两个 instanceof 分别判。
     */
    @Unique
    private boolean dimblend$isCdgDieselEngine() {
        return (Object) this instanceof DieselEngineBlockEntity
                || (Object) this instanceof ModularDieselEngineBlockEntity;
    }
}
