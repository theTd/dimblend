package dimblend.experience.compat.tacz;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/**
 * 水下持枪 = 空手的共享判据与"临时空手视图"。
 *
 * <p>本类是整个特性的唯一判定口径：眼睛所在位置泡在任意<b>非空气流体</b>（水、岩浆、蜜、巧克力、
 * 油、所有 modded 流体）里，用 NeoForge 的 {@code Entity#getEyeInFluidType()} 判定，双端同源。
 * 原版 {@code isEyeInFluid(TagKey)} 在 NeoForge 上只映射 WATER/LAVA，modded 流体恒为 false，
 * 不能再当判据（见 NeoForge 的 {@code Entity.java.patch}）。枪的识别不依赖 TaCZ 编译期类型，
 * 用 {@link ClassValue} 按物品类缓存 {@code com.tacz.guns.api.item.IGun} 的接口归属；
 * TaCZ 不在场时全部返回 false，不会触发类初始化失败。</p>
 *
 * <p>真正的切换不是改写库存槽位（那样会污染枪的 NBT/附件、复制或丢失物品），而是在
 * 原版"读手"入口外开一个<b>有栈、可重入、按玩家/按手</b>的作用域：作用域内
 * {@code getMainHandItem()}/{@code getOffhandItem()}/{@code getItemInHand(hand)} 把被隐藏那只手的
 * 原始栈投影成 {@link ItemStack#EMPTY}，离开作用域后原栈原样返回。作用域在
 * {@code @WrapMethod} 的 {@code try/finally} 里成对进出，异常时也一定恢复。
 * 原始槽位只在作用域<b>进入时</b>用 {@code getItemBySlot} 冻结判定，之后库存变化不会改变本次视图。</p>
 *
 * <p>枪自带的 {@code ATTRIBUTE_MODIFIERS}（主手枪独占的攻击/采集修饰）不会因为"读手返回空"而消失，
 * 因此 {@link #adjustAttribute} 在同作用域内按原版
 * {@code base + ADD_VALUE → ×(1+ADD_MULTIPLIED_BASE) → ×Π(1+ADD_MULTIPLIED_TOTAL)} 顺序重算，
 * 只剔除被隐藏那几只手贡献的修饰，保留护甲/药水/其他槽位的修饰。</p>
 */
public final class UnderwaterGunHands {

    /** 主手位。 */
    public static final int MAIN_HAND = 1;
    /** 副手位。 */
    public static final int OFF_HAND = 2;

    private static final String IGUN_CLASS = "com.tacz.guns.api.item.IGun";
    private static final String IGUN_OPERATOR_CLASS = "com.tacz.guns.api.entity.IGunOperator";

    /** 每线程一条作用域链；嵌套时内层挂在 parent 上，退出只摘自己那一层。 */
    private static final ThreadLocal<Scope> CURRENT_SCOPE = new ThreadLocal<>();

