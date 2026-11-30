package dimblend.experience.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.neoforged.fml.util.thread.SidedThreadGroups;

/**
 * SophisticatedCore {@code RecipeHelper} 的客户端 level 兜底。
 *
 * <p>{@code RecipeHelper} 每侧只缓存一个 {@code WeakReference<Level>}，唯一写入点是
 * {@code LevelEvent.Load} 且维度为 overworld 的那一路（{@code SophisticatedCore.java:98-103}）。
 * 在 {@code TrainTripWorld} 里玩家常驻 {@code dimblend:rotating}：客户端从未加载 overworld，
 * 该引用长期为空（或切世界后已被 GC），切石机/锻造升级的配方查询因此静默返回空列表。</p>
 *
 * <p>由客户端 mixin 调用。集成服务器线程及尚未进世界时返回 {@code null}，保留上游查询。</p>
 */
public final class SophisticatedClientLevels {

    private SophisticatedClientLevels() {
    }

    /** 客户端线程的当前世界；其他线程/侧返回 {@code null}。 */
    public static Level clientLevelForRecipeLookup() {
        if (Thread.currentThread().getThreadGroup() == SidedThreadGroups.SERVER) {
            return null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null ? null : minecraft.level;
    }
}
