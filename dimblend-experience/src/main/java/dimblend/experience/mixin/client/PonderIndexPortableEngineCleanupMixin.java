package dimblend.experience.mixin.client;

import net.createmod.ponder.foundation.PonderIndex;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 移除 simulated 自带的旧「便携式引擎」思索幕（{@code simulated:portable_engine}，其 text_3
 * 写着「燃料可以通过自动化方式输入」）。2026-12-28 起便携式引擎被禁掉全部自动化 I/O，
 * 这句已与实机行为相反，且 simulated 的 Ponder 插件按 modid 排在本模组之后注册，
 * 无法在本模组的 {@code registerScenes} 里提前删——故在所有插件注册完（{@code registerAll}
 * 末尾）统一摘掉该幕；替代画面就是本模组自己的 {@code engine/portable_engine_limit}
 * （含第 4 句「只能手动取放燃料」）。仅模拟在场时应用（见 DimBlendMixinPlugin）。
 */
@Mixin(PonderIndex.class)
public abstract class PonderIndexPortableEngineCleanupMixin {

    @Inject(method = "registerAll()V", at = @At("TAIL"), require = 1, allow = 1)
    private static void dimblend$dropStalePortableEngineScene(CallbackInfo ci) {
        ResourceLocation stale = ResourceLocation.fromNamespaceAndPath("simulated", "portable_engine");
        PonderIndex.getSceneAccess().getRegisteredEntries().removeIf(entry ->
                entry.getValue().getSchematicLocation().equals(stale));
    }
}