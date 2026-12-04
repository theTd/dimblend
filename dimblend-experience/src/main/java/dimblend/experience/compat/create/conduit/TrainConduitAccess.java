package dimblend.experience.compat.create.conduit;

/**
 * {@code TrainConduitBlockEntityMixin} 的状态访问口——mixin 包外（规则层、护目镜 mixin、
 * GameTest）只经本接口读写潮涌核心 BE 的车载状态，避免跨包直接引用 mixin 类
 * （同 {@code TrainHornStateAccess} 先例）。
 *
 * <p>{@code status} 为 {@code null} 表示「还没有任何权威判定」（刚加载/从未 tick），
 * 客户端在这种情况下不要伪造激活；{@link TrainConduitStatus#NO_FRAME} 才是明确的
 * 「框架不完整」。</p>
 */
public interface TrainConduitAccess {

    /** 最近一次权威判定的状态；{@code null} = 尚无判定。 */
    TrainConduitStatus dimblend$trainStatus();

    /** 权威「正在运作」：结构通过且水费已付、且未到下次扣费失败。 */
    boolean dimblend$trainActive();

    /** 原版 {@code isHunting}（框架 42 格时恒真，客户端同步自 tag）。 */
    boolean dimblend$trainHunting();

    /** 下次自动扣水的绝对 gameTime（服务端内存态）。 */
    long dimblend$nextWaterTick();

    void dimblend$setTrainStatus(TrainConduitStatus status);

    /** 同步写入原版 {@code isActive} 字段（渲染器/粒子读它）。 */
    void dimblend$setTrainActive(boolean active);

    void dimblend$setNextWaterTick(long tick);
}
