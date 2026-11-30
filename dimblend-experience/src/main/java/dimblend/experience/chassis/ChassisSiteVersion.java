package dimblend.experience.chassis;

import java.util.function.BooleanSupplier;

/** Shared by all active sessions at one site. Accessed only on the server thread. */
final class ChassisSiteVersion {
    private long version;
    private boolean assembling;

    long version() {
        return version;
    }

    boolean matches(long expected) {
        return !assembling && version == expected;
    }

    void invalidate() {
        version++;
    }

    boolean attempt(long expected, BooleanSupplier assembly) {
        if (!matches(expected)) {
            return false;
        }
        // Retire every outstanding token before calling code that changes the world.
        invalidate();
        assembling = true;
        try {
            return assembly.getAsBoolean();
        } finally {
            assembling = false;
        }
    }
}
