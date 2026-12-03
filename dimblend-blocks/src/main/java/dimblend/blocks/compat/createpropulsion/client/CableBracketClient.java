package dimblend.blocks.compat.createpropulsion.client;

import java.util.Map;

import com.simibubi.create.content.fluids.PipeAttachmentModel;
import com.simibubi.create.foundation.model.ModelSwapper;

import dimblend.blocks.DimBlendBlocks;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;

/**
 * cable 支架的静态模型包装：让 {@code BracketedBlockEntityBehaviour} 里存的支架 blockstate
 * 能在 cable 的模型上额外渲染一层。
 *
 * <p>做法与加压管道（{@code TrainTubeClient}）一致、也是 Create 自己给流体管道用的那条：
 * {@code BracketBlockEntityRenderer} 只在 {@code PIPE}/{@code SHAFT}/{@code COGWHEEL} 三种方块的
 * {@code PipeAttachmentModel} 里被调用，cable 是第三方方块、模型是普通 multipart json，
 * 所以要在 {@code ModelEvent.ModifyBakingResult} 把它的每个状态模型包一层
 * {@link PipeAttachmentModel#withAO(BakedModel)}（带 AO，与 Create 管道同观感）。</p>
 *
 * <p>枚举用的是 {@link ModelSwapper#getAllBlockStateModelLocations}：cable 有 12 个
 * {@code BooleanProperty}（6 连接 + 6 禁用）= 4096 状态，每个状态一个 {@code ModelResourceLocation}
 * （{@code BlockModelShaper#stateToModelLocation(ResourceLocation, BlockState)} 会把全部属性写进
 * variant 串），而 {@code ModifyBakingResult} 的 map 就是按这套 key 交给
 * {@code BlockModelShaper#rebuildCache} 的——少包一个状态，那个状态就看不到支架。</p>
 *
 * <p>cable 的 blockstate 是 {@code multipart}：{@code BlockStateModelLoader} 会给每个状态都发一条
 * {@code discoveredModelOutput}，但同一组（{@code ModelGroupKey} 只含属性表、不含取值）只烘焙出
 * <b>一个</b> {@code BakedModel} 实例，4096 个 key 各存一份引用。所以这里每个 key 都会包一层
 * （4096 个薄包装，和加压管道的 256 个同量级，每个只是把渲染委托给同一个原始模型）。</p>
 *
 * <p>防重复：{@code original instanceof PipeAttachmentModel} 时跳过。正常烘焙里不会命中，
 * 但资源重载二次派发、或别的 mod 已经给 cable 包过时，能避免层层套娃 / 抢别人的包装。</p>
 */
public final class CableBracketClient {

    private static final ResourceLocation CABLE_ID = ResourceLocation.fromNamespaceAndPath("createpropulsion", "cable");

    private CableBracketClient() {
    }

    /** 由 {@code DimBlendBlocks} 在客户端、Create + Create Propulsion 同时在场时调用一次。 */
    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(CableBracketClient::onModifyBakingResult);
    }

    private static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        Block cable = BuiltInRegistries.BLOCK.getOptional(CABLE_ID).orElse(null);
        if (cable == null) {
            return;
        }
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        int wrapped = 0;
        int missing = 0;
        for (ModelResourceLocation location : ModelSwapper.getAllBlockStateModelLocations(cable)) {
            BakedModel original = models.get(location);
            if (original == null) {
                missing++;
                continue;
            }
            if (original instanceof PipeAttachmentModel) {
                continue;
            }
            models.put(location, PipeAttachmentModel.withAO(original));
            wrapped++;
        }
        // 一条汇总，绝不逐状态打日志（4096 条会淹掉 latest.log）
        if (wrapped == 0) {
            DimBlendBlocks.LOGGER.warn(
                    "createpropulsion:cable bracket models not wrapped (no baked model matched; {} state locations absent)",
                    missing);
        } else {
            DimBlendBlocks.LOGGER.info(
                    "Wrapped {} createpropulsion:cable state models for brackets ({} state locations absent)",
                    wrapped, missing);
        }
    }
}
