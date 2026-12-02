package dimblend.experience.compat.tacz.ammomod.client;

import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import dimblend.experience.compat.tacz.ammomod.AmmoModRules;

/** Removes the capacity lines from ammo-mod tooltips. */
public final class AmmoModTooltipSupport {

    /** 弹种才删容量行；真扩容弹匣照旧显示「弹药容量」。 */
    public static void stripCapacityLines(List<Component> components, String attachmentId) {
        if (components == null || !AmmoModRules.shouldHideCapacityLines(attachmentId)) {
            return;
        }
        components.removeIf(AmmoModTooltipSupport::isCapacityLine);
    }

    private static boolean isCapacityLine(Component component) {
        if (component == null) {
            return false;
        }
        return component.getContents() instanceof TranslatableContents contents
                && AmmoModRules.isCapacityLineKey(contents.getKey());
    }

    private AmmoModTooltipSupport() {
    }
}
