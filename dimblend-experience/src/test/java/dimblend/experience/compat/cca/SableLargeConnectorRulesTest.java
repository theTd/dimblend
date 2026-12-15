package dimblend.experience.compat.cca;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.mrh0.createaddition.blocks.connector.ConnectorType;
import com.mrh0.createaddition.energy.IWireNode;

import dimblend.experience.compat.cca.SableLargeConnectorRules.EndpointPair;

/**
 * C1 大接线器规则（{@link SableLargeConnectorRules}）单元测试：唯一决策函数
 * {@code allowsWire(UUID, UUID, boolean, EndpointPair)} 的同域/跨域、耦合/未耦合、
 * Large/Small/RedstoneRelay（1.5.10 中 Relay 报 Small）与加载状态完整组合。
 */
class SableLargeConnectorRulesTest {

    private static final UUID SHIP_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SHIP_B = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Test
    void connectorTypeClassification() {
        assertTrue(SableLargeConnectorRules.isLargeConnector(node("Large")));
        assertFalse(SableLargeConnectorRules.isLargeConnector(node("Small")));
        // RedstoneRelayBlockEntity#getConnectorType() returns ConnectorType.Small in createaddition 1.5.10
        assertFalse(SableLargeConnectorRules.isLargeConnector(node("Relay")));
        assertFalse(SableLargeConnectorRules.isLargeConnector(null));
    }

    @Test
    void endpointPairClassification() {
        String[] kinds = { "Large", "Small", "Relay", null };
        for (String firstKind : kinds) {
            for (String secondKind : kinds) {
                IWireNode first = firstKind == null ? null : node(firstKind);
                IWireNode second = secondKind == null ? null : node(secondKind);
                EndpointPair loadedExpected = "Large".equals(firstKind) && "Large".equals(secondKind)
                        ? EndpointPair.BOTH_LARGE
                        : EndpointPair.NOT_BOTH_LARGE;
                assertEquals(loadedExpected, SableLargeConnectorRules.classifyEndpointPair(
                        true, true, first, second),
                        "loaded pair " + firstKind + "/" + secondKind);
                assertEquals(EndpointPair.UNLOADED, SableLargeConnectorRules.classifyEndpointPair(
                        false, true, first, second),
                        "first unloaded pair " + firstKind + "/" + secondKind);
                assertEquals(EndpointPair.UNLOADED, SableLargeConnectorRules.classifyEndpointPair(
                        true, false, first, second),
                        "second unloaded pair " + firstKind + "/" + secondKind);
                assertEquals(EndpointPair.UNLOADED, SableLargeConnectorRules.classifyEndpointPair(
                        false, false, first, second),
                        "both unloaded pair " + firstKind + "/" + secondKind);
            }
        }
    }

    @Test
    void sameDomainIsAlwaysAllowed() {
        // 同载具（UUID 相同）与同在真实世界（两端均 null）不受耦合或端点类型限制。
        UUID[][] sameDomainPairs = {
                { SHIP_A, SHIP_A },
                { null, null }
        };
        for (UUID[] pair : sameDomainPairs) {
            for (boolean directlyCoupled : new boolean[] { false, true }) {
                for (EndpointPair endpointPair : EndpointPair.values()) {
                    assertTrue(SableLargeConnectorRules.allowsWire(
                            pair[0], pair[1], directlyCoupled, endpointPair),
                            "same domain first=" + pair[0] + " coupled=" + directlyCoupled
                                    + " pair=" + endpointPair);
                }
            }
        }
    }

    @ParameterizedTest(name = "coupled={0} pair={1} -> {2}")
    @CsvSource({
            // 跨域：直接耦合 + 非 NOT_BOTH_LARGE 才放行；UNLOADED fail-open
            "false, BOTH_LARGE,     false",
            "false, NOT_BOTH_LARGE, false",
            "false, UNLOADED,       false",
            "true,  BOTH_LARGE,     true",
            "true,  NOT_BOTH_LARGE, false",
            "true,  UNLOADED,       true"
    })
    void crossDomainRequiresCouplingAndCompatibleEndpoints(boolean directlyCoupled,
            String endpointPairName, boolean expected) {
        assertEquals(expected, SableLargeConnectorRules.allowsWire(
                SHIP_A, SHIP_B, directlyCoupled, EndpointPair.valueOf(endpointPairName)));
    }

    @Test
    void realWorldToShipIsAlwaysRejected() {
        for (EndpointPair endpointPair : EndpointPair.values()) {
            for (boolean directlyCoupled : new boolean[] { false, true }) {
                assertFalse(SableLargeConnectorRules.allowsWire(
                        null, SHIP_A, directlyCoupled, endpointPair),
                        "null->ship coupled=" + directlyCoupled + " pair=" + endpointPair);
                assertFalse(SableLargeConnectorRules.allowsWire(
                        SHIP_A, null, directlyCoupled, endpointPair),
                        "ship->null coupled=" + directlyCoupled + " pair=" + endpointPair);
            }
        }
    }

    @Test
    void exhaustiveEndpointMatrixMatchesRules() {
        UUID[] firstDomains = { SHIP_A, null };
        UUID[] secondDomains = { SHIP_A, SHIP_B, null };
        for (UUID first : firstDomains) {
            for (UUID second : secondDomains) {
                boolean sameDomain = SableCoupledWireRules.isSameWiringDomain(first, second);
                for (boolean directlyCoupled : new boolean[] { false, true }) {
                    for (EndpointPair endpointPair : EndpointPair.values()) {
                        boolean expected = sameDomain
                                || (first != null && second != null
                                        && directlyCoupled && endpointPair != EndpointPair.NOT_BOTH_LARGE);
                        assertEquals(expected, SableLargeConnectorRules.allowsWire(
                                first, second, directlyCoupled, endpointPair),
                                "first=" + first + " second=" + second
                                        + " coupled=" + directlyCoupled
                                        + " pair=" + endpointPair);
                    }
                }
            }
        }
    }

    private static IWireNode node(String kind) {
        ConnectorType type = switch (kind) {
            case "Large" -> ConnectorType.Large;
            case "Small", "Relay" -> ConnectorType.Small;
            default -> throw new IllegalArgumentException(kind);
        };
        return wireNode(type);
    }

    private static IWireNode wireNode(ConnectorType type) {
        return (IWireNode) Proxy.newProxyInstance(
                IWireNode.class.getClassLoader(),
                new Class<?>[] { IWireNode.class },
                (proxy, method, args) -> {
                    if ("getConnectorType".equals(method.getName())) {
                        return type;
                    }
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "WireNode[" + type + "]";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> null;
                        };
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }
}
