package dimblend.experience.compat.jei;

/** 三台柴油引擎的 JEI 页面参数。不引用 JEI 与 CDG 类型，单测可直接加载。 */
enum CdgDieselEngineKind {
    NORMAL("cdg_diesel_engine_fuel", "rated", true),
    MODULAR("cdg_modular_diesel_engine_fuel", "rated_stackable", true),
    HUGE("cdg_huge_diesel_engine_fuel", "rated", false);

    /** 类别 ID 的 path。 */
    final String id;
    /** CDG {@code TurbochargerUpgrade#canAddOn} 只接受普通与模块引擎。 */
    final boolean acceptsTurbocharger;
    private final String ratedHint;

    CdgDieselEngineKind(String id, String ratedHint, boolean acceptsTurbocharger) {
        this.id = id;
        this.ratedHint = ratedHint;
        this.acceptsTurbocharger = acceptsTurbocharger;
    }

    String titleKey() {
        return "dimblend_experience.jei." + id;
    }

    String ratedHintKey() {
        return CdgDieselEngineJeiFormatting.LANG + "." + ratedHint;
    }
}
