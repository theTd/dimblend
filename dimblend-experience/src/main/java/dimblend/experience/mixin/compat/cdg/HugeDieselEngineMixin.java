package dimblend.experience.mixin.compat.cdg;

import dimblend.experience.advancement.DblAdvancementTriggers;

import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.PoweredEngineShaftBlockEntity;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dimblend.experience.Config;
import dimblend.experience.compat.cdg.CdgAttachments;
import dimblend.experience.compat.cdg.CdgBoostMath;
import dimblend.experience.compat.cdg.CdgEngineDamage;
import dimblend.experience.compat.cdg.CdgEngineState;
import dimblend.experience.compat.cdg.CdgFluctuationMath;
import dimblend.experience.compat.cdg.CdgKineticOverload;
import dimblend.experience.compat.cdg.CdgLoadGrace;
import dimblend.experience.compat.cdg.CdgOverloadFuse;
import dimblend.experience.compat.cdg.CdgOverloadMath;
import dimblend.experience.compat.cdg.CdgOverloadProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * B5 大型柴油引擎：热机爬梯 + 额定波动（输出取整到整数 rpm，2026-10-16 拍板）
 * + 过载损坏（与普通/组合式同口径）。
 * B9 boost 启动同口径覆盖（每会话一次，|轴转速| > 当前阶梯时前推 rampTicks 到
 * min(|轴转速|, 0.8×额定) 档位，见 tick RETURN 内联注释与 {@link CdgBoostMath}）。
 *
 * <p>巨型机为 {@code SmartBlockEntity}（非 Kinetic），经
 * {@link PoweredEngineShaftBlockEntity#update} 出力：tick 内唯一一次
 * {@code shaft.update(pos, dir, capacity, cachedFuelSpeed * throttle)} 调用
 * （CDG 1.3.15 源码）把转速写入轴的多引擎表并取最大输出。
 * 调速点 = 该调用的 speed 参数（index 3，{@link #dimblend$rampSpeed} 替换）；
 * 计时与波动抽取在 tick RETURN 推进（getter/参数替换保持纯函数）。
 * 饱和判定与该调用实参同源（{@code |getFuelSpeed * getThrottle|}，注意 1.3.15
 * 此处未乘 upgrade 倍率——与上游保持一致，不另做修正；2026-10-16 B11 起
 * throttle 由 EngineThrottleLockMixin 恒锁 1，该项成为恒 1 因子）。</p>
 *
 * <p>B6 过载警告与引信（用户拍板，引信不可中断）：轴缓存 {@code overStressed} 为真时先按三关
 * 复核（见 {@code CdgKineticOverload}；2026-10-13 修订——整网实时账、已加载成员实时账、
 * 全网额定容量覆盖判定；加载期 {@code addSilently} 不 sync，缓存位会粘住），
 * 三关全真连续 40 tick（2 秒）才确认，期间爬梯/波动计时冻结；判否（粘位/毒账/
 * 爬梯可覆盖）不累计也不冻结，照常推进爬梯。确认累计首 tick 即播警告音
 * （2026-10-14 拍板提前，原在点引信当 tick）；确认前解除过载（累计清零）即掐掉，
 * 点引信后播完不掐。确认后先摘轴侧登记（否则轴残留末速空转），再点引信——出力归零，
 * 引信期间每 tick 播 large_smoke（delta 0.2,0.2,0.2 / speed 0 / count 10）；
 * 实时不过载不累计（确认进度不跨存档携带）。4 秒（80 tick 引信，2026-10-15 拍板
 * 再延后 2 秒）后爆音 1 次（音量 4.0）+ 爆炸粒子
 * （delta 1,1,1 / speed 0 / count 100），<b>2026-11-25 起不再 {@code destroyBlock}</b>，
 * 而是摘轴登记 + 把本机打成"活塞损坏"（{@link CdgEngineDamage}：出力 0、不烧油、每 5 tick 黑烟、
 * 右键 {@code engine_piston} 换活塞修复）。红石关停/燃尽/负载恢复都不取消引信。
 * 燃尽走原版停机（不干预）。</p>
 *
 * <p>状态复用 {@link CdgEngineState} 附件（rampTicks/fluct 系 + 引信，持久化）；
 * 全部 handler 先行 ServerLevel 守卫，仅服务端读 SERVER 配置。</p>
 */
@Mixin(HugeDieselEngineBlockEntity.class)
public abstract class HugeDieselEngineMixin {

    @Unique
    private static final float dimblend$IGNITION_RPM = 16.0F;
    @Unique
    private static final float dimblend$RAMP_STEP_RPM = 2.0F;
    @Unique
    private static final int dimblend$RAMP_STEP_TICKS = 80;
    @Unique
    private static final float dimblend$FLUCT_MIN = 0.8F;
    @Unique
    private static final int dimblend$FLUCT_MIN_TICKS = 20;
    @Unique
    private static final int dimblend$FLUCT_MAX_TICKS = 60;

    /**
     * B5 调速：替换传给轴的额定转速为爬梯/波动值。tick 双端执行，
     * 非服务端原样透传（轴转速客户端由网络同步）；闩锁（引信进行中/爆机失败回退）期间给 0。
     */
    @ModifyArg(
            method = "tick()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/jesz/createdieselgenerators/content/diesel_engine/huge/PoweredEngineShaftBlockEntity;update(Lnet/minecraft/core/BlockPos;IFF)V"),
            index = 3, require = 1, allow = 1)
    private float dimblend$rampSpeed(float rated) {
        HugeDieselEngineBlockEntity self = (HugeDieselEngineBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel)) {
            return rated;
        }
        if (!Config.DIESEL_ENGINE_BEHAVIOR.get()) {
            return rated;
        }
        CdgEngineState state = self.getData(CdgAttachments.ENGINE_STATE);
        // 2026-11-25 活塞损坏：转轴输出恒 0（enabled() 也已为 false，这里是双保险）
        if (Config.DIESEL_ENGINE_OVERLOAD.get() && state.pistonDamaged) {
            return 0.0F;
        }
        if (Config.DIESEL_ENGINE_OVERLOAD.get() && state.overloadLatched) {
            return 0.0F;
        }
        return dimblend$steppedSpeed(state, rated);
    }

    /** B5 爬梯/波动转速（闩锁由调用方先判）。 */
    @Unique
    private float dimblend$steppedSpeed(CdgEngineState state, float rated) {
        float stepped = Math.min(
                dimblend$IGNITION_RPM + dimblend$RAMP_STEP_RPM * (state.rampTicks / dimblend$RAMP_STEP_TICKS),
                rated);
        if (stepped >= rated) {
            // B3 波动输出取整（2026-10-16 拍板，与 DieselEngineRampMixin 同口径）
            stepped = CdgFluctuationMath.fluctuatedSpeed(rated, state.fluctFactor);
        }
        return stepped;
    }

    /**
     * B5 计时 + B6 过载引信（每 tick 收尾，仅服务端）：引信进行中→只推进倒计时
     * （不可中断，到时摘登记+爆音+粒子+自毁）；闩锁回退→重新加油解除；
     * 停转（无油/红石关停/燃尽/模拟调速归零）→复位爬梯计时（引信除外）；
     * 轴过载 → 累计首 tick 播警告音（确认前解除即掐掉），满确认窗口摘登记 + 点引信。
     * 爬梯/波动计时与普通机同口径。
     */
    @WrapMethod(method = "tick()V", require = 1, allow = 1)
    private void dimblend$hugeIgnitionAndOverload(Operation<Void> original) {
        original.call();
        HugeDieselEngineBlockEntity self = (HugeDieselEngineBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!Config.DIESEL_ENGINE_BEHAVIOR.get()) {
            return;
        }
        CdgEngineState state = self.getData(CdgAttachments.ENGINE_STATE);
        if (Config.DIESEL_ENGINE_OVERLOAD.get() && state.pistonDamaged) {
            // 2026-11-26 口径：零耗油/静音由 IEngine 门控（EngineFuelGateMixin）统一处理
            // （巨型机的扣油块在 enabled() 内、轴侧登记由原版 tick 的 enabled()==false 分支摘掉）。
            // 这里只补黑烟 + 偶发灭火音；3×3 结构里只让坐标最小的那台发声，避免九台同时爆响。
            boolean soundAnchor = CdgEngineDamage.isSoleDamagedSpeaker(
                    level, self.getBlockPos(), HugeDieselEngineBlockEntity.class);
            CdgEngineDamage.tickDamagedAmbience(level, self.getBlockPos(), state, soundAnchor);
            state.rampTicks = 0;
            state.fluctTicksLeft = 0;
            state.boostConsumed = false;
            return;
        }
        if (!Config.DIESEL_ENGINE_OVERLOAD.get()) {
            // 关开关=未进不可挽回：累计中的警告音掐掉，再清闩锁/引信字段
            CdgOverloadFuse.clearConfirmation(level, state);
            if (state.clearOverload()) {
                self.setChanged();
            }
        }
        boolean wasLatched = state.overloadLatched;
        CdgOverloadProbe.touch(self);
        boolean loadGrace = CdgLoadGrace.active(level);
        if (state.fuseActive) {
            if (loadGrace) {
                return; // 读档宽限：倒计时暂停，宽限过后接着走
            }
            // B6 引信优先且不可中断：只推进倒计时；到时爆音+粒子，
            // 然后把本机打成"活塞损坏"（2026-11-25 口径：不再 destroyBlock）。
            // 自毁前重摘一次登记——倒计时内轴登记可能被别的引擎 tick 覆盖写回；
            // BE 存活守卫：本体已被手拆时 level.getBlockEntity(pos) 不再是 self，只清引信。
            BlockPos pos = self.getBlockPos();
            if (CdgOverloadFuse.tickFuse(level, pos, state, () -> {
                if (level.getBlockEntity(pos) != (Object) self) {
                    return;
                }
                CdgEngineDamage.detachHugeShaft(self);
                CdgEngineDamage.markDamaged(self);
                DblAdvancementTriggers.onDieselEngineOverload(level, pos);
            })) {
                // 引信归零：markDamaged 已把损坏位置上并清了闩锁/引信/爬梯
                state.rampTicks = 0;
                state.fluctTicksLeft = 0;
                state.boostConsumed = false;
            }
            // 引信倒计时每 tick 标脏（理由见 DieselEngineRampMixin）
            self.setChanged();
            return;
        }
        PoweredEngineShaftBlockEntity shaft = self.getShaft();
        if (shaft == null) {
            CdgOverloadFuse.clearConfirmation(level, state);
            return;
        }
        int fuelAmount = self.getTank().getFluidAmount();
        if (state.overloadLatched) {
            // 自毁失败回退：闩锁语义与普通机一致，重新加油（有效燃油且油量上升）解除、全新点火
            if (self.validFS() && fuelAmount > state.lastFuelAmount) {
                state.overloadLatched = false;
                state.rampTicks = 0;
                state.fluctTicksLeft = 0;
                state.boostConsumed = false;
            }
        }
        state.lastFuelAmount = fuelAmount;
        if (!self.enabled() || self.getThrottle() == 0.0F) {
            // 未运行（无油/无效燃油/燃尽）：复位计时，与普通机"停转复位"一致
            // （rampTicks 复位=点火会话结束，B9 boost 消费标志一并清除）；
            // 且轴过载此时与其他引擎有关，不得炸本机。
            // getThrottle()==0 分支自 2026-10-16 B11（EngineThrottleLockMixin 恒锁 1）起恒假，
            // 仅作配置关总开关透传时的兜底保留
            CdgOverloadFuse.clearConfirmation(level, state);
            state.rampTicks = 0;
            state.fluctTicksLeft = 0;
            state.boostConsumed = false;
            return;
        }
        if (Config.DIESEL_ENGINE_OVERLOAD.get() && CdgKineticOverload.refreshedOverstressed(shaft)) {
            // B6 过载损坏（只炸本体）：三关全真（缓存位 + 已加载实时账过载 + 已加载
            // 应力超出全网额定容量）连续 40 tick（2 秒，见 CdgOverloadMath）确认才点
            // 引信。粘住的缓存位在复核时按实时值刷掉，不累计；判否形态（毒账/爬梯
            // 可覆盖）落回下方正常推进爬梯，不冻结。确认累计期间爬梯/波动计时冻结
            // （直接 return，不断也不复位），燃油照常扣除；累计首 tick 即播警告音
            // （确认前解除由复位路径掐掉，点引信后播完不掐）；确认后先摘轴侧登记防
            // 残留末速空转，再点引信
            if (loadGrace) {
                // 读档宽限：网络仍在重建，不累计；同未确认口径冻结爬梯/波动
                CdgOverloadFuse.clearConfirmation(level, state);
                return;
            }
            state.overloadTicks = CdgOverloadMath.countOverloadTick(state.overloadTicks);
            if (state.overloadTicks == 1) {
                // 过载一开始（确认累计首 tick）即播警告音；确认前解除会被掐掉
                CdgOverloadFuse.startWarning(level, self.getBlockPos());
            }
            if (!CdgOverloadMath.isOverloadConfirmed(state.overloadTicks)) {
                return;
            }
            BlockPos pos = self.getBlockPos();
            // 探针先于摘登记：摘轴侧登记会改轴的账本，先转储才能看到误判当时的读数
            CdgOverloadProbe.fuseStart(self, shaft, "fuel=" + self.validFS() + " fuelAmount=" + fuelAmount
                    + " enabled=" + self.enabled() + " throttle=" + self.getThrottle()
                    + " fuelSpeed=" + self.getFuelSpeed() + " cachedFuelSpeed=" + self.getCachedFuelSpeed()
                    + " ramp=" + state.rampTicks + " fluct=" + state.fluctFactor
                    + " overloadTicks=" + state.overloadTicks + " wasLatched=" + wasLatched
                    + " shaftEngines=" + shaft.engines.size());
            shaft.removeGenerator(pos);
            CdgOverloadFuse.startFuse(level, pos, state);
            if (wasLatched != state.overloadLatched) {
                self.setChanged();
            }
            return;
        }
        CdgOverloadFuse.clearConfirmation(level, state);
        // 饱和判定与传轴实参同源（见类 javadoc）：|getFuelSpeed * getThrottle|
        float rated = Math.abs(self.getFuelSpeed() * self.getThrottle());
        // B9 boost 启动（每会话一次，与普通/组合式同口径）：|网络转速|（读轴 BE
        // getSpeed()，CdgPlacementGuard 同先例）> 当前阶梯时前推 rampTicks 到
        // min(|网络转速|, 0.8×额定) 档位；过载确认期上方分支早退，boost 自然冻结
        float rampTarget = dimblend$IGNITION_RPM
                + dimblend$RAMP_STEP_RPM * (state.rampTicks / dimblend$RAMP_STEP_TICKS);
        float boostTarget = CdgBoostMath.boostTarget(Math.abs(shaft.getSpeed()), rated);
        if (CdgBoostMath.shouldBoost(state.boostConsumed, boostTarget, rampTarget)) {
            state.rampTicks = CdgBoostMath.rampTicksFor(boostTarget);
            state.boostConsumed = true;
            rampTarget = dimblend$IGNITION_RPM
                    + dimblend$RAMP_STEP_RPM * (state.rampTicks / dimblend$RAMP_STEP_TICKS);
        }
        state.rampTicks++;
        if (rampTarget >= rated) {
            if (--state.fluctTicksLeft <= 0) {
                state.fluctFactor = dimblend$FLUCT_MIN + level.random.nextFloat() * (1.0F - dimblend$FLUCT_MIN);
                state.fluctTicksLeft = level.random.nextInt(dimblend$FLUCT_MIN_TICKS, dimblend$FLUCT_MAX_TICKS);
            }
        } else {
            state.fluctTicksLeft = 0;
        }
        // 不逐 tick 标脏（与普通机一致：只有闩锁跃迁才标；重载后重爬无代价）
        // 引信 tick 内的倒计时不标脏：崩溃窗口内至多丢 1 tick 倒计时，可接受
    }
}
