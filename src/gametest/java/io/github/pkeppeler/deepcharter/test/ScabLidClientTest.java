package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabLid;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.Payloads;
import io.github.pkeppeler.deepcharter.test.support.PodReadout;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for the readout of a shut bore (#931): a pilot under crust reads how far up it is, how many rows, and
 * what to press; after a few lids only the first of these; what stops the push or how far it is; and nothing once it is
 * gone. Every form fits the narrowest GUI.
 */
public class ScabLidClientTest implements FabricClientGameTest {
    private static final String KEY = "hud.deepcharter.pod.scab_";
    private static final int CLEAR = 60;
    /** Blocks over the pod's feet to the crust. */
    private static final int UP = 9;
    /** Ticks a message that waits is watched: far more than one takes to show. */
    private static final int WATCHED_TICKS = 40;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(ScabLidClientTest::board);
            ClientWait.until(
                    context,
                    "the pilot in the pod, on the client",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            require(context.computeOnClient(ScabLidClientTest::keys).isEmpty(), "an open sky shuts nothing");

            singleplayer.getServer().runOnServer(server -> lid(server, true));
            awaitKeys(context, List.of("scab_shut", "scab_push"));
            PodReadout.expectClear(context);
            context.takeScreenshot("scab-lid-first");

            singleplayer
                    .getServer()
                    .runOnServer(server -> Stream.of(1, 2, 3, 4)
                            .forEach(lid -> ReadMarks.mark(
                                    pilot(server),
                                    Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/scab_lid_" + lid))));
            awaitKeys(context, List.of("scab_shut"));

            // What stops it, and how far it is, are told however many lids one has seen.
            singleplayer.getServer().runOnServer(server -> vehicle(server).setFuel(0f));
            awaitKeys(context, List.of("scab_shut", "scab_no_fuel"));
            singleplayer.getServer().runOnServer(server -> {
                vehicle(server).setFuel(100f);
                vehicle(server).setStranded(false);
                while (!PodLoad.of(vehicle(server)).cannotClimb()) {
                    vehicle(server)
                            .cargo()
                            .tryAdd(vehicle(server), HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
                }
            });
            awaitKeys(context, List.of("scab_shut", "scab_too_heavy"));
            singleplayer
                    .getServer()
                    .runOnServer(server -> vehicle(server).cargo().takeAll(vehicle(server), HoldReason.DUMPED));
            awaitKeys(context, List.of("scab_shut"));
            // A message that is due waits for the lid (#2752), whose line it would lie over.
            try (var _ = QuietTransmissions.shown()) {
                context.runOnClient(client -> {
                    TransmissionOverlay.reset();
                    TransmissionOverlay.enqueue(Payloads.transmission(
                            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t24"), "Lid Crew", "Ann"));
                });
                context.waitTicks(WATCHED_TICKS); // tick-wait: that nothing shows
                require(
                        context.computeOnClient(client -> !TransmissionOverlay.active()),
                        "a message shows under a lid");
                context.getInput().holdKey(options -> options.keyJump);
                awaitKeys(context, List.of("scab_shut", "scab_pushing"));
                context.getInput().releaseKey(options -> options.keyJump);

                singleplayer.getServer().runOnServer(server -> lid(server, false));
                awaitKeys(context, List.of());
                ClientWait.until(context, "the message, with the lid gone", client -> TransmissionOverlay.drawn());
                context.runOnClient(client -> TransmissionOverlay.reset());
            }
            ClientWait.until(
                    context,
                    "the push to be forgotten",
                    client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                                    .pushing()
                            == 0);
            everyWayIsNamed(context);
            theTankAndTheLoadComeFirst();
            aLidAndItsFixGoTogether(context);
            everyFormFits(context);
        }
    }

    private static void awaitKeys(ClientGameTestContext context, List<String> keys) {
        ClientWait.until(
                context,
                "the readout with " + keys,
                client -> keys(client).equals(keys),
                client -> "it has " + keys(client) + ", the pod at "
                        + TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                                .position() + ", crust over it "
                        + ScabLid.over(TestEntities.vehicle(ClientSession.player(client), PodEntity.class)));
    }

    private static List<String> keys(Minecraft client) {
        PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
        return PodReadout.texts(client, pod).stream()
                .map(line -> line.getContents() instanceof TranslatableContents contents ? contents.getKey() : "")
                .filter(key -> key.startsWith(KEY))
                .map(key -> key.substring("hud.deepcharter.pod.".length()))
                .toList();
    }

    /** Along a tunnel the readout says where the crust is from the pod as it faces, and what fits that. */
    private static void everyWayIsNamed(ClientGameTestContext context) {
        context.runOnClient(client -> {
            PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
            Direction facing = Direction.fromYRot(pod.getYRot());
            expectWay(pod, facing, "ahead", "scab_drill");
            expectWay(pod, facing.getOpposite(), "behind", "scab_push_back");
            expectWay(pod, facing.getClockWise(), "right", "scab_turn");
            expectWay(pod, facing.getCounterClockWise(), "left", "scab_turn");
            require(
                    PodStatusHud.lidLine(pod, new ScabLid(Direction.UP, 0, 2, 1))
                                            .getContents()
                                    instanceof TranslatableContents over
                            && over.getKey().equals(KEY + "overhead"),
                    "crust on the roof is overhead, and not 0 m up");
        });
    }

    private static void expectWay(PodEntity pod, Direction way, String side, String fix) {
        ScabLid lid = new ScabLid(way, 2, 1, 1);
        boolean named = PodStatusHud.lidLine(pod, lid).getContents() instanceof TranslatableContents line
                && line.getArgs()[0] instanceof Component where
                && where.getContents() instanceof TranslatableContents word
                && word.getKey().equals("hud.deepcharter.scab_side." + side);
        require(named, "crust " + way + " of the pod reads " + side);
        require(
                PodStatusHud.lidFix(pod, lid, true).orElseThrow().getContents() instanceof TranslatableContents line
                        && line.getKey().equals("hud.deepcharter.pod." + fix),
                side + " the readout says " + fix);
        require(PodStatusHud.lidFix(pod, lid, false).isEmpty(), "who knows lids is not told what to press");
    }

    /** On a full plate an empty tank and a load too heavy to climb with stay above what is said of a lid. */
    private static void theTankAndTheLoadComeFirst() {
        int first = IntStream.range(0, PodStatusHud.URGENCY.size())
                .filter(rank -> PodStatusHud.URGENCY.get(rank).startsWith(KEY))
                .findFirst()
                .orElseThrow();
        Stream.of("stranded", "low_fuel_can", "low_fuel_carried", "no_fuel_can", "overloaded")
                .forEach(line -> require(
                        PodStatusHud.URGENCY.indexOf("hud.deepcharter.pod." + line) < first, line + " is over a lid"));
    }

    /** With less and less room a lid and what to do about it leave the plate in one go. */
    private static void aLidAndItsFixGoTogether(ClientGameTestContext context) {
        context.runOnClient(client -> {
            PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
            ScabLid lid = new ScabLid(Direction.fromYRot(pod.getYRot()).getClockWise(), 2, 1, 1);
            List<CockpitHud.Row> rows = Stream.of(
                            Component.translatable("hud.deepcharter.pod.burning"),
                            Component.translatable("hud.deepcharter.pod.stranded"),
                            PodStatusHud.lidLine(pod, lid),
                            PodStatusHud.lidFix(pod, lid, true).orElseThrow(),
                            Component.translatable("hud.deepcharter.pod.overloaded"))
                    .map(line -> new CockpitHud.Row(List.of(new CockpitHud.Cell(new PodStatusHud.Line(line, 0), null))))
                    .toList();
            boolean shown = false;
            boolean gone = false;
            for (int room = 1; room <= rows.size(); room++) {
                long left = CockpitHud.fitting(rows, room, client.font, CockpitLook.current()).stream()
                        .flatMap(row -> row.cells().stream())
                        .filter(cell -> cell.line().text().getContents() instanceof TranslatableContents line
                                && line.getKey().startsWith(KEY))
                        .count();
                require(left != 1, "in " + room + " rows a lid and its fix are both there or both gone");
                shown |= left == 2;
                gone |= left == 0;
            }
            require(shown && gone, "a lid is seen with room, and gives way without");
        });
    }

    private static void everyFormFits(ClientGameTestContext context) {
        context.getInput().resizeWindow(640, 480);
        try {
            context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
            List<String> over = context.computeOnClient(client -> {
                int room = client.getWindow().getGuiScaledWidth()
                        - HudLook.current().podStatusMargin();
                int far = ScabTuning.DEFAULT.place().boreBlocks();
                int rows = ScabTuning.DEFAULT.draw().rows();
                PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
                return Stream.of(Direction.values())
                        .filter(way -> way != Direction.DOWN)
                        .flatMap(way -> Stream.of(0, far).map(off -> new ScabLid(way, off, rows, rows)))
                        .flatMap(lid -> Stream.concat(
                                Stream.of(PodStatusHud.lidLine(pod, lid)),
                                PodStatusHud.lidFix(pod, lid, true).stream()))
                        .filter(line -> client.font.width(line) > room)
                        .map(line -> line.getString())
                        .toList();
            });
            require(over.isEmpty(), "every line of a lid fits the 320 wide GUI: " + over);
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
        }
    }

    private static ServerPlayer pilot(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static PodEntity vehicle(MinecraftServer server) {
        return TestEntities.vehicle(pilot(server), PodEntity.class);
    }

    private static void board(MinecraftServer server) {
        ServerPlayer player = pilot(server);
        PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
        // Over the colony's roofs and the stalks, which would end the look up.
        pod.setNoGravity(true);
        pod.setPos(player.position().add(0, CLEAR, 0));
        player.level().addFreshEntity(pod);
        require(player.startRiding(pod), "the player boards");
    }

    /** Lays a plate of crust two rows thick over the pod, or takes it away, wherever the pod has pushed on to. */
    private static void lid(MinecraftServer server, boolean there) {
        BlockPos middle = vehicle(server).blockPosition();
        for (BlockPos cell :
                BlockPos.betweenClosed(middle.offset(-3, there ? UP : -UP, -3), middle.offset(3, UP + 1, 3))) {
            if (there || pilot(server).level().getBlockState(cell).is(ScabCrust.BLOCK)) {
                pilot(server)
                        .level()
                        .setBlockAndUpdate(cell, (there ? ScabCrust.BLOCK : Blocks.AIR).defaultBlockState());
            }
        }
    }
}
