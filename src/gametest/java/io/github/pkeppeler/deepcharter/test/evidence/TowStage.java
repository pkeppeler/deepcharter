package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;

/**
 * What the tow-line scenarios (#425) share: a mock pilot in a tower pod with a second pod on its cable, and the real player as a
 * spectator who films them. It is not a scenario itself, so the scenarios stay one class each.
 */
final class TowStage {
    /** Chat lines (the join messages) stay on screen for 10 seconds. */
    static final int CHAT_FADE_TICKS = 220;

    static final int TICKS_PER_FRAME = 3;
    /** The mock pilot's yaws: it drives south, and turns to drive east or back north. */
    static final float SOUTH = 0f;

    static final float EAST = -90f;
    static final float NORTH = 180f;
    private static final String NO_NAME_TAGS = "no-name-tags";

    private TowStage() {}

    /** The real player, who films. */
    static ServerPlayer watcher(ServerLevel level, TwoPlayerServer two) {
        return level.getServer().getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }

    /**
     * Makes the real player a spectator, so it flies free of the pods and walls, and puts it at {@code near}, which keeps the stage's
     * chunks loaded for the pods. Hides the pilot's name over the tower.
     */
    static void prepare(ServerLevel level, TwoPlayerServer two, Vec3 near) {
        ServerPlayer watcher = watcher(level, two);
        watcher.setGameMode(GameType.SPECTATOR);
        watcher.teleportTo(level, near.x, near.y, near.z, Set.of(), 90f, 0f, true);
        // The sun stays overhead and out of the frame, so it does not hide the cable or move between two takes.
        for (String command : new String[] {"gamerule advance_time false", "time set noon", "weather clear"}) {
            level.getServer()
                    .getCommands()
                    .performPrefixedCommand(level.getServer().createCommandSourceStack(), command);
        }
        PlayerTeam team = level.getScoreboard().getPlayerTeam(NO_NAME_TAGS);
        if (team == null) {
            team = level.getScoreboard().addPlayerTeam(NO_NAME_TAGS);
        }
        team.setNameTagVisibility(Team.Visibility.NEVER);
        level.getScoreboard().addPlayerToTeam(two.mock().player().getScoreboardName(), team);
    }

    /**
     * Puts the mock pilot at {@code at}, facing south, where {@link #pair} seats it. Between the two, the caller calls
     * ClientWait.arrived and ClientWait.entityTicking on the pods' spots: arrived waits on the client's chunk only.
     */
    static void placePilot(ServerLevel level, TwoPlayerServer two, Vec3 at) {
        two.mock().teleportTo(level, at, SOUTH, 0);
    }

    /** Puts the camera at {@code from}, looking at {@code at}. */
    static void film(ServerLevel level, TwoPlayerServer two, Vec3 from, Vec3 at) {
        Vec3 line = at.subtract(from);
        float yaw = (float) (Mth.atan2(-line.x, line.z) * Mth.RAD_TO_DEG);
        float pitch = (float) -(Mth.atan2(line.y, line.horizontalDistance()) * Mth.RAD_TO_DEG);
        watcher(level, two).teleportTo(level, from.x, from.y, from.z, Set.of(), yaw, pitch, true);
    }

    /**
     * Turns the mock pilot's tower to face {@code yaw}: a pod drives along its own facing, whatever its pilot looks
     * at.
     */
    static void turn(TwoPlayerServer two, float yaw) {
        TestEntities.vehicle(two.mock().player()).setYRot(yaw);
    }

    /** The tower's place. Looked up by UUID: a pod whose chunk is unloaded and loaded again is a new entity. */
    static Vec3 where(TwoPlayerServer two, UUID pod) {
        return two.server()
                .computeOnServer(
                        server -> TestEntities.require(server.overworld(), pod).position());
    }

    /**
     * Seats the mock pilot, which {@link #placePilot} put there, in a new tower pod at {@code at}, fuelled, and puts a
     * pod on its cable at {@code towedAt}. Returns the two pods' ids.
     */
    // seats-pod: adds the tower and towed pods and seats the mock pilot
    static UUID[] pair(ServerLevel level, TwoPlayerServer two, Vec3 at, Vec3 towedAt, boolean wreck) {
        return pair(level, two, Chassis.MOLE, at, Chassis.MOLE, towedAt, wreck);
    }

    /** As {@link #pair(ServerLevel, TwoPlayerServer, Vec3, Vec3, boolean)}, with a tower and a pod of these chassis. */
    // seats-pod: adds the tower and towed pods and seats the mock pilot
    static UUID[] pair(
            ServerLevel level,
            TwoPlayerServer two,
            Chassis towing,
            Vec3 at,
            Chassis behind,
            Vec3 towedAt,
            boolean wreck) {
        PodEntity tower = spawn(level, towing, at, "TOWER");
        PodEntity towed = spawn(level, behind, towedAt, "TOWED");
        if (!two.mock().player().startRiding(tower)) {
            throw new AssertionError("the mock pilot could not mount the tower");
        }
        tower.setFuel(100f);
        if (wreck) {
            towed.damageHull(towed.maxHull());
        }
        PodTowing.attach(tower, towed);
        return new UUID[] {tower.getUUID(), towed.getUUID()};
    }

    // seats-pod: adds a pod, for the caller to seat a rider in
    static PodEntity spawn(ServerLevel level, Vec3 at, String name) {
        return spawn(level, Chassis.MOLE, at, name);
    }

    // seats-pod: adds a pod, for the caller to seat a rider in
    static PodEntity spawn(ServerLevel level, Chassis chassis, Vec3 at, String name) {
        PodEntity pod = TestEntities.create(PodRegistry.typeOf(chassis), level);
        pod.setPos(at);
        pod.setCustomName(Component.literal(name));
        pod.setCustomNameVisible(true);
        level.addFreshEntity(pod);
        return pod;
    }

    static void fill(ServerLevel level, int x1, int x2, int y1, int y2, int z1, int z2, Block block) {
        for (int x = x1; x <= x2; x++) {
            for (int y = y1; y <= y2; y++) {
                for (int z = z1; z <= z2; z++) {
                    level.setBlock(new BlockPos(x, y, z), block.defaultBlockState(), 3);
                }
            }
        }
    }
}
