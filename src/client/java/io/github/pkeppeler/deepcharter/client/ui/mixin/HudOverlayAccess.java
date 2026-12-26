package io.github.pkeppeler.deepcharter.client.ui.mixin;

import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Reads the line vanilla holds above the item bar: its text, how long it still shows and whether its colour runs. The
 * refusal echo of the hand rule never takes the bar from a line that is still up (#1647, ADR 0131), and the line is
 * drawn elsewhere while the pod's readout covers its row (#2557). Matched by name and type, so a rename fails at apply
 * time.
 */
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
