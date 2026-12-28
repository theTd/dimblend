package dimblend.server;

/**
 * Duck interface implemented on {@code DedicatedServerProperties} via mixin to expose the
 * backported MC 1.21.2+ {@code pause-when-empty-seconds} property outside the mixin package.
 */
public interface EmptyPausePropertiesAccess {
    int dimblend$pauseWhenEmptySeconds();
}
