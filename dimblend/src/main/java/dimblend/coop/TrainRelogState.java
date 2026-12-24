package dimblend.coop;

import dimblend.coop.TrainRelogPolicy.SavedLogin;
import dimblend.coop.TrainRelogPolicy.Step;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.joml.Vector3dc;

/** Per-login bookkeeping. Generic in the player type so it can be tested without a server. */
final class TrainRelogState<P> {
    // Weak: a login that fails between loading and placement never reaches the server tick.
    private final Map<P, SavedLogin> loaded = new WeakHashMap<>();
    private final Map<P, Watch> watched = new HashMap<>();

    /** One player on their way back to a train. */
    static final class Watch {
        /** The level they logged in to; the login point and the train belong to it. */
        final ResourceKey<Level> origin;
        /** The stored login point, kept until this is settled; {@code null} if there is none. */
        @Nullable
        final UUID point;
        /** {@code null} when the train is already known to be gone. */
        @Nullable
        final UUID train;
        /** Where on the train, in its plot; {@code null} together with {@link #train}. */
        @Nullable
        final Vector3dc anchor;
        /** Whether the train was loaded at the end of the previous server tick. */
        boolean trainWasLoaded;

        Watch(ResourceKey<Level> origin, @Nullable UUID point, @Nullable UUID train, @Nullable Vector3dc anchor) {
            this.origin = origin;
            this.point = point;
            this.train = train;
            this.anchor = anchor;
        }
    }

    record Settled<P>(P player, Watch watch, Step step) {}

    void remember(P player, SavedLogin login) {
        this.loaded.put(player, login);
    }

    /** Hands out the saved login once; a second call returns {@code null}. */
    @Nullable
    SavedLogin consume(P player) {
        return this.loaded.remove(player);
    }

    void watch(P player, Watch watch) {
        this.watched.put(player, watch);
    }

    /**
     * The unsettled watch of a player. There is deliberately no way to drop one from the logout
     * event: {@code PlayerList#remove} fires that before it saves the player, and the save needs
     * the login point. {@link Step#DROP} on the next server tick cleans up instead.
     */
    @Nullable
    Watch watchOf(P player) {
        return this.watched.get(player);
    }

    boolean isIdle() {
        return this.watched.isEmpty();
    }

    /** Advance every watched player. Those returned are settled and no longer watched. */
    List<Settled<P>> advance(BiFunction<P, Watch, Step> next) {
        List<Settled<P>> settled = new ArrayList<>();
        this.watched.entrySet().removeIf(entry -> {
            Step step = next.apply(entry.getKey(), entry.getValue());
            if (step == Step.WAIT) {
                return false;
            }
            settled.add(new Settled<>(entry.getKey(), entry.getValue(), step));
            return true;
        });
        return settled;
    }

    void clear() {
        this.loaded.clear();
        this.watched.clear();
    }
}
