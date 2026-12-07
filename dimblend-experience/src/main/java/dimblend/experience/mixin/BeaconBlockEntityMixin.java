package dimblend.experience.mixin;

import java.util.ArrayList;
import java.util.List;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import dimblend.experience.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A7 信标全图广播，<b>只对车载（Sable 子层级）信标生效</b>：把 {@code applyEffects} 的
 * 「信标范围玩家」查询换成信标所在维度的全体非旁观玩家；地面信标一律回原版半径。
 *
 * <p>三层门（依次短路）：{@link Config#GLOBAL_BEACON}（总开关，关掉即整条功能退回原版）→
 * {@code ModList.isLoaded("sable")}（没装 Sable 就没有「车上」这个概念）→ 惰性桥
 * {@code SableCompanion.INSTANCE.getContaining(level, pos) != null}（这个坐标确实在某个
 * 子层级 plot 里）。任何一个不成立都走 {@code original.call(...)}，即完全原版行为。</p>
 *
 * <p>效果种类 / 等级 / 时长 / 死亡玩家是否收效（原版也会给）全部沿用原版；本 mixin 只换
 * 玩家集合。广播范围是「信标所在维度」而非跨维——与车载潮涌核心的
 * {@code TrainConduitRules#applyWorldEffect} 同口径。</p>
 *
 * <p><b>为什么 Sable 引用要藏在私有内部类</b>：{@code SableCompanion} 是 jarJar 进来的
 * companion shim（Sable 缺席时是 no-op 实现），但把它的符号引用写在 mixin 类自己的方法体
 * 里仍可能在 Sable 缺席的一端触发类加载/校验；放进 {@code SableBridge} 后，外层类的方法体
 * 只引用本类自身，JVM 在首次执行到 {@code SableBridge.containing(...)} 时才解析那个类。</p>
 */
@Mixin(BeaconBlockEntity.class)
public abstract class BeaconBlockEntityMixin {

    @WrapOperation(
            method = "applyEffects",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
            require = 1, allow = 1)
    private static List<Player> dimblend$broadcastToDimension(Level level, Class<Player> type, AABB aabb,
            Operation<List<Player>> original, @Local(argsOnly = true) BlockPos pos) {
        if (Config.GLOBAL_BEACON.get() && level instanceof ServerLevel serverLevel
                && dimblend$isTrainMounted(level, pos)) {
            List<Player> players = new ArrayList<>();
            for (Player player : serverLevel.players()) {
                if (!player.isSpectator()) {
                    players.add(player);
                }
            }
            return players;
        }
        return original.call(level, type, aabb);
    }

    /** 「这座信标在车上吗」：Sable 在场才可能有子层级，坐标不在 plot 里就是地面信标。 */
    private static boolean dimblend$isTrainMounted(Level level, BlockPos pos) {
        if (level == null || pos == null || !ModList.get().isLoaded("sable")) {
            return false;
        }
        return SableBridge.containing(level, pos);
    }

    /**
     * 惰性 Sable 桥：只有走到这里（Sable 已确认在场）才会加载 companion 类型。
     *
     * <p>传 {@link net.minecraft.core.Vec3i} 而不是 {@code BlockPos}：companion 接口同时有
     * {@code getContaining(Level, Vec3i)} 与 {@code getContaining(Level, Position)} 两个默认
     * 重载，直接传 {@code BlockPos} 会重载歧义；与 {@code TrainTubeSable} 同一写法。</p>
     */
    private static final class SableBridge {

        static boolean containing(Level level, BlockPos pos) {
            return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(
                    level, (net.minecraft.core.Vec3i) pos) != null;
        }
    }
}
