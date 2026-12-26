package io.github.pkeppeler.deepcharter.client.pod.mixin;

import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The line vanilla holds above the item bar, which {@code ActionBarStepsAside} draws elsewhere (#2557). */
@Mixin(Hud.class)
public interface HudOverlayAccess {
    @Accessor("overlayMessageString")
    @Nullable
    Component deepcharter$overlayMessage();

    @Accessor("overlayMessageTime")
    int deepcharter$overlayMessageTime();

    @Accessor("animateOverlayMessageColor")
    boolean deepcharter$animatesOverlayColor();
}
