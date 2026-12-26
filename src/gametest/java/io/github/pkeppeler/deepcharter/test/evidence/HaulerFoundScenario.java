package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ClientNotes;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.ConvoyNineFeature;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TerminalPanelScene;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "hauler-found" for #2550, as a crew meets it: the wreck locator names a Hauler, a ping near the
 * convoy is answered, a drowned pod is clicked and drilled, the node gives its Lymphium, and a Badger lifts the find
 * off the road. Then what they read: Okoro's log, the console with the longest price list at 320 x 240, and the upgrade
 * terminal with a bare Hauler and with a Badger. SHORTCUT: night vision, so that the clip can be followed; the stills
 * of "hauler-convoy" show the place as it is.
 */
public class HaulerFoundScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 30;
    private static final int LINE_TICKS = 80;
    private static final int TOW_FRAMES = 40;
    private static final int TYPED_TICKS = 120;
    private static final double EYE = 1.62;

    @Override
    protected String name() {
        return "hauler-found";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            below(context, singleplayer);
        }
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            read(context, singleplayer);
        }
    }

    private void below(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        List<Vec3> line = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            player.setPermanentlyInvulnerable(true);
            player.getInventory().clearContent();
            player.addEffect(new MobEffectInstance(
                    MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false));
            Charters.found(server, player.getUUID(), "Pell, Orrin and Dace");
            ServerLevel level = TestLayers.level(server, ConvoyNine.LAYER);
            Zones.Span road = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.ROAD_ZONE);
            return ConvoyNine.line(level).stops().stream()
                    .skip(1)
                    .map(stop -> Vec3.atBottomCenterOf(top(level, road, stop.x(), stop.z(), LayerBlocks.DROWNED_POD)))
                    .toList();
        });
        // From over the fourth pod: near enough for the head to be tended.
        put(singleplayer, GameType.CREATIVE, line.get(3).add(0, 5, 0), line.getFirst());
        ClientWait.arrived(context, singleplayer.getServer());
        ClientWait.until(
                context, "the Hauler at the head", client -> hauler(client).isPresent());
        Entity find = context.computeOnClient(client -> hauler(client).orElseThrow());
        int found = find.getId();
        Vec3 head = find.position();
        int badger = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = TestEntities.create(PodRegistry.BADGER, player.level());
            pod.setPos(line.get(3).add(0, 2, 0));
            pod.setYRot(Aim.from(line.get(3), head).yaw());
            player.level().addFreshEntity(pod); // arrived-ok: the player stands there already
            for (ComponentTrack track :
                    List.of(ComponentTrack.LOCATOR, ComponentTrack.LIGHTS, ComponentTrack.SCANNER)) {
                ScannerPods.fit(server, player, pod, track, 2);
            }
            ScannerPods.fit(server, player, pod, ComponentTrack.ENGINE, 4);
            ScannerPods.fit(server, player, pod, ComponentTrack.HULL, 4);
            pod.setFuel(10f);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player should board the Badger");
            }
            return pod.getId();
        });
        ClientWait.until(
                context,
                "the locator reading the find",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && WreckLocator.reading(pod)
                                .map(WreckLocator.Reading::found)
                                .orElse(false));
        settle(context);
        screenshot(context, "locator-reads-hauler");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = podOnServer(server, badger);
            SonarEvents.PINGED
                    .invoker()
                    .onPinged(new SonarPing(pod, (ServerLevel) pod.level(), pod.position(), 32, 48));
        });
        context.waitTicks(5); // tick-wait: the answer reaches the action bar
        screenshot(context, "ping-answered");
        frames(context, 10);
        // The drill on the pod under it.
        context.getInput().holdKey(options -> options.keySprint);
        frames(context, 25);
        screenshot(context, "drill-on-a-drowned-pod");
        context.getInput().releaseKey(options -> options.keySprint);

        singleplayer.getServer().runOnServer(server -> player(server).stopRiding());
        context.waitTicks(LINE_TICKS); // tick-wait: the line about the parked pod's fuel comes, and is cleared below
        onFoot(context, singleplayer, BlockPos.containing(line.get(1)).below(), "drowned-pod");
        BlockPos node = singleplayer.getServer().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, ConvoyNine.LAYER);
            Zones.Span basin = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.BASIN_ZONE);
            ConvoyNine.Stop stop = ConvoyNine.line(level).head();
            return top(level, basin, stop.x(), stop.z(), LayerBlocks.LYMPHIUM_NODE);
        });
        onFoot(context, singleplayer, node, "lymphium-node");
        tow(context, singleplayer, badger, found, head);
    }

    /** Walks up to {@code at}, reads its hint, and clicks it. */
    private void onFoot(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos at, String still) {
        Vec3 middle = Vec3.atCenterOf(at);
        put(singleplayer, GameType.CREATIVE, middle.add(2.4, 1.2, 1.2), middle);
        ClientWait.arrived(context, singleplayer.getServer());
        ClientWait.worldDrawn(context);
        context.getInput().lookAt(at);
        settle(context);
        frames(context, 10);
        screenshot(context, still + "-hint");
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(5); // tick-wait: the answer reaches the action bar
        screenshot(context, still + "-clicked");
        frames(context, 10);
    }

    /** A crewmate in the Badger over the head lifts the Hauler off the road, seen from beside. */
    private void tow(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, int badger, int found, Vec3 head) {
        Vec3 eye = head.add(9, 5, 9);
        put(singleplayer, GameType.SPECTATOR, eye, head.add(0, 4, 0));
        ClientWait.arrived(context, singleplayer.getServer());
        MockPlayer pilot = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            ServerLevel level = TestLayers.level(server, ConvoyNine.LAYER);
            MockPlayer mock = MockPlayers.join(server, "MockPilot", level, head.add(0, 8, 0));
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            UUID crewmate = mock.player().getUUID();
            if (Charters.apply(server, crewmate, charter).isPresent()
                    || Charters.approve(server, player.getUUID(), crewmate).isPresent()) {
                throw new AssertionError("the mock pilot should join the charter");
            }
            PodEntity tower = podOnServer(server, badger);
            tower.setPos(head.add(0, 7, 0));
            if (!mock.player().startRiding(tower)) {
                throw new AssertionError("the mock pilot should board the Badger");
            }
            PodTowing.attach(tower, podOnServer(server, found));
            return mock;
        });
        settle(context);
        singleplayer
                .getServer()
                .runOnServer(server -> pilot.setInput(new Input(false, false, false, false, true, false, false)));
        for (int i = 0; i < TOW_FRAMES; i++) {
            singleplayer.getServer().runOnServer(server -> {
                Vec3 towed = podOnServer(server, found).position();
                // arrived-ok: follows the towed pod block by block, in chunks the player already holds
                aim(server, GameType.SPECTATOR, towed.add(10, 9, 10), towed.add(0, 5.5, 0));
            });
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            frames(context, 1);
            if (i == TOW_FRAMES / 2) {
                screenshot(context, "hauler-under-tow");
            }
        }
        singleplayer.getServer().runOnServer(server -> {
            // Out first: a player who leaves the game takes the pod they ride with them.
            pilot.player().stopRiding();
            pilot.leave();
        });
    }

    /** Okoro's log, the console and the upgrade terminal. */
    private void read(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        OpenGround.prepare(context, singleplayer.getServer());
        TerminalPanelScene.Scene scene = singleplayer.getServer().computeOnServer(TerminalPanelScene::setUp);
        singleplayer.getServer().runOnServer(server -> Notes.find(player(server), Notes.id(ConvoyNineFeature.LOG)));
        ClientWait.until(
                context,
                "the client to know Okoro's log",
                client -> !ClientNotes.entries().isEmpty());
        context.runOnClient(client -> HandbookScreen.openNoteFromWorld(client, Notes.id(ConvoyNineFeature.LOG)));
        ClientWait.screen(context, HandbookScreen.class);
        settle(context);
        screenshot(context, "okoros-log");
        context.setScreen(() -> null);

        context.getInput().resizeWindow(640, 480);
        context.waitTicks(10); // tick-wait: the window takes its size
        open(context, scene.hangar(), HangarScreen.class);
        context.waitTicks(TYPED_TICKS); // tick-wait: the console types itself out, and frames are for the full window
        resizedStill(context, "hangar-console-320x240");
        context.setScreen(() -> null);
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(10); // tick-wait: the window takes its size

        park(context, singleplayer, scene, PodRegistry.HAULER, 0);
        engine(context, scene, "upgrade-terminal-bare-hauler");
        park(context, singleplayer, scene, PodRegistry.BADGER, 4);
        engine(context, scene, "upgrade-terminal-badger-needs-a-hauler");
    }

    private static void park(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            TerminalPanelScene.Scene scene,
            EntityType<PodEntity> type,
            int tier) {
        int id = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            player.level()
                    .getEntitiesOfClass(PodEntity.class, new AABB(scene.upgrade()).inflate(24))
                    .forEach(PodEntity::discard);
            PodEntity pod = TestEntities.create(type, player.level());
            pod.setPos(player.position().add(0, 0, 5));
            player.level().addFreshEntity(pod); // arrived-ok: nobody has moved
            ScannerPods.fit(server, player, pod, ComponentTrack.LIGHTS, 1);
            if (tier > 0) {
                ScannerPods.fit(server, player, pod, ComponentTrack.ENGINE, tier);
            }
            return pod.getId();
        });
        clientEntity(context, id, PodEntity.class);
    }

    private void engine(ClientGameTestContext context, TerminalPanelScene.Scene scene, String still) {
        open(context, scene.upgrade(), UpgradeScreen.class);
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        ClientWait.until(
                context,
                "the parked pod",
                client -> screen.upgrade().flatMap(UpgradeView::pod).isPresent());
        context.runOnClient(client -> {
            UpgradeShown.reveal(screen, ComponentTrack.ENGINE);
            ClientChecks.buttons(screen).stream()
                    .filter(button -> button.getMessage()
                            .getString()
                            .replaceFirst("^> ", "")
                            .startsWith("ENGINE"))
                    .findFirst()
                    .orElseThrow()
                    .onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        });
        ClientWait.until(context, "the engine's tiers", client -> UpgradeShown.isChosen(screen, ComponentTrack.ENGINE));
        typeOut(context);
        settle(context);
        screenshot(context, still);
        context.setScreen(() -> null);
    }

    private static void open(ClientGameTestContext context, BlockPos terminal, Class<? extends Screen> screen) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(terminal)));
        ClientWait.screen(context, screen);
    }

    private void frames(ClientGameTestContext context, int count) {
        for (int i = 0; i < count; i++) {
            context.waitTicks(2); // tick-wait: the recording's pace
            frame(context);
        }
    }

    /** Clears the screen of what is not the find's, twice: hiding the objective says so on the action bar. */
    private static void settle(ClientGameTestContext context) {
        quiet(context);
        context.waitTicks(LINE_TICKS); // tick-wait: the line fades and a slip slides out
        quiet(context);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the view settles
    }

    private static void quiet(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(false);
            client.gui.toastManager().clear();
            StepToast.dismissShown();
            // The objective here is a step of the test mod's sample chapter, which has no words.
            if (ObjectiveHud.shown(client).isPresent()) {
                ObjectiveHud.toggle();
            }
        });
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static Optional<Entity> hauler(Minecraft client) {
        return StreamSupport.stream(
                        ClientLight.clientLevel(client).entitiesForRendering().spliterator(), false)
                .filter(entity -> entity.getType() == PodRegistry.HAULER)
                .findFirst();
    }

    /** The highest {@code block} in the span's rows at a column. Generates the chunk. */
    private static BlockPos top(ServerLevel level, Zones.Span span, int x, int z, Block block) {
        return IntStream.iterate(span.high(), y -> y >= span.low(), y -> y - 1)
                .mapToObj(y -> new BlockPos(x, y, z))
                .filter(at -> level.getBlockState(at).is(block))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no " + block + " at " + x + " " + z));
    }

    private static void put(TestSingleplayerContext singleplayer, GameType mode, Vec3 eye, Vec3 target) {
        singleplayer.getServer().runOnServer(server -> aim(server, mode, eye, target));
    }

    private static void aim(MinecraftServer server, GameType mode, Vec3 eye, Vec3 target) {
        Aim aim = Aim.from(eye, target);
        ServerPlayer player = player(server);
        player.setGameMode(mode);
        player.teleportTo(
                TestLayers.level(server, ConvoyNine.LAYER),
                eye.x,
                eye.y - EYE,
                eye.z,
                Set.of(),
                aim.yaw(),
                aim.pitch(),
                true);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
    }
}
