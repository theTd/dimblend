package dimblend.blocks.testing;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import net.minecraft.core.BlockPos;
import net.minecraft.stats.Stat;
import net.minecraft.world.entity.player.Player;

import sun.misc.Unsafe;

/**
 * 只记录 {@code awardStat} / {@code causeFoodExhaustion} 的玩家替身。
 *
 * <p>原版 {@code Player#causeFoodExhaustion} 会读 {@code abilities} 与 {@code level()}，
 * 用 {@link Unsafe} 跳过构造器后这些字段都是 null，因此两个被调用的方法必须自己接管。</p>
 */
public class RecordingPlayer extends Player {

    public List<Stat<?>> stats;
    public float exhaustion;

    private RecordingPlayer() {
        super(null, BlockPos.ZERO, 0.0F, new GameProfile(UUID.randomUUID(), "dimblend-probe"));
    }

    public static RecordingPlayer create() {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            Unsafe unsafe = (Unsafe) field.get(null);
            RecordingPlayer player = RecordingPlayer.class.cast(unsafe.allocateInstance(RecordingPlayer.class));
            // Unsafe 分配不执行字段初始化器，集合必须在这里手动建。
            player.stats = new ArrayList<>();
            return player;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unsafe 分配失败", e);
        }
    }

    @Override
    public void awardStat(Stat<?> stat, int amount) {
        stats.add(stat);
    }

    @Override
    public void causeFoodExhaustion(float amount) {
        exhaustion += amount;
    }

    /** {@code Player} 把创造判定留给具体实现类，替身永远按生存处理。 */
    @Override
    public boolean isCreative() {
        return false;
    }

    @Override
    public boolean isSpectator() {
        return false;
    }
}
