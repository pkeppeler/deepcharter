package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SpacedSounds;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Convoy Nine's hymn (#2550, LORE section 4): the pods' beacons still loop it. A ping in layer 4 within {@link
 * WreckTuning#convoyAnswers} blocks of the head brings it back: the crew hears it from the head's side, and a line
 * gives the way and the metres across. Near the head it is heard with no sonar, so a lone pilot is led the last
 * stretch too. It tells where the convoy lies and nothing that moves.
 */
final class ConvoyHymn {
    /**
     * Blocks from the pod, toward the head, that an answer is heard at: near enough to be clear, and to have a side.
     */
    private static final double ANSWER_AT = 8;

    private ConvoyHymn() {}

    static void init() {
        SonarEvents.PINGED.register(ConvoyHymn::answer);
    }

    private static void answer(SonarPing ping) {
        ServerLevel level = ping.level();
        WreckTuning tuning = WreckTuning.DEFAULT;
        Vec3 from = ping.origin();
        Optional<Band> band = ConvoyNine.band(level).filter(found -> from.y >= found.minY() && from.y <= found.maxY());
        if (band.isEmpty()) {
            return;
        }
        BlockPos pod = BlockPos.containing(from);
        BlockPos head = ConvoyNine.head(level, pod.getY());
        WreckLocator.Reading way = WreckLocator.Reading.towards(pod, head);
        if (way.metresAcross() > tuning.convoyAnswers()) {
            return;
        }
        Vec3 side = Vec3.atCenterOf(head).subtract(from).normalize().scale(ANSWER_AT);
        SpacedSounds.play(
                level, BlockPos.containing(from.add(side)), DeepSound.HYMN_CONVOY, 1f, 1f, tuning.convoyHymnTicks());
        for (Entity rider : ping.pod().getPassengers()) {
            if (rider instanceof ServerPlayer player) {
                // action-bar: message.deepcharter.convoy.answer message.deepcharter.convoy.complement
                // A crew that has the Hauler at home is told of another in the Company's words, and nobody explains it.
                player.sendOverlayMessage(Component.translatable(
                        ConvoyWreck.hasHadItsHauler(player)
                                ? "message.deepcharter.convoy.complement"
                                : "message.deepcharter.convoy.answer",
                        way.metresAcross(),
                        way.compassPoint()));
            }
        }
    }

    /** Sings at the head for whoever is near it, with a rest between two rounds. */
    static void sing(ServerLevel level, BlockPos head) {
        WreckTuning tuning = WreckTuning.DEFAULT;
        SpacedSounds.play(
                level,
                head.above(2),
                DeepSound.HYMN_CONVOY,
                1f,
                1f,
                tuning.convoyHymnTicks() + tuning.convoyRestTicks());
    }
}
