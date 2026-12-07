package dimblend.experience.compat.tavern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

/**
 * Kaleidoscope Tavern drink durability: every bottle that the shaker accepts carries four uses.
 *
 * <p>Scanned scope (2026-12-05, resolved from the pack on disk): all {@code *kaleidoscope*.jar}
 * item tags, including the built-in pack {@code packs/kaleidoscope_twilight/data/...}, with
 * {@code #kaleidoscope_tavern:cocktail_ingredient} expanded recursively. Intersecting that tag
 * with the registered {@code DrinkBlockItem} / {@code SculkBrewItem} / {@code BottledDrinkItem}
 * items yields 111 bottles: tavern 23, world liquor 19, dim wine 53, twilight 14, sculk 1
 * ({@code SculkBrewItem}, added by our own {@code required:false} tag entry), {@code smc:ice_tea} 1.</p>
 *
 * <p>Deliberately <b>not</b> tracked: {@code vinegar} / {@code watermelon_juice} (brewLevel 0,
 * never shaker-legal), {@code molotov} and {@code minecraft:potion} (not bottle wine, and the
 * shaker would otherwise accept potions through {@code BottleBlockItem#isValidForShaker}'s
 * non-bottle fallthrough), {@code healing_elixir} (healing item, kept as a normal stack).</p>
 *
 * <p>Durability model: {@code MAX_DAMAGE = 4} and {@code DAMAGE} counts <i>uses already spent</i>,
 * so a fresh bottle has damage 0 and the fourth drink (damage 3) consumes the bottle and hands
 * back exactly one empty bottle. {@code MAX_STACK_SIZE} must become 1 because vanilla rejects a
 * stackable-and-damageable item twice: at construction ({@code Item#buildAndValidateComponents})
 * and at load/command time ({@code ItemStack#validateComponents}).</p>
 *
 * <p>The id list ships as a mod resource ({@code data/dimblend_experience/wine/shaker_durability_ids.json})
 * because default components have to be patched during {@code ModifyDefaultComponentsEvent}, long
 * before any datapack tag exists. A datapack that later changes {@code #cocktail_ingredient} needs
 * a list recompute plus a restart; {@link #auditAgainstResolved(Collection)} is the intended
 * startup/reload reconciliation hook.</p>
 */
public final class WineDurability {

    /** {@code MAX_DAMAGE} = number of uses a full bottle holds. */
    public static final int MAX_DAMAGE = 4;

    /** Uses a full bottle holds (same number as {@link #MAX_DAMAGE}). */
    public static final int MAX_USES = MAX_DAMAGE;

    /** Resource path (mod jar, not a registry path) holding the generated id list. */
    public static final String ID_LIST_RESOURCE = "data/dimblend_experience/wine/shaker_durability_ids.json";

