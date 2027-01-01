package dimblend.experience.exploration;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 持久化记录本存档是否已首次击败末影龙（主世界 {@code DimensionDataStorage}）：
 * 用于「首次杀死末影龙后跳过远行限制首次 -25%」以及同步解锁指南卡片「远行限制II」。
 */
public final class DragonSlainSavedData extends SavedData {

    private static final String DATA_NAME = "dimblend_ender_dragon_slain";
    private static final String TAG_SLAIN = "EnderDragonSlain";

    private boolean slain;

    public DragonSlainSavedData() {
    }

    public static DragonSlainSavedData get(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        return overworld.getDataStorage().computeIfAbsent(
                new Factory<>(DragonSlainSavedData::new, DragonSlainSavedData::load, null),
                DATA_NAME);
    }

    public static boolean isSlain(MinecraftServer server) {
        return server != null && get(server).slain;
    }

    /** 标记首杀；返回本次是否由 false 变为 true。 */
    public static boolean markSlain(MinecraftServer server) {
        if (server == null) {
            return false;
        }
        DragonSlainSavedData data = get(server);
        if (data.slain) {
            return false;
        }
        data.slain = true;
        data.setDirty();
        return true;
    }

    public boolean isSlain() {
        return slain;
    }

    private static DragonSlainSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        DragonSlainSavedData data = new DragonSlainSavedData();
        data.slain = tag.getBoolean(TAG_SLAIN);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean(TAG_SLAIN, slain);
        return tag;
    }
}
