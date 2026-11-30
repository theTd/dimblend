package dimblend.asyncsave;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldOptions;
import org.junit.jupiter.api.Test;

class WorldGenSettingsTagCacheTest {
    @Test
    void isolatesWorldsWithTheSameSeedAndSharedOptions() {
        var options = new WorldOptions(42, true, false);
        var firstStems = dimensions();
        var first = new RegistryAccess.ImmutableRegistryAccess(List.of(firstStems));
        var second = new RegistryAccess.ImmutableRegistryAccess(List.of(dimensions()));
        var third = new RegistryAccess.ImmutableRegistryAccess(List.of(firstStems));
        var sameSeed = new WorldOptions(42, true, false);

        assertEquals("first", encode(options, first, "first").getString("world"));
        assertEquals("second", encode(options, second, "second").getString("world"));
        assertEquals("first again", encode(options, first, "first again").getString("world"));
        assertEquals("third", encode(options, third, "third").getString("world"));
        assertEquals("same seed", encode(sameSeed, third, "same seed").getString("world"));
    }

    @Test
    void cacheKeepsAnIndependentDeepCopyOfMissAndHitResults() {
        var options = new WorldOptions(42, true, false);
        var registries = new RegistryAccess.ImmutableRegistryAccess(List.of(dimensions()));
        var initial = encode(options, registries, "original");
        initial.getCompound("settings").putInt("value", 7);

        CompoundTag firstHit = WorldGenSettingsTagCache.<CompoundTag>encode(options, registries,
                () -> fail("the first cache hit invoked the encoder")).getOrThrow();
        assertEquals(1, firstHit.getCompound("settings").getInt("value"));
        firstHit.getCompound("settings").putInt("value", 9);

        CompoundTag secondHit = WorldGenSettingsTagCache.<CompoundTag>encode(options, registries,
                () -> fail("the second cache hit invoked the encoder")).getOrThrow();
        assertEquals(1, secondHit.getCompound("settings").getInt("value"));
    }

    private static MappedRegistry<LevelStem> dimensions() {
        return new MappedRegistry<>(Registries.LEVEL_STEM, Lifecycle.stable());
    }

    private static CompoundTag encode(WorldOptions options, RegistryAccess access, String world) {
        return WorldGenSettingsTagCache.encode(options, access, () -> {
            var tag = new CompoundTag();
            var settings = new CompoundTag();
            settings.putInt("value", 1);
            tag.putString("world", world);
            tag.put("settings", settings);
            return DataResult.success(tag);
        }).getOrThrow();
    }
}
