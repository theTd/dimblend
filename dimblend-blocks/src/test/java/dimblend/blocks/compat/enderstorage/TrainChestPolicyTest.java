package dimblend.blocks.compat.enderstorage;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dimblend.blocks.compat.enderstorage.CouplerGraph.Carriage;
import dimblend.blocks.compat.enderstorage.CouplerGraph.End;
import dimblend.blocks.compat.enderstorage.TrainChestRegistry.Key;
import dimblend.blocks.compat.enderstorage.TrainChestRegistry.Member;
import net.minecraft.nbt.CompoundTag;

class TrainChestPolicyTest {
    private final Carriage a = new Carriage("overworld", UUID.randomUUID());
    private final Carriage b = new Carriage("overworld", UUID.randomUUID());
    private final Carriage c = new Carriage("overworld", UUID.randomUUID());
    private final Set<Carriage> loaded = Set.of(a, b, c);
    private final Map<End, End> ends = new HashMap<>();
    private TrainChestRegistry registry = new TrainChestRegistry();

    private void couple(Carriage left, long first, Carriage right, long second) {
        End x = new End(left, first);
        End y = new End(right, second);
        ends.put(x, y);
        ends.put(y, x);
    }

    private Key place(Carriage car, long position) {
        Key key = new Key(car.dimension(), position, null);
        registry.put(new Member(key, "red", car.id()));
        return key;
    }

    private boolean unlocked(Set<Carriage> cars) {
        return TrainChestPolicy.status(registry, new Key("overworld", 1, null),
                new CouplerGraph(cars, ends), Set.of()) == TrainChestStatus.NORMAL;
    }

    @Test
    void singleSameCarAndChestlessBridgeThenSplitAndReconnect() {
        assertFalse(unlocked(loaded));
        place(a, 1);
        assertTrue(unlocked(loaded));
        place(a, 2);
        assertTrue(unlocked(loaded));
        place(c, 3);
        assertFalse(unlocked(loaded));
        couple(a, 10, b, 20);
        couple(b, 21, c, 30);
        assertTrue(unlocked(loaded));
        ends.remove(new End(b, 21));
        assertFalse(unlocked(loaded));
        couple(b, 21, c, 30);
        assertTrue(unlocked(loaded));
    }

    @Test
    void wrongPositionOrWrongPartnerUuidIsNotMutual() {
        place(a, 1);
        place(b, 2);
        couple(a, 5, b, 6);
        ends.put(new End(b, 6), new End(a, 7));
        assertFalse(unlocked(loaded));
        ends.put(new End(b, 6), new End(c, 5));
        assertFalse(unlocked(loaded));
    }

    @Test
    void cycleAndParallelEdgesSurviveLossOfOnePair() {
        place(a, 1);
        place(c, 2);
        couple(a, 10, b, 20);
        couple(b, 21, c, 30);
        couple(a, 11, c, 31);
        couple(a, 12, c, 32);
        assertTrue(unlocked(loaded));
        ends.remove(new End(a, 11));
        ends.remove(new End(b, 21));
        assertTrue(unlocked(loaded));
        ends.remove(new End(c, 32));
        assertFalse(unlocked(loaded));
    }

    @Test
    void unloadAndRestartPreserveMembershipButRequireLiveProof() {
        place(a, 1);
        place(c, 2);
        couple(a, 3, b, 4);
        couple(b, 5, c, 6);
        registry = TrainChestRegistry.load(registry.save(new CompoundTag(), null), null);
        assertEquals(2, registry.members("red").size());
        assertFalse(unlocked(Set.of(a, c)));
        assertFalse(unlocked(Set.of(a, b)));
        assertTrue(unlocked(loaded));
        registry.removeCarriage("overworld", c.id());
        assertTrue(unlocked(Set.of(a)));
        assertFalse(unlocked(Set.of()));
    }

