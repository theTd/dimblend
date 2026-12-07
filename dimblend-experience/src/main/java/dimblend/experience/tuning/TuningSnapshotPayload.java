package dimblend.experience.tuning;

import dimblend.experience.DimBlend;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Authoritative tuning values. {@code requestId} is the batch request this snapshot answers:
 * {@code 0} means "unsolicited broadcast" (login, external config reload, another player's
 * commit), and a client only treats an acknowledgement and draft clearing as valid when the id
 * matches the batch it is still waiting for.
 */
public record TuningSnapshotPayload(boolean open, boolean editable, long availableMask,
                                    List<Double> values, String acknowledged, String message,
                                    int requestId) implements CustomPacketPayload {
    public static final Type<TuningSnapshotPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "tuning_snapshot"));
    public static final StreamCodec<FriendlyByteBuf, TuningSnapshotPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeBoolean(payload.open);
                buffer.writeBoolean(payload.editable);
                buffer.writeLong(payload.availableMask);
                for (double value : payload.values) {
                    buffer.writeDouble(value);
                }
                buffer.writeUtf(payload.acknowledged, TuningOption.MAX_ID_LENGTH);
                buffer.writeUtf(payload.message, 64);
                buffer.writeVarInt(payload.requestId);
            }, buffer -> {
                boolean open = buffer.readBoolean();
                boolean editable = buffer.readBoolean();
                long availableMask = buffer.readLong();
                List<Double> values = new ArrayList<>();
                for (TuningOption option : TuningOption.values()) {
                    values.add(buffer.readDouble());
                }
                String acknowledged = buffer.readUtf(TuningOption.MAX_ID_LENGTH);
                String message = buffer.readUtf(64);
                return new TuningSnapshotPayload(open, editable, availableMask, List.copyOf(values),
                        acknowledged, message, buffer.readVarInt());
            });

    public TuningSnapshotPayload {
        if (values.size() != TuningOption.values().length) {
            throw new IllegalArgumentException("Invalid tuning snapshot size");
        }
        if (requestId < 0) {
            throw new IllegalArgumentException("Invalid tuning snapshot request id");
        }
        values = List.copyOf(values);
    }

    /**
     * Wave 1 compatibility constructor: every existing call site (single-value replies, login and
     * reload broadcasts, tests) keeps compiling with {@code requestId = 0}. Wave 2 replaces the
     * production call sites with the seven-argument form.
     */
    public TuningSnapshotPayload(boolean open, boolean editable, long availableMask,
                                 List<Double> values, String acknowledged, String message) {
        this(open, editable, availableMask, values, acknowledged, message, 0);
    }

    public double value(TuningOption option) { return values.get(option.ordinal()); }
    public boolean available(TuningOption option) { return (availableMask & (1L << option.ordinal())) != 0; }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
