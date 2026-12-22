package dimblend.experience.client.advancement;

import dimblend.experience.advancement.guide.GuideUnreadData;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/**
 * Pure animation state machine for the permanent top-left page-1 guide achievement HUD.
 *
 * <p>Only the newest earned card is displayed at a time; older unread cards are represented
 * by the {@code +(unreadCount - 1)} badge. When a new card arrives while one is visible, the
 * old card slides out to the left (~250 ms) and the newest card slides in from the left
 * (~350 ms). Arriving during a slide-out simply replaces the pending target. Opening any
 * screen or hiding the GUI temporarily freezes/hides the HUD; revealing starts a fresh
 * slide-in of the latest unread card. Opening the advancements screen collapses the HUD
 * (its in-memory unread list is cleared, the current card slides out) without touching the
 * server-side unread list; single hover-confirmed cards are removed via {@link #acknowledge}.
 * </p>
 */
public final class GuideToastHudState {
    public enum Phase {
        NONE,
        SLIDING_IN,
        VISIBLE,
        SLIDING_OUT
    }

    public static final long SLIDE_IN_MS = 350L;
    public static final long SLIDE_OUT_MS = 250L;
    private static final int MAX_TRANSITIONS_PER_UPDATE = 4;

    private List<ResourceLocation> unread = List.of();
    @Nullable
    private ResourceLocation current;
    @Nullable
    private ResourceLocation pendingTarget;
    private Phase phase = Phase.NONE;
    private long phaseStartMs;
    private float outStartFraction = -1.0F;
    private boolean obscured;

    /**
     * Apply an authoritative unread list. {@code animateReplace=true} is a fresh earn and
     * slides the old card out before showing the newest one; false is a silent sync.
     */
    public void sync(@Nullable List<ResourceLocation> incoming, boolean animateReplace, long nowMs) {
        List<ResourceLocation> normalized = GuideUnreadData.normalize(incoming);
        this.unread = normalized;
        if (obscured) {
            pendingTarget = null;
            if (normalized.isEmpty()) {
                resetVisible();
            }
            return;
        }
        ResourceLocation target = normalized.isEmpty() ? null : normalized.get(normalized.size() - 1);
        if (target == null) {
            pendingTarget = null;
            if (current != null && phase != Phase.NONE) {
                if (phase != Phase.SLIDING_OUT) {
                    startSlideOut(nowMs);
                }
            } else {
                resetVisible();
            }
            return;
        }
        if (phase == Phase.SLIDING_OUT) {
            pendingTarget = target;
            return;
        }
        if (current != null && current.equals(target) && phase != Phase.NONE) {
            return;
        }
        if (current == null || phase == Phase.NONE) {
            startSlideIn(nowMs, target);
            return;
        }
        if (animateReplace) {
            pendingTarget = target;
            startSlideOut(nowMs);
        } else {
            pendingTarget = null;
            startSlideIn(nowMs, target);
        }
    }

    /**
     * Temporarily hide while a screen or F1 is active. The unread list is retained; revealing
     * slides the latest unread card in again (or stays hidden when nothing is unread).
     */
    public void setObscured(long nowMs, boolean obscured) {
        if (this.obscured == obscured) {
            return;
        }
        this.obscured = obscured;
        pendingTarget = null;
        if (obscured) {
            return;
        }
        if (unread.isEmpty()) {
            resetVisible();
            return;
        }
        startSlideIn(nowMs, unread.get(unread.size() - 1));
    }

    /**
     * The player opened the advancements screen: collapse the HUD only — clear the HUD's
     * in-memory unread list and slide the current card out. Server-side unread is untouched
     * (cards are removed one at a time via {@link #acknowledge} once hover-confirmed).
     */
    public void onAdvancementsOpened(long nowMs) {
        this.unread = List.of();
        this.pendingTarget = null;
        if (current == null || phase == Phase.NONE) {
            resetVisible();
            return;
        }
        if (phase != Phase.SLIDING_OUT) {
            startSlideOut(nowMs);
        }
    }

