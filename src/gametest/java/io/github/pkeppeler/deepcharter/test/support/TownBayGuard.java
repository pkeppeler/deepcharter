package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fails the server GameTest that holds a place of the town's hangar bay it may not (#2611). The world has one bay with
 * about nine places. A test that fills them fails others, with a message that blames the game (#2578, #2610).
 *
 * <p>It looks at the end of every server tick, after {@code MoleIssue} has handed out its Moles, and has two rules:
 * <ul>
 *   <li>a pod in the bay fails its test, unless {@link TownBayEnvironments} lets that test keep one. A pod placed and
 *       freed within the tick is never seen;</li>
 *   <li>a pod whose test has finished fails that test, whatever its environment, and is taken away, so the tests after
 *       it find the place free.</li>
 * </ul>
 *
 * <p>A pod is its test's when it was added to the world while the test ticked. A Mole the hangar issued at the end of a
 * tick is the test's that joined its owner. One that is neither stops the run, as {@link WorldDataGuard} does, because
 * no test can be named. The founding Mole belongs to the bay and is left alone. The world's hangar counts as founded
 * from the start ({@link #found}): the first hire of a run would else be issued that Mole, which hides one leak per
 * run, a different one in each order. In a bay that is not loaded there is no pod to find, and looking loads nothing.
 */
public final class TownBayGuard implements ModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger(TownBayGuard.class);

    private static final Identifier AFTER_THE_ISSUE =
            Identifier.fromNamespaceAndPath("deepcharter-test", "town_bay_guard");

    private static final Identifier AFTER_THE_BUILD =
            Identifier.fromNamespaceAndPath("deepcharter-test", "town_bay_guard_founds");

    /** The test each pod was added by or issued for, by the pod's id. Server thread only, like the rest. */
    private static final Map<UUID, GameTestInfo> TESTS = new HashMap<>();

    /** The player the hangar issued each of these pods to at the end of a tick, by the pod's id. */
    private static final Map<UUID, String> ISSUED_TO = new HashMap<>();

    /** The test that ticks now. */
    private static @Nullable GameTestInfo ticking;

    @Override
    public void onInitialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> added(entity));
        HangarEvents.ISSUED.register((server, owner, pod) -> issued(owner, pod));
        ServerTickEvents.END_SERVER_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER_THE_ISSUE);
        ServerTickEvents.END_SERVER_TICK.register(AFTER_THE_ISSUE, TownBayGuard::check);
        ServerLifecycleEvents.SERVER_STARTED.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER_THE_BUILD);
        ServerLifecycleEvents.SERVER_STARTED.register(AFTER_THE_BUILD, TownBayGuard::found);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            TESTS.clear();
            ISSUED_TO.clear();
        });
    }

    /** Starts tracing pods to {@code info}; {@code GameTestInfoMixin} calls it as the test's tick begins. */
    public static void enter(GameTestInfo info) {
        ticking = info;
    }

    /** Stops tracing pods; called as the test's tick returns. */
    public static void exit() {
        ticking = null;
    }

    /**
     * Marks the world's hangar founded, once at the start, after the colony's build has put the derelict there: every
     * hire is issued a new Mole. So the derelict stays a wreck of nobody's for the whole run, as in no real world that
     * has been founded.
     */
    private static void found(MinecraftServer server) {
        // Once: a test may fire SERVER_STARTED itself, and replacing the record then would be a swap across a tick.
        if (!(server instanceof GameTestServer)
                || HangarData.get(server).state().founded()) {
            return;
        }
        CompoundTag saved = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, HangarData.get(server))
                        .getOrThrow())
                .copy();
        saved.putBoolean("founded", true);
        // world-data: the GameTest server's own start, before any test runs
        server.getDataStorage()
                .set(
                        HangarData.TYPE,
                        HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow());
    }

    private static void added(Entity entity) {
        GameTestInfo test = ticking;
        if (test != null && entity instanceof PodEntity) {
            // The first one: a pod that unloads and loads again stays its test's.
            TESTS.putIfAbsent(entity.getUUID(), test);
        }
    }

    private static void issued(ServerPlayer owner, PodEntity pod) {
        if (ticking != null) {
            // The test issued it itself, and added() has it.
            return;
        }
        ISSUED_TO.put(pod.getUUID(), owner.getName().getString());
        GameTestInfo test = MockPlayers.testOf(owner.getUUID());
        if (test != null) {
            TESTS.put(pod.getUUID(), test);
        }
    }

    private static void check(MinecraftServer server) {
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (!(server instanceof GameTestServer) || anchor.isEmpty()) {
            return;
        }
        // Wider than the bay by more than its edge; inBay has the bay's own bounds.
        AABB around = new AABB(anchor.get()).inflate(HangarTuning.DEFAULT.bayRadius() + 4);
        List<PodEntity> pods =
                server.overworld().getEntitiesOfClass(PodEntity.class, around, pod -> Hangar.inBay(server, pod));
        if (pods.isEmpty()) {
            return;
        }
        Optional<UUID> founding =
                HangarData.readable(server).flatMap(data -> data.state().derelict());
        for (PodEntity pod : pods) {
            if (!founding.equals(Optional.of(pod.getUUID()))) {
                judge(server, pod);
            }
        }
    }

    private static void judge(MinecraftServer server, PodEntity pod) {
        GameTestInfo test = TESTS.get(pod.getUUID());
        if (test == null) {
            throw new IllegalStateException("No test can be named for a pod in the town's hangar bay: "
                    + describe(server, pod)
                    + ". It was not added while a test ticked, nor issued to a player of a test. Add it"
                    + " from the test's own tick, or join its owner with MockPlayers.join(helper, ...).");
        }
        String environment = environment(test);
        if (test.isDone()) {
            String message = test.id() + " has finished and left a pod in the town's hangar bay: "
                    + describe(server, pod)
                    + ". Every server test shares the bay's few places. Discard it with TestCleanups.onFinish(helper,"
                    + " pod::discard), which runs however the test ends." + issue(pod);
            // The runner has logged the test as passed, and a test that failed keeps its own failure: say it here too.
            LOGGER.error("{}", message);
            if (!test.hasFailed()) {
                test.fail(Component.literal(message));
            }
            pod.discard();
        } else if (!test.hasFailed() && !TownBayEnvironments.mayKeep(test.id().toString(), environment)) {
            test.fail(Component.literal(test.id() + " keeps a pod in the town's hangar bay past its tick, in the"
                    + " environment " + environment + ": " + describe(server, pod)
                    + ". Every server test shares the bay's few places. Free it in the tick that takes it, or run the"
                    + " test in SharedEnvironments.TOWN_BAY, one test to a batch." + issue(pod)));
        }
    }

    /** What a test that never asked for a Mole needs to know, or nothing for a pod it added itself. */
    private static String issue(PodEntity pod) {
        String player = ISSUED_TO.get(pod.getUUID());
        return player == null
                ? ""
                : " The test did not ask for this one: the hangar issued it to " + player + ", because founding or"
                        + " joining a charter makes a player due a free Mole, and they stood in town at the end of a"
                        + " tick. If they need not stay there, call MockPlayers.backToStructure(helper) in the tick that"
                        + " brings them, and none is issued.";
    }

    /** The pod's kind, id, place and owner. */
    private static String describe(MinecraftServer server, PodEntity pod) {
        Optional<PodComponents.Registration> registration = PodComponents.registration(pod);
        String owner = registration
                .map(owned -> Charters.readableFind(server, owned.owner())
                        .map(Charter::name)
                        .orElse("an unknown charter"))
                .orElse("nobody");
        return "%s %s (%s) at %s, owner: %s"
                .formatted(
                        pod.chassis().id(),
                        registration.map(PodComponents.Registration::serial).orElse("with no serial"),
                        pod.getUUID(),
                        pod.position(),
                        owner);
    }

    private static String environment(GameTestInfo test) {
        return test.getTestHolder()
                .value()
                .batch()
                .unwrapKey()
                .orElseThrow()
                .identifier()
                .toString();
    }
}
