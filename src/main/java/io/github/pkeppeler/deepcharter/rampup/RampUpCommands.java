package io.github.pkeppeler.deepcharter.rampup;

import com.mojang.brigadier.context.CommandContext;
import io.github.pkeppeler.deepcharter.command.FeatureCommands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /deepcharter rampup}, an operator command: one row for each player who has joined the world, online or not,
 * with the play time of each {@link RampUpMark} and whether their first dive is over the target.
 */
public final class RampUpCommands {
    private static final String KEY = "deepcharter.rampup.";

    private RampUpCommands() {}

    static void init() {
        FeatureCommands.register(
                "rampup",
                root -> root.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(RampUpCommands::list));
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        MinecraftServer server = source.getServer();
        RampUpData data = RampUpData.get(server);
        if (!data.isReadable()) {
            source.sendFailure(Component.translatable(KEY + "unreadable"));
            return 0;
        }
        source.sendSuccess(
                () -> Component.translatable(KEY + "header", RampUp.clock(RampUpTuning.DEFAULT.diveTargetTicks())),
                false);
        source.sendSuccess(() -> Component.translatable(KEY + "legend"), false);
        for (RampUpData.Entry entry : data.entries()) {
            source.sendSuccess(() -> row(server, entry), false);
        }
        return data.entries().size();
    }

    private static Component row(MinecraftServer server, RampUpData.Entry entry) {
        ServerPlayer online = server.getPlayerList().getPlayer(entry.player());
        // An online player's saved play time is as old as their last mark.
        long played = online == null ? entry.played() : RampUp.playTime(online);
        String who = KEY + (online == null ? "offline" : "online");
        if (!entry.measured()) {
            return Component.translatable(KEY + "not_measured", entry.name(), Component.translatable(who));
        }
        MutableComponent row =
                Component.translatable(KEY + "row", entry.name(), Component.translatable(who), RampUp.clock(played));
        for (RampUpMark mark : RampUpMark.values()) {
            Long at = entry.marks().get(mark);
            row.append(Component.translatable(
                    KEY + "mark",
                    Component.translatable(KEY + "mark." + mark.getSerializedName()),
                    at == null ? Component.translatable(KEY + "not_yet") : Component.literal(RampUp.clock(at))));
        }
        Long dive = entry.marks().get(RampUpMark.DIVE);
        if ((dive == null ? played : dive) > RampUpTuning.DEFAULT.diveTargetTicks()) {
            row.append(Component.translatable(KEY + "over_target"));
        }
        return row;
    }
}
