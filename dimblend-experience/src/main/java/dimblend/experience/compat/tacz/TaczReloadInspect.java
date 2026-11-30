package dimblend.experience.compat.tacz;

import java.util.Objects;

/** 跟踪当前槽位和枪械的换弹状态及 HUD 保留时间。 */
public final class TaczReloadInspect {

    public static final long RELOAD_AMMO_LINGER_MS = 3000L;

    private int selectedSlot = -1;
    private Object gunItem;
    private Object gunId;
    private boolean ignoreReloadUntilIdle;
    private boolean reloading;
    private long lingerUntilMs = Long.MIN_VALUE;

    /** 同步换弹状态属于玩家，切枪后可能短暂保留上一把枪的状态。 */
    public void update(int slot, Object item, Object id, boolean syncedReloading, long nowMs) {
        if (slot != selectedSlot || item != gunItem || !Objects.equals(id, gunId)) {
            ignoreReloadUntilIdle = selectedSlot != -1 && syncedReloading;
            selectedSlot = slot;
            gunItem = item;
            gunId = id;
            reloading = false;
            lingerUntilMs = Long.MIN_VALUE;
        }
        if (!syncedReloading) {
            ignoreReloadUntilIdle = false;
        }
        boolean active = gunItem != null && syncedReloading && !ignoreReloadUntilIdle;
        if (reloading && !active) {
            lingerUntilMs = nowMs + RELOAD_AMMO_LINGER_MS;
        }
        reloading = active;
    }

    public boolean shouldShowAmmoCount(long nowMs, boolean inspecting) {
        return gunItem != null && (inspecting || reloading || nowMs < lingerUntilMs);
    }

    /** 匹配检视轨道及其变体，例如 inspect_empty。 */
    public static boolean isInspectAnimationName(String name) {
        return name != null && name.regionMatches(true, 0, "inspect", 0, "inspect".length());
    }

    public static String formatAmmoCountForHud(String original, boolean visible) {
        return visible ? original : "---";
    }

    public void resetAll() {
        selectedSlot = -1;
        gunItem = null;
        gunId = null;
        ignoreReloadUntilIdle = false;
        reloading = false;
        lingerUntilMs = Long.MIN_VALUE;
    }
}