    /**
     * Tag members the id list deliberately excludes (see the class Javadoc): {@code minecraft:potion}
     * (not bottle wine; the shaker would accept it through the non-bottle fallthrough), {@code
     * kaleidoscope_dim_wine:healing_elixir} (healing item, kept as a normal stack) and {@code
     * kaleidoscope_dim_wine:crimson_grape} (a colour-carrying ingredient, not a drink).
     */
    private static final Set<ResourceLocation> EXEMPT_TAG_MEMBERS = Set.of(
            ResourceLocation.withDefaultNamespace("potion"),
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_dim_wine", "healing_elixir"),
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_dim_wine", "crimson_grape"));

    private static final Logger LOGGER = LogUtils.getLogger();

    private static volatile Set<ResourceLocation> trackedIds;

    /** Result of comparing the shipped list with a resolved tag snapshot. */
    public record Audit(Set<ResourceLocation> trackedButNotTagged, Set<ResourceLocation> taggedButNotTracked,
                        boolean inSync) {
    }

    /** All tracked bottle ids, loaded once from {@link #ID_LIST_RESOURCE}. */
    public static Set<ResourceLocation> trackedIds() {
        Set<ResourceLocation> ids = trackedIds;
        if (ids != null) {
            return ids;
        }
        synchronized (WineDurability.class) {
            if (trackedIds == null) {
                trackedIds = loadTrackedIds();
            }
            return trackedIds;
        }
    }

    public static boolean isTrackedId(ResourceLocation id) {
        return id != null && trackedIds().contains(id);
    }

    public static boolean isTrackedItem(Item item) {
        return item != null && isTrackedId(BuiltInRegistries.ITEM.getKey(item));
    }

    public static boolean isTracked(ItemStack stack) {
        return stack != null && !stack.isEmpty() && isTrackedItem(stack.getItem());
    }

    /** Damage a stack would carry after one more use (clamped to {@link #MAX_DAMAGE}). */
    public static int damageAfterUse(int damageValue) {
        return Math.min(MAX_DAMAGE, Math.max(0, damageValue) + 1);
    }

    /**
     * {@code true} when this use is the last one: the bottle is consumed (vanilla shrink) and the
     * empty bottle is handed back. {@code damage} is the value <b>before</b> the use.
     */
    public static boolean spendsLastUse(int damageValue) {
        return Math.max(0, damageValue) >= MAX_DAMAGE - 1;
    }

    /** Remaining uses for a stack carrying {@code damageValue}. */
    public static int usesLeft(int damageValue) {
        return MAX_DAMAGE - Math.min(MAX_DAMAGE, Math.max(0, damageValue));
    }

    /** Damage a stored bottle may carry; out-of-range legacy values are clamped, never dropped. */
    public static int clampDamage(int damageValue) {
        return Math.min(MAX_DAMAGE - 1, Math.max(0, damageValue));
    }

    /**
     * Reconciles the shipped list with a resolved {@code #kaleidoscope_tavern:cocktail_ingredient}
     * snapshot. Purely informational: the caller logs a WARN when {@link Audit#inSync()} is false and
     * a restart+recompute is required.
     *
     * <p>Two legitimate differences are not drift: (1) ids whose item is not registered in this pack
     * — dim_wine ships its Bumblezone series as {@code required:false} tag entries, so a pack
     * without that mod resolves the tag without them; (2) tag members the generation step left out
     * on purpose ({@link #EXEMPT_TAG_MEMBERS}). Filtering both keeps the audit quiet on a matching
     * pack while still catching real membership drift.</p>
     */
    public static Audit auditAgainstResolved(Collection<ResourceLocation> tagResolvedIds) {
        return auditAgainstResolved(tagResolvedIds, id -> BuiltInRegistries.ITEM.containsKey(id));
    }

    /**
     * Testable core of {@link #auditAgainstResolved(Collection)}: {@code registered} answers
     * "does this pack have the item?" and lets unit tests run without a bootstrapped registry.
     */
    static Audit auditAgainstResolved(Collection<ResourceLocation> tagResolvedIds, Predicate<ResourceLocation> registered) {
        Set<ResourceLocation> tracked = new LinkedHashSet<>();
        for (ResourceLocation id : trackedIds()) {
            if (registered.test(id)) {
                tracked.add(id);
            }
        }
        Set<ResourceLocation> tagged = new LinkedHashSet<>(tagResolvedIds);
        tagged.removeAll(EXEMPT_TAG_MEMBERS);
        Set<ResourceLocation> trackedOnly = new LinkedHashSet<>(tracked);
        trackedOnly.removeAll(tagged);
        Set<ResourceLocation> taggedOnly = new LinkedHashSet<>(tagged);
        taggedOnly.removeAll(tracked);
        return new Audit(Collections.unmodifiableSet(trackedOnly), Collections.unmodifiableSet(taggedOnly),
                trackedOnly.isEmpty() && taggedOnly.isEmpty());
    }

    // ---------------------------------------------------------------- loading

    private static Set<ResourceLocation> loadTrackedIds() {
        InputStream stream = openResource();
        if (stream == null) {
            LOGGER.error("[wine] missing resource {} in the dimblend_experience jar", ID_LIST_RESOURCE);
            return Set.of();
        }
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return parse(reader);
        } catch (IOException | RuntimeException e) {
            // a broken list means "no durability" rather than a crash inside item registration
            LOGGER.error("[wine] failed to read {}: {}", ID_LIST_RESOURCE, e.toString());
            return Set.of();
        }
    }

    private static InputStream openResource() {
        ClassLoader own = WineDurability.class.getClassLoader();
        InputStream stream = own == null ? null : own.getResourceAsStream(ID_LIST_RESOURCE);
        if (stream != null) {
            return stream;
        }
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return context == null ? null : context.getResourceAsStream(ID_LIST_RESOURCE);
    }

    /**
     * Parses the id list. Accepts either a bare JSON array or an object with an {@code ids} array
     * (the shipped form carries a {@code comment}/{@code generated} header next to {@code ids}).
     * Unknown or malformed ids are skipped with a WARN instead of failing the whole list.
     */
    static Set<ResourceLocation> parse(Reader reader) {
        JsonElement root = JsonParser.parseReader(reader);
        JsonArray array;
        if (root.isJsonArray()) {
            array = root.getAsJsonArray();
        } else if (root.isJsonObject()) {
            JsonObject object = root.getAsJsonObject();
            JsonElement ids = object.get("ids");
            if (ids == null || !ids.isJsonArray()) {
                throw new IllegalStateException("expected an 'ids' array");
            }
            array = ids.getAsJsonArray();
        } else {
            throw new IllegalStateException("expected a JSON array or object");
        }
        List<ResourceLocation> parsed = new ArrayList<>(array.size());
        for (JsonElement element : array) {
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
                LOGGER.warn("[wine] skipping non-string id entry {}", element);
                continue;
            }
            String raw = element.getAsString();
            // ResourceLocation.tryParse("") happily yields "minecraft:", which is not a bottle id.
            if (raw.isBlank()) {
                LOGGER.warn("[wine] skipping blank id entry");
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(raw);
            if (id == null) {
                LOGGER.warn("[wine] skipping malformed id '{}'", raw);
                continue;
            }
            parsed.add(id);
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(parsed));
    }

    private WineDurability() {
    }
}
