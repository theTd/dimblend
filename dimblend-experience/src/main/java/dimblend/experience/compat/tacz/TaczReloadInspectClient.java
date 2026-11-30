package dimblend.experience.compat.tacz;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * 读取 TACZ 的同步换弹状态与检视动画，驱动弹匣余量 HUD。
 *
 * <p>{@code dimblend-experience} 编译期不引入 TACZ jar（对齐 CI 无本地 blob 约定），因此对
 * {@code com.tacz.guns.*} 的调用统一经由懒加载反射句柄缓存（仅在 {@code tacz} 在场时解析一次，
 * 与 {@code tacz-neoforge-1.21.1-1.1.8-hotfix-r1.jar} 的 {@code javap} 签名逐一对齐）。</p>
 */
public final class TaczReloadInspectClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final TaczReloadInspect HUD_STATE = new TaczReloadInspect();

    private static boolean reflectionReady;
    private static boolean reflectionFailed;
    private static Class<?> iGunClass;
    private static Method getGunIdMethod;
    private static Method fromLivingEntityMethod;
    private static Method getSynReloadStateMethod;
    private static Method getStateTypeMethod;
    private static Method isReloadingMethod;
    private static Method getGunDisplayMethod;
    private static Method getAnimationStateMachineMethod;
    private static Method getAnimationControllerMethod;
    private static Method getUpdatingTrackArrayMethod;
    private static Method getAnimationMethod;
    private static Method isRunningMethod;
    private static Method isHoldingMethod;
    private static Method isTransitioningMethod;
    private static Method runnerGetAnimationMethod;
    private static Method runnerGetTransitionToMethod;
    private static Field objectAnimationNameField;

    /**
     * 注册每 tick 轮询。只在 {@code FMLClientSetupEvent} 的 {@code enqueueWork} 里调用。
     */
    public static void install() {
        NeoForge.EVENT_BUS.addListener(TaczReloadInspectClient::onClientTick);
    }

    public static boolean shouldShowAmmoCount() {
        LocalPlayer player = getPlayer();
        if (player == null) {
            return false;
        }
        ItemStack stack = player.getMainHandItem();
        long now = Util.getMillis();
        // Recheck the main hand before drawing so a slot change cannot show the previous gun's count.
        updateReloadState(player, stack, now);
        return HUD_STATE.shouldShowAmmoCount(now, isGun(stack) && probeInspectAnimation(stack));
    }

    /** 断线或离开世界时清空 HUD 状态。 */
    public static void resetAll() {
        HUD_STATE.resetAll();
    }

    private static LocalPlayer getPlayer() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            resetAll();
            return null;
        }
        return ensureBound() ? minecraft.player : null;
    }

    private static boolean ensureBound() {
        if (reflectionReady) {
            return true;
        }
        if (reflectionFailed) {
            return false;
        }
        try {
            iGunClass = Class.forName("com.tacz.guns.api.item.IGun");
            getGunIdMethod = iGunClass.getMethod("getGunId", ItemStack.class);

            Class<?> operatorClass = Class.forName("com.tacz.guns.api.entity.IGunOperator");
            fromLivingEntityMethod = operatorClass.getMethod("fromLivingEntity", LivingEntity.class);
            getSynReloadStateMethod = operatorClass.getMethod("getSynReloadState");
            getStateTypeMethod = getSynReloadStateMethod.getReturnType().getMethod("getStateType");
            isReloadingMethod = getStateTypeMethod.getReturnType().getMethod("isReloading");

            Class<?> timelessApiClass = Class.forName("com.tacz.guns.api.TimelessAPI");
            getGunDisplayMethod = timelessApiClass.getMethod("getGunDisplay", ItemStack.class);

            Class<?> displayClass = Class.forName("com.tacz.guns.client.resource.GunDisplayInstance");
            getAnimationStateMachineMethod = displayClass.getMethod("getAnimationStateMachine");

            Class<?> smClass = Class.forName("com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine");
            getAnimationControllerMethod = smClass.getMethod("getAnimationController");

            Class<?> controllerClass = Class.forName("com.tacz.guns.api.client.animation.AnimationController");
            getUpdatingTrackArrayMethod = controllerClass.getMethod("getUpdatingTrackArray");
            getAnimationMethod = controllerClass.getMethod("getAnimation", int.class);

            Class<?> runnerClass = Class.forName("com.tacz.guns.api.client.animation.ObjectAnimationRunner");
            isRunningMethod = runnerClass.getMethod("isRunning");
            isHoldingMethod = runnerClass.getMethod("isHolding");
            isTransitioningMethod = runnerClass.getMethod("isTransitioning");
            runnerGetAnimationMethod = runnerClass.getMethod("getAnimation");
            runnerGetTransitionToMethod = runnerClass.getMethod("getTransitionTo");

            Class<?> animClass = Class.forName("com.tacz.guns.api.client.animation.ObjectAnimation");
            objectAnimationNameField = animClass.getField("name");

            reflectionReady = true;
            return true;
        } catch (ReflectiveOperationException e) {
            reflectionFailed = true;
            LOGGER.warn("[dimblend-experience] Failed to bind TACZ reload/inspect reflection handles: {}",
                    e.toString());
            return false;
        }
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        LocalPlayer player = getPlayer();
        if (player != null) {
            // Track reload completion even while the HUD is hidden.
            updateReloadState(player, player.getMainHandItem(), Util.getMillis());
        }
    }

    private static void updateReloadState(LocalPlayer player, ItemStack stack, long now) {
        try {
            Object item = isGun(stack) ? stack.getItem() : null;
            Object id = item == null ? null : getGunIdMethod.invoke(item, stack);
            Object operator = fromLivingEntityMethod.invoke(null, player);
            Object reloadState = getSynReloadStateMethod.invoke(operator);
            boolean reloading = reloadState != null
                    && Boolean.TRUE.equals(isReloadingMethod.invoke(getStateTypeMethod.invoke(reloadState)));
            HUD_STATE.update(player.getInventory().selected, item, id, reloading, now);
        } catch (ReflectiveOperationException e) {
            resetAll();
        }
    }

    private static boolean isGun(ItemStack stack) {
        return !stack.isEmpty() && iGunClass.isInstance(stack.getItem());
    }

    /** 探测当前主手枪械的 {@code AnimationController} 是否有正在播放/过渡的 {@code inspect*} 轨道。 */
    private static boolean probeInspectAnimation(ItemStack stack) {
        try {
            Object optObj = getGunDisplayMethod.invoke(null, stack);
            if (!(optObj instanceof Optional<?> displayOpt) || displayOpt.isEmpty()) {
                return false;
            }
            Object sm = getAnimationStateMachineMethod.invoke(displayOpt.get());
            if (sm == null) {
                return false;
            }
            Object controller = getAnimationControllerMethod.invoke(sm);
            if (controller == null) {
                return false;
            }
            Object tracksObj = getUpdatingTrackArrayMethod.invoke(controller);
            if (!(tracksObj instanceof Iterable<?> tracks)) {
                return false;
            }
            for (Object trackObj : tracks) {
                if (!(trackObj instanceof Integer track)) {
                    continue;
                }
                Object runner = getAnimationMethod.invoke(controller, track);
                if (isRunnerInspecting(runner)) {
                    return true;
                }
            }
        } catch (ReflectiveOperationException e) {
            // Reflection handles were already validated in ensureBound().
        }
        return false;
    }

    private static boolean isRunnerInspecting(Object runner) throws ReflectiveOperationException {
        if (runner == null) {
            return false;
        }
        boolean running = Boolean.TRUE.equals(isRunningMethod.invoke(runner));
        boolean holding = Boolean.TRUE.equals(isHoldingMethod.invoke(runner));
        if (running || holding) {
            Object anim = runnerGetAnimationMethod.invoke(runner);
            if (anim != null && TaczReloadInspect.isInspectAnimationName(
                    (String) objectAnimationNameField.get(anim))) {
                return true;
            }
        }
        if (Boolean.TRUE.equals(isTransitioningMethod.invoke(runner))) {
            Object target = runnerGetTransitionToMethod.invoke(runner);
            if (target != null) {
                Object targetAnim = runnerGetAnimationMethod.invoke(target);
                if (targetAnim != null && TaczReloadInspect.isInspectAnimationName(
                        (String) objectAnimationNameField.get(targetAnim))) {
                    return true;
                }
            }
        }
        return false;
    }

    private TaczReloadInspectClient() {
    }
}
