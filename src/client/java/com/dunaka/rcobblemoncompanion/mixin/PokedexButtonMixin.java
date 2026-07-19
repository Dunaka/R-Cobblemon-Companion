package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.api.gui.ParentWidget;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexEntry;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexForm;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.client.gui.pokedex.ScaledButton;
import com.cobblemon.mod.common.util.MiscUtilsKt;
import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import com.dunaka.rcobblemoncompanion.dex.SuperHyperState;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.cobblemon.mod.common.client.gui.pokedex.widgets.PokemonInfoWidget;

import static com.cobblemon.mod.common.client.gui.pokedex.PokedexTooltipKt.renderTooltip;
import static com.cobblemon.mod.common.api.text.TextKt.bold;
import static com.cobblemon.mod.common.api.text.TextKt.text;
import static com.cobblemon.mod.common.api.gui.GuiUtilsKt.blitk;


/**
 * Adds custom buttons to Cobblemon's Pokedex info panel.
 *
 * Existing:
 *  - caught status toggle
 *
 * Added:
 *  - four static, mutually-exclusive shiny-form buttons: Regular / Shiny / Super Shiny / Hyper
 *    Shiny. These replace the old "cycle" button — each one directly selects a
 *    SuperHyperState.Mode instead of stepping through them in order.
 *
 * The native "shinyButton" Cobblemon itself provides is disabled (hidden + inactive) rather than
 * modified — poking at its private click-handling internals would be fragile — and our own
 * "Regular" button takes its exact spot instead, so visually there's no change in layout, but the
 * spot's behavior is now entirely ours.
 *
 * Only affects the temporary RenderablePokemon created for the Pokedex viewer.
 */
@Mixin(PokemonInfoWidget.class)
public abstract class PokedexButtonMixin {


    @Shadow
    public abstract PokedexEntry getCurrentEntry();


    @Shadow
    public abstract int getPX();


    @Shadow
    public abstract int getPY();


    // Same field PokedexSuperHyperModelMixin shadows to rebuild the preview's aspects when a new
    // species is selected. Shadowed here too so clicking a button can apply the new mode
    // immediately, instead of only taking effect the next time setDexEntry runs.
    @Shadow
    private com.cobblemon.mod.common.pokemon.RenderablePokemon renderablePokemon;


    // The real, native shiny-toggle button Cobblemon itself creates. We don't touch its behavior;
    // we only read its position so our own "Regular" overlay button can sit exactly on top of it.
    @Shadow
    @Final
    private ScaledButton shinyButton;


    private static final ResourceLocation RCC$UNKNOWN_ICON =
            MiscUtilsKt.cobblemonResource(
                    "textures/gui/pokedex/pokedex_slot_unknown.png"
            );


    private static final ResourceLocation RCC$CAUGHT_ICON =
            MiscUtilsKt.cobblemonResource(
                    "textures/gui/pokedex/caught_icon.png"
            );


    private static final ResourceLocation RCC$BUTTON_BACKDROP =
            MiscUtilsKt.cobblemonResource(
                    "textures/gui/pokedex/button_none.png"
            );


    // Icon drawn on the Shiny/Super/Hyper buttons (Regular keeps the plain backdrop above, no icon).
    private static final ResourceLocation RCC$SHINY_ICON =
            MiscUtilsKt.cobblemonResource(
                    "textures/gui/pokedex/button_shiny.png"
            );


    // Gold highlight drawn around whichever of the four shiny-form buttons is currently active.
    private static final int RCC$GOLD = 0xFFFFD700;

    // Matches the real on-screen footprint of Cobblemon's own default buttons (caught/shiny/gender:
    // constructed at 14x14 with a 0.5F internal scale => 7px rendered). Our buttons anchor off
    // shinyButton's already-final getX()/getY() with a neutral 1.0F scale (see rcc$buildShinyFormButton),
    // so matching that same rendered size just means using the raw pixel size here directly, no extra
    // scale math needed.
    private static final int RCC$BUTTON_SIZE = 10;
    private static final int RCC$BUTTON_GAP = 2;
    private static final int RCC$BUTTON_STEP = RCC$BUTTON_SIZE + RCC$BUTTON_GAP;


    private ScaledButton rcc$caughtButton;

