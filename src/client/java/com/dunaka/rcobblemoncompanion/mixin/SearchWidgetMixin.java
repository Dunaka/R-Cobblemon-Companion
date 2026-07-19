package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.client.gui.pokedex.ScaledButton;
import com.cobblemon.mod.common.client.gui.pokedex.widgets.SearchWidget;
import com.cobblemon.mod.common.util.MiscUtilsKt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Button;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static com.cobblemon.mod.common.client.gui.pokedex.PokedexTooltipKt.renderTooltip;
import static com.cobblemon.mod.common.api.text.TextKt.bold;
import static com.cobblemon.mod.common.api.text.TextKt.text;

/**
 * Item #4: right-clicking the Pokedex search bar while it has text in it clears it, same as most
 * vanilla/modded search boxes.
 *
 * SearchWidget itself directly extends EditBox (confirmed via decompile: "public final class
 * SearchWidget extends EditBox"), so getValue()/setValue(String)/isMouseOver(double,double) and the
 * plain AbstractWidget position/size getters (getX/getY/getWidth/getHeight) are all real PUBLIC
 * methods already on the class hierarchy - no @Shadow needed, just cast `this` to EditBox (same
 * "cast this to the real type" pattern already used elsewhere in this mod, e.g.
 * ParentWidgetAccessor). setValue(...) on vanilla EditBox already fires the responder callback
 * SearchWidget's own constructor wires up (which calls its `update` lambda), so clearing this way
 * re-runs the Pokedex's own filter/search logic automatically - no extra sync step needed here.
 *
 * Item: adds a small "clear search" (X) button on the right edge of the bar, visible only while
 * there's text in it, that does exactly what right-click does. Built the same way
 * PokedexButtonMixin builds its own ScaledButtons, but SearchWidget is NOT a ParentWidget (it's a
 * plain EditBox), so there's no addWidget() to hook into for input - instead we hit-test/render it
 * manually from here (renderWidget TAIL for drawing, mouseClicked HEAD for the click), same as the
 * existing right-click handling below.
 */
@Mixin(SearchWidget.class)
public abstract class SearchWidgetMixin {

    private static final ResourceLocation RCC$CLEAR_ICON =
            MiscUtilsKt.cobblemonResource("textures/gui/pokedex/pokedex_slot_unimplemented.png");

    private static final int RCC$CLEAR_BUTTON_SIZE = 10;
    private static final int RCC$CLEAR_BUTTON_MARGIN = 3;

    private ScaledButton rcc$clearButton;

    private ScaledButton rcc$clearButton(EditBox self) {
        if (this.rcc$clearButton == null) {
            this.rcc$clearButton = new ScaledButton(
                    0F,
                    0F,
                    RCC$CLEAR_BUTTON_SIZE,
                    RCC$CLEAR_BUTTON_SIZE,
                    RCC$CLEAR_ICON,
                    1.0F,
                    false,
                    (Button b) -> rcc$clearSearch(self)
            );
            this.rcc$clearButton.active = true;
            this.rcc$clearButton.visible = true;
        }

        // Re-anchor every frame/click rather than caching position: search bar position never
        // actually moves post-construction in practice, but this is cheap and avoids ever going
        // stale if that assumption changes.
        int x = self.getX() + self.getWidth() - RCC$CLEAR_BUTTON_SIZE - RCC$CLEAR_BUTTON_MARGIN;
        int y = self.getY() + (self.getHeight() - RCC$CLEAR_BUTTON_SIZE) / 2;
        this.rcc$clearButton.setX(x);
        this.rcc$clearButton.setY(y);

        return this.rcc$clearButton;
    }

    private void rcc$clearSearch(EditBox self) {
        if (self.getValue().isEmpty()) {
            return;
        }
        self.setValue("");
        self.setFocused(true);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void rcc$rightClickClearsSearch(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        EditBox self = (EditBox) (Object) this;

        // Left-click on the clear (X) button - mimics right-click-to-clear.
        if (button == 0 && !self.getValue().isEmpty()) {
            ScaledButton clearButton = rcc$clearButton(self);
            if (clearButton.isButtonHovered((int) mouseX, (int) mouseY)) {
                rcc$clearSearch(self);
                cir.setReturnValue(true);
                return;
            }
        }

        if (button != 1) {
            return;
        }
        if (!self.isMouseOver(mouseX, mouseY)) {
            return;
        }
        if (self.getValue().isEmpty()) {
            return;
        }
        rcc$clearSearch(self);
        cir.setReturnValue(true);
    }

    @Inject(method = "renderWidget", at = @At("TAIL"))
    private void rcc$renderClearButton(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        EditBox self = (EditBox) (Object) this;

        if (self.getValue().isEmpty()) {
            return;
        }

        ScaledButton clearButton = rcc$clearButton(self);
        clearButton.render(guiGraphics, mouseX, mouseY, partialTick);

        if (clearButton.isButtonHovered(mouseX, mouseY)) {
            renderTooltip(
                    guiGraphics,
                    bold(text("Clear Search")),
                    mouseX,
                    mouseY,
                    partialTick,
                    10
            );
        }
    }
}