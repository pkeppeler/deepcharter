package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ShaftDive;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * How often lava and water shut a crew's own shaft in layer 4 (#2792), in dives flown with keys ({@link ShaftDive}).
 *
 * <p>The default run is one short dive. {@value #DIVES_ENV}{@code =<n>} asks for n dives, a quarter from the top of each
 * zone, and prints {@code [stone-shaft]} lines; dive i has the same column in every run, for the world's seed is fixed.
 * {@value #RIG_ENV} is one or more of {@code coolant}, {@code liner}, {@code shield}, {@code lava} (the lining key at
 * lava, as the handbook says) and {@code every} (at every slab), with commas. {@value #POD_ENV} names the pod, {@value
 * #LAYER_ENV} another layer, {@value #LOAD_ENV} the share of a full load to turn at and {@value #FIRST_ENV} the first dive.
 */
public class StoneInShaftTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(StoneInShaftTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final String DIVES_ENV = "DEEPCHARTER_STONE_DIVES";
    private static final String RIG_ENV = "DEEPCHARTER_STONE_RIG";
    private static final String POD_ENV = "DEEPCHARTER_STONE_POD";
    private static final String LAYER_ENV = "DEEPCHARTER_STONE_LAYER";
    private static final String LOAD_ENV = "DEEPCHARTER_STONE_LOAD";
    private static final String FIRST_ENV = "DEEPCHARTER_STONE_FIRST";

    /** What the claims have room for. */
    private static final int MOST_DIVES = 48;

    private static final int DIVES = Math.min(MOST_DIVES, Integer.parseInt(asked(DIVES_ENV, "1")));
    private static final int FIRST = Integer.parseInt(asked(FIRST_ENV, "0"));
    private static final int LAYER = Integer.parseInt(asked(LAYER_ENV, "4"));
    private static final List<String> RIG = List.of(asked(RIG_ENV, "").split(","));
    private static final boolean SMOKE = System.getenv(DIVES_ENV) == null;
    private static final int SMOKE_ROWS = 12;
    private static final int LANES = 4;
    private static final int X = 52_008;
    private static final int Z = 52_008;
    private static final int APART = 64;
    /** Chunks each side of a dive's own that tick. */
    private static final int REACH = 1;

    private static final int DIVE_TICKS = 32_000;

    private static String asked(String name, String otherwise) {
        String asked = System.getenv(name);
        return asked == null ? otherwise : asked;
    }

    /** What a crew owns that is ready for layer 4 ({@code start_stages.json}, layer_4), less every guard against lava. */
    private static ShaftDive.Rig rig() {
        Map<ComponentTrack, Integer> parts = new EnumMap<>(ComponentTrack.class);
        for (ComponentTrack track : List.of(
                ComponentTrack.DRILL,
                ComponentTrack.HULL,
                ComponentTrack.ENGINE,
                ComponentTrack.FUEL_TANK,
                ComponentTrack.RADIATOR,
                ComponentTrack.CARGO_BAY,
                ComponentTrack.LIGHTS,
                ComponentTrack.SCANNER)) {
            parts.put(track, 3);
        }
        parts.put(ComponentTrack.SPOIL_HOPPER, 1);
        parts.put(ComponentTrack.BRICK_RACK, 1);
        parts.put(ComponentTrack.SOUNDER, 2);
        if (RIG.contains("coolant")) {
            parts.put(ComponentTrack.COOLANT, 3);
        }
        if (RIG.contains("liner")) {
            parts.put(ComponentTrack.LINER, 2);
        }
        if (RIG.contains("shield")) {
            parts.put(ComponentTrack.HEAT_SHIELD, 3);
        }
        EntityType<PodEntity> pod = switch (asked(POD_ENV, "badger")) {
            case "prospector" -> PodRegistry.PROSPECTOR;
            case "hauler" -> PodRegistry.HAULER;
            default -> PodRegistry.BADGER;
        };
        return new ShaftDive.Rig(
                pod,
                parts,
                RIG.contains("every")
                        ? ShaftDive.Lines.EVERY_SLAB
                        : RIG.contains("lava") ? ShaftDive.Lines.AT_LAVA : ShaftDive.Lines.NEVER,
                SMOKE ? SMOKE_ROWS : Integer.MAX_VALUE,
                Double.parseDouble(asked(LOAD_ENV, "0.75")));
    }

    /** One lane of dives, one after another. */
    private static final class Lane {
        private final MockPlayer pilot;
        private int dive;
        private @Nullable ShaftDive flying;
        private FarChunks.Deadline deadline = FarChunks.deadline();

        private Lane(int number, MockPlayer pilot) {
            this.pilot = pilot;
            this.dive = number;
        }
    }

    @GameTest(
            environment = CampaignEnvironments.D,
            dimension = SAMPLE,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DIVE_TICKS * (MOST_DIVES / LANES))
    public void aDiveInTheDrownedDeepGoesDownAndHomeUpItsOwnShaft(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        ShaftDive.Rig rig = rig();
        List<Lane> lanes = new ArrayList<>();
        for (int lane = 0; lane < Math.min(LANES, DIVES); lane++) {
            lanes.add(new Lane(lane, MockPlayers.join(helper, "stone-shaft-" + lane)));
            force(helper, level, lane);
        }
        List<ShaftDive> done = new ArrayList<>();
        TestTicks.each(helper, () -> {
            for (Lane lane : lanes) {
                if (lane.dive < DIVES) {
                    step(helper, level, rig, lane, done);
                }
            }
            if (done.size() == DIVES) {
                report(helper, done);
            }
        });
    }

    private static void step(
            GameTestHelper helper, ServerLevel level, ShaftDive.Rig rig, Lane lane, List<ShaftDive> done) {
        ShaftDive flying = lane.flying;
        if (flying == null) {
            BlockPos column = column(lane.dive);
            boolean there = chunks(column).stream()
                    .allMatch(chunk -> level.isPositionEntityTicking(chunk.getWorldPosition())
                            && level.areEntitiesLoaded(chunk.pack()));
            lane.deadline.await(helper, level, there, () -> "the ground of dive " + lane.dive + " did not load");
            if (there) {
                int number = FIRST + lane.dive;
                LayerChain.Band band = TestLayers.band(level, LAYER);
                int zone = number % Zones.count(LAYER);
                BlockPos room = column.atY(Zones.span(band, zone).high() + (zone == 0 ? 6 : -8));
                lane.flying = new ShaftDive(
                        helper,
                        level,
                        lane.pilot,
                        rig,
                        "dive " + number + " at " + room.toShortString() + " from zone " + zone,
                        room);
            }
            return;
        }
        if (!flying.tick()) {
            return;
        }
        LOGGER.info("[stone-shaft] {}", flying.result());
        flying.leakLines().forEach(leak -> LOGGER.info("[stone-leak] {}", leak));
        done.add(flying);
        lane.flying = null;
        lane.dive += LANES;
        if (lane.dive < DIVES) {
            force(helper, level, lane.dive);
            lane.deadline = FarChunks.deadline();
        }
    }

    private static BlockPos column(int dive) {
        return new BlockPos(X + (FIRST + dive) * APART, 0, Z);
    }

    private static List<ChunkPos> chunks(BlockPos column) {
        return ChunkPos.rangeClosed(ChunkPos.containing(column), REACH).toList();
    }

    private static void force(GameTestHelper helper, ServerLevel level, int dive) {
        chunks(column(dive)).forEach(chunk -> FarChunks.force(helper, level, chunk.x(), chunk.z()));
    }

    private static void report(GameTestHelper helper, List<ShaftDive> dives) {
        Map<ShaftDive.End, Integer> ends = new EnumMap<>(ShaftDive.End.class);
        Map<Integer, Integer> zones = new TreeMap<>();
        List<Integer> delays = new ArrayList<>();
        for (ShaftDive dive : dives) {
            ends.merge(Objects.requireNonNull(dive.end()), 1, Integer::sum);
            dive.zones().forEach((zone, cells) -> zones.merge(zone, cells, Integer::sum));
            delays.addAll(dive.delays());
        }
        delays.sort(null);
        LOGGER.info(
                "[stone-shaft] {} of {} dives, {}: {}; {} made stone in their shaft; cells by zone {}; seconds after the"
                        + " pod: {}",
                asked(POD_ENV, "badger"),
                dives.size(),
                RIG,
                ends,
                dives.stream().filter(ShaftDive::madeStone).count(),
                zones,
                delays.isEmpty()
                        ? "none"
                        : String.format(
                                Locale.ROOT,
                                "p10 %.1f, p50 %.1f, p90 %.1f",
                                delays.get(delays.size() / 10) / 20.0,
                                delays.get(delays.size() / 2) / 20.0,
                                delays.get(delays.size() * 9 / 10) / 20.0));
        if (SMOKE) {
            expect(helper, ends.containsKey(ShaftDive.End.HOME), "the short dive did not come home: %s", ends);
        }
        helper.succeed();
    }
}