    // The four static, mutually-exclusive shiny-form buttons, stacked vertically starting at the
    // native shinyButton's own position.
    private ScaledButton rcc$regularButton;
    private ScaledButton rcc$shinyFormButton;
    private ScaledButton rcc$superButton;
    private ScaledButton rcc$hyperButton;


    @Inject(method = "<init>", at = @At("RETURN"))
    private void rcc$createButtons(
            int pX,
            int pY,
            Function1<? super PokedexForm, Unit> updateForm,
            CallbackInfo ci
    ) {

        ScaledButton caught = new ScaledButton(
                pX + 129F,
                pY + 2F,
                14,
                14,
                RCC$BUTTON_BACKDROP,
                0.5F,
                false,
                (Button b) -> rcc$cycleCaughtState()
        );

        caught.active = true;
        caught.visible = true;

        rcc$caughtButton = caught;

        ((ParentWidgetAccessor) (Object) this)
                .rcc$invokeAddWidget((GuiEventListener) caught);


        // Anchor the four shiny-form buttons at the native shiny button's own position, stacked
        // downward from there, rather than hardcoding coordinates that would drift out of sync if
        // Cobblemon ever repositions it. The native button is disabled (not just covered) so it
        // stops both rendering and cycling — our "Regular" button fully replaces it in-place.
        int anchorX = this.shinyButton.getX();
        int anchorY = this.shinyButton.getY();

        this.shinyButton.visible = false;
        this.shinyButton.active = false;
        // Also re-forced every frame in rcc$hideNativeShinyButton below — setupButtons() (called again
        // on every entry/species change) unconditionally re-enables shinyButton at its own TAIL
        // (PokemonInfoWidgetShinyToggleMixin#rcc$alwaysAllowShinyToggle), which would otherwise undo
        // this. That mixin's own layout redirect still always reports shiny as "seen" during
        // setupButtons' internal layout math though, so gender/form buttons stay positioned exactly as
        // if shiny were visible — only the actual native button's rendering/clicking is suppressed.

        rcc$regularButton = rcc$buildShinyFormButton(anchorX, anchorY + RCC$BUTTON_STEP * 0,
                () -> SuperHyperState.setMode(SuperHyperState.Mode.REGULAR));
        rcc$shinyFormButton = rcc$buildShinyFormButton(anchorX, anchorY + RCC$BUTTON_STEP * 1,
                () -> SuperHyperState.setMode(SuperHyperState.Mode.SHINY));
        rcc$superButton = rcc$buildShinyFormButton(anchorX, anchorY + RCC$BUTTON_STEP * 2,
                () -> rcc$selectIfAvailable(SuperHyperState.Mode.SUPER));
        rcc$hyperButton = rcc$buildShinyFormButton(anchorX, anchorY + RCC$BUTTON_STEP * 3,
                () -> rcc$selectIfAvailable(SuperHyperState.Mode.HYPER));
    }


    private ScaledButton rcc$buildShinyFormButton(int x, int y, Runnable onClick) {
        ScaledButton button = new ScaledButton(
                (float) x,
                (float) y,
                RCC$BUTTON_SIZE,
                RCC$BUTTON_SIZE,
                RCC$BUTTON_BACKDROP,
                1.0F,
                false,
                (Button b) -> {
                    onClick.run();
                    rcc$applyCurrentMode();
                }
        );
        button.active = true;
        button.visible = true;
        ((ParentWidgetAccessor) (Object) this).rcc$invokeAddWidget((GuiEventListener) button);
        return button;
    }


    // Super/Hyper are only selectable if the currently-selected species actually has that
    // texture (per SuperHyperTextureRegistry) — clicking with nothing behind it would just show
    // the fallback texture with no visual change, so it's a no-op instead.
    private void rcc$selectIfAvailable(SuperHyperState.Mode mode) {
        String speciesId = rcc$getSpeciesId();
        boolean available = switch (mode) {
            case SUPER -> com.dunaka.rcobblemoncompanion.dex.SuperHyperTextureRegistry.hasSuper(speciesId);
            case HYPER -> com.dunaka.rcobblemoncompanion.dex.SuperHyperTextureRegistry.hasHyper(speciesId);
            default -> true;
        };
        if (available) {
            SuperHyperState.setMode(mode);
        }
    }


