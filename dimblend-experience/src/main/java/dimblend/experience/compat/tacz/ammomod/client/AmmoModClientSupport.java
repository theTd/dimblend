package dimblend.experience.compat.tacz.ammomod.client;

import java.lang.reflect.Method;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import dimblend.experience.compat.gunsmith.GunsmithAccess;
import dimblend.experience.compat.tacz.ammomod.AmmoModAccess;
import dimblend.experience.compat.tacz.ammomod.AmmoModRules;
import dimblend.experience.compat.tacz.ammomod.AmmoModStorage;

/**
 * 「弹种」槽的客户端支撑：贴图常量、主手枪、registry 视图，以及 {@code RefitTransform} 的反射调用。
 *
 * <p>只有客户端类会加载这里，所以可以放心触碰 {@code Minecraft}。</p>
 */
public final class AmmoModClientSupport {

    /** TaCZ 重装界面的格子贴图（18×18）。 */
    public static final ResourceLocation SLOT_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("tacz", "textures/gui/refit_slot.png");
    /** 槽位图标集（32×32 一格，共 224 宽）。 */
    public static final ResourceLocation ICONS_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("tacz", "textures/gui/refit_slot_icons.png");
    /** 卸载按钮贴图（160×80，8×8 两态）。 */
    public static final ResourceLocation UNLOAD_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("tacz", "textures/gui/refit_unload.png");
    /** 翻页按钮贴图（180×160）。 */
    public static final ResourceLocation TURN_PAGE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("tacz", "textures/gui/refit_turn_page.png");

    /** {@code refit_slot_icons.png} 的总宽度。 */
    public static final int ICONS_TEXTURE_WIDTH = 224;
    /** 图标格边长。 */
    public static final int ICON_UV_SIZE = 32;
    /** {@code EXTENDED_MAG} 图标在图标集里的横偏移（弹种沿用弹匣图标）。 */
    public static final float EXTENDED_MAG_ICON_U = 160.0f;

    private static final String REFIT_TRANSFORM = "com.tacz.guns.client.animation.screen.RefitTransform";

    private static boolean resolved;
    private static Method getCurrentTransformType;
    private static Method changeRefitScreenView;
    private static Object noneType;

    private static void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;
        noneType = GunsmithAccess.attachmentType("NONE");
        if (noneType == null) {
            return;
        }
        try {
            Class<?> transform = Class.forName(REFIT_TRANSFORM);
            Class<?> typeClass = noneType.getClass();
            getCurrentTransformType = transform.getMethod("getCurrentTransformType");
            changeRefitScreenView = transform.getMethod("changeRefitScreenView", typeClass);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            getCurrentTransformType = null;
            changeRefitScreenView = null;
        }
    }

    /** 玩家主手的枪；没有返回 {@link ItemStack#EMPTY}。 */
    public static ItemStack mainHandGun() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return ItemStack.EMPTY;
        }
        return minecraft.player.getMainHandItem();
    }

    /** 当前世界的 registry 视图；未进服返回 {@code null}。 */
    public static HolderLookup.Provider provider() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level == null ? null : minecraft.level.registryAccess();
    }

    /** 这把枪是否支持「弹种」槽（tag 判定，不看已经被封死的 {@code allowAttachment}）。 */
    public static boolean supportsAmmoSlot(ItemStack gun) {
        return !gun.isEmpty() && GunsmithAccess.isGun(gun) && AmmoModAccess.gunSupportsAmmoSlot(gun);
    }

    /** 枪上的有效弹种；没有返回空堆。 */
    public static ItemStack effectiveAmmoMod(ItemStack gun) {
        HolderLookup.Provider provider = provider();
        return provider == null ? ItemStack.EMPTY : AmmoModStorage.effective(gun, provider);
    }

    /** 当前是否处于「无槽位视角」（{@code RefitTransform.getCurrentTransformType() == NONE}）。 */
    public static boolean isNoneView() {
        resolve();
        if (getCurrentTransformType == null || noneType == null) {
            return true;
        }
        try {
            return getCurrentTransformType.invoke(null) == noneType;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return true;
        }
    }

    /** 把枪械模型切回「无槽位视角」；返回是否切换成功。 */
    public static boolean selectNoneView() {
        resolve();
        if (changeRefitScreenView == null || noneType == null) {
            return false;
        }
        try {
            Object result = changeRefitScreenView.invoke(null, noneType);
            return result instanceof Boolean bool && bool;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    /** 槽位名（与原版槽位同一套本地化键）。 */
    public static net.minecraft.network.chat.Component slotName() {
        return net.minecraft.network.chat.Component.translatable(AmmoModRules.LANG_SLOT_NAME);
    }

    public static boolean isOrdinaryAttachmentSlotAt(GuiEventListener child, double x, double y) {
        return child instanceof AbstractWidget widget && widget.visible
                && child.getClass().getName().equals("com.tacz.guns.client.gui.components.refit.GunAttachmentSlot")
                && x >= widget.getX() && x < widget.getX() + widget.getWidth()
                && y >= widget.getY() && y < widget.getY() + widget.getHeight();
    }

    private AmmoModClientSupport() {
    }
}
