package dimblend.experience.client;

import dimblend.experience.compat.connected.LinkedTransmitterDebugSettings;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.CommonInputs;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import org.lwjgl.glfw.GLFW;

/**
 * {@code Mods -&gt; DimBlend Experience -&gt; Config} 打开的客户端设置界面（q2_hum = R16_SLIDER）。
 *
 * <h2>为什么要有这个类</h2>
 * <p>NeoForge 自己会给注册过 {@code ModConfig} 的模组生成 {@link ConfigurationScreen}，
 * 但它把 {@code DoubleValue} 渲染成<b>输入框</b>而不是滑条，也没有「实时试听」这条路。
 * 用户选的是「16 格 + 独立音量滑条（默认 30%）」，所以这里自己画一个只放两项的界面，
 * 再留一个按钮跳进通用 TOML 面板（{@code linkedTransmitterDiagnostics} 与将来新增的项都在那儿）。</p>
 *
 * <h2>注册路径</h2>
 * <p>{@code ModListScreen} 的 Config 按钮只认 {@code IConfigScreenFactory}
 * （{@code ModListScreen.java:373}：{@code configButton.active = IConfigScreenFactory.getForMod(...).isPresent()}），
 * 所以 {@code DimBlendClient.onClientSetup} 里用
 * {@code ModContainer#registerExtensionPoint(IConfigScreenFactory.class, ...)} 挂上这个类的构造器。
 * 构造器签名必须与 {@code IConfigScreenFactory#createScreen(ModContainer, Screen)} 一致。</p>
 *
 * <h2>滑条的实时与落盘</h2>
 * <ul>
 *   <li>{@code VolumeSlider#applyValue()}：拖动中只改内存（{@code setSaberHumVolume(value, false)}），
 *       手里那把亮着的光剑下一 tick 就能听出变化——不按像素写磁盘。</li>
 *   <li>{@code VolumeSlider#onRelease(double, double)}：松手写 TOML。</li>
 *   <li>{@code onClose()}/{@code Done}：再写一次，覆盖「键盘方向键微调」这种不经过
 *       {@code onRelease} 的路径。</li>
 *   <li><b>{@code volumeDirty} 闸门</b>：上面每条落盘路径都先过 {@link #saveSliderVolume()}
 *       里的标脏判断。滑条只表现 1% 网格，玩家手写 TOML 的 {@code 0.001} 在界面上只能显示 0%，
 *       若关闭时照抄滑条值就等于把这份精细值抹平——所以「打开又关掉、一个像素没碰」
 *       必须原样保留磁盘内容。</li>
 * </ul>
 * <p>开关关掉时滑条仍然可用（只是不出声）：先调音量再打开开关是正常顺序，
 * 灰掉反而逼玩家先去开开关。</p>
 */
public final class DimBlendExperienceConfigScreen extends Screen {

    /** 本界面所有翻译键的公共前缀。 */
    private static final String KEY = "screen.dimblend_experience.config";
    private static final int WIDGET_WIDTH = 220;
    private static final int WIDGET_HEIGHT = 20;
    private static final int ROW_STEP = 26;

    private final ModContainer modContainer;
    private final Screen parent;

    private CycleButton<Boolean> humToggle;
    private VolumeSlider volumeSlider;

    public DimBlendExperienceConfigScreen(ModContainer modContainer, Screen parent) {
        super(Component.translatable(KEY + ".title"));
        this.modContainer = modContainer;
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = (this.width - WIDGET_WIDTH) / 2;
        int y = this.height / 2 - 56;

        // 注意：CycleButton 每次换值都会 updateTooltip() 覆盖手设的提示，所以 tooltip 必须
        // 从 builder 的 withTooltip 走，而不是 create 之后再 setTooltip。
        this.humToggle = this.addRenderableWidget(
                CycleButton.onOffBuilder(LinkedTransmitterDebugSettings.saberHumEnabled())
                        .withTooltip(value -> Tooltip.create(Component.translatable(KEY + ".toggle.tooltip")))
                        .create(left, y, WIDGET_WIDTH, WIDGET_HEIGHT,
                                Component.translatable(KEY + ".toggle"),
                                (button, value) -> LinkedTransmitterDebugSettings.setSaberHumEnabled(value)));
        y += ROW_STEP;

        this.volumeSlider = this.addRenderableWidget(new VolumeSlider(
                left, y, WIDGET_WIDTH, WIDGET_HEIGHT,
                LinkedTransmitterDebugSettings.saberHumVolume()));
        this.volumeSlider.setTooltip(Tooltip.create(Component.translatable(KEY + ".volume.tooltip")));
        y += ROW_STEP;

        this.addRenderableWidget(Button.builder(
                        Component.translatable(KEY + ".reset"),
                        button -> this.resetDefaults())
                .bounds(left, y, WIDGET_WIDTH, WIDGET_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable(KEY + ".reset.tooltip")))
                .build());
        y += ROW_STEP;