    private void rcc$applyCurrentMode() {
        com.cobblemon.mod.common.pokemon.RenderablePokemon current = this.renderablePokemon;

        if (current == null) {
            return;
        }

        this.renderablePokemon = new com.cobblemon.mod.common.pokemon.RenderablePokemon(
                current.getSpecies(),
                SuperHyperState.applyToAspects(current.getAspects()),
                current.getHeldItem()
        );
    }


    // Runs every frame, before vanilla's own body draws shinyButton, so the native re-enable in
    // PokemonInfoWidgetShinyToggleMixin (which fires once per setupButtons call, not per frame) never
    // gets a chance to show or re-enable it on screen.
    @Inject(
            method = "renderWidget",
            at = @At("HEAD")
    )
    private void rcc$hideNativeShinyButton(
            GuiGraphics graphics,
            int mouseX,
            int mouseY,
            float delta,
            CallbackInfo ci
    ) {
        this.shinyButton.visible = false;
        this.shinyButton.active = false;
    }


    @Inject(
            method = "renderWidget",
            at = @At("TAIL")
    )
    private void rcc$renderButtons(
            GuiGraphics graphics,
            int mouseX,
            int mouseY,
            float delta,
            CallbackInfo ci
    ) {

        if (rcc$caughtButton != null) {

            rcc$caughtButton.render(
                    graphics,
                    mouseX,
                    mouseY,
                    delta
            );

            String speciesId = rcc$getSpeciesId();

            if (speciesId != null) {

                boolean caught = CaughtDataStore.isCaught(speciesId);
                ResourceLocation icon = caught ? RCC$CAUGHT_ICON : RCC$BUTTON_BACKDROP;

                // Only RCC$BUTTON_BACKDROP is a stacked two-frame image, so only it needs the top-half
                // crop (declared texture height doubled). RCC$CAUGHT_ICON is a normal single-frame icon
                // and uses its real 7x7 size, or cropping it would cut the icon in half instead of
                // skipping a second frame.
                int textureHeight = caught ? 7 : 14;

                graphics.blit(
                        icon,
                        getPX() + 129,
                        getPY() + 2,
                        0,
                        0,
                        7,
                        7,
                        7,
                        textureHeight
                );
            }

            if (rcc$caughtButton.isButtonHovered(mouseX, mouseY)) {

                renderTooltip(
                        graphics,
                        bold(text("Cycle Caught Status")),
                        mouseX,
                        mouseY,
                        delta,
                        10
                );
            }
        }

        String speciesId = rcc$getSpeciesId();
        boolean hasSuper = com.dunaka.rcobblemoncompanion.dex.SuperHyperTextureRegistry.hasSuper(speciesId);
        boolean hasHyper = com.dunaka.rcobblemoncompanion.dex.SuperHyperTextureRegistry.hasHyper(speciesId);

        if (rcc$superButton != null) {
            rcc$superButton.active = hasSuper;
            rcc$superButton.visible = com.dunaka.rcobblemoncompanion.client.RoanokeDetection.isOnRoanoke()
                    && com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig.isRServerCapabilitiesEnabled();
        }
        if (rcc$hyperButton != null) {
            rcc$hyperButton.active = hasHyper;
            rcc$hyperButton.visible = com.dunaka.rcobblemoncompanion.client.RoanokeDetection.isOnRoanoke()
                    && com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig.isRServerCapabilitiesEnabled();
        }

        rcc$renderShinyFormButton(graphics, mouseX, mouseY, delta, rcc$regularButton,
                "R", false, SuperHyperState.Mode.REGULAR, "Regular");
        rcc$renderShinyFormButton(graphics, mouseX, mouseY, delta, rcc$shinyFormButton,
                "RS", true, SuperHyperState.Mode.SHINY, "Regular Shiny");

        boolean packLoaded = com.dunaka.rcobblemoncompanion.dex.SuperHyperTextureRegistry.isLoaded();
        String noPackTooltip = "Use the Roanoke Server Resource Pack to see these models!";

        rcc$renderShinyFormButton(graphics, mouseX, mouseY, delta, rcc$superButton,
                "SS", true, SuperHyperState.Mode.SUPER, packLoaded ? "Super Shiny" : noPackTooltip);
        rcc$renderShinyFormButton(graphics, mouseX, mouseY, delta, rcc$hyperButton,
                "HS", true, SuperHyperState.Mode.HYPER, packLoaded ? "Hyper Shiny" : noPackTooltip);
    }


