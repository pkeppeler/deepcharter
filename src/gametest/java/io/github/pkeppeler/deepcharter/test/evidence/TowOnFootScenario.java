package io.github.pkeppeler.deepcharter.test.evidence;

import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.PodLegs;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "tow-on-foot" (#1605): the real player, out of every pod, holds a tow cable and right-clicks one
 * pod, then the other. The first click picks the pod: a chain is drawn from it to the player, and the bar says what to
 * click next. The second hooks the pods: the bar says so, the cable hangs between them, and the crewmate in the first
 * pod drives off with the second in tow.
 */
public class TowOnFootScenario extends EvidenceScenario {
    private static final int X = 800;
    private static final int Z = 800;
    private static final int FLOOR_Y = SKY_SLAB_Y;
    private static final double APART = 6;
    /** Chat lines (the join messages) stay on screen for 10 seconds. */
    private static final int CHAT_FADE_TICKS = 220;

    private static final int TICKS_PER_FRAME = 4;
    private static final int HOLD_FRAMES = 8;
    /** The drive south with the second pod in tow: 8 blocks, inside the slab, which reaches Z + 14 (#1409). */
    private static final int DRIVE_FRAMES = PodLegs.frames(8, TICKS_PER_FRAME);

    private static final Vec3 FIRST_AT = new Vec3(X + 0.5, FLOOR_Y, Z + 0.5);
    private static final Vec3 SECOND_AT = FIRST_AT.add(APART, 0, 0);
    private static final Vec3 STAND_AT = FIRST_AT.add(APART / 2, 0, 2);
    /** How far east of the pods the watcher films them side-on after the drive, inside the slab. */
    private static final double SIDE_ON = 7;

    private record Rig(UUID first, UUID second) {}

    @Override
    protected String name() {
        return "tow-on-foot";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            two.server().runOnServer(server -> build(server.overworld(), two));
            ClientWait.arrived(context, two.server());
            // The pods go where the mock stands, a chunk that arrived (the real player's) does not cover.
            for (Vec3 spot : List.of(FIRST_AT, SECOND_AT)) {
                ClientWait.entityTicking(context, two.server(), MinecraftServer::overworld, BlockPos.containing(spot));
            }
            Rig rig = two.server().computeOnServer(server -> setUp(server.overworld(), two));
            context.waitTicks(CHAT_FADE_TICKS);
            context.runOnClient(client -> client.gui.toastManager().clear());

            aimAt(context, two, rig.first());
            holdFrames(context, 2);
            context.getInput().pressKey(options -> options.keyUse);
            ClientWait.until(
                    context,
                    "the first pod picked",
                    () -> two.server()
                            .computeOnServer(server -> PodTowing.pickedPodId(watcher(server.overworld(), two))
                                    .isPresent()),
                    () -> "no pick on the server");
            holdFrames(context, HOLD_FRAMES);
            screenshot(context, "tow-first-pod-picked");

            aimAt(context, two, rig.second());
            context.getInput().pressKey(options -> options.keyUse);
            ClientWait.until(
                    context,
                    "the second pod hooked",
                    () -> two.server()
                            .computeOnServer(server -> Optional.of(rig.first())
                                    .equals(PodTowing.towerId(
                                            TestEntities.require(server.overworld(), rig.second(), PodEntity.class)))),
                    () -> "no cable on the second pod");
            holdFrames(context, HOLD_FRAMES);
            screenshot(context, "tow-pods-hooked");

            two.server().runOnServer(server -> two.mock().setInput(FORWARD));
            holdFrames(context, DRIVE_FRAMES);
            two.server().runOnServer(server -> two.mock().releaseInput());
            // The pods drive south past the watcher, out of the view aimed at the second pod, and line up behind each
            // other: film them side-on where the drive ends (#1409).
            filmSideOn(two, rig.first(), rig.second());
            holdFrames(context, 2);
            screenshot(context, "tow-second-pod-following");
        }
    }

    private void holdFrames(ClientGameTestContext context, int frames) {
        for (int i = 0; i < frames; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }

    /** Turns the player to look at the middle of the pod and waits for the crosshair to rest on it. */
    private static void aimAt(ClientGameTestContext context, TwoPlayerServer two, UUID pod) {
        two.server().runOnServer(server -> {
            ServerLevel level = server.overworld();
            look(
                    watcher(level, two),
                    STAND_AT,
                    TestEntities.require(level, pod).getBoundingBox().getCenter());
        });
        ClientWait.until(
                context,
                "the crosshair on the pod",
                client -> onPod(client, pod),
                client -> "the crosshair is on " + client.hitResult);
    }

    /** Puts the player {@link #SIDE_ON} blocks east of the middle between two pods, looking at it, so both show. */
    private static void filmSideOn(TwoPlayerServer two, UUID one, UUID other) {
        two.server().runOnServer(server -> {
            ServerLevel level = server.overworld();
            Vec3 middle = TestEntities.require(level, one)
                    .getBoundingBox()
                    .getCenter()
                    .add(TestEntities.require(level, other).getBoundingBox().getCenter())
                    .scale(0.5);
            look(watcher(level, two), new Vec3(middle.x + SIDE_ON, FLOOR_Y, middle.z), middle);
        });
    }

    /** Puts the player at {@code at}, its eyes on {@code target}. */
    private static void look(ServerPlayer real, Vec3 at, Vec3 target) {
        Vec3 toward = target.subtract(at.add(0, real.getEyeHeight(), 0));
        float yaw = (float) Math.toDegrees(Math.atan2(-toward.x, toward.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(toward.y, Math.hypot(toward.x, toward.z)));
        real.teleportTo(real.level(), at.x, at.y, at.z, Set.of(), yaw, pitch, true);
    }

    private static boolean onPod(Minecraft client, UUID pod) {
        return client.hitResult instanceof EntityHitResult hit
                && hit.getEntity().getUUID().equals(pod);
    }

    private static ServerPlayer watcher(ServerLevel level, TwoPlayerServer two) {
        return level.getServer().getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }

    /** A stone slab high above the terrain, the real player on it with a cable, the mock where pod A will stand. */
    private static void build(ServerLevel level, TwoPlayerServer two) {
        fill(level, FLOOR_Y - 8, FLOOR_Y - 1, Blocks.STONE);
        fill(level, FLOOR_Y, FLOOR_Y + 10, Blocks.AIR);
        ServerPlayer real = watcher(level, two);
        real.teleportTo(level, STAND_AT.x, STAND_AT.y, STAND_AT.z, Set.of(), 0, 0, true);
        real.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
        two.mock().teleportTo(level, FIRST_AT, 0, 0);
    }

    /** The two pods on the slab {@link #build} made, the mock in one. */
    private static Rig setUp(ServerLevel level, TwoPlayerServer two) {
        PodEntity first = spawn(level, FIRST_AT, "POD A");
        PodEntity second = spawn(level, SECOND_AT, "POD B");
        first.setFuel(100f);
        if (!two.mock().player().startRiding(first)) {
            throw new AssertionError("the crewmate could not mount the first pod");
        }
        return new Rig(first.getUUID(), second.getUUID());
    }

    private static PodEntity spawn(ServerLevel level, Vec3 at, String name) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(at);
        pod.setCustomName(Component.literal(name));
        pod.setCustomNameVisible(true);
        level.addFreshEntity(pod);
        return pod;
    }

    private static void fill(ServerLevel level, int yFrom, int yTo, Block block) {
        for (int x = X - 4; x <= X + 12; x++) {
            for (int y = yFrom; y <= yTo; y++) {
                for (int z = Z - 6; z <= Z + 14; z++) {
                    level.setBlock(new BlockPos(x, y, z), block.defaultBlockState(), 3);
                }
            }
        }
    }
}
