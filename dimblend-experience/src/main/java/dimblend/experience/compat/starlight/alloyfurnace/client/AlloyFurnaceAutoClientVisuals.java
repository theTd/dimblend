package dimblend.experience.compat.starlight.alloyfurnace.client;

import dimblend.experience.DimBlend;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/**
 * 合金炉自动模式停机冷却期间使用的冰蓝贴图常量（非 mixin 客户端辅助类）。
 * 贴图资源位于 {@code assets/dimblend_experience/textures/...}，均由 ES 原贴图仅把暖色像素改冰蓝得到。
 */
public final class AlloyFurnaceAutoClientVisuals {

    /** UI 左下角燃料条的冰蓝版本（14×14 GUI sprite，像素布局与 ES {@code screen/alloy_furnace/lit_progress} 一致）。 */
    public static final ResourceLocation BLUE_LIT_PROGRESS_SPRITE =
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "screen/alloy_furnace/lit_progress_blue");

    /** BER 停机冷却冰蓝火焰三帧（对应 ES 的 {@code alloy_furnace_lit_0/1/2.png}）。 */
    public static final List<ResourceLocation> BLUE_LIT_TEXTURES = List.of(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID,
                    "textures/entity/alloy_furnace/alloy_furnace_lit_blue_0.png"),
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID,
                    "textures/entity/alloy_furnace/alloy_furnace_lit_blue_1.png"),
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID,
                    "textures/entity/alloy_furnace/alloy_furnace_lit_blue_2.png"));

    private AlloyFurnaceAutoClientVisuals() {
    }

    /** 与 ES 原版相同的帧选择公式：{@code (clientAnimationTicks / 2) % 帧数}（负值按模归正）。 */
    public static ResourceLocation blueLitTexture(int clientAnimationTicks) {
        return BLUE_LIT_TEXTURES.get(Math.floorMod(clientAnimationTicks / 2, BLUE_LIT_TEXTURES.size()));
    }
}