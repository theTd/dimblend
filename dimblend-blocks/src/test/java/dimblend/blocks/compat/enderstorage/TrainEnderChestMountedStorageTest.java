package dimblend.blocks.compat.enderstorage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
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
    void preservesSourceSableAcrossMountSaveAndReload() {
        var codec = TrainEnderChestMountedStorage.ChestData.CODEC.codec();
        var source = UUID.randomUUID();
        var data = new TrainEnderChestMountedStorage.ChestData(new Frequency(), 1, Optional.of(source),
                TrainChestStatus.CHANNEL_SPLIT.id());
        var saved = codec.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        assertEquals(data, codec.parse(NbtOps.INSTANCE, saved).getOrThrow());
    }

    @Test
    void stripsOwnerSoMountedStorageAlwaysUsesThePublicChannel() {
        Frequency legacy = frequency(UUID.randomUUID(), "First");
        var chest = new TrainEnderChestMountedStorage.ChestData(legacy, 3);
        var codec = TrainEnderChestMountedStorage.ChestData.CODEC.codec();

        CompoundTag saved = (CompoundTag) codec.encodeStart(NbtOps.INSTANCE, chest).getOrThrow();
        assertFalse(saved.getCompound("chest_frequency").contains("owner"),
                "an owner must never be persisted for a train ender chest");
        assertFalse(saved.getCompound("chest_frequency").contains("owner_name"));
        var restored = codec.parse(NbtOps.INSTANCE, saved).getOrThrow();

        Frequency expected = new Frequency(EnumColour.RED, EnumColour.BLUE, EnumColour.WHITE);
        assertEquals(expected, chest.frequency(), "the constructor normalizes to the public channel");
        assertEquals(expected, restored.frequency());
        assertTrue(restored.frequency().owner().isEmpty());
        assertTrue(restored.frequency().ownerName().isEmpty());
        assertEquals(3, restored.rotation());
        // EnderStorageManager builds its channel key from Frequency.toString(); owner-less only.
        assertEquals(expected.toString(), restored.frequency().toString());
        assertEquals(expected, TrainEnderChestBlockEntity.publicFrequency(legacy));
    }

    @Test
    void stripsLegacyOwnerWhenDecodingMountedNbt() {
        var codec = TrainEnderChestMountedStorage.ChestData.CODEC.codec();
        Frequency legacy = frequency(UUID.randomUUID(), "Legacy");
        CompoundTag frequencyTag =
                (CompoundTag) Frequency.CODEC.encodeStart(NbtOps.INSTANCE, legacy).getOrThrow();
        assertTrue(frequencyTag.contains("owner"), "fixture must actually carry a legacy owner");
        CompoundTag saved = new CompoundTag();
        saved.put("chest_frequency", frequencyTag);
        saved.putInt("rotation", 2);

        var restored = codec.parse(NbtOps.INSTANCE, saved).getOrThrow();
        assertEquals(new Frequency(EnumColour.RED, EnumColour.BLUE, EnumColour.WHITE), restored.frequency());
        assertTrue(restored.frequency().owner().isEmpty());
        assertTrue(restored.frequency().ownerName().isEmpty());
        assertEquals(2, restored.rotation());
        assertTrue(restored.source().isEmpty());
        assertEquals(TrainChestStatus.UNAVAILABLE_POSITION.id(), restored.renderStatus());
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
        assertTrue(restored.source().isEmpty());
        assertEquals(TrainChestStatus.UNAVAILABLE_POSITION.id(), restored.renderStatus());
        assertTrue(restored.frequency().owner().isEmpty());
    }

    @Test
    void publicFrequencyStripsCompleteAndHalfCompleteOwnersOnly() {
        Frequency publicFreq = new Frequency(EnumColour.RED, EnumColour.BLUE, EnumColour.WHITE);
        assertSame(publicFreq, TrainEnderChestBlockEntity.publicFrequency(publicFreq),
                "an already public frequency is returned untouched");

        Frequency legacy = frequency(UUID.randomUUID(), "Legacy");
        Frequency normalized = TrainEnderChestBlockEntity.publicFrequency(legacy);
        assertEquals(publicFreq, normalized);
        assertTrue(normalized.owner().isEmpty());
        assertTrue(normalized.ownerName().isEmpty());

        // A half-complete legacy frequency (uuid without name, or name without uuid) is stripped too.
        Frequency uuidOnly = new Frequency(EnumColour.RED, EnumColour.BLUE, EnumColour.WHITE,
                Optional.of(UUID.randomUUID()), Optional.empty());
        assertEquals(publicFreq, TrainEnderChestBlockEntity.publicFrequency(uuidOnly));
        Frequency nameOnly = new Frequency(EnumColour.RED, EnumColour.BLUE, EnumColour.WHITE,
                Optional.empty(), Optional.of(Component.literal("Legacy")));
        assertEquals(publicFreq, TrainEnderChestBlockEntity.publicFrequency(nameOnly));
    }

    private static Frequency frequency(UUID owner, String ownerName) {
        return new Frequency(EnumColour.RED, EnumColour.BLUE, EnumColour.WHITE,
                Optional.of(owner), Optional.of(Component.literal(ownerName)));
    }
}