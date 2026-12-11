package dimblend.experience.mixin.advancement;

import com.google.gson.JsonElement;
import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.DblRootJsonFallback;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.ServerAdvancementManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在成就 JSON 解析之前修一次 {@code dbl/root} 的图标，避免 Railways 缺席的最小运行环境里
 * 解析失败把整棵树（连带 tab）一起丢掉。见 {@link DblRootJsonFallback}。
 */
@Mixin(ServerAdvancementManager.class)
public abstract class ServerAdvancementManagerDblMixin {

    @Inject(
            method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;"
                    + "Lnet/minecraft/util/profiling/ProfilerFiller;)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private void dimblend$patchRootIcon(Map<ResourceLocation, JsonElement> advancements,
                                        ResourceManager resourceManager, ProfilerFiller profiler,
                                        CallbackInfo ci) {
        JsonElement root = advancements.get(DblAdvancements.ROOT_ID);
        if (root != null) {
            DblRootJsonFallback.patchRootIconIfMissing(DblAdvancements.ROOT_ID, root);
        }
    }
}