    @Test
    void recolorRelocationAndBreakReplaceTheReverseIndex() {
        place(a, 1);
        Key other = place(b, 2);
        assertFalse(unlocked(loaded));
        registry.put(new Member(other, "blue", b.id()));
        assertTrue(unlocked(loaded));
        assertEquals(1, registry.members("blue").size());
        place(b, 2);
        assertTrue(registry.members("blue").isEmpty());
        assertFalse(unlocked(loaded));
        place(a, 2);
        assertEquals(2, registry.members("red").size());
        assertTrue(unlocked(loaded));
        place(b, 2);
        registry.remove(other);
        assertTrue(unlocked(loaded));
    }

    @Test
    void groundIgnoredButForcedDimensionsSplitEvenWithMatchingUuidAndPosition() {
        var graph = new CouplerGraph(loaded, ends);
        Key ground = new Key("overworld", 2, null);
        registry.reconcile(new Member(ground, "red", null), graph, true);
        assertEquals(TrainChestStatus.UNAVAILABLE_POSITION, TrainChestPolicy.status(registry, ground, graph, Set.of()));
        place(a, 1);
        assertTrue(unlocked(loaded));
        Carriage nether = new Carriage("nether", a.id());
        place(nether, 1);
        couple(a, 10, nether, 12);
        assertFalse(unlocked(Set.of(a, nether)));
    }

    @Test
    void forceLoadTransitionsExcludeUnforcedButKeepUnknownUnloadedMembers() {
        var first = place(a, 1);
        var second = new Member(new Key("overworld", 2, null), "red", b.id());
        var one = new CouplerGraph(Set.of(a), ends);
        var both = new CouplerGraph(Set.of(a, b), ends);
        registry.reconcile(second, one, true);
        assertEquals(TrainChestStatus.UNAVAILABLE_POSITION, TrainChestPolicy.status(registry, second.key(), one, Set.of()));
        assertEquals(TrainChestStatus.NORMAL, TrainChestPolicy.status(registry, first, one, Set.of()));
        registry.reconcile(second, both, true);
        assertEquals(TrainChestStatus.CHANNEL_SPLIT, TrainChestPolicy.status(registry, first, both, Set.of()));
        registry.excludeUnforced(Set.of(a), one);
        assertEquals(TrainChestStatus.CHANNEL_SPLIT, TrainChestPolicy.status(registry, first, one, Set.of()));
        registry.excludeUnforced(loaded, one);
        assertEquals(TrainChestStatus.NORMAL, TrainChestPolicy.status(registry, first, one, Set.of()));
        registry = TrainChestRegistry.load(registry.save(new CompoundTag(), null), null);
        assertNull(registry.member(second.key()));
        couple(a, 3, b, 4);
        var connected = new CouplerGraph(Set.of(a, b), ends);
        registry.reconcile(second, connected, true);
        assertEquals(TrainChestStatus.NORMAL, TrainChestPolicy.status(registry, second.key(), connected, Set.of()));
    }

    @Test
    void mountedIdentitySurvivesRestartAndRequiresLiveForceLoadedSource() {
        Key first = place(a, 1);
        Key mount = new Key("overworld", 1, UUID.randomUUID());
        Member member = new Member(mount, "red", b.id());
        registry.put(member);
        registry = TrainChestRegistry.load(registry.save(new CompoundTag(), null), null);
        assertEquals(2, registry.members("red").size());
        couple(a, 10, b, 11);
        var graph = new CouplerGraph(loaded, ends);
        assertEquals(TrainChestStatus.CHANNEL_SPLIT, TrainChestPolicy.status(registry, first, graph, Set.of()));
        assertFalse(TrainChestPolicy.sameCarriage(null, null));
        assertFalse(TrainChestPolicy.sameCarriage(b.id(), null));
        registry.reconcile(member, graph, TrainChestPolicy.sameCarriage(b.id(), a.id()));
        assertTrue(unlocked(loaded));
        assertEquals(TrainChestStatus.UNAVAILABLE_POSITION, TrainChestPolicy.status(registry, mount, graph, Set.of(mount)));
        registry.reconcile(member, graph, TrainChestPolicy.sameCarriage(b.id(), b.id()));
        assertEquals(TrainChestStatus.NORMAL, TrainChestPolicy.status(registry, mount, graph, Set.of(mount)));
        registry.reconcile(member, new CouplerGraph(Set.of(a), ends), true);
        assertNull(registry.member(mount));
    }
}
