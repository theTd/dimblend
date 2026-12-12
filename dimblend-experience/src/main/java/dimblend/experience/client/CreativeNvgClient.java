package dimblend.experience.client;

import dimblend.experience.item.creative.CreativeNvgItems;
import net.mcreator.hardcorenvg.client.renderer.WhiteNvgRenderer;
import top.theillusivec4.curios.api.client.CuriosRendererRegistry;

/**
 * 创造模式白色夜视仪的客户端接线：只做一件事——把 hardcore_nvg 的穿戴渲染器挂到我们的物品上。
 *
 * <p>{@link WhiteNvgRenderer} 里 {@code maxDamage == damage + 1 ? depleted.png : white_texture.png}，
 * 而创造版 {@code maxDamage == 0}（无耐久）使该条件恒假，所以整块渲染器可以原样复用，
 * 本仓零渲染代码、零贴图复制（hardcore_nvg 是 All Rights Reserved）。</p>
 *
 * <p><b>双端隔离</b>：{@code curios} 与 {@code hardcore_nvg} 的客户端类型只允许出现在本类。
 * 唯一的调用点 {@code DimBlendClient#onClientSetup} 用 {@code ModList} 三重门控（curios 在场、
 * hardcore_nvg 在场、物品已注册）后再 {@code enqueueWork} 到本类的方法引用上；
 * 条件不成立时方法引用不会被链接，本类也就不会被加载。</p>
 */
public final class CreativeNvgClient {

    /** {@code FMLClientSetupEvent#enqueueWork} 里调用；模型烘焙需要客户端主线程。 */
    public static void registerRenderer() {
        if (CreativeNvgItems.CREATIVE_WHITE_NVG == null) {
            return;
        }
        CuriosRendererRegistry.register(CreativeNvgItems.CREATIVE_WHITE_NVG.get(), WhiteNvgRenderer::new);
    }

    private CreativeNvgClient() {
    }
}
