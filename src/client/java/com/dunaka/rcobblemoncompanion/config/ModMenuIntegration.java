package com.dunaka.rcobblemoncompanion.config;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Wires our config up to ModMenu's "config screen" button (Mods menu -> this mod -> the gear/wrench
 * icon). ModMenu is a soft/optional dependency: this class only gets loaded if ModMenu itself is
 * present and actually asks fabric.mod.json's "modmenu:api" entrypoint for it, so nothing here runs
 * (or needs to compile against anything else) on installs without ModMenu.
 *
 * Deliberately built from plain vanilla widgets (AbstractSliderButton/Checkbox/LinearLayout) rather
 * than Cloth Config, so this doesn't pull in another optional dependency just for these settings.
 *
 * Every checkbox here writes straight through to its RCompanionClientConfig setter immediately (see
 * RCompanionClientConfig's own class doc — every toggle besides the GUI scale slider persists on
 * change, no "Done"-to-save step needed for them). The scale slider is still saved on screen close,
 * matching the in-Pokedex bar's own save-on-release behavior.
 */
public final class ModMenuIntegration implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return ConfigScreen::new;
    }

    private static final class ConfigScreen extends Screen {

        private final Screen parent;
        private ScaleSlider scaleSlider;

        protected ConfigScreen(Screen parent) {
            super(Component.literal("R Cobblemon Companion"));
            this.parent = parent;
        }

        @Override
        protected void init() {
            LinearLayout layout = LinearLayout.vertical().spacing(6);

            // Master switch is always first, per its own doc: every other toggle below is
            // ANDed against it, so this alone can turn the whole mod's behavior off/on without
            // touching any individual setting.
            layout.addChild(toggle("Enable R Cobblemon Companion",
                    RCompanionClientConfig.isModEnabled(), RCompanionClientConfig::setModEnabled));

            this.scaleSlider = new ScaleSlider(0, 0, 220, 20, RCompanionClientConfig.getPokedexGuiScale());
            layout.addChild(this.scaleSlider);

            layout.addChild(toggle("Show Pokedex GUI Scale Slider",
                    RCompanionClientConfig.isGuiScaleSliderVisible(), RCompanionClientConfig::setGuiScaleSliderVisible));

            layout.addChild(toggle("R Server Capabilities (dex sync + Super/Hyper shiny viewer)",
                    RCompanionClientConfig.isRServerCapabilitiesEnabled(), RCompanionClientConfig::setRServerCapabilitiesEnabled));

            layout.addChild(toggle("Roanoke /dex Sync Button",
                    RCompanionClientConfig.isRoanokeSyncButtonEnabled(), RCompanionClientConfig::setRoanokeSyncButtonEnabled));

            layout.addChild(toggle("CatchIndicator Compatibility",
                    RCompanionClientConfig.isCatchIndicatorCompatEnabled(), RCompanionClientConfig::setCatchIndicatorCompatEnabled));

            layout.addChild(toggle("Uncaught Overlay Icon",
                    RCompanionClientConfig.isUncaughtIconEnabled(), RCompanionClientConfig::setUncaughtIconEnabled));

            layout.addChild(toggle("Always Show Species Info",
                    RCompanionClientConfig.isKnowledgeSpeciesAlwaysKnownEnabled(), RCompanionClientConfig::setKnowledgeSpeciesAlwaysKnownEnabled));

            layout.addChild(toggle("Always Show All Forms",
                    RCompanionClientConfig.isKnowledgeFormsAlwaysVisibleEnabled(), RCompanionClientConfig::setKnowledgeFormsAlwaysVisibleEnabled));

            layout.addChild(toggle("Always Show Shiny States",
                    RCompanionClientConfig.isKnowledgeShinyStatesAlwaysSeenEnabled(), RCompanionClientConfig::setKnowledgeShinyStatesAlwaysSeenEnabled));

            layout.addChild(toggle("Always Show Genders",
                    RCompanionClientConfig.isKnowledgeGendersAlwaysSeenEnabled(), RCompanionClientConfig::setKnowledgeGendersAlwaysSeenEnabled));

            layout.addChild(toggle("Always Show Aspects/Cosmetics",
                    RCompanionClientConfig.isKnowledgeAspectsAlwaysSeenEnabled(), RCompanionClientConfig::setKnowledgeAspectsAlwaysSeenEnabled));

            layout.addChild(net.minecraft.client.gui.components.Button
                    .builder(CommonComponents.GUI_DONE, button -> this.onClose())
                    .width(200)
                    .build());

            layout.arrangeElements();
            FrameLayout.centerInRectangle(layout, 0, 0, this.width, this.height);
            layout.visitWidgets(this::addRenderableWidget);
        }

        private Checkbox toggle(String label, boolean initial, java.util.function.Consumer<Boolean> onChange) {
            return Checkbox.builder(Component.literal(label), this.font)
                    .selected(initial)
                    .onValueChange((checkbox, checked) -> onChange.accept(checked))
                    .build();
        }

        @Override
        public void onClose() {
            RCompanionClientConfig.setPokedexGuiScale(this.scaleSlider.value());
            RCompanionClientConfig.save();
            if (this.minecraft != null) {
                this.minecraft.setScreen(this.parent);
            }
        }
    }

    /** A vanilla AbstractSliderButton over RCompanionClientConfig's 1.0-5.0 (0.1-step) scale range. */
    private static final class ScaleSlider extends AbstractSliderButton {

        ScaleSlider(int x, int y, int width, int height, float initialScale) {
            super(x, y, width, height, Component.empty(),
                    (initialScale - RCompanionClientConfig.MIN_POKEDEX_GUI_SCALE)
                            / (RCompanionClientConfig.MAX_POKEDEX_GUI_SCALE - RCompanionClientConfig.MIN_POKEDEX_GUI_SCALE));
            this.updateMessage();
        }

        float value() {
            float raw = (float) (RCompanionClientConfig.MIN_POKEDEX_GUI_SCALE
                    + this.value * (RCompanionClientConfig.MAX_POKEDEX_GUI_SCALE - RCompanionClientConfig.MIN_POKEDEX_GUI_SCALE));
            return Math.round(raw * 10.0f) / 10.0f;
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Component.literal(
                    String.format(Locale.ROOT, "Pokedex GUI Scale: %.1f", value())));
        }

        @Override
        protected void applyValue() {
            // Applied on screen close (see ConfigScreen#onClose) rather than every drag tick, to
            // match the in-Pokedex bar's "save on release" behavior instead of hammering disk I/O.
        }
    }
}
