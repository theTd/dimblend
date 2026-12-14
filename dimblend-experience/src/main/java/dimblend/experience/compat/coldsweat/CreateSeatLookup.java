package dimblend.experience.compat.coldsweat;

import java.util.UUID;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import net.minecraft.world.entity.Entity;

/**
 * "玩家现在是不是坐在 Create 的坐垫上"的唯一判定。
 *
 * <p>本类直接 import Create 类型，因此<b>只有</b>在 {@code ModList.get().isLoaded("create")} 成立时
 * 才允许被解析——调用方 {@code SeatGraceHandler} 把这条门控钉死在 {@code register()} 里
 * （Create 缺席时连监听器都不挂，本类也就永远不会被类加载）。</p>
 *
 * <p>两种座位都算：</p>
 * <ol>
 *   <li>{@link SeatEntity}：Create 全部 16 色放置坐垫（{@code SeatBlock#useWithoutItem} 在座位方块
 *       上方生成它），以及列车/车厢里那些由坐垫方块生成、随 Sable 子层级一起动的座位。
 *       它没有"槽位编号"概念，坐上去就是坐着。</li>
 *   <li>{@link AbstractContraptionEntity} 上的座位：装置（含 Sable 物理车体上的装置）里的坐垫不是
 *       独立实体，玩家直接骑在装置实体上，靠 {@code Contraption#getSeatMapping()} 记
 *       {@code UUID -&gt; 座位序号}。这里必须走 {@code Contraption#getSeatOf(UUID) != null}，
 *       不能用"骑着装置"当条件——<b>控制装置的玩家也骑在同一个实体上</b>，但他是站着操纵
 *       （{@code startControlling}），不该拿到恩典。</li>
 * </ol>
 */
public final class CreateSeatLookup {

    private CreateSeatLookup() {
    }

    /**
     * @param vehicle  玩家的载具（{@code Entity#getVehicle()}，可能为 null）
     * @param playerId 玩家 UUID；{@code null} 时只可能命中放置坐垫
     */
    public static boolean isSittingOnCreateSeat(Entity vehicle, UUID playerId) {
        if (vehicle == null) {
            return false;
        }
        if (vehicle instanceof SeatEntity) {
            return true;
        }
        if (vehicle instanceof AbstractContraptionEntity contraptionEntity) {
            Contraption contraption = contraptionEntity.getContraption();
            return contraption != null && playerId != null && contraption.getSeatOf(playerId) != null;
        }
        return false;
    }
}
