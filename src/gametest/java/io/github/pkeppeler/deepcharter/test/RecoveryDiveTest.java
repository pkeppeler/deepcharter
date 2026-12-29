package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryTuning;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.balance.Hazards;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Measures how much of a dive in layer 6 a Recovery unit could come in (#930): Haulers with the parts that the layer
 * asks for bore each zone's real ground, ore aboard, and at each look of the draw the test asks whether one could come
 * to them, and if not why. None is let come. The share that comes out for each zone has to be the one that the balance
 * model goes by ({@link Hazards#recoveryOpen}), within {@value #BAND}: ground or a way that has changed turns it red,
 * and then the shares are measured again with all {@value #ALL} shafts, {@value #DIVES_ENV}{@code =20}. It bores two in
 * each zone, and prints lines that start with {@code [recovery-dive]}.
 *
 * <p>The bot holds the drill key and brakes a fall. Lava that has burnt it for {@value #LAVA_TICKS} ticks is bricked up
 * round it, as a pilot does with a liner or by hand; it never sees any before, so lava is at it oftener than at a pilot
 * who heeds the scanner. Its hull and tank are filled again, as a dead pod would end the measurement and not the dive.
 * Company Rock under it is taken away for as long as a charge takes.
 */
public class RecoveryDiveTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(RecoveryDiveTest.class);
    private static final String DIVES_ENV = "DEEPCHARTER_RECOVERY_DIVES";
    /** The shafts of each zone that a measurement bores, each at a place of its own: the figures of the model are of all. */
    private static final int ALL = 20;
    /** Those that every run bores: together they were as open as all of them in each zone, within 0.01. */
    private static final List<Integer> USUAL = List.of(3, 4);
    /** How far the share of so few shafts may be from that of all. */
    private static final double BAND = 0.10;

    private static final List<Integer> SHAFTS = Optional.ofNullable(System.getenv(DIVES_ENV))
            .filter(text -> !text.isBlank())
            .map(text -> IntStream.range(0, Math.min(ALL, Integer.parseInt(text)))
                    .boxed()
                    .toList())
            .orElse(USUAL);

    private static final int LAYER = 6;
    private static final int X = 61008;
    private static final int Z = 61008;
    private static final int STEP = 64;
    /** Rows of the shaft that a pod has come down by, from the layer's top at the highest. */
    private static final int SHAFT = 48;

    /** Rows over a zone's lowest at which its dive is over: the layer ends in the crust of the next. */
    private static final int OVER_THE_CRUST = LayerTuning.DEFAULT.crustThickness() + 1;

    private static final int LONGEST = 12_000;
    /** Ticks that a charge under the pod takes: to set, to hover and to blow. */
    private static final int CHARGE_TICKS = 100;

    /** Ticks in lava before it is shut out. */
    private static final int LAVA_TICKS = 60;
    /** Blocks round the pod in which it is. */
    private static final int BRICKED = 5;

    private static final double BRAKES_AT = -0.35;
    private static final int LOOK_TICKS = RecoveryTuning.DEFAULT.draw().checkTicks();

    /** One pod on its way down through one zone. */
    private static final class Dive {
        private final PodEntity pod;
        private final MockPlayer pilot;
        private final Zones.Zone zone;
        private final Zones.Span span;
        private int ticks;
        private int waits;
        private int burns;
        private int looks;
        private int open;
        private final Map<String, Integer> why = new TreeMap<>();

        private Dive(PodEntity pod, MockPlayer pilot, Zones.Zone zone, Zones.Span span) {
            this.pod = pod;
            this.pilot = pilot;
            this.zone = zone;
            this.span = span;
        }

        private boolean isOver() {
            return pod.isRemoved() || pod.getBlockY() <= span.low() + OVER_THE_CRUST || ticks >= LONGEST;
        }

        private void tick(ServerLevel level) {
            ticks++;
            pod.setHull(pod.maxHull());
            pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            clearCompanyRock(level);
            burns = pod.hullBurning() ? burns + 1 : 0;
            if (burns >= LAVA_TICKS) {
                shutLavaOut(level);
            }
            boolean falls = pod.getDeltaMovement().y < BRAKES_AT;
            pilot.setInput(falls ? Inputs.JUMP : waits > 0 ? Input.EMPTY : Inputs.SPRINT);
            waits = Math.max(0, waits - 1);
            if (ticks % LOOK_TICKS == 0) {
                look(level);
            }
        }

        private void clearCompanyRock(ServerLevel level) {
            PodFootprint foot = PodFootprint.of(pod);
            for (BlockPos cell : BlockPos.betweenClosed(
                    foot.lowX(),
                    foot.feetY() - 1,
                    foot.lowZ(),
                    foot.lowX() + foot.width() - 1,
                    foot.feetY() - 1,
                    foot.lowZ() + foot.width() - 1)) {
                if (level.getBlockState(cell).is(HazardBlocks.COMPANY_ROCK)) {
                    // room-carver: what a charge would do, under this test's own pod
                    level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    waits = CHARGE_TICKS;
                }
            }
        }

        private void shutLavaOut(ServerLevel level) {
            PodFootprint foot = PodFootprint.of(pod);
            for (BlockPos cell : BlockPos.betweenClosed(
                    foot.lowX() - BRICKED,
                    foot.feetY() - BRICKED,
                    foot.lowZ() - BRICKED,
                    foot.lowX() + foot.width() - 1 + BRICKED,
                    foot.feetY() + foot.height() + BRICKED,
                    foot.lowZ() + foot.width() - 1 + BRICKED)) {
                if (level.getFluidState(cell).is(FluidTags.LAVA)) {
                    boolean inShaft = cell.getY() >= foot.feetY()
                            && cell.getX() >= foot.lowX()
                            && cell.getX() < foot.lowX() + foot.width()
                            && cell.getZ() >= foot.lowZ()
                            && cell.getZ() < foot.lowZ() + foot.width();
                    // room-carver: what a lining would do, round this test's own pod
                    level.setBlock(
                            cell, (inShaft ? Blocks.AIR : Blocks.STONE).defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }

        private void look(ServerLevel level) {
            looks++;
            Optional<RecoveryUnits.Refusal> refusal = RecoveryUnits.refusal(level, pod);
            Optional<RecoveryUnit> sent = refusal.isEmpty() ? RecoveryUnits.send(level, pod) : Optional.empty();
            sent.ifPresent(RecoveryUnit::discard);
            open += sent.isPresent() ? 1 : 0;
            if (sent.isEmpty()) {
                String reason = refusal.map(Enum::name).orElse("NO_WAY");
                why.merge(pod.hullBurning() ? "BURNS" : reason, 1, Integer::sum);
            }
        }

        private void end() {
            pilot.player().stopRiding();
            pod.discard();
        }
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LONGEST + 200)
    public void howMuchOfADiveOneCouldComeIn(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper.getLevel().getServer(), LAYER);
        LayerChain.Band band = TestLayers.band(level, LAYER);
        List<Dive> dives = new ArrayList<>();
        int wanted = SHAFTS.size() * Zones.count(LAYER);
        for (int i = 0; i < wanted; i++) {
            int zone = i / SHAFTS.size();
            int shaft = SHAFTS.get(i % SHAFTS.size());
            BlockPos place = new BlockPos(
                    X + (zone * ALL + shaft) * STEP + 8, Zones.span(band, zone).high(), Z + 8);
            FarChunks.awaitEntityTicking(
                    helper, level, place, () -> dives.add(start(helper, level, band, zone, place)));
        }
        List<Dive> over = new ArrayList<>();
        TestTicks.each(helper, () -> {
            for (Dive dive : List.copyOf(dives)) {
                if (dive.isOver()) {
                    dive.end();
                    dives.remove(dive);
                    over.add(dive);
                } else {
                    dive.tick(level);
                }
            }
            if (over.size() == wanted) {
                report(helper, over);
                helper.succeed();
            }
        });
    }

    private static Dive start(
            GameTestHelper helper, ServerLevel level, LayerChain.Band band, int zone, BlockPos place) {
        Zones.Span span = Zones.span(band, zone);
        int top = Math.min(span.high() + SHAFT, Zones.span(band, 0).high());
        RoomCarver.carve(
                level,
                place.getX() - 2,
                place.getX() + 1,
                span.high() - 4,
                top,
                place.getZ() - 2,
                place.getZ() + 1,
                Blocks.AIR);
        MockPlayer pilot = MockPlayers.join(helper, "Diver" + place.getX());
        pilot.player().setGameMode(GameType.SURVIVAL);
        CharterId charter = TestCharters.found(helper, level.getServer(), pilot.player());
        PodEntity pod = TestEntities.create(PodRegistry.HAULER, level);
        pod.setPos(place.getX(), span.high() - 4, place.getZ());
        level.addFreshEntity(pod);
        PodComponents.register(pod, charter);
        for (ComponentTrack track : List.of(ComponentTrack.DRILL, ComponentTrack.HULL, ComponentTrack.RADIATOR)) {
            ScannerPods.fit(level.getServer(), pilot.player(), pod, track, track.maxTier());
        }
        pilot.teleportTo(level, pod.position(), 0f, 0f);
        expect(helper, pilot.player().startRiding(pod), "the pilot boards");
        expect(helper, HoldLoads.add(pod, OreRegistry.stack(OreType.IRONIUM)), "the hold takes an ore");
        return new Dive(pod, pilot, Zones.of(level, span.high() - 4).orElseThrow(), span);
    }

    private static void report(GameTestHelper helper, List<Dive> over) {
        Map<String, List<Dive>> byZone = new TreeMap<>();
        over.forEach(dive -> byZone.computeIfAbsent(dive.zone.id().getPath(), id -> new ArrayList<>())
                .add(dive));
        byZone.forEach((zone, dives) -> {
            LOGGER.info(
                    "[recovery-dive] {}, open looks of each shaft: {}",
                    zone,
                    dives.stream()
                            .map(dive -> (dive.pod.getBlockX() - X) / STEP % ALL + ": " + dive.open + "/" + dive.looks)
                            .toList());
            int looks = dives.stream().mapToInt(dive -> dive.looks).sum();
            int open = dives.stream().mapToInt(dive -> dive.open).sum();
            double minutes =
                    dives.stream().mapToInt(dive -> dive.ticks).average().orElse(0) / 1200;
            Map<String, Integer> why = new TreeMap<>();
            dives.forEach(dive -> dive.why.forEach((reason, times) -> why.merge(reason, times, Integer::sum)));
            LOGGER.info(
                    "[recovery-dive] {}: {} shafts, {} min each, one could come in {} of {} looks ({}), else {}",
                    zone,
                    dives.size(),
                    String.format(Locale.ROOT, "%.1f", minutes),
                    open,
                    looks,
                    String.format(Locale.ROOT, "%.0f%%", 100.0 * open / looks),
                    why);
            double share = (double) open / looks;
            expect(
                    helper,
                    Math.abs(share - Hazards.recoveryOpen(zone)) <= BAND,
                    "in %s one could come in %s of the looks, and the balance model has %s",
                    zone,
                    share,
                    Hazards.recoveryOpen(zone));
        });
    }
}
