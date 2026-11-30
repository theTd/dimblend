package dimblend.radio.net;

import dimblend.radio.DimBlendRadio;
import dimblend.radio.audio.TrackDuration;
import dimblend.radio.server.RadioSync;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S 曲库 hello：客户端把本地 {@code dimblend_radio/<station>/} 的（hash → 时长秒）
 * 上报给服务端。只有受信任的主机或管理员可以用它提供曲库。
 */
public record RadioHelloPayload(Map<Integer, Map<String, Double>> stations) implements CustomPacketPayload {
    public static final int MAX_STATIONS = 64;
    public static final int MAX_TRACKS_PER_STATION = 512;
    public static final int MAX_TOTAL_TRACKS = 4096;
    public static final int MAX_HASH_LENGTH = 128;
    public static final double MAX_DURATION_SECONDS = TrackDuration.MAX_SECONDS;

    public static final Type<RadioHelloPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlendRadio.MODID, "radio_hello"));

    public static final StreamCodec<ByteBuf, RadioHelloPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public RadioHelloPayload decode(ByteBuf buf) {
            FriendlyByteBuf friendly = new FriendlyByteBuf(buf);
            int stationCount = readCount(friendly, MAX_STATIONS, "stations");
            Map<Integer, Map<String, Double>> stations = new HashMap<>();
            int remaining = MAX_TOTAL_TRACKS;
            for (int i = 0; i < stationCount; i++) {
                // Station IDs are VarInts in protocol 2.
                int station = friendly.readVarInt();
                int trackCount = readCount(friendly, Math.min(MAX_TRACKS_PER_STATION, remaining), "tracks");
                remaining -= trackCount;
                Map<String, Double> tracks = new HashMap<>();
                for (int j = 0; j < trackCount; j++) {
                    String hash = friendly.readUtf(MAX_HASH_LENGTH);
                    double duration = friendly.readDouble();
                    if (!Double.isFinite(duration) || duration < 0 || duration > MAX_DURATION_SECONDS) {
                        throw new DecoderException("Invalid radio track duration: " + duration);
                    }
                    if (tracks.putIfAbsent(hash, duration) != null) {
                        throw new DecoderException("Duplicate radio track hash");
                    }
                }
                if (stations.putIfAbsent(station, Map.copyOf(tracks)) != null) {
                    throw new DecoderException("Duplicate radio station");
                }
            }
            return new RadioHelloPayload(Map.copyOf(stations));
        }

        @Override
        public void encode(ByteBuf buf, RadioHelloPayload value) {
            FriendlyByteBuf friendly = new FriendlyByteBuf(buf);
            friendly.writeVarInt(value.stations().size());
            for (var entry : value.stations().entrySet()) {
                friendly.writeVarInt(entry.getKey());
                friendly.writeVarInt(entry.getValue().size());
                for (var track : entry.getValue().entrySet()) {
                    friendly.writeUtf(track.getKey(), MAX_HASH_LENGTH);
                    friendly.writeDouble(track.getValue());
                }
            }
        }
    };

    private static int readCount(FriendlyByteBuf buf, int max, String label) {
        int count = buf.readVarInt();
        if (count < 0 || count > max) {
            throw new DecoderException("Invalid radio hello " + label + " count: " + count);
        }
        return count;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(RadioHelloPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                RadioSync.onHello(player, payload);
            }
        });
    }
}
