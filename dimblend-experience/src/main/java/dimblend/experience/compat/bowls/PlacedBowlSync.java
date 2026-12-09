package dimblend.experience.compat.bowls;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

public final class PlacedBowlSync {
    private static final Map<Level, Map<ChunkPos, Map<BlockPos, ResourceLocation>>> CLIENT = new WeakHashMap<>();

    private PlacedBowlSync() {}

    public static void register(IEventBus bus) {
        bus.addListener(PlacedBowlSync::registerPayload);
        NeoForge.EVENT_BUS.addListener(PlacedBowlSync::sendWatchedChunk);
        NeoForge.EVENT_BUS.addListener(PlacedBowlSync::unloadChunk);
    }

    private static void registerPayload(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(ChunkBowls.TYPE, ChunkBowls.CODEC, (message, context) -> {
            Level level = context.player().level();
            if (level.dimension().location().equals(message.dimension())) {
                Map<ChunkPos, Map<BlockPos, ResourceLocation>> chunks =
                        CLIENT.computeIfAbsent(level, unused -> new HashMap<>());
                if (message.bowls().isEmpty()) {
                    chunks.remove(message.chunk());
                } else {
                    chunks.put(message.chunk(), message.bowls());
                }
            }
        });
    }

    private static void sendWatchedChunk(ChunkWatchEvent.Sent event) {
        ChunkBowls message = snapshot(event.getLevel(), event.getPos());
        if (!message.bowls().isEmpty()) {
            PacketDistributor.sendToPlayer(event.getPlayer(), message);
        }
    }

    private static void unloadChunk(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof Level level && level.isClientSide()) {
            Map<ChunkPos, Map<BlockPos, ResourceLocation>> chunks = CLIENT.get(level);
            if (chunks != null) {
                chunks.remove(event.getChunk().getPos());
            }
        }
    }

    static void changed(ServerLevel level, BlockPos pos) {
        ChunkPos chunk = new ChunkPos(pos);
        PacketDistributor.sendToPlayersTrackingChunk(level, chunk, snapshot(level, chunk));
    }

    static boolean isCeramic(Level level, BlockPos pos, ResourceLocation id) {
        return id.equals(CLIENT.getOrDefault(level, Map.of())
                .getOrDefault(new ChunkPos(pos), Map.of()).get(pos));
    }

    private static ChunkBowls snapshot(ServerLevel level, ChunkPos pos) {
        return new ChunkBowls(level.dimension().location(), pos, PlacedBowlData.get(level).chunk(pos));
    }

    private record ChunkBowls(ResourceLocation dimension, ChunkPos chunk, Map<BlockPos, ResourceLocation> bowls)
            implements CustomPacketPayload {
        private static final Type<ChunkBowls> TYPE = new Type<>(
                ResourceLocation.parse("dimblend_experience:placed_bowls"));
        private static final StreamCodec<RegistryFriendlyByteBuf, ChunkBowls> CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, ChunkBowls::dimension,
                ByteBufCodecs.VAR_LONG.map(ChunkPos::new, ChunkPos::toLong), ChunkBowls::chunk,
                ByteBufCodecs.map(HashMap::new, BlockPos.STREAM_CODEC, ResourceLocation.STREAM_CODEC),
                ChunkBowls::bowls,
                ChunkBowls::new);

        @Override
        public Type<ChunkBowls> type() {
            return TYPE;
        }
    }
}
