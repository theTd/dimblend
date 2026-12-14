package dimblend.experience.compat.aether;

/**
 * 天境「隐身斗篷」（{@code aether:invisibility_cloak}）移除口径。
 *
 * <p>为什么整件下线：斗篷在车上（Sable 子层级）会把玩家置为隐身，而列车本身的
 * 实体渲染与乘员可见性由另一套逻辑决定，结果是"人在车上、车看不见人、司机也看不见他"，
 * 排障成本远高于这件装备的价值。本批决定把它从"能拿到"的每一条路上摘掉：
 * 战利品表、全局战利品修饰器、物品标签、JEI、创造模式标签页、以及切换键位。</p>
 *
 * <p><b>刻意不做的两件事</b>：不删注册项（老存档里已经存在的斗篷仍然能加载、能扔、
 * 能被 {@code /give} 造出来，只是不再自然产出），也不动 {@code aether:accessories_capes}
 * 标签（那是饰品槽位白名单，删了会让已持有者的槽位配置失效）。</p>
 *
 * <p>本类只放可单测的纯判定，不引用 Aether 的任何类型——Aether 缺席时它照常加载。</p>
 */
public final class AetherInvisibilityRules {

    /** 斗篷的物品 id。 */
    public static final String CLOAK_ID = "aether:invisibility_cloak";

    /** 斗篷切换键在 {@code KeyMapping} 里的名字（{@code AetherKeys#INVISIBILITY_TOGGLE}）。 */
    public static final String INVISIBILITY_KEY_NAME = "key.aether.invisibility_toggle.desc";

    /** 银地牢战利品表 / 物品标签所在的命名空间。 */
    public static final String AETHER_NAMESPACE = "aether";

    /** 该物品 id 是否就是隐身斗篷。 */
    public static boolean isCloakItem(String itemId) {
        return CLOAK_ID.equals(itemId);
    }

    /** 该键位名是否就是隐身切换键。 */
    public static boolean isInvisibilityToggleKey(String keyName) {
        return INVISIBILITY_KEY_NAME.equals(keyName);
    }

    /**
     * 覆写 {@code aether:silver_dungeon_loot} 物品标签时是否保留这一项。
     *
     * <p>{@code TagLoader} 对同名标签默认取<b>并集</b>（{@code replace} 缺省为 {@code false}），
     * 所以想真正删掉一项必须写 {@code "replace": true} 并重列其余项——判断逻辑集中在这里，
     * 免得手抄清单时漏项。</p>
     */
    public static boolean keepsSilverDungeonTagEntry(String itemId) {
        return !isCloakItem(itemId);
    }

    private AetherInvisibilityRules() {
    }
}
