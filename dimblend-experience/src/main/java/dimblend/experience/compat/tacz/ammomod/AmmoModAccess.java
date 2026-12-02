package dimblend.experience.compat.tacz.ammomod;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import dimblend.experience.compat.gunsmith.GunsmithAccess;

/**
 * 弹种槽用到的 TaCZ <b>反射桥</b>：附件数据（{@code AttachmentData}）、权重/布尔修饰符求值、
 * 适用枪械 tag 匹配，以及原版重装界面刷新包。
 *
 * <p>TaCZ 不在本模块编译 classpath 上，所以这里一律按类名懒解析、缓存，任何一步失败都静默降级。</p>
 */
public final class AmmoModAccess {

    private static final String TIMELESS_API = "com.tacz.guns.api.TimelessAPI";
    private static final String COMMON_ATTACHMENT_INDEX = "com.tacz.guns.resource.index.CommonAttachmentIndex";
    private static final String ATTACHMENT_DATA = "com.tacz.guns.resource.pojo.data.attachment.AttachmentData";
    private static final String MODIFIER = "com.tacz.guns.resource.pojo.data.attachment.Modifier";
    private static final String JSON_PROPERTY = "com.tacz.guns.api.modifier.JsonProperty";
    private static final String PROPERTY_MANAGER = "com.tacz.guns.resource.modifier.AttachmentPropertyManager";
    private static final String TAG_MATCHER = "com.tacz.guns.util.AllowAttachmentTagMatcher";
    private static final String REFRESH_PACKET = "com.tacz.guns.network.message.ServerMessageRefreshRefitScreen";
    private static final String GUN_DATA = "com.tacz.guns.resource.pojo.data.gun.GunData";

    /** {@code WeightModifier.ID}。 */
    public static final String WEIGHT_PROPERTY = "weight";

    private static boolean resolved;

    private static Class<?> attachmentDataClass;
    private static Class<?> modifierClass;
    private static Class<?> jsonPropertyClass;
    private static Class<?> gunDataClass;

    private static Method getCommonAttachmentIndex;
    private static Method commonIndexGetData;
    private static Method getModifier;
    private static Method getWeight;
    private static Method setAddend;
    private static Method booleanResolverApply;
    private static Method propertyGetValue;
    private static Method gunDataGetExclusiveAttachments;
    private static Method tagMatch;
    private static Method allowMatch;
    private static Method postChangeEvent;

    private static Field refreshInstance;

    private static void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;

        attachmentDataClass = type(ATTACHMENT_DATA);
        modifierClass = type(MODIFIER);
        setAddend = method(modifierClass, "setAddend", double.class);
        booleanResolverApply = method(type("com.tacz.guns.util.AttachmentDataUtils$BooleanResolver"),
                "apply", Object.class);
        jsonPropertyClass = type(JSON_PROPERTY);
        gunDataClass = type(GUN_DATA);

