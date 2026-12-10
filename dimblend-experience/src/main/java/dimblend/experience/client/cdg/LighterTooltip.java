package dimblend.experience.client.cdg;

public final class LighterTooltip {
    private LighterTooltip() {}

    public static boolean showBehaviour(String conditionKey) {
        return !"item.createdieselgenerators.lighter.tooltip.condition3".equals(conditionKey);
    }
}
