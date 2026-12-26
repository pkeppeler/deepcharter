package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.creature.hush.HushRenderer;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evidence scenario "hush-shaft" for #920: the Hush's skin and the shafts of a crew. A shaft bored down through a
 * basalt column, past the height the skin hangs at, shows none of it; one bored through the roof of the Quiet's open
 * cavern comes down on it, and passes through.
 */
public class HushShaftScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger(HushShaftScenario.class);
    private static final int LIGHT_RADIUS = 8;
    /** Blocks each way from the shrine that a place is looked for. */
    private static final int SEARCH = 200;
    /** Blocks of rock on every side of the closed shaft. */
    private static final int ROCK = 3;

    private double rest;

    @Override
    protected String name() {
        return "hush-shaft";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            Vec3 middle = game.getServer().computeOnServer(HushScenario::shrine);
            rest = game.getServer()
                    .computeOnServer(server -> HushShape.restHeight(TestLayers.band(server, HushShape.LAYER)));
            BlockPos closed = game.getServer().computeOnServer(server -> column(server, middle, true));
            BlockPos open = game.getServer().computeOnServer(server -> column(server, middle, false));
            context.runOnClient(client -> ObjectiveHud.toggle());
            // It hangs in the shaft as a pod does.
            game.getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SPECTATOR));
            shaft(context, game, closed, "hush-shaft-1-in-solid-rock");
            shaft(context, game, open, "hush-shaft-2-through-the-roof");
            stand(context, game, open, skin(open) + 0.6, 40);
            screenshot(context, "hush-shaft-3-as-it-is-passed");
            stand(context, game, open, skin(open) - 9, -50);
            screenshot(context, "hush-shaft-4-from-below");
            gap(context, game, middle);
            before(context, game, middle);
        }
    }

    /** Up from the floor between two columns that stand close together. */
    private void gap(ClientGameTestContext context, TestSingleplayerContext game, Vec3 middle) {
        BlockPos gap = game.getServer().computeOnServer(server -> between(server, middle));
        context.runOnClient(client -> {
            // The first frame of a place looks at every corner; the one before it has looked at others.
            var level = Objects.requireNonNull(client.level, "the client is in a level");
            Vec3 camera = new Vec3(gap.getX(), rest - 20, gap.getZ());
            VertexConsumer nowhere = new NoVertices();
            HushRenderer.write(level, camera.add(4000, 0, 0), rest, nowhere);
            long start = System.nanoTime();
            HushRenderer.write(level, camera, rest, nowhere);
            long first = System.nanoTime();
            HushRenderer.write(level, camera, rest, nowhere);
            LOGGER.info(
                    "[hush] the first frame at a place takes {} ms, the next {} ms",
                    String.format("%.2f", (first - start) / 1e6),
                    String.format("%.2f", (System.nanoTime() - first) / 1e6));
        });
        stand(context, game, gap, skin(gap) - 22, -75);
        context.waitTicks(60); // tick-wait: the columns' chunks are drawn
        screenshot(context, "hush-shaft-5-between-two-columns");
    }

    /** What is seen through and is nearer than the skin: a drifter, and a pod's lights. */
    private void before(ClientGameTestContext context, TestSingleplayerContext game, Vec3 middle) {
        Vec3 stage = middle.add(-4, 0, 9);
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel level = player.level();
            Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, level);
            drifter.setNoAi(true);
            drifter.setPos(stage.add(-3, 13, -5));
            level.addFreshEntity(drifter);
            Charters.found(server, player.getUUID(), "Pell and Dace");
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(stage.add(5, 9, 2));
            pod.setNoGravity(true);
            pod.setYRot(90f);
            pod.setFuel(100f);
            level.addFreshEntity(pod);
            PodComponents.register(pod, charter);
            PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.LIGHTS, 4, charter));
        });
        HushScenario.look(game, stage.add(0, 0, 5), stage.add(0, 16, -5));
        ClientWait.arrived(context, game.getServer());
        context.runOnClient(client -> TransmissionOverlay.reset());
        context.waitTicks(30); // tick-wait: the drifter and the pod reach the client
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(false);
            client.gui.toastManager().clear();
        });
        context.waitTicks(100); // tick-wait: the step's note has gone
        screenshot(context, "hush-shaft-6-behind-a-drifter-and-a-beam");
    }

    /** Takes a frame's corners and drops them. */
    private record NoVertices() implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int color) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv3(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            return this;
        }
    }

    /** A place in the air at the skin's height with rock within four blocks on two sides across from each other. */
    private BlockPos between(MinecraftServer server, Vec3 middle) {
        ServerLevel level = TestLayers.level(server, HushShape.LAYER);
        for (int dx = -SEARCH; dx <= SEARCH; dx += 2) {
            for (int dz = -SEARCH; dz <= SEARCH; dz += 2) {
                BlockPos flat = BlockPos.containing(middle.add(dx, 0, dz));
                BlockPos at = flat.atY(Mth.floor(skin(flat)));
                if (level.getBlockState(at).isAir()
                        && ((isNear(level, at, 1, 0) && isNear(level, at, -1, 0))
                                || (isNear(level, at, 0, 1) && isNear(level, at, 0, -1)))) {
                    return at;
                }
            }
        }
        throw new AssertionError("no two columns stand close together within " + SEARCH + " blocks of the shrine");
    }

    private static boolean isNear(ServerLevel level, BlockPos at, int dx, int dz) {
        for (int block = 1; block <= 4; block++) {
            if (!level.getBlockState(at.offset(dx * block, 0, dz * block)).isAir()) {
                return true;
            }
        }
        return false;
    }

    private void shaft(ClientGameTestContext context, TestSingleplayerContext game, BlockPos at, String still) {
        game.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, HushShape.LAYER);
            RoomCarver.carve(level, at.offset(-1, -8, -1), at.offset(1, 24, 1), Blocks.AIR.defaultBlockState());
            // SHORTCUT: a light of the crew's own at the shaft's foot and wall, so that the rock is seen.
            level.setBlockAndUpdate(at.offset(1, 10, 1), Blocks.GLOWSTONE.defaultBlockState());
            level.setBlockAndUpdate(at.offset(-1, -8, -1), Blocks.GLOWSTONE.defaultBlockState());
        });
        stand(context, game, at, skin(at) + 7, 80);
        ClientWait.lightSettled(context, game.getServer(), HushShape.LAYER, at.getX(), at.getZ(), LIGHT_RADIUS);
        context.waitTicks(60); // tick-wait: the shaft's chunks are drawn anew
        screenshot(context, still);
        frame(context);
    }

    /** Hangs the camera in the shaft at {@code at} with its eyes at {@code eyes}, looking {@code down} degrees down. */
    private static void stand(
            ClientGameTestContext context, TestSingleplayerContext game, BlockPos at, double eyes, double down) {
        Vec3 feet = new Vec3(at.getX() + 0.5, eyes - 1.62, at.getZ() + 0.5);
        double pitch = Math.toRadians(down);
        HushScenario.look(game, feet, feet.add(0, 1.62 - 10 * Math.sin(pitch), 10 * Math.cos(pitch)));
        ClientWait.arrived(context, game.getServer());
        context.waitTicks(20); // tick-wait: the view follows
    }

    private double skin(BlockPos at) {
        return rest + HushShape.sag(at.getX() + 0.5, at.getZ() + 0.5);
    }

    /** A column near {@code middle} where the skin's height lies deep in rock, or in open air. */
    private BlockPos column(MinecraftServer server, Vec3 middle, boolean rock) {
        ServerLevel level = TestLayers.level(server, HushShape.LAYER);
        for (int reach = 16; reach < SEARCH; reach += 8) {
            for (int step = 0; step < 64; step++) {
                double angle = Math.PI * step / 32;
                BlockPos flat = BlockPos.containing(middle.add(Math.cos(angle) * reach, 0, Math.sin(angle) * reach));
                BlockPos at = flat.atY(Mth.floor(skin(flat)));
                if (isAll(level, at, rock)) {
                    return at;
                }
            }
        }
        throw new AssertionError("no column within " + SEARCH + " blocks of the shrine has rock " + rock);
    }

    private static boolean isAll(ServerLevel level, BlockPos at, boolean rock) {
        for (int dx = -ROCK; dx <= ROCK; dx++) {
            for (int dz = -ROCK; dz <= ROCK; dz++) {
                for (int dy = -ROCK; dy <= ROCK; dy += 2) {
                    if (level.getBlockState(at.offset(dx, dy, dz)).isAir() == rock) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
