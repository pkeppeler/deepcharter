package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.CrewCubesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.CrewPlacesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.CrewPlacesPayload.Place;
import io.github.pkeppeler.deepcharter.scanner.explored.CrewProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.CrewView;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredCubesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMaps;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredViewPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the crew map (#2290, ADR 0237): who is sent whose ground and place, that nothing nobody has seen
 * is among it, and the limits on what it costs.
 */
public class CrewMapTest {
    /** A campaign's cubes for each player as ADR 0219 models a usual one, at tier 3. */
    private static final int CAMPAIGN_CUBES = 27_000;

    /** The most of a crew's map that may be sent once a session: four mates, each with a campaign of their own. */
    private static final long SESSION_LIMIT = 18L * 1024 * 1024;

    /** The most that four mates at work may send a second to one open map, in bytes. */
    private static final int LIVE_LIMIT = 4 * 1024;

    /** What scans all round may cost the server in a tick, for all pods together (ADR 0238). */
    private static final int BOX_BUDGET = 30;

    /** The most that four mates who scan all round may send a second while they dig, in bytes. */
    private static final int BOX_LIMIT = 48 * 1024;

    private static final int DIG_SECONDS = 60;

    /** How many ticks of the crew's a test plays in one of its own. */
    private static final int STEPS = 10;

    private static final Optional<UUID> OWN = Optional.empty();

    private static Reading rock() {
        return new Reading(Kind.ROCK, Blocks.STONE.defaultBlockState());
    }

    private static Reading ore() {
        return new Reading(Kind.ORE, Blocks.GOLD_ORE.defaultBlockState());
    }

    /** What each says of a block, and what is sent of the crewmate's: empty where the player's own map says as much. */
    private record Told(Reading own, Reading mate, boolean sent) {}

    @GameTest
    public void aCrewmatesWordCountsWhereItSaysMore(GameTestHelper helper) {
        Reading gas = new Reading(Kind.GAS, Blocks.AIR.defaultBlockState());
        Reading lava = new Reading(Kind.LAVA, Blocks.AIR.defaultBlockState());
        Reading glint = new Reading(Kind.FIND_GLINT, LayerBlocks.GREEN_SHALE.defaultBlockState());
        List<Told> cases = List.of(
                new Told(rock(), rock(), false),
                new Told(rock(), ore(), true),
                new Told(rock(), gas, true),
                new Told(rock(), glint, true),
                // Dug out since, by the mate: their tunnel shows through the rock and the ore the player remembers.
                new Told(rock(), Reading.VISITED, true),
                new Told(ore(), Reading.VISITED, true),
                new Told(ore(), Reading.OPEN, true),
                new Told(Reading.OPEN, ore(), false),
                // Lava that the player's scanner reads as open space.
                new Told(Reading.OPEN, lava, true),
                new Told(Reading.VISITED, lava, true),
                new Told(lava, Reading.VISITED, false),
                // Space the player knows stays theirs when a mate walks through it.
                new Told(Reading.OPEN, Reading.VISITED, false));
        CrewProbe probe = new CrewProbe(helper.getLevel());
        Optional<UUID> mate = Optional.of(probe.join());
        for (int i = 0; i < cases.size(); i++) {
            probe.remember(OWN, new BlockPos(i, 0, 0), cases.get(i).own());
            probe.remember(mate, new BlockPos(i, 0, 0), cases.get(i).mate());
        }
        probe.fill(BlockPos.ZERO);
        for (int i = 0; i < cases.size(); i++) {
            Told told = cases.get(i);
            Optional<Reading> expected = told.sent() ? Optional.of(told.mate()) : Optional.empty();
            Optional<Reading> sent = probe.at(new BlockPos(i, 0, 0));
            expect(helper, sent.equals(expected), "%s should send %s, it sent %s", told, expected, sent);
        }
        helper.succeed();
    }

    /** Of two mates the one who says more is believed, whichever of them the player's map asks first. */
    @GameTest
    public void ofTwoMatesTheOneWhoSaysMoreIsBelieved(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        Optional<UUID> one = Optional.of(probe.join());
        Optional<UUID> two = Optional.of(probe.join());
        BlockPos first = new BlockPos(1, 0, 0);
        BlockPos second = new BlockPos(2, 0, 0);
        probe.remember(one, first, rock());
        probe.remember(two, first, Reading.VISITED);
        probe.remember(one, second, Reading.VISITED);
        probe.remember(two, second, rock());
        probe.fill(BlockPos.ZERO);
        for (BlockPos pos : List.of(first, second)) {
            expect(helper, probe.at(pos).equals(Optional.of(Reading.VISITED)), "dug at %s, got %s", pos, probe.at(pos));
        }
        helper.succeed();
    }

    /** Three mates' maps at random: all that one of them knows arrives, and nothing that none of them does. */
    @GameTest
    public void whatNobodyHasSeenIsNeverSent(GameTestHelper helper) {
        RandomSource random = RandomSource.create(2290);
        CrewProbe probe = new CrewProbe(helper.getLevel());
        List<Optional<UUID>> all =
                List.of(OWN, Optional.of(probe.join()), Optional.of(probe.join()), Optional.of(probe.join()));
        List<Reading> kinds = List.of(rock(), ore(), Reading.OPEN, Reading.VISITED);
        List<BlockPos> crews = new ArrayList<>();
        List<BlockPos> owns = new ArrayList<>();
        for (int i = 0; i < 6000; i++) {
            BlockPos pos = new BlockPos(random.nextInt(40), -random.nextInt(40), random.nextInt(8));
            Optional<UUID> who = all.get(random.nextInt(all.size()));
            probe.remember(who, pos, kinds.get(random.nextInt(kinds.size())));
            (who.isEmpty() ? owns : crews).add(pos);
        }
        probe.fill(BlockPos.ZERO);
        expect(helper, probe.unseen().isEmpty(), "sent, but in no crewmate's map: %s", probe.unseen());
        crews.stream()
                .filter(pos -> !owns.contains(pos) && probe.at(pos).isEmpty())
                .findFirst()
                .ifPresent(pos -> {
                    throw failure(helper, "a crewmate's %s should be sent", pos);
                });
        helper.succeed();
    }

    /** Who joins late brings their map, who leaves takes it, and what is dug meanwhile comes in. */
    @GameTest
    public void aMapComesAndGoesWithItsPlayer(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        BlockPos first = new BlockPos(3, -3, 3);
        BlockPos second = new BlockPos(40, -3, 3);
        BlockPos later = new BlockPos(3, -40, 3);
        UUID one = probe.join();
        probe.remember(Optional.of(one), first, Reading.VISITED);
        probe.fill(BlockPos.ZERO);
        UUID two = probe.join();
        probe.remember(Optional.of(two), second, Reading.VISITED);
        probe.remember(Optional.of(one), later, Reading.VISITED);
        tick(probe, 60);
        for (BlockPos pos : List.of(first, second, later)) {
            expect(helper, probe.at(pos).equals(Optional.of(Reading.VISITED)), "%s should be on the map", pos);
        }
        probe.leave(two);
        tick(probe, 60);
        expect(helper, probe.at(second).isEmpty(), "who left takes their ground with them, got %s", probe.at(second));
        expect(helper, probe.at(first).isPresent() && probe.at(later).isPresent(), "who stayed is still on the map");
        helper.succeed();
    }

    /** A mate's tunnel that is filled in and scanned again is taken off the map: nothing is left that it adds. */
    @GameTest
    public void whatAddsNothingAnyMoreIsTakenBack(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        UUID mate = probe.join();
        BlockPos pos = new BlockPos(1, 0, 0);
        probe.remember(OWN, pos, rock());
        probe.remember(Optional.of(mate), pos, Reading.VISITED);
        probe.fill(BlockPos.ZERO);
        expect(helper, probe.at(pos).equals(Optional.of(Reading.VISITED)), "their tunnel shows through the rock");
        probe.remember(Optional.of(mate), pos, rock());
        tick(probe, 30);
        expect(helper, probe.at(pos).isEmpty(), "filled in, it is gone, got %s", probe.at(pos));
        expect(helper, probe.cubes() == 0, "with its cube, %s are left", probe.cubes());
        helper.succeed();
    }

    /** Once the map is whole, a mate who joins, and what was dug while it was closed, still come in at full speed. */
    @GameTest
    public void aLateJoinerComesInAsFastAsTheFirst(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        int each = 3000;
        probe.mine(Optional.of(probe.join()), each, 1);
        int first = probe.fill(BlockPos.ZERO);
        UUID late = probe.join();
        probe.mine(Optional.of(late), each, 2);
        tick(probe, first + 5);
        expect(helper, probe.cubes() == 2 * each, "%s cubes in %s ticks", probe.cubes(), first + 5);
        // Three batches' worth, dug while the view is closed.
        int dug = 300;
        for (int i = 0; i < dug; i++) {
            probe.tickHidden();
            probe.remember(Optional.of(late), new BlockPos(16 * i, -4000, 0), Reading.VISITED);
        }
        expect(helper, probe.cubes() == 2 * each, "nothing comes in while it is closed");
        tick(probe, 30);
        expect(helper, probe.cubes() == 2 * each + dug, "%s cubes once it is open", probe.cubes());
        helper.succeed();
    }

    /** One of four leaves, with the view closed: their ground goes within seconds, and nothing else is sent again. */
    @GameTest
    public void aLeaverCostsNoSecondFill(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        int each = 1000;
        UUID leaver = probe.join();
        probe.mine(Optional.of(leaver), each, 0);
        for (int mate = 1; mate <= 3; mate++) {
            probe.mine(Optional.of(probe.join()), each, mate);
        }
        // Ground that a mate who stays knows as well.
        BlockPos shared = new BlockPos(7, -3, 8);
        Optional<UUID> stays = Optional.of(probe.join());
        probe.remember(stays, shared, Reading.VISITED);
        probe.fill(BlockPos.ZERO);
        long filled = probe.bytes();
        probe.leave(leaver);
        int ticks = 0;
        do {
            probe.tickHidden();
            ticks++;
        } while (probe.isTakingBack() && ticks < 200);
        expect(helper, probe.cubes() == 3 * each + 1, "the others' cubes are left, not %s", probe.cubes());
        expect(helper, probe.at(shared).equals(Optional.of(Reading.VISITED)), "and what a mate knows too");
        // 27 times this many for a campaign.
        expect(helper, ticks * CAMPAIGN_CUBES / each <= 100, "it takes %s ticks", ticks);
        long sent = probe.bytes() - filled;
        expect(helper, sent <= 10L * each, "%s bytes to forget %s cubes, the fill was %s", sent, each, filled);
        helper.succeed();
    }

    /** A damaged cube of one mate reads as never seen, and the rest of the batch it is in arrives. */
    @GameTest
    public void aDamagedCubeLosesNoOther(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        UUID mate = probe.join();
        BlockPos damaged = new BlockPos(1, 0, 0);
        BlockPos whole = new BlockPos(40, 0, 0);
        probe.damage(mate, damaged);
        probe.remember(Optional.of(mate), whole, Reading.VISITED);
        probe.fill(BlockPos.ZERO);
        expect(helper, probe.at(damaged).isEmpty(), "nothing of the damaged one");
        expect(helper, probe.at(whole).equals(Optional.of(Reading.VISITED)), "and the other all the same");
        helper.succeed();
    }

    /** Another level is sent afresh, and the first one again when the player is back. */
    @GameTest
    public void aChangeOfLevelBeginsAnew(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        BlockPos pos = new BlockPos(1, 0, 0);
        probe.remember(Optional.of(probe.join()), pos, Reading.VISITED);
        probe.fill(BlockPos.ZERO);
        for (int i = 0; i < 5; i++) {
            probe.tickIn(Level.NETHER, BlockPos.ZERO);
        }
        expect(helper, probe.cubes() == 0, "nothing of the first level in the second");
        tick(probe, 5);
        expect(helper, probe.at(pos).equals(Optional.of(Reading.VISITED)), "back in the first it is all there");
        helper.succeed();
    }

    private static void tick(CrewProbe probe, int ticks) {
        for (int i = 0; i < ticks; i++) {
            probe.tick(BlockPos.ZERO);
        }
    }

    /**
     * The limits, with five players (ADR 0237). A mine of 1,000 cubes each stands for a campaign's 27,000, as the cost
     * is each cube's: a crew that explored apart is the most there can be, and one that rode together costs nothing.
     */
    @GameTest
    public void aCampaignOfFivePlayersStaysInItsLimits(GameTestHelper helper) {
        int each = 1000;
        CrewProbe apart = new CrewProbe(helper.getLevel());
        CrewProbe together = new CrewProbe(helper.getLevel());
        apart.mine(OWN, each, 0);
        together.mine(OWN, each, 0);
        for (int mate = 1; mate <= 4; mate++) {
            apart.mine(Optional.of(apart.join()), each, mate);
            together.mine(Optional.of(together.join()), each, 0);
        }
        int ticks = apart.fill(BlockPos.ZERO);
        together.fill(BlockPos.ZERO);
        expect(helper, apart.cubes() == 4 * each, "all of the crew's cubes arrive, %s did", apart.cubes());
        long session = apart.bytes() * CAMPAIGN_CUBES / each;
        DeepCharter.LOGGER.info(
                "[crew-map] {} B a session for four campaigns, {} B a cube, largest payload {} B, {} ticks here",
                session,
                apart.bytes() / apart.cubes(),
                apart.largest(),
                ticks);
        expect(helper, session <= SESSION_LIMIT, "a campaign is %s bytes, over %s", session, SESSION_LIMIT);
        expect(helper, apart.largest() <= 64 * 1024, "one payload is %s bytes", apart.largest());
        expect(helper, ticks <= 40, "it takes %s ticks", ticks);
        expect(helper, together.bytes() <= 200, "a crew that rode together costs %s bytes", together.bytes());
        // In memory, for as long as somebody is shown it; nothing more is saved.
        long held = apart.heldBytes() * CAMPAIGN_CUBES / each;
        expect(helper, held <= 32L * 1024 * 1024, "four campaigns take %s bytes", held);
        helper.succeed();
    }

    /** Four mates dig at 1.5 blocks a second with a tier 3 scan, far from each other, for 20 seconds. */
    @GameTest
    public void aCrewAtWorkSendsLittle(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        List<UUID> mates = List.of(probe.join(), probe.join(), probe.join(), probe.join());
        dig(probe, mates, 0);
        probe.fill(BlockPos.ZERO);
        long before = probe.bytes();
        int seconds = 20;
        for (int tick = 1; tick <= seconds * 20; tick++) {
            if (tick % 20 == 0) {
                dig(probe, mates, tick);
            }
            probe.tick(BlockPos.ZERO);
        }
        long second = (probe.bytes() - before) / seconds;
        DeepCharter.LOGGER.info("[crew-map] {} B a second for four mates at work", second);
        expect(helper, second > 0 && second <= LIVE_LIMIT, "%s bytes a second, the limit is %s", second, LIVE_LIMIT);
        helper.succeed();
    }

    /** What a scan all round writes, which goes by the cube, reaches the crew as any other does (#2291). */
    @GameTest
    public void aCubeScannedAllRoundReachesTheCrew(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        UUID mate = probe.join();
        probe.fill(BlockPos.ZERO);
        probe.rememberCube(mate, SectionPos.of(BlockPos.ZERO), BlockPos.ZERO, 0);
        tick(probe, 30);
        expect(helper, probe.at(BlockPos.ZERO).isPresent(), "the cube a mate's box wrote should arrive");
        helper.succeed();
    }

    /**
     * Four mates with the best scanner, far from each other and with the server's whole budget for scans all round
     * between them, dig at 1.5 blocks a second and then fall at 20: the map of who looks on keeps up with both.
     */
    @GameTest(maxTicks = 400)
    public void aCrewThatScansAllRoundIsKeptUpWith(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        List<UUID> mates = List.of(probe.join(), probe.join(), probe.join(), probe.join());
        // The first box of each is over 3,000 cubes written, six a tick.
        int boxes = 560;
        int filled = boxes + 100;
        int dug = filled + DIG_SECONDS * 20;
        int fallen = dug + 100;
        int[] tick = {0};
        long[] sent = new long[2];
        helper.startSequence()
                .thenExecuteFor((fallen + 40) / STEPS, () -> {
                    for (int step = 0; step < STEPS; step++, tick[0]++) {
                        int now = tick[0];
                        int down = Math.max(0, Math.min(now, dug) - filled) * 3 / 40 + Math.max(0, now - dug);
                        if (now < boxes || (now >= filled && now < fallen)) {
                            probe.scanAllRound(mates, mate -> new BlockPos(400 * mate, -down, 0), BOX_BUDGET, now);
                        }
                        if (now >= boxes) {
                            probe.tick(BlockPos.ZERO);
                        }
                        if (now == filled) {
                            expect(helper, probe.isWhole(), "four boxes should be sent in %s ticks", filled - boxes);
                            sent[0] = probe.bytes();
                        } else if (now == dug) {
                            sent[1] = probe.bytes();
                        }
                    }
                })
                .thenExecute(() -> {
                    long box = probe.heldBytes() / mates.size();
                    long digging = (sent[1] - sent[0]) / DIG_SECONDS;
                    long falling = (probe.bytes() - sent[1]) / 5;
                    DeepCharter.LOGGER.info(
                            "[crew-map] tier 5: {} B for four boxes, {} B a second digging, {} falling, largest {} B, {} B a map",
                            sent[0],
                            digging,
                            falling,
                            probe.largest(),
                            box);
                    expect(helper, probe.behind() == 0, "%s cubes are still owed", probe.behind());
                    expect(helper, digging <= BOX_LIMIT, "%s bytes a second, over %s", digging, BOX_LIMIT);
                    expect(helper, probe.largest() <= 64 * 1024, "one payload is %s bytes", probe.largest());
                })
                .thenSucceed();
    }

    private static void dig(CrewProbe probe, List<UUID> mates, int tick) {
        for (int i = 0; i < mates.size(); i++) {
            probe.scan(mates.get(i), new BlockPos(200 * i, -tick * 3 / 40, 0), 73, 60, tick);
        }
    }

    /** A player in play with a mock client that takes the map's payloads. */
    private static MockPlayer player(GameTestHelper helper, String name, UUID id) {
        MockPlayer mock = MockPlayers.join(helper, name, id);
        mock.player().setGameMode(GameType.CREATIVE);
        mock.announceChannel(ExploredCubesPayload.TYPE);
        mock.announceChannel(CrewCubesPayload.TYPE);
        mock.announceChannel(CrewPlacesPayload.TYPE);
        return mock;
    }

    private static CrewView view(MockPlayer mock) {
        return CrewView.of(mock.payloadsOf(CrewCubesPayload.class));
    }

    private static List<Place> places(MockPlayer mock) {
        List<CrewPlacesPayload> sent = mock.payloadsOf(CrewPlacesPayload.class);
        return sent.isEmpty() ? List.of() : sent.getLast().places();
    }

    private static boolean isRead(GameTestHelper helper, MockPlayer mock) {
        return ExploredMaps.readable(
                        helper.getLevel().getServer(), mock.player().getUUID())
                .isPresent();
    }

    /** A place of its own under the test, which no player there sees or scans. */
    private static BlockPos dug(GameTestHelper helper, int which) {
        return helper.absolutePos(new BlockPos(0, 0, 0)).offset(16 * which, -30, 0);
    }

    /**
     * Two charters on one server, in play: a pilot with the crew map is sent their mate's ground and place and nothing
     * of the other charter's, of an applicant's or of a spectator's place. A mate who logs out leaves their ground on
     * the map, and one the Director removes takes it along.
     */
    @GameTest(maxTicks = 600)
    public void aPilotSeesTheirOwnCrewAlone(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer pilot = player(helper, "crew-pilot", UUID.randomUUID());
        MockPlayer mate = player(helper, "crew-mate", UUID.randomUUID());
        MockPlayer ghost = player(helper, "crew-ghost", UUID.randomUUID());
        MockPlayer rival = player(helper, "crew-rival", UUID.randomUUID());
        MockPlayer applicant = player(helper, "crew-applicant", UUID.randomUUID());
        CharterId charter = TestCharters.found(helper, server, pilot.player());
        TestCharters.join(helper, server, charter, pilot.player(), mate.player());
        TestCharters.join(helper, server, charter, pilot.player(), ghost.player());
        TestCharters.found(helper, server, rival.player());
        Charters.apply(server, applicant.player().getUUID(), charter);
        ghost.player().setGameMode(GameType.SPECTATOR);
        ScannerPods.boardWithMap(helper, pilot.player(), true);
        List<MockPlayer> all = List.of(pilot, mate, ghost, rival, applicant);
        UUID mateId = mate.player().getUUID();
        helper.startSequence()
                .thenWaitUntil(() ->
                        expect(helper, all.stream().allMatch(mock -> isRead(helper, mock)), "every map is read"))
                .thenExecute(() -> {
                    ExploredProbe.dug(mate.player(), List.of(dug(helper, 1)));
                    ExploredProbe.dug(rival.player(), List.of(dug(helper, 2)));
                    ExploredProbe.dug(applicant.player(), List.of(dug(helper, 3)));
                    pilot.send(new ExploredViewPayload(true));
                })
                .thenWaitUntil(() -> {
                    expect(helper, view(pilot).at(dug(helper, 1)).isPresent(), "the mate's ground arrives");
                    expect(helper, view(pilot).whole(), "and all of it");
                    expect(helper, !places(pilot).isEmpty(), "and where they are");
                })
                .thenExecute(() -> {
                    expect(helper, view(pilot).at(dug(helper, 2)).isEmpty(), "nothing of another charter's");
                    expect(helper, view(pilot).at(dug(helper, 3)).isEmpty(), "nor of an applicant's");
                    BlockPos at = mate.player().blockPosition();
                    int depth = Depth.of(helper.getLevel(), at.getY());
                    List<Place> expected = List.of(new Place("crew-mate", at.getX(), depth, at.getZ()));
                    expect(helper, places(pilot).equals(expected), "expected %s, got %s", expected, places(pilot));
                    // What is dug while the map is open.
                    ExploredProbe.dug(mate.player(), List.of(dug(helper, 4)));
                })
                .thenWaitUntil(() ->
                        expect(helper, view(pilot).at(dug(helper, 4)).isPresent(), "what is dug meanwhile comes in"))
                .thenExecute(mate::leave)
                .thenWaitUntil(() -> expect(helper, places(pilot).isEmpty(), "who logs out has no place"))
                .thenExecute(() -> {
                    expect(helper, view(pilot).at(dug(helper, 1)).isPresent(), "but their ground stays");
                    pilot.send(new ExploredViewPayload(false));
                    expect(
                            helper,
                            Charters.remove(server, pilot.player().getUUID(), mateId)
                                    .isEmpty(),
                            "the Director removes them");
                })
                // With the view closed too: the client is to hold nothing of who is no longer crew.
                .thenWaitUntil(
                        () -> expect(helper, view(pilot).at(dug(helper, 1)).isEmpty(), "who is removed takes it along"))
                .thenExecute(() -> expectGone(helper, pilot, List.of("crew-mate" + GONE)))
                .thenSucceed();
    }

    /**
     * Who has looked at the crew's ground is told when some of it goes: the pilot of the mate who leaves, and the mate
     * of the crew's. Nobody is told who never saw a crew map.
     */
    @GameTest(maxTicks = 400)
    public void whoSawItIsToldThatItGoes(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer pilot = player(helper, "gone-pilot", UUID.randomUUID());
        MockPlayer mate = player(helper, "gone-mate", UUID.randomUUID());
        MockPlayer other = player(helper, "gone-other", UUID.randomUUID());
        CharterId charter = TestCharters.found(helper, server, pilot.player());
        TestCharters.join(helper, server, charter, pilot.player(), mate.player());
        TestCharters.join(helper, server, charter, pilot.player(), other.player());
        List<MockPlayer> seeing = List.of(pilot, mate);
        seeing.forEach(mock -> ScannerPods.boardWithMap(helper, mock.player(), true));
        helper.startSequence()
                .thenWaitUntil(() -> expect(
                        helper,
                        List.of(pilot, mate, other).stream().allMatch(mock -> isRead(helper, mock)),
                        "every map is read"))
                .thenExecute(() -> {
                    ExploredProbe.dug(pilot.player(), List.of(dug(helper, 1)));
                    ExploredProbe.dug(mate.player(), List.of(dug(helper, 2)));
                    seeing.forEach(mock -> mock.send(new ExploredViewPayload(true)));
                })
                .thenWaitUntil(() -> {
                    expect(helper, view(pilot).at(dug(helper, 2)).isPresent(), "the pilot sees the mate's");
                    expect(helper, view(mate).at(dug(helper, 1)).isPresent(), "and the mate the pilot's");
                })
                .thenExecute(() -> expect(
                        helper, Charters.leave(server, mate.player().getUUID()).isEmpty(), "the mate leaves"))
                .thenIdle(5)
                .thenExecute(() -> {
                    expectGone(helper, pilot, List.of("gone-mate" + GONE));
                    List<String> said = chat(pilot);
                    int left = said.indexOf("gone-mate left " + name(helper, charter) + ".");
                    expect(
                            helper,
                            left >= 0 && left < said.indexOf("gone-mate" + GONE),
                            "it should come after the line that the mate left: %s",
                            said);
                    expectGone(helper, mate, List.of("The crew" + GONE));
                    expectGone(helper, other, List.of());
                })
                .thenSucceed();
    }

    /** A mate who leaves while the player looks at another layer is still named, and once (#2414). */
    @GameTest
    public void aLeaverIsNamedAfterAChangeOfLayer(GameTestHelper helper) {
        CrewProbe probe = new CrewProbe(helper.getLevel());
        UUID mate = probe.join();
        probe.mine(Optional.of(mate), 1, 0);
        BlockPos at = BlockPos.ZERO;
        probe.fill(at);
        probe.tickIn(Level.NETHER, at);
        probe.leave(mate);
        Set<UUID> first = probe.gone();
        expect(helper, first.equals(Set.of(mate)), "the leaver is named, got %s", first);
        Set<UUID> again = probe.gone();
        expect(helper, again.isEmpty(), "and only once, got %s", again);
        helper.succeed();
    }

    /** How each line ends that says whose ground went. */
    private static final String GONE = "'s ground and waypoints are off your map.";

    private static List<String> chat(MockPlayer mock) {
        return mock.chatMessages().stream().map(Component::getString).toList();
    }

    private static String name(GameTestHelper helper, CharterId charter) {
        return Charters.findOrThrow(helper.getLevel().getServer(), charter)
                .orElseThrow()
                .name();
    }

    private static void expectGone(GameTestHelper helper, MockPlayer mock, List<String> expected) {
        List<String> said =
                chat(mock).stream().filter(line -> line.endsWith(GONE)).toList();
        expect(helper, said.equals(expected), "expected %s, got %s", expected, said);
    }

    /**
     * A mate's file cannot be read while the pilot looks. It is tried again when the mate logs in: held as it was, it
     * would record nothing of theirs for as long as the pilot is online.
     */
    @GameTest(maxTicks = 600)
    public void aMapThatCouldNotBeReadIsTriedAgain(GameTestHelper helper) throws IOException {
        MinecraftServer server = helper.getLevel().getServer();
        UUID mateId = UUID.randomUUID();
        MockPlayer pilot = player(helper, "retry-pilot", UUID.randomUUID());
        MockPlayer mate = player(helper, "retry-mate", mateId);
        CharterId charter = TestCharters.found(helper, server, pilot.player());
        TestCharters.join(helper, server, charter, pilot.player(), mate.player());
        ScannerPods.boardWithMap(helper, pilot.player(), true);
        mate.leave();
        Path file = server.getWorldPath(LevelResource.ROOT).resolve("deepcharter/explored/" + mateId + ".dat");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "damaged");
        MockPlayer[] back = new MockPlayer[1];
        helper.startSequence()
                .thenWaitUntil(() -> expect(helper, isRead(helper, pilot), "the pilot's map is read"))
                .thenExecute(() -> pilot.send(new ExploredViewPayload(true)))
                .thenWaitUntil(() -> expect(helper, view(pilot).whole(), "the crew's map is there without the mate's"))
                .thenExecute(() -> {
                    delete(file);
                    back[0] = player(helper, "retry-mate", mateId);
                })
                .thenWaitUntil(() -> expect(helper, isRead(helper, back[0]), "the mate's map is read now"))
                .thenExecute(() -> ExploredProbe.dug(back[0].player(), List.of(dug(helper, 1))))
                .thenWaitUntil(() ->
                        expect(helper, view(pilot).at(dug(helper, 1)).isPresent(), "and what they dig is recorded"))
                .thenSucceed();
    }

    private static void delete(Path file) {
        try {
            Files.delete(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The map of a mate who is offline from the start is read for the pilot, and stays theirs when they come back. */
    @GameTest(maxTicks = 600)
    public void anOfflineMatesMapIsShown(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID mateId = UUID.randomUUID();
        UUID pilotId = UUID.randomUUID();
        MockPlayer pilot = player(helper, "offline-pilot", pilotId);
        MockPlayer mate = player(helper, "offline-mate", mateId);
        CharterId charter = TestCharters.found(helper, server, pilot.player());
        TestCharters.join(helper, server, charter, pilot.player(), mate.player());
        MockPlayer[] back = new MockPlayer[2];
        helper.startSequence()
                .thenWaitUntil(
                        () -> expect(helper, isRead(helper, mate) && isRead(helper, pilot), "both maps are read"))
                .thenExecute(() -> {
                    ExploredProbe.dug(mate.player(), List.of(dug(helper, 1)));
                    mate.leave();
                    pilot.leave();
                    back[0] = player(helper, "offline-pilot", pilotId);
                    ScannerPods.boardWithMap(helper, back[0].player(), true);
                    back[0].send(new ExploredViewPayload(true));
                })
                .thenWaitUntil(() -> {
                    expect(helper, view(back[0]).at(dug(helper, 1)).isPresent(), "the offline mate's ground arrives");
                    expect(helper, places(back[0]).isEmpty(), "and no place of theirs, got %s", places(back[0]));
                })
                .thenExecute(() -> back[1] = player(helper, "offline-mate", mateId))
                .thenWaitUntil(() -> expect(helper, !places(back[0]).isEmpty(), "back, they have a place"))
                .thenExecute(() -> ExploredProbe.dug(back[1].player(), List.of(dug(helper, 2))))
                .thenWaitUntil(() ->
                        expect(helper, view(back[0]).at(dug(helper, 2)).isPresent(), "and what they dig then comes in"))
                .thenSucceed();
    }

    /** Sharing needs no part: the mate has none, and is sent nothing, nor is a pilot whose pod lacks the crew map. */
    @GameTest(maxTicks = 400)
    public void aPodWithoutThePartIsSentNothing(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer pilot = player(helper, "partless-pilot", UUID.randomUUID());
        MockPlayer mate = player(helper, "partless-mate", UUID.randomUUID());
        CharterId charter = TestCharters.found(helper, server, pilot.player());
        TestCharters.join(helper, server, charter, pilot.player(), mate.player());
        PodEntity pod = ScannerPods.boardWithMap(helper, pilot.player(), false);
        helper.startSequence()
                .thenWaitUntil(
                        () -> expect(helper, isRead(helper, mate) && isRead(helper, pilot), "both maps are read"))
                .thenExecute(() -> {
                    ExploredProbe.dug(mate.player(), List.of(dug(helper, 1)));
                    pilot.send(new ExploredViewPayload(true));
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        !pilot.payloadsOf(ExploredCubesPayload.class).isEmpty(),
                        "the pilot is sent their own map"))
                .thenIdle(30)
                .thenExecute(() -> {
                    expect(helper, pilot.payloadsOf(CrewCubesPayload.class).isEmpty(), "none of the crew's ground");
                    expect(helper, pilot.payloadsOf(CrewPlacesPayload.class).isEmpty(), "nor of their places");
                    ScannerPods.fit(server, pilot.player(), pod, ComponentTrack.MAP_CREW, 1);
                })
                .thenWaitUntil(() -> expect(
                        helper, view(pilot).at(dug(helper, 1)).isPresent(), "with the part it all arrives at once"))
                .thenExecute(() -> {
                    pilot.player().stopRiding();
                    pod.discard();
                    ScannerPods.boardWithMap(helper, pilot.player(), false);
                    ExploredProbe.dug(mate.player(), List.of(dug(helper, 2)));
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    expect(helper, view(pilot).at(dug(helper, 2)).isEmpty(), "in a pod without it no more comes in");
                    long afresh = pilot.payloadsOf(CrewCubesPayload.class).stream()
                            .filter(CrewCubesPayload::afresh)
                            .count();
                    expect(helper, afresh == 1, "and nothing starts over, it did %s times", afresh);
                    Charters.remove(
                            server, pilot.player().getUUID(), mate.player().getUUID());
                })
                .thenWaitUntil(() -> expect(
                        helper, view(pilot).at(dug(helper, 1)).isEmpty(), "who is removed takes it along there too"))
                .thenSucceed();
    }

    /** A mate layers below is told apart by their depth, which counts across every layer. */
    @GameTest(maxTicks = 400)
    public void aMateInAnotherLayerHasTheirDepth(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer pilot = player(helper, "layers-pilot", UUID.randomUUID());
        ServerLevel deep = TestLayers.level(server, 2);
        int y = TestLayers.worldY(2, 40);
        BlockPos spot = new BlockPos(9, y, 9);
        MockPlayer mate = MockPlayers.join(server, "layers-mate", deep, Vec3.atBottomCenterOf(spot));
        mate.player().setGameMode(GameType.CREATIVE);
        mate.player().getAbilities().flying = true;
        mate.player().setNoGravity(true);
        CharterId charter = TestCharters.found(helper, server, pilot.player());
        TestCharters.join(helper, server, charter, pilot.player(), mate.player());
        ScannerPods.boardWithMap(helper, pilot.player(), true);
        pilot.send(new ExploredViewPayload(true));
        helper.startSequence()
                .thenWaitUntil(() -> {
                    List<Place> expected = List.of(new Place("layers-mate", 9, Depth.of(deep, y), 9));
                    expect(helper, places(pilot).equals(expected), "expected %s, got %s", expected, places(pilot));
                })
                .thenExecute(mate::leave)
                .thenSucceed();
    }

    /** With the part but no charter there is no crew: nothing of anybody's is sent, and the map is whole. */
    @GameTest(maxTicks = 200)
    public void aPlayerOnNoCharterSeesTheirOwnMapAlone(GameTestHelper helper) {
        MockPlayer pilot = player(helper, "loner-pilot", UUID.randomUUID());
        MockPlayer stranger = player(helper, "loner-stranger", UUID.randomUUID());
        ScannerPods.boardWithMap(helper, pilot.player(), true);
        Charters.leave(helper.getLevel().getServer(), pilot.player().getUUID());
        helper.startSequence()
                .thenWaitUntil(
                        () -> expect(helper, isRead(helper, pilot) && isRead(helper, stranger), "both maps are read"))
                .thenExecute(() -> {
                    ExploredProbe.dug(pilot.player(), List.of(dug(helper, 1)));
                    ExploredProbe.dug(stranger.player(), List.of(dug(helper, 2)));
                    pilot.send(new ExploredViewPayload(true));
                })
                .thenWaitUntil(() -> {
                    List<ExploredCubesPayload> own = pilot.payloadsOf(ExploredCubesPayload.class);
                    expect(
                            helper,
                            own.stream()
                                    .flatMap(payload -> payload.cubes().stream())
                                    .anyMatch(cube -> cube.section() == SectionPos.asLong(dug(helper, 1))),
                            "their own ground arrives");
                    expect(helper, own.stream().anyMatch(payload -> !payload.more()), "and all of it");
                    expect(helper, view(pilot).whole(), "with nothing of a crew's still to come");
                })
                .thenIdle(40)
                .thenExecute(() -> expect(
                        helper, view(pilot).cubes().isEmpty() && places(pilot).isEmpty(), "nothing of anybody's"))
                .thenSucceed();
    }
}
