package dimblend.experience.compat.tacz;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * TACZ「长按换弹键 = 检视 / 短按 = 换弹」及「HUD 枪内弹药仅检视期间显示」的客户端接线（2026-11-29）。
 *
 * <p>{@code dimblend-experience} 编译期不引入 TACZ jar（对齐 CI 无本地 blob 约定），因此对
 * {@code com.tacz.guns.*} 的调用统一经由懒加载反射句柄缓存（仅在 {@code tacz} 在场时解析一次，
 * 与 {@code tacz-neoforge-1.21.1-1.1.8-hotfix-r1.jar} 的 {@code javap} 签名逐一对齐）。</p>
 */
public final class TaczReloadInspectClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 最近一次客户端 tick 采样到的「主手枪械正在播放检视动画」标志。 */
    private static volatile boolean inspectAnimationActive;

    private static volatile boolean reflectionReady;
    private static volatile boolean reflectionFailed;
    private static KeyMapping reloadKey;
    private static Class<?> iGunClass;
    private static Method useInventoryAmmoMethod;
    private static Method fromLocalPlayerMethod;
    private static Method operatorReloadMethod;
    private static Method operatorInspectMethod;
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

    /** 当前是否应显示 HUD 左侧真实枪内弹药数（仅检视动画期间或刚触发检视时返回 {@code true}）。 */
    public static boolean shouldShowAmmoCount() {
        return inspectAnimationActive || TaczReloadInspect.isInspecting();
    }

    /** 断线或离开世界时清空按键状态与动画缓存。 */
    public static void resetAll() {
        inspectAnimationActive = false;
        TaczReloadInspect.reset();
    }

    private static boolean ensureBound() {
        if (reflectionReady) {
            return true;
        }
        if (reflectionFailed) {
            return false;
        }
        try {
            Class<?> reloadKeyClass = Class.forName("com.tacz.guns.client.input.ReloadKey");
            Field keyField = reloadKeyClass.getField("RELOAD_KEY");
            reloadKey = (KeyMapping) keyField.get(null);

            iGunClass = Class.forName("com.tacz.guns.api.item.IGun");
            useInventoryAmmoMethod = iGunClass.getMethod("useInventoryAmmo", ItemStack.class);

            Class<?> operatorClass = Class.forName("com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator");
            fromLocalPlayerMethod = operatorClass.getMethod("fromLocalPlayer", LocalPlayer.class);
            operatorReloadMethod = operatorClass.getMethod("reload");
            operatorInspectMethod = operatorClass.getMethod("inspect");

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

    /**
     * 处理一次 {@code InputEvent.Key}。由 {@code TaczReloadKeyMixin} 在
     * {@code ReloadKey#onReloadPress} 的 HEAD 调用。
     *
     * @return {@code true} 表示吞掉这次事件（按下与松开都吞：原版在按下时换弹的那条路必须断掉）
     */
    public static boolean handleKeyEvent(InputEvent.Key event) {
        if (!ensureBound() || reloadKey == null) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            resetAll();
            return false;
        }
        if (!reloadKey.matches(event.getKey(), event.getScanCode())) {
            return false;
        }
        int action = event.getAction();
        long now = Util.getMillis();
        if (action == 1) {
            if (minecraft.screen != null || player.isSpectator()
                    || !isGun(player.getMainHandItem())) {
                return false;
            }
            TaczReloadInspect.press(now);
            return true;
        }
        if (action == 0) {
            if (!TaczReloadInspect.isPressing()) {
                return false;
            }
            switch (TaczReloadInspect.release(now)) {
                case RELOAD -> performReload(minecraft, player);
                case INSPECT -> performInspect(minecraft, player);
                default -> {
                }
            }
            return true;
        }
        return false;
    }

    /**
     * 每 tick 轮询：刷新检视动画缓存，并检查是否按住满 400ms 转检视。
     */
    private static void onClientTick(ClientTickEvent.Post event) {
        if (!ensureBound() || reloadKey == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            resetAll();
            return;
        }
        inspectAnimationActive = probeInspectAnimation(player.getMainHandItem());
        if (minecraft.screen != null) {
            TaczReloadInspect.reset();
            return;
        }
        if (!TaczReloadInspect.isPressing()) {
            return;
        }
        if (!reloadKey.isDown()) {
            TaczReloadInspect.reset();
            return;
        }
        if (TaczReloadInspect.poll(Util.getMillis()) == TaczReloadInspect.Action.INSPECT) {
            performInspect(minecraft, player);
        }
    }

    private static boolean isGun(ItemStack stack) {
        return !stack.isEmpty() && iGunClass != null && iGunClass.isInstance(stack.getItem());
    }

    /** 探测当前主手枪械的 {@code AnimationController} 是否有正在播放/过渡的 {@code inspect*} 轨道。 */
    private static boolean probeInspectAnimation(ItemStack stack) {
        if (!isGun(stack)) {
            return false;
        }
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
            // Keep silent per tick; reflection handles were already validated in ensureBound().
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

    private static void performInspect(Minecraft minecraft, LocalPlayer player) {
        if (minecraft.screen != null || player.isSpectator() || !isGun(player.getMainHandItem())) {
            TaczReloadInspect.reset();
            return;
        }
        try {
            Object operator = fromLocalPlayerMethod.invoke(null, player);
            if (operator != null) {
                operatorInspectMethod.invoke(operator);
                inspectAnimationActive = true;
            }
        } catch (ReflectiveOperationException e) {
            LOGGER.warn("[dimblend-experience] TACZ inspect call failed: {}", e.toString());
        }
    }

    private static void performReload(Minecraft minecraft, LocalPlayer player) {
        if (minecraft.screen != null || player.isSpectator()) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        if (!isGun(stack)) {
            return;
        }
        try {
            if (Boolean.TRUE.equals(useInventoryAmmoMethod.invoke(stack.getItem(), stack))) {
                return;
            }
            Object operator = fromLocalPlayerMethod.invoke(null, player);
            if (operator != null) {
                operatorReloadMethod.invoke(operator);
            }
        } catch (ReflectiveOperationException e) {
            LOGGER.warn("[dimblend-experience] TACZ reload call failed: {}", e.toString());
        }
    }

    private TaczReloadInspectClient() {
    }
}
