package dimblend.experience.compat.multimeter;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.Optional;

import dimblend.experience.DimBlend;
import dimblend.experience.item.ExperienceItems;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * 「万用表是否真的装在对的位置」的唯一判定口（服务端 tick、护目镜、HUD、
 * ColdSweat 体温计等价判定共用）。
 *
 * <p>口径：<b>只认 Curios {@code charm} 槽</b>——不看饰品 cosmetic 槽、不看其它
 * Curios 槽位、不看背包/主手/副手/外挂容器。逻辑按 slot id 取
 * {@code ICurioStacksHandler#getStacks()} 后逐槽比对物品，而不是 Curios 的
 * {@code hasCurio}（后者扫全部已装备槽，会把塞进戒指槽的同款物品也当真）。</p>
 *
 * <p>Curios 在经验模块里是 {@code compileOnly} 且被 {@code exclude} 出编译类路径，
 * 所以这里<b>不持有任何 Curios 类型</b>：首次需要判定时按类名 + 缓存 {@link MethodHandle}
 * 绑定一次，之后每 tick/每帧只做句柄调用（零反射查找）。Curios 不在场时整条链路在
 * {@link ModList} 检查处短路。任何一步解析失败只 WARN 一次并永久降级为「未装备」，
 * 不会把异常抛进 ColdSweat 的 HUD/温度计链路。</p>
 */
public final class MultimeterCharm {

    /** Curios 饰品槽 id：ColdSweat 的体温计也挂在这个槽。 */
    public static final String SLOT = "charm";
    private static final String MOD_CURIOS = "curios";

    private static volatile Boolean curiosPresent;
    private static volatile Access access;
    private static volatile boolean accessResolved;

    /** 万用表是否装备在 {@code charm} 槽。 */
    public static boolean isEquipped(LivingEntity entity) {
        if (entity == null || !curiosPresent()) {
            return false;
        }
        Access resolved = access();
        if (resolved == null) {
            return false;
        }
        return resolved.charmContains(entity, ExperienceItems.MECHANICS_MULTIMETER.get());
    }

    private static boolean curiosPresent() {
        Boolean cached = curiosPresent;
        if (cached == null) {
            cached = ModList.get().isLoaded(MOD_CURIOS);
            curiosPresent = cached;
        }
        return cached;
    }

    private static Access access() {
        if (!accessResolved) {
            synchronized (MultimeterCharm.class) {
                if (!accessResolved) {
                    try {
                        access = Access.create();
                    } catch (Throwable t) {
                        access = null;
                        DimBlend.LOGGER.warn("[multimeter] Curios API 绑定失败，万用表装备判定永久降级为未装备", t);
                    }
                    accessResolved = true;
                }
            }
        }
        return access;
    }

    private MultimeterCharm() {
    }

    /**
     * 一次性绑定的 Curios 调用链。所有句柄都用 {@code invokeWithArguments} 调用：
     * 参数静态类型来自运行时的对象，避免为每个 {@code Class<?>} 造强制转换样板。
     */
    private static final class Access {

        private final MethodHandle getCuriosInventory; // (LivingEntity) -> Optional
        private final MethodHandle optionalGet;        // (Optional) -> Object
        private final MethodHandle getCurios;          // (ICuriosItemHandler) -> Map
        private final MethodHandle mapGet;             // (Map, Object) -> Object
        private final MethodHandle getStacks;          // (ICurioStacksHandler) -> IDynamicStackHandler
        private final MethodHandle getSlots;           // (IItemHandler) -> int
        private final MethodHandle getStackInSlot;     // (IItemHandler, int) -> ItemStack

        private Access(MethodHandle getCuriosInventory, MethodHandle optionalGet, MethodHandle getCurios,
                MethodHandle mapGet, MethodHandle getStacks, MethodHandle getSlots, MethodHandle getStackInSlot) {
            this.getCuriosInventory = getCuriosInventory;
            this.optionalGet = optionalGet;
            this.getCurios = getCurios;
            this.mapGet = mapGet;
            this.getStacks = getStacks;
            this.getSlots = getSlots;
            this.getStackInSlot = getStackInSlot;
        }

        static Access create() throws ReflectiveOperationException {
            ClassLoader loader = MultimeterCharm.class.getClassLoader();
            Class<?> curiosApi = Class.forName("top.theillusivec4.curios.api.CuriosApi", false, loader);
            Class<?> curiosItemHandler = Class.forName(
                    "top.theillusivec4.curios.api.type.capability.ICuriosItemHandler", false, loader);
            Class<?> curioStacksHandler = Class.forName(
                    "top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler", false, loader);
            Class<?> dynamicStackHandler = Class.forName(
                    "top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler", false, loader);
            Class<?> itemHandler = Class.forName("net.neoforged.neoforge.items.IItemHandler", false, loader);

            MethodHandles.Lookup lookup = MethodHandles.lookup();
            MethodHandle getCuriosInventory = lookup.findStatic(curiosApi, "getCuriosInventory",
                    MethodType.methodType(Optional.class, LivingEntity.class));
            MethodHandle optionalGet = lookup.findVirtual(Optional.class, "get",
                    MethodType.methodType(Object.class));
            MethodHandle getCurios = lookup.findVirtual(curiosItemHandler, "getCurios",
                    MethodType.methodType(Map.class));
            MethodHandle mapGet = lookup.findVirtual(Map.class, "get",
                    MethodType.methodType(Object.class, Object.class));
            MethodHandle getStacks = lookup.findVirtual(curioStacksHandler, "getStacks",
                    MethodType.methodType(dynamicStackHandler));
            MethodHandle getSlots = lookup.findVirtual(itemHandler, "getSlots",
                    MethodType.methodType(int.class));
            MethodHandle getStackInSlot = lookup.findVirtual(itemHandler, "getStackInSlot",
                    MethodType.methodType(ItemStack.class, int.class));

            return new Access(getCuriosInventory, optionalGet, getCurios, mapGet, getStacks, getSlots,
                    getStackInSlot);
        }

        boolean charmContains(LivingEntity entity, Item item) {
            try {
                Optional<?> inventory = (Optional<?>) getCuriosInventory.invokeWithArguments(entity);
                if (inventory == null || inventory.isEmpty()) {
                    return false;
                }
                Object handler = optionalGet.invokeWithArguments(inventory);
                Object curios = getCurios.invokeWithArguments(handler);
                if (!(curios instanceof Map<?, ?> slots)) {
                    return false;
                }
                Object stacks = slots.get(SLOT);
                if (stacks == null) {
                    return false;
                }
                Object dynamicStacks = getStacks.invokeWithArguments(stacks);
                int count = (int) getSlots.invokeWithArguments(dynamicStacks);
                for (int i = 0; i < count; i++) {
                    ItemStack stack = (ItemStack) getStackInSlot.invokeWithArguments(dynamicStacks, i);
                    if (stack != null && !stack.isEmpty() && stack.is(item)) {
                        return true;
                    }
                }
                return false;
            } catch (Throwable t) {
                DimBlend.LOGGER.warn("[multimeter] Curios charm 槽读取失败，本次按未装备处理", t);
                return false;
            }
        }
    }
}