        // 通用 TOML 面板：ConfigurationScreen 的父屏就是 this，它自己的 Done/Esc 会 setScreen(parent)。
        this.addRenderableWidget(Button.builder(
                        Component.translatable(KEY + ".all_settings"),
                        button -> {
                            this.saveSliderVolume();
                            if (this.modContainer != null) {
                                this.minecraft.setScreen(new ConfigurationScreen(this.modContainer, this));
                            }
                        })
                .bounds(left, y, WIDGET_WIDTH, WIDGET_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable(KEY + ".all_settings.tooltip")))
                .build());
        y += ROW_STEP;

        this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose())
                .bounds(left, y, WIDGET_WIDTH, WIDGET_HEIGHT)
                .build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, this.height / 2 - 82, 0xFFFFFFFF);
    }

    /** Esc / Done：若用户动过滑条就先落盘，再回上一层（{@code ModListScreen}）。 */
    @Override
    public void onClose() {
        this.saveSliderVolume();
        this.minecraft.setScreen(this.parent);
    }

    /** 配置界面里不需要暂停单人游戏（和原版选项屏一致）。 */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void resetDefaults() {
        LinkedTransmitterDebugSettings.resetSaberHumDefaults();
        // 两个控件的显示同步刷新：不重建整个界面，免得丢掉键盘焦点。
        // CycleButton#setValue 不会回调 onValueChange，所以不会重复写一遍配置。
        if (this.humToggle != null) {
            this.humToggle.setValue(LinkedTransmitterDebugSettings.saberHumEnabled());
        }
        if (this.volumeSlider != null) {
            // Reset 是明确的用户意图（哪怕当前值恰好等于默认值），必须标脏：
            // 否则「手改 TOML 成 0.001 -> 开界面 -> 点 Reset -> 关闭」会把重置结果丢掉。
            this.volumeSlider.resetTo(LinkedTransmitterDebugSettings.saberHumVolume());
        }
    }

    /**
     * 落盘滑条值——<b>只在用户真的动过滑条时</b>。
     *
     * <p>{@code onRelease}、{@code Done}、{@link #onClose()} 与「More Settings」按钮都走这里；
     * 未标脏（打开界面直接关）就直接返回，磁盘上玩家手写的精度一点不动。</p>
     */
    private void saveSliderVolume() {
        if (this.volumeSlider == null || !this.volumeSlider.takeDirty()) {
            return;
        }
        LinkedTransmitterDebugSettings.setSaberHumVolume(this.volumeSlider.getNormalizedValue(), true);
    }

    /**
     * 0% - 100% 的整数百分比滑条。
     *
     * <p>拖动/点击时把值吸附到 {@code 1/100} 网格：TOML 里落的是 {@code 0.30} 这种干净数字，
     * 而不是 {@code 0.30000000000000004}，显示与 {@code applyValue} 都用吸附后的值。
     * 但<b>构造时只夹到 {@code [0,1]}、不吸附</b>——界面只负责显示（{@code 0.001} 显示成 0%），
     * 没人在界面上动过就不该改动配置里的精细值。</p>
     *
     * <p>{@link #volumeDirty} 是这个约定的开关：打开界面时 {@code false}，只有用户真的拖/点滑条、
     * 在滑条上按左右键、或点 Reset 才置 {@code true}；{@code false} 时任何落盘路径都不写磁盘。</p>
     *
     * <p>非静态内部类：落盘只留 {@code DimBlendExperienceConfigScreen#saveSliderVolume()}
     * 一条路径，{@code onRelease} 也走它。</p>
     */
    private final class VolumeSlider extends AbstractSliderButton {

        /** 用户是否真的动过这个滑条；{@code false} 时关闭界面绝不覆盖 TOML 里的手写值。 */
        private boolean volumeDirty;

        /**
         * 基类 {@code AbstractSliderButton#canChangeValue} 的本地镜像（那份字段是 private，
         * 子类读不到）：只有它为真时方向键才该改值，语义与基类完全一致。
         */
        private boolean arrowAdjusting;

        VolumeSlider(int x, int y, int width, int height, double value) {
            // 只夹到 [0,1]（防止越界把把手画到滑条外），不吸附到 1% 网格。
            super(x, y, width, height, Component.empty(), Mth.clamp(value, 0.0D, 1.0D));
            this.updateMessage();
        }

        double getNormalizedValue() {
            return this.value;
        }

        /** 取走「用户动过滑条」标记：拿到 {@code true} 的调用方负责落盘。 */
        boolean takeDirty() {
            boolean dirty = this.volumeDirty;
            this.volumeDirty = false;
            return dirty;
        }

        /** Reset 按钮专用：同步显示、标脏，并做一次实时试听。 */
        void resetTo(double value) {
            this.value = Mth.clamp(value, 0.0D, 1.0D);
            this.updateMessage();
            this.volumeDirty = true;
            LinkedTransmitterDebugSettings.setSaberHumVolume(this.value, false);
        }

        @Override
        protected void applyValue() {
            // 鼠标拖动/点击：吸附到 1% 网格、标脏、实时试听。
            // {@code updateMessage} 紧跟在本方法之后由基类 {@code setValue} 调用，不在这里重复。
            this.value = snap(this.value);
            this.volumeDirty = true;
            LinkedTransmitterDebugSettings.setSaberHumVolume(this.value, false);
        }

        /**
         * 左右键按整数百分比走 ±1。
         *
         * <p>基类的步长是 {@code ±1/(width-8)}（220 宽时约 ±0.47%），连 1% 都不到，
         * 再被 {@link #applyValue()} 吸附就整回原百分比——方向键看起来完全没反应。
         * 这里接管左右键；其余按键仍交回基类。</p>
         */
        @Override
        public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
            if (CommonInputs.selected(keyCode)) {
                // Enter/空格切换「方向键可调值」：基类 keyPressed 会翻它自己那份 canChangeValue，
                // 这里只翻镜像，两边保持同步。
                this.arrowAdjusting = !this.arrowAdjusting;
                super.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
            if (this.arrowAdjusting && (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT)) {
                int step = keyCode == GLFW.GLFW_KEY_LEFT ? -1 : 1;
                int nextPercent = Mth.clamp((int) Math.round(this.value * 100.0D) + step, 0, 100);
                this.value = nextPercent / 100.0D;
                this.updateMessage();
                this.volumeDirty = true;
                LinkedTransmitterDebugSettings.setSaberHumVolume(this.value, false);
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }

        /** 与基类 {@code setFocused} 同步维护 {@link #arrowAdjusting}（判断条件逐字照抄基类）。 */
        @Override
        public void setFocused(boolean focused) {
            super.setFocused(focused);
            if (!focused) {
                this.arrowAdjusting = false;
            } else {
                InputType inputType = Minecraft.getInstance().getLastInputType();
                if (inputType == InputType.MOUSE || inputType == InputType.KEYBOARD_TAB) {
                    this.arrowAdjusting = true;
                }
            }
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            super.onRelease(mouseX, mouseY);
            // 松手才落盘（拖动过程只走 applyValue 的内存预览）；写过之后脏标记已被取走，
            // 随后的 Done/onClose 不会再写同一个值。
            DimBlendExperienceConfigScreen.this.saveSliderVolume();
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Component.translatable(KEY + ".volume",
                    Math.round(this.value * 100.0D)));
        }

        private static double snap(double value) {
            if (!Double.isFinite(value)) {
                return LinkedTransmitterDebugSettings.DEFAULT_SABER_HUM_VOLUME;
            }
            return Math.max(0.0D, Math.min(1.0D, Math.round(value * 100.0D) / 100.0D));
        }
    }
}
