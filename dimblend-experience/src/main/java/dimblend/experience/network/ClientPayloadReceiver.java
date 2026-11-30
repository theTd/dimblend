package dimblend.experience.network;

import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class ClientPayloadReceiver<P extends CustomPacketPayload> {
    private volatile Consumer<P> receiver = payload -> {};

    public void install(Consumer<P> receiver) {
        this.receiver = Objects.requireNonNull(receiver);
    }

    public void handle(P payload, IPayloadContext context) {
        context.enqueueWork(() -> receiver.accept(payload));
    }
}
