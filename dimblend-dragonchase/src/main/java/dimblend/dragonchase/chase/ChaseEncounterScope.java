package dimblend.dragonchase.chase;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** The current train-to-dragon span, with room for players to fight away from the train. */
record ChaseEncounterScope(double minX, double maxX, Set<UUID> consist) {
    static ChaseEncounterScope around(double trainMinX, double trainMaxX, double nestX, double dragonX,
            double margin, Set<UUID> consist) {
        return new ChaseEncounterScope(Math.min(trainMinX, Math.min(nestX, dragonX)) - margin,
                Math.max(trainMaxX, Math.max(nestX, dragonX)) + margin, Set.copyOf(consist));
    }

    record Player(UUID id, double x, boolean rotating, boolean alive, boolean spectator, UUID ridingCar) {
    }

    boolean includes(Player player) {
        return player.rotating() && (player.x() >= minX && player.x() <= maxX
                || player.ridingCar() != null && consist.contains(player.ridingCar()));
    }

    Set<UUID> participants(Iterable<Player> players) {
        Set<UUID> ids = new HashSet<>();
        for (Player player : players) {
            if (includes(player)) {
                ids.add(player.id());
            }
        }
        return ids;
    }

    boolean isCrew(Player player) {
        return includes(player) && player.alive() && !player.spectator();
    }

    boolean allEncounterCrewOnSable(Iterable<Player> players) {
        boolean hasCrew = false;
        for (Player player : players) {
            if (isCrew(player)) {
                if (player.ridingCar() == null) {
                    return false;
                }
                hasCrew = true;
            }
        }
        return hasCrew;
    }
}
