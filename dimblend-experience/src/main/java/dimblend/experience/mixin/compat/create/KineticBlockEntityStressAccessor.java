package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Create 动力方块"上次上报的应力"专写入口（{@code KineticBlockEntity#lastStressApplied}，
 * 6.0.10-281 字节码：{@code protected float}）。
 *
 * <p>为什么需要它，而不是在目标 mixin 里 {@code @Shadow}：那个字段声明在<b>父类</b>
 * {@code KineticBlockEntity} 上，而目标类 {@code WaterIntakeBlockEntity} 只是它的子类。
 * 本仓已经踩过这个坑（{@code GutterDrainerPurityMixin} 文档：Mixin 0.8.5 在 apply 期
 * 找不到"目标类自声明"的同名字段会直接崩），所以父类字段一律走"另挂一个直接 mixin 父类"
 * 的访问器，模式与 {@link KineticNetworkUnloadedAccessor} 一致。</p>
 *
 * <p>写在父类上的好处：所有 {@code KineticBlockEntity} 子类天然实现这个接口（接口是继承来的），
 * 上游任何 kinetic BE 都能直接强转使用，不需要每个子类各挂一份。</p>
 *
 * <p>为什么非写不可：{@code lastStressApplied} 被 {@code KineticBlockEntity#write}
 * 存成 {@code "AddedStress"}、被 {@code #initialize} 拿去给 {@code addSilently} 补账。
 * 只改 {@code calculateStressApplied()} 的返回值而不改这个字段，"当前应力 0、存档里 4.0"
 * 就会在区块卸载/读档时把 4.0 重新灌回网络账本，超频反而成了应力来源。</p>
 */
@Mixin(KineticBlockEntity.class)
public interface KineticBlockEntityStressAccessor {

    @Accessor("lastStressApplied")
    void dimblend$setLastStressApplied(float stress);
}
