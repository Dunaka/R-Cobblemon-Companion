package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.api.gui.ParentWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * addWidget(GuiEventListener) is declared on ParentWidget (protected final), not on PokemonInfoWidget
 * itself — PokemonInfoWidget only inherits it. This project's mixin config has no refmap, and @Shadow-ing
 * an inherited (not directly-declared) member from a subclass mixin fails under that setup ("was not
 * located in the target class", even though it's visible via inheritance at the Java level). Targeting
 * ParentWidget directly here — the class that actually declares it — sidesteps that entirely: this is a
 * straight, same-class @Invoker, no inheritance walk involved.
 */
@Mixin(ParentWidget.class)
public interface ParentWidgetAccessor {

    @Invoker("addWidget")
    void rcc$invokeAddWidget(GuiEventListener widget);
}
