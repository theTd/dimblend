package dimblend.experience.compat.copycat;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/**
 * 伪装方块粒子材质解析器（公共侧，零客户端依赖，可选模组类型全部收在惰性内部类里）。
 *
 * <p>Copycats+ 的 {@code CopycatModelNeoForge#getParticleIcon(ModelData)} 在缺少 {@code ModelData}
 * 时回退到 {@code minecraft:block/air}，导致服务端下发的落地粒子（网络编解码剥离 {@code pos}）
 * 或未携带位置信息的破坏/奔跑粒子退化为紫黑材质丢失方块。本解析器在服务端落地和客户端兜底路径上
 * 统一解析真实伪装材质；未伪装时回退到 {@code create:copycat_base} 灰框材质。</p>
 */
public final class CopycatParticleResolver {

    /** 开关：是否将伪装方块解析为真实伪装材质（可通过决策项调整）。 */
    public static volatile boolean RESOLVE_DISGUISE = true;

    private CopycatParticleResolver() {
    }

    /**
     * 解析 {@code (level, pos)} 处方块的粒子展示态：
     * <ul>
     *   <li>若不是伪装方块（或开关关闭），原样返回 {@code state}；</li>
     *   <li>若是已伪装的 Create {@code CopycatBlock} 或 Copycats+ {@code ICopycatBlock}/{@code IMultiStateCopycatBlock}，
     *       返回实际伪装的方块状态；</li>
     *   <li>若是未伪装的伪装方块，返回 {@code create:copycat_base} 默认状态（而非带空模型的原状态）。</li>
     * </ul>
     * 服务端查询前严格按 {@code getChunkNow} 守卫，绝不触发同步区块加载。
     */
    @Nullable
    public static BlockState resolveDisguise(
            @Nullable BlockGetter level, @Nullable BlockPos pos, @Nullable BlockState state) {
        if (!RESOLVE_DISGUISE || level == null || pos == null || state == null || state.isAir()) {
            return state;
        }
        if (level instanceof ServerLevel serverLevel
                && serverLevel.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
            return state;
        }
        if (ModList.get() != null && ModList.get().isLoaded("copycats")) {
            BlockState resolved = CopycatsPlusSupport.resolve(level, pos, state);
            if (resolved != null) {
                return resolved;
            }
        }
        if (ModList.get() != null && ModList.get().isLoaded("create")) {
            BlockState resolved = CreateCopycatSupport.resolve(level, pos, state);
            if (resolved != null) {
                return resolved;
            }
        }
        return state;
    }

    /** 返回 {@code create:copycat_base} 默认状态；Create 缺席时返回 {@code null}。 */
    @Nullable
    public static BlockState copycatBaseFallbackState() {
        if (ModList.get() == null || !ModList.get().isLoaded("create")) {
            return null;
        }
        return CreateCopycatSupport.baseState();
    }

    private static final class CreateCopycatSupport {
        private static BlockState baseState() {
            return com.simibubi.create.AllBlocks.COPYCAT_BASE.getDefaultState();
        }

        @Nullable
        private static BlockState resolve(BlockGetter level, BlockPos pos, BlockState state) {
            if (!(state.getBlock() instanceof com.simibubi.create.content.decoration.copycat.CopycatBlock)) {
                return null;
            }
            BlockState material = com.simibubi.create.content.decoration.copycat.CopycatBlock.getMaterial(level, pos);
            if (material != null && !material.isAir()) {
                return material;
            }
            return baseState();
        }

        private CreateCopycatSupport() {
        }
    }

    private static final class CopycatsPlusSupport {
        @Nullable
        private static BlockState resolve(BlockGetter level, BlockPos pos, BlockState state) {
            if (state.getBlock() instanceof com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlock multi) {
                var be = multi.getCopycatBlockEntity(level, pos);
                if (be != null) {
                    BlockState primary = be.getMaterial();
                    if (isUsableMaterial(primary)) {
                        return primary;
                    }
                    var storage = be.getMaterialItemStorage();
                    if (storage != null) {
                        for (BlockState candidate : storage.getAllMaterials()) {
                            if (isUsableMaterial(candidate)) {
                                return candidate;
                            }
                        }
                    }
                }
                return CreateCopycatSupport.baseState();
            }
            if (state.getBlock() instanceof com.copycatsplus.copycats.foundation.copycat.ICopycatBlock) {
                BlockState material = com.copycatsplus.copycats.foundation.copycat.ICopycatBlock.getMaterial(level, pos);
                if (material != null && !material.isAir()) {
                    return material;
                }
                return CreateCopycatSupport.baseState();
            }
            return null;
        }

        private static boolean isUsableMaterial(@Nullable BlockState candidate) {
            return candidate != null && !candidate.isAir()
                    && !com.simibubi.create.AllBlocks.COPYCAT_BASE.has(candidate);
        }

        private CopycatsPlusSupport() {
        }
    }
}
