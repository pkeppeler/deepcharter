package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerCall;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerSigns;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerTuning;
import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.creature.listener.Rings;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.GreatListenerHall;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * How a crew finds the Great Listener (#929): it answers a ping from its lair's side, hums for whoever is near, and is
 * on the map of a charter that has stood in its lair. It says nothing to one that has driven it off.
 */
public class GreatListenerCallTest {
    private static final int LAYER = 5;
    private static final GreatListenerTuning.Call CALL = GreatListenerTuning.DEFAULT.call();
    /** Far from every other test's lair. */
    private static final int X = 28000;

    private static final int Z = 31800;

    /** The lair of test {@code index}, in the Halls: only a record, no block of it is laid. */
    private static LairData.Lair lair(ServerLevel level, int index) {
        BlockPos middle = new BlockPos(X + index * 400, zone(level, 1).low() + 10, Z);
        return new LairData.Lair(GlobalPos.of(level.dimension(), middle), List.of(), middle.north(2));
    }

    private static Zones.Span zone(ServerLevel level, int index) {
        return Zones.span(TestLayers.band(level, LAYER), index);
    }

    private static void drivenOff(MinecraftServer server, CharterId charter) {
        GreatListenerData.update(server, charter, was -> new BossData.Record(1, true));
    }

    private static List<Component> lines(List<Component> messages, String name) {
        return messages.stream()
                .filter(line -> line.getContents() instanceof TranslatableContents said
                        && said.getKey().equals("creature.deepcharter.great_listener_" + name))
                .toList();
    }

    private static long hums(MockPlayer person) {
        // Nothing loads the chunk that they are in, and a mock in one that is not loaded does not read by itself.
        person.readSent();
        return GreatListenerHall.heard(person, DeepSound.CREATURE_GREAT_LISTENER_CALL);
    }

    private static void ping(ServerLevel level, PodEntity pod, BlockPos from) {
        SonarEvents.PINGED.invoker().onPinged(new SonarPing(pod, level, Vec3.atCenterOf(from), 32, 48));
    }

    /**
     * A ping in the Halls or the Geode Fields within reach is answered: the first time in the chat, which says what it
     * is, and then on the action bar, with the metres and the way. One from the wells under them, or from too far off,
     * is not, nor is any while it is awake or once the charter has driven it off. Pings on the move bring one hum.
     */
    @GameTest
    public void aPingIsAnsweredWithTheWayToItsLair(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        MinecraftServer server = level.getServer();
        LairData.Lair lair = lair(level, 0);
        BlockPos middle = lair.middle().pos();
        MockPlayer pilot = MockPlayers.join(helper, "HumPilot");
        CharterId charter = TestCharters.found(helper, server, pilot.player());
        PodEntity pod = helper.spawn(PodRegistry.PROSPECTOR, new Vec3(3, 2, 3));
        expect(helper, pilot.player().startRiding(pod), "the pilot boards");
        WorldData.with(server, LairData.TYPE, LairData.of(lair), () -> {
            ping(level, pod, middle.west(CALL.answers() + 1));
            ping(level, pod, middle.west(100).atY(zone(level, 2).high() - 2));
            pilot.readSent();
            expect(helper, hums(pilot) == 0, "too far off, or from under it, it is not heard");
            expect(helper, lines(pilot.chatMessages(), "call_first").isEmpty(), "and nothing is said");
            ping(level, pod, middle.west(100));
            ping(level, pod, middle.south(60).atY(zone(level, 0).low() + 5));
            pilot.readSent();
            List<Component> first = lines(pilot.chatMessages(), "call_first");
            expect(helper, first.size() == 1, "the first answer is told in the chat, once: %s", first);
            says(helper, first.getFirst(), 100, "e");
            List<Component> next = lines(pilot.actionBarMessages(), "call");
            expect(helper, next.size() == 1, "the next on the action bar: %s", next);
            says(helper, next.getFirst(), 60, "n");
            expect(helper, hums(pilot) == 1, "two pings on the move bring one hum, not %s", hums(pilot));
            GreatListener.rouse(level, lair);
            ping(level, pod, middle.west(100));
            GreatListener.forget(level, lair);
            drivenOff(server, charter);
            ping(level, pod, middle.west(100));
            pilot.readSent();
            expect(
                    helper,
                    lines(pilot.actionBarMessages(), "call").size() == 1,
                    "it answers neither while it is awake nor whoever has driven it off");
        });
        pod.ejectPassengers();
        pod.discard();
        helper.succeed();
    }

    /**
     * How far off a lair is laid at the most, where one can be, and how far a ping is answered hold together: a crew
     * that lands as far to the wrong side as is reckoned with is still answered from it.
     */
    @GameTest
    public void aCrewThatLandsOnTheWrongSideIsStillAnswered(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        LairData.Lair lair = lair(level, 0);
        MockPlayer pilot = MockPlayers.join(helper, "HumLander");
        PodEntity pod = helper.spawn(PodRegistry.PROSPECTOR, new Vec3(3, 2, 3));
        expect(helper, pilot.player().startRiding(pod), "the pilot boards");
        int landed = GreatListenerTuning.DEFAULT.lair().landBlocks();
        int near = GreatListenerTuning.DEFAULT.nearBlocks();
        expect(helper, near == 144, "192 less 48 for where they land; measure the way there again for %s", near);
        WorldData.with(level.getServer(), LairData.TYPE, LairData.of(lair), () -> {
            ping(level, pod, lair.middle().pos().west(near + landed));
            pilot.readSent();
            expect(helper, lines(pilot.chatMessages(), "call_first").size() == 1, "it is answered");
        });
        pod.ejectPassengers();
        pod.discard();
        helper.succeed();
    }

    private static void says(GameTestHelper helper, Component line, long metres, String way) {
        Object[] said = ((TranslatableContents) line.getContents()).getArgs();
        expect(
                helper,
                said[0].equals(metres)
                        && said[1].equals(Component.translatable("hud.deepcharter.wreck_locator.point." + way)),
                "it lies %s m %s, not %s m %s",
                metres,
                way,
                said[0],
                said[1]);
    }

    /**
     * Near its lair it is heard with no sonar, once in a while; and whoever stands in the lair has found it for their
     * charter alone.
     */
    @GameTest
    public void itIsHeardNearItsLairAndFoundByStandingInIt(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        MinecraftServer server = level.getServer();
        LairData.Lair lair = lair(level, 1);
        Vec3 middle = Vec3.atBottomCenterOf(lair.middle().pos());
        MockPlayer finder = MockPlayers.join(helper, "HumFinder");
        MockPlayer deaf = MockPlayers.join(helper, "HumDeaf");
        List<CharterId> charters = new ArrayList<>();
        for (MockPlayer person : List.of(finder, deaf)) {
            person.player().setGameMode(GameType.SURVIVAL);
            person.player().setPermanentlyInvulnerable(true);
            charters.add(TestCharters.found(helper, server, person.player()));
            // arrived-ok: a server GameTest's mock, and nothing here needs its chunk
            person.teleportTo(level, middle.add(CALL.near() + 1, 0, 0), 0f, 0f);
        }
        WorldData.with(server, LairData.TYPE, LairData.of(lair), () -> {
            GreatListenerCall.hum(level, lair);
            expect(helper, hums(finder) == 0, "from %s blocks it is not heard", CALL.near() + 1);
            for (MockPlayer person : List.of(finder, deaf)) {
                // arrived-ok: as above
                person.teleportTo(level, middle.add(40, 0, 0), 0f, 0f);
            }
            drivenOff(server, charters.getLast());
            GreatListenerCall.hum(level, lair);
            GreatListenerCall.hum(level, lair);
            expect(helper, hums(finder) == 1, "from 40 blocks it is heard, once: %s", hums(finder));
            expect(helper, hums(deaf) == 0, "whoever has driven it off hears nothing");
            GreatListenerSigns.refresh(finder.player());
            expect(helper, signs(finder).equals(GreatListenerSigns.Signs.NONE), "nothing is on their map yet");
            // arrived-ok: as above
            finder.teleportTo(level, middle.add(5, 0, 5), 0f, 0f);
            GreatListenerCall.hum(level, lair);
            for (MockPlayer person : List.of(finder, deaf)) {
                GreatListenerSigns.refresh(person.player());
            }
            expect(
                    helper,
                    signs(finder).lair().equals(Optional.of(lair.middle()))
                            && !signs(finder).silent(),
                    "whoever stands in it has found it: %s",
                    signs(finder));
            expect(
                    helper,
                    signs(deaf).lair().isEmpty() && signs(deaf).silent(),
                    "for their own charter, and the Halls are silent for the other: %s",
                    signs(deaf));
            Tag saved = LairData.CODEC
                    .encodeStart(NbtOps.INSTANCE, server.getDataStorage().computeIfAbsent(LairData.TYPE))
                    .getOrThrow();
            WorldData.replace(server, LairData.TYPE, LairData.of(lair));
            GreatListenerSigns.refresh(finder.player());
            expect(helper, signs(finder).lair().isEmpty(), "a lair that nobody has found");
            WorldData.replace(
                    server,
                    LairData.TYPE,
                    LairData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow());
            GreatListenerSigns.refresh(finder.player());
            expect(helper, signs(finder).lair().isPresent(), "what is found stays found over a restart: %s", saved);
        });
        helper.succeed();
    }

    private static GreatListenerSigns.Signs signs(MockPlayer person) {
        return GreatListenerSigns.of(person.player());
    }

    /** What an outpost's machines ring is its own charter's doing, whoever is nearest to them. */
    @GameTest
    public void aMachinesRingIsItsOutpostsDoing(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        MinecraftServer server = level.getServer();
        Vec3 at = Vec3.atBottomCenterOf(lair(level, 2).middle().pos());
        MockPlayer near = MockPlayers.join(helper, "HumVisitor");
        MockPlayer owner = MockPlayers.join(helper, "HumOwner");
        CharterId charter = TestCharters.found(helper, server, owner.player());
        // arrived-ok: a server GameTest's mock, and nothing here needs its chunk
        near.teleportTo(level, at, 0f, 0f);
        OutpostData.Outpost outpost =
                new OutpostData.Outpost(charter, LAYER, level.dimension(), BlockPos.containing(at.add(6, 0, 0)));
        Rings.Ring ring = new Rings.Ring(
                at, 48, Long.MAX_VALUE, Rings.Cause.MACHINE, near.player().getUUID());
        WorldData.with(server, OutpostData.TYPE, SuitScenes.dataWith(outpost), () -> {
            expect(helper, !GreatListenerSigns.isOfTheSilent(level, ring), "its charter has not driven it off");
            drivenOff(server, charter);
            expect(helper, GreatListenerSigns.isOfTheSilent(level, ring), "now it has, whoever is near");
        });
        helper.succeed();
    }
}
