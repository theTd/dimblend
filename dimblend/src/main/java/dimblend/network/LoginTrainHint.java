package dimblend.network;

import dimblend.worldgen.BandLayout;

/** Unwrapped region matching for the login-only actionbar hint. */
final class LoginTrainHint {
    private LoginTrainHint() {
    }

    static boolean hasForceLoadedSableInRegion(double playerWorldX, int bandSize, Iterable<XRange> ranges) {
        // This is the unwrapped calculation used by RegionLanes.regionOfBlockX(Level, int).
        int region = BandLayout.regionOfBlockX((int) Math.floor(playerWorldX), bandSize);
        double minX = (double) region * bandSize;
        double maxX = minX + bandSize;
        for (XRange range : ranges) {
            if (range.maxX() >= minX && range.minX() < maxX) {
                return true;
            }
        }
        return false;
    }

    record XRange(double minX, double maxX) {
    }
}
