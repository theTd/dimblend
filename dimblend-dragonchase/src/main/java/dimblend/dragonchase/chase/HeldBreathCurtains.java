package dimblend.dragonchase.chase;

import dimblend.api.TrainBrakeService;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

/**
 * §3.4（批次 1204）：龙息幕墙被末影刹车吃掉之后留下的<b>纯视觉</b>幕墙。
 *
 * <p>幕墙一直钉在 zone 的 {@code minX} 平面上，从来没有动过；"幕墙消失"实际只是"粒子停了"——
 * 触发那一 tick 原 zone 被 {@code iterator.remove()} 抹掉。这里把"看得见的墙"续在同一个世界平面上，
 * 但不再装任何行为：没有触发盒、没有碰撞/AABB、没有伤害、不会再锁存一次。
 * 每个 held 幕墙每 tick 发射 {@link #PARTICLES_PER_TICK}（= {@link
 * ChaseMath#BREATH_VISUAL_PARTICLES_PER_TICK} × 2）个样点，截面沿用原 zone 的八角形几何
 * （{@link ChaseMath#inBreathCurtain}），并且先把允许格枚举成一张表再均匀取样，
 * 不再用拒绝采样（拒绝采样在随机不利时会少发）。
 *
 * <p><b>绑锁存代，不绑追猎。</b>每个 entry 记住 zone 触发那一刻的
 * {@link TrainBrakeService#enderBrakeToken} 代号；下一 tick 若代号变化（同一编组以新代号重新锁存）
 * 或变成 {@code 0}（红石沿解除、锁存被删、服务缺席），entry 立即移出发射表。
 * {@code ChaseDirector.clearCombat}、{@code DragonChaseSavedData.forgetChase}、龙巢失败与追猎结束
 * 都<b>不得</b>清这张表：刹车可以活得比触发它的追猎更久。
 *
 * <p><b>只活在运行期，按 {@link ServerLevel} 实例隔离。</b>末影锁存本身就是内存态（重启即无），
 * 给幕墙写 NBT 只能让它比刹车多活一次重启，所以这张表不落盘；{@code LevelEvent.Unload} 与
 * {@code ServerStoppedEvent} 直接清掉。
 *
 * <p>只在服务端线程跑，只引用服务端类型（{@code ServerLevel}/{@code ServerPlayer}/
 * {@code ParticleTypes}），没有任何 {@code net.minecraft.client.*} 依赖。
 */
public final class HeldBreathCurtains {
    /**
     * 已触发幕墙每 tick 每幕墙的样点数：需求「粒子数量 ×2」。
     * 未触发的 zone 仍用 {@link ChaseMath#BREATH_VISUAL_PARTICLES_PER_TICK}（14），两套口径互不影响。
     */
    public static final int PARTICLES_PER_TICK = ChaseMath.BREATH_VISUAL_PARTICLES_PER_TICK * 2;

    /** 八角形截面里所有允许格（{dz, dy}），类加载时枚举一次；取样直接查表，不走拒绝采样。 */
    private static final int[][] OCTAGON_CELLS = enumerateOctagonCells();

    /** 维度实例（identity）→ 该维度运行期的 held 幕墙表。不落盘，卸载/停服即清。 */
    private static final Tables<ServerLevel> TABLES = new Tables<>();

    /**
     * 一个 held 幕墙：固定的世界平面 X + 触发它的车（Sable 子层级 UUID）+ 触发时的锁存代号。
     */
    record Curtain(double planeX, UUID carriageId, long token) {
    }

    /**
     * 锁存结果是否足以留下幕墙：{@code latch} 必须真的成功（服务缺席/编组没找到都是 false），
     * 并且服务必须给出非零代号。代号为 0 说明末影锁存并不存在，留下只会是一面永远不会消失的墙。
     */
    static boolean holdsAfterLatch(boolean latched, long token) {
        return latched && token != 0L;
    }

