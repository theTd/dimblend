package dimblend.experience.advancement;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.SableCompanion;
import dimblend.experience.compat.sable.SableWorldPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 「我怎么到这儿的？」：在旋转维度的 surface 带站在基岩上。
 *
 * <p>每 20 tick 检查一次，先按 {@link DblAdvancements#isPending} 短路（成就点亮后
 * 零成本）；旁观者、离地、Sable 子层级一律跳过——车厢地板上铺的基岩不是「地表」。
 * 脚下坐标经 {@link SableWorldPosition#projectBlock} 投到世界坐标，区带判定走核心模组的
 * {@code RegionLanes#isSurface}（只在 {@code dimblend} 在场时解析，缺席时整条判定为假）。
 * 注意该区带只看 X 带、不限制 Y：字面需求是「区带 + 基岩」，洞穴里站在基岩上同样点亮。</p>
 */
public final class DblSurfaceBedrockAdvancement {
    private static final int CHECK_INTERVAL_TICKS = 20;

    private DblSurfaceBedrockAdvancement() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(DblSurfaceBedrockAdvancement::onPlayerTick);
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || player.tickCount % CHECK_INTERVAL_TICKS != 0
                || player.isSpectator()
                || !player.onGround()
                || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (!DblAdvancements.isPending(player, DblAdvancements.HOW_DID_I_GET_HERE)) {
            return;
        }
        if (ModList.get().isLoaded("sable") && SableLevels.onSubLevel(level, player)) {
            return;
        }
        BlockPos feet = SableWorldPosition.projectBlock(level, player.blockPosition());
        if (!SurfaceBands.isSurface(level, feet)) {
            return;
        }
        BlockPos ground = SableWorldPosition.projectBlock(level, player.getOnPos());
        if (level.getBlockState(ground).is(Blocks.BEDROCK)) {
            DblAdvancements.award(player, DblAdvancements.HOW_DID_I_GET_HERE,
                    DblAdvancements.CRITERION_STOOD_ON_SURFACE_BEDROCK);
        }
    }

    /** 核心模组缺席时没有「surface 带」概念；对 {@code dimblend.api} 的引用只在守卫后触达。 */
    private static final class SurfaceBands {
        private static boolean isSurface(ServerLevel level, BlockPos worldPos) {
            return ModList.get().isLoaded("dimblend") && dimblend.api.RegionLanes.isSurface(level, worldPos);
        }
    }

    /**
     * 载具子层级上的基岩不算地表；Sable 缺席时本类不加载（JVM 惰性解析）。
     *
     * <p><b>两个口径都要查</b>，只查一个就会把"站在行驶车厢甲板上"的玩家误判成"站在世界基岩上"，
     * 让他在列车压过 surface 带基岩时白拿成就：</p>
     * <ol>
     *   <li>{@link SableCompanion#getTrackingOrVehicleSubLevel} —— 接口口径，同时覆盖"站在子层级上"
     *       （tracking）与"乘坐子层级载具/座椅"（vehicle），与 {@code SableHearthOccupancy} 同款；
     *       但它在上下车/跳跃的瞬时帧会归 {@code null}（dimblend-dev §8.67）。</li>
     *   <li>{@code Sable.HELPER.getContaining(level, player.getOnPos())} —— 脚下那一格所在的区块
     *       是否属于某个子层级的 plot 存储。它<b>必须在把 {@code getOnPos()} 投到世界坐标之前</b>判：
     *       投影会把车内格换成载具在世界里的位置，那时再查就永远查不到甲板方块，兜底等于没有。</li>
     * </ol>
     */
    private static final class SableLevels {
        private static boolean onSubLevel(ServerLevel level, ServerPlayer player) {
            if (SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) != null) {
                return true;
            }
            return Sable.HELPER.getContaining(level, player.getOnPos()) != null;
        }
    }
}
