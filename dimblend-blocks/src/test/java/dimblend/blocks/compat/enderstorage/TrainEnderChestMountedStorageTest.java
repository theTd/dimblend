package dimblend.blocks.compat.enderstorage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import codechicken.enderstorage.api.Frequency;
import codechicken.lib.colour.EnumColour;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.neoforged.fml.loading.LoadingModList;

class TrainEnderChestMountedStorageTest {
    @BeforeAll
    static void bootstrap() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void roundTripsColorsAndOwnerAcrossMountStorageReload() {
        Frequency first = frequency(UUID.randomUUID(), "First");
        Frequency second = frequency(UUID.randomUUID(), "First");
        var privateChest = new TrainEnderChestMountedStorage.ChestData(first, 3);
        var otherChest = new TrainEnderChestMountedStorage.ChestData(second, 1);
        var codec = TrainEnderChestMountedStorage.ChestData.CODEC.codec();

        CompoundTag saved = (CompoundTag) codec.encodeStart(NbtOps.INSTANCE, privateChest).getOrThrow();
        assertTrue(saved.getCompound("chest_frequency").contains("owner"));
        var restored = codec.parse(NbtOps.INSTANCE, saved).getOrThrow();
        var otherRestored = codec.parse(NbtOps.INSTANCE,
                codec.encodeStart(NbtOps.INSTANCE, otherChest).getOrThrow()).getOrThrow();

        assertEquals(privateChest, restored);
        assertEquals(first.owner(), restored.frequency().owner());
        // EnderStorageManager builds its channel key from Frequency.toString() plus storage type.
        assertEquals(first.toString(), restored.frequency().toString());
        assertEquals(first.toString(), frequency(first.owner().orElseThrow(), "Renamed").toString());
        assertNotEquals(restored.frequency().toString(), otherRestored.frequency().toString());
    }

    @Test
    void readsExistingPublicFrequencyWithoutOwner() {
        var codec = TrainEnderChestMountedStorage.ChestData.CODEC.codec();
        CompoundTag saved = new CompoundTag();
        CompoundTag colors = new CompoundTag();
        colors.putString("left", "red");
        colors.putString("middle", "blue");
        colors.putString("right", "white");
        saved.put("chest_frequency", colors);
        saved.putInt("rotation", 2);

        var restored = codec.parse(NbtOps.INSTANCE, saved).getOrThrow();
        assertEquals(new Frequency(EnumColour.RED, EnumColour.BLUE, EnumColour.WHITE), restored.frequency());
        assertEquals(2, restored.rotation());
        assertTrue(restored.frequency().owner().isEmpty());
    }

    private static Frequency frequency(UUID owner, String ownerName) {
        return new Frequency(EnumColour.RED, EnumColour.BLUE, EnumColour.WHITE,
                Optional.of(owner), Optional.of(Component.literal(ownerName)));
    }
}
