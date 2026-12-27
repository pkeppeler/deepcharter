package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.handbook.ObjectivePayload;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveState;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.StructureKind;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.layer.TestSiteChunks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrail;
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrailData;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the way to another Prospector (#2648, ADR 0299): who is told, in and out of PROSPECTOR-0002's
 * bay, and that the site it leads to still has its wreck and is not loaded to find that out.
 */
public class ProspectorTrailTest {
    /** A batch of its own: it empties the one bay that other tests go to. */
    private static final String BAY = "deepcharter-test:prospector_bay";

    /** A spacing cell with cells round it that no other test goes to. */
    private static final int FAR_CELL_X = 130;

    private static final int FAR_CELL_Z = -130;

    private static final String FIND = "company_property/find_prospector";
    private static final String TOW = "company_property/tow_prospector";
    private static final String RESTORE = "company_property/restore_prospector";
    private static final String FLOOR = "company_property/reach_workings_floor";

    /** Blocks along x to sites that no test asks about, a whole number of spacing cells. */
    private static final int FAR_OFF = 40 * LayerTuning.DEFAULT.structureSpacing();

    /** Rows of hollow over a site's floor. */
    private static final int HOLLOW = 9;

    /** Rows over the bay's floor that are out of the bay and in the layer still. */
    private static final int OVER_THE_BAY = 40;

    /** A player with a charter of their own or a crewmate's, in the seat of a Mole that wants nothing. */
    private record Pilot(GameTestHelper helper, MockPlayer mock, CharterId charter, PodEntity mole) {
        static Pilot found(GameTestHelper helper, ServerLevel level, Vec3 at, String name) {
            MockPlayer mock = MockPlayers.join(helper, name);
            CharterId charter = TestCharters.found(helper, level.getServer(), mock.player());
            return seated(helper, level, at, mock, charter);
        }

        Pilot crewmate(ServerLevel level, Vec3 at, String name) {
            MockPlayer mate = MockPlayers.join(helper, name);
            TestCharters.join(helper, level.getServer(), charter, mock.player(), mate.player());
            return seated(helper, level, at, mate, charter);
        }

        private static Pilot seated(
                GameTestHelper helper, ServerLevel level, Vec3 at, MockPlayer mock, CharterId charter) {
            mock.player().setGameMode(GameType.SURVIVAL);
            mock.player().setPermanentlyInvulnerable(true);
            mock.teleportTo(level, at, 0f, 0f);
            PodEntity mole = TestEntities.create(PodRegistry.POD, level);
            mole.setNoGravity(true);
            mole.setPos(at);
            level.addFreshEntity(mole);
            TestCleanups.onFinish(helper, mole::discard);
            PodComponents.register(mole, charter);
            PodFuel.fillTank(mole);
            expect(helper, mock.player().startRiding(mole, true, false), "%s should board", mock.player());
            ObjectiveMemory.change(mock.player(), memory -> memory.withFlown().withDrilled());
            return new Pilot(helper, mock, charter, mole);
        }

        void goTo(Vec3 at) {
            mole.setPos(at);
            mock.player().setPos(at);
        }

        /** Every step done but {@code open}. */
        void allBut(String... open) {
            MinecraftServer server = mock.player().level().getServer();
            Set<Identifier> left =
                    Stream.of(open).map(HandbookFirstStepsTest::step).collect(Collectors.toSet());
            HandbookChapters.all(server).stream()
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .map(entry -> entry.id())
                    .filter(id -> !left.contains(id))
                    .forEach(id -> HandbookProgressData.get(server).complete(charter, id));
        }

        /** What the server's poll does for them. */
        void look() {
            HandbookTriggers.pollPlayer(mock.player().level().getServer(), mock.player());
        }

        ObjectiveLine expectLine(ObjectiveState state, String key, String when) {
            ObjectiveLine.Verdict verdict = ObjectiveLine.decide(
                            mock.player().level().getServer(), mock.player())
                    .orElseThrow(() -> failure(helper, "%s: there should be a verdict", when));
            ObjectiveLine line = verdict.line()
                    .orElseThrow(() -> failure(helper, "%s: there should be a line in %s", when, verdict.state()));
            String got = ((TranslatableContents) line.text().getContents()).getKey();
            expect(
                    helper,
                    verdict.state() == state && got.equals("deepcharter.objective." + key),
                    "%s: expected %s with %s, got %s with %s",
                    when,
                    state,
                    key,
                    verdict.state(),
                    got);
            expect(helper, line.target().isEmpty(), "%s: no arrow gives the place away", when);
            return line;
        }

        /** The line names the way from where they are to {@code site}: its point, steps of 50 m and its zone. */
        void expectWay(ObjectiveState state, String key, BlockPos site, String when) {
            // Worked out once: a site can be read between two looks.
            ObjectiveLine line = expectLine(state, key, when);
            Object[] args = ((TranslatableContents) line.text().getContents()).getArgs();
            ServerLevel level = mock.player().level();
            ProspectorTrail.Way way = wayTo(level, mock.player().blockPosition(), site);
            List<String> got = Stream.of(args)
                    .map(arg -> arg instanceof Component word && word.getContents() instanceof TranslatableContents name
                            ? name.getKey()
                            : String.valueOf(arg))
                    .toList();
            expect(
                    helper,
                    got.equals(List.of(
                            String.valueOf(way.metres()), "deepcharter.compass." + way.point(), zoneKey(level, site))),
                    "%s: expected %s, got %s",
                    when,
                    way,
                    got);
            expect(
                    helper,
                    line.eighth().equals(Optional.of(way.eighth())),
                    "%s: the arrow is the eighth's own, %s, not %s",
                    when,
                    way.eighth(),
                    line.eighth());
        }
    }

    private static String zoneKey(ServerLevel level, BlockPos at) {
        return Zones.of(level, at.getY()).orElseThrow().id().toLanguageKey("biome");
    }

    private static ProspectorTrail.Way wayTo(ServerLevel level, BlockPos from, BlockPos site) {
        return ProspectorTrail.way(level, from, new ProspectorTrail.Place(level.dimension(), site, HOLLOW));
    }

    private static StructureSite bay(GameTestHelper helper, ServerLevel level) {
        return LayerStructures.prospector(level).orElseThrow(() -> failure(helper, "there is a PROSPECTOR-0002 site"));
    }

    private static List<PodEntity> prospectorsAt(ServerLevel level, BlockPos at) {
        return level.getEntitiesOfClass(
                PodEntity.class,
                new AABB(at).inflate(24),
                pod -> Wrecks.isWreck(pod) && !pod.chassis().isTug());
    }

    /** PROSPECTOR-0002 as the world sets her, at {@code at}. */
    private static PodEntity story(ServerLevel level, BlockPos at) {
        PodEntity wreck = TestEntities.create(PodRegistry.PROSPECTOR, level);
        wreck.setNoGravity(true);
        wreck.setPos(Vec3.atBottomCenterOf(at));
        wreck.setHull(0f);
        wreck.setCustomName(Component.literal(Serials.FAMOUS_PROSPECTOR));
        wreck.setCustomNameVisible(true);
        PodComponents.markLore(wreck, Serials.FAMOUS_PROSPECTOR);
        level.addFreshEntity(wreck);
        return wreck;
    }

    /**
     * Two charters in one world. While 0002 lies in her bay nobody sees anything new. Once the first has her on a
     * cable, and once she is theirs, the first still sees nothing, and the second is told in the empty bay which way
     * another lies, keeps the way when it leaves, and tells it to a member who joins later. A first crew that scraps
     * her is told the same, with its steps open or all done. With 0002 back in her bay nobody is.
     */
    @GameTest(environment = BAY, maxTicks = 2 * FarChunks.AWAIT_BUDGET_TICKS)
    public void theNextCrewIsToldInTheEmptyBayWhichWayAnotherLies(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, StructureKind.WRECK.layer());
        MinecraftServer server = level.getServer();
        BlockPos bay = bay(helper, level).origin();
        Vec3 inBay = Vec3.atBottomCenterOf(bay.above(5));
        Vec3 outside = Vec3.atBottomCenterOf(bay.above(OVER_THE_BAY));
        boolean[] ticks = {false};
        FarChunks.awaitAllEntityTicking(helper, level, List.of(bay), () -> ticks[0] = true);
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            // The saved chunks round the bay are read once, off this thread.
            Optional<BlockPos> next = ticks[0] ? settled(level, bay) : Optional.empty();
            if (next.isEmpty()) {
                deadline.await(helper, level, false, () -> "no site is known round " + bay);
                return;
            }
            BlockPos site = next.get();
            expect(helper, !site.equals(bay), "0002's own bay is not the next one");
            prospectorsAt(level, bay).forEach(PodEntity::discard);
            PodEntity story = story(level, bay);
            List<PodEntity> put = new ArrayList<>(List.of(story));
            TestCleanups.onFinish(helper, () -> {
                put.forEach(PodEntity::discard);
                story(level, bay);
            });
            WorldData.with(server, ProspectorTrailData.TYPE, new ProspectorTrailData(), () -> {
                Pilot first = Pilot.found(helper, level, inBay, "Trail First");
                Pilot second = Pilot.found(helper, level, inBay, "Trail Second");
                first.allBut(FIND, TOW, RESTORE, FLOOR);
                second.allBut(FIND, TOW, RESTORE, FLOOR);
                second.goTo(outside);
                first.look();
                second.look();
                first.expectLine(ObjectiveState.OPEN_STEP, "company_property.tow_prospector", "0002 is found");
                second.expectLine(ObjectiveState.OPEN_STEP, "company_property.find_prospector", "0002 in her bay");

                // On the first crew's cable, out of the bay: its own member in the bay is told nothing.
                Pilot mate = first.crewmate(level, inBay, "Trail Mate");
                story.setPos(outside.add(0, 4, 0));
                first.goTo(outside);
                PodTowing.attach(first.mole(), story);
                mate.look();
                mate.expectLine(ObjectiveState.OPEN_STEP, "company_property.tow_prospector", "she is on their cable");

                second.goTo(outside.add(12, 0, 12));
                second.expectLine(
                        ObjectiveState.OPEN_STEP, "company_property.find_prospector", "nobody has been to the bay");
                second.goTo(inBay);
                second.look();
                second.expectWay(ObjectiveState.EMPTY_BAY, "empty_bay", site, "in the empty bay");
                PodTowing.detach(story);
                // Set down on the way, she is still the first crew's to go back to.
                mate.expectLine(ObjectiveState.OPEN_STEP, "company_property.tow_prospector", "they left her there");

                PodComponents.register(story, first.charter());
                first.allBut(FLOOR);
                first.goTo(inBay);
                first.look();
                first.expectLine(ObjectiveState.OPEN_STEP, "company_property.reach_workings_floor", "she is theirs");
                mate.expectLine(ObjectiveState.OPEN_STEP, "company_property.reach_workings_floor", "and the mate's");

                expect(
                        helper,
                        ProspectorTrail.of(first.mock().player(), true, true, false)
                                        .isEmpty()
                                && ProspectorTrail.of(first.mock().player(), true, true, true)
                                        .isPresent(),
                        "a crew that has one needs none, but for a member who came without");

                second.goTo(outside);
                second.expectWay(ObjectiveState.OPEN_STEP, "next_prospector", site, "out of the bay");
                Pilot late = second.crewmate(level, outside, "Trail Late");
                late.expectWay(ObjectiveState.OPEN_STEP, "next_prospector", site, "a member who joined later");

                // Scrapped, she is nobody's any more.
                story.discard();
                ProspectorTrail.ended(server, story.getUUID());
                first.expectWay(ObjectiveState.EMPTY_BAY, "empty_bay", site, "the first crew after a scrap");
                first.goTo(outside);
                first.expectWay(ObjectiveState.OPEN_STEP, "next_prospector", site, "with the floor still to reach");
                first.allBut();
                first.expectWay(ObjectiveState.NEXT_PROSPECTOR, "next_prospector", site, "with every step done");

                // While the ground round them is read, what the line said stands.
                second.goTo(outside.add(FAR_OFF, 0, 0));
                second.expectWay(ObjectiveState.OPEN_STEP, "next_prospector", site, "in ground not read yet");
                // Close by, it says up or down.
                second.goTo(Vec3.atBottomCenterOf(site.above(HOLLOW)));
                second.expectLine(ObjectiveState.OPEN_STEP, "next_prospector.near_below", "over the site");
                second.goTo(Vec3.atBottomCenterOf(site));
                second.expectLine(ObjectiveState.OPEN_STEP, "next_prospector.near", "in it");

                foundAndDropped(level, bay, put, second, first);
                knowsWithoutAVisit(level, outside, site, helper);

                PodEntity back = story(level, bay);
                put.add(back);
                second.goTo(outside);
                second.expectLine(ObjectiveState.OPEN_STEP, "company_property.tow_prospector", "0002 is back");
            });
            helper.succeed();
        });
    }

    /**
     * A wreck that {@code crew} has found: beside it the steps have the line. Away from it the way leads back to it,
     * wherever {@code others} set it down, but not while it is on their cable, nor once the crew has towed it itself.
     */
    private static void foundAndDropped(
            ServerLevel level, BlockPos bay, List<PodEntity> put, Pilot crew, Pilot others) {
        BlockPos off = bay.above(2 * OVER_THE_BAY);
        crew.goTo(Vec3.atBottomCenterOf(off.above(4)));
        // One they towed before says nothing of the next they find.
        PodEntity before = wreckAt(level, off, put);
        PodTowing.attach(crew.mole(), before);
        PodTowing.detach(before);
        before.discard();
        PodEntity wreck = wreckAt(level, off, put);
        crew.look();
        crew.expectLine(ObjectiveState.OPEN_STEP, "company_property.tow_prospector", "beside the wreck they found");
        crew.goTo(Vec3.atBottomCenterOf(bay.above(5)));
        crew.expectLine(
                ObjectiveState.EMPTY_BAY,
                "empty_bay.near_above",
                "away from it, off every site, with another towed before");
        others.goTo(Vec3.atBottomCenterOf(off.above(4)));
        PodTowing.attach(others.mole(), wreck);
        crew.look();
        crew.expectLine(ObjectiveState.EMPTY_BAY, "empty_bay", "with it on another crew's cable");
        PodTowing.detach(wreck);
        crew.expectLine(ObjectiveState.EMPTY_BAY, "empty_bay.near_above", "once they set it down");
        crew.goTo(Vec3.atBottomCenterOf(off.above(4)));
        PodTowing.attach(crew.mole(), wreck);
        crew.look();
        PodTowing.detach(wreck);
        crew.goTo(Vec3.atBottomCenterOf(bay.above(5)));
        crew.expectLine(ObjectiveState.OPEN_STEP, "company_property.tow_prospector", "once they towed it themselves");
        // Nobody of the crew has a look while the others have it, as when none of them is online.
        PodTowing.attach(others.mole(), wreck);
        PodTowing.detach(wreck);
        crew.expectLine(ObjectiveState.EMPTY_BAY, "empty_bay.near_above", "once the others moved it, unseen");
        wreck.discard();
        leftAtHome(wreck.getUUID(), level.getServer(), crew);
    }

    private static PodEntity wreckAt(ServerLevel level, BlockPos at, List<PodEntity> put) {
        PodEntity wreck = TestEntities.create(PodRegistry.PROSPECTOR, level);
        wreck.setNoGravity(true);
        wreck.setPos(Vec3.atBottomCenterOf(at));
        wreck.setHull(0f);
        level.addFreshEntity(wreck);
        put.add(wreck);
        return wreck;
    }

    /** The wreck {@code crew} found, set down in town by the others: no way to it, but to the next. */
    private static void leftAtHome(UUID id, MinecraftServer server, Pilot crew) {
        ServerLevel town = server.overworld();
        PodEntity home = TestEntities.create(PodRegistry.PROSPECTOR, town);
        home.setUUID(id);
        home.setNoGravity(true);
        home.setPos(
                Vec3.atBottomCenterOf(Hangar.consolePos(server).orElseThrow().east(3)));
        home.setHull(0f);
        town.addFreshEntity(home);
        try {
            expect(
                    crew.helper(),
                    WreckSightings.find(server, id).isPresent()
                            && WreckEvents.AT_HOME
                                    .invoker()
                                    .isAtHome(server, id, town.dimension(), home.blockPosition()),
                    "the wreck should be on record at home");
            crew.expectLine(ObjectiveState.EMPTY_BAY, "empty_bay", "with it at home, brought by the others");
        } finally {
            home.discard();
        }
    }

    /** A crew that has had a Prospector and scrapped it needs no visit to the bay, once 0002 is restored. */
    private static void knowsWithoutAVisit(ServerLevel level, Vec3 at, BlockPos site, GameTestHelper helper) {
        MinecraftServer server = level.getServer();
        Pilot third = Pilot.found(helper, level, at, "Trail Third");
        third.allBut();
        PodEntity had = TestEntities.create(PodRegistry.PROSPECTOR, level);
        PodComponents.register(had, third.charter());
        ProspectorTrail.ended(server, had.getUUID());
        WorldData.with(server, Serials.TYPE, new Serials(), () -> {
            expect(
                    helper,
                    ObjectiveLine.of(server, third.mock().player()).isEmpty(),
                    "with 0002 not restored they are told nothing");
            Serials.get(server).claim(Serials.FAMOUS_PROSPECTOR);
            third.expectWay(ObjectiveState.NEXT_PROSPECTOR, "next_prospector", site, "with her restored");
        });
    }

    /** Where the way from {@code from} leads, once every site that could be nearer has been read. */
    private static Optional<BlockPos> settled(ServerLevel level, BlockPos from) {
        ProspectorTrail.Search search = ProspectorTrail.search(level, from);
        return search.reading() ? Optional.empty() : search.best().map(ProspectorTrail.Place::pos);
    }

    /** The wreck sites in the cell of {@code from} and {@code rings} round it, worked out from the seed here. */
    private static List<BlockPos> sites(ServerLevel level, BlockPos from, int rings) {
        LayerChain.Band band = TestLayers.band(level, StructureKind.WRECK.layer());
        BlockPos conduit =
                Colony.anchor(level.getServer(), ColonyAnchor.CONDUIT).orElseThrow();
        int spacing = LayerTuning.DEFAULT.structureSpacing();
        List<BlockPos> sites = new ArrayList<>();
        for (int x = -rings; x <= rings; x++) {
            for (int z = -rings; z <= rings; z++) {
                sites.add(StructureSite.in(
                                level.getSeed(),
                                StructureKind.WRECK,
                                band.minY(),
                                band.height(),
                                Math.floorDiv(from.getX(), spacing) + x,
                                Math.floorDiv(from.getZ(), spacing) + z,
                                conduit)
                        .origin());
            }
        }
        sites.sort(Comparator.comparingDouble(at -> Math.hypot(at.getX() - from.getX(), at.getZ() - from.getZ())));
        return sites;
    }

    /**
     * In ground nobody has been to the way leads to the nearest site, from the surface's height too, and its chunk is
     * neither loaded nor generated for it. Once somebody comes and the chunk is there with its wreck, it leads there
     * still. When a third crew takes that wreck, it leads to the next.
     */
    @GameTest(maxTicks = 2 * FarChunks.AWAIT_BUDGET_TICKS)
    public void theWayLeadsToASiteThatHasItsWreckAndLoadsNone(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, StructureKind.WRECK.layer());
        int spacing = LayerTuning.DEFAULT.structureSpacing();
        LayerChain.Band band = TestLayers.band(level, StructureKind.WRECK.layer());
        BlockPos from =
                new BlockPos(FAR_CELL_X * spacing + spacing / 2, band.minY() + 20, FAR_CELL_Z * spacing + spacing / 2);
        List<BlockPos> sites = sites(level, from, 1);
        BlockPos nearest = sites.get(0);
        BlockPos second = sites.get(1);
        ChunkPos chunk = ChunkPos.containing(nearest);
        int[] phase = {0};
        FarChunks.Deadline[] by = {FarChunks.deadline()};
        TestTicks.each(helper, () -> {
            Optional<BlockPos> way = settled(level, from);
            if (phase[0] == 0) {
                if (way.isEmpty()) {
                    by[0].await(helper, level, false, () -> "the sites round " + from + " were not read");
                    return;
                }
                expect(helper, way.get().equals(nearest), "it leads to the nearest site %s, not %s", nearest, way);
                expect(
                        helper,
                        settled(level, from.atY(TestLayers.worldY(1, 40))).equals(way),
                        "it leads there from any height");
                for (BlockPos site : sites) {
                    ChunkPos at = ChunkPos.containing(site);
                    expect(
                            helper,
                            level.getChunkSource().chunkMap.getUpdatingChunkIfPresent(at.pack()) == null
                                    && TestSiteChunks.isFinished(level, at).equals(Optional.of(false)),
                            "the chunk of %s is neither asked for nor made",
                            site);
                }
                FarChunks.force(helper, level, chunk.x(), chunk.z());
                by[0] = FarChunks.deadline();
                phase[0] = 1;
                return;
            }
            if (phase[0] == 1) {
                expect(helper, way.equals(Optional.of(nearest)), "it leads there as its chunk comes, not to %s", way);
                boolean there = level.isPositionEntityTicking(nearest)
                        && !prospectorsAt(level, nearest).isEmpty();
                by[0].await(helper, level, there, () -> "no wreck was set at " + nearest);
                if (!there) {
                    return;
                }
                List<PodEntity> wrecks = prospectorsAt(level, nearest);
                expect(helper, wrecks.size() == 1, "one wreck lies at the site, %s do", wrecks.size());
                PodEntity wreck = wrecks.getFirst();
                PodEntity tower = TestEntities.create(PodRegistry.POD, level);
                tower.setPos(wreck.position().add(0, 4, 0));
                tower.setNoGravity(true);
                level.addFreshEntity(tower);
                TestCleanups.onFinish(helper, tower::discard);
                PodTowing.attach(tower, wreck);
                expect(
                        helper,
                        settled(level, from).equals(Optional.of(second)),
                        "with her on a cable it leads to the next");
                PodTowing.detach(wreck);
                expect(helper, settled(level, from).equals(Optional.of(nearest)), "and back once she is let go there");
                PodComponents.register(wreck, CharterId.random());
                expect(
                        helper,
                        settled(level, from).equals(Optional.of(second)),
                        "once a third crew has her it leads to the next");
                wreck.discard();
                expect(helper, settled(level, from).equals(Optional.of(second)), "and it does with her gone");
                helper.succeed();
            }
        });
    }

    /** A direction and a distance in steps of 50 m, which name no place, and up or down past the hollow's own rows. */
    @GameTest
    public void theWayIsRough(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 2);
        BlockPos from = TestLayers.pos(2, 1000, 40, 1000);
        record Case(int dx, int dy, int dz, String point, int eighth, int metres, ProspectorTrail.Height height) {}
        for (Case c : List.of(
                new Case(190, 0, -190, "NE", 1, 250, ProspectorTrail.Height.LEVEL),
                new Case(0, 2, 274, "S", 4, 250, ProspectorTrail.Height.LEVEL),
                new Case(0, 3, 276, "S", 4, 300, ProspectorTrail.Height.ABOVE),
                new Case(-26, -8, 0, "W", 6, 50, ProspectorTrail.Height.LEVEL),
                new Case(-24, -9, 0, "W", 6, 0, ProspectorTrail.Height.BELOW))) {
            BlockPos to = from.offset(c.dx(), c.dy(), c.dz());
            ProspectorTrail.Way way = wayTo(level, from, to);
            ProspectorTrail.Way expected = new ProspectorTrail.Way(
                    c.point(),
                    c.eighth(),
                    c.metres(),
                    c.height(),
                    Zones.of(level, to.getY()).map(Zones.Zone::id));
            expect(helper, way.equals(expected), "expected %s, it reads %s", expected, way);
        }
        helper.succeed();
    }

    /** The payload takes the eight points there are and refuses any other number. */
    @GameTest
    public void theLineTakesNoEighthTheCompassHasNot(GameTestHelper helper) {
        for (int eighth : new int[] {-1, 0, 7, 8}) {
            ObjectivePayload sent = new ObjectivePayload(
                    Optional.of(new ObjectiveLine(Component.literal("way"), Optional.empty(), Optional.of(eighth))));
            RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
                    Unpooled.buffer(), helper.getLevel().registryAccess());
            ObjectivePayload.CODEC.encode(buffer, sent);
            boolean read;
            try {
                read = ObjectivePayload.CODEC.decode(buffer).equals(sent);
            } catch (DecoderException refused) {
                read = false;
            }
            expect(helper, read == (eighth >= 0 && eighth < 8), "eighth %s reads back: %s", eighth, read);
        }
        helper.succeed();
    }

    /** What is saved comes back. A record of another version tells nobody anything and is written back as it was. */
    @GameTest
    public void anUnreadableRecordTellsNobodyAndIsKept(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CharterId owner = CharterId.random();
        PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
        ProspectorTrailData data = new ProspectorTrailData();
        WorldData.with(server, ProspectorTrailData.TYPE, data, () -> PodComponents.register(pod, owner));
        JsonElement saved =
                ProspectorTrailData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
        expect(helper, saved.toString().contains(pod.getUUID().toString()), "the crew's pod is on record: %s", saved);
        ProspectorTrailData again =
                ProspectorTrailData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        JsonElement twice =
                ProspectorTrailData.CODEC.encodeStart(JsonOps.INSTANCE, again).getOrThrow();
        expect(helper, twice.equals(saved), "it is saved as it was loaded, not as %s", twice);

        JsonObject newer = saved.getAsJsonObject().deepCopy();
        newer.addProperty("version", 99);
        ProspectorTrailData unreadable =
                ProspectorTrailData.CODEC.parse(JsonOps.INSTANCE, newer).getOrThrow();
        MockPlayer player = MockPlayers.join(helper, "Trail Unreadable");
        TestCharters.found(helper, server, player.player());
        WorldData.with(server, ProspectorTrailData.TYPE, unreadable, () -> {
            ProspectorTrail.look(player.player(), 10, false);
            ProspectorTrail.ended(server, pod.getUUID());
            expect(
                    helper,
                    ProspectorTrail.of(player.player(), true, true, true).isEmpty(),
                    "an unreadable record tells nobody anything");
        });
        JsonElement written = ProspectorTrailData.CODEC
                .encodeStart(JsonOps.INSTANCE, unreadable)
                .getOrThrow();
        expect(helper, written.equals(newer), "it is written back as it was, not as %s", written);
        helper.succeed();
    }
}
