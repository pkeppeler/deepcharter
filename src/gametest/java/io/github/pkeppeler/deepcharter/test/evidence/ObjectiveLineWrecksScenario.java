package io.github.pkeppeler.deepcharter.test.evidence;

import static io.github.pkeppeler.deepcharter.test.evidence.ObjectiveLineStage.SETTLE_TICKS;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.hangar.TowJob;
import io.github.pkeppeler.deepcharter.hangar.TowJobData;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "objective-line-wrecks" (#2339), the third part of "objective-line": the line on a wreck, with a
 * tug and on a tow.
 */
public class ObjectiveLineWrecksScenario extends EvidenceScenario {
    private static final float NORTH = 180f;
    private static final float WEST = 90f;
    private static final int SMALL_WIDTH = 640;
    private static final int SMALL_HEIGHT = 480;
    private static final int WINDOW_WIDTH = 854;
    private static final int WINDOW_HEIGHT = 480;
    /** East of the hangar, past where its console restores a wreck. */
    private static final int AWAY = 40;

    private static final int TUG_OFF = 4;
    /** Past a tow cable's reach. */
    private static final int AWAY_FROM_THE_POD = 20;
    /** Within a tow cable's reach. */
    private static final int ON_THE_CABLE = 3;

    @Override
    protected String name() {
        return "objective-line-wrecks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            ObjectiveLineStage stage = new ObjectiveLineStage(
                    context, singleplayer, () -> frame(context), name -> screenshot(context, name));
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL));
            stage.watch(SETTLE_TICKS);
            stage.found();
            aMoleInALitTown(stage);
            stage.still(
                    Vec3.atBottomCenterOf(
                            stage.anchor(ColonyAnchor.ORE_PROCESSOR).south(4)),
                    NORTH,
                    "17b-before-the-wreck");
            singleplayer.getServer().runOnServer(server -> {
                PodEntity mole = ObjectiveLineStage.mole(server);
                mole.damageHull(mole.maxHull());
            });
            stage.shot("18-wreck");
            lostMole(stage);
            crewStates(stage);
        }
    }

    /** A pilot past their first sale, with money, and their Mole in the hangar of a lit town. */
    private void aMoleInALitTown(ObjectiveLineStage stage) {
        ClientGameTestContext context = stage.context();
        TestSingleplayerContext singleplayer = stage.singleplayer();
        BlockPos pad = stage.anchor(ColonyAnchor.HANGAR).south(8);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.teleportTo(
                    server.overworld(), pad.getX() + 0.5, pad.getY(), pad.getZ() + 0.5, Set.of(), NORTH, 0f, true);
            player.getInventory().add(new ItemStack(TownFuse.ITEM));
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            if (!Terminals.powerOn(player)) {
                throw new AssertionError("the power should go on");
            }
        });
        context.waitTicks(singleplayer.getServer().computeOnServer(TownLights::lightingTicks)
                + SETTLE_TICKS); // tick-wait: the light runs out from the breaker over a fixed time
        stage.done(
                "back_online/power_town",
                "meet_the_mole/board_mole",
                "fuel_is_life/fly_mole",
                "fuel_is_life/drill_down",
                "fuel_is_life/return_to_colony",
                "every_sale_counts/sell_ore");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            // The hangar may have issued it already.
            MoleIssue.issue(server, player);
            ObjectiveLineStage.mole(server);
            player.getInventory().clearContent();
            ObjectiveMemory.change(
                    player, memory -> memory.withWalked().withFlown().withDrilled());
            TestMoney.deposit(server, ObjectiveLineStage.charter(server).id(), 500);
        });
    }

    /** The wreck away from the console: the line and the chat line after a respawn, and the free tug's line. */
    private void lostMole(ObjectiveLineStage stage) {
        ClientGameTestContext context = stage.context();
        TestSingleplayerContext singleplayer = stage.singleplayer();
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            BlockPos hangar = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
            ObjectiveLineStage.mole(server).setPos(Vec3.atBottomCenterOf(hangar.east(AWAY)));
            ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(player, player, false);
        });
        stage.shot("19-wreck-and-chat");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charter charter =
                    Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
            server.getDataStorage()
                    .computeIfAbsent(TowJobData.TYPE)
                    .put(new TowJobData.Job(
                            charter.id(),
                            Optional.empty(),
                            false,
                            false,
                            Optional.of(0),
                            false,
                            Optional.empty(),
                            true,
                            Optional.of(UUID.randomUUID())));
        });
        // A second notice, so that the chat beside the line is the free one.
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ObjectiveMemory.change(player, memory -> memory.withToldOfTug(false));
            ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(player, player, false);
        });
        stage.shot("20-free-tug");
        context.getInput().resizeWindow(SMALL_WIDTH, SMALL_HEIGHT);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the GUI lays out at the new size
        resizedStill(context, "21-wreck-320-wide");
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the GUI lays out at the old size again
    }

    /** A bare Mole in a crew that has fitted a scanner, and a tug with nothing it can do. */
    private void crewStates(ObjectiveLineStage stage) {
        ClientGameTestContext context = stage.context();
        TestSingleplayerContext singleplayer = stage.singleplayer();
        stage.done("seeing_below/install_scanner");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            Wrecks.restore(mole, mole.maxHull());
            mole.setPos(Vec3.atBottomCenterOf(
                    Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow()));
        });
        BlockPos bay = stage.anchor(ColonyAnchor.HANGAR);
        stage.still(Vec3.atBottomCenterOf(bay.east(12)), WEST, "22-bare-mole");
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charter charter =
                    Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
            HandbookChapters.all(server).stream()
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .filter(entry -> !entry.id().getPath().equals("handbook/staying_safe/line_slab"))
                    .forEach(entry -> HandbookProgressData.get(server).complete(charter.id(), entry.id()));
            PodEntity tug = PodRegistry.TUG.create(server.overworld(), EntitySpawnReason.COMMAND);
            if (tug == null) {
                throw new AssertionError("no tug");
            }
            tug.setPos(ObjectiveLineStage.mole(server).position().add(0, 0, TUG_OFF));
            server.overworld().addFreshEntity(tug);
            player.startRiding(tug);
        });
        stage.watch(SETTLE_TICKS);
        stage.shot("23-grounded-tug");
        towingStates(stage);
    }

    /** A dry pod for a tug and on foot, and a wreck on a Mole's cable. */
    private void towingStates(ObjectiveLineStage stage) {
        ClientGameTestContext context = stage.context();
        TestSingleplayerContext singleplayer = stage.singleplayer();
        // Open ground, out of the bay and past where the console restores a wreck.
        Vec3 out = singleplayer
                .getServer()
                .computeOnServer(server -> Vec3.atBottomCenterOf(ColonyLayout.read(server)
                        .digYard()
                        .orElseThrow()
                        .middle(Colony.placed(server).orElseThrow().center())
                        .above()));
        stand(singleplayer);
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.setPos(out);
            PodFuelSlot.container(mole).clearContent();
            mole.setFuel(0f);
            mole.setStranded(true);
        });
        stage.still(out.add(0, 0, ON_THE_CABLE + 1), NORTH, "25-dry-away");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity tug = PodRegistry.TUG.create(server.overworld(), EntitySpawnReason.COMMAND);
            if (tug == null) {
                throw new AssertionError("no tug");
            }
            tug.setPos(out.add(AWAY_FROM_THE_POD, 0, 0));
            server.overworld().addFreshEntity(tug);
            player.startRiding(tug);
        });
        stage.shot("26-tug-to-a-dry-pod");
        stand(singleplayer);
        BlockPos console = singleplayer
                .getServer()
                .computeOnServer(server -> Hangar.consolePos(server).orElseThrow());
        singleplayer.getServer().runOnServer(server -> {
            // No tow job any more: its own lines would take the place of these in the tug it pays for.
            CharterId charter = ObjectiveLineStage.charter(server).id();
            server.getDataStorage()
                    .computeIfAbsent(TowJobData.TYPE)
                    .put(new TowJobData.Job(
                            charter,
                            TowJob.jobWreck(server, charter),
                            true,
                            true,
                            Optional.empty(),
                            false,
                            Optional.empty(),
                            true,
                            Optional.empty()));
            server.getPlayerList()
                    .getPlayers()
                    .getFirst()
                    .teleportTo(
                            server.overworld(),
                            console.getX() + 0.5,
                            console.getY(),
                            console.getZ() + 2.5,
                            Set.of(),
                            NORTH,
                            0f,
                            true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Terminals.act(player, console, HangarTerminal.BUY_TUG, new CompoundTag())
                    .ifPresent(refusal -> {
                        throw new AssertionError("the console should sell a tug: " + refusal);
                    });
        });
        stage.watch(SETTLE_TICKS);
        // The console's own screen opens with the sale.
        context.setScreen(() -> null);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            boughtTug(server).setPos(out.add(ON_THE_CABLE, 0, 0));
            player.teleportTo(server.overworld(), out.x + ON_THE_CABLE, out.y, out.z + 2, Set.of(), NORTH, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().startRiding(boughtTug(server)));
        stage.shot("26b-beside-the-dry-pod");
        stand(singleplayer);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity tug = boughtTug(server);
            tug.cargo().takeOne(tug, HoldReason.BY_HAND, PodRegistry.TOW_CABLE);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            player.teleportTo(
                    server.overworld(), out.x + ON_THE_CABLE / 2.0, out.y, out.z + 4, Set.of(), NORTH, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        stage.shot("26c-hook-on-foot");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().clearContent();
            player.startRiding(boughtTug(server));
        });
        stage.watch(SETTLE_TICKS);
        singleplayer
                .getServer()
                .runOnServer(server -> PodTowing.attach(boughtTug(server), ObjectiveLineStage.mole(server)));
        stage.shot("27-tug-tows-a-dry-pod");
        singleplayer.getServer().runOnServer(server -> PodTowing.detach(ObjectiveLineStage.mole(server)));
        stand(singleplayer);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.setPos(out);
            mole.setStranded(false);
            mole.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            PodEntity wreck = PodRegistry.POD.create(server.overworld(), EntitySpawnReason.COMMAND);
            if (wreck == null) {
                throw new AssertionError("no pod");
            }
            wreck.setPos(out.add(ON_THE_CABLE, 0, 0));
            server.overworld().addFreshEntity(wreck);
            wreck.damageHull(wreck.maxHull());
            player.startRiding(mole);
            PodTowing.attach(mole, wreck);
        });
        // From behind her: the pod on her cable hangs where the first person view would be.
        context.getInput().pressKey(options -> options.keyTogglePerspective);
        stage.shot("28-mole-tows-a-wreck");
        context.getInput().pressKey(options -> options.keyTogglePerspective);
        context.getInput().pressKey(options -> options.keyTogglePerspective);
    }

    private static PodEntity boughtTug(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        UUID tug = HangarData.readable(server)
                .orElseThrow()
                .tugOf(player.getUUID())
                .orElseThrow()
                .pod();
        return Hangar.podOf(server, tug).orElseThrow();
    }

    /** Off the pod, which stays where it is. */
    private static void stand(TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().stopRiding());
    }
}
