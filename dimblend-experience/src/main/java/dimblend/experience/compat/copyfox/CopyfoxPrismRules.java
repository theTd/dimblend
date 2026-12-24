package dimblend.experience.compat.copyfox;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * CopyFox 切边棱柱（{@code CopyFoxEdgeCutPrismBlock}）与居中切边棱柱
 * （{@code CopyFoxEdgeCutCenteredPrismBlock}）的扳手拆除 / 退化形状修复规则（零编译依赖）。
 *
 * <p><b>需求 5 根因</b>：两个方块原有的 {@code private static boolean areProfileCleared(BlockState)}
 * 判据是 {@code U_POINT <= 0 && V_POINT <= 0}，只有当两个方向同时归零才算“轮廓已清空”。
 * 扳手潜行右键把 {@code U_POINT} / {@code V_POINT} 任意一个降到 0（另一个仍 &gt; 0）时，
 * 原方法返回 false，方块被写成退化态：{@code POSITIVE_SIDE} 一侧的 {@code getShape}
 * 返回空 {@link VoxelShape}（准星选不中、拆不掉），外侧则留下整面薄片、再点边角返回 PASS。
 * 本类把判据改成“任意一边归零即算清空”（{@link #isProfileCleared(int, int)}），
 * 由 {@code CopyfoxEdgeCutPrismMixin} / {@code CopyfoxEdgeCutCenteredPrismMixin} 注入
 * {@code areProfileCleared} 的 HEAD，于是潜行右键一次扳手即可彻底拆除。</p>
 *
 * <p><b>旧存档兜底</b>：已经卡在退化态（形状为空）的方块，由两个 mixin 在 {@code getShape}
 * 的 RETURN 处用 {@link #fallbackThinSheetShape(BlockState, boolean)} 伪造对应方向的薄片
 * 选中框，玩家能立刻用准星选中它，再用扳手拆除。</p>
 *
 * <p><b>零编译依赖</b>：目标类与 {@code Property} 常量（{@code U_POINT} / {@code V_POINT} /
 * {@code THICKNESS} / {@code FACE}）不在编译类路径上，属性一律按
 * {@link Property#getName()}（{@code "u_point"} / {@code "v_point"} / {@code "thickness"} /
 * {@code "face"}，精确匹配优先、忽略大小写兜底）从 {@link BlockState#getProperties()} 读取；
 * 名称对不上时再按静态字段名反射目标方块类的 {@code public static final Property} 字段
 * （按方块类缓存，且只对属性集合里真实存在的 {@link Property} 取值）。</p>
 */
public final class CopyfoxPrismRules {

    /** 两个棱柱方块的 BlockState 属性名（小写下划线）。 */
    public static final String U_POINT_PROPERTY = "u_point";
    public static final String V_POINT_PROPERTY = "v_point";
    public static final String THICKNESS_PROPERTY = "thickness";
    public static final String FACE_PROPERTY = "face";

    /** 属性名字符串对不上时的静态字段兜底名（目标类里的 {@code public static final Property} 字段）。 */
    public static final String U_POINT_FIELD = "U_POINT";
    public static final String V_POINT_FIELD = "V_POINT";
    public static final String THICKNESS_FIELD = "THICKNESS";
    public static final String FACE_FIELD = "FACE";

    /** {@code thickness} 属性的合法区间（1..8，对应 2..16 像素）。 */
    public static final int MIN_THICKNESS = 1;
    public static final int MAX_THICKNESS = 8;

    /** 属性缺失时的保守默认值：轮廓点取 1（不触发“已清空”），厚度取 1（2 像素薄片），朝向取 UP。 */
    public static final int DEFAULT_PROFILE_POINT = 1;
    public static final int DEFAULT_THICKNESS = 1;
    public static final Direction DEFAULT_FACE = Direction.UP;

    /** 方块类 → 静态字段名 → Property（缺失也缓存 Optional.empty()，避免反复反射）。 */
    private static final ConcurrentMap<Class<?>, ConcurrentMap<String, Optional<Property<?>>>> STATIC_PROPERTY_CACHE =
            new ConcurrentHashMap<>();

    private CopyfoxPrismRules() {
    }

    // ---------------------------------------------------------------- 轮廓清空判定

    /**
     * 修复后的清空判据：{@code U_POINT} 或 {@code V_POINT} <b>任意一边</b>降到 0 即视为轮廓已清空
     * （原实现要求两边同时归零，导致单边归零后写入退化态）。
     */
    public static boolean isProfileCleared(int uPoint, int vPoint) {
        return uPoint <= 0 || vPoint <= 0;
    }

    /** 从 BlockState 读取 {@code u_point} / {@code v_point} 后套用 {@link #isProfileCleared(int, int)}。 */
    public static boolean isProfileCleared(BlockState state) {
        if (state == null) {
            return false;
        }
        return isProfileCleared(readUPoint(state), readVPoint(state));
    }

    // ---------------------------------------------------------------- BlockState 属性读取

    public static int readUPoint(BlockState state) {
        return state == null ? DEFAULT_PROFILE_POINT
                : readIntProperty(state, U_POINT_PROPERTY, U_POINT_FIELD, DEFAULT_PROFILE_POINT);
    }

    public static int readVPoint(BlockState state) {
        return state == null ? DEFAULT_PROFILE_POINT
                : readIntProperty(state, V_POINT_PROPERTY, V_POINT_FIELD, DEFAULT_PROFILE_POINT);
    }

    /** 读取 {@code thickness}（1..8，对应 2..16 像素），越界值夹回区间，属性缺失取 1。 */
    public static int readThickness(BlockState state) {
        int thickness = state == null ? DEFAULT_THICKNESS
                : readIntProperty(state, THICKNESS_PROPERTY, THICKNESS_FIELD, DEFAULT_THICKNESS);
        return clampThickness(thickness);
    }

    /** 读取 {@code face}（{@code Direction}），属性缺失取 {@link Direction#UP}。 */
    public static Direction readFace(BlockState state) {
        return state == null ? DEFAULT_FACE
                : readDirectionProperty(state, FACE_PROPERTY, FACE_FIELD, DEFAULT_FACE);
    }

    public static int clampThickness(int thickness) {
        return Math.max(MIN_THICKNESS, Math.min(MAX_THICKNESS, thickness));
    }

    // ---------------------------------------------------------------- 退化态兜底薄片

    /**
     * 退化态（{@code getShape} 返回空形状）方块的兜底选中框：从 BlockState 读取朝向与厚度后
     * 委托 {@link #fallbackThinSheetShape(Direction, int, boolean)}。
     *
     * @param centered {@code false} = 普通切边棱柱（贴 FACE 相反底面起），
     *                 {@code true} = 居中切边棱柱（沿 FACE 轴居中）
     */
    public static VoxelShape fallbackThinSheetShape(BlockState state, boolean centered) {
        return fallbackThinSheetShape(readFace(state), readThickness(state), centered);
    }

    /**
     * 纯几何：16×16×({@code thickness * 2} 像素) 的整面薄片 {@link VoxelShape}。
     *
     * <ul>
     *   <li>非居中：薄片贴 {@code face} 的相反底面起——{@code UP} → y∈[0, h]，
     *       {@code DOWN} → y∈[1-h, 1]，水平朝向同理（正方向贴 0 起，负方向贴 1 起）；</li>
     *   <li>居中：沿 {@code face} 轴居中于 0.5，即 {@code [0.5 - thickness/16, 0.5 + thickness/16]}，
     *       对应 8-thickness 到 8+thickness 像素；</li>
     *   <li>其中 {@code h = thickness * 2 / 16.0}（thickness 1..8 ↔ 2..16 像素）。</li>
     * </ul>
     */
    public static VoxelShape fallbackThinSheetShape(Direction face, int thickness, boolean centered) {
        Direction direction = face == null ? DEFAULT_FACE : face;
        int clampedThickness = clampThickness(thickness);
        double band = clampedThickness * 2.0 / 16.0;
        double min;
        double max;
        if (centered) {
            double half = band * 0.5;
            min = 0.5 - half;
            max = 0.5 + half;
        } else if (direction.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
            min = 0.0;
            max = band;
        } else {
            min = 1.0 - band;
            max = 1.0;
        }
        return switch (direction.getAxis()) {
            case X -> Shapes.box(min, 0.0, 0.0, max, 1.0, 1.0);
            case Y -> Shapes.box(0.0, min, 0.0, 1.0, max, 1.0);
            case Z -> Shapes.box(0.0, 0.0, min, 1.0, 1.0, max);
        };
    }

    // ---------------------------------------------------------------- 属性解析（包内可见，便于单测）

    /**
     * 先按属性名（精确 → 忽略大小写）在 {@code state.getProperties()} 中查找；找不到再回退到
     * 目标方块类的静态字段 {@code fieldName}。返回的 {@link Property} 保证属于该 state。
     */
    static Property<?> resolveProperty(BlockState state, String propertyName, String fieldName) {
        if (state == null) {
            return null;
        }
        Collection<Property<?>> properties = state.getProperties();
        for (Property<?> property : properties) {
            if (propertyName.equals(property.getName())) {
                return property;
            }
        }
        for (Property<?> property : properties) {
            if (propertyName.equalsIgnoreCase(property.getName())) {
                return property;
            }
        }
        Property<?> fieldProperty = lookupStaticProperty(state.getBlock(), fieldName);
        if (fieldProperty != null && properties.contains(fieldProperty)) {
            return fieldProperty;
        }
        return null;
    }

    static Property<?> lookupStaticProperty(Block block, String fieldName) {
        return lookupStaticProperty(block == null ? null : block.getClass(), fieldName);
    }

    static Property<?> lookupStaticProperty(Class<?> blockClass, String fieldName) {
        if (blockClass == null || fieldName == null) {
            return null;
        }
        ConcurrentMap<String, Optional<Property<?>>> perClass =
                STATIC_PROPERTY_CACHE.computeIfAbsent(blockClass, ignored -> new ConcurrentHashMap<>());
        return perClass.computeIfAbsent(fieldName,
                name -> Optional.ofNullable(findStaticPropertyField(blockClass, name))).orElse(null);
    }

    private static Property<?> findStaticPropertyField(Class<?> blockClass, String fieldName) {
        for (Class<?> type = blockClass; type != null && type != Object.class; type = type.getSuperclass()) {
            Field field;
            try {
                field = type.getDeclaredField(fieldName);
            } catch (NoSuchFieldException ignored) {
                continue;
            }
            int modifiers = field.getModifiers();
            if (!Modifier.isStatic(modifiers) || !Property.class.isAssignableFrom(field.getType())) {
                continue;
            }
            try {
                if (!field.trySetAccessible() && !Modifier.isPublic(modifiers)) {
                    return null;
                }
                Object value = field.get(null);
                if (value instanceof Property<?> property) {
                    return property;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return null;
            }
            return null;
        }
        return null;
    }

    static int readIntProperty(BlockState state, String propertyName, String fieldName, int fallback) {
        Property<?> property = resolveProperty(state, propertyName, fieldName);
        if (property == null) {
            return fallback;
        }
        Object value = valueOf(state, property);
        return value instanceof Integer integer ? integer : fallback;
    }

    static Direction readDirectionProperty(
            BlockState state, String propertyName, String fieldName, Direction fallback) {
        Property<?> property = resolveProperty(state, propertyName, fieldName);
        if (property == null) {
            return fallback;
        }
        Object value = valueOf(state, property);
        return value instanceof Direction direction ? direction : fallback;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object valueOf(BlockState state, Property<?> property) {
        return state.getValue((Property) property);
    }
}