package dimblend.blocks.compat.create;

import com.simibubi.create.api.contraption.BlockMovementChecks;

import dimblend.blocks.oil.OilPipeBlock;

/**
 * 让 Create 装置（矿车/起重机/活塞等）无法捕捉抽油管道。
 *
 * <p>Create 6 的 {@code BlockMovementChecksImpl.isMovementAllowedFallback} 只认
 * 硬度 -1、{@code c:relocation_not_supported}、{@code create:non_movable} 标签与
 * {@code ContraptionMovementSetting.UNMOVABLE}，<b>不读 {@code PushReaction}</b>，
 * 所以必须显式登记一条 FAIL。</p>
 *
 * <p>整个类硬引用 Create 的 API 类型：只能由 {@code DimBlendBlocks} 在
 * {@code ModList.isLoaded("create")} 守卫之后触达。</p>
 */
public final class OilPipeMovement {

    public static void register() {
        BlockMovementChecks.registerMovementAllowedCheck((state, level, pos) ->
                state.getBlock() instanceof OilPipeBlock
                        ? BlockMovementChecks.CheckResult.FAIL
                        : BlockMovementChecks.CheckResult.PASS);
    }

    private OilPipeMovement() {
    }
}