    /**
     * 登记一面 held 幕墙。由 {@link ChaseBreathZones} 在 {@code latch} 成功后调用；
     * 代号为 0、车 ID 为空或平面非有限值时拒绝。
     *
     * @return true 当且仅当幕墙真的进了发射表
     */
    public static boolean register(ServerLevel level, double planeX, UUID carriageId, long token) {
        if (level == null || carriageId == null || !Double.isFinite(planeX) || token == 0L) {
            return false;
        }
        TABLES.add(level, new Curtain(planeX, carriageId, token));
        return true;
    }

    /**
     * 每服务器 tick：先按当前锁存代号瘦身（代号变化/归零即移除，立即停发），
     * 再把剩下的幕墙按固定平面各发射一批粒子。
     *
     * <p>调用点在 {@code ChaseDirector.onLevelTick} 的追猎 early-return 之外：追猎结束、相位不再
     * ACTIVE、参与者集合为空都照常发射，只要这个 {@link ServerLevel} 实例还持有幕墙。
     */
    public static void tick(ServerLevel level) {
        if (level == null) {
            return;
        }
        Table table = TABLES.peek(level);
        if (table == null) {
            return;
        }
        table.retain(carriageId -> TrainBrakeService.get().enderBrakeToken(level, carriageId));
        if (table.isEmpty()) {
            TABLES.remove(level);
            return;
        }
        for (Curtain curtain : table.entries()) {
            emitCurtain(level, curtain.planeX());
        }
        // 诊断值：本 tick 这面墙请求的样点数（没有玩家时也照样取样，GameTest 用它核对 2×）。
        table.setLastEmittedSamples(table.size() * PARTICLES_PER_TICK);
    }

    /** 该维度当前持有的 held 幕墙数（GameTest / 调试读数）。 */
    public static int count(ServerLevel level) {
        Table table = level == null ? null : TABLES.peek(level);
        return table == null ? 0 : table.size();
    }

    /** 上一 tick 该维度请求的粒子样点数（纯诊断，不参与玩法判断）。 */
    public static int lastEmittedSamples(ServerLevel level) {
        Table table = level == null ? null : TABLES.peek(level);
        return table == null ? 0 : table.lastEmittedSamples();
    }

    /** 维度卸载：一整张表丢掉。 */
    public static void clear(ServerLevel level) {
        TABLES.remove(level);
    }

    /** 服务器停止：所有维度一起丢。 */
    public static void clearAll() {
        TABLES.clear();
    }

