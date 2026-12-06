package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.OggHeader;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for #1941, on a dedicated server with a second player, as the playtest was: no pod loop plays on
 * after its pod leaves the client's world, whether it docks, is discarded or is unloaded, and nothing of a pod far away
 * is heard in its place.
 *
 * <p>The playtester docked the rescue tug and heard an engine play on after the tug had gone. The tug's own loops
 * stopped; what played on was another pod's. The pod loops then shipped as stereo files, and OpenAL fades mono sources
 * only, so every piloted pod in tracking range was heard at full volume (#1946, fixed by #1953). While the pilot flew
 * the tug its own cab loop covered the far one; once it docked, the far one was what was left. So the docking leg has
 * a pod piloted by the mock {@link #FAR} blocks away, and judges every pod loop still playing: one at the ears, one
 * from a stereo file or one within its range is heard where the player stands. With the stereo loops from before #1953
 * that check fails on the far pod's loop.
 */
public class PodLoopsGoneClientTest implements FabricClientGameTest {
    /** Blocks over the bay's floor the tug starts at: out of the bay, so the hangar marks it launched. */
    private static final int OVER_THE_BAY = 6;
    /**
     * Blocks east of the bay the mock's pod stands: three times a mono loop's range, and inside the test client's
     * render distance of 5 chunks, which bounds what the server sends it.
     */
    private static final int FAR = 48;
    /** Blocks east the player goes to leave the mock's pod out of its world: past the server's view distance. */
    private static final int AWAY = 3000;
    /** Blocks over the ground the mock waits while its chunk loads: nothing there to land on. */
    private static final int MOCK_WAITS_OVER = 64;
    /**
     * Client ticks after a pod left the client's world by which the sound engine must have let go of every loop of
     * it: vanilla's {@code SoundEngine.MIN_SOURCE_LIFETIME} (20) holds a loop that started just before on its channel,
     * stopped, until that many ticks after its start, and a stopped loop's channel is freed over the next sound ticks.
     */
    private static final int STOP_TICKS = 30;
    /** Blocks a positional loop may be from its pod: it takes the pod's position each tick. */
    private static final double AT_POD = 2;
    /** Bytes enough to hold an OGG file's identification header. */
    private static final int OGG_HEAD = 256;

    private static final int DOCK_SECONDS = 30;
    private static final int DISCARD_SECONDS = 5;
    private static final int UNLOAD_SECONDS = 10;
    /** Vanilla's attenuation distance when {@code sounds.json} names none, as for every pod loop. */
    private static final double DEFAULT_RANGE = 16;

    /** Every pod loop the client starts while the test listens. */
    private static final class Heard implements SoundEventListener {
        private final List<SoundInstance> loops = new ArrayList<>();

        @Override
        public void onPlaySound(SoundInstance sound, WeighedSoundEvents events, float range) {
            String path = sound.getIdentifier().getPath();
            if (sound.getIdentifier().getNamespace().equals(DeepCharter.MOD_ID)
                    && (path.startsWith("pod.engine") || path.equals("pod.rotor"))
                    && loops.stream().noneMatch(loop -> loop == sound)) {
                loops.add(sound);
            }
        }

        /** The loops picked by {@code which} that the sound engine still plays. */
        List<SoundInstance> playing(Minecraft client, Predicate<SoundInstance> which) {
            return loops.stream()
                    .filter(which)
                    .filter(client.getSoundManager()::isActive)
                    .toList();
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        Heard heard = new Heard();
        context.runOnClient(client -> client.getSoundManager().addListener(heard));
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            Vec3 bay = two.server().computeOnServer(PodLoopsGoneClientTest::bayFloor);
            int farId = mockPilots(context, two, bay.add(FAR, 0, 0));
            List<SoundInstance> far = awaitLoopsOf(context, heard, farId);
            docked(context, two, heard, bay);
            discarded(context, two, heard, farId, far);
            unloaded(context, two, heard, bay);
        } finally {
            context.runOnClient(client -> client.getSoundManager().removeListener(heard));
        }
    }

    /**
     * The player docks a tug in the bay: no loop of it plays on, no pod loop is heard where the player stands, and the
     * far pod's loop still plays, so that check had a loop to judge.
     */
    private static void docked(ClientGameTestContext context, TwoPlayerServer two, Heard heard, Vec3 bay) {
        Vec3 over = bay.add(0, OVER_THE_BAY, 0);
        two.server()
                .runOnServer(server -> realPlayer(server, two)
                        .teleportTo(server.overworld(), over.x, over.y, over.z, Set.of(), 0f, 0f, true));
        ClientWait.arrived(context, two.server());
        int tugId = two.server().computeOnServer(server -> {
            ServerLevel level = server.overworld();
            PodEntity tug = TestEntities.create(PodRegistry.TUG, level);
            tug.setPos(over);
            tug.setNoGravity(true);
            tug.setFuel(100f);
            level.addFreshEntity(tug);
            require(realPlayer(server, two).startRiding(tug, true, false), "the player could not board the tug");
            return tug.getId();
        });
        ClientWait.until(
                context,
                "the tug's cab loop playing for its pilot",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity
                        && !heard.playing(client, SoundInstance::isRelative).isEmpty());
        List<SoundInstance> tug = context.computeOnClient(client -> heard.playing(client, SoundInstance::isRelative));
        // Let go: it sinks into the bay, lands and docks.
        two.server()
                .runOnServer(server -> TestEntities.require(server.overworld(), tugId, PodEntity.class)
                        .setNoGravity(false));
        awaitGone(context, tugId, DOCK_SECONDS, "the tug to dock and leave the client's world");
        context.waitTicks(STOP_TICKS); // tick-wait: the engine lets go of a stopped loop: see STOP_TICKS
        List<String> left = context.computeOnClient(client -> describe(client, heard.playing(client, tug::contains)));
        require(left.isEmpty(), "loops of the docked tug still play after it left the world: " + left);
        List<String> heardHere = context.computeOnClient(client -> heard.playing(client, loop -> true).stream()
                .flatMap(loop -> heardAtPlayer(client, loop).map(why -> describe(client, loop) + ": " + why).stream())
                .toList());
        require(heardHere.isEmpty(), "pod loops are heard where the player stands after docking: " + heardHere);
        require(
                context.computeOnClient(client ->
                        !heard.playing(client, loop -> !loop.isRelative()).isEmpty()),
                "the far pod's loop no longer plays, so the docking check judged nothing; client pods "
                        + context.computeOnClient(PodLoopsGoneClientTest::pods));
    }

    /** The server discards the far pod with the mock aboard: no loop of it plays on. */
    private static void discarded(
            ClientGameTestContext context, TwoPlayerServer two, Heard heard, int farId, List<SoundInstance> far) {
        two.server()
                .runOnServer(server -> TestEntities.require(server.overworld(), farId, PodEntity.class)
                        .discard());
        awaitGone(context, farId, DISCARD_SECONDS, "the discarded pod to leave the client's world");
        context.waitTicks(STOP_TICKS); // tick-wait: the engine lets go of a stopped loop: see STOP_TICKS
        List<String> left = context.computeOnClient(client -> describe(client, heard.playing(client, far::contains)));
        require(left.isEmpty(), "loops of the discarded pod still play after it left the world: " + left);
    }

    /**
     * The mock pilots a new pod, and the player goes out of range of it, so the client unloads it: no loop of it plays
     * on.
     */
    private static void unloaded(ClientGameTestContext context, TwoPlayerServer two, Heard heard, Vec3 bay) {
        int podId = mockPilots(context, two, bay.add(FAR, 0, 0));
        List<SoundInstance> loops = awaitLoopsOf(context, heard, podId);
        Vec3 away = bay.add(AWAY, OVER_THE_BAY, 0);
        two.server()
                .runOnServer(server -> realPlayer(server, two)
                        .teleportTo(server.overworld(), away.x, away.y, away.z, Set.of(), 0f, 0f, true));
        awaitGone(context, podId, UNLOAD_SECONDS, "the client to unload the pod the player left behind");
        context.waitTicks(STOP_TICKS); // tick-wait: the engine lets go of a stopped loop: see STOP_TICKS
        List<String> left = context.computeOnClient(client -> describe(client, heard.playing(client, loops::contains)));
        require(left.isEmpty(), "loops of the unloaded pod still play after it left the world: " + left);
    }

    /**
     * Seats the mock as the pilot of a new pod on the ground of {@code where}'s column, and returns the pod's id. The
     * mock waits in the air until its chunk ticks entities: an entity added to a chunk that does not is in no lookup.
     */
    private static int mockPilots(ClientGameTestContext context, TwoPlayerServer two, Vec3 where) {
        MockPlayer mock = two.mock();
        two.server().runOnServer(server -> {
            mock.player().stopRiding();
            mock.player().setNoGravity(true);
            mock.teleportTo(server.overworld(), where.add(0, MOCK_WAITS_OVER, 0), 0f, 0f);
        });
        BlockPos column = BlockPos.containing(where);
        ClientWait.until(
                context,
                "the chunk at " + column + " to tick entities on the server",
                () -> two.server().computeOnServer(server -> server.overworld().isPositionEntityTicking(column)),
                () -> "mock at "
                        + two.server().computeOnServer(server -> mock.player().position()));
        return two.server().computeOnServer(server -> {
            ServerLevel level = server.overworld();
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, column.getX(), column.getZ());
            Vec3 at = new Vec3(where.x, ground + 1, where.z);
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(at);
            pod.setFuel(100f);
            level.addFreshEntity(pod);
            mock.player().setNoGravity(false);
            require(mock.player().startRiding(pod, true, false), "the mock could not board the pod at " + at);
            return pod.getId();
        });
    }

    /** Waits until the client plays a positional loop at pod {@code podId}, and returns the loops it plays there. */
    private static List<SoundInstance> awaitLoopsOf(ClientGameTestContext context, Heard heard, int podId) {
        ClientWait.until(
                context,
                "a loop of the mock's pod " + podId + " playing on the client",
                client -> !heard.playing(client, loop -> isAt(client, loop, podId))
                        .isEmpty());
        return context.computeOnClient(client -> heard.playing(client, loop -> isAt(client, loop, podId)));
    }

    /** Waits until the client's level no longer holds pod {@code podId}. */
    private static void awaitGone(ClientGameTestContext context, int podId, int seconds, String what) {
        ClientWait.until(
                context,
                what,
                seconds,
                () -> context.computeOnClient(client -> {
                    Entity entity = ClientLight.clientLevel(client).getEntity(podId);
                    return entity == null || entity.isRemoved();
                }),
                () -> context.computeOnClient(ClientWait::describe));
    }

    /** Whether {@code loop} is positional and follows pod {@code podId}. */
    private static boolean isAt(Minecraft client, SoundInstance loop, int podId) {
        Entity pod = ClientLight.clientLevel(client).getEntity(podId);
        return pod != null && !loop.isRelative() && pod.position().distanceTo(placeOf(loop)) <= AT_POD;
    }

    /**
     * Why {@code loop} is heard where the player stands, if it is: it plays at the ears, its file is stereo (OpenAL
     * fades only mono sources with distance), or the player is within its range.
     */
    private static Optional<String> heardAtPlayer(Minecraft client, SoundInstance loop) {
        if (loop.isRelative() || loop.getAttenuation() == SoundInstance.Attenuation.NONE) {
            return Optional.of("it plays at the ears");
        }
        int channels = channels(client, loop);
        if (channels != 1) {
            return Optional.of("its file has " + channels + " channels, so it plays at full volume at any distance");
        }
        double range = DEFAULT_RANGE * Math.max(1f, loop.getVolume());
        double distance = ClientSession.player(client).getEyePosition().distanceTo(placeOf(loop));
        return distance <= range
                ? Optional.of("it is " + Math.round(distance) + " blocks off, within its range of " + range)
                : Optional.empty();
    }

    /** The channel count of the file {@code loop} plays: one it plays has been resolved to a sound. */
    private static int channels(Minecraft client, SoundInstance loop) {
        Identifier file = Objects.requireNonNull(loop.getSound(), "a playing loop has a sound")
                .getPath();
        Resource resource =
                client.getResourceManager().getResource(file).orElseThrow(() -> new AssertionError("no file " + file));
        try (InputStream stream = resource.open()) {
            return OggHeader.channels(stream.readNBytes(OGG_HEAD));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Vec3 placeOf(SoundInstance loop) {
        return new Vec3(loop.getX(), loop.getY(), loop.getZ());
    }

    private static List<String> describe(Minecraft client, List<SoundInstance> loops) {
        return loops.stream().map(loop -> describe(client, loop)).toList();
    }

    private static String describe(Minecraft client, SoundInstance loop) {
        return loop.getIdentifier().getPath() + (loop.isRelative() ? " at the ears" : " at " + placeOf(loop))
                + ", volume " + loop.getVolume() + ", player at "
                + ClientSession.player(client).position();
    }

    /** The pods the client's level holds, and where the player is, for a failure message. */
    private static String pods(Minecraft client) {
        List<String> out = new ArrayList<>();
        ClientLight.clientLevel(client).entitiesForRendering().forEach(entity -> {
            if (entity instanceof PodEntity pod) {
                out.add(pod.getId() + " at " + pod.position() + " passengers " + pod.getPassengers());
            }
        });
        return out + ", player at " + ClientSession.player(client).position();
    }

    /** The centre of the hangar bay's floor. */
    private static Vec3 bayFloor(MinecraftServer server) {
        BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR)
                .orElseThrow(() -> new AssertionError("the colony has no hangar"));
        return Vec3.atBottomCenterOf(anchor);
    }

    private static ServerPlayer realPlayer(MinecraftServer server, TwoPlayerServer two) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("the real client's player is not on the server"));
    }
}
