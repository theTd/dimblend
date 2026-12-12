package dimblend.experience.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.tacz.TaczReloadInspectClient;
import dimblend.experience.compat.tacz.UnderwaterGunHands;

/**
 * 客户端入水/出水边沿清理。
 *
 * <p>入水时把 ADS、充能、拔枪、拉栓、装弹这些"岸上已经开始"的客户端状态主动复位，
 * 并清掉 TaCZ 的 keep-item 缓存；服务端会被各自的 tick 入口再次取消。
 * 出水时同样清一次 keep 缓存，让 {@code ItemInHandRenderer#tick} 从空手过渡回枪。</p>
 *
 * <p>只用 {@code @EventBusSubscriber}，不需要在 {@code DimBlendClient} 里额外注册。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT)
public final class UnderwaterGunClient {

    private static final String CLIENT_OPERATOR_CLASS =
            "com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator";
    private static final String LOCAL_PLAYER_CLASS = "net.minecraft.client.player.LocalPlayer";
    private static final String DATA_HOLDER_CLASS =
            "com.tacz.guns.client.gameplay.LocalPlayerDataHolder";
    private static final String KEEPING_CLASS =
            "com.tacz.guns.api.client.other.KeepingItemRenderer";
    private static final String ITEM_IN_HAND_RENDERER_CLASS =
            "net.minecraft.client.renderer.ItemInHandRenderer";

    private static final Class<?> CLIENT_OPERATOR = findClass(CLIENT_OPERATOR_CLASS);
    private static final Class<?> LOCAL_PLAYER = findClass(LOCAL_PLAYER_CLASS);
    private static final Method FROM_LOCAL_PLAYER = method(CLIENT_OPERATOR, "fromLocalPlayer", LOCAL_PLAYER);
    private static final Method AIM = method(CLIENT_OPERATOR, "aim", boolean.class);
    private static final Method RESET_DRAW = method(CLIENT_OPERATOR, "resetDraw");
    private static final Method CRAWL = method(CLIENT_OPERATOR, "crawl", boolean.class);
    private static final Method IS_CRAWL = method(CLIENT_OPERATOR, "isCrawl");
    private static final Method GET_DATA_HOLDER = method(CLIENT_OPERATOR, "getDataHolder");
    private static final Method DATA_RESET = method(findClass(DATA_HOLDER_CLASS), "reset");
    private static final Class<?> KEEPING = findClass(KEEPING_CLASS);
    private static final Method GET_RENDERER = method(KEEPING, "getRenderer");
    private static final Class<?> ITEM_IN_HAND_RENDERER = findClass(ITEM_IN_HAND_RENDERER_CLASS);
    // FP5 F2：原版缓存只在 equip 进度 < 0.1 时回写；出水边沿要主动把它对齐到实时手。
    private static final Field MAIN_HAND_ITEM = field(ITEM_IN_HAND_RENDERER, "mainHandItem");
    private static final Field OFF_HAND_ITEM = field(ITEM_IN_HAND_RENDERER, "offHandItem");
    private static final Field MAIN_HAND_HEIGHT = field(ITEM_IN_HAND_RENDERER, "mainHandHeight");
    private static final Field O_MAIN_HAND_HEIGHT = field(ITEM_IN_HAND_RENDERER, "oMainHandHeight");
    private static final Field OFF_HAND_HEIGHT = field(ITEM_IN_HAND_RENDERER, "offHandHeight");
    private static final Field O_OFF_HAND_HEIGHT = field(ITEM_IN_HAND_RENDERER, "oOffHandHeight");

    private static boolean active;

    private UnderwaterGunClient() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            active = false;
            return;
        }
        boolean now = UnderwaterGunHands.hasAnyGunUnderwater(player);
        if (now && !active) {
            release(player);
        } else if (!now && active) {
            // 出水边沿：先把原版缓存栈对齐到实时手，再清 TaCZ keep 缓存。
            // 否则这一帧仍是"缓存空手 + 实时枪"（FP5 §4 的 ≤1 tick 错位窗口）。
            syncItemInHandCache(player);
            clearKeeping();
            TaczReloadInspectClient.resetAll();
        }
        active = now;
    }

    private static void release(LocalPlayer player) {
        UnderwaterGunHands.cancelReload(player);
        try {
            Object operator = FROM_LOCAL_PLAYER == null ? null : FROM_LOCAL_PLAYER.invoke(null, player);
            if (operator != null) {
                if (AIM != null) {
                    AIM.invoke(operator, false);
                }
                if (RESET_DRAW != null) {
                    RESET_DRAW.invoke(operator);
                }
                if (CRAWL != null && IS_CRAWL != null && (Boolean) IS_CRAWL.invoke(operator)) {
                    // 岸上已经在爬行时，入水要退出；crawl(false) 不会被客户端 mixin 挡。
                    CRAWL.invoke(operator, false);
                }
                if (GET_DATA_HOLDER != null && DATA_RESET != null) {
                    Object data = GET_DATA_HOLDER.invoke(operator);
                    if (data != null) {
                        DATA_RESET.invoke(data);
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 枪械状态复位是尽力而为；失败也不能把异常抛进客户端 tick。
        }
        TaczReloadInspectClient.resetAll();
        clearKeeping();
    }

    /** 清 TaCZ 的 keep-item 缓存，避免旧的"保持枪外观"挡住空手过渡；字段/类不在时静默跳过。 */
    private static void clearKeeping() {
        if (GET_RENDERER == null || ITEM_IN_HAND_RENDERER == null) {
            return;
        }
        try {
            Object renderer = GET_RENDERER.invoke(null);
            if (renderer == null) {
                return;
            }
            setLong("tacz$KeepTimeMs", renderer, 0L);
            setLong("tacz$KeepTimestamp", renderer, 0L);
            setObject("tacz$KeepItem", renderer, null);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    /**
     * 出水当帧把原版第一人称缓存对齐到实时手（FP5 F2）。
     *
     * <p>浸没期间 {@code UnderwaterFirstPersonMixin} 让 {@code ItemInHandRenderer#tick} 看到空手，
     * {@code mainHandItem} 被写成 {@code EMPTY}、{@code mainHandHeight} 降到 0。出水后 SBM 立刻按
     * <b>实时</b>手重画枪，但原版缓存要等下一次 {@code tick()} 才回写：这一帧的手臂/装备进度
     * 仍按缓存算，就是出水时的手腕甩动。这里在水位边沿直接写回实时栈并清零 equip 进度，
     * 下次 {@code tick()} 的 {@code mainHandHeight < 0.1} 分支接手，过渡不再从半途插值。</p>
     */
    private static void syncItemInHandCache(LocalPlayer player) {
        ItemInHandRenderer renderer = Minecraft.getInstance().gameRenderer.itemInHandRenderer;
        try {
            setObject(MAIN_HAND_ITEM, renderer, player.getMainHandItem());
            setObject(OFF_HAND_ITEM, renderer, player.getOffhandItem());
            setFloat(MAIN_HAND_HEIGHT, renderer, 0.0F);
            setFloat(O_MAIN_HAND_HEIGHT, renderer, 0.0F);
            setFloat(OFF_HAND_HEIGHT, renderer, 0.0F);
            setFloat(O_OFF_HAND_HEIGHT, renderer, 0.0F);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 缓存同步是尽力而为；字段不存在时保持原状，绝不能把异常抛进客户端 tick。
        }
    }

    private static void setLong(String name, Object target, long value) throws ReflectiveOperationException {
        Field field = ITEM_IN_HAND_RENDERER.getDeclaredField(name);
        field.setAccessible(true);
        field.setLong(target, value);
    }

    private static void setObject(String name, Object target, Object value) throws ReflectiveOperationException {
        Field field = ITEM_IN_HAND_RENDERER.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Field field(Class<?> owner, String name) {
        if (owner == null) {
            return null;
        }
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static void setObject(Field field, Object target, Object value) throws IllegalAccessException {
        if (field != null) {
            field.set(target, value);
        }
    }

    private static void setFloat(Field field, Object target, float value) throws IllegalAccessException {
        if (field != null) {
            field.setFloat(target, value);
        }
    }

    private static Class<?> findClass(String name) {
        try {
            return Class.forName(name, false, UnderwaterGunClient.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }

    private static Method method(Class<?> owner, String name, Class<?>... parameters) {
        if (owner == null) {
            return null;
        }
        try {
            return owner.getMethod(name, parameters);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }
}
