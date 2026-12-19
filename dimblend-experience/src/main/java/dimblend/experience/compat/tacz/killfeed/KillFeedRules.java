package dimblend.experience.compat.tacz.killfeed;

import java.util.regex.Pattern;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

/**
 * 击杀信息（{@code tacz_kill_feed} 1.0.0）的纯文本口径：逐字复刻上游
 * {@code com.samir.taczkillfeed.KillFeedLogic#accept} 的排版，供全局广播的发送端与
 * 接收端共用（不含任何 TaCZ 类型，单测可直接打）。
 *
 * <p>上游排版（反编译 {@code tacz-kill-feed-1.21.1-neoforge-1.0.0.jar} 的
 * {@code KillFeedLogic.accept} 第 52-61 行）：</p>
 * <ol>
 *   <li>击杀者名 {@code .copy().withStyle(attacker == mc.player ? AQUA : WHITE)}；</li>
 *   <li>分隔串：{@code isHeadShot && showHeadshots ? " [HEADSHOT] " : "  >  "}，
 *       颜色只看 {@code isHeadShot}（爆头但关了 showHeadshots 时仍是 GOLD 的 {@code "  >  "}，
 *       这是上游原样，照抄）；</li>
 *   <li>受害者名 {@code .copy().withStyle(RED)}；</li>
 *   <li>{@code showWeapon}：{@code "  ["}（DARK_GRAY）+ 枪名（GRAY，翻译键取不到时退回
 *       {@code gunId.getPath()} 的 literal）+ {@code "]"}（DARK_GRAY）；</li>
 *   <li>{@code showDistance}：{@code "  " + 四舍五入整数 + "m"}（DARK_GRAY）。</li>
 * </ol>
 *
 * <p>上游在客户端按 {@code attacker == Minecraft.getInstance().player} 决定是否高亮 Aqua；
 * 全局广播时服务端不知道每个收件人是谁，所以 {@code attackerIsSelf} 改为由各客户端拿
 * payload 里的 {@code attackerUuid} 与本地玩家 UUID 比对后传入。</p>
 */
public final class KillFeedRules {

    public static final String NORMAL_SEPARATOR = "  >  ";
    public static final String HEADSHOT_SEPARATOR = " [HEADSHOT] ";
    public static final String WEAPON_PREFIX = "  [";
    public static final String WEAPON_SUFFIX = "]";
    public static final String DISTANCE_PREFIX = "  ";
    public static final String DISTANCE_SUFFIX = "m";

    /** 哨戒机械臂炮塔击杀时替换攻击者名字的翻译键（三语 lang 同键）。 */
    public static final String TURRET_KILL_KEY = "killfeed.dimblend_experience.turret_kill";
    /** 哨戒机械臂 mod 的包前缀（方块炮塔与机械结构炮塔都出自这里）。 */
    public static final String SENTRY_PACKAGE_PREFIX = "euphy.upo.sentrymechanicalarm.";
    /** 方块炮塔使用的假玩家实现类全名。 */
    public static final String SENTRY_ROBUST_FAKE_PLAYER =
            "euphy.upo.sentrymechanicalarm.util.SentryFakePlayer$RobustFakePlayer";
    /** 方块炮塔假玩家名：{@code Sentry_<x>_<y>_<z>}（坐标可为负）。 */
    private static final Pattern SENTRY_BLOCK_TURRET_NAME = Pattern.compile("^Sentry_-?\\d+_-?\\d+_-?\\d+$");
    /** 机械结构（contraption）炮塔假玩家名：{@code SentryC_<n>}。 */
    private static final Pattern SENTRY_CONTRAPTION_TURRET_NAME = Pattern.compile("^SentryC_\\d+$");

    /**
     * 判定枪杀攻击者是否为哨戒机械臂（{@code sentrymechanicalarm} 1.3.6）的炮塔。
     *
     * <p>两条独立依据（任一命中即可）：① 类名属于哨戒机械臂包
     * （{@code euphy.upo.sentrymechanicalarm.}，含方块炮塔的
     * {@code SentryFakePlayer$RobustFakePlayer}）；② 是假玩家且 GameProfile 名符合
     * {@code Sentry_<x>_<y>_<z>} 或 {@code SentryC_<n>}（防 mod 内部类改名）。普通玩家名不可能
     * 命中这两条正则，且真实玩家不是 {@code FakePlayer}，不会误判。</p>
     */
    public static boolean isSentryTurretAttacker(@Nullable String className, boolean isFakePlayer,
            @Nullable String profileName) {
        if (className != null
                && (className.equals(SENTRY_ROBUST_FAKE_PLAYER) || className.startsWith(SENTRY_PACKAGE_PREFIX))) {
            return true;
        }
        if (!isFakePlayer || profileName == null) {
            return false;
        }
        return SENTRY_BLOCK_TURRET_NAME.matcher(profileName).matches()
                || SENTRY_CONTRAPTION_TURRET_NAME.matcher(profileName).matches();
    }

