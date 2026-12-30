package dimblend.blocks.compat.rail;

import java.util.function.BiFunction;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;

/** Client hooks for applying a network snapshot and looking up a tube's displayed fluid or climate status. */
public final class TrainTubeClientBridge {
    private record Hooks(Consumer<TrainTubeLinksPayload> receiver,
            BiFunction<ResourceKey<Level>, BlockEntity, FluidStack> fluidLookup,
            BiFunction<ResourceKey<Level>, BlockEntity, TrainTubeClimateStatus> climateLookup) {
    }

    private static volatile Hooks hooks = new Hooks(
            payload -> {},
            (dimension, blockEntity) -> null,
            (dimension, blockEntity) -> null);

    private TrainTubeClientBridge() {
    }

    public static void install(Consumer<TrainTubeLinksPayload> receiver,
            BiFunction<ResourceKey<Level>, BlockEntity, FluidStack> fluidLookup) {
        install(receiver, fluidLookup, (dimension, blockEntity) -> null);
    }

    public static void install(Consumer<TrainTubeLinksPayload> receiver,
            BiFunction<ResourceKey<Level>, BlockEntity, FluidStack> fluidLookup,
            BiFunction<ResourceKey<Level>, BlockEntity, TrainTubeClimateStatus> climateLookup) {
        hooks = new Hooks(receiver, fluidLookup, climateLookup);
    }

    static void receive(TrainTubeLinksPayload payload) {
        hooks.receiver().accept(payload);
    }

    @Nullable
    static FluidStack fluidFor(ResourceKey<Level> dimension, BlockEntity blockEntity) {
        return hooks.fluidLookup().apply(dimension, blockEntity);
    }

    @Nullable
    static TrainTubeClimateStatus climateFor(ResourceKey<Level> dimension, BlockEntity blockEntity) {
        return hooks.climateLookup().apply(dimension, blockEntity);
    }
}
