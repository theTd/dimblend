package dimblend.mixin;

import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(BiomeSource.class)
public interface BiomeSourceCacheAccessor {
    @Mutable
    @Accessor("possibleBiomes")
    void dimblend$setPossibleBiomes(Supplier<Set<Holder<Biome>>> supplier);

    @Invoker("collectPossibleBiomes")
    Stream<Holder<Biome>> dimblend$collectPossibleBiomes();
}
