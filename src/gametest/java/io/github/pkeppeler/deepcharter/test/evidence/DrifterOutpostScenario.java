package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.OutpostNoise;
import io.github.pkeppeler.deepcharter.outpost.ShellTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Evidence scenario "drifter-outpost-burst" for #926 slice B (ADR 0179): a hall in layer 3, in the Hollows, open to a
 * shaft over a room's span, with a furnace against its west wall between two stalk planks. The person standing in the
 * hall is near, so the furnace, heard through the shaft, draws a drifter: it drifts to the furnace, the person is told
 * in the action bar, and after its tell it bursts beside it and the gas eats the two nearest unrated blocks it reaches.
 * The outpost is not recorded in the world's data; the scenario refreshes its live noise every frame, as the sweep does
 * for a recorded one.
 */
public class DrifterOutpostScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 10;
    private static final int LIMIT_TICKS = 900;
    private static final int X = 6600;
    private static final int Z = 6600;
    private static final float FACE_WEST = 90f;
    private static final float LOOK_DOWN = 18f;
    private static final int HALL = 4;
    private static final int HEIGHT = 5;

    /** The hall's outpost, once it is built: never recorded, so no sweep settles it. */
    private @Nullable Outpost outpost;

    private int drifterId;

    @Override
    protected String name() {
        return "drifter-outpost-burst";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos floor = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel three = TestLayers.level(server, 3);
                BlockPos at =
                        new BlockPos(X, TestLayers.band(three, 3).minY() + LayerTuning.DEFAULT.crustThickness() - 1, Z);
                build(three, at);
                outpost = new Outpost(new CharterId(new UUID(9, 26)), 3, three.dimension(), at);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(
                        three, at.getX() + 4.5, at.getY() + 1, at.getZ() + 0.5, Set.of(), FACE_WEST, LOOK_DOWN, true);
                return at;
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 3, X, Z, HALL + 8);
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
            });
            ClientWait.chunksAround(context, X, Z, 16);
            ClientWait.until(
                    context, "every section in view rendered", client -> client.levelRenderer.hasRenderedAllSections());
            hold(context, singleplayer);
            screenshot(context, "drifter-outpost-1-hall");

            singleplayer.getServer().runOnServer(server -> {
                ServerLevel three = TestLayers.level(server, 3);
                Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, three);
                // Up in the hall's north-east corner, clear of the person.
                drifter.setPos(Vec3.atBottomCenterOf(floor.offset(2, 2, -2)));
                three.addFreshEntity(drifter);
                drifterId = drifter.getId();
            });
            int ticks = 0;
            boolean drawn = false;
            while (!removed(singleplayer)) {
                if (ticks >= LIMIT_TICKS) {
                    throw new AssertionError("the drifter never burst beside the furnace");
                }
                step(context, singleplayer);
                ticks += TICKS_PER_FRAME;
                if (!drawn && drawn(singleplayer)) {
                    hold(context, singleplayer);
                    screenshot(context, "drifter-outpost-2-drawn");
                    drawn = true;
                }
            }
            frame(context);
            screenshot(context, "drifter-outpost-3-burst");
            // The gas hangs 160 ticks: the still waits until it has cleared, to show what the burst ate.
            for (int i = 0; i < 6; i++) {
                hold(context, singleplayer);
            }
            screenshot(context, "drifter-outpost-4-eaten");
            int left = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel three = TestLayers.level(server, 3);
                int planks = 0;
                for (BlockPos pos : plankSpots(floor)) {
                    planks += three.getBlockState(pos).is(planks()) ? 1 : 0;
                }
                return planks + (three.getBlockState(furnace(floor)).is(Blocks.FURNACE) ? 1 : 0);
            });
            if (left != 3 - ShellTuning.DEFAULT.burstBreaks()) {
                throw new AssertionError("the burst should eat two of the furnace and its planks, left " + left);
            }
        }
    }

    /** The hall: stone, lit by glowstone, 9 across and 5 high, a shaft up from its ceiling over a room's span. */
    private static void build(ServerLevel level, BlockPos floor) {
        int shaft = ShellTuning.DEFAULT.openSpan() + 1;
        RoomCarver.carve(
                level,
                floor.offset(-HALL - 3, 1, -HALL - 3),
                floor.offset(HALL + 3, HEIGHT + shaft + 3, HALL + 3),
                stone());
        // The floor is the layer's crust, grained in places; grained crust crumbles what is set against it (#746), so
        // the hall's floor is laid as breach crust and the furnace stays.
        RoomCarver.carve(
                level,
                floor.offset(-HALL - 3, 0, -HALL - 3),
                floor.offset(HALL + 3, 0, HALL + 3),
                LayerBlocks.BREACH_CRUST.defaultBlockState());
        RoomCarver.carve(level, floor.offset(-HALL, 1, -HALL), floor.offset(HALL, HEIGHT, HALL), air());
        RoomCarver.carve(level, floor.offset(0, HEIGHT + 1, 0), floor.offset(0, HEIGHT + shaft, 0), air());
        for (BlockPos lamp : new BlockPos[] {
            floor.offset(HALL + 1, 3, -2),
            floor.offset(HALL + 1, 3, 2),
            floor.offset(-2, 3, HALL + 1),
            floor.offset(-2, 3, -HALL - 1)
        }) {
            level.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), 3);
        }
        level.setBlock(furnace(floor), Blocks.FURNACE.defaultBlockState(), 3);
        for (BlockPos pos : plankSpots(floor)) {
            level.setBlock(pos, planks().defaultBlockState(), 3);
        }
    }

    private static BlockPos furnace(BlockPos floor) {
        return floor.offset(-HALL, 1, 0);
    }

    private static BlockPos[] plankSpots(BlockPos floor) {
        return new BlockPos[] {floor.offset(-HALL, 1, -1), floor.offset(-HALL, 1, 1)};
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

    /** One frame: the outpost's live noise refreshed, as the sweep refreshes a recorded outpost's, then a frame. */
    private void step(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        Outpost hall = Objects.requireNonNull(outpost, "the hall is built before the first frame");
        singleplayer.getServer().runOnServer(server -> OutpostNoise.refresh(TestLayers.level(server, 3), hall));
        context.waitTicks(TICKS_PER_FRAME);
        frame(context);
    }

    private void hold(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            step(context, singleplayer);
        }
    }

    private boolean removed(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> drifter(server) == null);
    }

    private boolean drawn(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> {
            Drifter drifter = drifter(server);
            return drifter != null && drifter.isDrawn();
        });
    }

    private @Nullable Drifter drifter(MinecraftServer server) {
        return TestLayers.level(server, 3).getEntity(drifterId) instanceof Drifter drifter ? drifter : null;
    }
}
