package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.BadgerWreck;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.ThrownKit;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import io.github.pkeppeler.deepcharter.suit.SuitReserve;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "hush" for #920: the whole fight, alone, at the Badger's shrine in the real Quiet and by the game's
 * own light. The skin at rest over the grown-in wreck; a step that ripples it; the first cut that wakes it; it comes
 * down, holds the player and lets go of silence; a decoy that draws it off while the rest is cut; a charge into its
 * body; and the tow out through the roof.
 */
public class HushScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 60;
    private static final int TICKS_PER_FRAME = 5;
    private static final double EYE = 1.62;
    /** Where the Prospector waits, blocks east of the wreck, under the bore. */
    private static final int POD_EAST = 7;

    /** Blocks the flat ground before the shrine reaches south, and west of its middle. */
    private static final int APRON = 10;

    /** A hotbar slot with nothing in it: the first holds the handbook every new player is handed. */
    private static final int EMPTY_SLOT = 8;

    private static final int LIGHT_RADIUS = 16;
    private static final int LONGEST_TICKS = 1200;

    private Vec3 middle = Vec3.ZERO;
    private UUID badger = new UUID(0, 0);
    private UUID tower = new UUID(0, 0);

    @Override
    protected String name() {
        return "hush";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            stage(context, game);
            rest(context, game);
            wakeAndHold(context, game);
            lureAndCut(context, game);
            chargeAndTow(context, game);
        }
    }

    /**
     * The shrine as the world makes it. SHORTCUT: the crew's bore and its pod are set down beside it, and
     * it has no charter, whose transmissions would cover the view.
     */
    private void stage(ClientGameTestContext context, TestSingleplayerContext game) {
        middle = game.getServer().computeOnServer(HushScenario::shrine);
        look(game, at(-5, 11), middle.add(1, 13, -2));
        ClientWait.arrived(context, game.getServer());
        ClientWait.lightSettled(
                context, game.getServer(), BadgerShrine.LAYER, (int) middle.x + POD_EAST, (int) middle.z, LIGHT_RADIUS);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the shrine's chunks tick, and its wreck with them
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.getInventory().clearContent();
            player.setHealth(player.getMaxHealth());
            ServerLevel level = player.level();
            PodEntity wreck = wreck(level, middle);
            if (!PodGrowth.holds(wreck)) {
                throw new AssertionError("the shrine's wreck should be grown in");
            }
            badger = wreck.getUUID();
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
            pod.setPos(at(POD_EAST + 0.5, 0.5));
            pod.setFuel(100f);
            level.addFreshEntity(pod);
            tower = pod.getUUID();
        });
        context.waitTicks(20); // tick-wait: the pod reaches the client
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            // The crew has no charter here, so the objective line would send it to the contract terminal.
            ObjectiveHud.toggle();
            Objects.requireNonNull(client.player, "the player is in the world")
                    .getInventory()
                    .setSelectedSlot(EMPTY_SLOT);
        });
        look(game, at(-5, 11), middle.add(1, 13, -2));
        context.waitTicks(80); // tick-wait: the line that says the objective is hidden fades
    }

    /** Generates the shrine, clears the apron before it and the bore beside it, and says where its middle stands. */
    static Vec3 shrine(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        player.getInventory().clearContent();
        ServerLevel level = TestLayers.level(server, BadgerShrine.LAYER);
        ChunkPos site = BadgerShrine.chunk(level.getSeed());
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                level.getChunk(site.x() + dx, site.z() + dz, ChunkStatus.FULL);
            }
        }
        LayerChain.Band band = TestLayers.band(level, BadgerShrine.LAYER);
        int floor = BadgerWreck.floor(level.getChunk(site.x(), site.z()), band)
                .orElseThrow(() -> new AssertionError("the shrine's chunk holds no offering"));
        BlockPos foot = BadgerShrine.at(site, POD_EAST, floor, 0);
        RoomCarver.carve(level, foot.offset(-3, -1, -2), foot.offset(2, -1, 2), Blocks.BASALT.defaultBlockState());
        RoomCarver.carve(
                level,
                foot.offset(-3, 0, -2),
                new BlockPos(
                        foot.getX() + 2, Zones.span(band, BadgerShrine.ZONE).high() + 24, foot.getZ() + 2),
                Blocks.AIR.defaultBlockState());
        // A flat apron before the shrine, so that a walk of a few steps meets no rock.
        BlockPos apron = BadgerShrine.at(site, -APRON, floor, 4);
        RoomCarver.carve(level, apron.below(), apron.offset(APRON + 6, -1, APRON), Blocks.BASALT.defaultBlockState());
        RoomCarver.carve(level, apron, apron.offset(APRON + 6, 9, APRON), Blocks.AIR.defaultBlockState());
        return Vec3.atLowerCornerOf(BadgerShrine.at(site, 0, floor, 0));
    }

    /** The Badger's wreck on the shrine whose middle is {@code middle}. */
    static PodEntity wreck(ServerLevel level, Vec3 middle) {
        List<PodEntity> wrecks = level.getEntitiesOfClass(
                PodEntity.class,
                AABB.ofSize(middle, 8, 8, 8),
                pod -> pod.chassis().equals(Chassis.BADGER));
        if (wrecks.size() != 1) {
            throw new AssertionError("one Badger wreck lies on the shrine, found " + wrecks);
        }
        return wrecks.getFirst();
    }

    static HushShape.Lobe lobe(PodEntity wreck) {
        return Hush.lobe(wreck).orElse(HushShape.Lobe.NONE);
    }

    private void rest(ClientGameTestContext context, TestSingleplayerContext game) {
        screenshot(context, "hush-1-at-rest-over-the-shrine");
        hold(context, 20);
        // Steps along the shrine's south side, which the skin over them answers.
        for (int step = 0; step < 24; step++) {
            double x = -7 + step * 0.4;
            look(game, at(x, 8), middle.add(x, 26, 1));
            context.waitTicks(2); // tick-wait: a walker's pace
            frame(context);
        }
        screenshot(context, "hush-2-a-step-ripples-it");
        frame(context);
    }

    private void wakeAndHold(ClientGameTestContext context, TestSingleplayerContext game) {
        look(game, at(0.5, 4.6), middle.add(0, 2, 0));
        hold(context, 20);
        // It cuts, and goes on cutting under what comes down: the lesson, once.
        until(
                context,
                game,
                "it is over the cutter",
                (player, wreck) -> player.attack(wreck),
                wreck -> lobe(wreck).depth() > 14);
        look(game, at(0.5, 4.6), middle.add(0.5, 14, 2));
        hold(context, 5);
        screenshot(context, "hush-3-it-comes-down-on-the-noise");
        until(
                context,
                game,
                "it holds the player",
                (player, wreck) -> player.attack(wreck),
                wreck -> wreck.level().players().stream().anyMatch(Hush::isHeld));
        hold(context, 10);
        screenshot(context, "hush-4-it-holds-you");
        until(
                context,
                game,
                "it lets go of silence",
                (player, wreck) -> {},
                wreck -> wreck.level().players().stream().noneMatch(Hush::isHeld));
        hold(context, 60);
    }

    private void lureAndCut(ClientGameTestContext context, TestSingleplayerContext game) {
        look(game, at(0.5, 7), at(-20, 7).add(0, EYE, 0));
        toss(game, Consumable.THROWN_DECOY);
        look(game, at(2.5, 5), at(-12, 7).add(0, 9, 0));
        until(context, game, "it lies on the decoy", (player, wreck) -> player.attack(wreck), this::isOnDecoy);
        screenshot(context, "hush-5-a-decoy-draws-it-off");
        breathe(game);
        until(
                context,
                game,
                "the wreck is free",
                (player, wreck) -> {
                    // SHORTCUT: nothing more comes for the player while the last strands are cut.
                    player.setHealth(player.getMaxHealth());
                    player.attack(wreck);
                },
                wreck -> !PodGrowth.holds(wreck));
        hold(context, 10);
        screenshot(context, "hush-6-cut-free-in-its-grip");
    }

    private void chargeAndTow(ClientGameTestContext context, TestSingleplayerContext game) {
        look(game, at(2.5, 5), at(-20, 7).add(0, EYE, 0));
        toss(game, Consumable.THROWN_DECOY);
        look(game, at(2.5, 5), at(-9, 7).add(0, 9, 0));
        until(context, game, "it is down again", (player, wreck) -> {}, this::isOnDecoy);
        hold(context, 40);
        look(game, at(2.5, 5), at(-20, 7).add(0, EYE, 0));
        toss(game, Consumable.THROWN_CHARGE);
        look(game, at(2.5, 5), at(-9, 7).add(0, 12, 0));
        hold(context, 95);
        screenshot(context, "hush-7-a-charge-drives-it-up");
        ClientWait.arrived(context, game.getServer());
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.require(player.level(), tower, PodEntity.class);
            PodTowing.attach(pod, TestEntities.require(player.level(), badger, PodEntity.class));
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player should board the Prospector");
            }
        });
        // The view the game gives every pilot as they board; the test client keeps its own until told.
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        hold(context, 20);
        context.getInput().holdKey(options -> options.keyJump);
        until(
                context,
                game,
                "the Badger is out of the Quiet",
                (player, wreck) -> {},
                wreck -> !PodGrowth.of(wreck).awake());
        hold(context, 20);
        screenshot(context, "hush-8-out-of-the-quiet");
        context.getInput().releaseKey(options -> options.keyJump);
        hold(context, 10);
    }

    /** Whether the skin is drawn down west of the wreck, where the decoys are thrown, and not over the player. */
    private boolean isOnDecoy(PodEntity wreck) {
        HushShape.Lobe lobe = lobe(wreck);
        return lobe.x() < middle.x - 6 && lobe.depth() > 18;
    }

    /** SHORTCUT: the player opens an air canister, which the repair station sells, without holding one. */
    private static void breathe(TestSingleplayerContext game) {
        game.getServer().runOnServer(server -> {
            var _ = SuitReserve.topUp(
                    server.getPlayerList().getPlayers().getFirst(), SuitTuning.DEFAULT.canisterSeconds());
        });
    }

    private Vec3 at(double east, double south) {
        return middle.add(east, 0, south);
    }

    static void look(TestSingleplayerContext game, Vec3 feet, Vec3 target) {
        Vec3 d = target.subtract(feet.add(0, EYE, 0));
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-d.y, Math.hypot(d.x, d.z)));
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.teleportTo(
                    TestLayers.level(server, BadgerShrine.LAYER), feet.x, feet.y, feet.z, Set.of(), yaw, pitch, true);
        });
    }

    private static void toss(TestSingleplayerContext game, Consumable item) {
        game.getServer().runOnServer(server -> {
            var refused =
                    ThrownKit.throwFrom(server.getPlayerList().getPlayers().getFirst(), item, ThrownKitTuning.DEFAULT);
            if (refused.isPresent()) {
                throw new AssertionError("the throw was refused: " + refused.get());
            }
        });
    }

    /** Records {@code ticks} ticks. */
    private void hold(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick += TICKS_PER_FRAME) {
            context.waitTicks(TICKS_PER_FRAME - 1); // tick-wait: the recording's pace
            frame(context);
        }
    }

    /** Records, doing {@code act} on the server each frame, until {@code done}. */
    private void until(
            ClientGameTestContext context,
            TestSingleplayerContext game,
            String what,
            BiConsumer<ServerPlayer, PodEntity> act,
            Predicate<PodEntity> done) {
        for (int tick = 0; tick < LONGEST_TICKS; tick += TICKS_PER_FRAME) {
            boolean there = game.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity wreck = TestEntities.require(player.level(), badger, PodEntity.class);
                act.accept(player, wreck);
                return done.test(wreck);
            });
            if (there) {
                return;
            }
            context.waitTicks(TICKS_PER_FRAME - 1); // tick-wait: the recording's pace
            frame(context);
        }
        throw new AssertionError("waited " + LONGEST_TICKS + " ticks in vain: " + what);
    }
}
