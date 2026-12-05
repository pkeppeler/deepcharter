package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.BoreBot.ROTOR;
import static io.github.pkeppeler.deepcharter.test.support.BoreBot.SIDE_STEP;
import static io.github.pkeppeler.deepcharter.test.support.BoreBot.STUCK_TICKS;
import static io.github.pkeppeler.deepcharter.test.support.BoreBot.withRotor;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.fuel.CoolantPump;
import io.github.pkeppeler.deepcharter.layer.LavaHazard;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreTuning;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodBrace;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLinerTuning;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSounder;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.SignalDecay;
import io.github.pkeppeler.deepcharter.pod.SignalDecayTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.support.Arrival;
import io.github.pkeppeler.deepcharter.test.support.BoreBot.Side;
import io.github.pkeppeler.deepcharter.test.support.DecayCells;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.DoubleSummaryStatistics;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Measures how often lava ends a bore (issue 231): a stock Mole with a tier 1 scanner drills from the top of layer 1's
 * rock to the breach into layer 2, over the real worldgen, with the real drill, fuel, hull, lava and breach code. It
 * reports how many bores survive, the hull and pilot health that lava costs, and how far ahead the scanner had the lava
 * in its view.
 *
 * <p>The default run is a smoke case of {@link #SMOKE_BORES} bores: a control through the crust, a bore that meets a lava block
 * placed in its path, and the same bore with the lining bot (#313), which must pass the block dry. It proves the
 * harness in seconds. The measurement is the same test with {@value #BORES_ENV}{@code =<n>} in the environment, for
 * example {@code DEEPCHARTER_LAVA_BORES=100 tools/gametest.sh 'lava_bore_test*'}: n full bores side by side, in chunks
 * of one world seed, printing the lines that start with {@code [lava-bore]}. The pod shields its seated pilot from lava
 * (#288), so lava ends a bore through hull loss, not pilot death.
 *
 * <p>The pilot is a bot with no reaction: it holds sprint, and so bores straight down until the pod is dead, the pilot is dead or
 * the pod is through. Layer 1's rock is full of company rock, which the drill refuses (a clean 2 x 2 column over the
 * whole layer is about one in ten thousand), so when a slab is refused the bot sidesteps two blocks, alternating east
 * and west, and carries on down. It brakes in a fall, as a pilot does: it holds the rotor on while the pod sinks faster
 * than {@code EarlyRunModel.DRIVE_DOWN_SINK}, so a drop through open cave is not a hard landing (set {@value
 * #BRAKING_ENV}{@code =off} for the bot that does not). Gas pockets hurt the pod either way. It never turns back and
 * never reads the scanner: the scanner figures say what a pilot could have seen, not what this bot did. The tank is
 * topped up whenever it runs low and the tanks used are counted, because one tank does not last a layer.
 *
 * <p>With {@value #LINING_ENV}{@code =<n>} the bot lines (#313): each time the pod reaches a new slab and a thermal tier scanner would
 * mark lava within {@code n} slabs below it (and within the thermal tier's spread across), it presses the lining key,
 * as a pilot does, and waits for the pod to finish before it bores on. Its pod has the spoil hopper; a pod without one
 * keeps no spoil. The bot lines only on the way down and only while the pod rests on its slab: it never flies, so it
 * cannot stop in a fall. The rack starts with {@value #BRICKS_ENV} bricks (the rack's size by default); the bot never
 * fuses more, because a pilot cannot reach the processor mid-dive. The run prints a {@code [lava-bore] lining} block
 * with the bricks and the time it cost, to read against the same run without lining.
 *
 * <p>With {@value #CHARGES_ENV}{@code =1} (#509) the bot blasts instead of sidestepping when the slab under it holds Company rock: it sets a blasting charge from the seat (the real item, through
 * the real use path), holds the rotor to hover {@code chargeReach} above where it was so the blast does not touch the
 * hull, and drills on when the fuse has run out. It carries as many charges as it needs and counts them, so the run
 * prints a {@code [lava-bore] charges} block with the charges, their cost and the share of bores that never left their
 * column. A refusal that is not Company rock below (there is none today) still sidesteps. The straight-column figure is
 * printed for every run, to read the other modes against.
 *
 * <p>With {@value #LINER_ENV}{@code =<tier>} the pod carries a liner part (#339) of that tier and a rack of {@value #BRICKS_ENV} bricks, and the bot does
 * nothing more: the liner lines its ring by itself as the pod drills and falls. The run prints a {@code [lava-bore]
 * liner} block with the rings and bricks it cost. It is measured alone, not together with the hand lining bot.
 *
 * <p>With {@value #GAS_ENV}{@code =avoid} (#368) the bot steers round gas pockets with the information a pilot has: the slice of a scanner of the
 * gas tier (the pod keeps its tier 1 scanner, as for the thermal reading), which is one block thick and shows only the
 * pocket in the footprint column under the plane. When the next slab holds a visible pocket and the pod rests, it steps
 * two blocks to a side instead of drilling it. The default, {@code ignore}, bores straight through, so the earlier
 * numbers reproduce. {@code sounder1} and {@code sounder} are design bounds, not a counterplay the game has: with
 * {@code sounder1} the bot knows every pocket in its footprint in the 2 slabs below and takes the side it would have
 * taken anyway; with {@code sounder} it also knows the cells of the step and tries all four sides. They are what a
 * sounder part of tier 1 and tier 2 (mechanics.md) would tell a pilot.
 *
 * <p>With {@value #SOUNDER_ENV}{@code =<tier>} (#373) the pod carries the real seep sounder part of that tier, and the bot reacts only to what the part tells it: the
 * HUD state ({@code PodSounder.reading}), which is the slabs down to the nearest pocket of the footprint and, at tier
 * 2, the sides a sidestep would meet one on. Tier 1 steps aside (to the side it would have taken anyway) when the part
 * marks a pocket; tier 2 steps aside when the pocket is in the next slab, to the first side the part does not mark, and
 * otherwise drills on, which the part bleeds. It is an error together with a {@value #GAS_ENV} other than {@code
 * ignore}.
 *
 * <p>With {@value #SHIELD_ENV}{@code =1} (#482) the pod carries the heat shield part, a rack of {@value #BRICKS_ENV} bricks and the pack of {@value #PACK_ENV}: the shield burns them in
 * place of the hull while lava touches the pod. With {@value #PILOT_ENV}{@code =leave} the pilot reacts to lava as a
 * person would, {@value #REACTION_TICKS} ticks after the first contact: it climbs out with the rotor until it has been
 * clear of lava for {@value #CLEAR_TICKS} ticks and {@value #FLEE_RISE} slabs above the contact, and turns back: the
 * bore ends alive with what hull is left, as a pilot who will not push through lava does (the lava stays in the shaft,
 * and no ground is left to bore sideways from). A pod with a heat shield runs in the same way: the glaze pays for the
 * climb. A pilot that has not got clear after {@value #FLEE_GIVE_UP_TICKS} ticks is trapped (the pod has sidestepped,
 * and rock is over it): it lets go of the rotor, presses the lining key as it would by hand, waits for the lining to
 * finish, and drills on from there as the bot that never reacts.
 */
public class LavaBoreTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(LavaBoreTest.class);

    static final String BORES_ENV = "DEEPCHARTER_LAVA_BORES";
    private static final String REQUESTED_BORES = System.getenv(BORES_ENV);
    static final String LINING_ENV = "DEEPCHARTER_LAVA_BORES_LINING";
    static final String BRICKS_ENV = "DEEPCHARTER_LAVA_BORES_BRICKS";
    static final String BRAKING_ENV = "DEEPCHARTER_LAVA_BORES_BRAKING";
    /** The bot brakes unless this is {@code off}: a real pilot feathers the rotor in a fall, so the hard landings of an unbraked bot are not what is measured. */
    private static final boolean BRAKING = !"off".equalsIgnoreCase(System.getenv(BRAKING_ENV));
    /** {@code 1} makes the bot blast Company rock with a charge in place of sidestepping it (#509). */
    static final String CHARGES_ENV = "DEEPCHARTER_LAVA_BORES_CHARGES";

    private static final boolean CHARGES = "1".equals(System.getenv(CHARGES_ENV));
    /** Blocks past {@code chargeReach} that the hovering bot holds above the blast, for its overshoot on the rotor. */
    private static final double HOVER_MARGIN = 0.6;
    /** The charging bot waits this many times {@code STUCK_TICKS} for a still pod with no Company rock under it before it sidesteps. */
    private static final int WAIT_FOR_NO_ROCK = 10;
    /** Ticks after the fuse has run out that a hull loss is booked to the charge. */
    private static final int BLAST_WINDOW_TICKS = 3;

    /** {@code avoid} makes the bot steer round a gas pocket that a scanner of the gas tier shows in its way; {@code ignore} (the default) bores straight through. */
    static final String GAS_ENV = "DEEPCHARTER_LAVA_BORES_GAS";

    private static final String REQUESTED_GAS = System.getenv(GAS_ENV);
    /** What the bot does about gas (the class comment says what each mode knows, #368). */
    private enum GasMode {
        IGNORE,
        AVOID,
        SOUNDER1,
        SOUNDER
    }

    private static final @Nullable GasMode REQUESTED_GAS_MODE = parseGas(REQUESTED_GAS);

    private static GasMode gas() {
        return Objects.requireNonNull(
                REQUESTED_GAS_MODE, () -> GAS_ENV + " is not a gas mode: '" + REQUESTED_GAS + "'");
    }
    /** The tier whose slice the avoiding bot reads: the lowest scanner that shows gas pockets. */
    private static final int GAS_TIER = ScannerTuning.DEFAULT.gasTier();

    private static final float BIG_HIT_HULL = 20f;
    /** {@link Bore#hullAtCrust} for a bore the crust never hurt. */
    private static final float NO_CRUST = -1f;
    /** A pod whose feet are this far above the foot of the layer is in the crust: the breach crust is the bottom {@code crustThickness} blocks, and the pod stands on top of it. */
    private static final int CRUST_BAND = LayerTuning.DEFAULT.crustThickness() + 1;
    /** A loss with the pod sinking faster than this the tick before is a landing (the hard landing speed, {@code PodTuning} movement). */
    private static final double LANDING_SINK = PodTuning.DEFAULT.movement().hardLandingSpeed();

    /**
     * What took hull: lava (the pod touched it), a gas blast (a gas pocket in range was mined this tick), a hard
     * landing, the breach crust (a loss with the pod at the foot of the layer, #378), or the rest. A tick takes one
     * cause, in that order of priority (a charge's blast, #509, comes after gas): a tick with lava contact and a gas
     * blast books all its hull to lava, which undercounts gas.
     */
    private enum Cause {
        LAVA,
        GAS,
        LANDING,
        CRUST,
        OTHER,
        CHARGE
    }
    /** Blocks per tick of sink above which the braking bot holds the rotor on: the sink that {@code EarlyRunModel.driveDownLitres} models. */
    private static final double BRAKE_ABOVE_SINK = EarlyRunModel.DRIVE_DOWN_SINK;
    /** The tier of the real seep sounder part (#373) the pod carries; the bot reads what the part tells it and nothing else about gas. */
    static final String SOUNDER_ENV = "DEEPCHARTER_LAVA_BORES_SOUNDER";

    private static final String REQUESTED_SOUNDER = System.getenv(SOUNDER_ENV);
    /** The tier of the real breach brace part (#378) the pod carries, for the crust columns; 1 is the only tier. */
    static final String BRACE_ENV = "DEEPCHARTER_LAVA_BORES_BRACE";

    private static final String REQUESTED_BRACE = System.getenv(BRACE_ENV);
    /** The tier of the real heat shield part (#482, #712) the pod carries, 1 to 3; tier 3 rides a Mole-sized frame with a Prospector's cap. */
    static final String SHIELD_ENV = "DEEPCHARTER_LAVA_BORES_SHIELD";

    private static final String REQUESTED_SHIELD = System.getenv(SHIELD_ENV);
    /**
     * The tier of the real coolant system (#1666) the pod carries, 1 to 3, with one full rack for the bore: a trip
     * from the pump, not refilled when the bot tops up its fuel. Tier 3 rides a Mole-sized frame with a Prospector's
     * cap.
     */
    static final String COOLANT_ENV = "DEEPCHARTER_LAVA_BORES_COOLANT";

    private static final String REQUESTED_COOLANT = System.getenv(COOLANT_ENV);
    /** {@code leave} makes the pilot run from lava (the class comment says how); {@code ignore}, the default, is the bot that never reacts. */
    static final String PILOT_ENV = "DEEPCHARTER_LAVA_BORES_PILOT";

    private static final String REQUESTED_PILOT = System.getenv(PILOT_ENV);
    static final String CONSOLE_ENV = "DEEPCHARTER_LAVA_BORES_CONSOLE";
    private static final String REQUESTED_CONSOLE = System.getenv(CONSOLE_ENV);
    static final String HEED_ENV = "DEEPCHARTER_LAVA_BORES_HEED";
    private static final String REQUESTED_HEED = System.getenv(HEED_ENV);
    /** The signal decay (#502) is modelled: the pilot reads the plate and the scanner only through the cab, as the decay lets it. A smoke run is never decayed. */
    private static final boolean DECAY = REQUESTED_CONSOLE != null
            && !REQUESTED_CONSOLE.isBlank()
            && REQUESTED_BORES != null
            && !REQUESTED_BORES.isBlank();

    private static final int CONSOLE_TIER = DECAY ? parseTier(REQUESTED_CONSOLE) : 0;
    /** The pilot with no brace turns back when the plate shows the crust warning ({@value #HEED_ENV}{@code =1}); under the decay it can only when the plate is readable. */
    private static final boolean HEED =
            REQUESTED_BORES != null && !REQUESTED_BORES.isBlank() && "1".equals(REQUESTED_HEED);
    /** Ticks of lava contact before the pilot reacts: half a second to read the HUD line and pull the rotor. */
    static final int REACTION_TICKS = 10;
    /** Ticks clear of lava, and slabs above the first contact, before a pilot that ran drills on again. */
    static final int CLEAR_TICKS = 10;

    static final int FLEE_RISE = 2;
    /** A climb that has not got clear in this many ticks is given up: the pod is trapped under rock, and the pilot lines instead. */
    static final int FLEE_GIVE_UP_TICKS = 60;

    static final String LINER_ENV = "DEEPCHARTER_LAVA_BORES_LINER";
    private static final String REQUESTED_LINER = System.getenv(LINER_ENV);
    private static final String REQUESTED_LINING = System.getenv(LINING_ENV);
    private static final String REQUESTED_BRICKS = System.getenv(BRICKS_ENV);
    /** Bricks in the pilot's pack at the start (liner bores only): the liner draws on the pack when the rack is dry. */
    static final String PACK_ENV = "DEEPCHARTER_LAVA_BORES_PACK";

    private static final String REQUESTED_PACK = System.getenv(PACK_ENV);
    /** How far either side of the shaft's column the lining bot looks for lava: the thermal tier's own spread. */
    private static final int LINING_REACH = ScannerTuning.DEFAULT.lavaSpread(Chassis.MOLE);
    /** The smoke case: a control that bores only the crust, and a bore through the last stretch of Deep Claim. */
    static final int SMOKE_BORES = 3;
    /** A lava encounter this many slabs or fewer below a lining press counts as one the lining did not hold. */
    private static final int RECENT_PRESS_SLABS = 2;
    /** The lining bot's look-ahead in the smoke case: the lava block is 3 slabs below the shaft's bottom. */
    private static final int SMOKE_LOOKAHEAD = 3;
    /** The smoke bore that lines. */
    private static final int SMOKE_LINING_BORE = 2;
    /**
     * The smoke case starts its pods low, in a shaft cut with RoomCarver from the top of the rock, so that a bore is a
     * thousand ticks and not the six thousand of the whole layer. The control starts on the crust and must get through;
     * the other starts in Deep Claim.
     */
    private static final int SMOKE_CROSSING_Y = TestLayers.worldY(1, 3);

    private static final int SMOKE_LAVA_Y = TestLayers.worldY(1, 24);
    /**
     * The lava block the smoke bore must meet first, 3 slabs below its start: above any lava the world seed put in the
     * shaft's way, and in the scanner's view from the first scan. The height was picked for the game test world's seed
     * 0, so a different seed may need a different value. It is in the scan plane (the pod faces south, so the plane is
     * the pod's x) and in the pod's footprint.
     */
    private static final int SMOKE_LAVA_BLOCK_Y = TestLayers.worldY(1, 21);

    private static final int NO_SHAFT = Integer.MIN_VALUE;
    /** From this many bores the report prints a verdict as well: fewer say nothing about a rate. */
    private static final int VERDICT_FROM = 30;
    /** Under this survival rate a stock Mole's descent is near-hopeless, and the issue allows a tuning change. */
    private static final double NEAR_HOPELESS_SURVIVAL = 0.5;

    private static final int SCANNER_TIER = 1;
    /** The tier that marks lava (#300). The pod keeps its tier 1 scanner; the harness also reads what a scanner of this tier would show, from the same spot. */
    private static final int THERMAL_TIER = ScannerTuning.DEFAULT.lavaTier();
    /**
     * Lava counts as shown in time when it was in the scanner's view at least this many slabs before the pod touched
     * it: a quarter of the tier 1 scanner's reach below the pod before #1507 (32), which at the measured 36 pod ticks a
     * slab (24 ticks of stone at the surface, slower with depth, plus the bot's sidesteps) is about 15 seconds of
     * warning. It stays 8 so the logged rates compare with the earlier runs in mechanics.md.
     */
    private static final int IN_TIME_SLABS = 8;

    /** The tier 1 scanner's area before #1507, which tier 2 now has: the pacing row's baseline. */
    private static final ScanArea TIER_ONE_BEFORE = new ScanArea(24, 8, 32);

    /** Each bore has a chunk of its own, two chunks apart from the next. */
    private static final int FIRST_CHUNK_X = 2500;

    private static final int CHUNK_Z = 2600;
    private static final int CHUNK_SPACING = 2;
    private static final int PILOT_WAIT_Y = TestLayers.worldY(1, 150);

    /** The chassis the bot drives, the Mole. Its footprint is as {@code PodFootprint} reads it: the bore square. */
    private static final Chassis CHASSIS = Chassis.MOLE;

    private static final int FOOTPRINT_WIDTH = CHASSIS.boreWidth();
    private static final int POD_HEIGHT = CHASSIS.boreHeight();
    /** The bot does not stray farther than this from its first column, so that it stays inside its chunk (the drill will not bore at an unloaded edge). */
    private static final int MAX_DRIFT = 5;
    /** Pod ticks between two touches of lava that still count as one encounter: about two slabs of drilling. */
    private static final int ENCOUNTER_GAP_TICKS = 60;
    /** A pod that gets no deeper in this many ticks is stalled. */
    private static final int NO_PROGRESS_TICKS = 2000;

    private static final int BORE_TICK_BUDGET = 20000;
    private static final int LAVA_BODY_LIMIT = 256;
    private static final float REFUEL_BELOW_PERCENT = 3f;

    private enum Outcome {
        SURVIVED,
        DIED,
        STALLED,
        TURNED_BACK
    }

    private enum Phase {
        DOWN,
        SIDEWAYS
    }

    /** One run of touching lava, how early the scanner had it in view, and what it cost the hull. */
    private static final class Encounter {
        private final String zone;
        private final int contactY;
        private final int slabsShownAhead;
        private final int contactCellsShownAhead;
        private final int thermalSlabsShownAhead;
        private final int thermalContactCellsShownAhead;
        float hullLost;
        int ticks;

        Encounter(
                String zone,
                int contactY,
                int slabsShownAhead,
                int contactCellsShownAhead,
                int thermalSlabsShownAhead,
                int thermalContactCellsShownAhead) {
            this.zone = zone;
            this.contactY = contactY;
            this.slabsShownAhead = slabsShownAhead;
            this.contactCellsShownAhead = contactCellsShownAhead;
            this.thermalSlabsShownAhead = thermalSlabsShownAhead;
            this.thermalContactCellsShownAhead = thermalContactCellsShownAhead;
        }

        String zone() {
            return zone;
        }

        int contactY() {
            return contactY;
        }

        /**
         * Slabs between any block of the connected body of lava being in the scanner's view and the pod touching it; -1
         * when the scanner never had any. This is an upper bound on what a pilot could use: the body may be seen by a
         * cell far from the one that burns.
         */
        int slabsShownAhead() {
            return slabsShownAhead;
        }

        /** As {@link #slabsShownAhead}, for the lava blocks the pod actually touched: the strict figure. */
        int contactCellsShownAhead() {
            return contactCellsShownAhead;
        }

        /** As {@link #slabsShownAhead}, for a scanner of the thermal tier, which marks lava as lava (#300). */
        int thermalSlabsShownAhead() {
            return thermalSlabsShownAhead;
        }

        /** As {@link #contactCellsShownAhead}, for a scanner of the thermal tier: the strict figure. */
        int thermalContactCellsShownAhead() {
            return thermalContactCellsShownAhead;
        }

        boolean shownAtAll() {
            return slabsShownAhead >= 0;
        }
    }

    /** One bore: its pilot, its pod, the bot's state and everything the report needs. */
    private static final class Bore {
        final int index;
        final MockPlayer pilot;
        final ServerLevel level;
        final int centreX;
        final int centreZ;
        /** Where the shaft cut for the smoke case ends, or {@link #NO_SHAFT} for the whole layer. */
        final int shaftBottomY;
        /** Slabs below the pod in which thermal-marked lava makes the bot line; 0 for a bot that never lines. */
        final int lookahead;
        /** The tier of liner part the pod carries (#339); 0 for none. */
        final int linerTier;
        /** The tier of seep sounder part the pod carries (#373); 0 for none. */
        final int sounderTier;
        /** The tier of breach brace part the pod carries (#378); 0 for none. */
        final int braceTier;
        /** The tier of heat shield part the pod carries (#482); 0 for none. */
        final int shieldTier;
        /** The tier of coolant system the pod carries (#1666); 0 for none. */
        final int coolantTier;
        /** Quenches the coolant spent, and its rack at the last tick. */
        int coolantSpent;

        int lastQuenches;
        boolean coolantDry;
        /** The pilot runs from lava ({@value #PILOT_ENV}{@code =leave}). */
        final boolean leaves;
        /** Consecutive pod ticks touching lava, and the state of a climb out of it. */
        int touchStreak;

        boolean fleeing;
        int fleeFromY;
        int clearTicks;
        int fleeTicks;
        boolean fledInVain;
        /** The trapped pilot has pressed the lining key and waits for the lining to finish. */
        boolean liningOut;

        int liningOuts;
        /** Bricks (rack and pack) at the last tick, and the ones the shield burned: a drop on a tick that touches lava, or follows one, is the glaze's. */
        int lastBrickTotal;

        int glazeBricks;
        boolean wasTouching;
        boolean glazeDry;
        /** The bot let go of the drill for the brace, which is burning ore into hull or waiting for the drill to stop. */
        boolean bracing;
        /** Pod ticks spent letting go of the drill for the brace, ore the brace burned and its value in dollars, and whether it ever found the bay empty. */
        int braceTicks;

        int braceOre;
        int braceValue;
        boolean braceDry;
        boolean braceDear;
        int lastCargoUsed;
        int lastCargoValue;

        final Arrival<PodEntity> pod = new Arrival<>("pod", "the far chunk ticks");

        int startY;
        /** What the cab lets the pilot read on this tick (#502): the plate's text and the scanner's window. Always true without the decay. */
        boolean plateReadable = true;

        boolean scannerReadable = true;
        /** Pod ticks with the decay on, and the ones of them in which the plate was dark or jumping. */
        int decayTicks;

        int darkPlateTicks;

        @Nullable
        Outcome outcome;

        String cause = "";
        float startHull;
        float endHull;
        float endPilotHealth;
        float lavaHull;
        float lavaPilot;
        /** The worst single tick of hull loss that lava did not cause (a fall, gas, the crust), and the Y it happened at. */
        float biggestOtherHit;

        int biggestOtherHitY;
        int tanks = 1;
        int pilotTicks;
        int sidesteps;
        /** Sidesteps the bot began because the pod stood still on a refused slab (Company rock, or a liner or lining that held it), not for a pocket of gas. */
        int sidestepsForStall;
        /** Sidesteps begun, finished or not: a bore with none never left its column. */
        int sidestepsBegun;
        /** Blasting charges set (#509), the pod tick the live one was set on, the Y the pod was at, and whether the bot is hovering clear of it. */
        int charges;

        int chargeSetTick;
        double chargeBaseY;
        boolean charging;
        int lowestFeetY = Integer.MAX_VALUE;
        int lastProgressTick;

        Phase phase = Phase.DOWN;
        int idleTicks;
        Side side = Side.EAST;
        Side lastSide = Side.WEST;
        int lastSideY = Integer.MIN_VALUE;
        double sideStart;
        double lastAlong;
        final Set<Side> refused = EnumSet.noneOf(Side.class);

        boolean wantLining;
        /** The last gas scan showed a pocket in the next slab of the footprint, so the bot steps aside when the pod rests (gas {@code avoid} only). */
        boolean wantAvoid;

        int gasAvoids;
        /** Ticks that lost hull to a gas blast, and how many of them came while the bot sidestepped (the drill bored sideways, out of the scanner plane). */
        int gasHits;

        int gasHitsSideways;
        boolean braking;
        double prevVy;
        /** Hull lost, and hits over {@link #BIG_HIT_HULL}, by what dealt them; the cause of the latest loss is the cause of a death. */
        final float[] hullBy = new float[Cause.values().length];

        final int[] bigHitsBy = new int[Cause.values().length];
        Cause lastCause = Cause.OTHER;
        /**
         * The hull the pod had when the crust first took hull (#378), and what each earlier cause had cost it by then
         * ({@link #hullBy} at that moment, in {@link #broughtBy}); {@link #NO_CRUST} for a bore that never lost hull to
         * the crust.
         */
        float hullAtCrust = NO_CRUST;

        final float[] broughtBy = new float[Cause.values().length];
        /** The gas pockets within a blast of the pod at the end of the last tick: one that is gone now blew up this tick. */
        final Set<BlockPos> gasPockets = new HashSet<>();

        boolean wasLining;
        int liningSessions;
        int liningTicks;
        int bricksPlaced;
        int dryPresses;
        int startBricks;
        int startPack;
        int endPack;
        /** The bricks in the pilot's pack at the last tick the pilot was alive: a dead pilot's inventory is empty, which is not the same as bricks placed (#363). */
        int lastPack;
        /** Lava encounters that began with a lining asked for and not done (the pod was falling), just under a lining, and with none asked for. */
        int unservedTouches;

        int linedTouches;
        int unseenTouches;
        int lastPressY = Integer.MIN_VALUE;
        /** The liner's rings, and whether its rack ever ran out in the dive; {@link #linerAnchor} is where it counts from, which moves at each ring. */
        int linerRings;

        boolean linerRanDry;
        PodLiner.@Nullable Anchor linerAnchor;
        int endBricks;

        float lastHull;
        float lastHealth;
        long lastTouchTick = Long.MIN_VALUE / 2;

        @Nullable
        BlockPos lastScanned;

        final Map<BlockPos, Integer> shownAt = new HashMap<>();
        /** As {@link #shownAt}, for the cells a thermal tier scanner marks as lava. */
        final Map<BlockPos, Integer> thermalShownAt = new HashMap<>();

        /**
         * Slabs read on the way down, and of them those with an ore in view, in the pod's tier 1 slice and in main's
         * (#1507).
         */
        int slabsScanned;

        int slabsOreInView;
        int slabsOreInViewBefore;
        /** The ore blocks the tier 1 slice showed on the way down, and those main's tier 1 area would have (#1507). */
        final Set<BlockPos> oreSeen = new HashSet<>();

        final Set<BlockPos> oreSeenBefore = new HashSet<>();

        final List<Encounter> encounters = new ArrayList<>();

        Bore(
                int index,
                MockPlayer pilot,
                ServerLevel level,
                int centreX,
                int centreZ,
                int shaftBottomY,
                int lookahead,
                int linerTier,
                int sounderTier,
                int braceTier,
                int shieldTier,
                int coolantTier,
                boolean leaves) {
            this.index = index;
            this.pilot = pilot;
            this.level = level;
            this.centreX = centreX;
            this.centreZ = centreZ;
            this.shaftBottomY = shaftBottomY;
            this.lookahead = lookahead;
            this.linerTier = linerTier;
            this.sounderTier = sounderTier;
            this.braceTier = braceTier;
            this.shieldTier = shieldTier;
            this.coolantTier = coolantTier;
            this.leaves = leaves;
        }

        boolean done() {
            return outcome != null;
        }
    }

    /**
     * A stock Mole from the top of layer 1 to layer 2. The bores run side by side in chunks of their own and the test
     * ends when every one has an outcome, so a bore that cannot be finished must still end as stalled and not hang.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + BORE_TICK_BUDGET + 2000)
    public void aStockMoleBoresFromTheTopOfLayerOneToLayerTwoAndTheLavaIsCounted(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = TestLayers.level(helper, 1);
        int count = boreCount(helper);
        boolean smoke = REQUESTED_BORES == null || REQUESTED_BORES.isBlank();
        int measuredLookahead = positiveEnv(helper, LINING_ENV, REQUESTED_LINING, 0);
        int measuredLiner = positiveEnv(helper, LINER_ENV, REQUESTED_LINER, 0);
        if (measuredLiner > ComponentTrack.LINER.maxTier() || (measuredLiner > 0 && measuredLookahead > 0)) {
            throw helper.assertionException(Component.literal(LINER_ENV + " is a liner tier from 1 to "
                    + ComponentTrack.LINER.maxTier() + ", measured on its own without " + LINING_ENV));
        }
        if (REQUESTED_GAS_MODE == null) {
            throw helper.assertionException(Component.literal(
                    GAS_ENV + " is 'ignore', 'avoid', 'sounder1' or 'sounder', not '" + REQUESTED_GAS + "'"));
        }
        int measuredSounder = positiveEnv(helper, SOUNDER_ENV, REQUESTED_SOUNDER, 0);
        if (measuredSounder > ComponentTrack.SOUNDER.maxTier() || (measuredSounder > 0 && gas() != GasMode.IGNORE)) {
            throw helper.assertionException(
                    Component.literal(SOUNDER_ENV + " is a sounder tier from 1 to " + ComponentTrack.SOUNDER.maxTier()
                            + ", measured without " + GAS_ENV + " (the part is the bot's only gas sense)"));
        }
        int measuredBrace = positiveEnv(helper, BRACE_ENV, REQUESTED_BRACE, 0);
        if (measuredBrace > ComponentTrack.BRACE.maxTier()) {
            throw helper.assertionException(
                    Component.literal(BRACE_ENV + " is a brace tier from 1 to " + ComponentTrack.BRACE.maxTier()));
        }
        int measuredShield = positiveEnv(helper, SHIELD_ENV, REQUESTED_SHIELD, 0);
        if (measuredShield > ComponentTrack.HEAT_SHIELD.maxTier()) {
            throw helper.assertionException(Component.literal(
                    SHIELD_ENV + " is a heat shield tier from 1 to " + ComponentTrack.HEAT_SHIELD.maxTier()));
        }
        int measuredCoolant = positiveEnv(helper, COOLANT_ENV, REQUESTED_COOLANT, 0);
        if (measuredCoolant > ComponentTrack.COOLANT.maxTier()) {
            throw helper.assertionException(Component.literal(
                    COOLANT_ENV + " is a coolant system tier from 1 to " + ComponentTrack.COOLANT.maxTier()));
        }
        if (DECAY
                && (CONSOLE_TIER < 0
                        || CONSOLE_TIER > Chassis.MOLE.tierCap()
                        || CONSOLE_TIER > ComponentTrack.CONSOLE.maxTier())) {
            throw helper.assertionException(
                    Component.literal(CONSOLE_ENV + " is a console tier from 0 (the stock console, with the decay) to "
                            + Chassis.MOLE.tierCap() + " (the Mole's cap), not '" + REQUESTED_CONSOLE + "'"));
        }
        boolean leaves = "leave".equalsIgnoreCase(REQUESTED_PILOT);
        if (REQUESTED_PILOT != null
                && !REQUESTED_PILOT.isBlank()
                && !leaves
                && !"ignore".equalsIgnoreCase(REQUESTED_PILOT)) {
            throw helper.assertionException(
                    Component.literal(PILOT_ENV + " is 'ignore' or 'leave', not '" + REQUESTED_PILOT + "'"));
        }
        List<Bore> bores = new ArrayList<>();
        CharterId charter = null;
        for (int i = 0; i < count; i++) {
            MockPlayer pilot = MockPlayers.join(helper, "Bore pilot " + i);
            // Creative while the pilot waits inside the rock for the chunk to tick, where survival suffocates on a slow
            // runner; launch() makes it survival.
            pilot.player().setGameMode(GameType.CREATIVE);
            charter = joinTheCharter(helper, server, pilot, charter, i);
            int centreX = (FIRST_CHUNK_X + i * CHUNK_SPACING) * 16 + 8;
            int centreZ = CHUNK_Z * 16 + 8;
            // The pilot is in the chunk from the start, which keeps it loaded until the pod is ready.
            pilot.teleportTo(level, new Vec3(centreX, PILOT_WAIT_Y, centreZ), 0f, 0f);
            int shaftBottomY = !smoke ? NO_SHAFT : i == 0 ? SMOKE_CROSSING_Y : SMOKE_LAVA_Y;
            int lookahead = smoke ? (i == SMOKE_LINING_BORE ? SMOKE_LOOKAHEAD : 0) : measuredLookahead;
            bores.add(new Bore(
                    i,
                    pilot,
                    level,
                    centreX,
                    centreZ,
                    shaftBottomY,
                    lookahead,
                    smoke ? 0 : measuredLiner,
                    smoke ? 0 : measuredSounder,
                    smoke ? 0 : measuredBrace,
                    smoke ? 0 : measuredShield,
                    smoke ? 0 : measuredCoolant,
                    !smoke && leaves));
        }
        long wallStart = System.nanoTime();
        boolean[] reported = {false};
        TestTicks.each(helper, () -> {
            if (reported[0]) {
                return;
            }
            for (Bore bore : bores) {
                if (bore.pod.isPresent() && !bore.done()) {
                    step(helper, bore);
                }
            }
            if (bores.stream().allMatch(Bore::done)) {
                reported[0] = true;
                report(bores, (System.nanoTime() - wallStart) / 1_000_000_000.0, helper.getTick());
                check(helper, bores, smoke);
                helper.succeed();
            }
        });
        List<BlockPos> probes = bores.stream()
                .map(bore -> new BlockPos(bore.centreX, PILOT_WAIT_Y, bore.centreZ))
                .toList();
        FarChunks.awaitEntityTicking(helper, level, probes, index -> launch(helper, server, bores.get(index)));
    }

    private static int parseTier(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static int boreCount(GameTestHelper helper) {
        return positiveEnv(helper, BORES_ENV, REQUESTED_BORES, SMOKE_BORES);
    }

    /** The whole number the environment variable {@code name} holds, 1 or more, or {@code unset} when it is absent. */
    private static int positiveEnv(GameTestHelper helper, String name, String value, int unset) {
        if (value == null || value.isBlank()) {
            return unset;
        }
        try {
            int number = Integer.parseInt(value.trim());
            if (number < 1) {
                throw new NumberFormatException();
            }
            return number;
        } catch (NumberFormatException e) {
            throw helper.assertionException(
                    Component.literal(name + " must be a whole number, 1 or more, not '" + value + "'"));
        }
    }

    /** The first pilot founds a charter and the rest join it, so a run of sixty bores leaves one charter in the world and not sixty. */
    static CharterId joinTheCharter(
            GameTestHelper helper, MinecraftServer server, MockPlayer pilot, @Nullable CharterId charter, int index) {
        ServerPlayer player = pilot.player();
        if (charter == null) {
            if (Charters.found(server, player.getUUID(), "Lava bore " + player.getScoreboardName())
                    .isPresent()) {
                throw helper.assertionException(Component.literal("the first pilot could not found a charter"));
            }
            return Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
        }
        ServerPlayer director = server.getPlayerList().getPlayers().stream()
                .filter(candidate -> Charters.charterOfOrThrow(server, candidate.getUUID())
                        .map(c -> c.id().equals(charter))
                        .orElse(false))
                .findFirst()
                .orElseThrow();
        if (Charters.apply(server, player.getUUID(), charter).isPresent()
                || Charters.approve(server, director.getUUID(), player.getUUID())
                        .isPresent()) {
            throw helper.assertionException(Component.literal("pilot " + index + " could not join the charter"));
        }
        return charter;
    }

    /** The chunk is entity-ticking: the pod goes on the rock at the top of the column, with a scanner, and the bot starts. */
    private static void launch(GameTestHelper helper, MinecraftServer server, Bore bore) {
        ServerLevel level = bore.level;
        int top = topOfTheRock(level, bore.centreX, bore.centreZ);
        int feetY = top + 1;
        if (bore.shaftBottomY != NO_SHAFT) {
            RoomCarver.carve(
                    level,
                    bore.centreX - 1,
                    bore.centreX,
                    bore.shaftBottomY,
                    top,
                    bore.centreZ - 1,
                    bore.centreZ,
                    Blocks.AIR);
            feetY = bore.shaftBottomY;
            if (bore.shaftBottomY == SMOKE_LAVA_Y) {
                // One lava block in the footprint, below the pod: the encounter and scanner path run whatever the seed
                // gave this chunk.
                RoomCarver.carve(
                        level,
                        bore.centreX,
                        bore.centreX,
                        SMOKE_LAVA_BLOCK_Y,
                        SMOKE_LAVA_BLOCK_Y,
                        bore.centreZ,
                        bore.centreZ,
                        Blocks.LAVA);
            }
        }
        // A tier 3 shield needs the Prospector's cap (#712); OddPods.DEEP_MOLE is the Mole's frame with that cap.
        PodEntity pod = TestEntities.create(
                Math.max(bore.shieldTier, bore.coolantTier) > CHASSIS.tierCap()
                        ? OddPods.DEEP_MOLE_TYPE
                        : PodRegistry.typeOf(CHASSIS),
                level);
        pod.setPos(bore.centreX, feetY, bore.centreZ);
        level.addFreshEntity(pod);
        ScannerPods.fit(server, bore.pilot.player(), pod, SCANNER_TIER);
        if (bore.lookahead > 0) {
            ScannerPods.fit(server, bore.pilot.player(), pod, ComponentTrack.SPOIL_HOPPER, 1);
        }
        bore.pilot.player().setGameMode(GameType.SURVIVAL);
        if (!bore.pilot.player().startRiding(pod)) {
            throw helper.assertionException(Component.literal("pilot " + bore.index + " could not mount the pod"));
        }
        if (bore.linerTier > 0) {
            ScannerPods.fit(server, bore.pilot.player(), pod, ComponentTrack.LINER, bore.linerTier);
        }
        if (bore.sounderTier > 0) {
            ScannerPods.fit(server, bore.pilot.player(), pod, ComponentTrack.SOUNDER, bore.sounderTier);
        }
        if (bore.braceTier > 0) {
            ScannerPods.fit(server, bore.pilot.player(), pod, ComponentTrack.BRACE, bore.braceTier);
        }
        if (bore.shieldTier > 0) {
            ScannerPods.fit(server, bore.pilot.player(), pod, ComponentTrack.HEAT_SHIELD, bore.shieldTier);
        }
        if (DECAY && CONSOLE_TIER > 0) {
            ScannerPods.fit(server, bore.pilot.player(), pod, ComponentTrack.CONSOLE, CONSOLE_TIER);
        }
        if (bore.coolantTier > 0) {
            ScannerPods.fit(server, bore.pilot.player(), pod, ComponentTrack.COOLANT, bore.coolantTier);
            PodCoolant.setQuenches(pod, PodCoolant.capacity(pod));
            bore.lastQuenches = PodCoolant.quenches(pod);
        }
        if (bore.lookahead > 0
                || bore.linerTier > 0
                || bore.shieldTier > 0
                || (bore.leaves && REQUESTED_BRICKS != null)) {
            int bricks = positiveEnv(helper, BRICKS_ENV, REQUESTED_BRICKS, PodLiningTuning.DEFAULT.brickCapacity());
            PodLining.modify(pod, state -> new PodLining.State(0, bricks, 0, false, false));
            bore.startBricks = bricks;
            if ((bore.linerTier > 0 || bore.shieldTier > 0) && REQUESTED_PACK != null && !REQUESTED_PACK.isBlank()) {
                bore.startPack = positiveEnv(helper, PACK_ENV, REQUESTED_PACK, 0);
                bore.pilot.player().getInventory().add(new ItemStack(SlagBrick.item(), bore.startPack));
                bore.lastPack = bore.startPack;
            }
        }
        bore.lastBrickTotal = PodLining.of(pod).bricks() + bore.startPack;
        bore.startY = feetY;
        bore.startHull = pod.hull();
        bore.lastHull = pod.hull();
        bore.lastHealth = bore.pilot.player().getHealth();
        bore.lastProgressTick = 0;
        bore.pod.set(pod);
        bore.pilot.setInput(SPRINT);
    }

    /** The highest block in the columns of the bore. */
    private static int topOfTheRock(ServerLevel level, int centreX, int centreZ) {
        LayerChain.Band band = TestLayers.band(level, 1);
        for (int y = band.maxY() - 1; y >= band.minY(); y--) {
            for (int x = centreX - FOOTPRINT_WIDTH / 2; x < centreX - FOOTPRINT_WIDTH / 2 + FOOTPRINT_WIDTH; x++) {
                for (int z = centreZ - FOOTPRINT_WIDTH / 2; z < centreZ - FOOTPRINT_WIDTH / 2 + FOOTPRINT_WIDTH; z++) {
                    if (!level.getBlockState(new BlockPos(x, y, z)).isAir()) {
                        return y;
                    }
                }
            }
        }
        throw new IllegalStateException("no rock in the columns at " + centreX + ", " + centreZ);
    }

    // ---- one tick of one bore ----

    private static void step(GameTestHelper helper, Bore bore) {
        ServerPlayer player = bore.pilot.player();
        PodEntity pod = player.getVehicle() instanceof PodEntity ridden ? ridden : bore.pod.get();
        boolean through = TestLayers.isIn(player, 2);
        if (through && player.isAlive() && player.getVehicle() instanceof PodEntity crossed) {
            finish(bore, Outcome.SURVIVED, "", crossed);
            crossed.discard();
            bore.pilot.releaseInput();
            return;
        }
        bore.pod.replace(pod);
        bore.pilotTicks++;
        ServerLevel level = bore.level;
        boolean touching = LavaHazard.touchesLava(pod);
        boolean burning = player.isOnFire() || player.isInLava();
        bore.touchStreak = touching ? bore.touchStreak + 1 : 0;
        if (bore.coolantTier > 0) {
            int quenches = PodCoolant.quenches(pod);
            bore.coolantSpent += Math.max(0, bore.lastQuenches - quenches);
            bore.lastQuenches = quenches;
            bore.coolantDry |= quenches == 0;
        }
        if (bore.shieldTier > 0 && player.isAlive()) {
            int pack = packBricks(player);
            int bricks = PodLining.of(pod).bricks() + pack;
            bore.lastPack = pack;
            if (bricks < bore.lastBrickTotal && (touching || bore.wasTouching)) {
                bore.glazeBricks += bore.lastBrickTotal - bricks;
            }
            bore.glazeDry |= touching && pod.glazeBricks() == 0;
            bore.lastBrickTotal = bricks;
        }
        bore.wasTouching = touching;

        float hullLost = bore.lastHull - pod.hull();
        float healthLost = bore.lastHealth - player.getHealth();
        bore.lastHull = pod.hull();
        if (hullLost > 0 && touching) {
            bore.lavaHull += hullLost;
        } else if (hullLost > bore.biggestOtherHit) {
            bore.biggestOtherHit = hullLost;
            bore.biggestOtherHitY = pod.blockPosition().getY();
        }
        boolean inCrust =
                pod.blockPosition().getY() <= TestLayers.band(level, 1).minY() + CRUST_BAND;
        Cause cause = touching
                ? Cause.LAVA
                : gasPocketVanished(level, bore)
                        ? Cause.GAS
                        : blastTick(bore, pod)
                                ? Cause.CHARGE
                                : -bore.prevVy > LANDING_SINK ? Cause.LANDING : inCrust ? Cause.CRUST : Cause.OTHER;
        if (hullLost > 0) {
            if (cause == Cause.CRUST && bore.hullAtCrust == NO_CRUST) {
                bore.hullAtCrust = pod.hull() + hullLost;
                System.arraycopy(bore.hullBy, 0, bore.broughtBy, 0, bore.hullBy.length);
            }
            bore.hullBy[cause.ordinal()] += hullLost;
            bore.lastCause = cause;
            if (cause == Cause.GAS) {
                bore.gasHits++;
                if (bore.phase == Phase.SIDEWAYS) {
                    bore.gasHitsSideways++;
                }
            }
            if (hullLost > BIG_HIT_HULL) {
                bore.bigHitsBy[cause.ordinal()]++;
            }
        }
        bore.prevVy = pod.getDeltaMovement().y;
        noteGasPockets(level, pod, bore);
        if (healthLost > 0 && (touching || burning)) {
            bore.lavaPilot += healthLost;
        }

        if (touching) {
            if (helper.getTick() - bore.lastTouchTick > ENCOUNTER_GAP_TICKS) {
                bore.encounters.add(encounter(level, pod, bore));
                if (bore.wantLining) {
                    bore.unservedTouches++;
                } else if (bore.lastPressY - pod.blockPosition().getY() >= 0
                        && bore.lastPressY - pod.blockPosition().getY() <= RECENT_PRESS_SLABS) {
                    bore.linedTouches++;
                } else {
                    bore.unseenTouches++;
                }
            }
            bore.lastTouchTick = helper.getTick();
            Encounter current = bore.encounters.getLast();
            current.ticks++;
            current.hullLost += Math.max(0f, hullLost);
        }
        bore.lastHealth = player.getHealth();
        boolean pilotDead = !player.isAlive();
        if (pilotDead || pod.hull() <= 0f) {
            boolean lava = touching || burning || helper.getTick() - bore.lastTouchTick <= ENCOUNTER_GAP_TICKS;
            finish(
                    bore,
                    Outcome.DIED,
                    (pilotDead && pod.hull() > 0f ? "pilot" : "pod") + (lava ? " in lava" : " other"),
                    pod);
            pod.discard();
            bore.pilot.releaseInput();
            return;
        }

        int feetY = pod.blockPosition().getY();
        if (feetY < bore.lowestFeetY) {
            bore.lowestFeetY = feetY;
            bore.lastProgressTick = bore.pilotTicks;
        }
        boolean lining = PodLining.working(pod);
        if (lining) {
            bore.liningTicks++;
        } else if (bore.wasLining) {
            bore.bricksPlaced += PodLining.of(pod).used();
        }
        bore.wasLining = lining;
        if (bore.linerTier > 0) {
            noteLiner(bore, pod);
        }
        if (bore.braceTier > 0) {
            noteBrace(bore, pod);
        }
        noteDecay(bore, pod, level);
        if (bore.phase == Phase.DOWN && !Objects.equals(pod.blockPosition(), bore.lastScanned)) {
            bore.lastScanned = pod.blockPosition();
            ScanSlice thermal = noteLavaInView(level, pod, bore, feetY);
            noteOreInView(level, pod, bore);
            bore.wantLining = bore.lookahead > 0 && bore.scannerReadable && lavaWithin(thermal, bore.lookahead);
            bore.wantAvoid = bore.sounderTier > 0
                    ? bore.plateReadable && soundsPocket(pod, bore.sounderTier)
                    : switch (gas()) {
                        case IGNORE -> false;
                        case AVOID -> gasInNextSlab(level, pod);
                        case SOUNDER1, SOUNDER ->
                            podHasGas(level, footprintSlab(pod, 0, 0, -1))
                                    || (gas() == GasMode.SOUNDER1 && podHasGas(level, footprintSlab(pod, 0, 0, -2)));
                    };
        }
        if (pod.fuel() < REFUEL_BELOW_PERCENT) {
            pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            pod.setStranded(false);
            bore.tanks++;
        }
        if (bore.pilotTicks - bore.lastProgressTick > NO_PROGRESS_TICKS || bore.pilotTicks > BORE_TICK_BUDGET) {
            finish(
                    bore,
                    Outcome.STALLED,
                    "no progress at " + pod.position() + " onGround " + pod.onGround() + " drilling " + pod.drilling()
                            + " phase " + bore.phase + " side " + bore.side + " stranded " + pod.stranded() + " fuel "
                            + pod.fuel() + " hcol " + pod.horizontalCollision
                            + " delta " + pod.getDeltaMovement() + " input " + player.getLastClientInput() + " yaw "
                            + player.getYRot() + "/" + pod.getYRot() + " below " + cellsBelow(level, pod),
                    pod);
            pod.discard();
            bore.pilot.releaseInput();
            return;
        }
        drive(bore, pod);
    }

    /**
     * What the cab shows the pilot on this tick under the signal decay (#502), judged by the same function and cell the
     * client draws with: the plate (the sounder's line, the brace's prompt, the crust warning) and the scanner's window
     * (the lava the lining bot looks for). A glance at a dark or jumping instrument reads nothing. The hull lamp and
     * the burning lamp are never dark, so the pilot that leaves lava is not touched by the decay.
     */
    private static void noteDecay(Bore bore, PodEntity pod, ServerLevel level) {
        bore.plateReadable = true;
        bore.scannerReadable = true;
        if (!DECAY) {
            return;
        }
        double intensity = SignalDecay.intensity(pod);
        if (intensity <= 0) {
            return;
        }
        long cell = Math.floorDiv(level.getGameTime(), (long) DecayCells.ticks());
        long seed = pod.getUUID().getLeastSignificantBits();
        bore.plateReadable =
                SignalDecay.fault(SignalDecay.Instrument.PLATE, intensity, seed, cell) == SignalDecay.Fault.NONE;
        bore.scannerReadable =
                SignalDecay.fault(SignalDecay.Instrument.SCANNER, intensity, seed, cell) == SignalDecay.Fault.NONE;
        bore.decayTicks++;
        if (!bore.plateReadable) {
            bore.darkPlateTicks++;
        }
    }

    /** The input the bot holds with the rotor off: sprint down, or the push of the sidestep it is in. */
    private static Input base(Bore bore) {
        return bore.phase == Phase.DOWN ? SPRINT : bore.side.input;
    }

    /** Holds the rotor on while the pod sinks faster than {@link #BRAKE_ABOVE_SINK}, and lets go once it is slower. */
    private static void brake(Bore bore, PodEntity pod) {
        boolean needed = !pod.onGround() && -pod.getDeltaMovement().y > BRAKE_ABOVE_SINK;
        if (needed || bore.braking) {
            bore.pilot.setInput(needed ? withRotor(base(bore)) : base(bore));
        }
        bore.braking = needed;
    }

    /** The liner works by itself, so the bot does nothing for it: it only counts the rings (the anchor the liner counts from moves, other than up with a climb) and notes a rack that ran out. */
    private static void noteLiner(Bore bore, PodEntity pod) {
        Optional<PodLiner.Anchor> anchor =
                Versioned.readable(pod, PodLiner.STATE).orElseThrow().anchor();
        if (anchor.isPresent()) {
            PodLiner.Anchor last = bore.linerAnchor;
            boolean climbed = last != null
                    && anchor.get().lowX() == last.lowX()
                    && anchor.get().lowZ() == last.lowZ()
                    && anchor.get().feetY() > last.feetY();
            if (last != null && !anchor.get().equals(last) && !climbed) {
                bore.linerRings++;
            }
            bore.linerAnchor = anchor.get();
        }
        bore.linerRanDry |= PodLining.of(pod).dry();
        if (bore.pilot.player().isAlive()) {
            bore.lastPack = packBricks(bore.pilot.player());
        }
    }

    /** What the bay holds, in dollars at the terminal's price. */
    private static int cargoValue(PodEntity pod) {
        return pod.cargo().entries().stream()
                .mapToInt(
                        entry -> OreRegistry.typeOf(entry.stack()).orElseThrow().value())
                .sum();
    }

    /** Counts the ore the brace burned (#378): a drop in the bay while it works, and what it was worth. */
    private static void noteBrace(Bore bore, PodEntity pod) {
        int used = pod.cargoUsed();
        if (bore.bracing && used < bore.lastCargoUsed) {
            bore.braceOre += bore.lastCargoUsed - used;
            bore.braceValue += bore.lastCargoValue - cargoValue(pod);
        }
        bore.lastCargoUsed = used;
        bore.lastCargoValue = cargoValue(pod);
        PodBrace.Patching patching = PodBrace.status(pod, true).patching();
        bore.braceDry |= patching == PodBrace.Patching.NO_ORE;
        bore.braceDear |= patching == PodBrace.Patching.NO_CHEAP_ORE;
    }

    /**
     * The brace bot (#378): when the HUD says the brace waits for the drill or works, and the pod rests, lets go of the
     * drill so the part can burn ore for hull, and sprints again when the part is done. Returns whether the bot is
     * holding back. With an empty bay it drills on.
     */
    private static boolean braceIfAsked(Bore bore, PodEntity pod) {
        // A pilot already letting go waits through a dark plate; one who has not let go acts only on a prompt it
        // can read.
        boolean asked = PodBrace.status(pod, true).patching() == PodBrace.Patching.WORKING
                && (bore.bracing || bore.plateReadable);
        if (asked && bore.phase == Phase.DOWN && pod.onGround()) {
            if (!bore.bracing) {
                bore.bracing = true;
                bore.pilot.releaseInput();
            }
            bore.braceTicks++;
            bore.idleTicks = 0;
            return true;
        }
        if (bore.bracing) {
            bore.bracing = false;
            bore.pilot.setInput(SPRINT);
        }
        return false;
    }

    /**
     * The pilot that runs from lava (#482). It reacts {@link #REACTION_TICKS} ticks into a contact: with the rotor it
     * climbs until it has been clear of lava for {@link #CLEAR_TICKS} ticks and is {@link #FLEE_RISE} slabs above the
     * contact, and then turns back: the bore ends alive. A shielded pod runs in the same way, with the glaze paying for
     * the climb. A pilot still in lava after {@link #FLEE_GIVE_UP_TICKS} ticks of climbing is trapped: it lines, as by
     * hand, and drills on. Returns whether the pilot is climbing, lining or has turned back.
     */
    private static boolean leaveLava(Bore bore, PodEntity pod) {
        if (bore.liningOut) {
            bore.idleTicks = 0;
            if (PodLining.working(pod)) {
                return true;
            }
            bore.liningOut = false;
            bore.pilot.setInput(SPRINT);
            return false;
        }
        if (!bore.fleeing) {
            if (bore.touchStreak < REACTION_TICKS || bore.fledInVain) {
                return false;
            }
            bore.fleeing = true;
            bore.fleeFromY = pod.blockPosition().getY();
            bore.clearTicks = 0;
            bore.fleeTicks = 0;
            bore.phase = Phase.DOWN;
            bore.braking = false;
        }
        bore.fleeTicks++;
        bore.clearTicks = bore.touchStreak > 0 ? 0 : bore.clearTicks + 1;
        if (bore.clearTicks >= CLEAR_TICKS && pod.blockPosition().getY() >= bore.fleeFromY + FLEE_RISE) {
            finish(bore, Outcome.TURNED_BACK, "turned back", pod);
            pod.discard();
            bore.pilot.releaseInput();
            return true;
        }
        bore.idleTicks = 0;
        if (bore.fleeTicks > FLEE_GIVE_UP_TICKS) {
            bore.fleeing = false;
            bore.fledInVain = true;
            bore.touchStreak = 0;
            bore.pilot.releaseInput();
            PodLining.toggle(bore.pilot.player());
            if (PodLining.working(pod)) {
                bore.liningOut = true;
                bore.liningOuts++;
                return true;
            }
            bore.pilot.setInput(SPRINT);
            return false;
        }
        bore.pilot.setInput(ROTOR);
        return true;
    }

    /** The bot: sprint down; on a refused slab, move two blocks to a side and sprint down again. */
    private static void drive(Bore bore, PodEntity pod) {
        if (bore.charging && hoverClearOfCharge(bore, pod)) {
            return;
        }
        if (BRAKING) {
            brake(bore, pod);
        }
        if (bore.braceTier > 0 && braceIfAsked(bore, pod)) {
            return;
        }
        if (HEED
                && bore.braceTier == 0
                && bore.plateReadable
                && PodBrace.status(pod, true).warning().isPresent()) {
            finish(bore, Outcome.TURNED_BACK, "read the crust warning", pod);
            pod.discard();
            bore.pilot.releaseInput();
            return;
        }
        if (bore.leaves && leaveLava(bore, pod)) {
            return;
        }
        if (bore.phase == Phase.DOWN && bore.wantAvoid && pod.onGround() && stepAsideFromGas(bore, pod)) {
            return;
        }
        if (bore.lookahead > 0 && lineIfAsked(bore, pod)) {
            return;
        }
        switch (bore.phase) {
            case DOWN -> {
                bore.idleTicks = pod.onGround() && !pod.drilling() ? bore.idleTicks + 1 : 0;
                if (bore.idleTicks >= STUCK_TICKS) {
                    if (CHARGES && bore.shaftBottomY == NO_SHAFT) {
                        if (podHasCompanyRock(pod) && setCharge(bore, pod)) {
                            return;
                        }
                        if (!podHasCompanyRock(pod) && bore.idleTicks < STUCK_TICKS * WAIT_FOR_NO_ROCK) {
                            // Not Company rock: the liner or the lining holds the pod still. A bot that blasts waits
                            // for it as a pilot does, and sidesteps only after a long stall.
                            break;
                        }
                    }
                    bore.refused.clear();
                    bore.sidestepsForStall++;
                    startSidestep(
                            bore, pod, firstSide(bore, pod, pod.blockPosition().getY() == bore.lastSideY));
                }
            }
            case SIDEWAYS -> {
                double moved = bore.side.along(pod) - bore.sideStart;
                if (moved >= SIDE_STEP - 0.05) {
                    bore.phase = Phase.DOWN;
                    bore.lastSide = bore.side;
                    bore.lastSideY = pod.blockPosition().getY();
                    bore.sidesteps++;
                    bore.idleTicks = 0;
                    bore.pilot.setInput(SPRINT);
                    return;
                }
                boolean still = Math.abs(bore.side.along(pod) - bore.lastAlong) < 1e-4 && !pod.drilling();
                bore.lastAlong = bore.side.along(pod);
                bore.idleTicks = still ? bore.idleTicks + 1 : 0;
                if (bore.idleTicks >= STUCK_TICKS) {
                    // The slab beside the pod is refused (company rock): try another side from where the pod is.
                    bore.refused.add(bore.side);
                    Side next = firstSide(bore, pod, true);
                    if (bore.refused.contains(next)) {
                        bore.phase = Phase.DOWN;
                        bore.idleTicks = 0;
                        bore.pilot.setInput(SPRINT);
                    } else {
                        startSidestep(bore, pod, next);
                    }
                }
            }
        }
    }

    /**
     * The lining bot: when the last scan asked for lining and the pod rests on its slab, presses the lining key once.
     * Returns whether the pod is lining, in which case the bot waits and does not count the stillness as a refused
     * slab.
     */
    private static boolean lineIfAsked(Bore bore, PodEntity pod) {
        if (!PodLining.working(pod) && bore.wantLining && pod.onGround()) {
            bore.wantLining = false;
            bore.lastPressY = pod.blockPosition().getY();
            PodLining.toggle(bore.pilot.player());
            if (PodLining.working(pod)) {
                bore.liningSessions++;
            } else if (PodLining.of(pod).dry()) {
                bore.dryPresses++;
            }
        }
        if (PodLining.working(pod)) {
            bore.idleTicks = 0;
            return true;
        }
        return false;
    }

    /**
     * What the pilot reads off the sounder part's HUD line (#373): tier 1 steps aside when it shows a pocket at all
     * (the part reaches 2 slabs down), tier 2 when the pocket is in the next slab, since its reach is 4 and a pocket
     * that far down needs no step yet.
     */
    private static boolean soundsPocket(PodEntity pod, int tier) {
        int down = PodSounder.reading(pod).map(PodSounder.State::down).orElse(0);
        return tier == 1 ? down > 0 : down == 1;
    }

    /**
     * What the pilot sees on a scanner of the gas tier: true when the slice (one block thick, in the pod's facing
     * plane) shows a gas pocket in a cell of the slab the drill bores next. A pocket in the footprint's other column is
     * out of the plane and unseen, as it is for a player.
     */
    private static boolean gasInNextSlab(ServerLevel level, PodEntity pod) {
        ScanSlice gas = ScanSlice.scan(
                new LoadedBlocks(level),
                pod.blockPosition(),
                pod.getDirection(),
                GAS_TIER,
                pod.chassis(),
                Set.of(),
                ScanSlice.FindReach.NONE);
        // The scan runs when the pod enters a block, which may be in a fall; the pod will rest on its block, so the
        // next slab is the one under it.
        Direction facing = pod.getDirection();
        BlockPos origin = pod.blockPosition();
        for (BlockPos cell : footprintSlab(pod, 0, 0, -1)) {
            int dx = cell.getX() - origin.getX();
            int dz = cell.getZ() - origin.getZ();
            int lateral = facing.getAxis() == Direction.Axis.Z ? dx : dz;
            int ahead = dx * facing.getStepX() + dz * facing.getStepZ();
            if (lateral == 0 && gas.area().contains(ahead, -1) && gas.cell(ahead, -1) == ScanSlice.Cell.GAS) {
                return true;
            }
        }
        return false;
    }

    /** Steps two blocks to a side that keeps the pod near its first column, so the drill does not bore the pocket. False when no side is free. */
    private static boolean stepAsideFromGas(Bore bore, PodEntity pod) {
        bore.wantAvoid = false;
        Side first = firstSide(bore, pod, pod.blockPosition().getY() == bore.lastSideY);
        // The tier 2 bound looks at the sides in turn for one whose bore and landing are clear of gas; the others take
        // the side they would have taken.
        // The part of tier 2 does the same from its own marks: the sides it shows a pocket on are not taken.
        boolean looksAside = gas() == GasMode.SOUNDER || bore.sounderTier == 2;
        List<Side> candidates =
                looksAside ? List.of(first, first.turnedRight(), first.turnedLeft(), first.opposite()) : List.of(first);
        for (Side side : candidates) {
            double after = side.dx != 0
                    ? pod.getX() + side.dx * SIDE_STEP - bore.centreX
                    : pod.getZ() + side.dz * SIDE_STEP - bore.centreZ;
            boolean pocketAside = gas() == GasMode.SOUNDER
                    ? gasOnTheWay(bore.level, pod, side)
                    : bore.sounderTier == 2
                            && PodSounder.reading(pod).orElseThrow().marks(side.direction());
            if (bore.refused.contains(side) || Math.abs(after) > MAX_DRIFT || pocketAside) {
                continue;
            }
            startSidestep(bore, pod, side);
            bore.gasAvoids++;
            return true;
        }
        return false;
    }

    /** The low corner of the footprint on one axis for a pod at {@code at}, as {@code PodFootprint} works it out. */
    private static int lowCorner(double at) {
        return Mth.floor(at - FOOTPRINT_WIDTH / 2.0 + 0.5);
    }

    /** The cells of the footprint square shifted by {@code dx}, {@code dz} blocks and {@code dy} blocks down from the pod's feet. */
    private static List<BlockPos> footprintSlab(PodEntity pod, int dx, int dz, int dy) {
        List<BlockPos> cells = new ArrayList<>();
        for (int x = 0; x < FOOTPRINT_WIDTH; x++) {
            for (int z = 0; z < FOOTPRINT_WIDTH; z++) {
                cells.add(new BlockPos(
                        lowCorner(pod.getX()) + x + dx,
                        pod.blockPosition().getY() + dy,
                        lowCorner(pod.getZ()) + z + dz));
            }
        }
        return cells;
    }

    private static boolean podHasGas(ServerLevel level, List<BlockPos> cells) {
        return cells.stream().anyMatch(pos -> level.getBlockState(pos).is(HazardBlocks.GAS_POCKET));
    }

    /** The sounder bound: a gas pocket in the two blocks the drill bores to that side (the pod's height) or in the next slab under where it ends up. */
    private static boolean gasOnTheWay(ServerLevel level, PodEntity pod, Side side) {
        for (int step = 1; step <= SIDE_STEP; step++) {
            for (int up = 0; up < POD_HEIGHT; up++) {
                if (podHasGas(level, footprintSlab(pod, side.dx * step, side.dz * step, up))) {
                    return true;
                }
            }
        }
        return podHasGas(level, footprintSlab(pod, side.dx * SIDE_STEP, side.dz * SIDE_STEP, -1));
    }

    private static @Nullable GasMode parseGas(String value) {
        if (value == null || value.isBlank()) {
            return GasMode.IGNORE;
        }
        for (GasMode mode : GasMode.values()) {
            if (mode.name().equalsIgnoreCase(value.trim())) {
                return mode;
            }
        }
        return null;
    }

    /** True when the thermal slice marks lava, bright or near, within {@code slabs} below the pod's feet and {@link #LINING_REACH} blocks along the plane. */
    private static boolean lavaWithin(ScanSlice thermal, int slabs) {
        for (int up = 0; up >= -slabs; up--) {
            for (int ahead = -LINING_REACH; ahead <= LINING_REACH; ahead++) {
                ScanSlice.Cell cell = thermal.cell(ahead, up);
                if (cell == ScanSlice.Cell.LAVA || cell == ScanSlice.Cell.LAVA_NEAR) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double hullLostToAll(Bore bore) {
        double sum = 0;
        for (float lost : bore.hullBy) {
            sum += lost;
        }
        return sum;
    }

    private static boolean podHasCompanyRock(PodEntity pod) {
        ServerLevel level = (ServerLevel) pod.level();
        return footprintSlab(pod, 0, 0, -1).stream()
                .anyMatch(pos -> level.getBlockState(pos).is(HazardBlocks.UNDIGGABLE));
    }

    /** The pilot sets a blasting charge as a player does: the item in the hand, a right click. True when it was set; a refusal leaves the item and the bot goes round. */
    private static boolean setCharge(Bore bore, PodEntity pod) {
        ServerPlayer player = bore.pilot.player();
        player.getInventory()
                .setItem(
                        player.getInventory().getSelectedSlot(),
                        new ItemStack(RepairRegistry.item(Consumable.BLASTING_CHARGE)));
        player.getCooldowns()
                .removeCooldown(
                        player.getCooldowns().getCooldownGroup(player.getItemInHand(InteractionHand.MAIN_HAND)));
        if (!player.gameMode
                .useItem(
                        player,
                        player.level(),
                        player.getItemInHand(InteractionHand.MAIN_HAND),
                        InteractionHand.MAIN_HAND)
                .consumesAction()) {
            player.getInventory().clearContent();
            return false;
        }
        bore.charges++;
        bore.charging = true;
        bore.chargeSetTick = pod.tickCount;
        bore.chargeBaseY = pod.getY();
        bore.idleTicks = 0;
        return true;
    }

    /**
     * The bot holds the rotor while it is under {@code chargeReach} (and a margin) above the charge, and lets go above
     * it, until the fuse has run out and the blast has gone. Returns whether it is still hovering; once it is not, the
     * bot drills on and brakes in the drop as it always does.
     */
    private static boolean hoverClearOfCharge(Bore bore, PodEntity pod) {
        if (!chargeBurning(bore, pod)) {
            bore.charging = false;
            bore.pilot.setInput(SPRINT);
            return false;
        }
        bore.idleTicks = 0;
        if (pod.getY() < bore.chargeBaseY + RepairTuning.DEFAULT.chargeReach() + HOVER_MARGIN) {
            bore.pilot.setInput(ROTOR);
        } else {
            bore.pilot.releaseInput();
        }
        return true;
    }

    private static boolean chargeBurning(Bore bore, PodEntity pod) {
        return pod.tickCount - bore.chargeSetTick <= RepairTuning.DEFAULT.chargeFuseTicks() + BLAST_WINDOW_TICKS;
    }

    /** True on the ticks where a hull loss is the charge's: the blast comes on the pod tick the fuse runs out. */
    private static boolean blastTick(Bore bore, PodEntity pod) {
        int age = pod.tickCount - bore.chargeSetTick;
        return bore.charges > 0
                && age >= RepairTuning.DEFAULT.chargeFuseTicks() - 1
                && age <= RepairTuning.DEFAULT.chargeFuseTicks() + BLAST_WINDOW_TICKS;
    }

    private static void startSidestep(Bore bore, PodEntity pod, Side side) {
        bore.sidestepsBegun++;
        bore.phase = Phase.SIDEWAYS;
        bore.side = side;
        bore.sideStart = side.along(pod);
        bore.lastAlong = bore.sideStart;
        bore.idleTicks = 0;
        side.face(pod);
        bore.pilot.setInput(side.input);
    }

    /**
     * The side to step to: at a new depth the one the bot did not take last time; at the depth of the last sidestep,
     * where the column it reached is refused too, on in the same direction, then to the sides, then back. Never a side
     * that takes the pod more than {@link #MAX_DRIFT} blocks from its first column, and never one already refused from
     * here. If every side is refused the answer is one that is, and the caller gives up this attempt.
     */
    private static Side firstSide(Bore bore, PodEntity pod, boolean sameDepth) {
        Side last = bore.lastSide;
        Side[] order = sameDepth
                ? new Side[] {last, last.turnedRight(), last.turnedLeft(), last.opposite()}
                : new Side[] {last.opposite(), last.turnedRight(), last.turnedLeft(), last};
        for (Side side : order) {
            double after = side.dx != 0
                    ? pod.getX() + side.dx * SIDE_STEP - bore.centreX
                    : pod.getZ() + side.dz * SIDE_STEP - bore.centreZ;
            if (!bore.refused.contains(side) && Math.abs(after) <= MAX_DRIFT) {
                return side;
            }
        }
        return order[0];
    }

    /** For the message of a stalled bore only: what is under the pod, and whether the drill may change it (it refuses at an unloaded chunk edge). */
    private static List<String> cellsBelow(ServerLevel level, PodEntity pod) {
        int lowX = lowCorner(pod.getX());
        int lowZ = lowCorner(pod.getZ());
        int y = pod.blockPosition().getY() - 1;
        List<String> cells = new ArrayList<>();
        for (int x = lowX; x < lowX + FOOTPRINT_WIDTH; x++) {
            for (int z = lowZ; z < lowZ + FOOTPRINT_WIDTH; z++) {
                BlockPos pos = new BlockPos(x, y, z);
                cells.add(BuiltInRegistries.BLOCK
                                .getKey(level.getBlockState(pos).getBlock())
                                .getPath()
                        + (LoadedBlocks.isLoaded(level, pos.north())
                                        && LoadedBlocks.isLoaded(level, pos.south())
                                        && LoadedBlocks.isLoaded(level, pos.east())
                                        && LoadedBlocks.isLoaded(level, pos.west())
                                ? ""
                                : "(edge)"));
            }
        }
        return cells;
    }

    /** The gas pockets within a blast of the pod now, for {@link #gasPocketVanished} next tick. */
    private static void noteGasPockets(ServerLevel level, PodEntity pod, Bore bore) {
        bore.gasPockets.clear();
        int reach = OreTuning.DEFAULT.blastRadius() + 1;
        BlockPos at = pod.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-reach, -reach, -reach), at.offset(reach, reach, reach))) {
            if (level.getBlockState(pos).is(HazardBlocks.GAS_POCKET)) {
                bore.gasPockets.add(pos.immutable());
            }
        }
    }

    /** True when a gas pocket that stood within a blast of the pod last tick is not there now: the drill mined it, and it vented. */
    private static boolean gasPocketVanished(ServerLevel level, Bore bore) {
        return bore.gasPockets.stream()
                .anyMatch(pos -> !level.getBlockState(pos).is(HazardBlocks.GAS_POCKET));
    }

    private static int packBricks(ServerPlayer player) {
        int count = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(SlagBrick.item())) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static void finish(Bore bore, Outcome outcome, String cause, PodEntity pod) {
        bore.outcome = outcome;
        bore.cause = cause;
        bore.endHull = pod.hull();
        bore.endPilotHealth = bore.pilot.player().getHealth();
        bore.endBricks = PodLining.of(pod).bricks();
        bore.endPack = bore.pilot.player().isAlive() ? packBricks(bore.pilot.player()) : bore.lastPack;
    }

    // ---- ore ----

    /**
     * Counts the ore blocks in the tier 1 slice and in main's tier 1 area before #1507 ({@link #TIER_ONE_BEFORE}, the
     * new tier 2's) from the same spot, for the pacing row of the tier 1 change.
     */
    private static void noteOreInView(ServerLevel level, PodEntity pod, Bore bore) {
        bore.slabsScanned++;
        if (oreIn(level, pod, ScannerTuning.DEFAULT.area(SCANNER_TIER), bore.oreSeen)) {
            bore.slabsOreInView++;
        }
        if (oreIn(level, pod, TIER_ONE_BEFORE, bore.oreSeenBefore)) {
            bore.slabsOreInViewBefore++;
        }
    }

    /**
     * Adds each ore block of {@code area} round the pod, in its facing plane, to {@code seen}; true when there is one.
     */
    private static boolean oreIn(ServerLevel level, PodEntity pod, ScanArea area, Set<BlockPos> seen) {
        boolean any = false;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int up = area.up(); up >= -area.down(); up--) {
            for (int ahead = -area.halfWidth(); ahead <= area.halfWidth(); ahead++) {
                pos.set(pod.blockPosition()).move(pod.getDirection(), ahead).move(Direction.UP, up);
                if (level.isLoaded(pos) && level.getBlockState(pos).is(ScanSlice.ORES)) {
                    seen.add(pos.immutable());
                    any = true;
                }
            }
        }
        return any;
    }

    private static void reportOre(List<Bore> bores) {
        int slabs = bores.stream().mapToInt(b -> b.slabsScanned).sum();
        int now = bores.stream().mapToInt(b -> b.slabsOreInView).sum();
        int before = bores.stream().mapToInt(b -> b.slabsOreInViewBefore).sum();
        LOGGER.info(
                "[lava-bore] ore in view on the way down (#1507): tier 1 {} of {} slabs ({}), main's tier 1 area {} ({})",
                now,
                slabs,
                percent(now, slabs),
                before,
                percent(before, slabs));
        LOGGER.info(
                "[lava-bore] ore blocks seen per bore, tier 1:          {}",
                distribution(bores, b -> b.oreSeen.size()));
        LOGGER.info(
                "[lava-bore] ore blocks seen per bore, main's tier 1:   {}",
                distribution(bores, b -> b.oreSeenBefore.size()));
    }

    // ---- lava ----

    /**
     * Reads the scanner as the game does and notes each lava block it shows as open space, with how high the pod was
     * when it first did. Then reads a scanner of the thermal tier from the same spot, notes each lava block it marks as
     * lava, and returns that reading.
     */
    private static ScanSlice noteLavaInView(ServerLevel level, PodEntity pod, Bore bore, int feetY) {
        ScanSlice thermal = ScanSlice.scan(
                new LoadedBlocks(level),
                pod.blockPosition(),
                pod.getDirection(),
                THERMAL_TIER,
                pod.chassis(),
                Set.of(),
                ScanSlice.FindReach.NONE);
        ScanArea thermalArea = thermal.area();
        for (int up = thermalArea.up(); up >= -thermalArea.down(); up--) {
            for (int ahead = -thermalArea.halfWidth(); ahead <= thermalArea.halfWidth(); ahead++) {
                ScanSlice.Cell cell = thermal.cell(ahead, up);
                if (cell != ScanSlice.Cell.LAVA && cell != ScanSlice.Cell.LAVA_NEAR) {
                    continue;
                }
                // A marked cell, bright or near, stands for the lava in the plane or beside it: every lava block of
                // that band is shown.
                BlockPos inPlane =
                        pod.blockPosition().relative(pod.getDirection(), ahead).above(up);
                for (int offset = -LINING_REACH; offset <= LINING_REACH; offset++) {
                    BlockPos pos = inPlane.relative(pod.getDirection().getClockWise(), offset);
                    if (level.getFluidState(pos).is(FluidTags.LAVA)) {
                        bore.thermalShownAt.merge(pos.immutable(), feetY, Math::max);
                    }
                }
            }
        }
        Optional<ScanSlice> slice = ScanSlice.scan(new LoadedBlocks(level), pod, Set.of(), ScanSlice.FindReach.NONE);
        if (slice.isEmpty()) {
            throw new IllegalStateException("the pod has no working scanner");
        }
        ScanArea area = slice.get().area();
        Direction facing = pod.getDirection();
        BlockPos origin = pod.blockPosition();
        for (int up = area.up(); up >= -area.down(); up--) {
            for (int ahead = -area.halfWidth(); ahead <= area.halfWidth(); ahead++) {
                if (slice.get().cell(ahead, up) != ScanSlice.Cell.AIR) {
                    continue;
                }
                BlockPos pos = origin.relative(facing, ahead).above(up);
                if (level.getFluidState(pos).is(FluidTags.LAVA)) {
                    bore.shownAt.merge(pos.immutable(), feetY, Math::max);
                }
            }
        }
        return thermal;
    }

    /** The pod has just touched lava: the whole body of lava it touches, and the earliest slab at which the scanner had any of it in view. */
    private static Encounter encounter(ServerLevel level, PodEntity pod, Bore bore) {
        AABB box = pod.getBoundingBox().inflate(LavaHazard.TOUCH_REACH);
        Set<BlockPos> body = new HashSet<>();
        Set<BlockPos> touched = new HashSet<>();
        ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
        for (BlockPos pos : BlockPos.betweenClosed(
                BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (level.getFluidState(pos).is(FluidTags.LAVA) && body.add(pos.immutable())) {
                touched.add(pos.immutable());
                frontier.add(pos.immutable());
            }
        }
        while (!frontier.isEmpty() && body.size() < LAVA_BODY_LIMIT) {
            BlockPos from = frontier.poll();
            for (Direction direction : Direction.values()) {
                BlockPos next = from.relative(direction);
                if (level.getFluidState(next).is(FluidTags.LAVA) && body.add(next)) {
                    frontier.add(next);
                }
            }
        }
        int contactY = pod.blockPosition().getY();
        int ahead = slabsAhead(body, bore.shownAt, contactY);
        int contactAhead = slabsAhead(touched, bore.shownAt, contactY);
        int thermalAhead = slabsAhead(body, bore.thermalShownAt, contactY);
        int thermalContactAhead = slabsAhead(touched, bore.thermalShownAt, contactY);
        String zone =
                Zones.of(level, contactY).map(found -> found.id().getPath()).orElse("outside");
        return new Encounter(zone, contactY, ahead, contactAhead, thermalAhead, thermalContactAhead);
    }

    /** How many slabs above {@code contactY} the pod was when the scanner first had any of {@code cells} in view; -1 for never. */
    private static int slabsAhead(Set<BlockPos> cells, Map<BlockPos, Integer> shownAt, int contactY) {
        int shown = cells.stream()
                .map(shownAt::get)
                .filter(Objects::nonNull)
                .mapToInt(Integer::intValue)
                .max()
                .orElse(Integer.MIN_VALUE);
        return shown == Integer.MIN_VALUE ? -1 : shown - contactY;
    }

    // ---- the report ----

    private static void report(List<Bore> bores, double wallSeconds, long ticks) {
        int n = bores.size();
        long survived =
                bores.stream().filter(b -> b.outcome == Outcome.SURVIVED).count();
        long died = bores.stream().filter(b -> b.outcome == Outcome.DIED).count();
        long stalled = bores.stream().filter(b -> b.outcome == Outcome.STALLED).count();
        long diedInLava = bores.stream()
                .filter(b -> b.outcome == Outcome.DIED && b.cause.endsWith("in lava"))
                .count();
        long pilotsKilled = bores.stream()
                .filter(b -> b.outcome == Outcome.DIED && b.cause.startsWith("pilot"))
                .count();
        long touched = bores.stream().filter(b -> !b.encounters.isEmpty()).count();
        LOGGER.info(
                "[lava-bore] {} bores, {} columns of layer 1, stock Mole, tier {} scanner (reach {} ahead, {} up, {} down), in time = {} slabs; {} server ticks, {} s wall clock",
                n,
                n,
                SCANNER_TIER,
                ScannerTuning.DEFAULT.area(SCANNER_TIER).halfWidth(),
                ScannerTuning.DEFAULT.area(SCANNER_TIER).up(),
                ScannerTuning.DEFAULT.area(SCANNER_TIER).down(),
                IN_TIME_SLABS,
                ticks,
                String.format("%.1f", wallSeconds));
        LOGGER.info(
                "[lava-bore] outcome: survived {} of {} ({}), died {} (in lava {}, pilot first {}), stalled {}, turned back {}; bores that touched lava {} ({})",
                survived,
                n,
                percent(survived, n),
                died,
                diedInLava,
                pilotsKilled,
                stalled,
                bores.stream().filter(b -> b.outcome == Outcome.TURNED_BACK).count(),
                touched,
                percent(touched, n));
        reportOre(bores);
        reportLining(bores);
        reportLiner(bores);
        reportCrust(bores);
        reportBrace(bores);
        reportDecay(bores);
        reportSummary(bores);
        reportCoolant(bores);
        LOGGER.info("[lava-bore] hull lost to lava, per bore:   {}", distribution(bores, b -> b.lavaHull));
        LOGGER.info("[lava-bore] pilot health lost to lava:     {}", distribution(bores, b -> b.lavaPilot));
        List<Bore> through =
                bores.stream().filter(b -> b.outcome == Outcome.SURVIVED).toList();
        if (!through.isEmpty()) {
            LOGGER.info(
                    "[lava-bore] survivors, hull lost in all:   {}",
                    distribution(through, b -> b.startHull - b.endHull));
            LOGGER.info("[lava-bore] survivors, pilot hp left:      {}", distribution(through, b -> b.endPilotHealth));
        }
        List<Encounter> encounters =
                bores.stream().flatMap(b -> b.encounters.stream()).toList();
        long shown = encounters.stream().filter(Encounter::shownAtAll).count();
        long inTime = encounters.stream()
                .filter(e -> e.slabsShownAhead() >= IN_TIME_SLABS)
                .count();
        long inTimeForOne =
                encounters.stream().filter(e -> e.slabsShownAhead() >= 1).count();
        LOGGER.info(
                "[lava-bore] lava encounters: {} ({} per bore); in the scanner's view at all {} ({}), >= 1 slab ahead {} ({}), >= {} slabs ahead {} ({})",
                encounters.size(),
                String.format("%.2f", encounters.size() / (double) n),
                shown,
                percent(shown, encounters.size()),
                inTimeForOne,
                percent(inTimeForOne, encounters.size()),
                IN_TIME_SLABS,
                inTime,
                percent(inTime, encounters.size()));
        long contactInTime = encounters.stream()
                .filter(e -> e.contactCellsShownAhead() >= IN_TIME_SLABS)
                .count();
        long contactShown =
                encounters.stream().filter(e -> e.contactCellsShownAhead() >= 0).count();
        LOGGER.info(
                "[lava-bore] strict, the lava blocks actually touched: in view at all {} ({}), >= {} slabs ahead {} ({}). The figures above are for the whole connected body, an upper bound",
                contactShown,
                percent(contactShown, encounters.size()),
                IN_TIME_SLABS,
                contactInTime,
                percent(contactInTime, encounters.size()));
        long thermalContactInTime = encounters.stream()
                .filter(e -> e.thermalContactCellsShownAhead() >= IN_TIME_SLABS)
                .count();
        long thermalContactShown = encounters.stream()
                .filter(e -> e.thermalContactCellsShownAhead() >= 0)
                .count();
        long thermalInTime = encounters.stream()
                .filter(e -> e.thermalSlabsShownAhead() >= IN_TIME_SLABS)
                .count();
        ScanArea thermalArea = ScannerTuning.DEFAULT.area(THERMAL_TIER);
        LOGGER.info(
                "[lava-bore] thermal tier {} scanner (reach {} ahead, {} up, {} down) marks lava; tier {} shows it as open space. Strict, the lava blocks actually touched: in view at all {} ({}), >= {} slabs ahead {} ({}) against tier {}'s {} ({}). Whole connected body: >= {} slabs ahead {} ({}) against {} ({})",
                THERMAL_TIER,
                thermalArea.halfWidth(),
                thermalArea.up(),
                thermalArea.down(),
                SCANNER_TIER,
                thermalContactShown,
                percent(thermalContactShown, encounters.size()),
                IN_TIME_SLABS,
                thermalContactInTime,
                percent(thermalContactInTime, encounters.size()),
                SCANNER_TIER,
                contactInTime,
                percent(contactInTime, encounters.size()),
                IN_TIME_SLABS,
                thermalInTime,
                percent(thermalInTime, encounters.size()),
                inTime,
                percent(inTime, encounters.size()));
        LOGGER.info(
                "[lava-bore] hull lost per encounter:       {}; ticks touching lava per encounter: {}",
                distributionOf(encounters.stream().mapToDouble(e -> e.hullLost).toArray()),
                distributionOf(encounters.stream().mapToDouble(e -> e.ticks).toArray()));
        List<Encounter> firsts = bores.stream()
                .filter(b -> !b.encounters.isEmpty())
                .map(b -> b.encounters.getFirst())
                .toList();
        long firstInTime = firsts.stream()
                .filter(e -> e.slabsShownAhead() >= IN_TIME_SLABS)
                .count();
        LOGGER.info(
                "[lava-bore] first lava of a bore: {}; >= {} slabs ahead {} ({}); slabs ahead (-1 = never in view): {}",
                firsts.size(),
                IN_TIME_SLABS,
                firstInTime,
                percent(firstInTime, firsts.size()),
                distributionOf(
                        firsts.stream().mapToDouble(Encounter::slabsShownAhead).toArray()));
        int deepClaimTop = Zones.span(0, 192, 2).high();
        long firstThermalContactInTime = firsts.stream()
                .filter(e -> e.thermalContactCellsShownAhead() >= IN_TIME_SLABS)
                .count();
        LOGGER.info(
                "[lava-bore] first lava of a bore, thermal tier, the touched blocks: >= {} slabs ahead {} of {} ({}); slabs ahead (-1 = never in view): {}",
                IN_TIME_SLABS,
                firstThermalContactInTime,
                firsts.size(),
                percent(firstThermalContactInTime, firsts.size()),
                distributionOf(firsts.stream()
                        .mapToDouble(Encounter::thermalContactCellsShownAhead)
                        .toArray()));
        LOGGER.info(
                "[lava-bore] slabs bored in Deep Claim before the first lava (mean {}; 1 / that is the lava chance per slab, censored by the bores that end first); hull left when a bore ended in lava: {}",
                String.format(
                        "%.1f",
                        firsts.stream()
                                .filter(e -> e.zone().equals("deep_claim")
                                        || e.zone().equals("stone_benches"))
                                .mapToInt(e -> Math.max(0, deepClaimTop - e.contactY() + 1))
                                .average()
                                .orElse(0)),
                distribution(
                        bores.stream()
                                .filter(b -> b.outcome == Outcome.DIED && b.cause.endsWith("in lava"))
                                .toList(),
                        b -> b.endHull));
        Map<String, Long> byZone = new TreeMap<>();
        encounters.forEach(e -> byZone.merge(e.zone(), 1L, Long::sum));
        LOGGER.info("[lava-bore] encounters by zone (the first of each bore is the bulk): {}", byZone);
        for (Cause cause : Cause.values()) {
            LOGGER.info(
                    "[lava-bore] cause {}: hull lost {} per bore; {} hits over {} hull; {} deaths whose last loss it was; braking {}; gas {}",
                    cause,
                    String.format(
                            "%.1f",
                            bores.stream()
                                    .mapToDouble(b -> b.hullBy[cause.ordinal()])
                                    .average()
                                    .orElse(0)),
                    bores.stream().mapToInt(b -> b.bigHitsBy[cause.ordinal()]).sum(),
                    BIG_HIT_HULL,
                    bores.stream()
                            .filter(b -> b.outcome == Outcome.DIED && b.lastCause == cause)
                            .count(),
                    BRAKING ? "on" : "off",
                    gas().name().toLowerCase(Locale.ROOT));
        }
        LOGGER.info(
                "[lava-bore] causes are priority-ordered (lava, then gas, then charge, then landing, then crust): a tick takes one cause, so a tick with lava contact and a gas blast books all its hull to lava");
        LOGGER.info(
                "[lava-bore] gas {}: {} steps aside from a pocket per bore, {} ticks lost hull to a gas blast per bore ({} of them while sidestepping); {}",
                gas().name().toLowerCase(Locale.ROOT),
                String.format(
                        "%.1f",
                        bores.stream().mapToInt(b -> b.gasAvoids).average().orElse(0)),
                String.format(
                        "%.1f",
                        bores.stream().mapToInt(b -> b.gasHits).average().orElse(0)),
                String.format(
                        "%.1f",
                        bores.stream()
                                .mapToInt(b -> b.gasHitsSideways)
                                .average()
                                .orElse(0)),
                gas() == GasMode.SOUNDER || gas() == GasMode.SOUNDER1
                        ? "the bot knows every pocket of its footprint, "
                                + (gas() == GasMode.SOUNDER
                                        ? "its step and landing too: the tier 2 bound"
                                        : "2 slabs down: the tier 1 bound")
                                + " (no part reads this yet)"
                        : bores.getFirst().sounderTier > 0
                                ? "the bot reads the tier " + bores.getFirst().sounderTier
                                        + " seep sounder part: its HUD state and range, nothing else about gas"
                                : gas() == GasMode.IGNORE
                                        ? "the bot bores straight through"
                                        : "the bot reads a tier " + GAS_TIER + " scanner (the pod keeps its tier "
                                                + SCANNER_TIER + ")");
        LOGGER.info(
                "[lava-bore] the bot: {} sidesteps per bore, {} tanks per bore, {} pod ticks per bore",
                String.format(
                        "%.1f",
                        bores.stream().mapToInt(b -> b.sidesteps).average().orElse(0)),
                String.format(
                        "%.1f", bores.stream().mapToInt(b -> b.tanks).average().orElse(0)),
                String.format(
                        "%.0f",
                        bores.stream().mapToInt(b -> b.pilotTicks).average().orElse(0)));
        long straight = bores.stream().filter(b -> b.sidestepsBegun == 0).count();
        long straightThrough = bores.stream()
                .filter(b -> b.sidestepsBegun == 0 && b.outcome == Outcome.SURVIVED)
                .count();
        long noStall = bores.stream().filter(b -> b.sidestepsForStall == 0).count();
        LOGGER.info(
                "[lava-bore] straight shafts: {} of {} bores never left their column ({}), {} of them reached layer 2 ({} of all bores); {} never stepped aside from a refused slab ({}), which leaves out the steps a sounder bot takes round gas",
                straight,
                n,
                percent(straight, n),
                straightThrough,
                percent(straightThrough, n),
                noStall,
                percent(noStall, n));
        if (CHARGES) {
            long perBoreCost = Math.round(
                    bores.stream().mapToInt(b -> b.charges).average().orElse(0) * Consumable.BLASTING_CHARGE.price());
            LOGGER.info(
                    "[lava-bore] charges: {} per bore ({}), ${} each, ${} per bore; bores that set none {}; deaths whose last loss was a charge {}; hull lost to charges {} per bore; hull lost to the other causes {} per bore; {} sidesteps per bore left",
                    String.format(
                            "%.1f",
                            bores.stream().mapToInt(b -> b.charges).average().orElse(0)),
                    distributionOf(bores.stream().mapToDouble(b -> b.charges).toArray()),
                    Consumable.BLASTING_CHARGE.price(),
                    perBoreCost,
                    bores.stream().filter(b -> b.charges == 0).count(),
                    bores.stream()
                            .filter(b -> b.outcome == Outcome.DIED && b.lastCause == Cause.CHARGE)
                            .count(),
                    String.format(
                            "%.1f",
                            bores.stream()
                                    .mapToDouble(b -> b.hullBy[Cause.CHARGE.ordinal()])
                                    .average()
                                    .orElse(0)),
                    String.format(
                            "%.1f",
                            bores.stream()
                                    .mapToDouble(b -> hullLostToAll(b) - b.hullBy[Cause.CHARGE.ordinal()])
                                    .average()
                                    .orElse(0)),
                    String.format(
                            "%.1f",
                            bores.stream().mapToInt(b -> b.sidesteps).average().orElse(0)));
        }
        for (Bore b : bores) {
            LOGGER.info(
                    "[lava-bore] bore {}: {} {} lava hull {} pilot {} hull {}/{} hp {} encounters {} start y {} lowest y {} sidesteps {} tanks {} worst non-lava hit {} at y {}",
                    b.index,
                    b.outcome,
                    b.cause,
                    String.format("%.1f", b.lavaHull),
                    String.format("%.1f", b.lavaPilot),
                    String.format("%.1f", b.endHull),
                    String.format("%.0f", b.startHull),
                    String.format("%.1f", b.endPilotHealth),
                    b.encounters.stream()
                            .map(e -> e.zone() + "@" + e.contactY() + "(+" + e.slabsShownAhead() + ")")
                            .toList(),
                    b.startY,
                    b.lowestFeetY,
                    b.sidesteps,
                    b.tanks,
                    String.format("%.1f", b.biggestOtherHit),
                    b.biggestOtherHitY);
        }
        if (n >= VERDICT_FROM) {
            double rate = survived / (double) n;
            LOGGER.info(
                    "[lava-bore] verdict: survival {} of a stock Mole is {} the near-hopeless line of {}",
                    percent(survived, n),
                    rate < NEAR_HOPELESS_SURVIVAL ? "UNDER" : "at or over",
                    String.format("%.0f%%", NEAR_HOPELESS_SURVIVAL * 100));
        }
    }

    /**
     * The breach crust (#378): for each bore the crust hurt, the hull the pod brought to its first crust slab and the
     * hull the crust took, and for the bores it ended, what the brought hull had already lost to each cause. The crust
     * costs {@code thickness x crustHullDamage} in all (a slab each), so a pod that brings less than that cannot cross
     * it on the drill's hits alone.
     */
    private static void reportCrust(List<Bore> bores) {
        float row = PodTuning.DEFAULT.drill().crustHullDamage();
        float full = LayerTuning.DEFAULT.crustThickness() * row;
        List<Bore> hurt = bores.stream().filter(b -> b.hullAtCrust != NO_CRUST).toList();
        List<Bore> killed = bores.stream()
                .filter(b -> b.outcome == Outcome.DIED && b.lastCause == Cause.CRUST)
                .toList();
        LOGGER.info(
                "[lava-bore] crust: the full crust costs {} hull ({} slabs of {}); {} of {} bores lost hull to it; {} died of it as the last loss",
                full,
                LayerTuning.DEFAULT.crustThickness(),
                row,
                hurt.size(),
                bores.size(),
                killed.size());
        LOGGER.info(
                "[lava-bore] crust, every bore it hurt: hull brought {}; hull the crust took {}",
                distribution(hurt, b -> b.hullAtCrust),
                distribution(hurt, b -> b.hullBy[Cause.CRUST.ordinal()]));
        if (killed.isEmpty()) {
            return;
        }
        long short_ = killed.stream().filter(b -> b.hullAtCrust < full).count();
        LOGGER.info(
                "[lava-bore] crust deaths: hull brought {}; hull the crust took {}; brought under the full crust cost {} of {}; short by (full cost minus brought, floor 0) {}",
                distribution(killed, b -> b.hullAtCrust),
                distribution(killed, b -> b.hullBy[Cause.CRUST.ordinal()]),
                short_,
                killed.size(),
                distribution(killed, b -> Math.max(0f, full - b.hullAtCrust)));
        LOGGER.info(
                "[lava-bore] crust deaths, hull the brought pod had lost before the crust, per death: lava {} gas {} landing {} other {}; start hull {}",
                mean(killed, "%.1f", b -> b.broughtBy[Cause.LAVA.ordinal()]),
                mean(killed, "%.1f", b -> b.broughtBy[Cause.GAS.ordinal()]),
                mean(killed, "%.1f", b -> b.broughtBy[Cause.LANDING.ordinal()]),
                mean(killed, "%.1f", b -> b.broughtBy[Cause.OTHER.ordinal()]),
                mean(killed, "%.0f", b -> b.startHull));
        LOGGER.info(
                "[lava-bore] crust deaths summary: {} deaths, mean brought {}, mean crust took {}, {} short of the full crust cost",
                killed.size(),
                mean(killed, "%.1f", b -> b.hullAtCrust),
                mean(killed, "%.1f", b -> b.hullBy[Cause.CRUST.ordinal()]),
                short_);
    }

    private static String mean(List<Bore> bores, String format, ToDoubleFunction<Bore> value) {
        return String.format(format, bores.stream().mapToDouble(value).average().orElse(0));
    }

    /**
     * One line of the figures every column of a design table reads (#482): reach, bores that touched lava, lava
     * contacts and the ticks in lava for each bore, hull lost to lava for each bore, deaths by their last cause, and
     * the bricks used. Bricks are the rack and the pack that were spent, by the liner and the glaze together; the
     * glaze's share is the bricks that went on a tick touching lava or the one after, which counts a liner ring laid in
     * lava as the glaze's (rare).
     */
    private static void reportSummary(List<Bore> bores) {
        int n = bores.size();
        long reach = bores.stream().filter(b -> b.outcome == Outcome.SURVIVED).count();
        long touched = bores.stream().filter(b -> !b.encounters.isEmpty()).count();
        String deaths = Arrays.stream(Cause.values())
                .map(cause -> cause.name().toLowerCase(Locale.ROOT) + " "
                        + bores.stream()
                                .filter(b -> b.outcome == Outcome.DIED && b.lastCause == cause)
                                .count())
                .collect(Collectors.joining(", "));
        LOGGER.info(
                "[lava-bore] summary: reach {} of {}; touched lava {}; contacts per bore {}; ticks in lava per bore {}; hull lost to lava per bore {}; deaths {}; bricks used per bore {} (the glaze's {}); turned back {}; lined out of a trap in {} bores; glaze ran dry in {} bores",
                reach,
                n,
                touched,
                mean(bores, "%.2f", b -> b.encounters.size()),
                mean(
                        bores,
                        "%.1f",
                        b -> b.encounters.stream().mapToInt(e -> e.ticks).sum()),
                mean(bores, "%.1f", b -> b.lavaHull),
                deaths,
                mean(bores, "%.1f", b -> b.startBricks - b.endBricks + b.startPack - b.endPack),
                mean(bores, "%.1f", b -> b.glazeBricks),
                bores.stream().filter(b -> b.outcome == Outcome.TURNED_BACK).count(),
                bores.stream().filter(b -> b.liningOuts > 0).count(),
                bores.stream().filter(b -> b.glazeDry).count());
    }

    /**
     * What the coolant system spent, when the pods carried one (#1666): quenches and canisters a bore, and their price
     * at the pump, and the bores whose one rack ran dry.
     */
    private static void reportCoolant(List<Bore> bores) {
        if (bores.stream().noneMatch(b -> b.coolantTier > 0)) {
            return;
        }
        LOGGER.info(
                "[lava-bore] coolant tier {}: quenches per bore {}, canisters per bore {}, dollars per bore {}; rack ran dry"
                        + " in {} bores",
                bores.getFirst().coolantTier,
                mean(bores, "%.1f", b -> b.coolantSpent),
                mean(bores, "%.2f", b -> b.coolantSpent / (double) PodCoolantTuning.DEFAULT.quenchesPerCanister()),
                mean(bores, "%.0f", b -> CoolantPump.price(b.coolantSpent)),
                bores.stream().filter(b -> b.coolantDry).count());
    }

    /** What the breach brace did and cost, when the pods carried one (#378): the bores that stopped to burn ore, the ore and its value, and the time. */
    private static void reportBrace(List<Bore> bores) {
        if (bores.getFirst().braceTier == 0) {
            return;
        }
        List<Bore> braced = bores.stream().filter(b -> b.braceTicks > 0).toList();
        LOGGER.info(
                "[lava-bore] brace: {} of {} bores stopped to burn ore for hull; ore burned per braced bore {} (worth ${} at the terminal), {} pod ticks at rest per braced bore; {} bores found the bay empty when the brace was wanted ({} of them died of the crust), {} found only ore dearer than the nanobots' price a hull ({} died of the crust)",
                braced.size(),
                bores.size(),
                mean(braced, "%.1f", b -> b.braceOre),
                mean(braced, "%.0f", b -> b.braceValue),
                mean(braced, "%.0f", b -> b.braceTicks),
                bores.stream().filter(b -> b.braceDry).count(),
                bores.stream()
                        .filter(b -> b.braceDry && b.outcome == Outcome.DIED && b.lastCause == Cause.CRUST)
                        .count(),
                bores.stream().filter(b -> b.braceDear).count(),
                bores.stream()
                        .filter(b -> b.braceDear && b.outcome == Outcome.DIED && b.lastCause == Cause.CRUST)
                        .count());
    }

    /**
     * What the signal decay did to the bores (#502), when it is modelled: the console tier, how deep the bores got (the
     * lowest feet Y over all bores, 0 is the floor), the bores that went into the decay band and died or turned back in
     * it, and the share of the band's ticks in which the plate was dark or jumping.
     */
    private static void reportDecay(List<Bore> bores) {
        if (!DECAY) {
            return;
        }
        int minY = TestLayers.band(bores.getFirst().level, 1).minY();
        int onset = (int) Math.ceil(SignalDecayTuning.DEFAULT.band(1).onset()
                * UpgradeTuning.DEFAULT.ratio(ComponentTrack.CONSOLE, CONSOLE_TIER));
        List<Bore> inBand = bores.stream().filter(b -> b.decayTicks > 0).toList();
        List<Bore> diedInBand =
                inBand.stream().filter(b -> b.outcome == Outcome.DIED).toList();
        long band = inBand.stream().mapToLong(b -> b.decayTicks).sum();
        long dark = inBand.stream().mapToLong(b -> b.darkPlateTicks).sum();
        String causes = Arrays.stream(Cause.values())
                .map(cause -> cause.name().toLowerCase(Locale.ROOT) + " "
                        + diedInBand.stream().filter(b -> b.lastCause == cause).count())
                .collect(Collectors.joining(", "));
        LOGGER.info(
                "[lava-bore] decay: console tier {} (the decay starts {} slabs over the floor, {} stock), heeds the crust warning {}; {} of {} bores went into the band; died in it {} ({}); turned back {} (read the warning in the band {}); the plate was dark or jumping in {} of {} band ticks ({})",
                CONSOLE_TIER,
                onset,
                SignalDecayTuning.DEFAULT.band(1).onset(),
                HEED,
                inBand.size(),
                bores.size(),
                diedInBand.size(),
                causes,
                bores.stream().filter(b -> b.outcome == Outcome.TURNED_BACK).count(),
                inBand.stream().filter(b -> b.outcome == Outcome.TURNED_BACK).count(),
                dark,
                band,
                percent(dark, band));
        LOGGER.info(
                "[lava-bore] decay depth: lowest feet Y over all bores, mean {} (the floor is {}); reached layer 2 {} of {}; died anywhere {}",
                mean(bores, "%.1f", b -> b.lowestFeetY - minY),
                0,
                bores.stream().filter(b -> b.outcome == Outcome.SURVIVED).count(),
                bores.size(),
                bores.stream().filter(b -> b.outcome == Outcome.DIED).count());
    }

    /** What the lining bot did and what it cost, when there was one: the bricks, the sessions and the time the pod stood still. */
    private static void reportLining(List<Bore> bores) {
        List<Bore> lining = bores.stream().filter(b -> b.lookahead > 0).toList();
        if (lining.isEmpty()) {
            LOGGER.info("[lava-bore] lining: off, the bot never lines");
            return;
        }
        Bore first = lining.getFirst();
        LOGGER.info(
                "[lava-bore] lining: on for {} bores, the bot lines when the thermal tier marks lava within {} slabs below and {} blocks across; the rack starts with {} bricks",
                lining.size(),
                first.lookahead,
                LINING_REACH,
                first.startBricks);
        LOGGER.info("[lava-bore] lining, sessions per bore:     {}", distribution(lining, b -> b.liningSessions));
        LOGGER.info(
                "[lava-bore] lining, bricks (not cells) placed per bore: {}",
                distribution(lining, b -> b.bricksPlaced));
        LOGGER.info(
                "[lava-bore] lining, ticks standing still while lining per bore: {} (of {} pod ticks per bore)",
                distribution(lining, b -> b.liningTicks),
                String.format(
                        "%.0f",
                        lining.stream().mapToInt(b -> b.pilotTicks).average().orElse(0)));
        LOGGER.info(
                "[lava-bore] lining, lava encounters: {} began with a lining asked for and not done (the pod was falling, and the bot lines only at rest), {} within {} slabs below a lining, {} with none asked for",
                lining.stream().mapToInt(b -> b.unservedTouches).sum(),
                lining.stream().mapToInt(b -> b.linedTouches).sum(),
                RECENT_PRESS_SLABS,
                lining.stream().mapToInt(b -> b.unseenTouches).sum());
        long outOfBrick = lining.stream().filter(b -> b.dryPresses > 0).count();
        LOGGER.info(
                "[lava-bore] lining, bores that pressed the key with no brick left: {} of {} ({})",
                outOfBrick,
                lining.size(),
                percent(outOfBrick, lining.size()));
    }

    /** What the liner did and what it cost, when the bores had one: the rings, the bricks, and the bores whose rack ran out. */
    private static void reportLiner(List<Bore> bores) {
        List<Bore> liner = bores.stream().filter(b -> b.linerTier > 0).toList();
        if (liner.isEmpty()) {
            return;
        }
        Bore first = liner.getFirst();
        LOGGER.info(
                "[lava-bore] liner: tier {} on {} bores, rings every {} slabs, {} cells a brick, {}% of the drill's speed, {}; the rack starts with {} bricks and the pack with {}",
                first.linerTier,
                liner.size(),
                PodLinerTuning.DEFAULT.tier(first.linerTier).ringEverySlabs(),
                PodLinerTuning.DEFAULT.tier(first.linerTier).cellsPerBrick(),
                Math.round(PodLinerTuning.DEFAULT.tier(first.linerTier).drillSpeedPenalty() * 100),
                PodLinerTuning.DEFAULT.tier(first.linerTier).linesWhileFalling()
                        ? "lines in a fall"
                        : "lines at rest only",
                first.startBricks,
                first.startPack);
        LOGGER.info("[lava-bore] liner, rings per bore:         {}", distribution(liner, b -> b.linerRings));
        LOGGER.info(
                "[lava-bore] liner, bricks (not cells; tier 2 lays two cells a brick) placed per bore: {}",
                distribution(liner, b -> b.startBricks - b.endBricks + b.startPack - b.endPack));
        LOGGER.info(
                "[lava-bore] liner, bricks placed per bore by the bores that got through to layer 2: {}",
                distribution(
                        liner.stream()
                                .filter(b -> b.outcome == Outcome.SURVIVED)
                                .toList(),
                        b -> b.startBricks - b.endBricks + b.startPack - b.endPack));
        long outOfBrick = liner.stream().filter(b -> b.linerRanDry).count();
        LOGGER.info(
                "[lava-bore] liner, bores whose rack ran out: {} of {} ({})",
                outOfBrick,
                liner.size(),
                percent(outOfBrick, liner.size()));
    }

    private static String distribution(List<Bore> bores, ToDoubleFunction<Bore> value) {
        return distributionOf(bores.stream().mapToDouble(value).toArray());
    }

    /** Mean, and the nearest-rank 10th, 50th, 90th and 99th percentiles, and the worst. */
    private static String distributionOf(double[] values) {
        if (values.length == 0) {
            return "none";
        }
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        DoubleSummaryStatistics stats = Arrays.stream(sorted).summaryStatistics();
        return String.format(
                "mean %.1f, min %.1f, p10 %.1f, p50 %.1f, p90 %.1f, p99 %.1f, max %.1f",
                stats.getAverage(),
                sorted[0],
                rank(sorted, 10),
                rank(sorted, 50),
                rank(sorted, 90),
                rank(sorted, 99),
                sorted[sorted.length - 1]);
    }

    private static double rank(double[] sorted, int percentile) {
        int index = (int) Math.ceil(percentile / 100.0 * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(sorted.length - 1, index))];
    }

    private static String percent(long part, long whole) {
        return whole == 0 ? "n/a" : String.format("%.0f%%", 100.0 * part / whole);
    }

    /**
     * What the test asserts: the harness measured something. A measurement run asserts no rate. The smoke case asserts
     * that no bore got stuck (a bore the bot cannot finish says nothing about lava), that the bore with a placed lava
     * block records it as an encounter the scanner had in view, and that the control crossed. The game test world has a
     * fixed seed (vanilla's GameTestServer uses 0, and the same columns gave the same start heights and first lava on
     * every run). The smoke case leans on it in one place: {@link #SMOKE_LAVA_BLOCK_Y} was picked for seed 0 (above any
     * lava that seed puts in the shaft). Otherwise the lava is placed, and the control bores only the crust under a
     * shaft cut through whatever the seed made.
     */
    private static void check(GameTestHelper helper, List<Bore> bores, boolean smoke) {
        // The lead is read for the lava the pod touched, not the whole body it belongs to, which can stretch any way
        // above the pod. A touched
        // block may be level with the top row of the pod's box, which is POD_HEIGHT - 1 above its feet, so the lead may
        // exceed the scanner's reach by that.
        int reach = ScannerTuning.DEFAULT.area(SCANNER_TIER).down()
                + ScannerTuning.DEFAULT.area(SCANNER_TIER).up()
                + POD_HEIGHT
                - 1;
        int thermalReach = ScannerTuning.DEFAULT.area(THERMAL_TIER).down()
                + ScannerTuning.DEFAULT.area(THERMAL_TIER).up()
                + POD_HEIGHT
                - 1;
        for (Bore bore : bores) {
            if (bore.encounters.stream().anyMatch(e -> e.contactCellsShownAhead() > reach)) {
                throw helper.assertionException(Component.literal(
                        "bore " + bore.index + ": the scanner showed lava from farther than its reach of " + reach
                                + " slabs, so the lead is mismeasured"));
            }
            if (bore.encounters.stream().anyMatch(e -> e.thermalContactCellsShownAhead() > thermalReach)) {
                throw helper.assertionException(Component.literal(
                        "bore " + bore.index + ": the thermal scanner showed lava from farther than its reach of "
                                + thermalReach + " slabs, so the lead is mismeasured"));
            }
            // The thermal tier's slice contains the tier 1 slice, so it marks every block that tier 1 shows as
            // open space.
            if (bore.encounters.stream()
                    .anyMatch(e -> e.thermalContactCellsShownAhead() < e.contactCellsShownAhead())) {
                throw helper.assertionException(
                        Component.literal(
                                "bore " + bore.index
                                        + ": the thermal scanner showed the touched lava later than tier 1 did, so the thermal reading is wrong"));
            }
        }
        if (!smoke) {
            return;
        }
        List<String> stuck = bores.stream()
                .filter(b -> b.outcome == Outcome.STALLED)
                .map(b -> "bore " + b.index + " " + b.cause)
                .toList();
        if (!stuck.isEmpty()) {
            throw helper.assertionException(
                    Component.literal("the bot got stuck, so the harness measures nothing: " + stuck));
        }
        Bore lavaBore = bores.get(1);
        if (lavaBore.encounters.isEmpty()
                || lavaBore.encounters.getFirst().contactCellsShownAhead() < 1
                || lavaBore.encounters.getFirst().thermalContactCellsShownAhead() < 1) {
            throw helper.assertionException(Component.literal(
                    "the smoke bore meets a lava block that was placed in its path and in the scan plane, so it must record an encounter that the scanner had in view ahead of contact: "
                            + lavaBore.encounters.stream()
                                    .map(e -> e.zone() + "@" + e.contactY() + " body +" + e.slabsShownAhead()
                                            + " contact +" + e.contactCellsShownAhead())
                                    .toList()));
        }
        Bore control = bores.getFirst();
        if (control.outcome != Outcome.SURVIVED || control.endHull >= control.startHull) {
            throw helper.assertionException(Component.literal(
                    "the control bore through the crust should reach layer 2 alive and lose hull to the crust: "
                            + control.outcome + " " + control.cause + ", hull " + control.startHull + " to "
                            + control.endHull));
        }
        // The lining bot sees the placed lava block on the thermal tier from the start, lines the floor over it, and
        // bores through the brick.
        Bore liner = bores.get(SMOKE_LINING_BORE);
        if (liner.liningSessions < 1
                || liner.bricksPlaced < 1
                || liner.encounters.stream().anyMatch(e -> Math.abs(e.contactY() - SMOKE_LAVA_BLOCK_Y) <= 2)) {
            throw helper.assertionException(Component.literal(
                    "the lining bore meets the same lava block as the bore before it, and must line over it and pass it dry: "
                            + liner.liningSessions + " sessions, " + liner.bricksPlaced + " bricks, encounters "
                            + liner.encounters.stream()
                                    .map(e -> e.zone() + "@" + e.contactY())
                                    .toList()));
        }
    }
}
