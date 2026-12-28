package dimblend.experience.client.ponder;

import dimblend.experience.headlight.HeadlightLavaMath;
import net.createmod.ponder.foundation.PonderScene;
import net.createmod.ponder.foundation.instruction.TickingInstruction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;

/**
 * 探照灯标定熔岩的橙色脉冲轮廓。{@code PonderPalette} 没有橙色，且它的轮廓不会脉动，
 * 所以单独写一条非阻塞指令；颜色与实机描边同源（{@link HeadlightLavaMath}）。
 */
final class LavaMarkInstruction extends TickingInstruction {
    private static final int PULSE_TICKS = 20;
    private final AABB box;

    LavaMarkInstruction(AABB box, int ticks) {
        super(false, ticks);
        this.box = box;
    }

    @Override
    public void tick(PonderScene scene) {
        super.tick(scene);
        float wave = 0.5F + 0.5F * Mth.cos(Mth.TWO_PI * (totalTicks - remainingTicks) / PULSE_TICKS);
        float brightness = Mth.lerp(wave, 0.6F, 1.0F);
        scene.getOutliner().chaseAABB(this, box)
                .lineWidth(Mth.lerp(wave, 0.04F, 0.09F))
                .colored(Mth.color(HeadlightLavaMath.RED * brightness, HeadlightLavaMath.GREEN * brightness,
                        HeadlightLavaMath.BLUE * brightness));
    }
}
