package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.layer.ReadsLight;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.OutpostShell.Shell;
import io.github.pkeppeler.deepcharter.terminal.TerminalNotices;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * The unattended risk line of an outpost's terminals (ADR 0135, 0179): what a creature would find if everyone left now.
 * Green "SEALED AND QUIET" when the shell exposes nothing, has no gap, the hall is lit and nothing in it is heard
 * outside; otherwise, in amber, how many blocks a visit could break or reach, how many cells of the hall's shell are
 * open onto the outside, whether the hall is dark, and how many machines a Drifter outside hears. It stands on the
 * hall's fuel pump only: the ore processor beside it has no room under its header for a second line. Any player who
 * opens the pump sees it, as the suit's risk line ({@code OutpostRisks}).
 */
public final class OutpostRiskNotices {
    /** The highest count the line spells out: past it, "999+", so the line keeps its width on the pump's screen. */
    private static final int MOST_COUNTED = 999;

    private OutpostRiskNotices() {}

    /**
     * What a creature would find at an unattended outpost.
     *
     * @param exposed blocks a visit could break ({@link Shell#candidates}) or storage the Retained reach
     * @param gaps    cells of the hall's shell open onto the outside: {@link Shell#gaps}
     * @param dark    the hall is dark, which brings the Retained
     * @param heard   sources of noise a creature outside hears ({@link OutpostNoise#heard}), which draw Drifters
     */
    public record Unattended(int exposed, int gaps, boolean dark, int heard) {
        boolean sealed() {
            return exposed == 0 && gaps == 0 && !dark && heard == 0;
        }
    }

    static void init() {
        TerminalNotices.register(OutpostRiskNotices::notices);
    }

    private static List<Component> notices(
            MinecraftServer server, ServerPlayer player, Optional<Charter> charter, BlockPos pos) {
        OutpostData data = OutpostData.get(server);
        if (!data.isReadable()) {
            return List.of();
        }
        ServerLevel level = player.level();
        if (!level.getBlockState(pos).is(TerminalTypes.FUEL_PUMP.block())) {
            return List.of();
        }
        // light-stops: the gate cannot follow the TerminalNotices registry that a terminal's page reaches this through;
        // the one test that gets here that way asserts only that the line is there
        return data.enclosing(level.dimension(), pos)
                .flatMap(outpost -> unattended(level, outpost))
                .map(OutpostRiskNotices::lines)
                .orElse(List.of());
    }

    /**
     * What a creature would find at {@code outpost} now, surveyed as away settling surveys it; empty while its zone is
     * not all loaded.
     */
    @ReadsLight
    public static Optional<Unattended> unattended(ServerLevel level, Outpost outpost) {
        BoundingBox zone = OutpostSettling.zone(outpost, SettlingTuning.DEFAULT);
        if (!OutpostSettling.isLoaded(level, zone)) {
            return Optional.empty();
        }
        Shell shell = OutpostSettling.shell(level, outpost, zone);
        Set<BlockPos> exposed = new HashSet<>(shell.candidates());
        for (Container storage : StorageTakes.storage(level, zone, shell::reaches)) {
            exposed.add(((BlockEntity) storage).getBlockPos());
        }
        return Optional.of(new Unattended(
                exposed.size(),
                shell.gaps(outpost),
                OutpostSettling.isDark(level, outpost),
                OutpostNoise.heard(level, outpost, shell, ShellTuning.DEFAULT).size()));
    }

    /**
     * The line for {@code unattended}: sealed and quiet, marked good, or the risks in one amber line, each with what to
     * do about it. Until #1005 sets the Sleeper's rate, only the Retained act on it (they take reached storage from a
     * dark hall); the exposed count also warns of the visits that will break blocks.
     */
    public static List<Component> lines(Unattended unattended) {
        if (unattended.sealed()) {
            return List.of(
                    TerminalNotices.good(Component.translatable("notice.deepcharter.outpost.unattended.sealed")));
        }
        List<Component> risks = new ArrayList<>();
        if (unattended.exposed() > 0) {
            risks.add(counted("notice.deepcharter.outpost.unattended.exposed", unattended.exposed()));
        }
        if (unattended.gaps() > 0) {
            risks.add(counted("notice.deepcharter.outpost.unattended.gaps", unattended.gaps()));
        }
        if (unattended.dark()) {
            risks.add(Component.translatable("notice.deepcharter.outpost.unattended.dark"));
        }
        if (unattended.heard() > 0) {
            risks.add(counted("notice.deepcharter.outpost.unattended.heard", unattended.heard()));
        }
        Component joined = risks.getFirst();
        for (int i = 1; i < risks.size(); i++) {
            joined = Component.translatable("notice.deepcharter.outpost.unattended.and", joined, risks.get(i));
        }
        return List.of(Component.translatable("notice.deepcharter.outpost.unattended.risk", joined));
    }

    /**
     * {@code key} with {@code count}: its {@code .one} form for one, and over {@link #MOST_COUNTED} as that number and
     * a plus.
     */
    private static Component counted(String key, int count) {
        if (count == 1) {
            return Component.translatable(key + ".one");
        }
        return Component.translatable(key, count > MOST_COUNTED ? MOST_COUNTED + "+" : count);
    }
}