    /**
     * Single-card acknowledgement (the player hover-confirmed this card): remove just that id
     * from the HUD's unread list so it cannot reappear before the next sync. If it was not in
     * the list this is a no-op. Hidden HUDs do not animate (revealing slides in the latest
     * remaining unread, or stays hidden when none remain); visible HUDs slide the current card
     * out when nothing remains or slide in the next newest unread card.
     */
    public void acknowledge(@Nullable ResourceLocation cardId, long nowMs) {
        if (cardId == null || unread.isEmpty() || !unread.contains(cardId)) {
            return;
        }
        List<ResourceLocation> remaining = new ArrayList<>(unread.size() - 1);
        for (ResourceLocation id : unread) {
            if (!id.equals(cardId)) {
                remaining.add(id);
            }
        }
        this.unread = GuideUnreadData.normalize(remaining);
        if (!cardId.equals(current) && !cardId.equals(pendingTarget)) {
            return;
        }
        pendingTarget = null;
        if (obscured) {
            resetVisible();
            return;
        }
        ResourceLocation target = unread.isEmpty() ? null : unread.get(unread.size() - 1);
        if (target == null) {
            if (current != null && phase != Phase.NONE) {
                if (phase != Phase.SLIDING_OUT) {
                    startSlideOut(nowMs);
                }
            } else {
                resetVisible();
            }
            return;
        }
        startSlideIn(nowMs, target);
    }

    /** Disconnect / logout: drop all in-memory state so worlds never leak into each other. */
    public void onLogout() {
        this.unread = List.of();
        this.obscured = false;
        resetVisible();
    }

    public void update(long nowMs) {
        if (obscured) {
            return;
        }
        for (int guard = 0; guard < MAX_TRANSITIONS_PER_UPDATE; guard++) {
            switch (phase) {
                case NONE, VISIBLE -> {
                    return;
                }
                case SLIDING_IN -> {
                    long end = phaseStartMs + SLIDE_IN_MS;
                    if (nowMs < end) {
                        return;
                    }
                    phase = Phase.VISIBLE;
                    phaseStartMs = end;
                    outStartFraction = 0.0F;
                    return;
                }
                case SLIDING_OUT -> {
                    long end = phaseStartMs + SLIDE_OUT_MS;
                    if (nowMs < end) {
                        return;
                    }
                    if (pendingTarget != null) {
                        ResourceLocation next = pendingTarget;
                        pendingTarget = null;
                        current = next;
                        phase = Phase.SLIDING_IN;
                        phaseStartMs = end;
                        outStartFraction = -1.0F;
                    } else {
                        resetVisible();
                        return;
                    }
                }
            }
        }
    }

    /** Horizontal offset fraction: -1 = fully offscreen left, 0 = resting position. */
    public float horizontalFraction(long nowMs) {
        update(nowMs);
        return fractionAt(nowMs);
    }

    public List<ResourceLocation> unread() {
        return unread;
    }

    public int unreadCount() {
        return unread.size();
    }

    /** Number shown in the badge; only drawn when {@code badgeCount() >= 1}. */
    public int badgeCount() {
        return Math.max(0, unread.size() - 1);
    }

    @Nullable
    public ResourceLocation current() {
        return current;
    }

    public Phase phase() {
        return phase;
    }

    public boolean isObscured() {
        return obscured;
    }

    private void startSlideIn(long nowMs, ResourceLocation target) {
        current = target;
        pendingTarget = null;
        phase = Phase.SLIDING_IN;
        phaseStartMs = nowMs;
        outStartFraction = -1.0F;
    }

    private void startSlideOut(long nowMs) {
        outStartFraction = fractionAt(nowMs);
        phase = Phase.SLIDING_OUT;
        phaseStartMs = nowMs;
    }

    private void resetVisible() {
        current = null;
        pendingTarget = null;
        phase = Phase.NONE;
        outStartFraction = -1.0F;
    }

    private float fractionAt(long nowMs) {
        return switch (phase) {
            case NONE -> -1.0F;
            case VISIBLE -> 0.0F;
            case SLIDING_IN -> -1.0F + easeOutCubic(progress(nowMs, SLIDE_IN_MS));
            case SLIDING_OUT -> outStartFraction
                    + (-1.0F - outStartFraction) * easeInOutCubic(progress(nowMs, SLIDE_OUT_MS));
        };
    }

    private float progress(long nowMs, long durationMs) {
        if (durationMs <= 0L) {
            return 1.0F;
        }
        double raw = (nowMs - phaseStartMs) / (double) durationMs;
        return (float) Math.clamp(raw, 0.0D, 1.0D);
    }

    private static float easeOutCubic(float t) {
        float inverse = 1.0F - t;
        return 1.0F - inverse * inverse * inverse;
    }

    private static float easeInOutCubic(float t) {
        if (t < 0.5F) {
            return 4.0F * t * t * t;
        }
        float inverse = -2.0F * t + 2.0F;
        return 1.0F - inverse * inverse * inverse / 2.0F;
    }
}
