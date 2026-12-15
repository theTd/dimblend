package dimblend.experience.compat.firefighting;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/**
 * {@code WaterIntakeBlockEntity} 借 mixin 主入的形状：外部只读它对外的两个虚空超频状态位。
 *
 * <p>{@code SableWaterIntakeBlockEntity extends WaterIntakeBlockEntity}，mixin 打在父类上，
 * 所以车上（子层级）与地面上的水泵都实现了这个接口；调用点按 {@code instanceof} 判，
 * 不依赖具体实现类，本模组缺席 addon 时整条链路自然不存在。</p>
 *
 * <p>两个状态位都只由服务端投票产生（区带重扫 + 输出面探测），再经
 * {@code SyncedBlockEntity#getUpdateTag}/{@code readClient} 下发；客户端只读不写。</p>
 */
public interface WaterIntakeVoidAccess {

    /** 是否处于虚空超频（不看红石/转速，零应力，按 {@code VOID_PUMP_RATE} 产水）。 */
    boolean dimblend$isVoidOverdrive();

    /** 是否在虚空超频、且输出面朝空气喷水（据此放喷溅粒子）。 */
    boolean dimblend$isVoidSpraying();

    /**
     * 客户端循环嗡鸣的槽位（服务端恒为 {@code null}）。
     *
     * <p>类型写成 {@link Object} 是刻意的：本接口在 common 侧，不能出现
     * {@code net.minecraft.client} 类型。槽位挂在 BE 自己身上而不是静态表里，
     * 这样 BE 被丢弃时循环声实例跟着走，不会跨存档/跨维度留一条幽灵声道。</p>
     */
    Object dimblend$voidHum();

    /** 写回嗡鸣槽位；传 {@code null} 表示回收。 */
    void dimblend$setVoidHum(Object hum);

    /** 服务端在拆除 / 区块卸载 / 退出超频时释放该抽水机布在管网上的压力。 */
    default void dimblend$releaseVoidPipePressure(ServerLevel level) {
        dimblend$releaseVoidPipePressure(level, null);
    }

    /** 同上；{@code hintChunk} 为正在卸载的抽水机所在区块，用于释放后标脏区块存档。 */
    void dimblend$releaseVoidPipePressure(ServerLevel level, @Nullable LevelChunk hintChunk);
}
