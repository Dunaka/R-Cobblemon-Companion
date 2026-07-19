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
 * than Cloth Config, so this doesn't pull in another optional dependency just for two settings.
 */
public final class ModMenuIntegration implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return ConfigScreen::new;
    }

    private static final class ConfigScreen extends Screen {

        private final Screen parent;
        private ScaleSlider scaleSlider;
        private Checkbox showSliderCheckbox;

        protected ConfigScreen(Screen parent) {
            super(Component.literal("R Cobblemon Companion"));
            this.parent = parent;
        }

        @Override
        protected void init() {
            LinearLayout layout = LinearLayout.vertical().spacing(8);

            this.scaleSlider = new ScaleSlider(0, 0, 210, 20, RCompanionClientConfig.getPokedexGuiScale());
            layout.addChild(this.scaleSlider);

            this.showSliderCheckbox = Checkbox.builder(
                            Component.literal("Show Pokedex GUI Scale Slider"),
                            this.font)
                    .selected(RCompanionClientConfig.isGuiScaleSliderVisible())
                    .onValueChange((checkbox, checked) -> RCompanionClientConfig.setGuiScaleSliderVisible(checked))
                    .build();
            layout.addChild(this.showSliderCheckbox);

            layout.addChild(net.minecraft.client.gui.components.Button
                    .builder(CommonComponents.GUI_DONE, button -> this.onClose())
                    .width(200)
                    .build());

            layout.arrangeElements();
            FrameLayout.centerInRectangle(layout, 0, 0, this.width, this.height);
            layout.visitWidgets(this::addRenderableWidget);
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
