package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Tally;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryDraw;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryTuning;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.layer.AuthorisedArea;
import io.github.pkeppeler.deepcharter.layer.CaveIns;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLavaWatch;
import io.github.pkeppeler.deepcharter.pod.PodLavaWatchTuning;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTroubles;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.test.support.balance.Dive;
import io.github.pkeppeler.deepcharter.test.support.balance.Dives;
import io.github.pkeppeler.deepcharter.test.support.balance.Hazards;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for what brings a Recovery unit (#930): the zones below the authorised area and no other, act 3, the
 * pauses, the caps and the Tallies that call one. Each test asks with the zone's name.
 */
public class RecoveryDrawTest {
    private static final Identifier FIRST_NOTICE = Identifier.fromNamespaceAndPath("deepcharter", "t35");
    private static final RecoveryTuning.Draw DRAW = RecoveryTuning.DEFAULT.draw();
    private static final Identifier ARTERIES = Identifier.fromNamespaceAndPath("deepcharter", "arteries");
    private static final int LONGEST = 2_700;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + LONGEST + 100;
    private static final int SLOT_X = 61008;
    private static final int SLOT_Z = 61136;
    private static final int SLOT_STEP = 64;
    private static final int BED = TestLayers.worldY(TestLayers.SURFACE, 100);
    private static final int ROWS = 48;
    /** Ticks a pod takes to stand still on its floor. */
    private static final int SETTLED = 20;

    /** The pods that are in a trouble of these tests' own. */
    private static final Set<PodEntity> TROUBLED = Collections.newSetFromMap(new WeakHashMap<>());

    static {
        PodTroubles.register(TROUBLED::contains);
    }

    /** One crew's pod with ore at the bottom of a shaft, in act 3. */
    private static final class Crew {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final BlockPos low;
        private final MockPlayer pilot;
        private final PodEntity pod;
        private final CharterId charter;
        private final List<Entity> others = new ArrayList<>();
        private final long from;

        private Crew(GameTestHelper helper, int slot) {
            this.helper = helper;
            level = helper.getLevel();
            low = new BlockPos(SLOT_X + slot * SLOT_STEP + 6, BED, SLOT_Z + 6);
            from = helper.getTick();
            for (BlockPos cell : BlockPos.betweenClosed(low.offset(-2, -2, -2), low.offset(5, ROWS - 1, 5))) {
                int x = cell.getX() - low.getX();
                int z = cell.getZ() - low.getZ();
                boolean open = cell.getY() >= low.getY() && x >= 0 && x < 4 && z >= 0 && z < 4;
                // room-carver: a block of stone of its own in the overworld's air, not layer rock
                level.setBlock(cell, (open ? Blocks.AIR : Blocks.STONE).defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            pilot = person("DrawPilot" + slot);
            charter = TestCharters.found(helper, level.getServer(), pilot.player());
            pod = pod(1);
            expect(helper, pilot.player().startRiding(pod), "the pilot boards");
        }

        MockPlayer person(String name) {
            MockPlayer person = MockPlayers.join(helper, name);
            person.player().setGameMode(GameType.SURVIVAL);
            person.teleportTo(level, Vec3.atBottomCenterOf(low.offset(3, 0, 3)), 0f, 0f);
            return person;
        }

        PodEntity pod(int x) {
            return pod(PodRegistry.POD, x, 0);
        }

        PodEntity pod(EntityType<PodEntity> chassis, double x, int up) {
            PodEntity made = TestEntities.create(chassis, level);
            made.setPos(Vec3.atLowerCornerOf(low).add(x, up, chassis == PodRegistry.POD ? 1 : 2));
            PodComponents.register(made, charter);
            level.addFreshEntity(made);
            made.cargo().tryAdd(made, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            others.add(made);
            return made;
        }

        void actThree() {
            TransmissionData.get(level.getServer()).fire(charter, TransmissionCatalog.require(FIRST_NOTICE));
        }

        int age() {
            return (int) (helper.getTick() - from);
        }

        Optional<RecoveryUnit> look(Entity body, double roll) {
            return RecoveryDraw.look(level, body, ARTERIES, roll);
        }

        void comes(Entity body) {
            Optional<RecoveryUnit> unit = look(body, 0);
            expect(
                    helper,
                    unit.isPresent(),
                    "one should come, but %s, %s",
                    body instanceof PodEntity asked ? RecoveryUnits.refusal(level, asked) : "on foot",
                    RecoveryDraw.pauseOf(level, body));
            unit.ifPresent(RecoveryUnit::discard);
        }

        void waits(Entity body, RecoveryDraw.Pause why) {
            Optional<RecoveryDraw.Pause> found = RecoveryDraw.pauseOf(level, body);
            expect(helper, found.equals(Optional.of(why)), "it should be %s, it is %s", why, found);
            expect(helper, look(body, 0).isEmpty(), "none comes: %s", why);
        }

        void lid(int up, Block block) {
            for (BlockPos cell : BlockPos.betweenClosed(low.above(up), low.offset(3, up, 3))) {
                // room-carver: a lid in this test's own shaft
                level.setBlock(cell, block.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        boolean told(String key) {
            return pilot.actionBarMessages().stream()
                    .anyMatch(line -> line.getContents() instanceof TranslatableContents said
                            && said.getKey().equals("creature.deepcharter." + key));
        }

        void clear() {
            others.forEach(Entity::ejectPassengers);
            others.forEach(Entity::discard);
        }
    }

    /** Runs {@code step} every tick once the pod stands, until it says that the test is over. */
    private static void run(GameTestHelper helper, int slot, Predicate<Crew> step) {
        Crew[] made = {null};
        boolean[] over = {false};
        TestTicks.each(helper, () -> {
            Crew crew = made[0];
            if (crew == null || over[0] || crew.age() < SETTLED) {
                return;
            }
            if (step.test(crew)) {
                over[0] = true;
                crew.clear();
                helper.succeed();
                return;
            }
            expect(helper, crew.age() < LONGEST, "over by now");
        });
        FarChunks.awaitEntityTicking(
                helper,
                helper.getLevel(),
                new BlockPos(SLOT_X + slot * SLOT_STEP + 6, BED, SLOT_Z + 6),
                () -> made[0] = new Crew(helper, slot));
    }

    /**
     * No zone that is authorised has a chance of one, whatever the crew has done, so nothing of this appears before
     * there is ground below the area.
     */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void noneComesAboveTheLine(GameTestHelper helper) {
        run(helper, 0, crew -> {
            crew.actThree();
            int asked = 0;
            for (int layer = 1; layer <= LayerChain.layerCount(TestLayers.level(helper, 1)); layer++) {
                ServerLevel level = TestLayers.level(helper, layer);
                for (int zone = 0; zone < Zones.count(layer); zone++) {
                    int y = Zones.span(TestLayers.band(level, layer), zone).low();
                    if (AuthorisedArea.metresPast(level, y) > 0) {
                        continue;
                    }
                    Identifier id = Zones.of(level, y).orElseThrow().id();
                    expect(
                            helper,
                            RecoveryDraw.look(crew.level, crew.pod, id, 0).isEmpty(),
                            "one comes in %s",
                            id);
                    asked++;
                }
            }
            expect(helper, asked >= 16, "only %s zones were asked", asked);
            crew.comes(crew.pod);
            return true;
        });
    }

    /** A trouble holds one off for a minute at most: a crew that lives with it is not spared for ever. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aTroubleKeepsOneAwayForAMinute(GameTestHelper helper) {
        int[] began = {-1};
        boolean[] left = {false};
        run(helper, 15, crew -> {
            if (left[0]) {
                return false;
            }
            if (began[0] < 0) {
                crew.actThree();
                TROUBLED.add(crew.pod);
                began[0] = crew.age();
            }
            boolean busy = RecoveryUnits.refusal(crew.level, crew.pod).equals(Optional.of(RecoveryUnits.Refusal.BUSY));
            int since = crew.age() - began[0];
            if (since < PodTroubles.MOST_TICKS - 2) {
                expect(helper, busy, "it counts no more after %s ticks", since);
                return false;
            }
            if (since < PodTroubles.MOST_TICKS + 2) {
                return false;
            }
            expect(helper, !busy, "it still counts after %s ticks", since);
            crew.comes(crew.pod);
            // Gone for a moment it is the same trouble; gone for long enough, a new one.
            TROUBLED.remove(crew.pod);
            expect(helper, !PodTroubles.any(crew.pod), "it is over");
            TROUBLED.add(crew.pod);
            expect(helper, !PodTroubles.any(crew.pod), "a moment's break makes a new trouble of it");
            TROUBLED.remove(crew.pod);
            helper.runAfterDelay(PodTroubles.GONE_TICKS + 20, () -> {
                TROUBLED.add(crew.pod);
                expect(helper, PodTroubles.any(crew.pod), "it has begun anew");
                TROUBLED.remove(crew.pod);
                crew.clear();
                helper.succeed();
            });
            left[0] = true;
            return false;
        });
    }

    /** A roof that is heard to come down over somebody on foot keeps one away. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aCaveInWarningKeepsOneAway(GameTestHelper helper) {
        run(helper, 16, crew -> {
            crew.actThree();
            crew.lid(4, Blocks.STONE);
            MockPlayer walker = crew.pilot;
            walker.player().stopRiding();
            walker.teleportTo(crew.level, Vec3.atBottomCenterOf(crew.low.offset(3, 0, 3)), 0f, 0f);
            walker.player().getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            expect(helper, RecoveryUnits.refusal(crew.level, walker.player()).isEmpty(), "nothing keeps one away");
            CaveIns.shake(crew.level, walker.player().blockPosition());
            Optional<RecoveryUnits.Refusal> found = RecoveryUnits.refusal(crew.level, walker.player());
            expect(helper, found.equals(Optional.of(RecoveryUnits.Refusal.BUSY)), "the roof creaks, it is %s", found);
            return true;
        });
    }

    /** None comes into the hall of an outpost. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void noneComesIntoAHall(GameTestHelper helper) {
        run(helper, 17, crew -> {
            crew.actThree();
            Outpost hall = new Outpost(crew.charter, 1, crew.level.dimension(), crew.pod.blockPosition());
            WorldData.with(
                    crew.level.getServer(),
                    OutpostData.TYPE,
                    SuitScenes.dataWith(hall),
                    () -> crew.waits(crew.pod, RecoveryDraw.Pause.OUTPOST));
            crew.comes(crew.pod);
            return true;
        });
    }

    /**
     * One look round: a pod has one chance however many ride in it, each walker one of their own. By the
     * Conduit a pod has a second, of a Tally that comes to watch it; none comes while a call could not be
     * answered, nor to a crew that has just broken one.
     */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void oneLookRoundEverybody(GameTestHelper helper) {
        run(helper, 18, crew -> {
            crew.actThree();
            crew.lid(ROWS - 1, Blocks.STONE);
            crew.pilot.player().stopRiding();
            PodEntity badger = crew.pod(PodRegistry.BADGER, 2, ROWS);
            MockPlayer mate = crew.person("DrawRider");
            MockPlayer walker = crew.person("DrawOnFoot");
            expect(helper, crew.pilot.player().startRiding(badger, true, false), "the pilot boards");
            expect(helper, mate.player().startRiding(badger, true, false), "the mate boards");
            List<ServerPlayer> people = List.of(crew.pilot.player(), mate.player(), walker.player());
            Optional<BlockPos> casing = Optional.of(badger.blockPosition());

            expect(helper, rolls(crew, people, Optional.empty(), 0.99) == 2, "one chance for the pod, one on foot");
            expect(helper, rolls(crew, people, casing, 0.99) == 3, "and one of a Tally by the Conduit");
            expect(helper, tallies(crew, badger).isEmpty(), "none comes on bad rolls");
            expect(
                    helper,
                    rolls(crew, people, Optional.of(badger.blockPosition().east(60)), 0.99) == 2,
                    "none away from the Conduit");

            spots(crew, casing);
            expect(helper, tallies(crew, badger).size() == 1, "a Tally comes to watch");
            Tally tally = tallies(crew, badger).getFirst();
            tally.hurtServer(crew.level, crew.level.damageSources().playerAttack(walker.player()), 1);
            expect(helper, !tally.isAlive(), "one blow breaks it");
            tally.discard();
            spots(crew, casing);
            expect(helper, tallies(crew, badger).isEmpty(), "no other comes so soon");
            return true;
        });
    }

    /** No Tally comes to watch a crew that has a pause: its call could not be answered. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void noTallyWatchesDuringAPause(GameTestHelper helper) {
        run(helper, 19, crew -> {
            crew.actThree();
            crew.lid(ROWS - 1, Blocks.STONE);
            crew.pilot.player().stopRiding();
            PodEntity badger = crew.pod(PodRegistry.BADGER, 2, ROWS);
            expect(helper, crew.pilot.player().startRiding(badger, true, false), "the pilot boards");
            crew.comes(badger);
            spots(crew, Optional.of(badger.blockPosition()));
            expect(helper, tallies(crew, badger).isEmpty(), "a Tally comes to watch for a call that would lapse");
            return true;
        });
    }

    /** Looks round {@code people} in the Arteries, each roll {@code roll}, and says how many there were. */
    private static int rolls(Crew crew, List<ServerPlayer> people, Optional<BlockPos> casing, double roll) {
        int[] rolls = {0};
        RecoveryDraw.lookAtAll(
                crew.level,
                people,
                body -> Optional.of(ARTERIES),
                () -> {
                    rolls[0]++;
                    return roll;
                },
                casing);
        return rolls[0];
    }

    /**
     * Many looks at the pilot's pod by the Conduit that bring no unit, and one Tally if one may come. A Tally
     * comes in the dark, and no lamp is near: light that is not worked out yet reads the same.
     */
    private static void spots(Crew crew, Optional<BlockPos> casing) {
        // It looks for a place at random and may find none, so one try says nothing.
        for (int tries = 0; tries < 40; tries++) {
            Iterator<Double> rolls = List.of(0.99, 0.0).iterator();
            RecoveryDraw.lookAtAll(
                    crew.level, List.of(crew.pilot.player()), body -> Optional.of(ARTERIES), rolls::next, casing);
            expect(crew.helper, !rolls.hasNext(), "both are rolled");
        }
    }

    private static List<Tally> tallies(Crew crew, PodEntity pod) {
        return crew.level.getEntities(
                CreatureRegistry.TALLY, pod.getBoundingBox().inflate(24), Tally::isAlive);
    }

    /** Each rate names a zone, once the layers below the line are there: a name nobody has would have no visits. */
    @GameTest
    public void eachRateNamesAZone(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        Set<String> names = new HashSet<>();
        for (int layer = 1; layer <= LayerChain.layerCount(level); layer++) {
            for (int zone = 0; zone < Zones.count(layer); zone++) {
                names.add(Zones.of(
                                level,
                                Zones.span(TestLayers.band(level, layer), zone).low())
                        .orElseThrow()
                        .id()
                        .getPath());
            }
        }
        expect(
                helper,
                LayerChain.layerCount(level) < 6
                        || names.containsAll(DRAW.minutes().keySet()),
                "%s are not all among %s",
                DRAW.minutes().keySet(),
                names);
        helper.succeed();
    }

    /** A layer that is a level of its own, reached by a command, has no line: the row asks there every frame. */
    @GameTest
    public void aLayerOfItsOwnHasNoLine(GameTestHelper helper) {
        for (int layer = 1; layer <= 2; layer++) {
            ServerLevel level = TestLayers.layerDimension(helper.getLevel().getServer(), layer);
            int low = level.getMinY(); // level-height: any place in the level and under it will do
            for (int y : new int[] {low - 50, low, low + 100}) {
                int past = AuthorisedArea.metresPast(level, y);
                expect(helper, past == 0, "%s past the line in %s", past, level.dimension());
            }
        }
        helper.succeed();
    }

    /**
     * The further below the line, the more visits a dive has: the minutes of a dive by the balance model, times the
     * share of it in which one could come, over the mean minutes until one does.
     */
    @GameTest
    public void aDiveHasMoreVisitsTheFurtherBelow(GameTestHelper helper) {
        Map<String, Dive> dives = Dives.byZone();
        double above = 0;
        for (String zone : List.of("cinder_crust", "arteries", "checkpoint")) {
            double minutes = Objects.requireNonNull(dives.get(zone), "a zone with no dive")
                            .seconds()
                    / 60;
            double visits = minutes
                    * Hazards.recoveryOpen(zone)
                    / Objects.requireNonNull(DRAW.minutes().get(zone), "a zone with no rate");
            expect(helper, visits > above, "a dive in %s has %s visits, one above it %s", zone, visits, above);
            above = visits;
        }
        helper.succeed();
    }

    /** A crew that the Chairman has not written to is left alone; then it is a matter of chance. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theyComeInActThreeAndByChance(GameTestHelper helper) {
        run(helper, 1, crew -> {
            crew.waits(crew.pod, RecoveryDraw.Pause.NOT_ACT_THREE);
            crew.actThree();
            double chance = DRAW.checkTicks() / (DRAW.minutes().getOrDefault("arteries", 1.0) * 1200);
            expect(helper, crew.look(crew.pod, chance * 1.01).isEmpty(), "one comes on a bad roll");
            Optional<RecoveryUnit> unit = crew.look(crew.pod, chance * 0.99);
            expect(helper, unit.isPresent(), "none comes on a good roll");
            unit.ifPresent(RecoveryUnit::discard);
            return true;
        });
    }

    /** The notice that begins act 3 leaves as long to read it as there is after a visit; then one may come. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theFirstNoticeLeavesTimeToReadIt(GameTestHelper helper) {
        run(helper, 21, crew -> {
            if (crew.age() == SETTLED) {
                Transmissions.fire(crew.level.getServer(), crew.charter, FIRST_NOTICE);
            }
            if (crew.age() >= SETTLED && crew.age() < SETTLED + DRAW.gapTicks() - 5) {
                crew.waits(crew.pod, RecoveryDraw.Pause.RESTS);
            }
            if (crew.age() < SETTLED + DRAW.gapTicks() + 5) {
                return false;
            }
            crew.comes(crew.pod);
            return true;
        });
    }

    /** After a visit neither pod of the charter has another for two minutes, counted from its end. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aCharterHasAPauseAfterAVisit(GameTestHelper helper) {
        int over = SETTLED + 100;
        RecoveryUnit[] unit = {null};
        PodEntity[] second = {null};
        run(helper, 2, crew -> {
            if (unit[0] == null) {
                crew.actThree();
                second[0] = crew.pod(3);
                MockPlayer mate = crew.person("DrawMate");
                TestCharters.join(helper, crew.level.getServer(), crew.charter, crew.pilot.player(), mate.player());
                expect(helper, mate.player().startRiding(second[0]), "the mate boards");
                unit[0] = crew.look(crew.pod, 0).orElseThrow();
                crew.waits(second[0], RecoveryDraw.Pause.RESTS);
            }
            if (crew.age() == over) {
                unit[0].discard();
            }
            if (crew.age() >= over && crew.age() < over + DRAW.gapTicks() - 5) {
                crew.waits(crew.pod, RecoveryDraw.Pause.RESTS);
                crew.waits(second[0], RecoveryDraw.Pause.RESTS);
            }
            if (crew.age() < over + DRAW.gapTicks() + 5) {
                return false;
            }
            crew.comes(second[0]);
            return true;
        });
    }

    /** A person who was visited on foot has a longer one, but only on foot. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aPersonHasALongerPauseAfterAVisitOnFoot(GameTestHelper helper) {
        run(helper, 3, crew -> {
            if (crew.age() == SETTLED) {
                crew.actThree();
                crew.pilot.player().stopRiding();
                crew.pilot.teleportTo(crew.level, Vec3.atBottomCenterOf(crew.low.offset(3, 0, 3)), 0f, 0f);
                crew.pilot.player().getInventory().add(OreRegistry.stack(OreType.IRONIUM));
                crew.comes(crew.pilot.player());
                crew.waits(crew.pilot.player(), RecoveryDraw.Pause.RESTS);
            }
            if (crew.age() < SETTLED + DRAW.gapTicks() + 5) {
                return false;
            }
            crew.waits(crew.pilot.player(), RecoveryDraw.Pause.RESTS);
            // The pod they get into is not spared by it.
            expect(helper, crew.pilot.player().startRiding(crew.pod), "they climb in");
            crew.comes(crew.pod);
            return true;
        });
    }

    /** Three at once in a level, and no more. It runs by itself, as those of other tests would count. */
    @GameTest(environment = "deepcharter-test:recovery_draw_alone", maxTicks = MAX_TICKS, skyAccess = true)
    public void aLevelHasThreeAtMost(GameTestHelper helper) {
        int crews = DRAW.mostInLevel() + 1;
        Crew[] made = new Crew[crews];
        boolean[] over = {false};
        TestTicks.each(helper, () -> {
            for (Crew crew : made) {
                if (crew == null || crew.age() < SETTLED || over[0]) {
                    return;
                }
            }
            over[0] = true;
            List<RecoveryUnit> units = new ArrayList<>();
            Optional<RecoveryDraw.Pause> last = Optional.empty();
            for (Crew crew : made) {
                crew.actThree();
                last = RecoveryDraw.pauseOf(crew.level, crew.pod);
                crew.look(crew.pod, 0).ifPresent(units::add);
            }
            units.forEach(RecoveryUnit::discard);
            expect(helper, units.size() == DRAW.mostInLevel(), "%s came", units.size());
            expect(helper, last.equals(Optional.of(RecoveryDraw.Pause.CROWDED)), "the last is kept off: %s", last);
            for (Crew crew : made) {
                crew.clear();
            }
            helper.succeed();
        });
        for (int i = 0; i < crews; i++) {
            int slot = 4 + i;
            int at = i;
            FarChunks.awaitEntityTicking(
                    helper,
                    helper.getLevel(),
                    new BlockPos(SLOT_X + slot * SLOT_STEP + 6, BED, SLOT_Z + 6),
                    () -> made[at] = new Crew(helper, slot));
        }
    }

    /** Somebody alone on foot is visited only where a way leads to their pod, or a crewmate is near. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aLonePersonNeedsAWayToTheirPod(GameTestHelper helper) {
        run(helper, 8, crew -> {
            crew.actThree();
            crew.lid(8, Blocks.STONE);
            MockPlayer walker = crew.pilot;
            walker.player().stopRiding();
            walker.teleportTo(crew.level, Vec3.atBottomCenterOf(crew.low.offset(1, 9, 1)), 0f, 0f);
            walker.player().getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            crew.waits(walker.player(), RecoveryDraw.Pause.ALONE);
            MockPlayer mate = crew.person("DrawHelper");
            crew.waits(walker.player(), RecoveryDraw.Pause.ALONE);
            TestCharters.join(helper, crew.level.getServer(), crew.charter, walker.player(), mate.player());
            expect(
                    helper,
                    RecoveryDraw.pauseOf(crew.level, walker.player()).isEmpty(),
                    "a crewmate of the same charter is help enough");
            mate.leave();
            crew.waits(walker.player(), RecoveryDraw.Pause.ALONE);
            crew.lid(8, Blocks.AIR);
            crew.comes(walker.player());
            return true;
        });
    }

    /** One trouble at a time: lava by the hull, or a limpet on the suit, keeps one away. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void anotherTroubleKeepsOneAway(GameTestHelper helper) {
        run(helper, 9, crew -> {
            crew.actThree();
            Versioned<PodLavaWatch.State> quiet = crew.pod.getAttachedOrCreate(PodLavaWatch.STATE);
            crew.pod.setAttached(PodLavaWatch.STATE, Versioned.of(new PodLavaWatch.State(3, false, 3, 0)));
            expect(
                    helper,
                    RecoveryUnits.refusal(crew.level, crew.pod).equals(Optional.of(RecoveryUnits.Refusal.BUSY)),
                    "lava comes at the pod");
            expect(helper, crew.look(crew.pod, 0).isEmpty(), "none comes beside it");
            crew.pod.setAttached(
                    PodLavaWatch.STATE,
                    Versioned.of(new PodLavaWatch.State(3, false, 3, PodLavaWatchTuning.DEFAULT.quietScans())));
            expect(
                    helper,
                    RecoveryUnits.refusal(crew.level, crew.pod).isEmpty(),
                    "a fall of lava that stays where it is is no trouble");
            crew.pod.setAttached(PodLavaWatch.STATE, quiet);
            MockPlayer walker = crew.person("DrawWalker");
            TestCharters.join(helper, crew.level.getServer(), crew.charter, crew.pilot.player(), walker.player());
            walker.player().getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            expect(helper, RecoveryUnits.refusal(crew.level, walker.player()).isEmpty(), "one may come to the walker");
            SuitLimpet.settle(walker.player());
            expect(
                    helper,
                    RecoveryUnits.refusal(crew.level, walker.player()).equals(Optional.of(RecoveryUnits.Refusal.HELD)),
                    "a limpet is on the suit");
            crew.comes(crew.pod);
            return true;
        });
    }

    /** A tank that would not last the climb home is trouble enough. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aLowTankKeepsOneAway(GameTestHelper helper) {
        run(helper, 10, crew -> {
            crew.actThree();
            ServerLevel deep = TestLayers.level(helper, 1);
            PodEntity low = TestEntities.create(PodRegistry.POD, deep);
            PodComponents.register(low, crew.charter);
            low.setPos(TestLayers.vec(1, 0, 10, 0));
            low.setFuel(100);
            Optional<RecoveryDraw.Pause> full = RecoveryDraw.pauseOf(deep, low);
            expect(helper, full.isEmpty(), "a full tank lasts, but %s", full);
            low.setFuel(2);
            Optional<RecoveryDraw.Pause> dry = RecoveryDraw.pauseOf(deep, low);
            expect(helper, dry.equals(Optional.of(RecoveryDraw.Pause.LOW_TANK)), "it should be LOW_TANK, is %s", dry);
            for (int ores = 0; ores < 14; ores++) {
                HoldLoads.add(low, OreRegistry.stack(OreType.EINSTEINIUM));
            }
            expect(helper, ReturnGauge.litresToClimb(low, 100).isEmpty(), "it is too heavy to climb");
            Optional<RecoveryDraw.Pause> heavy = RecoveryDraw.pauseOf(deep, low);
            expect(helper, heavy.isEmpty(), "too heavy is not short of fuel, but %s", heavy);
            return true;
        });
    }

    /** What a Tally at the pod does: {@code change} comes five seconds in. True when it has called by the end. */
    private static void watched(
            GameTestHelper helper, int slot, boolean calls, java.util.function.BiConsumer<Crew, Tally> change) {
        Tally[] tally = {null};
        run(helper, slot, crew -> {
            int since = crew.age() - SETTLED;
            if (since == 0) {
                crew.actThree();
                tally[0] = TestEntities.mob(CreatureRegistry.TALLY, crew.level);
                tally[0].setPos(crew.pod.position().add(0, 4, 0));
                crew.level.addFreshEntity(tally[0]);
                crew.others.add(tally[0]);
                tally[0].watch(crew.pod, crew.pod.blockPosition());
            }
            if (since == 100) {
                expect(helper, tally[0].isWatching(), "its eye is red while it watches");
                change.accept(crew, tally[0]);
            }
            // Only a call brings one on a roll this bad.
            Optional<RecoveryUnit> unit = crew.look(crew.pod, 0.999);
            unit.ifPresent(RecoveryUnit::discard);
            if (unit.isPresent()) {
                expect(helper, crew.pod.cargo().count(OreType.IRONIUM) == 1, "the Tally took nothing itself");
                expect(helper, calls, "a unit comes with no call");
                expect(helper, since >= DRAW.watchTicks(), "it calls after %s ticks", since);
                expect(helper, !tally[0].isWatching(), "its eye is amber once it has called");
                return true;
            }
            if (since < DRAW.watchTicks() + 160) {
                return false;
            }
            expect(helper, !calls, "no unit was called");
            return !crew.told("tally_called") && crew.told("tally_watches");
        });
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aTallyThatWatchesCallsOne(GameTestHelper helper) {
        watched(helper, 11, true, (crew, tally) -> {});
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aBrokenTallyCallsNobody(GameTestHelper helper) {
        watched(helper, 12, false, (crew, tally) -> {
            MockPlayer hand = crew.person("DrawHand");
            tally.hurtServer(crew.level, crew.level.damageSources().playerAttack(hand.player()), 1);
            expect(helper, !tally.isAlive(), "one blow breaks it");
        });
    }

    /** Away from the Conduit no call goes out. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aTallyDoesNotLeaveTheConduit(GameTestHelper helper) {
        watched(
                helper,
                13,
                false,
                (crew, tally) -> tally.watch(crew.pod, crew.pod.blockPosition().east(60)));
    }

    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void anEmptiedHoldIsNotCalledFor(GameTestHelper helper) {
        watched(helper, 14, false, (crew, tally) -> {
            crew.pod.cargo().take(crew.pod, HoldReason.DUMPED, OreType.IRONIUM, 1);
            // Loaded again a moment later: the Tally has turned away by then.
            helper.runAfterDelay(
                    5, () -> crew.pod.cargo().tryAdd(crew.pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM)));
        });
    }

    /** A pod whose hull burns gets none, also where the lava round it comes no nearer. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aBurningPodGetsNone(GameTestHelper helper) {
        run(helper, 20, crew -> {
            if (crew.age() == SETTLED) {
                crew.actThree();
                crew.pod.setHull(crew.pod.maxHull());
                // Still lava in every open cell round the hull, one row deep.
                for (BlockPos cell : BlockPos.betweenClosed(crew.low, crew.low.offset(3, 0, 3))) {
                    // room-carver: lava in this test's own shaft
                    crew.level.setBlock(cell, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            if (crew.age() > SETTLED) {
                // It burns on past the minute that other troubles have.
                crew.pod.setHull(crew.pod.maxHull());
            }
            if (crew.age() < SETTLED + PodTroubles.MOST_TICKS + 100) {
                return false;
            }
            expect(helper, crew.pod.hullBurning(), "the hull burns");
            expect(
                    helper,
                    RecoveryUnits.refusal(crew.level, crew.pod).equals(Optional.of(RecoveryUnits.Refusal.BUSY)),
                    "it is trouble enough: %s",
                    RecoveryUnits.refusal(crew.level, crew.pod));
            for (BlockPos cell : BlockPos.betweenClosed(crew.low, crew.low.offset(3, 0, 3))) {
                // room-carver: the lava goes from this test's own shaft
                crew.level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            return true;
        });
    }

    /** The draw keeps to its beat, and to the game's own switches. */
    @GameTest
    public void itLooksOnTheBeatAndWhereMobsAreOn(GameTestHelper helper) {
        long beat = 7L * DRAW.checkTicks();
        expect(helper, RecoveryDraw.isTimeToLook(beat, Difficulty.EASY, true), "it looks");
        expect(helper, !RecoveryDraw.isTimeToLook(beat + 1, Difficulty.EASY, true), "off the beat it does not");
        expect(helper, !RecoveryDraw.isTimeToLook(beat, Difficulty.PEACEFUL, true), "on Peaceful it does not");
        expect(helper, !RecoveryDraw.isTimeToLook(beat, Difficulty.EASY, false), "without mobs it does not");
        helper.succeed();
    }
}
