package dimblend.asyncsave.mixin;

import dimblend.asyncsave.AsyncSaveQueue;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.WorldData;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * level.dat 异步写：主线程照旧调 WorldData.createTag 生成快照（读活的游戏状态，不能离开
 * 服务器线程）。后台线程使用原版的临时文件、NBT 压缩和备份替换流程，写入失败由队列记录。
 */
@Mixin(targets = "net.minecraft.world.level.storage.LevelStorageSource$LevelStorageAccess")
public abstract class LevelStorageAccessMixin {
    @Inject(
        method = "saveDataTag(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/storage/WorldData;Lnet/minecraft/nbt/CompoundTag;)V",
        at = @At("HEAD"),
        cancellable = true, require = 1, allow = 1
    )
    private void dimblend_asyncsave$asyncSaveDataTag(RegistryAccess registryAccess, WorldData worldData, CompoundTag playerTag, CallbackInfo ci) {
        if (!AsyncSaveQueue.shouldRunAsync()) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.put("Data", worldData.createTag(registryAccess, playerTag));
        // NeoForge patch 会在 saveLevelData 前往 level.dat 根写入 fml.LoadingModList，
        // 供下次进档做 mod 版本差异检测（ModMismatchEvent）；异步路径必须补齐，否则常态
        // 自动存档写出的 level.dat 始终缺这一段。
        CommonHooks.writeAdditionalLevelSaveData(worldData, tag);
        LevelStorageSource.LevelStorageAccess storage = (LevelStorageSource.LevelStorageAccess) (Object) this;
        AsyncSaveQueue.submitNbt(storage.getLevelPath(LevelResource.LEVEL_DATA_FILE),
                storage.getLevelPath(LevelResource.OLD_LEVEL_DATA_FILE), "level", tag);
        ci.cancel();
    }
}
