package dimblend.spyglass.net;

import java.util.Objects;
import java.util.function.Consumer;

/** Common-side indirection installed by the client setup. */
public final class SpyglassOtherMarksHandlers {
    private static volatile Consumer<SpyglassOtherMarksPayload> handler = payload -> {
    };

    public static void install(Consumer<SpyglassOtherMarksPayload> otherMarksHandler) {
        handler = Objects.requireNonNull(otherMarksHandler, "otherMarksHandler");
    }

    static void handle(SpyglassOtherMarksPayload payload) {
        handler.accept(payload);
    }

    private SpyglassOtherMarksHandlers() {
    }
}
