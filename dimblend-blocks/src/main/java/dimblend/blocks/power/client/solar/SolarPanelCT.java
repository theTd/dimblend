package dimblend.blocks.power.client.solar;

import java.util.Map;

import com.simibubi.create.foundation.block.connected.AllCTTypes;
import com.simibubi.create.foundation.block.connected.CTModel;
import com.simibubi.create.foundation.block.connected.CTSpriteShiftEntry;
import com.simibubi.create.foundation.block.connected.CTSpriteShifter;
import com.simibubi.create.foundation.model.ModelSwapper;

import dimblend.blocks.DimBlendBlocks;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

/**
 * 光伏发电板顶面的 Create 连通纹理（CT）接入（只在 Create 在场且客户端时由
 * {@code PowerClient} 触达，类体硬引用 Create 类型）。
 *
 * <p>贴图由美术资源提供：{@code block/solar_panel_top}（单块）与
 * {@code block/solar_panel_top_connected}（连接图集）；Connect 行为见 {@link SolarPanelCTBehaviour}。</p>
 */
public final class SolarPanelCT {
    /** 顶面连通贴图切换句柄（OMNIDIRECTIONAL 8×8 / 47 瓦片连接图集）。 */
    public static final CTSpriteShiftEntry TOP = CTSpriteShifter.getCT(AllCTTypes.OMNIDIRECTIONAL,
            id("block/solar_panel_top"), id("block/solar_panel_top_connected"));

    /** 显式触发 {@code <clinit>}，在主线程图集拼接前登记 {@link #TOP}，避开异步烘焙竞态。 */
    public static void init() {
    }

    private SolarPanelCT() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, path);
    }

    /**
     * 把方块的每个 blockstate 烘焙模型包一层 {@link CTModel}；返回成功包装的模型数
     * （0 表示模型未烘焙/位置不对，调用方记一条告警）。
     */
    public static int wrapModels(Map<ModelResourceLocation, BakedModel> models, Block block) {
        SolarPanelCTBehaviour behaviour = new SolarPanelCTBehaviour();
        int wrapped = 0;
        for (ModelResourceLocation location : ModelSwapper.getAllBlockStateModelLocations(block)) {
            BakedModel original = models.get(location);
            if (original == null) {
                continue;
            }
            models.put(location, new CTModel(original, behaviour));
            wrapped++;
        }
        return wrapped;
    }
}