    /**
     * 一面墙一 tick 的粒子：枚举表均匀取格，再在格内抖动，X 保持在
     * {@link ChaseMath#BREATH_VISUAL_HALF_THICKNESS} 的薄板内，Y/Z 落在原八角形截面里。
     * 只发给同维度、与平面水平距离 256 格内的玩家（沿用 zone 的口径）。
     */
    private static void emitCurtain(ServerLevel level, double planeX) {
        List<Point> points = sampleCurtain(planeX, level.random);
        for (ServerPlayer player : level.players()) {
            if (!ChaseMath.withinRadius(player.getX(), player.getZ(), planeX, 0.0D,
                    ChaseBreathZones.PARTICLE_RADIUS)) {
                continue;
            }
            for (Point point : points) {
                level.sendParticles(player, ParticleTypes.DRAGON_BREATH, true,
                        point.x(), point.y(), point.z(), 1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
    }

    /**
     * 采样一面墙一 tick 的样点。每个样点先均匀选一个允许格，再在格内抖 X/Y/Z，
     * 与未触发 zone 的抖动方式一致；因为格表已预先筛好，永远不会有被拒绝的尝试，
     * 所以返回值恒为 {@link #PARTICLES_PER_TICK} 个（不会因随机不利而少发）。
     */
    static List<Point> sampleCurtain(double planeX, RandomSource random) {
        List<Point> points = new ArrayList<>(PARTICLES_PER_TICK);
        for (int sample = 0; sample < PARTICLES_PER_TICK; sample++) {
            int[] cell = OCTAGON_CELLS[random.nextInt(OCTAGON_CELLS.length)];
            double x = planeX + (random.nextDouble() * 2.0D - 1.0D) * ChaseMath.BREATH_VISUAL_HALF_THICKNESS;
            double y = ChaseMath.BREATH_VISUAL_MIN_Y + cell[1] + random.nextDouble();
            double z = cell[0] + random.nextDouble();
            points.add(new Point(x, y, z));
        }
        return points;
    }

    /** 允许格的枚举顺序即 {@link ChaseMath#inBreathCurtain} 的原始扫描顺序，便于测试逐格核对。 */
    private static int[][] enumerateOctagonCells() {
        int dzSpan = (int) ChaseMath.BREATH_VISUAL_HALF_WIDTH;
        int dySpan = (int) (ChaseMath.BREATH_VISUAL_MAX_Y - ChaseMath.BREATH_VISUAL_MIN_Y) + 1;
        List<int[]> cells = new ArrayList<>();
        for (int dy = 0; dy < dySpan; dy++) {
            for (int dz = -dzSpan; dz <= dzSpan; dz++) {
                if (ChaseMath.inBreathCurtain(dz, dy)) {
                    cells.add(new int[] {dz, dy});
                }
            }
        }
        return cells.toArray(new int[0][]);
    }

    /** 一个样点的世界坐标。 */
    record Point(double x, double y, double z) {
    }

    /** 锁存代查询（生产用 {@link TrainBrakeService#enderBrakeToken}，单测用假实现）。 */
    @FunctionalInterface
    interface TokenLookup {
        long tokenOf(UUID carriageId);
    }

    /** 一个维度的 held 幕墙表。 */
    static final class Table {
        private final List<Curtain> curtains = new ArrayList<>();
        private int lastEmittedSamples;

        void add(Curtain curtain) {
            curtains.add(curtain);
        }

        /**
         * 丢掉所有锁存代已经不匹配的幕墙（代号变化或归零），返回本 tick 是否动了表。
         * 这是 held 幕墙唯一的死亡路径：追猎代码不碰它。
         */
        boolean retain(TokenLookup lookup) {
            boolean changed = false;
            Iterator<Curtain> iterator = curtains.iterator();
            while (iterator.hasNext()) {
                Curtain curtain = iterator.next();
                if (lookup.tokenOf(curtain.carriageId()) != curtain.token()) {
                    iterator.remove();
                    changed = true;
                }
            }
            return changed;
        }

        boolean isEmpty() {
            return curtains.isEmpty();
        }

        int size() {
            return curtains.size();
        }

        /** 存活表（只读约定：调用方不得增删）。 */
        List<Curtain> entries() {
            return curtains;
        }

        int lastEmittedSamples() {
            return lastEmittedSamples;
        }

        void setLastEmittedSamples(int samples) {
            this.lastEmittedSamples = samples;
        }
    }

    /**
     * 按 key 的<b>实例身份</b>分表的容器（生产 key 是 {@link ServerLevel}，单测用任意对象），
     * 泛型是为了让"按维度隔离 / 单维清空 / 全清"这几条规则能在无世界单测里原样跑。
     */
    static final class Tables<K> {
        private final Map<K, Table> byKey = new IdentityHashMap<>();

        void add(K key, Curtain curtain) {
            Table table = byKey.get(key);
            if (table == null) {
                table = new Table();
                byKey.put(key, table);
            }
            table.add(curtain);
        }

        Table peek(K key) {
            return byKey.get(key);
        }

        void remove(K key) {
            byKey.remove(key);
        }

        void clear() {
            byKey.clear();
        }

        int levelCount() {
            return byKey.size();
        }
    }

    private HeldBreathCurtains() {
    }
}
