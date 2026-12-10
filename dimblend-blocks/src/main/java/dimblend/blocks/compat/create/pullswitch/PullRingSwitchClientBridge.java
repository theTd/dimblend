package dimblend.blocks.compat.create.pullswitch;

/**
 * Common-side hook that lets {@link PullRingSwitchBlock} tell the client "the local player just pulled a ring".
 *
 * <p>Same shape as {@code TrainTubeClientBridge}: the block class sits in the common source set and must not import
 * anything from {@code net.minecraft.client}, so it only sees a plain {@link Runnable} that the client installs at
 * startup. Without an installation the hook is a no-op, which is also what a dedicated server gets.</p>
 */
public final class PullRingSwitchClientBridge {
    private static volatile Runnable pullHook = () -> {
    };

    private PullRingSwitchClientBridge() {
    }

    public static void install(Runnable onClientPull) {
        pullHook = onClientPull;
    }

    static void notifyClientPull() {
        pullHook.run();
    }
}
