package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.handbook.SpecSheets;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.layer.HandBreak;
import io.github.pkeppeler.deepcharter.layer.HandRefusal;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.ZoneLook;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.ChargeSite;
import io.github.pkeppeler.deepcharter.pod.HardRock;
import io.github.pkeppeler.deepcharter.pod.HardRockTuning;
import io.github.pkeppeler.deepcharter.pod.HotRock;
import io.github.pkeppeler.deepcharter.pod.HotRockTuning;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.TestHotRock;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for hornfels (#2563, ADR 0289): a drill under tier 5 cuts it seven times as slowly and every other
 * rock as before, the crew is told while it does and once each in full, and a charge of any kind opens one slab of it.
 */
public class HardRockTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int Z = 33600;
    private static final int X = 33600;
    /** Blocks between two rooms, and from a room's middle to its sides. */
    private static final int STEP = 32;

    private static final int ROOM = 6;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    private static final int BED = 7;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 1500;
    private static final String BAR = "deepcharter.pod.drill.hard_rock";
    private static final String FIRST = "deepcharter.pod.drill.hard_rock_first";

    /**
     * In layer 5 the hand is refused, and the readout of hornfels still says what does cut it, where siltstone's says
     * why the hand does not. A swing at hornfels says that too.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void aSurvivorOnFootReadsWhatCutsHornfels(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = TestLayers.inLook(ZoneLook.SWITCHBOARD).offset(X, 0, Z);
        MockPlayer person = MockPlayers.join(helper, "hard-rock-foot");
        person.player().setGameMode(GameType.SURVIVAL);
        person.player().setPermanentlyInvulnerable(true);
        person.teleportTo(level, Vec3.atBottomCenterOf(at.above()), 0f, 0f);
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(level, at.getX(), at.getZ(), at.getX(), at.getZ()),
                () -> helper.startSequence()
                        .thenExecute(() -> {
                            for (Block rock : List.of(LayerBlocks.SILTSTONE, LayerBlocks.HORNFELS)) {
                                level.setBlock(at, rock.defaultBlockState(), Block.UPDATE_CLIENTS);
                                expect(
                                        helper,
                                        HandBreak.refuses(person.player(), level, at, level.getBlockState(at)),
                                        "a bare hand breaks %s in layer 5",
                                        rock);
                                String hint = rock == LayerBlocks.HORNFELS
                                        ? "hint.deepcharter.hard_rock"
                                        : HandRefusal.TOO_HARD.hint();
                                Optional<Component> said = BlockReadouts.SHARED
                                        .readout(level.getBlockState(at), level, at, person.player())
                                        .orElseThrow()
                                        .hint();
                                expect(
                                        helper,
                                        said.filter(line -> is(line, hint)).isPresent(),
                                        "the readout of %s says %s",
                                        rock,
                                        said);
                            }
                            AttackBlockCallback.EVENT
                                    .invoker()
                                    .interact(person.player(), level, InteractionHand.MAIN_HAND, at, Direction.UP);
                        })
                        // A mock reads its chat a tick late.
                        .thenIdle(3)
                        .thenExecute(() -> expect(
                                helper,
                                person.chatMessages().stream().anyMatch(line -> is(line, HandRefusal.TOO_HARD.chat())),
                                "a swing at hornfels says nothing: %s",
                                person.chatMessages()))
                        .thenSucceed());
    }

    /** The rule itself: the rock, under the tier. */
    @GameTest
    public void onlyTheRockOfLayersFiveAndSixIsHardAndOnlyUnderItsTier(GameTestHelper helper) {
        int slower = HardRockTuning.DEFAULT.slower();
        Map<Block, Integer> asks = Map.of(LayerBlocks.HORNFELS, 5, LayerBlocks.SCORIA, 4);
        expect(helper, slower == 7, "hard rock is %s times as slow", slower);
        for (int drill = 0; drill <= 6; drill++) {
            for (Map.Entry<Block, Integer> asked : asks.entrySet()) {
                Block hard = asked.getKey();
                int times = HardRock.slows(hard.defaultBlockState(), drill);
                expect(
                        helper,
                        times == (drill < asked.getValue() ? slower : 1),
                        "a tier %s drill is slowed %s times by %s",
                        drill,
                        times,
                        hard);
            }
            for (Block other : List.of(
                    LayerBlocks.SILTSTONE,
                    LayerBlocks.CHALCEDONY,
                    LayerBlocks.LATTICE_CRYSTAL,
                    HazardBlocks.COMPANY_ROCK,
                    OreBlocks.of(OreType.RUBY))) {
                expect(
                        helper,
                        HardRock.slows(other.defaultBlockState(), drill) == 1,
                        "a tier %s drill is slowed by %s",
                        drill,
                        other);
            }
        }
        helper.succeed();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWeakDrillCutsHornfelsSlowlyAndSaysSo(GameTestHelper helper) {
        bore(helper, 0, PodRegistry.PROSPECTOR, 0, LayerBlocks.HORNFELS, true);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theSameDrillCutsSiltstoneAsBefore(GameTestHelper helper) {
        bore(helper, 1, PodRegistry.PROSPECTOR, 0, LayerBlocks.SILTSTONE, false);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theSameDrillCutsCrystalAsBefore(GameTestHelper helper) {
        bore(helper, 2, PodRegistry.PROSPECTOR, 0, LayerBlocks.LATTICE_CRYSTAL, false);
    }

    /** The Hauler is the pod that takes a tier 5 drill, and with it hornfels is ordinary rock and nothing is said. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aTierFiveDrillCutsHornfelsAsAnyRock(GameTestHelper helper) {
        bore(helper, 6, PodRegistry.HAULER, HardRockTuning.DEFAULT.drillTier(), LayerBlocks.HORNFELS, false);
    }

    /** Scoria is hot: each slab of it costs the hull, and each of the crew reads why once (#2717, ADR 0311). */
    @GameTest(maxTicks = MAX_TICKS)
    public void eachSlabOfScoriaCostsHullAndSaysSo(GameTestHelper helper) {
        bore(helper, 8, PodRegistry.HAULER, HardRockTuning.DEFAULT.scoriaTier(), LayerBlocks.SCORIA, false);
    }

    /**
     * Hot rock takes the last of a hull, as the breach crust does: a pod with two and a half slabs left is told at each
     * of the next two how much is left and what to do, and the third makes a wreck of it.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void hotRockWarnsAndThenTakesTheLastOfAHull(GameTestHelper helper) {
        boreToTheLast(helper, 9, 2.5f, 3);
    }

    /** A hull that does not outlast the first slab is warned while the drill is in it, before it has paid for any. */
    @GameTest(maxTicks = MAX_TICKS)
    public void hotRockWarnsBeforeTheFirstSlabThatWrecks(GameTestHelper helper) {
        boreToTheLast(helper, 10, 0.9f, 1);
    }

    /**
     * A drill too weak for scoria, on a hull with a few slabs left: the hard-rock line would lie over the one that says
     * to fly out, so it keeps quiet (#2804).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void theHardRockLineKeepsQuietWhileTheHullIsLowInHotRock(GameTestHelper helper) {
        intoASlab(helper, 11, 3.5f, true, "deepcharter.pod.drill.hot_rock_low");
    }

    /**
     * On the first slab of hot rock no slab has said the hull is low: it is said where the hard-rock line would be, so
     * the pilot does not read nothing through the slowest slab (#2804).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aLowHullIsSaidOnTheFirstSlabOfHotRock(GameTestHelper helper) {
        intoASlab(helper, 13, 3.5f, false, "deepcharter.pod.drill.hot_rock_low");
    }

    /** With hull to spare the hard-rock line comes as each slab begins. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theHardRockLineStillComesWithHullToSpare(GameTestHelper helper) {
        intoASlab(helper, 12, 10f, true, "deepcharter.pod.drill.hard_rock");
    }

    /**
     * A pilot bores scoria with a drill a tier short and a hull of {@code slabs} slabs: into the first slab, or with
     * {@code second} through it and on into the next. The last line on the bar then is {@code key}.
     */
    private static void intoASlab(GameTestHelper helper, int room, float slabs, boolean second, String key) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + room * STEP, FLOOR, Z);
        MockPlayer pilot = MockPlayers.join(helper, "hot-rock-next-" + room);
        pilot.teleportTo(level, Vec3.atBottomCenterOf(feet), 0f, 0f);
        pilot.player().setPermanentlyInvulnerable(true);
        PodEntity[] pod = {null};
        float[] full = {0};
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            room(level, feet, LayerBlocks.SCORIA);
            pod[0] = TestEntities.create(PodRegistry.HAULER, level);
            pod[0].setPos(Vec3.atLowerCornerOf(feet));
            fitDrill(level, pod[0], HardRockTuning.DEFAULT.scoriaTier() - 1);
            full[0] = slabs * HotRock.hullPerSlab(pod[0], LayerBlocks.SCORIA.defaultBlockState());
            pod[0].setHull(full[0]);
            level.addFreshEntity(pod[0]);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not board");
        });
        // Past the tick of a slab at which the line on hard rock is said.
        int[] into = {0};
        TestTicks.each(helper, () -> {
            if (pod[0] == null) {
                return;
            }
            pod[0].setFuel(100f);
            pilot.setInput(Inputs.SPRINT);
            if ((second && pod[0].hull() >= full[0]) || ++into[0] < (second ? 20 : 40)) {
                return;
            }
            List<Component> lines = pilot.actionBarMessages();
            expect(helper, !lines.isEmpty() && is(lines.getLast(), key), "the bar should end on %s: %s", key, lines);
            pod[0].discard();
            helper.succeed();
        });
    }

    /** A pilot bores scoria from a hull of {@code slabs} slabs until the pod is a wreck, at slab {@code last}. */
    private static void boreToTheLast(GameTestHelper helper, int room, float slabs, int last) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + room * STEP, FLOOR, Z);
        MockPlayer pilot = MockPlayers.join(helper, "hot-rock-last-" + room);
        pilot.teleportTo(level, Vec3.atBottomCenterOf(feet), 0f, 0f);
        pilot.player().setPermanentlyInvulnerable(true);
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            room(level, feet, LayerBlocks.SCORIA);
            pod[0] = TestEntities.create(PodRegistry.HAULER, level);
            pod[0].setPos(Vec3.atLowerCornerOf(feet));
            fitDrill(level, pod[0], HardRockTuning.DEFAULT.scoriaTier());
            pod[0].setHull(slabs * HotRock.hullPerSlab(pod[0], LayerBlocks.SCORIA.defaultBlockState()));
            level.addFreshEntity(pod[0]);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not board");
        });
        int[] done = {0};
        TestTicks.each(helper, () -> {
            if (pod[0] == null) {
                return;
            }
            if (pod[0].hull() > 0f) {
                pod[0].setFuel(100f);
                pilot.setInput(Inputs.SPRINT);
                return;
            }
            // A mock reads its lines a tick late.
            if (done[0]++ < 3) {
                return;
            }
            // After each slab but the last, and several times in the last, from its first tick on.
            List<Component> warned = pilot.actionBarMessages().stream()
                    .filter(line -> is(line, "deepcharter.pod.drill.hot_rock_low"))
                    .toList();
            expect(helper, warned.size() >= last + 1, "warned %s times: %s", warned, pilot.actionBarMessages());
            expect(
                    helper,
                    warned.getLast().getContents() instanceof TranslatableContents text
                            && (int) text.getArgs()[1] <= (int) text.getArgs()[0],
                    "nobody was warned in the last slab: %s",
                    warned);
            expect(helper, Wrecks.isWreck(pod[0]), "a pod with no hull left is no wreck");
            expect(helper, level.getBlockState(feet.below(last)).isAir(), "slab %s still stands", last);
            pod[0].discard();
            helper.succeed();
        });
    }

    /**
     * The line on what hot rock costs says what cuts it: a better radiator, now and then; the pod that takes one, for a
     * pod whose chassis does not; and nothing for one that has the best. The last two read it once a dive. The first
     * slab of all has the long line in chat, and the bar does not say it again.
     */
    @GameTest
    public void theHotRockLineSaysOnlyWhatThePilotCanDo(GameTestHelper helper) {
        record Case(EntityType<PodEntity> type, int radiator, String key, int times) {}
        HotRockTuning tuning = HotRockTuning.DEFAULT;
        BlockState scoria = LayerBlocks.SCORIA.defaultBlockState();
        ServerLevel level = helper.getLevel();
        for (Case each : List.of(
                new Case(PodRegistry.HAULER, 0, "", 2),
                new Case(PodRegistry.HAULER, 4, "", 2),
                new Case(PodRegistry.HAULER, 5, ".best", 0),
                new Case(PodRegistry.BADGER, 3, "", 2),
                new Case(PodRegistry.BADGER, 4, ".never_fits", 0))) {
            MockPlayer pilot = MockPlayers.join(
                    helper, "hot-line-" + each.radiator() + each.key().length());
            PodEntity pod = parked(helper, each.type());
            if (each.radiator() > 0) {
                ScannerPods.fit(level.getServer(), pilot.player(), pod, ComponentTrack.RADIATOR, each.radiator());
            }
            expect(helper, pilot.player().startRiding(pod, true, false), "the pilot could not board");
            // Slabs over two whole spells of the line, and the first of a third.
            for (int tick = 0; tick <= 2 * tuning.tellTicks(); tick += tuning.tellTicks() / 4) {
                boreAt(pod, scoria, 10_000 + tick);
            }
            pilot.readSent();
            String key = "deepcharter.pod.drill.hot_rock" + each.key();
            long told = pilot.actionBarMessages().stream()
                    .filter(line -> is(line, key))
                    .count();
            expect(helper, told == each.times(), "%s read %s times: %s", key, told, pilot.actionBarMessages());
            expect(
                    helper,
                    pilot.chatMessages().stream()
                            .anyMatch(line -> is(line, "deepcharter.pod.drill.hot_rock_first" + each.key())),
                    "the first slab was told of as %s",
                    pilot.chatMessages());
            boreAt(pod, scoria, 10_000 + 2 * tuning.tellTicks() + tuning.diveTicks());
            pilot.readSent();
            long nextDive = pilot.actionBarMessages().stream()
                    .filter(line -> is(line, key))
                    .count();
            expect(helper, nextDive == each.times() + 1, "the next dive read %s in all", nextDive);
            pod.discard();
        }
        helper.succeed();
    }

    /** A slab of hot rock is a hazard met, which opens the handbook's pages on staying safe. */
    @GameTest
    public void aSlabOfHotRockIsAHazardMet(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        MockPlayer rider = MockPlayers.join(helper, "hot-hazard");
        HandbookChaptersOneToFiveTest.foundCharter(helper, server, rider);
        PodEntity pod = parked(helper, PodRegistry.HAULER);
        expect(helper, rider.player().startRiding(pod, true, false), "the rider could not board");
        Identifier met = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/met/hazard");
        HandbookTriggers.pollMet(server, rider.player());
        expect(
                helper,
                !HandbookProgress.completedFor(server, rider.player().getUUID()).contains(met),
                "met too soon");
        TestHotRock.bored(pod, LayerBlocks.SCORIA.defaultBlockState());
        HandbookTriggers.pollMet(server, rider.player());
        expect(
                helper,
                HandbookProgress.completedFor(server, rider.player().getUUID()).contains(met),
                "a slab of hot rock is no hazard to the handbook");
        pod.discard();
        helper.succeed();
    }

    /** Scoria's spec sheet types the drill tier it asks for: this holds it to the tuning. */
    @GameTest
    public void scoriasSheetNamesTheDrillItAsksFor(GameTestHelper helper) {
        String blurb = SpecSheets.of(LayerBlocks.SCORIA.asItem()).blurb().getString();
        expect(
                helper,
                blurb.endsWith("Drill tier " + HardRockTuning.DEFAULT.scoriaTier() + "."),
                "scoria's sheet reads: %s",
                blurb);
        helper.succeed();
    }

    /** A pod of {@code type} in the test's own space. */
    private static PodEntity parked(GameTestHelper helper, EntityType<PodEntity> type) {
        PodEntity pod = TestEntities.create(type, helper.getLevel());
        pod.setPos(helper.absoluteVec(new Vec3(3, 2, 3)));
        helper.getLevel().addFreshEntity(pod);
        return pod;
    }

    /** A drill of {@code tier} in {@code pod}; a part counts only on a pod of its own charter. */
    private static void fitDrill(ServerLevel level, PodEntity pod, int tier) {
        CharterId charter = new CharterId(new UUID(0, 2717));
        PodComponents.register(pod, charter);
        PodComponents.install(pod, ComponentItems.mint(level.getServer(), ComponentTrack.DRILL, tier, charter));
    }

    private static void boreAt(PodEntity pod, BlockState rock, int tick) {
        pod.tickCount = tick;
        pod.setHull(pod.maxHull());
        TestHotRock.bored(pod, rock);
    }

    /** A pilot whose own pod takes the drill the rock asks for reads of that pod, and any other of the smallest. */
    @GameTest
    public void theHardRockLineNamesThePilotsOwnPodWhenItTakesTheDrill(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MockPlayer pilot = MockPlayers.join(helper, "hard-line");
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        for (EntityType<PodEntity> type : List.of(PodRegistry.HAULER, PodRegistry.BADGER, PodRegistry.PROSPECTOR)) {
            PodEntity pod = parked(helper, type);
            expect(helper, pilot.player().startRiding(pod, true, false), "the pilot could not board");
            Component hint = BlockReadouts.SHARED
                    .readout(LayerBlocks.SCORIA.defaultBlockState(), level, at, pilot.player())
                    .orElseThrow()
                    .hint()
                    .orElseThrow();
            String named = type == PodRegistry.HAULER ? "Hauler" : "Badger";
            expect(helper, hint.getString().contains(named), "in a %s they read: %s", type, hint.getString());
            pod.discard();
        }
        helper.succeed();
    }

    /**
     * Two rows down in {@code type} with a drill of tier {@code drill} and a crew of two aboard: the time of the
     * second, and what each of them was told.
     */
    private static void bore(
            GameTestHelper helper, int room, EntityType<PodEntity> type, int drill, Block rock, boolean hard) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + room * STEP, FLOOR, Z);
        MockPlayer pilot = MockPlayers.join(helper, "hard-rock-pilot-" + room);
        MockPlayer mate = MockPlayers.join(helper, "hard-rock-mate-" + room);
        for (MockPlayer player : List.of(pilot, mate)) {
            player.teleportTo(level, Vec3.atBottomCenterOf(feet), 0f, 0f);
            player.player().setPermanentlyInvulnerable(true);
        }
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            room(level, feet, rock);
            pod[0] = TestEntities.create(type, level);
            boolean evenBore = pod[0].chassis().boreWidth() % 2 == 0;
            pod[0].setPos(evenBore ? Vec3.atLowerCornerOf(feet) : Vec3.atBottomCenterOf(feet));
            if (drill > 0) {
                fitDrill(level, pod[0], drill);
            }
            pod[0].setHull(pod[0].maxHull());
            level.addFreshEntity(pod[0]);
            expect(
                    helper,
                    pilot.player().startRiding(pod[0]) && mate.player().startRiding(pod[0]),
                    "the crew could not board");
        });
        int[] rowAt = {0, 0, 0};
        int[] done = {0};
        TestTicks.each(helper, () -> {
            if (pod[0] == null || (rowAt[0] == 0 && !pod[0].onGround())) {
                return;
            }
            pod[0].setFuel(100f);
            pilot.setInput(Inputs.SPRINT);
            if (rowAt[0] == 0) {
                rowAt[0] = pod[0].tickCount;
            }
            for (int row = 1; row <= 2; row++) {
                if (rowAt[row] == 0 && level.getBlockState(feet.below(row)).isAir()) {
                    rowAt[row] = pod[0].tickCount;
                }
            }
            if (rowAt[2] == 0 || done[0]++ < 3) {
                return;
            }
            // Measured 316 ticks in hornfels and 49 in the others, the fall between two rows included.
            int took = rowAt[2] - rowAt[1];
            if (hard ? took < 250 || took > 400 : took > 60) {
                throw failure(helper, "a %s with drill %s took %s ticks for a row of %s", type, drill, took, rock);
            }
            // Once a slab, so that a warning keeps the bar for most of it, and not with the long line on the first.
            long bar = pilot.actionBarMessages().stream()
                    .filter(line -> is(line, BAR))
                    .count();
            expect(helper, bar == (hard ? 1 : 0), "two slabs, and the bar said %s", pilot.actionBarMessages());
            boolean hot = HotRock.is(rock.defaultBlockState());
            float lost = pod[0].maxHull() - pod[0].hull();
            float due = 2 * HotRock.hullPerSlab(pod[0], rock.defaultBlockState());
            expect(helper, Math.abs(lost - due) < 0.01f, "two slabs of %s cost %s hull, not %s", rock, lost, due);
            // Each slab that took hull is seen on the gauge and heard, and no other is.
            int cues = hot ? 2 : 0;
            expect(helper, pod[0].hotSlabs() == cues, "the gauge jumped %s times in %s", pod[0].hotSlabs(), rock);
            for (MockPlayer player : List.of(pilot, mate)) {
                Vec3 at = pod[0].position();
                long seared = player.soundsHeardAtPlaces().stream()
                        .filter(sound ->
                                sound.id().equals(DeepSound.POD_HOT_ROCK.event().location())
                                        && sound.at().distanceTo(at) < STEP / 2.0)
                        .count();
                expect(helper, seared == cues, "one of the crew heard %s of %s slabs of %s", seared, cues, rock);
                long why = player.chatMessages().stream()
                        .filter(line -> is(line, "deepcharter.pod.drill.hot_rock_first"))
                        .count();
                expect(helper, why == (hot ? 1 : 0), "one of the crew was told %s times that it is hot", why);
                long told = player.chatMessages().stream()
                        .filter(line -> is(line, FIRST))
                        .count();
                expect(helper, told == (hard ? 1 : 0), "one of the crew was told %s times", told);
                Optional<Component> hint = BlockReadouts.SHARED
                        .readout(rock.defaultBlockState(), level, feet.below(3), player.player())
                        .orElseThrow()
                        .hint();
                expect(
                        helper,
                        hint.filter(line -> is(line, "hint.deepcharter.hard_rock"))
                                        .isPresent()
                                == hard,
                        "the readout of %s from a seat says %s",
                        rock,
                        hint);
            }
            pod[0].discard();
            // On foot the crosshair reaches the rock, and the readout tells anybody.
            Optional<Component> onFoot = BlockReadouts.SHARED
                    .readout(rock.defaultBlockState(), level, feet.below(3), pilot.player())
                    .orElseThrow()
                    .hint();
            expect(
                    helper,
                    pilot.player().getVehicle() == null
                            && onFoot.filter(line -> is(line, "hint.deepcharter.hard_rock"))
                                            .isPresent()
                                    == HardRock.is(rock.defaultBlockState()),
                    "the readout of %s on foot says %s",
                    rock,
                    onFoot);
            helper.succeed();
        });
    }

    /**
     * A charge under a pod is refused for the drop it opens: one slab in hornfels, though the charge reaches further,
     * and its whole depth in siltstone.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeIsRefusedForTheDropThatOpens(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + 7 * STEP, FLOOR, Z);
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            room(level, feet, LayerBlocks.HORNFELS);
            pod[0] = TestEntities.create(PodRegistry.PROSPECTOR, level);
            pod[0].setPos(Vec3.atBottomCenterOf(feet));
            level.addFreshEntity(pod[0]);
        });
        TestTicks.each(helper, () -> {
            if (pod[0] == null || !pod[0].onGround()) {
                return;
            }
            RepairTuning tuning = RepairTuning.DEFAULT;
            for (Block rock : List.of(LayerBlocks.HORNFELS, LayerBlocks.SILTSTONE)) {
                fill(level, feet.offset(-ROOM, -BED, -ROOM), feet.offset(ROOM, -1, ROOM), rock);
                level.setBlock(feet.below(), HazardBlocks.COMPANY_ROCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                pod[0].setHull(1f);
                Component refused = PodCharge.set(pod[0], tuning, PodCharge.Kind.BLASTING)
                        .orElseThrow(() -> failure(helper, "a pod with one point of hull may set a charge"));
                int rows = rock == LayerBlocks.HORNFELS ? 1 : tuning.chargeDepth();
                String cost = String.format(Locale.ROOT, "%.1f", PodCharge.wreckingHull(pod[0], tuning, rows));
                expect(
                        helper,
                        refused.getContents() instanceof TranslatableContents text && text.getArgs()[0].equals(cost),
                        "in %s the refusal should count %s rows, %s hull: %s",
                        rock,
                        rows,
                        cost,
                        refused);
            }
            float one = PodCharge.wreckingHull(pod[0], tuning, 1);
            float all = PodCharge.wreckingHull(pod[0], tuning, tuning.chargeDepth());
            expect(helper, one < all, "one row costs %s and the whole depth %s: nothing is told apart", one, all);
            pod[0].discard();
            helper.succeed();
        });
    }

    private static boolean is(Component line, String key) {
        return line.getContents() instanceof TranslatableContents text
                && text.getKey().equals(key);
    }

    private static void room(ServerLevel level, BlockPos feet, Block bed) {
        RoomCarver.carve(level, feet.offset(-ROOM, -BED, -ROOM), feet.offset(ROOM, -1, ROOM), bed.defaultBlockState());
        RoomCarver.carve(
                level, feet.offset(-ROOM, 0, -ROOM), feet.offset(ROOM, 6, ROOM), Blocks.AIR.defaultBlockState());
    }

    /** Each charge against a wall of hornfels three slabs thick opens one, and in siltstone all that it reaches. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeAgainstAWallOpensOneSlabOfHornfels(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + 3 * STEP, FLOOR, Z);
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            RepairTuning tuning = RepairTuning.DEFAULT;
            BlockPos struck = feet.offset(1, 2, 0);
            for (PodCharge.Kind kind : List.of(PodCharge.Kind.BLASTING, PodCharge.Kind.CUBE)) {
                for (int reach : kind == PodCharge.Kind.CUBE
                        ? List.of(tuning.dynamiteRadius(), tuning.plasticRadius())
                        : List.of(tuning.chargeSideDepth(), 3)) {
                    ChargeSite site = kind == PodCharge.Kind.CUBE
                            ? ChargeSite.cube(struck.west(), reach)
                            : ChargeSite.onFace(struck, Direction.WEST, 0, 1, reach);
                    for (Block rock : List.of(LayerBlocks.HORNFELS, LayerBlocks.SILTSTONE)) {
                        room(level, feet, Blocks.STONE);
                        fill(level, feet.offset(1, 0, -3), feet.offset(3, 5, 3), rock);
                        blast(level, kind, site);
                        int opened = opened(level, struck);
                        int expected = rock == LayerBlocks.HORNFELS ? 1 : Math.min(3, reach);
                        expect(
                                helper,
                                opened == expected,
                                "a %s of reach %s opens %s slabs of %s, not %s",
                                kind,
                                reach,
                                opened,
                                rock,
                                expected);
                    }
                }
            }
            helper.succeed();
        });
    }

    /** Slabs of the wall gone behind the struck cell, none of them past one that stands. */
    private static int opened(ServerLevel level, BlockPos struck) {
        int slabs = 0;
        while (slabs < 3 && level.getBlockState(struck.east(slabs)).isAir()) {
            slabs++;
        }
        return slabs;
    }

    /** Densestone in hornfels still goes, however deep in the blast, and the hornfels round it stays. */
    @GameTest(maxTicks = MAX_TICKS)
    public void densestoneInHornfelsStillGoes(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + 4 * STEP, FLOOR, Z);
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            room(level, feet, LayerBlocks.HORNFELS);
            BlockPos struck = feet.below();
            BlockPos deep = struck.below(3);
            level.setBlock(deep, HazardBlocks.COMPANY_ROCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            ChargeSite site = ChargeSite.onFace(struck, Direction.UP, 0, 1, RepairTuning.DEFAULT.chargeDepth());
            blast(level, PodCharge.Kind.BLASTING, site);
            expect(helper, level.getBlockState(struck).isAir(), "the first slab still stands");
            expect(helper, level.getBlockState(deep).isAir(), "the Densestone in the fourth row still stands");
            for (int row = 1; row <= 2; row++) {
                expect(
                        helper,
                        level.getBlockState(struck.below(row)).is(LayerBlocks.HORNFELS),
                        "the blast went %s rows into hornfels",
                        row + 1);
            }
            helper.succeed();
        });
    }

    /** A stick used from the seat opens the slab under the pod and none under that. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aStickFromTheSeatOpensOneSlab(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos feet = new BlockPos(X + 5 * STEP, FLOOR, Z);
        MockPlayer pilot = MockPlayers.join(helper, "hard-rock-stick");
        pilot.teleportTo(level, Vec3.atBottomCenterOf(feet), 0f, 0f);
        pilot.player().setPermanentlyInvulnerable(true);
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            room(level, feet, LayerBlocks.HORNFELS);
            pilot.player().setGameMode(GameType.SURVIVAL);
            pod[0] = TestEntities.create(PodRegistry.BADGER, level);
            pod[0].setPos(new Vec3(feet.getX(), feet.getY(), feet.getZ()));
            level.addFreshEntity(pod[0]);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not board");
        });
        TestTicks.each(helper, () -> {
            if (pod[0] == null || !pod[0].onGround()) {
                return;
            }
            expect(
                    helper,
                    ChargeUse.use(pilot.player(), Consumable.PLASTIC_EXPLOSIVES).consumesAction(),
                    "the stick was refused: %s",
                    pilot.actionBarMessages());
            for (BlockPos under : BlockPos.betweenClosed(feet.offset(-2, -1, -2), feet.offset(1, -1, 1))) {
                expect(helper, level.getBlockState(under).isAir(), "%s stands under the pod", under.toShortString());
                expect(
                        helper,
                        level.getBlockState(under.below()).is(LayerBlocks.HORNFELS),
                        "the stick opened a second slab at %s",
                        under.below().toShortString());
            }
            pod[0].discard();
            helper.succeed();
        });
    }

    private static void fill(ServerLevel level, BlockPos a, BlockPos b, Block block) {
        RoomCarver.carve(level, a, b, block.defaultBlockState());
    }

    private static void blast(ServerLevel level, PodCharge.Kind kind, ChargeSite site) {
        PodCharge.burn(
                level, PodCharge.fuse(kind, site, 0, RepairTuning.DEFAULT, Optional.empty()), (pod, damage) -> 0f);
    }
}
