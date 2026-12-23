package io.github.pkeppeler.deepcharter.client.ui.mixin;

import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The list an options screen's {@code addOptions} fills. */
@Mixin(OptionsSubScreen.class)
public interface OptionsSubScreenAccess {
    @Accessor("list")
    @Nullable
    OptionsList deepcharter$list();
}
