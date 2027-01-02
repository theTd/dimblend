package dimblend.experience.exploration;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import dimblend.experience.DimBlend;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;

/**
 * Curios {@code charm} 槽的「找图腾 / 扣一枚」唯一入口，全反射实现
 * （{@code dimblend-experience} 没有 Curios 编译依赖，{@code compileOnly} 也被 Create 的
 * {@code exclude} 掉了）。
 *
 * <p>为什么走 {@code IDynamicStackHandler#extractItem} 而不是直接 {@code ItemStack#shrink}：</p>
 * <ul>
 *   <li>Curios 的 {@code DynamicStackHandler#extractItem} 会先过
 *       {@code CurioCanUnequipEvent}（别的模组可以拒绝卸下），返回值 EMPTY 表示这次没扣成；
 *       直接 shrink 会绕过这个否决；</li>
 *   <li>扣完以后 Curios 的服务端 tick 会把槽内容与 {@code getPreviousStackInSlot} 对比，
 *       有差异就广播 {@code SPacketSyncStack}，玩家存档则由 capability 的 {@code writeTag}
 *       落盘——所以通过 handler 的改动既会同步也会持久化。</li>
 * </ul>
 *
 * <p>口径与 {@code MultimeterCharm} 一致：只认 slot id {@code charm}，按
 * {@code ICurioStacksHandler#getStacks()} 逐槽比对物品，不扫其它 Curios 槽。Curios 缺席时
 * 在 {@link ModList} 检查处短路；任何一步绑定失败只 WARN 一次并永久降级为「没有护符图腾」，
 * 不会把异常抛进 {@code ServerPlayer#die}。</p>
 */
public final class CuriosCharmSlot {

    /** Curios 饰品槽 id：万用表与图腾都挂在这里。 */
    public static final String SLOT = "charm";
    private static final String MOD_CURIOS = "curios";

    private static volatile Boolean curiosPresent;
    private static volatile Access access;
    private static volatile boolean accessResolved;

    /** 第一个装着 {@link Items#TOTEM_OF_UNDYING} 的 charm 槽下标；没有则 -1。 */
    public static int findTotem(ServerPlayer player) {
        return findItem(player, Items.TOTEM_OF_UNDYING);
    }

    /** 第一个装着指定 {@code item} 的 Curios {@code charm} 槽下标；没有则 -1。 */
    public static int findItem(ServerPlayer player, Item item) {
        if (player == null || item == null || !curiosPresent()) {
            return -1;
        }
        Access resolved = access();
        return resolved == null ? -1 : resolved.findItem(player, item);
    }

    /**
     * 从 {@code slot} 扣掉恰好 1 个图腾。
     *
     * <p>返回 {@code false} 表示这次没扣（Curios 缺席 / 绑定失败 / 槽位越界 / 槽内容已变 /
     * 卸下事件被取消），调用方应退回主背包那一枚而不是当作已消耗。</p>
     */
    public static boolean extractOne(ServerPlayer player, int slot) {
        return extractOne(player, slot, Items.TOTEM_OF_UNDYING);
    }

    /** 从指定 {@code charm} 槽扣除恰好 1 个指定 {@code expectedItem}。 */
    public static boolean extractOne(ServerPlayer player, int slot, Item expectedItem) {
        if (player == null || expectedItem == null || !curiosPresent()) {
            return false;
        }
        Access resolved = access();
        return resolved != null && resolved.extractOne(player, slot, expectedItem);
    }

    /** 列出 Curios {@code charm} 槽所有非空槽位及其索引（按 UI 从上到下顺序）。 */
    public static List<SlotEntry> listCharmSlots(ServerPlayer player) {
        if (player == null || !curiosPresent()) {
            return List.of();
        }
        Access resolved = access();
        return resolved == null ? List.of() : resolved.listCharmSlots(player);
    }

    /** Curios {@code charm} 栏单格快照（{@code slot} 从 0 起由上到下）。 */
    public record SlotEntry(int slot, ItemStack stack) {
    }

