package dimblend.experience.compat.tavern;

import com.mojang.logging.LogUtils;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;
import org.slf4j.Logger;

/**
 * Event-bus glue for the four-use bottle model: patches the default components of the tracked
 * bottles and reconciles the shipped id list against the loaded
 * {@code #kaleidoscope_tavern:cocktail_ingredient} tag.
 *
 * <p>The patch has to happen in {@link ModifyDefaultComponentsEvent}: it is posted by
 * {@code RegistrationEvents} while items are still being finalised, on the MOD bus, on both
 * physical sides, and it is the last moment where {@code Item#components} is mutable
 * ({@code Item#modifyDefaultComponentsFrom} throws {@code IllegalStateException} once
 * {@code canModifyComponents()} turns false). Datapack tags are bound only later
 * ({@code TagsUpdatedEvent}), so the item list cannot be derived from the tag at patch time; it
 * ships as {@code data/dimblend_experience/wine/shaker_durability_ids.json} and is audited
 * afterwards. Never patch item prototypes inside {@code TagsUpdatedEvent}: stacks decoded or cached
 * before that reload would keep the old prototype and fork the item.</p>
 *
 * <p>The whole three-component set goes in one patch — {@code MAX_STACK_SIZE = 1},
 * {@code MAX_DAMAGE = 4}, {@code DAMAGE = 0} — because either check alone would throw:
 * {@code Item.Properties#validateComponents} rejects {@code DAMAGE} present with
 * {@code MAX_STACK_SIZE > 1}, and {@code ItemStack#validateComponents} rejects
 * {@code MAX_DAMAGE} present with {@code MAX_STACK_SIZE > 1}. Other components (food, brew level,
 * the drink group, the item's own {@code craftRemainder}) are left untouched.</p>
 */
public final class WineComponentDefaults {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The ingredient tag the shaker validates against; also the audit source of truth. */
    public static final TagKey<Item> COCKTAIL_INGREDIENT =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", "cocktail_ingredient"));

    /** MOD-bus handler for {@link ModifyDefaultComponentsEvent}. */
    public static void onModifyDefaultComponents(ModifyDefaultComponentsEvent event) {
        Set<ResourceLocation> ids = WineDurability.trackedIds();
        if (ids.isEmpty()) {
            LOGGER.error("[wine] {} could not be read; drink durability stays off", WineDurability.ID_LIST_RESOURCE);
            return;
        }
        event.modifyMatching(item -> ids.contains(BuiltInRegistries.ITEM.getKey(item)), builder -> builder
                .set(DataComponents.MAX_STACK_SIZE, 1)
                .set(DataComponents.MAX_DAMAGE, WineDurability.MAX_DAMAGE)
                .set(DataComponents.DAMAGE, 0));
        LOGGER.info("[wine] drink durability applied to {} tracked bottle ids", ids.size());
    }

    /**
     * Startup / reload reconciliation. Call after item tags are bound (for example from
     * {@code TagsUpdatedEvent} or {@code ServerStartedEvent}); a mismatch means the pack changed
     * its {@code #cocktail_ingredient} membership since the list was generated, and the list must be
     * regenerated and both sides restarted — the prototypes cannot be re-patched at runtime.
     *
     * @return {@code true} when the shipped list and the loaded tag agree
     */
    public static boolean auditAgainstLoadedTag() {
        Set<ResourceLocation> resolved = new LinkedHashSet<>();
        BuiltInRegistries.ITEM.getTag(COCKTAIL_INGREDIENT).ifPresent(named -> named.forEach(holder ->
                holder.unwrapKey().ifPresent(key -> resolved.add(key.location()))));
        if (resolved.isEmpty()) {
            LOGGER.warn("[wine] #{} did not resolve; skipping the id-list audit",
                    COCKTAIL_INGREDIENT.location());
            return true;
        }
        WineDurability.Audit audit = WineDurability.auditAgainstResolved(resolved);
        if (!audit.inSync()) {
            LOGGER.warn("[wine] id list and #{} disagree; regenerate shaker_durability_ids.json and restart both sides."
                            + " tracked-but-not-tagged={} tagged-but-not-tracked={}",
                    COCKTAIL_INGREDIENT.location(), audit.trackedButNotTagged(), audit.taggedButNotTracked());
        }
        return audit.inSync();
    }

    private WineComponentDefaults() {
    }
}
