package dimblend.blocks.power.client;

import dimblend.blocks.DimBlendBlocks;
import dimblend.blocks.power.PowerCompat;
import dimblend.blocks.power.client.isotope.IsotopeGeneratorHumClient;
import dimblend.blocks.power.client.isotope.IsotopeGeneratorPreviewClient;
import dimblend.blocks.power.client.isotope.IsotopeGeneratorRenderer;
import dimblend.blocks.power.client.solar.SolarPanelCT;
import dimblend.blocks.power.isotope.IsotopeGenerators;
import dimblend.blocks.power.solar.SolarPanels;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.sound.SoundEngineLoadEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Map;

/**
 * 发电板块的客户端接入点（常驻，不依赖 Create 注册）：
 * <ul>
 *   <li>MOD 总线：{@code EntityRenderersEvent.RegisterRenderers} 注册同位素发电机 BER
 *       （BER 用 catnip {@code CachedBuffers} / flywheel {@code PartialModel}，随 Create 生态提供，
 *       故仅在 Create 在场时注册）；{@code ModelEvent.ModifyBakingResult} 给光伏发电板顶面包 CTModel
 *       （仅 Create 在场）；{@code SoundEngineLoadEvent} 作废嗡鸣缓存；</li>
 *   <li>NEOFORGE 总线：{@code ClientTickEvent.Post} 驱动嗡鸣扫描与放置预览；
 *       {@code ClientPlayerNetworkEvent.LoggingOut} 清空嗡鸣缓存。</li>
 * </ul>
 *
 * <p>本类自身不 import Create / catnip 类型；Create 相关调用分别收在 {@code SolarPanelCT} 与
 * {@code IsotopeGeneratorRenderer} 里，通过 {@link PowerCompat#createLoaded()} 守卫后触达。</p>
 */
public final class PowerClient {
    private PowerClient() {
    }

    public static void register(IEventBus modEventBus) {
        if (PowerCompat.createLoaded()) {
            // 必须在模组构造期主线程提前触发类初始化：
            // 1) IsotopeGeneratorRenderer 内的 8 个 Flywheel PartialModel 必须在 ModelEvent.RegisterAdditional
            //    之前登记到 PartialModel.ALL（仅传 IsotopeGeneratorRenderer::new 方法引用不会触发 <clinit>）；
            // 2) SolarPanelCT.TOP 在主线程提前登记 Catnip StitchedSprite，避开 ModelEvent.ModifyBakingResult
            //    异步烘焙线程对非线程安全 StitchedSprite.ALL 的竞争。
            IsotopeGeneratorRenderer.init();
            SolarPanelCT.init();
        }
        modEventBus.addListener(PowerClient::onRegisterRenderers);
        modEventBus.addListener(PowerClient::onModifyBakingResult);
        modEventBus.addListener(PowerClient::onSoundEngineLoad);
        NeoForge.EVENT_BUS.addListener(PowerClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(PowerClient::onLoggingOut);
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        if (!PowerCompat.createLoaded()) {
            // BER 依赖 catnip/flywheel 渲染工具（Create 生态），缺失时不注册避免类解析失败。
            return;
        }
        event.registerBlockEntityRenderer(IsotopeGenerators.BLOCK_ENTITY.get(), IsotopeGeneratorRenderer::new);
    }

    private static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        if (!PowerCompat.createLoaded()) {
            return;
        }
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        int wrapped = SolarPanelCT.wrapModels(models, SolarPanels.SOLAR_PANEL.get());
        if (wrapped == 0) {
            DimBlendBlocks.LOGGER.warn("No baked model to wrap for solar panel, its top connected texture will not render");
        }
    }

    private static void onSoundEngineLoad(SoundEngineLoadEvent event) {
        IsotopeGeneratorHumClient.onSoundEngineLoad();
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        IsotopeGeneratorHumClient.tick(event);
        IsotopeGeneratorPreviewClient.tick();
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        IsotopeGeneratorHumClient.reset();
    }
}