    /** 从所有 Curios {@code charm} 槽中提取全部指定 {@code expectedItem}，返回实际扣出的总数。 */
    public static int extractAll(ServerPlayer player, Item expectedItem) {
        if (player == null || expectedItem == null || !curiosPresent()) {
            return 0;
        }
        Access resolved = access();
        return resolved == null ? 0 : resolved.extractAll(player, expectedItem);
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
            synchronized (CuriosCharmSlot.class) {
                if (!accessResolved) {
                    try {
                        access = Access.create();
                    } catch (Throwable t) {
                        access = null;
                        DimBlend.LOGGER.warn("[totem] Curios API 绑定失败，护符栏图腾保护永久降级为未装备", t);
                    }
                    accessResolved = true;
                }
            }
        }
        return access;
    }

    private CuriosCharmSlot() {
    }

    /** 一次性绑定的 Curios 调用链；之后的扫描/扣除只做句柄调用（零反射查找）。 */
    private static final class Access {

        private final MethodHandle getCuriosInventory; // (LivingEntity) -> Optional
        private final MethodHandle optionalGet;        // (Optional) -> Object
        private final MethodHandle getCurios;          // (ICuriosItemHandler) -> Map
        private final MethodHandle mapGet;             // (Map, Object) -> Object
        private final MethodHandle getStacks;          // (ICurioStacksHandler) -> IDynamicStackHandler
        private final MethodHandle getSlots;           // (IItemHandler) -> int
        private final MethodHandle getStackInSlot;     // (IItemHandler, int) -> ItemStack
        private final MethodHandle extractItem;        // (IItemHandler, int, int, boolean) -> ItemStack

        private Access(MethodHandle getCuriosInventory, MethodHandle optionalGet, MethodHandle getCurios,
                MethodHandle mapGet, MethodHandle getStacks, MethodHandle getSlots, MethodHandle getStackInSlot,
                MethodHandle extractItem) {
            this.getCuriosInventory = getCuriosInventory;
            this.optionalGet = optionalGet;
            this.getCurios = getCurios;
            this.mapGet = mapGet;
            this.getStacks = getStacks;
            this.getSlots = getSlots;
            this.getStackInSlot = getStackInSlot;
            this.extractItem = extractItem;
        }

        static Access create() throws ReflectiveOperationException {
            ClassLoader loader = CuriosCharmSlot.class.getClassLoader();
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
            MethodHandle extractItem = lookup.findVirtual(itemHandler, "extractItem",
                    MethodType.methodType(ItemStack.class, int.class, int.class, boolean.class));

            return new Access(getCuriosInventory, optionalGet, getCurios, mapGet, getStacks, getSlots,
                    getStackInSlot, extractItem);
        }

        int findItem(ServerPlayer player, Item item) {
            try {
                Object dynamicStacks = charmStacks(player);
                if (dynamicStacks == null) {
                    return -1;
                }
                int count = (int) getSlots.invokeWithArguments(dynamicStacks);
                for (int i = 0; i < count; i++) {
                    ItemStack stack = (ItemStack) getStackInSlot.invokeWithArguments(dynamicStacks, i);
                    if (stack != null && !stack.isEmpty() && stack.is(item)) {
                        return i;
                    }
                }
                return -1;
            } catch (Throwable t) {
                DimBlend.LOGGER.warn("[totem] Curios charm 槽扫描失败，本次按未装备处理", t);
                return -1;
            }
        }

        boolean extractOne(ServerPlayer player, int slot, Item expectedItem) {
            try {
                Object dynamicStacks = charmStacks(player);
                if (dynamicStacks == null) {
                    return false;
                }
                int count = (int) getSlots.invokeWithArguments(dynamicStacks);
                if (slot < 0 || slot >= count) {
                    return false;
                }
                ItemStack current = (ItemStack) getStackInSlot.invokeWithArguments(dynamicStacks, slot);
                if (current == null || current.isEmpty() || !current.is(expectedItem)) {
                    return false;
                }
                ItemStack extracted = (ItemStack) extractItem.invokeWithArguments(dynamicStacks, slot, 1, false);
                return extracted != null && !extracted.isEmpty();
            } catch (Throwable t) {
                DimBlend.LOGGER.warn("[totem] Curios charm 槽扣除失败，本次不消耗护符", t);
                return false;
            }
        }

        List<SlotEntry> listCharmSlots(ServerPlayer player) {
            try {
                Object dynamicStacks = charmStacks(player);
                if (dynamicStacks == null) {
                    return List.of();
                }
                int count = (int) getSlots.invokeWithArguments(dynamicStacks);
                List<SlotEntry> entries = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    ItemStack stack = (ItemStack) getStackInSlot.invokeWithArguments(dynamicStacks, i);
                    if (stack != null && !stack.isEmpty()) {
                        entries.add(new SlotEntry(i, stack));
                    }
                }
                return entries;
            } catch (Throwable t) {
                DimBlend.LOGGER.warn("[totem] Curios charm 槽枚举失败，本次按未装备处理", t);
                return List.of();
            }
        }

        int extractAll(ServerPlayer player, Item expectedItem) {
            try {
                Object dynamicStacks = charmStacks(player);
                if (dynamicStacks == null) {
                    return 0;
                }
                int count = (int) getSlots.invokeWithArguments(dynamicStacks);
                int total = 0;
                for (int i = 0; i < count; i++) {
                    ItemStack current = (ItemStack) getStackInSlot.invokeWithArguments(dynamicStacks, i);
                    if (current == null || current.isEmpty() || !current.is(expectedItem)) {
                        continue;
                    }
                    ItemStack extracted = (ItemStack) extractItem.invokeWithArguments(
                            dynamicStacks, i, current.getCount(), false);
                    if (extracted != null && !extracted.isEmpty()) {
                        total += extracted.getCount();
                    }
                }
                return total;
            } catch (Throwable t) {
                DimBlend.LOGGER.warn("[totem] Curios charm 槽批量提取失败", t);
                return 0;
            }
        }

        /** {@code IDynamicStackHandler}（也就是 charm 槽的 IItemHandler）；拿不到返回 null。 */
        private Object charmStacks(ServerPlayer player) throws Throwable {
            Optional<?> inventory = (Optional<?>) getCuriosInventory.invokeWithArguments(player);
            if (inventory == null || inventory.isEmpty()) {
                return null;
            }
            Object handler = optionalGet.invokeWithArguments(inventory);
            Object curios = getCurios.invokeWithArguments(handler);
            if (!(curios instanceof Map<?, ?> slots)) {
                return null;
            }
            Object stacks = mapGet.invokeWithArguments(slots, SLOT);
            if (stacks == null) {
                return null;
            }
            return getStacks.invokeWithArguments(stacks);
        }
    }
}
