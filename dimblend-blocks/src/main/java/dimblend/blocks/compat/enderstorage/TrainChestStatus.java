package dimblend.blocks.compat.enderstorage;

/** Stable wire values shared by update tags, EnderStorage packets and menu data slots. */
public enum TrainChestStatus {
    NORMAL(0),
    CHANNEL_SPLIT(1),
    UNAVAILABLE_POSITION(2);

    private final int id;

    TrainChestStatus(int id) {
        this.id = id;
    }

    public int id() {
        return id;
    }

    public boolean usesChannel() {
        return this != UNAVAILABLE_POSITION;
    }

    public boolean locked() {
        return this != NORMAL;
    }

    public static TrainChestStatus fromId(int id) {
        return switch (id) {
            case 0 -> NORMAL;
            case 1 -> CHANNEL_SPLIT;
            default -> UNAVAILABLE_POSITION;
        };
    }
}
