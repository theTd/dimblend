package dimblend.carwash.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.Event;

import java.util.Objects;

/**
 * 一块车架被洗到完全干净（脏值由 {@code > 0} 落到 {@code 0}）时，在
 * {@code NeoForge.EVENT_BUS}（GAME 总线）上<b>同步</b>发出的通知事件。
 *
 * <p>只在服务端线程发出：发点位于 {@code ChassisGrimeBehaviour.changeDirt} 内，此时脏值已置 0
 * 且区块已标存盘，但整次清洗的调用栈还没返回。水桶/湿海绵右键走这条同步路径时，
 * 监听方在当前调用栈内读取玩家手持物品，看到的仍是水桶（换空桶发生在
 * {@code washArea5x5x5} 返回之后）；喷淋批次是排队清洗，事件在批次落到服务端线程执行时才发，
 * 那时没有玩家交互上下文，别指望能从事件里拿到玩家。</p>
 *
 * <p><b>关于 {@link #getLevel()} 与 {@link #getPos()}：</b>{@code getLevel()} 是宿主的
 * {@code ServerLevel}——Sable 的 {@code ServerSubLevel}（车厢）寄生在宿主 {@code ServerLevel}
 * 里，不是另一个独立的 {@code ServerLevel}；但 {@link #getPos()} 是该方块实体所在坐标系里的
 * 方块坐标，车厢里的车架可能仍是 Sable 的 plot 存储坐标，不等于世界坐标。</p>
 * <ul>
 * <li>不要把 {@code getLevel()} 当成某个特定维度（比如主世界）去比对，也不要用维度 key 反查回来；</li>
 * <li>要把坐标落到世界坐标，监听方必须按 Sable 的 plot → world 变换自行投影：{@link #getPos()}
 * 只保证是 {@code getLevel()} 坐标系里的坐标；</li>
 * <li>{@link #getBlockEntity()} 与 {@link #getPos()} 属于同一个坐标系，跨坐标系读取会取不到方块实体。</li>
 * </ul>
 *
 * <p>本事件只是通知，不可取消，也不回写任何状态。</p>
 */
public final class CarwashCleanedEvent extends Event {
    private final ServerLevel level;
    private final BlockPos pos;
    private final BlockEntity blockEntity;
    private final boolean creativeSlab;

    /**
     * @param level        宿主 {@code ServerLevel}（不是子关卡，见类文档）
     * @param pos          该关卡坐标系下车架的位置，内部复制为不可变坐标
     * @param blockEntity  车架所在方块实体（伪装板/伪装半砖的 {@code BlockEntity}）
     * @param creativeSlab 该车架是否是创造模式伪装半砖（伪装板恒为 {@code false}）
     */
    public CarwashCleanedEvent(ServerLevel level, BlockPos pos, BlockEntity blockEntity, boolean creativeSlab) {
        this.level = Objects.requireNonNull(level, "level");
        this.pos = Objects.requireNonNull(pos, "pos").immutable();
        this.blockEntity = Objects.requireNonNull(blockEntity, "blockEntity");
        this.creativeSlab = creativeSlab;
    }

    /**
     * 是否该发事件：脏值从「有脏」落到「恰好 0」才算一次洗净。
     * 弄脏、仍有余脏、本来就是 0 都不算。
     */
    public static boolean shouldFire(int previousDirt, int nextDirt) {
        return previousDirt > 0 && nextDirt == 0;
    }

    /** 宿主 {@code ServerLevel}（见类文档）。 */
    public ServerLevel getLevel() {
        return this.level;
    }

    /** 该关卡坐标系下的车架位置（不可变副本）。 */
    public BlockPos getPos() {
        return this.pos;
    }

    /** 车架所在方块实体。 */
    public BlockEntity getBlockEntity() {
        return this.blockEntity;
    }

    /** 被洗净的车架是否是创造模式伪装半砖（伪装板洗到 0 时为 {@code false}）。 */
    public boolean isCreativeSlab() {
        return this.creativeSlab;
    }
}
