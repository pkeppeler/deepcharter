package io.github.pkeppeler.deepcharter.start;

import com.mojang.brigadier.context.CommandContext;
import io.github.pkeppeler.deepcharter.command.FeatureCommands;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** {@code /deepcharter start <stage>}, an operator command: starts a new, unplayed world at a later {@link Stage}. */
public final class StartCommands {
    private StartCommands() {}

    static void init() {
        FeatureCommands.register("start", root -> {
            root.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));
            for (Stage stage : Stage.values()) {
                root.then(Commands.literal(stage.getSerializedName()).executes(context -> start(context, stage)));
            }
        });
    }

    private static int start(CommandContext<CommandSourceStack> context, Stage stage) {
        Optional<Component> refusal = LaterStart.begin(context.getSource().getServer(), stage);
        if (refusal.isPresent()) {
            context.getSource().sendFailure(refusal.get());
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable("deepcharter.start.begun", stage.title()), true);
        return 1;
    }
}
