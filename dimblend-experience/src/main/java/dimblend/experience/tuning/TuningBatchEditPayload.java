package dimblend.experience.tuning;

import dimblend.experience.DimBlend;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * One confirmed panel batch: every staged option plus every staged Spyglass source toggle.
 *
 * <p>Wire shape is deliberately bounded before anything is parsed: at most one entry per tuning
 * option and at most {@link #MAX_SOURCE_EDITS} source namespaces, each id ≤ 64 UTF-8 characters.
 * A batch is applied by the server as one transaction; a single bad entry rejects all of it.
 *
 * <p>{@code requestId} is a per-connection, monotonically increasing positive id chosen by the
 * client. The reply carries the same id, so a late answer can never clear a newer draft.
 */
public record TuningBatchEditPayload(int requestId, List<Edit> edits, List<SourceEdit> sourceEdits)
        implements CustomPacketPayload {
    public static final Type<TuningBatchEditPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "tuning_batch_edit"));
    public static final int MAX_EDITS = TuningOption.values().length;
    public static final int MAX_SOURCE_EDITS = 512;
    public static final int MAX_NAMESPACE_LENGTH = 64;

    public static final StreamCodec<FriendlyByteBuf, TuningBatchEditPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeVarInt(payload.requestId);
                buffer.writeVarInt(payload.edits.size());
                for (Edit edit : payload.edits) {
                    buffer.writeUtf(edit.option(), TuningOption.MAX_ID_LENGTH);
                    buffer.writeBoolean(edit.checkbox());
                    if (edit.checkbox()) {
                        buffer.writeBoolean(edit.value() != 0.0D);
                    } else {
                        buffer.writeDouble(edit.value());
                    }
                }
                buffer.writeVarInt(payload.sourceEdits.size());
                for (SourceEdit edit : payload.sourceEdits) {
                    buffer.writeUtf(edit.namespace(), MAX_NAMESPACE_LENGTH);
                    buffer.writeBoolean(edit.enabled());
                }
            }, buffer -> {
                int requestId = buffer.readVarInt();
                int editCount = buffer.readVarInt();
                if (editCount < 0 || editCount > MAX_EDITS) {
                    throw new DecoderException("Invalid tuning batch edit count: " + editCount);
                }
                List<Edit> edits = new ArrayList<>(editCount);
                for (int index = 0; index < editCount; index++) {
                    String option = buffer.readUtf(TuningOption.MAX_ID_LENGTH);
                    boolean checkbox = buffer.readBoolean();
                    double value = checkbox ? (buffer.readBoolean() ? 1.0D : 0.0D) : buffer.readDouble();
                    edits.add(new Edit(option, checkbox, value));
                }
                int sourceCount = buffer.readVarInt();
                if (sourceCount < 0 || sourceCount > MAX_SOURCE_EDITS) {
                    throw new DecoderException("Invalid tuning batch source count: " + sourceCount);
                }
                List<SourceEdit> sourceEdits = new ArrayList<>(sourceCount);
                for (int index = 0; index < sourceCount; index++) {
                    sourceEdits.add(new SourceEdit(
                            buffer.readUtf(MAX_NAMESPACE_LENGTH), buffer.readBoolean()));
                }
                return new TuningBatchEditPayload(requestId, List.copyOf(edits), List.copyOf(sourceEdits));
            });

    public TuningBatchEditPayload {
        if (requestId <= 0) {
            throw new IllegalArgumentException("Batch request id must be positive");
        }
        if (edits.size() > MAX_EDITS) {
            throw new IllegalArgumentException("Too many tuning edits: " + edits.size());
        }
        if (sourceEdits.size() > MAX_SOURCE_EDITS) {
            throw new IllegalArgumentException("Too many source edits: " + sourceEdits.size());
        }
        if (edits.isEmpty() && sourceEdits.isEmpty()) {
            throw new IllegalArgumentException("Empty tuning batch");
        }
        Set<String> namespaces = new LinkedHashSet<>();
        for (SourceEdit edit : sourceEdits) {
            if (!namespaces.add(edit.namespace())) {
                throw new IllegalArgumentException("Duplicate source namespace: " + edit.namespace());
            }
        }
        edits = List.copyOf(edits);
        sourceEdits = List.copyOf(sourceEdits);
    }

    /** One option value; {@code checkbox} tells the wire whether a bool or a double follows. */
    public record Edit(String option, boolean checkbox, double value) {
        public Edit {
            if (option == null || option.isEmpty() || option.length() > TuningOption.MAX_ID_LENGTH) {
                throw new IllegalArgumentException("Invalid tuning option id");
            }
            if (!Double.isFinite(value) || (checkbox && value != 0.0D && value != 1.0D)) {
                throw new IllegalArgumentException("Invalid tuning value for " + option);
            }
        }

        public static Edit of(TuningOption option, double value) {
            return new Edit(option.id(), option.isCheckbox(), value);
        }
    }

    /** One Spyglass source switch, expressed as the desired final state. */
    public record SourceEdit(String namespace, boolean enabled) {
        public SourceEdit {
            if (namespace == null || namespace.isEmpty() || namespace.length() > MAX_NAMESPACE_LENGTH) {
                throw new IllegalArgumentException("Invalid source namespace");
            }
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
