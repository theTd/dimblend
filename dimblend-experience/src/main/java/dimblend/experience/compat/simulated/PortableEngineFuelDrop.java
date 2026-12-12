package dimblend.experience.compat.simulated;

import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * Sable 投影掉落路径上的「取出 BE 内容物」助手：把方块实体的物品容器内容物拷成一份
 * 掉落表，并清空容器，避免 {@code onRemove} 把内容物撒在玩家够不到的 plot 存储格。
 *
 * <p><b>为什么需要反射</b>：{@code simulated} 不是本模块的编译依赖（见 build.gradle：
 * 只有整合包夹具 {@code -PwithChassis -PchassisModsDir} 才带 create-aeronautics-bundled
 * 的 JarJar），所以这里不能 import {@code PortableEngineBlockEntity}。Simulated 1.3.0
 * 字节码核实（{@code META-INF/jarjar/dev.simulated_team.simulated.simulated-neoforge-1.21.1-1.3.0.jar}）：</p>
 * <ul>
 * <li>{@code PortableEngineBlockEntity implements Clearable} 但<b>不是</b> {@code Container}，
 * 内容物在 {@code public PortableEngineInventory inventory} 字段里；</li>
 * <li>{@code PortableEngineInventory extends SingleSlotContainer extends AbstractContainer}，
 * 而 {@code AbstractContainer extends net.minecraft.world.Container}——单槽 {@code slot 0}，
 * 所以按原版 {@link Container} 读写即可，无需触达 Simulated 的类；</li>
 * <li>{@code PortableEngineBlock#onRemove} 用 {@code Containers.dropItemStack(level, pos, ...)}
 * 丢 {@code inventory.getItem(0)}——即燃料掉落永远落在方块自身坐标上（plot 存储格）。</li>
 * </ul>
 *
 * <p>本类只用原版类型，不引任何第三方编译依赖。</p>
 */
public final class PortableEngineFuelDrop {

    /** {@code PortableEngineBlockEntity} 的物品容器字段名（Simulated 1.3.0 字节码核实）。 */
    private static final String INVENTORY_FIELD = "inventory";

    private PortableEngineFuelDrop() {
    }

    /**
     * 找 {@code holder} 的物品容器：自身实现 {@link Container} 就直接用（通用回退，
     * 覆盖「BE 自己就是容器」的方块）；否则读公开的 {@code inventory} 字段
     * （Simulated 便携引擎的契约）；再退到「唯一的公开 Container 字段」。
     *
     * @param holder 方块实体或任何持有物品容器的对象；{@code null} 安全
     * @return 物品容器；找不到返回 {@code null}
     */
    public static Container itemContainerOf(Object holder) {
        if (holder == null) {
            return null;
        }
        if (holder instanceof Container self) {
            return self;
        }
        Class<?> type = holder.getClass();
        try {
            Container named = readContainer(type.getField(INVENTORY_FIELD), holder);
            if (named != null) {
                return named;
            }
        } catch (NoSuchFieldException ignored) {
            // 不是 Simulated 的便携引擎：落到下面的通用字段扫描
        }
        Container unique = null;
        for (Field field : type.getFields()) {
            Container candidate = readContainer(field, holder);
            if (candidate == null) {
                continue;
            }
            if (unique != null && unique != candidate) {
                return null; // 多个候选不猜：宁可少丢，也不要丢错容器
            }
            unique = candidate;
        }
        return unique;
    }

    /**
     * 复制容器内所有非空栈（按槽位序）并清空容器。空容器返回空表；{@code null} 安全。
     *
     * <p>「取走」语义是必须的：调用方随后要移除方块，而内容物已经进了掉落表——
     * 不清空就会让 {@code onRemove} 再丢一次（在 plot 坐标上），既重复又捡不到。</p>
     */
    public static List<ItemStack> takeStacks(Container container) {
        if (container == null) {
            return List.of();
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty()) {
                stacks.add(stack.copy());
            }
        }
        container.clearContent();
        return stacks;
    }

    /**
     * 合并掉落表（纯函数，单测口径）：方块自身掉落在前、容器内容物在后，空栈两边都跳过。
     * 入参不被改写。
     */
    public static List<ItemStack> withInventoryDrops(List<ItemStack> blockDrops, List<ItemStack> inventoryStacks) {
        List<ItemStack> drops = new ArrayList<>(blockDrops.size() + inventoryStacks.size());
        for (ItemStack stack : blockDrops) {
            if (!stack.isEmpty()) {
                drops.add(stack);
            }
        }
        for (ItemStack stack : inventoryStacks) {
            if (!stack.isEmpty()) {
                drops.add(stack);
            }
        }
        return drops;
    }

    /** 读一个字段里的容器；非 Container 类型、静态字段、读不到都返回 {@code null}。 */
    private static Container readContainer(Field field, Object holder) {
        if (!Container.class.isAssignableFrom(field.getType()) || Modifier.isStatic(field.getModifiers())) {
            return null;
        }
        try {
            return field.get(holder) instanceof Container container ? container : null;
        } catch (ReflectiveOperationException | RuntimeException unreadable) {
            return null;
        }
    }
}
