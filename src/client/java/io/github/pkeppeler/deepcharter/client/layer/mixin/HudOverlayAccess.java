package io.github.pkeppeler.deepcharter.client.layer.mixin;

import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Reads the action bar's line and how long it still shows, so the refusal echo of the hand rule never takes the bar
 * from a line that is still up (#1647, ADR 0131). Matched by name and type, so a rename fails at apply time.
 */
@Mixin(Hud.class)
public interface HudOverlayAccess {
    @Accessor("overlayMessageString")
    @Nullable
    Component deepcharter$overlayMessage();

    @Accessor("overlayMessageTime")
    int deepcharter$overlayMessageTime();
}
