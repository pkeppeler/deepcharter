package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarViews;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.InputType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "crawler-seats" for #713: what each of a Crawler's four sees with all aboard, driving, drilling and
 * from the chase camera, the pod itself from in front and behind, and the hangar's page with a Crawler's wreck in
 * reach, at both GUI sizes.
 */
public class CrawlerSeatsScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "crawler-seats";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            OpenGround.prepare(context, singleplayer.getServer());
            Vec3 start = singleplayer
                    .getServer()
                    .computeOnServer(server -> SeatTakes.player(server).position());
            List<MockPlayer> crew = singleplayer
                    .getServer()
                    .computeOnServer(server -> SeatTakes.crew(server, "MockOne", "MockTwo", "MockThree"));
            SeatTakes takes = new SeatTakes(this::frame, this::screenshot, true);
            for (int seat = 0; seat < Chassis.CRAWLER.seats(); seat++) {
                takes.take(
                        context,
                        singleplayer,
                        crew,
                        PodRegistry.CRAWLER,
                        seat,
                        start.add(3, 0, 4 + SeatTakes.APART * seat));
            }
            fromOutside(context, singleplayer, start.add(-14, 0, 0));
            hangar(context);
        }
    }

    /** The pod under lamps of its own, for what it looks like. */
    private void fromOutside(ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 place) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = SeatTakes.player(server);
            player.stopRiding();
            player.setGameMode(GameType.CREATIVE);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            BlockPos over = BlockPos.containing(place);
            for (BlockPos lamp : List.of(
                    over.offset(-5, 4, -5), over.offset(5, 4, -5), over.offset(-5, 4, 5), over.offset(5, 4, 5))) {
                player.level().setBlockAndUpdate(lamp, Blocks.LIGHT.defaultBlockState());
            }
            PodEntity pod = TestEntities.create(PodRegistry.CRAWLER, player.level());
            pod.setPos(place);
            player.level().addFreshEntity(pod); // arrived-ok: the player has been on this ground for the whole scenario
        });
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        ClientChecks.withHudHidden(context, () -> {
            for (boolean front : new boolean[] {true, false}) {
                Vec3 eye = place.add(-4.5, 3.2, front ? 6 : -6);
                teleportLooking(singleplayer, eye.add(0, -1.62, 0), eye, place.add(0, 1.2, 0));
                ClientWait.arrived(context, singleplayer.getServer());
                ClientWait.until(context, "the ground drawn", ClientWait::isWorldDrawn);
                context.waitTicks(20); // tick-wait: the lamps' light is drawn
                screenshot(context, "crawler-" + (front ? "from-the-front" : "from-behind"));
            }
        });
    }

    /** The prices with a Crawler among them, and the restore's tip with its wreck in reach. */
    private void hangar(ClientGameTestContext context) {
        HangarView.Restore wreck =
                new HangarView.Restore(UUID.randomUUID(), Chassis.CRAWLER, Optional.empty(), false, 0);
        TerminalView view = new TerminalView(
                BlockPos.ZERO,
                HangarTerminal.TYPE.id(),
                Optional.<TerminalFeature>of(HangarViews.losing(List.of(), Optional.of(wreck))),
                List.of(),
                PodChoice.NONE);
        context.setScreen(() -> new HangarScreen(view));
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        typeOut(context, screen.typewriter()::done);
        for (int width : new int[] {427, 320}) {
            context.runOnClient(client -> {
                screen.resize(width, 240);
                screen.setFocused(null);
                client.gui.toastManager().clear();
            });
            context.waitTicks(5); // tick-wait: the page is laid out again
            screenshot(context, "crawler-hangar-" + width);
            context.runOnClient(client -> {
                // The keyboard's way to the tip: a click's focus shows none.
                client.setLastInputType(InputType.KEYBOARD_TAB);
                screen.setFocused(ClientChecks.visibleWidgets(screen).stream()
                        .filter(widget -> widget.getMessage().getString().startsWith("RESTORE"))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("no restore button")));
            });
            context.waitTicks(5); // tick-wait: the tip opens
            screenshot(context, "crawler-hangar-" + width + "-tip");
        }
        context.setScreen(() -> null);
    }
}
