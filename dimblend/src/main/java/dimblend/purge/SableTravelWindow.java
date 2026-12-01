package dimblend.purge;

/** Current travel protection along X. Offline anchors only protect terrain. */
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
