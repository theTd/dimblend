package dimblend.network;

import dimblend.band.BandInfoPayload;
import dimblend.band.BandLanePayload;
import dimblend.band.BandTrainPayload;
import dimblend.bandrift.ForceLoadedSablePayload;
import dimblend.compat.starlight.StarlightWeatherPayload;
import dimblend.time.TimeLockPayload;
import java.util.function.BiConsumer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Common dispatch points for play payloads. A physical server leaves the receivers empty. */
public final class CoreClientReceivers {
    public static final Receiver<BandInfoPayload> BAND_INFO = new Receiver<>();
    public static final Receiver<BandLanePayload> BAND_LANE = new Receiver<>();
    public static final Receiver<BandTrainPayload> BAND_TRAIN = new Receiver<>();
    public static final Receiver<TimeLockPayload> TIME_LOCK = new Receiver<>();
    public static final Receiver<ForceLoadedSablePayload> FORCE_LOADED_SABLES = new Receiver<>();
    public static final Receiver<StarlightWeatherPayload> STARLIGHT_WEATHER = new Receiver<>();

    private CoreClientReceivers() {
    }

    public static final class Receiver<P> {
        private volatile BiConsumer<P, IPayloadContext> sink;

        private Receiver() {
        }

        public void register(BiConsumer<P, IPayloadContext> sink) {
            this.sink = sink;
        }

        public void accept(P payload, IPayloadContext context) {
            BiConsumer<P, IPayloadContext> receiver = sink;
            if (receiver != null) {
                receiver.accept(payload, context);
            }
        }
    }
}
