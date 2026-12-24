package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.outpost.IncidentReportScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.IncidentReportPayload;
import io.github.pkeppeler.deepcharter.outpost.IncidentReportPayload.Kind;
import io.github.pkeppeler.deepcharter.outpost.IncidentReportPayload.Line;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.outpost.OutpostSettling;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Ledger;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Pending;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Report;
import io.github.pkeppeler.deepcharter.outpost.SettlingTuning;
import io.github.pkeppeler.deepcharter.outpost.ShellTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Evidence scenario "away-settling-sleepers" for #1005: two halls in layer 3, in the Hollows, each with a furnace and a
 * smoker working and lit by glowstone, left for 21 days of game time with the shipped rates.
 *
 * <ol>
 *   <li>An open hall of stalk planks, up a shaft taller than a room may be: its two machines are heard outside (noise
 *       2), and the Sleeper's eat its exposed planks.
 *   <li>A slag hall, its opening plugged with slag and curtained with felt under the plug: nothing exposed, nothing
 *       heard, and it comes back as it was left.
 *   <li>The incident report of the open hall: what was lost, and that machines were heard outside the shell.
 * </ol>
 *
 * <p>Neither hall is in the world's data: the outpost kit founds only in layer 1 (#1063), so the scenario settles each
 * with {@link OutpostSettling#settle} while the pilot is on the surface, and shows the open hall's report on the
 * report screen the way a terminal sends it. The pilot has night vision so a hall whose lamps were eaten still reads.
 */
public class AwaySettlingSleepersScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 8;
    private static final int TYPING_FRAMES = 60;
    private static final int X = 7200;
    private static final int Z = 7200;
    /** The second hall's offset east of the first: more than a zone and a player's near distance apart. */
    private static final int APART = 112;

    private static final int HALL = 4;
    private static final int HEIGHT = 5;
    private static final int DAYS = 21;
    private static final float FACE_NORTH_WEST = 135f;
    private static final float LOOK_UP = -12f;
    private static final CharterId NOBODY = new CharterId(new UUID(10, 5));

    @Override
    protected String name() {
        return "away-settling-sleepers";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, HOLD_FRAMES);
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos home = singleplayer
                    .getServer()
                    .computeOnServer(
                            s -> s.getPlayerList().getPlayers().getFirst().blockPosition());
            Outpost[] halls = singleplayer.getServer().computeOnServer(s -> {
                ServerLevel three = TestLayers.level(s, 3);
                int floorY = TestLayers.band(three, 3).minY() + LayerTuning.DEFAULT.crustThickness() - 1;
                BlockPos open = new BlockPos(X, floorY, Z);
                BlockPos closed = new BlockPos(X + APART, floorY, Z);
                buildOpen(three, open);
                buildClosed(three, closed);
                Outpost[] built = {
                    new Outpost(NOBODY, 3, three.dimension(), open), new Outpost(NOBODY, 3, three.dimension(), closed)
                };
                for (Outpost hall : built) {
                    forceZone(three, hall);
                }
                ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 20 * 60 * 30, 0, false, false));
                return built;
            });
            standIn(context, singleplayer, halls[0]);
            screenshot(context, "sleepers-1-open-stalk-hall-day-0");
            standIn(context, singleplayer, halls[1]);
            screenshot(context, "sleepers-2-curtained-slag-hall-day-0");

            // The pilot goes home, and 21 days pass at each hall.
            int closedBefore = singleplayer.getServer().computeOnServer(s -> slagIn(TestLayers.level(s, 3), halls[1]));
            Report[] reports = singleplayer.getServer().computeOnServer(s -> {
                ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
                player.teleportTo(
                        s.overworld(), home.getX() + 0.5, home.getY(), home.getZ() + 0.5, Set.of(), 0f, 0f, true);
                ServerLevel three = TestLayers.level(s, 3);
                Report[] settled = new Report[halls.length];
                for (int i = 0; i < halls.length; i++) {
                    Ledger ledger = new Ledger(NOBODY, 3, 0, Optional.empty(), Pending.NONE, Report.NONE);
                    long now = (long) DAYS * SettlingTuning.TICKS_PER_DAY;
                    settled[i] = OutpostSettling.settle(three, halls[i], ledger, now, SettlingTuning.DEFAULT)
                            .unread();
                }
                return settled;
            });
            DeepCharter.LOGGER.info(
                    "[away-settling-sleepers] after {} days the open hall's report is {}; the closed hall's is {}",
                    DAYS,
                    reports[0],
                    reports[1]);
            if (reports[0].broken().isEmpty()) {
                throw new AssertionError("the open, heard hall lost nothing in " + DAYS + " days: " + reports[0]);
            }
            int closedAfter = singleplayer.getServer().computeOnServer(s -> slagIn(TestLayers.level(s, 3), halls[1]));
            if (!reports[1].isEmpty() || closedAfter != closedBefore) {
                throw new AssertionError(
                        "the closed hall changed: " + reports[1] + ", slag " + closedBefore + " to " + closedAfter);
            }
            standIn(context, singleplayer, halls[0]);
            screenshot(context, "sleepers-3-open-stalk-hall-day-21");
            standIn(context, singleplayer, halls[1]);
            screenshot(context, "sleepers-4-curtained-slag-hall-day-21");

            IncidentReportPayload payload = payload(reports[0]);
            context.setScreen(() -> new IncidentReportScreen(payload, null));
            ClientWait.screen(context, IncidentReportScreen.class);
            for (int i = 0; i < TYPING_FRAMES; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            still(context, "sleepers-5-incident-report-noise");
            context.setScreen(() -> null);
        }
    }

    /** The report as a terminal sends it ({@code IncidentReports}): the biggest losses, at most the screen's lines. */
    private static IncidentReportPayload payload(Report report) {
        List<Line> lines = report.broken().entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .limit(IncidentReportPayload.MAX_LINES)
                .map(entry -> new Line(entry.getKey(), entry.getValue(), Kind.BROKEN))
                .toList();
        int more = report.broken().size() - lines.size();
        return new IncidentReportPayload(3, report.visits(), lines, more, report.heaps(), report.sortedCauses());
    }

    /** The open hall: stalk planks on walls and ceiling over rock, a shaft up from the ceiling past a room's span. */
    private static void buildOpen(ServerLevel level, BlockPos floor) {
        rock(level, floor);
        RoomCarver.carve(
                level,
                floor.offset(-HALL - 1, 1, -HALL - 1),
                floor.offset(HALL + 1, HEIGHT + 1, HALL + 1),
                planks().defaultBlockState());
        RoomCarver.carve(level, floor.offset(-HALL, 1, -HALL), floor.offset(HALL, HEIGHT, HALL), air());
        RoomCarver.carve(
                level,
                floor.offset(0, HEIGHT + 1, 0),
                floor.offset(0, HEIGHT + 1 + ShellTuning.DEFAULT.openSpan(), 0),
                air());
        furnish(level, floor);
    }

    /**
     * The closed hall: slag on walls and ceiling, the same shaft, its foot plugged with slag and felt hung under the
     * plug.
     */
    private static void buildClosed(ServerLevel level, BlockPos floor) {
        rock(level, floor);
        RoomCarver.carve(
                level,
                floor.offset(-HALL - 1, 1, -HALL - 1),
                floor.offset(HALL + 1, HEIGHT + 1, HALL + 1),
                SlagBrick.BLOCK.defaultBlockState());
        RoomCarver.carve(level, floor.offset(-HALL, 1, -HALL), floor.offset(HALL, HEIGHT, HALL), air());
        RoomCarver.carve(
                level,
                floor.offset(0, HEIGHT + 2, 0),
                floor.offset(0, HEIGHT + 1 + ShellTuning.DEFAULT.openSpan(), 0),
                air());
        level.setBlock(floor.offset(0, HEIGHT, 0), OutpostRegistry.FUNGAL_FELT.defaultBlockState(), 3);
        furnish(level, floor);
    }

    /** Stone round the hall and its shaft, on a floor of breach crust (grained crust crumbles what is set on it). */
    private static void rock(ServerLevel level, BlockPos floor) {
        int top = HEIGHT + ShellTuning.DEFAULT.openSpan() + 3;
        RoomCarver.carve(level, floor.offset(-HALL - 3, 1, -HALL - 3), floor.offset(HALL + 3, top, HALL + 3), stone());
        RoomCarver.carve(
                level,
                floor.offset(-HALL - 3, 0, -HALL - 3),
                floor.offset(HALL + 3, 0, HALL + 3),
                LayerBlocks.BREACH_CRUST.defaultBlockState());
    }

    /** A furnace and a smoker against the north wall, and four glowstone lamps set in the walls. */
    private static void furnish(ServerLevel level, BlockPos floor) {
        level.setBlock(floor.offset(-1, 1, -HALL), Blocks.FURNACE.defaultBlockState(), 3);
        level.setBlock(floor.offset(1, 1, -HALL), Blocks.SMOKER.defaultBlockState(), 3);
        for (BlockPos lamp : new BlockPos[] {
            floor.offset(HALL + 1, 3, 0),
            floor.offset(-HALL - 1, 3, 0),
            floor.offset(0, 3, HALL + 1),
            floor.offset(0, 3, -HALL - 1)
        }) {
            level.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), 3);
        }
    }

    /** Keeps every chunk of the hall's zone loaded, so it is settled while the pilot is away. */
    private static void forceZone(ServerLevel level, Outpost hall) {
        BoundingBox zone = OutpostSettling.zone(hall, SettlingTuning.DEFAULT);
        for (int chunkX = zone.minX() >> 4; chunkX <= zone.maxX() >> 4; chunkX++) {
            for (int chunkZ = zone.minZ() >> 4; chunkZ <= zone.maxZ() >> 4; chunkZ++) {
                // force-ok: an evidence scenario has no GameTestHelper to release through; the world is discarded when
                // it ends
                level.setChunkForced(chunkX, chunkZ, true);
            }
        }
    }

    private static int slagIn(ServerLevel level, Outpost hall) {
        BoundingBox zone = OutpostSettling.zone(hall, SettlingTuning.DEFAULT);
        return (int) BlockPos.betweenClosedStream(zone)
                .filter(pos -> level.getBlockState(pos).is(SlagBrick.BLOCK))
                .count();
    }

    /** Puts the pilot in {@code hall}'s south-east corner looking at its machines, and waits until it is drawn. */
    private void standIn(ClientGameTestContext context, TestSingleplayerContext singleplayer, Outpost hall) {
        BlockPos floor = hall.centre();
        singleplayer.getServer().runOnServer(s -> {
            ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
            player.teleportTo(
                    TestLayers.level(s, 3),
                    floor.getX() + HALL - 0.5,
                    floor.getY() + 1,
                    floor.getZ() + HALL - 0.5,
                    Set.of(),
                    FACE_NORTH_WEST,
                    LOOK_UP,
                    true);
        });
        ClientWait.lightSettled(context, singleplayer.getServer(), 3, floor.getX(), floor.getZ(), HALL + 8);
        ClientWait.arrived(context, singleplayer.getServer());
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        BlockPos at =
                context.computeOnClient(client -> ClientSession.player(client).blockPosition());
        ClientWait.chunksAround(context, at.getX(), at.getZ(), 16);
        ClientWait.until(
                context, "every section in view rendered", client -> client.levelRenderer.hasRenderedAllSections());
        hold(context);
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }

    private static Block planks() {
        return BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "stalk_planks"));
    }

    private static BlockState stone() {
        return Blocks.STONE.defaultBlockState();
    }

    private static BlockState air() {
        return Blocks.AIR.defaultBlockState();
    }
}
