package dimblend.radio.client;

import java.util.UUID;

/**
 * 接收面决策：玩家站在一个有唱片机的 Sable 结构上时，只接收同一个 Sable 的电台。
 *
 * <p>纯函数，不碰 MC / Sable 类，决策表可以直接单测。判据只看「玩家所在的子层级」，
 * 不看声源附近的结构：玩家在站台上（不在任何 Sable 上）时外部电台照常可听。</p>
 */
public final class SableRadioReception {

    /** 只有「玩家在某个 Sable 上」且「该 Sable 至少有一个唱片机」才收敛接收面。 */
    public static boolean restricts(UUID playerSubLevelId, boolean playerSubLevelHasJukebox) {
        return playerSubLevelId != null && playerSubLevelHasJukebox;
    }

    /**
     * 未收敛时一律放行；收敛时只认同一个非空的子层级 UUID。
     *
     * <p>世界地面上的声源（{@code null}）与挂在一起但 UUID 不同的另一节车厢都被拦截。
     * 收敛状态下的非法 {@code null} 玩家 UUID 也不放行任何源。</p>
     */
    public static boolean allows(boolean restricted, UUID playerSubLevelId, UUID sourceSubLevelId) {
        return !restricted || (sourceSubLevelId != null && sourceSubLevelId.equals(playerSubLevelId));
    }

    private SableRadioReception() {
    }
}