    /** 上游 {@code KillFeedLogic.accept} 的两条过滤：玩家击杀看 showPlayerKills，其它看 showMobKills。 */
    public static boolean shouldShow(boolean victimIsPlayer, boolean showPlayerKills, boolean showMobKills) {
        return victimIsPlayer ? showPlayerKills : showMobKills;
    }

    /** 上游 {@code event.isHeadShot() && FeedConfig.showHeadshots ? " [HEADSHOT] " : "  >  "}。 */
    public static String separator(boolean headshot, boolean showHeadshots) {
        return headshot && showHeadshots ? HEADSHOT_SEPARATOR : NORMAL_SEPARATOR;
    }

    /** 上游 {@code attacker == mc.player ? AQUA : WHITE}；全局版换成「攻击者是不是收件人自己」。 */
    public static ChatFormatting attackerColor(boolean attackerIsSelf) {
        return attackerIsSelf ? ChatFormatting.AQUA : ChatFormatting.WHITE;
    }

    /** 上游 {@code event.isHeadShot() ? GOLD : DARK_GRAY}（只看爆头，不看 showHeadshots）。 */
    public static ChatFormatting separatorColor(boolean headshot) {
        return headshot ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY;
    }

    /** 上游 {@code "  " + Math.round(attacker.distanceTo(victim)) + "m"}。 */
    public static String distanceText(int distance) {
        return DISTANCE_PREFIX + distance + DISTANCE_SUFFIX;
    }

    /**
     * 上游枪名：{@code TimelessAPI.getCommonGunIndex(gunId).map(index -> translatable(index.getPojo().getName()))
     * .orElse(literal(gunId.getPath()))}。全局版把 {@code translationKey} 在发送端/接收端解析后传进来，
     * 解析不到（null/空串）就退回 {@code gunId.getPath()} 的 literal。
     */
    public static Component weaponName(ResourceLocation gunId, @Nullable String translationKey) {
        if (translationKey != null && !translationKey.isEmpty()) {
            return Component.translatable(translationKey);
        }
        return Component.literal(gunId.getPath());
    }

    /** 逐字拼出上游 {@code KillFeedLogic.accept} 的 {@code line}（不碰 {@code FeedState}）。 */
    public static MutableComponent buildLine(Component attackerName, boolean attackerIsSelf,
            Component victimName, boolean headshot, boolean showHeadshots,
            @Nullable Component weaponName, boolean showWeapon,
            int distance, boolean showDistance) {
        MutableComponent line = attackerName.copy()
                .withStyle(attackerColor(attackerIsSelf))
                .append(Component.literal(separator(headshot, showHeadshots))
                        .withStyle(separatorColor(headshot)))
                .append(victimName.copy().withStyle(ChatFormatting.RED));
        if (showWeapon && weaponName != null) {
            line.append(Component.literal(WEAPON_PREFIX).withStyle(ChatFormatting.DARK_GRAY))
                    .append(weaponName.copy().withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(WEAPON_SUFFIX).withStyle(ChatFormatting.DARK_GRAY));
        }
        if (showDistance) {
            line.append(Component.literal(distanceText(distance)).withStyle(ChatFormatting.DARK_GRAY));
        }
        return line;
    }

    /** 调试/日志用的纯文本镜像（样式丢掉的 plain string，口径同 {@link #buildLine}）。 */
    public static String plainLine(String attackerName, String victimName, boolean headshot, boolean showHeadshots,
            @Nullable String weaponText, boolean showWeapon, int distance, boolean showDistance) {
        StringBuilder sb = new StringBuilder(attackerName)
                .append(separator(headshot, showHeadshots))
                .append(victimName);
        if (showWeapon && weaponText != null) {
            sb.append(WEAPON_PREFIX).append(weaponText).append(WEAPON_SUFFIX);
        }
        if (showDistance) {
            sb.append(distanceText(distance));
        }
        return sb.toString();
    }

    private KillFeedRules() {
    }
}