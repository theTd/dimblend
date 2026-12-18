package dimblend.experience.advancement.guide;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/**
 * Persistent list of unread page-1 guide advancement cards for one player.
 *
 * <p>Order is earn order, oldest first, newest at the end; duplicates are removed keeping the
 * last occurrence. The list is bounded to {@link #MAX_UNREAD} entries so a corrupted packet or
 * NBT tag cannot grow it without limit.</p>
 */
public record GuideUnreadData(List<ResourceLocation> unread) {
    public static final int MAX_UNREAD = 512;
    public static final GuideUnreadData EMPTY = new GuideUnreadData(List.of());
    public static final Codec<GuideUnreadData> CODEC = ResourceLocation.CODEC.listOf()
            .xmap(GuideUnreadData::new, GuideUnreadData::unread);

    public GuideUnreadData {
        unread = normalize(unread);
    }

    public static GuideUnreadData of(@Nullable List<ResourceLocation> ids) {
        return ids == null || ids.isEmpty() ? EMPTY : new GuideUnreadData(ids);
    }

    /** Deduplicates keeping the last occurrence, preserves last-occurrence order, and caps the tail. */
    public static List<ResourceLocation> normalize(@Nullable List<ResourceLocation> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Map<ResourceLocation, Boolean> unique = new LinkedHashMap<>();
        for (ResourceLocation id : ids) {
            if (id == null) {
                continue;
            }
            // Re-inserting moves the id to the end so the newest occurrence wins.
            unique.remove(id);
            unique.put(id, Boolean.TRUE);
        }
        List<ResourceLocation> ordered = new ArrayList<>(unique.keySet());
        if (ordered.size() > MAX_UNREAD) {
            ordered = new ArrayList<>(ordered.subList(ordered.size() - MAX_UNREAD, ordered.size()));
        }
        return Collections.unmodifiableList(ordered);
    }

    public boolean isEmpty() {
        return unread.isEmpty();
    }

    public GuideUnreadData plus(@Nullable ResourceLocation id) {
        if (id == null) {
            return this;
        }
        List<ResourceLocation> next = new ArrayList<>(unread.size() + 1);
        next.addAll(unread);
        next.add(id);
        return new GuideUnreadData(next);
    }

    public GuideUnreadData without(@Nullable ResourceLocation id) {
        if (id == null || unread.isEmpty() || !unread.contains(id)) {
            return this;
        }
        List<ResourceLocation> next = new ArrayList<>(unread.size() - 1);
        for (ResourceLocation existing : unread) {
            if (!existing.equals(id)) {
                next.add(existing);
            }
        }
        return new GuideUnreadData(next);
    }
}
