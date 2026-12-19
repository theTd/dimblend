package dimblend.purge;

/**
 * Online travel window along X used for Sable force-load ticket decisions. Offline logout anchors
 * still protect terrain and Sable holding storage from purge, while allowing idle tickets to unload.
 */
record SableTravelWindow(int[] centers, int keepChunks) {
    boolean intersects(int poseChunkX, int minChunkX, int maxChunkX) {
        if (this.centers.length == 0) {
            return true;
        }
        for (int center : this.centers) {
            long min = (long) center - this.keepChunks;
            long max = (long) center + this.keepChunks;
            if ((min <= poseChunkX && poseChunkX <= max) || (min <= maxChunkX && minChunkX <= max)) {
                return true;
            }
        }
        return false;
    }
}