    /**
     * 按物品实现类缓存"是不是 IGun"。
     *
     * <p>ClassValue 只在每个类第一次查询时算一次，之后是数组查表；不在场时
     * {@link GunInterface#TYPE} 为 null，所有物品都判 false。</p>
     */
    private static final ClassValue<Boolean> GUN_ITEM = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> itemClass) {
            Class<?> gunInterface = GunInterface.TYPE;
            return gunInterface != null && gunInterface.isAssignableFrom(itemClass);
        }
    };

    private UnderwaterGunHands() {
    }

    // ------------------------------------------------------------------
    // 判定
    // ------------------------------------------------------------------

    /**
     * 唯一判据：眼睛所在位置泡在任意非空气流体里（水、岩浆、蜜、巧克力、油、所有 modded 流体）。
     *
     * <p>眼位级，不是身体级：{@code isInFluidType()} 在脚踝深的浅水坑就会为真，会改变现有浅水行为。
     * 客户端/服务端都在 {@code Entity#baseTick → updateFluidOnEyes} 本地计算，无需同步。</p>
     */
    public static boolean isUnderwater(LivingEntity entity) {
        return entity instanceof Player && !entity.getEyeInFluidType().isAir();
    }

    /** 该物品是否实现 TaCZ 的 IGun；TaCZ 不在场时恒 false。 */
    public static boolean isGunItem(ItemStack stack) {
        return !stack.isEmpty() && isGunItem(stack.getItem());
    }

    /** 该物品类是否实现 TaCZ 的 IGun。 */
    public static boolean isGunItem(Item item) {
        return item != null && GUN_ITEM.get(item.getClass());
    }

    /** 指定手当前真实拿的（未经投影的）物品是不是枪。 */
    public static boolean isHoldingGun(Player player, InteractionHand hand) {
        return isGunItem(player.getItemBySlot(equipmentSlot(hand)));
    }

    /** 主手真实拿枪且眼睛泡在任意非空气流体里（TaCZ 近战/装弹/开火/拉栓等"枪动作"的共享门槛）。 */
    public static boolean isUnderwaterWithGun(LivingEntity entity) {
        return entity instanceof Player player
                && isUnderwater(player)
                && isHoldingGun(player, InteractionHand.MAIN_HAND);
    }

    /**
     * 把"已经取到手的栈"投影为空手：仅当该栈是枪、且当前作用域确实隐藏了某只枪手。
     *
     * <p>给 {@code ServerPlayerGameMode#useItem/useItemOn} 的入参替换用：调用方已经把
     * {@code getItemInHand} 的结果取出来了，不能再靠重读投影。</p>
     */
    public static ItemStack projectCaptured(Player player, @Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return stack == null ? ItemStack.EMPTY : stack;
        }
        if (!isGunItem(stack)) {
            return stack;
        }
        return hiddenMaskFor(player) == 0 ? stack : ItemStack.EMPTY;
    }

    /** 显示侧：该手真实拿枪且眼睛泡在任意非空气流体里，应当按空手渲染（不看作用域）。 */
    public static boolean isHiddenGunHand(Player player, InteractionHand hand) {
        return isUnderwater(player) && isGunItem(player.getItemBySlot(equipmentSlot(hand)));
    }

    /** 当前线程的活动作用域是否隐藏了该玩家的主手（供读库存原始槽位的原版方法判断）。 */
    public static boolean hidesMainHandInScope(Player player) {
        return (hiddenMaskFor(player) & MAIN_HAND) != 0;
    }

    /** 任一只手真实拿枪且眼睛泡在任意非空气流体里（显示侧用：两只手各自按空手处理）。 */
    public static boolean hasAnyGunUnderwater(Player player) {
        return isUnderwater(player)
                && (isHoldingGun(player, InteractionHand.MAIN_HAND)
                || isHoldingGun(player, InteractionHand.OFF_HAND));
    }

    /** 进入作用域时冻结的手位掩码：只有眼睛泡在任意非空气流体里才隐藏枪手。 */
    public static int maskFor(Player player) {
        if (player == null || !isUnderwater(player)) {
            return 0;
        }
        int mask = 0;
        if (isHoldingGun(player, InteractionHand.MAIN_HAND)) {
            mask |= MAIN_HAND;
        }
        if (isHoldingGun(player, InteractionHand.OFF_HAND)) {
            mask |= OFF_HAND;
        }
        return mask;
    }

    // ------------------------------------------------------------------
    // 作用域与投影
    // ------------------------------------------------------------------

    /** 进入一次临时空手视图；返回值必须交给 {@link #exit}，且放在 finally 里。 */
    public static Scope enter(Player player) {
        return enterScope(player, maskFor(player));
    }

    /** 退出一次临时空手视图（只摘自己那一层；异常路径也必须调用）。 */
    public static void exit(Scope scope) {
        exitScope(scope);
    }

    /** 把某只手的原版读取结果投影成空手；不在任何作用域时原样返回。 */
    public static ItemStack project(Player player, InteractionHand hand, ItemStack stack) {
        return project(player, handBit(hand), stack);
    }

    public static ItemStack projectMain(Player player, ItemStack stack) {
        return project(player, MAIN_HAND, stack);
    }

    public static ItemStack projectOff(Player player, ItemStack stack) {
        return project(player, OFF_HAND, stack);
    }

    // 包内可见的纯作用域核心，供单测在没有 MC 世界的情况下验证嵌套/异常/手位隔离。

    static Scope enterScope(Object owner, int mask) {
        Scope scope = new Scope(owner, mask, CURRENT_SCOPE.get());
        CURRENT_SCOPE.set(scope);
        return scope;
    }

    /** 当前线程栈顶作用域；仅包内单测用。 */
    static Scope currentScope() {
        return CURRENT_SCOPE.get();
    }

    static void exitScope(Scope scope) {
        Scope current = CURRENT_SCOPE.get();
        if (current == scope) {
            if (scope.parent == null) {
                CURRENT_SCOPE.remove();
            } else {
                CURRENT_SCOPE.set(scope.parent);
            }
            return;
        }
        // 防御性：正常成对调用不会走到这里，避免异常清理顺序错乱时把整条链丢掉。
        for (Scope cursor = current; cursor != null; cursor = cursor.parent) {
            if (cursor.parent == scope) {
                cursor.parent = scope.parent;
                return;
            }
        }
    }

    static ItemStack project(Object owner, int handBit, ItemStack stack) {
        return (ItemStack) projectRaw(owner, handBit, stack, ItemStack.EMPTY);
    }

    /** 与 {@link ItemStack} 解耦的作用域核心：单测可用任意哨兵对象，不必初始化物品注册表。 */
    static Object projectRaw(Object owner, int handBit, Object stack, Object empty) {
        Scope scope = CURRENT_SCOPE.get();
        while (scope != null) {
            if (scope.owner == owner && (scope.mask & handBit) != 0) {
                return empty;
            }
            scope = scope.parent;
        }
        return stack;
    }

    // ------------------------------------------------------------------
    // 属性修饰排除
    // ------------------------------------------------------------------

    /**
     * 在活动作用域内剔除"被隐藏的手"对指定属性贡献的修饰，返回按原版顺序重算后的值。
     *
     * <p>不修改 {@link AttributeInstance} 的修饰集合（那会触发属性脏标记并可能造成同步抖动），
     * 只做一次纯计算；不在作用域或枪没有该属性的修饰时返回 {@code vanillaValue}。</p>
     */
    public static double adjustAttribute(Player player, Holder<Attribute> attribute, double vanillaValue) {
        int hiddenMask = hiddenMaskFor(player);
        if (hiddenMask == 0) {
            return vanillaValue;
        }
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null) {
            return vanillaValue;
        }
        List<AttributeModifier> excluded = collectExcludedModifiers(player, hiddenMask, attribute);
        if (excluded.isEmpty()) {
            return vanillaValue;
        }

        double base = instance.getBaseValue();
        double addValue = 0.0;
        double multiplyBase = 0.0;
        double multiplyTotal = 1.0;
        for (AttributeModifier modifier : instance.getModifiers()) {
            if (matchesAny(excluded, modifier)) {
                continue;
            }
            switch (modifier.operation()) {
                case ADD_VALUE -> addValue += modifier.amount();
                case ADD_MULTIPLIED_BASE -> multiplyBase += modifier.amount();
                case ADD_MULTIPLIED_TOTAL -> multiplyTotal *= 1.0 + modifier.amount();
            }
        }
        double value = (base + addValue) * (1.0 + multiplyBase) * multiplyTotal;
        return instance.getAttribute().value().sanitizeValue(value);
    }

    private static int hiddenMaskFor(Player player) {
        int mask = 0;
        Scope scope = CURRENT_SCOPE.get();
        while (scope != null) {
            if (scope.owner == player) {
                mask |= scope.mask;
            }
            scope = scope.parent;
        }
        return mask;
    }

    private static List<AttributeModifier> collectExcludedModifiers(
            Player player, int hiddenMask, Holder<Attribute> attribute) {
        List<AttributeModifier> excluded = new ArrayList<>(4);
        if ((hiddenMask & MAIN_HAND) != 0) {
            collectFromHand(player, EquipmentSlot.MAINHAND, attribute, excluded);
        }
        if ((hiddenMask & OFF_HAND) != 0) {
            collectFromHand(player, EquipmentSlot.OFFHAND, attribute, excluded);
        }
        return excluded;
    }

    private static void collectFromHand(
            Player player, EquipmentSlot slot, Holder<Attribute> attribute, List<AttributeModifier> out) {
        ItemStack stack = player.getItemBySlot(slot);
        if (!isGunItem(stack)) {
            return;
        }
        ItemAttributeModifiers modifiers = stack.getOrDefault(
                DataComponents.ATTRIBUTE_MODIFIERS,
                stack.getItem().getDefaultAttributeModifiers());
        modifiers.forEach(slot, (modifierAttribute, modifier) -> {
            if (modifierAttribute.value() == attribute.value()) {
                out.add(modifier);
            }
        });
    }

    private static boolean matchesAny(List<AttributeModifier> excluded, AttributeModifier candidate) {
        for (AttributeModifier modifier : excluded) {
            if (modifier.id().equals(candidate.id())
                    && modifier.operation() == candidate.operation()
                    && Double.compare(modifier.amount(), candidate.amount()) == 0) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 反射枪械动作（common 类不 import 任何 com.tacz.*）
    // ------------------------------------------------------------------

    /** 取 TaCZ 的 {@code IGunOperator}；TaCZ 不在场时返回 null。 */
    @Nullable
    public static Object operator(LivingEntity entity) {
        Method fromLivingEntity = OperatorApi.FROM_LIVING_ENTITY;
        if (fromLivingEntity == null) {
            return null;
        }
        try {
            return fromLivingEntity.invoke(null, entity);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    /** 取 {@code ShooterDataHolder}；TaCZ 不在场时返回 null。 */
    @Nullable
    public static Object dataHolder(LivingEntity entity) {
        Object operator = operator(entity);
        Method getDataHolder = OperatorApi.GET_DATA_HOLDER;
        if (operator == null || getDataHolder == null) {
            return null;
        }
        try {
            return getDataHolder.invoke(operator);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    /** 取消真实槽位上的装弹状态（客户端只清本地状态，服务端会在自己的 tick 里同步取消）。 */
    public static void cancelReload(LivingEntity entity) {
        Object operator = operator(entity);
        Method cancelReload = OperatorApi.CANCEL_RELOAD;
        if (operator == null || cancelReload == null) {
            return;
        }
        try {
            cancelReload.invoke(operator);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 枪械状态已不归我们管，失败时保持原状即可，绝不外抛进 tick/render。
        }
    }

    /** 丢弃岸上已排队、入水后才到期的一次近战准备计时。 */
    public static void discardPendingMelee(LivingEntity entity) {
        Object data = dataHolder(entity);
        if (data == null) {
            return;
        }
        try {
            ShooterDataApi.MELEE_PREP_TICK_COUNT.setInt(data, -1);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    /** 丢弃岸上已开始、入水后才到期的拉栓。 */
    public static void discardBolt(LivingEntity entity) {
        Object data = dataHolder(entity);
        if (data == null) {
            return;
        }
        try {
            ShooterDataApi.IS_BOLTING.setBoolean(data, false);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    /**
     * 丢弃岸上已开始、入水后才到期的装弹。
     *
     * <p>{@code cancelReload()} 内部只调枪的 Lua {@code interrupt_reload}，而弹匣型枪
     * （如 {@code tacz:vector45} 的 {@code xmag_reload_logic}）根本没有该函数，因此它对这些枪是
     * 空操作：{@code reloadStateType} 与 {@code reloadTimestamp} 原样留在"换弹中"，只靠
     * {@code cancelReload()} 并不能让状态机退出。这里按 {@link #discardPendingMelee} /
     * {@link #discardBolt} 同一口径，直接把这套状态归零（{@code reloadTimestamp = -1} 让
     * {@code tickReloadState()} 走早退分支，也不会补发弹匣）。</p>
     */
    public static void discardPendingReload(LivingEntity entity) {
        Object data = dataHolder(entity);
        if (data == null) {
            return;
        }
        try {
            ShooterDataApi.RELOAD_STATE_TYPE.set(data, ShooterDataApi.NOT_RELOADING);
            ShooterDataApi.RELOAD_TIMESTAMP.setLong(data, -1L);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    /** 主动装弹状态检测（GameTest/诊断用）。 */
    public static boolean isReloading(LivingEntity entity) {
        Object data = dataHolder(entity);
        if (data == null) {
            return false;
        }
        try {
            Object reloadState = ShooterDataApi.RELOAD_STATE_TYPE.get(data);
            if (reloadState == null) {
                return false;
            }
            Method isReloading = reloadState.getClass().getMethod("isReloading");
            return (Boolean) isReloading.invoke(reloadState);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /** {@code ShootResult.NOT_GUN} 的反射替身；只在 TaCZ 的 shoot mixin 里调用。 */
    public static Object notGunShootResult() {
        Object value = ShootResultApi.NOT_GUN;
        if (value == null) {
            throw new IllegalStateException("TaCZ ShootResult.NOT_GUN is unavailable");
        }
        return value;
    }

    /** 读取 {@code ClientMessagePlayerCrawl#isCrawl}；反射失败按 false 处理（不阻断取消爬行）。 */
    public static boolean crawlRequest(Object message) {
        if (message == null || CrawlMessageApi.IS_CRAWL == null) {
            return false;
        }
        try {
            return CrawlMessageApi.IS_CRAWL.getBoolean(message);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private static EquipmentSlot equipmentSlot(InteractionHand hand) {
        return hand == InteractionHand.OFF_HAND ? EquipmentSlot.OFFHAND : EquipmentSlot.MAINHAND;
    }

    private static int handBit(InteractionHand hand) {
        return hand == InteractionHand.OFF_HAND ? OFF_HAND : MAIN_HAND;
    }

    /** 一次临时空手视图；owner 用身份比较，mask 为该次进入时冻结的手位。 */
    public static final class Scope {
        final Object owner;
        final int mask;
        Scope parent;

        Scope(Object owner, int mask, Scope parent) {
            this.owner = owner;
            this.mask = mask;
            this.parent = parent;
        }
    }

    /** 懒解析 IGun 接口；TaCZ 不在场或类加载器不可见时返回 null，绝不外抛。 */
    private static final class GunInterface {
        static final Class<?> TYPE = resolve();

        private static Class<?> resolve() {
            try {
                return Class.forName(IGUN_CLASS, false, UnderwaterGunHands.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError ignored) {
                return null;
            }
        }
    }

    private static final class OperatorApi {
        private static final Class<?> TYPE = findClass(IGUN_OPERATOR_CLASS);
        static final Method FROM_LIVING_ENTITY = method(TYPE, "fromLivingEntity", LivingEntity.class);
        static final Method GET_DATA_HOLDER = method(TYPE, "getDataHolder");
        static final Method CANCEL_RELOAD = method(TYPE, "cancelReload");
    }

    private static final class ShooterDataApi {
        private static final Class<?> TYPE = findClass("com.tacz.guns.entity.shooter.ShooterDataHolder");
        static final Field MELEE_PREP_TICK_COUNT = field(TYPE, "meleePrepTickCount");
        static final Field IS_BOLTING = field(TYPE, "isBolting");
        static final Field RELOAD_STATE_TYPE = field(TYPE, "reloadStateType");
        static final Field RELOAD_TIMESTAMP = field(TYPE, "reloadTimestamp");
        static final Object NOT_RELOADING =
                staticValue(findClass("com.tacz.guns.api.entity.ReloadState$StateType"), "NOT_RELOADING");
    }

    private static final class ShootResultApi {
        static final Object NOT_GUN = resolve();

        private static Object resolve() {
            try {
                Class<?> type = Class.forName("com.tacz.guns.api.entity.ShootResult", false,
                        UnderwaterGunHands.class.getClassLoader());
                return type.getField("NOT_GUN").get(null);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }
    }

    private static final class CrawlMessageApi {
        private static final Class<?> TYPE = findClass("com.tacz.guns.network.message.ClientMessagePlayerCrawl");
        static final Field IS_CRAWL = field(TYPE, "isCrawl");
    }

    @Nullable
    private static Class<?> findClass(String className) {
        try {
            return Class.forName(className, false, UnderwaterGunHands.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }

    @Nullable
    private static Method method(@Nullable Class<?> owner, String name, Class<?>... parameters) {
        if (owner == null) {
            return null;
        }
        try {
            Method method = owner.getMethod(name, parameters);
            return method;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    @Nullable
    private static Field field(@Nullable Class<?> owner, String name) {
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

    @Nullable
    private static Object staticValue(@Nullable Class<?> owner, String name) {
        if (owner == null) {
            return null;
        }
        try {
            return owner.getField(name).get(null);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }
}
