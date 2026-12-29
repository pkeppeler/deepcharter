package io.github.pkeppeler.deepcharter.test;

import com.google.common.collect.Streams;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.creature.GreatListenerRings;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerBody;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerRing;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerSigns;
import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientTestWatchdog;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.CrewMapScene;
import io.github.pkeppeler.deepcharter.test.support.GreatListenerCampaign;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.resources.sounds.BiomeAmbientSoundsHandler;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

/**
 * The Great Listener (#929) in a campaign world, from a crew's arrival to a restart: its lair is chosen and laid with
 * nobody asking, a hand on the Nervium wakes it, a click of the mouse sets a charge on a node, and a server that stops
 * while that burns counts it and has it awake again when it starts.
 */
public class GreatListenerClientTest implements FabricClientGameTest {
    private static final Duration LIMIT = Duration.ofMinutes(4);

    /** What is in view of one who looks straight up: the middle of the hall, and the body as it is drawn. */
    private record Sight(boolean middle, boolean drawn) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        ClientTestWatchdog.shared().arm(getClass().getSimpleName(), LIMIT);
        TestWorldSave save;
        CharterId charter;
        try (TestSingleplayerContext world = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(settings -> settings.setSeed(GreatListenerCampaign.SEED))
                .create()) {
            TestServerContext server = world.getServer();
            ClientWait.until(context, "the player in the world", client -> client.player != null);
            charter = server.computeOnServer(running -> {
                ServerPlayer player = player(running);
                player.setGameMode(GameType.SURVIVAL);
                player.setPermanentlyInvulnerable(true);
                Charters.found(running, player.getUUID(), "Great Listener Test");
                return Charters.readableCharterOf(running, player.getUUID())
                        .orElseThrow()
                        .id();
            });
            LairData.Lair lair = GreatListenerCampaign.arrive(context, server);
            itHangsInTheRoof(context, server, lair, true);
            aHandOnTheNerviumWakesIt(context, server, lair);
            theLairIsOnTheMap(context, lair);
            aRingIsDrawnWhereItStrikes(context, server, lair);
            aClickSetsACharge(context, server, lair);
            server.runOnServer(running -> {
                // As one who left in a pod on low ground, before the floor was laid through where it stands.
                PodEntity pod = TestEntities.create(PodRegistry.POD, running.overworld());
                pod.setPos(Vec3.atBottomCenterOf(lair.middle().pos().offset(3, -1, 3)));
                running.overworld().addFreshEntity(pod);
                ClientChecks.require(player(running).startRiding(pod), "the player should sit down in the pod");
            });
            save = world.getWorldSave();
        }
        try (TestSingleplayerContext world = save.open()) {
            ClientWait.until(context, "the player in the reopened world", client -> client.player != null);
            world.getServer().runOnServer(running -> {
                LairData.Lair lair = LairData.lair(running).orElseThrow();
                ServerLevel level = running.overworld();
                PodEntity pod = TestEntities.vehicle(player(running), PodEntity.class);
                ClientChecks.require(
                        pod.getY() >= lair.middle().pos().getY(),
                        "who left in a pod in the floor should come back over it, not at " + pod.position());
                float driven = GreatListenerData.of(running, charter).driven();
                ClientChecks.require(
                        driven == 0.25f, "the charge that burned as the server stopped is a blow, not " + driven);
                ClientChecks.require(!GreatListener.rouse(level, lair), "it should be awake in the reopened world");
                ClientChecks.require(
                        level.getBlockState(lair.nervium()).is(LayerBlocks.NERVIUM_NODE), "its lair is as it was");
            });
            CrewMapScene.fit(world, false);
            CrewMapScene.awaitFitted(context, new MapFeatures(true, true, true, false, false));
            theMapNames(context, lairOf(world.getServer()), "Great Listener");
            theHallsFallSilent(context, world.getServer(), charter);
            theMapNames(context, lairOf(world.getServer()), "Silent lair");
            itSleepsAgain(context, world.getServer());
        }
    }

    private static void aHandOnTheNerviumWakesIt(
            ClientGameTestContext context, TestServerContext server, LairData.Lair lair) {
        server.runOnServer(running -> {
            GreatListenerCampaign.to(
                    running, Vec3.atBottomCenterOf(lair.middle().pos()), 0, 0);
            ServerLevel level = running.overworld();
            BlockPos node = lair.nervium();
            level.getBlockState(node)
                    .useWithoutItem(
                            level,
                            player(running),
                            new BlockHitResult(Vec3.atCenterOf(node), Direction.UP, node, false));
            ClientChecks.require(!GreatListener.rouse(level, lair), "a hand on the Nervium should wake it");
            // It is heard all through the rest: legs stay down while it sounds.
            Vec3 decoy = Vec3.atBottomCenterOf(lair.middle().pos()).add(16, 0, 0);
            DrawSources.addDecoy(level, decoy, 40, level.getGameTime() + 12_000);
        });
        ClientWait.arrived(context, server);
        ClientWait.until(
                context,
                "its nodes are lit",
                () -> server.computeOnServer(running -> nodes(running, lair).size() >= 2),
                () -> server.computeOnServer(running -> "open: " + nodes(running, lair)));
    }

    /**
     * What is drawn on the ground before a strike: a ring as wide as it hits, and one in it, with no particles at all.
     */
    private static void aRingIsDrawnWhereItStrikes(
            ClientGameTestContext context, TestServerContext server, LairData.Lair lair) {
        Vec3 eastward = Vec3.atBottomCenterOf(lair.middle().pos()).add(7, 0, 0);
        server.runOnServer(running -> GreatListenerCampaign.to(running, eastward, -90, 15));
        ClientWait.arrived(context, server);
        ParticleStatus was = context.computeOnClient(client -> {
            ParticleStatus set = client.options.particles().get();
            client.options.particles().set(ParticleStatus.MINIMAL);
            return set;
        });
        double radius = GreatListenerRing.radius();
        ClientWait.until(
                context,
                "a ring on the ground as wide as it hits, and one in it that closes",
                client -> {
                    double[] wide = wide(client);
                    return isAt(client, eastward)
                            && wide.length == 2
                            && Math.abs(wide[0] - radius) < 0.001
                            && wide[1] < radius - 0.5;
                },
                client -> Arrays.toString(wide(client)));
        // In the picture too, and not only worked out: the middle of it, clear of the HUD's own amber.
        BufferedImage shot = ScreenInk.shot(context, "great-listener-ring");
        int warm = 0;
        for (int x = shot.getWidth() / 5; x < shot.getWidth() * 4 / 5; x++) {
            for (int y = shot.getHeight() / 5; y < shot.getHeight() * 3 / 5; y++) {
                int color = shot.getRGB(x, y);
                boolean isWarm = ARGB.red(color) > 180 && ARGB.red(color) > 2 * ARGB.blue(color);
                warm += isWarm ? 1 : 0;
            }
        }
        ClientChecks.require(warm > 150, "the ring is in the picture, which has " + warm + " warm pixels");
        context.runOnClient(client -> {
            client.options.particles().set(was);
        });
    }

    /** How far each of the rings on the ground reaches from the place it lies round, none while there is no body. */
    private static double[] wide(Minecraft client) {
        return body(client).map(body -> wide(client, body)).orElseGet(() -> new double[0]);
    }

    private static double[] wide(Minecraft client, GreatListenerBody body) {
        ClientLevel level = Objects.requireNonNull(client.level, "in a world");
        Vec3 at = body.motion().pose().legs().stream()
                .flatMap(leg -> leg.strike().stream())
                .max(Comparator.comparingLong(GreatListenerPose.Strike::falls))
                .map(GreatListenerPose.Strike::at)
                .orElse(Vec3.ZERO);
        return GreatListenerRings.rings(level, body, (double) level.getGameTime()).stream()
                .mapToDouble(ring -> ring.pieces().stream()
                        .mapToDouble(piece -> piece.b().subtract(at).horizontalDistance())
                        .max()
                        .orElseThrow())
                .toArray();
    }

    /** With the mouse, as a player does it: the charge goes on the node, and leaves the hand. */
    private static void aClickSetsACharge(ClientGameTestContext context, TestServerContext server, LairData.Lair lair) {
        Vec3 place = server.computeOnServer(running -> {
            ServerPlayer player = player(running);
            Vec3 middle = Vec3.atBottomCenterOf(lair.middle().pos());
            // The one farthest from the decoy, which no leg strikes near.
            Vec3 node = nodes(running, lair).stream()
                    .min(Comparator.comparingDouble(at -> at.x))
                    .orElseThrow();
            Vec3 in = middle.subtract(node).multiply(1, 0, 1).normalize();
            Vec3 feet = new Vec3(node.x, node.y - 2.5, node.z).add(in.scale(2.5));
            Aim aim = Aim.from(feet.add(0, player.getEyeHeight(), 0), node);
            GreatListenerCampaign.to(running, feet, aim.yaw(), aim.pitch());
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RepairRegistry.item(Consumable.DYNAMITE)));
            return feet;
        });
        ClientWait.arrived(context, server);
        ClientWait.until(
                context,
                "the player by the node on the client too, with the charge in hand",
                client -> client.player != null
                        && isAt(client, place)
                        && client.player.getMainHandItem().is(RepairRegistry.item(Consumable.DYNAMITE)));
        context.takeScreenshot("great-listener-node");
        airRunsOut(context, server);
        context.getInput().pressKey(options -> options.keyUse);
        ClientWait.until(
                context,
                "the charge is set, and the server stops while it burns",
                () -> server.computeOnServer(
                        running -> player(running).getMainHandItem().isEmpty()),
                () -> "still in the hand");
    }

    /** Standing in it is finding it: the player's client is told where it lies, which the explored map marks. */
    private static void theLairIsOnTheMap(ClientGameTestContext context, LairData.Lair lair) {
        ClientWait.until(
                context,
                "the client is told where the lair lies",
                client -> client.player != null
                        && GreatListenerSigns.of(client.player)
                                .equals(new GreatListenerSigns.Signs(Optional.of(lair.middle()), false)));
        int chimes = chimes(context);
        ClientChecks.require(chimes > 0, "the Halls should chime for a charter that it still hears");
    }

    /**
     * How often the Halls chime in ten minutes of their ambience, played in one tick: a chance of 0.0016 a tick makes
     * 19, and none at all is one run in 200 million.
     */
    private static int chimes(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            int[] heard = {0};
            SoundEventListener listener = (sound, events, range) -> {
                if (sound.getIdentifier()
                        .equals(DeepSound.AMBIENT_LAYER_5_CHIME.event().location())) {
                    heard[0]++;
                }
            };
            client.getSoundManager().addListener(listener);
            BiomeAmbientSoundsHandler ambience =
                    new BiomeAmbientSoundsHandler(Objects.requireNonNull(client.player), client.getSoundManager());
            for (int tick = 0; tick < 12_000; tick++) {
                ambience.tick();
            }
            client.getSoundManager().removeListener(listener);
            return heard[0];
        });
    }

    /** Once the charter has driven it off, the client is told, and the Halls chime no more. */
    private static void theHallsFallSilent(ClientGameTestContext context, TestServerContext server, CharterId charter) {
        server.runOnServer(running -> {
            GreatListenerData.update(running, charter, was -> new BossData.Record(1, true));
        });
        ClientWait.until(
                context,
                "the client is told of the silence",
                client -> client.player != null
                        && GreatListenerSigns.of(client.player).silent());
        int chimes = chimes(context);
        ClientChecks.require(chimes == 0, "the Halls should be silent, they chimed " + chimes + " times");
    }

    /** For a charter that has driven it off there is nothing in the roof once it sleeps. */
    private static void itSleepsAgain(ClientGameTestContext context, TestServerContext server) {
        LairData.Lair lair = lairOf(server);
        server.runOnServer(running -> player(running).stopRiding());
        itHangsInTheRoof(context, server, lair, true);
        server.runOnServer(running -> GreatListener.forget(running.overworld(), lair));
        ClientWait.until(
                context,
                "the client is told that it sleeps",
                client -> body(client)
                        .filter(body -> body.pose().phase() == GreatListenerPose.Phase.SLEEPS)
                        .isPresent());
        itHangsInTheRoof(context, server, lair, false);
    }

    /** Whether one who stands at the edge of its floor and looks straight up, the middle out of view, is drawn it. */
    private static void itHangsInTheRoof(
            ClientGameTestContext context, TestServerContext server, LairData.Lair lair, boolean drawn) {
        Vec3 edge = Vec3.atBottomCenterOf(lair.middle().pos()).add(17, 1, 0);
        server.runOnServer(running -> GreatListenerCampaign.to(running, edge, 0, 0));
        ClientWait.arrived(context, server);
        // All in one poll: from high over the hall the client has the body already, and it drops it on the way here and
        // gets it again. It moves its player, and gives the body its pose, in ticks of its own.
        AtomicReference<@Nullable Sight> seen = new AtomicReference<>();
        ClientWait.until(
                context,
                "the player at the edge, and the body there in its pose",
                client -> {
                    seen.set(
                            isAt(client, edge)
                                    ? body(client)
                                            .filter(GreatListenerClientTest::isInItsPose)
                                            .map(body -> straightUp(client, body))
                                            .orElse(null)
                                    : null);
                    return seen.get() != null;
                },
                client -> "the player at " + ClientSession.player(client).position() + ", the body " + body(client));
        Sight sight = Objects.requireNonNull(seen.get(), "seen by the poll");
        ClientChecks.require(!sight.middle(), "the middle of the hall is out of this view");
        ClientChecks.require(
                drawn == sight.drawn(), "from the edge, looking up, it should be " + (drawn ? "drawn" : "gone"));
    }

    private static Sight straightUp(Minecraft client, GreatListenerBody body) {
        Vec3 eye = ClientSession.player(client).getEyePosition();
        Frustum up = new Frustum(
                new Matrix4f().rotationX(-Mth.HALF_PI), new Matrix4f().perspective(70 * Mth.DEG_TO_RAD, 1, 0.05f, 512));
        up.prepare(eye.x, eye.y, eye.z);
        return new Sight(
                up.isVisible(body.getBoundingBox()),
                client.getEntityRenderDispatcher().shouldRender(body, up, eye.x, eye.y, eye.z, 1f));
    }

    /** Whether the client has moved its own player to {@code place}, a little after the server did. */
    private static boolean isAt(Minecraft client, Vec3 place) {
        return ClientSession.player(client).position().subtract(place).horizontalDistance() < 0.5;
    }

    private static boolean isInItsPose(GreatListenerBody body) {
        return !body.pose().legs().isEmpty() && body.motion().pose().equals(body.pose());
    }

    /** The body, while the client has one: it comes and goes as its player moves. */
    private static Optional<GreatListenerBody> body(Minecraft client) {
        return Optional.ofNullable(client.level).stream()
                .flatMap(level -> Streams.stream(level.entitiesForRendering()))
                .filter(GreatListenerBody.class::isInstance)
                .map(GreatListenerBody.class::cast)
                .findFirst();
    }

    private static LairData.Lair lairOf(TestServerContext server) {
        return server.computeOnServer(running -> LairData.lair(running).orElseThrow());
    }

    /** The explored map, opened with its key in the pod, marks the lair and calls it {@code name}. */
    private static void theMapNames(ClientGameTestContext context, LairData.Lair lair, String name) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ExploredViewScreen map =
                context.computeOnClient(client -> ClientSession.screen(client, ExploredViewScreen.class));
        ClientWait.until(context, "the map whole", client -> !map.loading());
        context.runOnClient(client -> {
            map.enlarge(1);
            map.moveTo(lair.middle().pos());
        });
        ClientWait.until(
                context,
                "the lair on the map as " + name,
                client -> map.labels().contains(name),
                client -> "" + map.labels());
        context.takeScreenshot(
                "great-listener-map-" + name.toLowerCase(Locale.ROOT).replace(' ', '-'));
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    /** What the engine plays {@code sound} at, sent as loud as the fight's are, with every slider up. */
    private static float volume(Minecraft client, DeepSound sound, SoundSource source) {
        SoundInstance played = new SimpleSoundInstance(sound.event(), source, 3f, 1f, RandomSource.create(), 0, 0, 0);
        played.getOrResolve(client.getSoundManager());
        try {
            Field engine = SoundManager.class.getDeclaredField("soundEngine");
            engine.setAccessible(true);
            Method volume = SoundEngine.class.getDeclaredMethod("calculateVolume", SoundInstance.class);
            volume.setAccessible(true);
            return (float) volume.invoke(engine.get(client.getSoundManager()), played)
                    / client.options.getFinalSoundSourceVolume(source);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("the engine's volume could not be read", e);
        }
    }

    /** With little air left the fight's sounds start lower, and as loud as ever once there is more. */
    private static void airRunsOut(ClientGameTestContext context, TestServerContext server) {
        for (boolean low : List.of(true, false)) {
            server.runOnServer(running -> SuitScenes.setReserve(
                    player(running), low ? 1 : SuitTuning.DEFAULT.capacities().getFirst(), true));
            ClientWait.until(
                    context,
                    low ? "the fight is quieter for a suit that runs out" : "and as loud as ever for a full one",
                    client -> volume(client, DeepSound.CREATURE_GREAT_LISTENER_STRIKE, SoundSource.HOSTILE)
                            == (low ? 0.5f : 1f));
            context.runOnClient(client -> ClientChecks.require(
                    volume(client, DeepSound.DRILL_PLASTIC, SoundSource.PLAYERS) == 1,
                    "a charge that is none of the fight's sounds as loud as ever"));
        }
    }

    private static List<Vec3> nodes(MinecraftServer server, LairData.Lair lair) {
        return GreatListener.openNodes(server.overworld(), lair);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
