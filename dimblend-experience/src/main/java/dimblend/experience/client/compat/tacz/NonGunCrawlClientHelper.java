package dimblend.experience.client.compat.tacz;

import dimblend.experience.compat.tacz.NonGunCrawlRules;
import dimblend.experience.compat.tacz.UnderwaterGunHands;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * TaCZ 非持枪趴下的客户端反射桥（不直接 import 任何 {@code com.tacz.*} 类，Batch 1231）。
 */
public final class NonGunCrawlClientHelper {

    private NonGunCrawlClientHelper() {
    }

    /**
     * 在 {@code CrawlKey#onCrawlPress} HEAD 尝试处理非持枪（或重枪覆盖）按键；
     * 返回 {@code true} 表示本方法已完整处理，调用方应 cancel 原方法。
     */
    public static boolean tryHandleKeyPress(InputEvent.Key event) {
        if (!isInGame() || !matchesCrawlKey(event)) {
            return false;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !NonGunCrawlRules.shouldHandlePlayer(player)) {
            return false;
        }
        if (!isCrawlEnabledInConfig() || player.isSpectator() || player.isPassenger()) {
            return true;
        }
        Object operator = clientOperator(player);
        if (operator == null) {
            return true;
        }
        boolean holdToCrawl = isHoldToCrawl();
        boolean isCrawl = holdToCrawl ? true : !readIsCrawl(operator);
        if (event.getAction() == GLFW.GLFW_PRESS) {
            if (!isCrawl || !UnderwaterGunHands.isUnderwater(player)) {
                invokeCrawl(operator, isCrawl);
            }
        } else if (holdToCrawl && event.getAction() == GLFW.GLFW_RELEASE) {
            invokeCrawl(operator, false);
        }
        return true;
    }

    /**
     * 在 {@code CrawlKey#onCrawlControllerPress} HEAD 尝试处理手柄按键；
     * 返回 {@code Boolean.TRUE}/{@code Boolean.FALSE} 表示已处理并替代返回值，返回 {@code null} 表示交还原生。
     */
    @Nullable
    public static Boolean tryHandleControllerPress(boolean isPress) {
        if (!isInGame()) {
            return null;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !NonGunCrawlRules.shouldHandlePlayer(player)) {
            return null;
        }
        if (!isCrawlEnabledInConfig() || player.isSpectator() || player.isPassenger()) {
            return Boolean.FALSE;
        }
        Object operator = clientOperator(player);
        if (operator == null) {
            return Boolean.FALSE;
        }
        boolean holdToCrawl = isHoldToCrawl();
        boolean isCrawl = holdToCrawl ? true : !readIsCrawl(operator);
        if (isPress) {
            if (!isCrawl || !UnderwaterGunHands.isUnderwater(player)) {
                invokeCrawl(operator, isCrawl);
            }
            return Boolean.TRUE;
        }
        if (holdToCrawl) {
            invokeCrawl(operator, false);
            return Boolean.TRUE;
        }
        return Boolean.FALSE;
    }

    /** 构造并向服务端发送 TaCZ 的 {@code ClientMessagePlayerCrawl(boolean)}。 */
    public static void sendCrawlPacket(boolean isCrawl) {
        Constructor<?> ctor = ClientCrawlApi.CRAWL_PACKET_CTOR;
        if (ctor == null) {
            return;
        }
        try {
            Object payload = ctor.newInstance(isCrawl);
            if (payload instanceof CustomPacketPayload custom) {
                PacketDistributor.sendToServer(custom);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    private static boolean isInGame() {
        Method m = ClientCrawlApi.IS_IN_GAME;
        if (m == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(m.invoke(null));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private static boolean matchesCrawlKey(InputEvent.Key event) {
        Field f = ClientCrawlApi.CRAWL_KEY;
        if (f == null) {
            return false;
        }
        try {
            Object key = f.get(null);
            return key instanceof KeyMapping mapping && mapping.matches(event.getKey(), event.getScanCode());
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private static boolean isCrawlEnabledInConfig() {
        return readBooleanConfig(ClientCrawlApi.SYNC_ENABLE_CRAWL, true);
    }

    private static boolean isHoldToCrawl() {
        return readBooleanConfig(ClientCrawlApi.KEY_HOLD_TO_CRAWL, false);
    }

    private static boolean readBooleanConfig(@Nullable Field field, boolean fallback) {
        if (field == null) {
            return fallback;
        }
        try {
            Object val = field.get(null);
            if (val instanceof ModConfigSpec.BooleanValue boolVal) {
                return Boolean.TRUE.equals(boolVal.get());
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return fallback;
    }

    @Nullable
    private static Object clientOperator(LocalPlayer player) {
        Class<?> iface = ClientCrawlApi.CLIENT_OPERATOR_CLASS;
        if (iface != null && iface.isInstance(player)) {
            return player;
        }
        return null;
    }

    private static boolean readIsCrawl(Object operator) {
        Method m = ClientCrawlApi.IS_CRAWL;
        if (m == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(m.invoke(operator));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private static void invokeCrawl(Object operator, boolean crawl) {
        Method m = ClientCrawlApi.CRAWL;
        if (m == null) {
            return;
        }
        try {
            m.invoke(operator, crawl);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    private static final class ClientCrawlApi {
        static final Class<?> CLIENT_OPERATOR_CLASS =
                findClass("com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator");
        static final Method IS_CRAWL = findMethod(CLIENT_OPERATOR_CLASS, "isCrawl");
        static final Method CRAWL = findMethod(CLIENT_OPERATOR_CLASS, "crawl", boolean.class);
        static final Method IS_IN_GAME =
                findMethod(findClass("com.tacz.guns.util.InputExtraCheck"), "isInGame");
        static final Field CRAWL_KEY =
                findField(findClass("com.tacz.guns.client.input.CrawlKey"), "CRAWL_KEY");
        static final Field SYNC_ENABLE_CRAWL =
                findField(findClass("com.tacz.guns.config.sync.SyncConfig"), "ENABLE_CRAWL");
        static final Field KEY_HOLD_TO_CRAWL =
                findField(findClass("com.tacz.guns.config.client.KeyConfig"), "HOLD_TO_CRAWL");
        static final Constructor<?> CRAWL_PACKET_CTOR =
                findCtor(findClass("com.tacz.guns.network.message.ClientMessagePlayerCrawl"), boolean.class);

        @Nullable
        private static Class<?> findClass(String name) {
            try {
                return Class.forName(name, false, NonGunCrawlClientHelper.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError ignored) {
                return null;
            }
        }

        @Nullable
        private static Method findMethod(@Nullable Class<?> owner, String name, Class<?>... params) {
            if (owner == null) {
                return null;
            }
            try {
                return owner.getMethod(name, params);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }

        @Nullable
        private static Field findField(@Nullable Class<?> owner, String name) {
            if (owner == null) {
                return null;
            }
            try {
                Field f = owner.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }

        @Nullable
        private static Constructor<?> findCtor(@Nullable Class<?> owner, Class<?>... params) {
            if (owner == null) {
                return null;
            }
            try {
                Constructor<?> c = owner.getDeclaredConstructor(params);
                c.setAccessible(true);
                return c;
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }
    }
}
