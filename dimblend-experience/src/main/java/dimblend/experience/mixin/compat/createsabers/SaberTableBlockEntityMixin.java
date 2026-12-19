package dimblend.experience.mixin.compat.createsabers;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dimblend.experience.compat.createsabers.SaberTableKineticRules;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * 军刀台（create_sabers 2.0.1 {@code leroidesafk.createsabers.block.SaberTableBlockEntity}）：
 * 最低需求转速 256 RPM 的硬门槛 + 护目镜最低转速提示（批次 1220 R3-B）。
 *
 * <p><b>目标类全限定名</b>经整合包 {@code create_sabers-1.21.1+2.0.1.jar} {@code javap -p -v} 核对：
 * 实际是 {@code leroidesafk.createsabers.block.SaberTableBlockEntity}（不是 {@code block.entity.}）。
 * 该 BE {@code extends KineticBlockEntity}，自身没有覆写 {@code addToTooltip} /
 * {@code addToGoggleTooltip} / {@code getSpeed}（全继承自父类）。</p>
 *
 * <h2>① tick 门槛（@WrapOperation 改写 getSpeed() 调用的返回值）</h2>
 * <p>2.0.1 {@code tick()V} 字节码（javap 核实，全方法 160 字节）：</p>
 * <pre>
 *   0: invokespecial KineticBlockEntity.tick()V          // super.tick() 照常
 *  ...  settleProgress / pendingRecipeId / prevCraftProgress 照常
 *  92: invokevirtual SaberTableBlockEntity.getSpeed()F    // 全方法唯一一次 getSpeed()
 *  95: invokestatic Math.abs(F)F
 *  99: ldc 64.0f / invokestatic Mth.clamp → /64 → speedFactor
 * 110..136: craftProgress = min(1, craftProgress + speedFactor / processingTime)
 * 139..156: craftProgress >= 1 && isAuthoritative() → completeCraft()
 * </pre>
 * <p>不 early-return、不在 HEAD cancel：{@code super.tick()}（动力学网络同步/速度更新/发送数据）与
 * 其它状态更新全部照常，只把 {@code getSpeed()} 的返回值在 {@code |speed| < 256} 时改成 0，
 * 于是 {@code speedFactor = clamp(0,0,64)/64 = 0}，{@code craftProgress} 不增不减（进度保留），
 * {@code completeCraft()} 自然不会被触发。{@code ≥256} 时原速透传（clamp 仍封顶 64 → 满速）。
 * 超载/冻结时 Create 的 {@code getSpeed()} 本来返回 0，也落在门槛内。</p>
 *
 * <h2>② 提示（覆写 addToTooltip / addToGoggleTooltip，调 super 保留 Create 原输出）</h2>
 * <ul>
 *   <li>{@code addToTooltip}（无护目镜也能看到的悬浮区，Create 自己在这里报 overstress / 转速不足）：
 *       仅在「正在转但 &lt; 256 RPM」（{@code shouldWarnLowSpeed}）时追加红色
 *       「最低需求转速：256 RPM」。</li>
 *   <li>{@code addToGoggleTooltip}（戴护目镜时的动力量区）：{@code super} 会因应力影响已注册
 *       （{@code SaberTableStressRegistration}，64 SU/RPM）自动输出 Kinetic Stats +
 *       「Stress Impact: &lt;n&gt; su at current speed」（256 RPM = 16384 su）；静止（speed == 0）时
 *       再追加一行灰色「最低需求转速：256 RPM」，让未通电的军刀台也能看出门槛。非 0 低速时该行
 *       由悬浮区红字给出，避免两个区块重复。</li>
 * </ul>
 *
 * <p>本 mixin 在 {@code "mixins"}（公共）段注册（tick 跑在逻辑服务端、护目镜方法跑客户端，双端都要织入），
 * {@code DimBlendMixinPlugin} 按 {@code create_sabers && create && classPresent(目标BE)} 门控。</p>
 */
@Mixin(targets = "leroidesafk.createsabers.block.SaberTableBlockEntity", remap = false)
public abstract class SaberTableBlockEntityMixin extends KineticBlockEntity {

    private SaberTableBlockEntityMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** tick() 内唯一一次 {@code getSpeed()} 调用点（offset 92，owner 是 SaberTableBlockEntity 自身）。 */
    @WrapOperation(
            method = "tick()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lleroidesafk/createsabers/block/SaberTableBlockEntity;getSpeed()F"),
            require = 1,
            allow = 1)
    private float dimblend$gateCraftSpeed(@Coerce Object self, Operation<Float> original) {
        float speed = original.call(self);
        return SaberTableKineticRules.meetsMinimumSpeed(speed) ? speed : 0.0F;
    }

    @Override
    public boolean addToTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        boolean added = super.addToTooltip(tooltip, isPlayerSneaking);
        if (SaberTableKineticRules.shouldWarnLowSpeed(getSpeed())) {
            tooltip.add(Component.translatable(
                            SaberTableKineticRules.MIN_SPEED_TOOLTIP_KEY,
                            SaberTableKineticRules.MIN_REQUIRED_RPM_DISPLAY)
                    .withStyle(ChatFormatting.RED));
            return true;
        }
        return added;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        boolean added = super.addToGoggleTooltip(tooltip, isPlayerSneaking);
        if (getSpeed() == 0.0F) {
            tooltip.add(Component.translatable(
                            SaberTableKineticRules.MIN_SPEED_TOOLTIP_KEY,
                            SaberTableKineticRules.MIN_REQUIRED_RPM_DISPLAY)
                    .withStyle(ChatFormatting.GRAY));
            return true;
        }
        return added;
    }
}