    private void rcc$renderShinyFormButton(
            GuiGraphics graphics,
            int mouseX,
            int mouseY,
            float delta,
            ScaledButton button,
            String glyph,
            boolean showShinyIcon,
            SuperHyperState.Mode mode,
            String tooltip
    ) {
        if (button == null || !button.visible) {
            return;
        }

        boolean active = SuperHyperState.getMode() == mode;

        // Gold highlight frame, drawn just outside the button's own bounds so the button itself
        // (rendered right after) paints over the middle, leaving a clean golden outline visible
        // only around the edge.
        if (active) {
            int x = button.getX();
            int y = button.getY();
            int w = button.getWidth();
            int h = button.getHeight();
            graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, RCC$GOLD);
        }

        button.render(graphics, mouseX, mouseY, delta);

        // Shiny/Super/Hyper get the sparkle icon drawn over the backdrop; Regular keeps the plain
        // backdrop as-is (its "icon" is just the current default button look).
        if (showShinyIcon) {
            // Standard vanilla GuiGraphics#blit instead of Cobblemon's blitk helper — blitk's extra
            // scale/rgba params made it unclear whether the trailing "texture size" arg was being
            // read as width or height, which was stretching the sample area instead of cropping it.
            // This 9-arg overload is unambiguous: render width/height = uWidth/vHeight = one frame's
            // pixels (button.getWidth()/getHeight()), sampled starting at (0,0), out of a texture
            // whose FULL size is (button.getWidth(), button.getHeight() * 2) — i.e. "the image is
            // twice as tall as what I'm asking for" — which is exactly what crops to the top frame.
            graphics.blit(
                    RCC$SHINY_ICON,
                    button.getX(),
                    button.getY(),
                    0,
                    0,
                    button.getWidth(),
                    button.getHeight(),
                    button.getWidth(),
                    button.getHeight() * 2
            );
        }

        // Scaled drawString — shrinks the glyph to fit inside the button instead of overflowing it.
        Font font = Minecraft.getInstance().font;
        int textWidth = font.width(glyph);
        float textScale = Math.min(1.0F, (float) RCC$BUTTON_SIZE / Math.max(textWidth, font.lineHeight));
        int textColor = button.active ? 0xFFFFFF : 0x808080;

        graphics.pose().pushPose();
        graphics.pose().translate(
                button.getX() + (button.getWidth() - textWidth * textScale) / 2.0F,
                button.getY() + (button.getHeight() - font.lineHeight * textScale) / 2.0F,
                0
        );
        graphics.pose().scale(textScale, textScale, 1.0F);
        graphics.drawString(font, glyph, 0, 0, textColor, true);
        graphics.pose().popPose();

        if (button.isButtonHovered(mouseX, mouseY)) {
            renderTooltip(
                    graphics,
                    bold(text(tooltip)),
                    mouseX,
                    mouseY,
                    delta,
                    10
            );
        }
    }


    private void rcc$cycleCaughtState() {

        String speciesId = rcc$getSpeciesId();

        if (speciesId != null) {

            CaughtDataStore.cycleState(speciesId);
            rcc$refreshPokemonCounts();
        }
    }


    /**
     * Forces PokedexGUI's "X / Y caught" display to recompute immediately, instead of only refreshing
     * the next time the Pokedex GUI is reopened. Cheap no-op if the Pokedex screen isn't the one
     * currently open (shouldn't normally happen, since this button only exists inside it).
     */
    private void rcc$refreshPokemonCounts() {
        if (Minecraft.getInstance().screen instanceof com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI gui) {
            ((PokedexGUIAccessor) (Object) gui).rcc$invokeUpdatePokemonCounts();
        }
    }


    private String rcc$getSpeciesId() {

        PokedexEntry entry = getCurrentEntry();

        if (entry == null) {
            return null;
        }

        var species =
                PokemonSpecies.getByIdentifier(entry.getSpeciesId());

        if (species == null) {
            return null;
        }

        return species.showdownId();
    }
}