package io.github.pkeppeler.deepcharter.hangar;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pkeppeler.deepcharter.command.FeatureCommands;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /deepcharter hangar release <player>}: the operator's way out for a rescue tug or a Mole place that nothing
 * frees, such as a pod lost in a way the hangar never saw. A tug out is freed first and alone, so freeing it never
 * frees the player's Mole too; run it again for the Mole. The pod, if it exists, stays as it is. A world's operator is
 * trusted with it, as with every command at gamemaster level.
 */
final class HangarCommands {
    private HangarCommands() {}

    static void init() {
        FeatureCommands.register(
                "hangar",
                root -> root.then(Commands.literal("release")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(HangarCommands::release))));
    }

    private static int release(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = EntityArgument.getPlayer(context, "player");
        Optional<HangarData> data = HangarData.readable(source.getServer());
        if (data.isEmpty()) {
            source.sendFailure(Component.translatable("commands.deepcharter.hangar.release.unreadable"));
            return 0;
        }
        Optional<HangarData.Slot> held = data.get().slotOf(player.getUUID());
        Optional<HangarData.Tug> tug = data.get().tugOf(player.getUUID());
        if (held.isEmpty() && tug.isEmpty()) {
            source.sendFailure(Component.translatable(
                    "commands.deepcharter.hangar.release.none", player.getName().getString()));
            return 0;
        }
        if (tug.isPresent()) {
            // A rescue tug the hangar never saw leave (#1627) frees the player's one tug.
            data.get().releaseTug(tug.get().pod());
        } else {
            data.get().release(held.orElseThrow().pod());
            // Its replacement is free: the operator frees a place that the game never saw lost.
            data.get().forgetIssue(player.getUUID());
        }
        String key = tug.isEmpty()
                ? "commands.deepcharter.hangar.release.success"
                : held.isEmpty()
                        ? "commands.deepcharter.hangar.release.tug"
                        : "commands.deepcharter.hangar.release.tug_first";
        source.sendSuccess(() -> Component.translatable(key, player.getName().getString()), true);
        return 1;
    }
}
