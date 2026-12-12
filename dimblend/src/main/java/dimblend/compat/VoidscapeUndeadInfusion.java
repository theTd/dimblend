package dimblend.compat;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

/**
 * Optional Voidscape integration for the Infuser's world-wide undead effect.
 *
 * <p>Voidscape's own infuser only reaches the living entities inside its 6-block box. This bridge
 * extends that reach to every loaded undead on the server, but <b>without</b> infusing them: it only
 * writes {@link #MARK}, the flag {@link #onLivingDrops(LivingDropsEvent)} reads when rolling the
 * extra {@code voidscape:ethereal_essence} drop. Remote undead therefore never gain insanity and never
 * take the infuser's damage — the mod's tooltip ("extra malice toward all undead in the world") stays
 * true for the drop, and the machine still counts as "having done work" while it marks new undead.
 *
 * <p>No Voidscape class is referenced statically (the mod is a runtime-only dependency here): the
 * private {@code processTick} field is resolved reflectively, and the drop hook looks the essence item
 * up in the registry instead of touching a Voidscape item constant.
 */
public final class VoidscapeUndeadInfusion {
    public static final String MARK = "dimblend:void_infused_undead";
    private static final ResourceLocation ESSENCE =
            ResourceLocation.fromNamespaceAndPath("voidscape", "ethereal_essence");
    private static final ThreadLocal<Boolean> REMOTE_PROCESSED = ThreadLocal.withInitial(() -> false);
    private static volatile Field processTickField;
    private static volatile boolean processTickResolved;

    private VoidscapeUndeadInfusion() {}

    public static boolean shouldDropBonusEssence(float roll) {
        return roll < 0.10F;
    }

    /**
     * 只有“此前没有标记过的亡灵”才算这一轮灌注器干了活。旧实现按灌注值判断，亡灵一旦饱到 200
     * 以上机器就自然停摆；现在不灌注了，若把“已标记”也当成功，机器会永远每 40 tick 烧 1 mB
     * 虚空流体而没有任何新效果。按新标记判定既保留了“扫一遍世界”的节奏，也让没有新亡灵时机器停回
     * 80 tick 的待机。
     */
    static boolean shouldMark(boolean alreadyMarked) {
        return !alreadyMarked;
    }

    public static void onInfuserTickHead(Level level, BlockPos pos, BlockEntity be) {
        REMOTE_PROCESSED.set(false);
        if (!(level instanceof ServerLevel server) || level.hasNeighborSignal(pos)) {
            return;
        }
        Field processTick = processTickField();
        if (processTick == null || readProcessTick(processTick, be) != 1) {
            return;
        }
        REMOTE_PROCESSED.set(markEveryLoadedUndead(server));
    }

    /**
     * Vanilla {@code InfuserBlockEntity#tick} falls back to an 80-tick idle when its 6-block scan found
     * nothing to infuse. Marking remote undead is work too, so it must feed the same flag — otherwise a
     * machine that only reaches far-away undead would never finish a cycle.
     */
    public static boolean mergeProcessResult(AtomicBoolean localProcess) {
        boolean remote = REMOTE_PROCESSED.get();
        REMOTE_PROCESSED.remove();
        return localProcess.get() || remote;
    }

    private static boolean markEveryLoadedUndead(ServerLevel source) {
        boolean marked = false;
        for (ServerLevel level : source.getServer().getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (!(entity instanceof LivingEntity living)
                        || !living.isAlive()
                        || !living.getType().is(EntityTypeTags.UNDEAD)) {
                    continue;
                }
                CompoundTag data = living.getPersistentData();
                if (!shouldMark(data.getBoolean(MARK))) {
                    continue;
                }
                data.putBoolean(MARK, true);
                marked = true;
            }
        }
        return marked;
    }

    private static int readProcessTick(Field processTick, BlockEntity be) {
        try {
            return processTick.getInt(be);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return -1;
        }
    }

    private static Field processTickField() {
        if (processTickResolved) {
            return processTickField;
        }
        synchronized (VoidscapeUndeadInfusion.class) {
            if (processTickResolved) {
                return processTickField;
            }
            try {
                Field field = Class.forName("tamaized.voidscape.block.entity.InfuserBlockEntity")
                        .getDeclaredField("processTick");
                field.setAccessible(true);
                processTickField = field;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                processTickField = null;
            }
            processTickResolved = true;
            return processTickField;
        }
    }

    public static void onLivingDrops(LivingDropsEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide()
                || !entity.getType().is(EntityTypeTags.UNDEAD)
                || !entity.getPersistentData().getBoolean(MARK)
                || !shouldDropBonusEssence(entity.getRandom().nextFloat())) {
            return;
        }
        BuiltInRegistries.ITEM.getOptional(ESSENCE).ifPresent(item -> event.getDrops().add(
                new ItemEntity(entity.level(), entity.getX(), entity.getY(), entity.getZ(), new ItemStack(item, 1))));
    }
}