        Class<?> timeless = type(TIMELESS_API);
        if (timeless != null) {
            getCommonAttachmentIndex = method(timeless, "getCommonAttachmentIndex", ResourceLocation.class);
        }
        Class<?> commonIndex = type(COMMON_ATTACHMENT_INDEX);
        if (commonIndex != null) {
            commonIndexGetData = method(commonIndex, "getData");
        }
        if (attachmentDataClass != null) {
            getModifier = method(attachmentDataClass, "getModifier");
            getWeight = method(attachmentDataClass, "getWeight");
        }
        if (jsonPropertyClass != null) {
            propertyGetValue = method(jsonPropertyClass, "getValue");
        }
        if (gunDataClass != null) {
            gunDataGetExclusiveAttachments = method(gunDataClass, "getExclusiveAttachments");
        }
        Class<?> propertyManager = type(PROPERTY_MANAGER);
        if (propertyManager != null) {
            postChangeEvent = method(propertyManager, "postChangeEvent",
                    net.minecraft.world.entity.LivingEntity.class, ItemStack.class);
        }
        Class<?> matcher = type(TAG_MATCHER);
        if (matcher != null) {
            tagMatch = method(matcher, "matchTag", ResourceLocation.class, ResourceLocation.class);
            allowMatch = method(matcher, "match", ResourceLocation.class, ResourceLocation.class);
        }
        Class<?> refresh = type(REFRESH_PACKET);
        if (refresh != null) {
            try {
                refreshInstance = refresh.getField("INSTANCE");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                refreshInstance = null;
            }
        }
    }

    // ------------------------------------------------------------- 附件数据

    /** 取附件数据（先查枪的 exclusive 附件表，再查全局 index）。 */
    public static Object attachmentData(ResourceLocation attachmentId, Object gunData) {
        resolve();
        if (attachmentId == null) {
            return null;
        }
        Object exclusive = exclusiveAttachments(gunData);
        if (exclusive instanceof Map<?, ?> map) {
            Object data = map.get(attachmentId);
            if (data != null && (attachmentDataClass == null || attachmentDataClass.isInstance(data))) {
                return data;
            }
        }
        if (getCommonAttachmentIndex == null || commonIndexGetData == null) {
            return null;
        }
        try {
            Object optional = getCommonAttachmentIndex.invoke(null, attachmentId);
            if (optional instanceof Optional<?> value && value.isPresent()) {
                return commonIndexGetData.invoke(value.get());
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
        return null;
    }

    private static Object exclusiveAttachments(Object gunData) {
        if (gunData == null || gunDataGetExclusiveAttachments == null) {
            return null;
        }
        try {
            return gunDataGetExclusiveAttachments.invoke(gunData);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    /** {@code AttachmentData#getModifier()}；失败返回 {@code null}。 */
    public static Map<?, ?> modifiersOf(Object attachmentData) {
        resolve();
        if (attachmentData == null || getModifier == null) {
            return null;
        }
        try {
            Object value = getModifier.invoke(attachmentData);
            return value instanceof Map<?, ?> map ? map : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    /** 该附件某个属性上的 {@code Modifier} 对象；不是 {@code Modifier} 时返回 {@code null}。 */
    public static Object modifierFor(Object attachmentData, String propertyId) {
        Map<?, ?> modifiers = modifiersOf(attachmentData);
        return modifierFrom(modifiers, propertyId);
    }

    private static Object modifierFrom(Map<?, ?> modifiers, String propertyId) {
        if (modifiers == null || propertyId == null || jsonPropertyClass == null || modifierClass == null) {
            return null;
        }
        Object property = modifiers.get(propertyId);
        if (property == null || !jsonPropertyClass.isInstance(property) || propertyGetValue == null) {
            return null;
        }
        try {
            Object value = propertyGetValue.invoke(property);
            return modifierClass.isInstance(value) ? value : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    /** Use the same modifier and raw-weight fallback as TaCZ's native aggregation. */
    public static Object weightModifier(Object attachmentData) {
        Object modifier = modifierFor(attachmentData, WEIGHT_PROPERTY);
        if (modifier != null) {
            return modifier;
        }
        if (attachmentData == null || getWeight == null || setAddend == null) {
            return null;
        }
        try {
            double weight = ((Number) getWeight.invoke(attachmentData)).doubleValue();
            Object fallback = modifierClass.getConstructor().newInstance();
            setAddend.invoke(fallback, weight);
            return fallback;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static Method method(Class<?> owner, String name, Class<?>... parameterTypes) {
        if (owner == null) {
            return null;
        }
        try {
            return owner.getMethod(name, parameterTypes);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static Class<?> type(String className) {
        try {
            return Class.forName(className);
        } catch (ClassNotFoundException | LinkageError | RuntimeException ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------- tag 匹配

    /** 枪的 {@code allow_attachments} tag 是否放行该配件。 */
    public static boolean gunAllows(ResourceLocation gunId, ResourceLocation attachmentId) {
        resolve();
        if (allowMatch == null || gunId == null || attachmentId == null) {
            return false;
        }
        try {
            Object value = allowMatch.invoke(null, gunId, attachmentId);
            return value instanceof Boolean bool && bool;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    /** 配件是否命中某个 intrinsic tag。 */
    public static boolean matchesTag(ResourceLocation tag, ResourceLocation attachmentId) {
        resolve();
        if (tagMatch == null || tag == null || attachmentId == null) {
            return false;
        }
        try {
            Object value = tagMatch.invoke(null, tag, attachmentId);
            return value instanceof Boolean bool && bool;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    /**
     * 该枪是否支持「弹种」槽：5 个 ID 里任意一个能被枪的 tag 接受。
     *
     * <p>用 tag 判定而不是 {@code IGun#allowAttachment}，因为后者已被我们故意封死。</p>
     */
    public static boolean gunSupportsAmmoSlot(ItemStack gun) {
        ResourceLocation gunId = GunsmithAccess.gunId(gun);
        if (gunId == null) {
            return false;
        }
        return AmmoModRules.anyAmmoModAccepted(id -> gunAllows(gunId, ResourceLocation.parse(id)));
    }

    /** 该枪是否接受这一个具体弹种。 */
    public static boolean gunAllowsAmmoMod(ItemStack gun, String ammoModId) {
        ResourceLocation gunId = GunsmithAccess.gunId(gun);
        ResourceLocation id = ammoModId == null ? null : ResourceLocation.tryParse(ammoModId);
        return gunId != null && id != null && gunAllows(gunId, id);
    }

    // ------------------------------------------------------------- 客户端刷新

    /** 让 TaCZ 客户端把重装界面重新 {@code init()} 一次（与 TaCZ 自己的配件装/卸同一条包）。 */
    public static void sendRefitRefresh(ServerPlayer player) {
        resolve();
        if (player == null || refreshInstance == null) {
            return;
        }
        try {
            Object instance = refreshInstance.get(null);
            if (instance instanceof net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // 刷新包失败不影响服务端已落库的安装结果，客户端下次打开界面即同步。
        }
    }

    /** 供 {@code ChangeGunPropertyEvent} 用：TaCZ 的属性重算入口。 */
    public static void postChange(net.minecraft.world.entity.LivingEntity shooter, ItemStack gun) {
        resolve();
        if (postChangeEvent == null || shooter == null) {
            return;
        }
        try {
            postChangeEvent.invoke(null, shooter, gun);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // 忽略
        }
    }

    /** 该附件属性上的布尔修饰符求值（对齐 TaCZ {@code AttachmentDataUtils#resolve}）。 */
    public static boolean booleanModifier(Object attachmentData, String propertyId,
            Class<?> valueClass, Object resolver) {
        Map<?, ?> modifiers = modifiersOf(attachmentData);
        if (modifiers == null || jsonPropertyClass == null || propertyGetValue == null) {
            return false;
        }
        Object property = modifiers.get(propertyId);
        if (property == null || !jsonPropertyClass.isInstance(property)) {
            return false;
        }
        Object value;
        try {
            value = propertyGetValue.invoke(property);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
        if (value == null || valueClass == null || !valueClass.equals(value.getClass())) {
            return false;
        }
        if (resolver == null || booleanResolverApply == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(booleanResolverApply.invoke(resolver, value));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private AmmoModAccess() {
    }
}
