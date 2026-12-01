package dimblend.coop;

import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

final class CoopSpawnData extends SavedData {
    private static final String DATA_ID = "dimblend_coop_spawn";
    private static final String FIRST_ENTRANT = "firstEntrantUuid";
    private static final Factory<CoopSpawnData> FACTORY = new Factory<>(CoopSpawnData::new,
            (tag, registries) -> load(tag), null);

    @Nullable
    private UUID firstEntrantUuid;

    static CoopSpawnData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    static CoopSpawnData load(CompoundTag tag) {
        CoopSpawnData data = new CoopSpawnData();
        if (tag.hasUUID(FIRST_ENTRANT)) {
            data.firstEntrantUuid = tag.getUUID(FIRST_ENTRANT);
        }
        return data;
    }

    boolean recordFirstEntrant(UUID playerId) {
        if (firstEntrantUuid != null) {
            return false;
        }
        firstEntrantUuid = playerId;
        setDirty();
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (firstEntrantUuid != null) {
            tag.putUUID(FIRST_ENTRANT, firstEntrantUuid);
        }
        return tag;
    }
}
