package dimblend.experience.client.compat.bellsandwhistles;

import com.mojang.logging.LogUtils;
import java.util.Map;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.slf4j.Logger;

/**
 * B&amp;W 18 个排障器（{@code bellsandwhistles:*_pilot}）的视觉模型放大 125%：烘焙完成时
 * 把每个<b>已放置方块状态</b>的 {@code ModelResourceLocation} 换成
 * {@link PilotScaledBakedModel}，物品栏 / 手持 / GUI 图标<b>完全不动</b>。
 *
 * <p><b>为什么只包 blockstate key。</b>物品模型在 {@code ModelBakery} 里另用
 * {@code ModelResourceLocation.inventory(id)} 注册（{@code ModelBakery.java:169-174}），
 * 与 blockstate 的 variant 串是两套 key；这里只按
 * {@link BlockModelShaper#stateToModelLocation(ResourceLocation, BlockState)} 生成 key，
 * 天然碰不到 {@code inventory} 变体 —— 用户要的是「车上 / 世界里的排障器变大，手持不变」。</p>
 *
 * <p><b>与 B&amp;W 零编译/零加载依赖。</b>不 import 对方任何类：模组在场性用
 * {@code ModList.get().isLoaded("bellsandwhistles")} 判，方块用
 * {@code BuiltInRegistries.BLOCK.getOptional(id)} 查（缺席即 {@code null}，直接跳过），
 * 状态枚举走 {@code block.getStateDefinition().getPossibleStates()}。
 * blockstates 里只有 {@code facing} 一个属性 → 18 个方块 × 4 个水平朝向 = 72 个 key；
 * 多出来的状态（若有）也一并包上，缩放基准按 {@code HORIZONTAL_FACING} 算，读不到按 north。</p>
 *
 * <p><b>为什么挂在 {@code ModifyBakingResult}。</b>这是 Sable 子层级（列车）也会走的那份
 * baked model（Sodium 在场时 Sable 走 {@code SODIUM_REACHAROUND} → 原版
 * {@code SectionRenderDispatcher}/{@code SectionCompiler} → ModelManager 里这份模型），
 * 所以主世界与车体同时生效，且不需要 mixin、不需要资源包（资源包那条路被 JSON 的
 * {@code [-16, 32]} 上限钉死）。</p>
 */
public final class BellsAndWhistlesPilotModelInstaller {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 日志前缀：实机验收时在 {@code logs/latest.log} 里 grep 这一串就能确认缩放是否真的装上。 */
    private static final String LOG_TAG = "[bw-pilot]";

    /**
     * mod 总线监听本体，由 {@code DimBlendClient} 的同名 {@code @SubscribeEvent} 在
     * mod 加载期（构建后、首次资源重载之前）转发；绝不能等 {@code FMLClientSetupEvent}，
     * 那可能晚于 {@code ModelManager#reload} 的第一次烘焙。
     */
    public static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        if (!ModList.get().isLoaded(PilotModelScaleTransform.MODID)) {
            return;
        }
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        int wrapped = 0;
        for (String path : PilotModelScaleTransform.pilotPaths()) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(PilotModelScaleTransform.MODID, path);
            Block block = BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
            if (block == null) {
                continue;
            }
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                Direction facing = state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING)
                        .orElse(Direction.NORTH);
                ModelResourceLocation key = BlockModelShaper.stateToModelLocation(id, state);
                BakedModel existing = models.get(key);
                if (existing == null) {
                    continue;
                }
                BakedModel scaled = PilotScaledBakedModel.wrapIfNeeded(
                        existing, PilotModelScaleTransform.pivotFor(facing), PilotModelScaleTransform.SCALE,
                        facing);
                if (scaled != existing) {
                    models.put(key, scaled);
                    wrapped++;
                }
            }
        }
        if (wrapped == 0) {
            // 真·失败信号：B&W 在场却一个 key 都没匹配上，多半是注册名改版 / blockstate 加了新属性。
            LOGGER.warn("{} bellsandwhistles 在场，但 18 个排障器方块的状态模型一个都没匹配到，视觉缩放未生效", LOG_TAG);
        } else {
            LOGGER.info("{} 排障器视觉放大 125%：包装了 {} 个 blockstate 模型（含 4 个朝向）", LOG_TAG, wrapped);
        }
    }

    private BellsAndWhistlesPilotModelInstaller() {
    }
}
