package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.warden.Warden;
import io.github.pkeppeler.deepcharter.creature.warden.Warden.Gesture;
import io.github.pkeppeler.deepcharter.creature.warden.WardenTuning;
import io.github.pkeppeler.deepcharter.creature.warden.Wardens;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for Checkpoint's wardens (#930): each refuses whoever comes and then waves them through, once for
 * each time they come, and does nothing else to anybody. Each stands in the open air over a far chunk of its own.
 */
public class WardenTest {
    /** Checkpoint's recording. */
    private static final Identifier HALT = Identifier.fromNamespaceAndPath("deepcharter", "t38");
    /** The charters it has gone out to, once for each time. */
    private static final List<CharterId> HALTED = new ArrayList<>();

    static {
        TransmissionEvents.FIRED.register((server, charter, transmission) -> {
            if (transmission.id().equals(HALT)) {
                HALTED.add(charter);
            }
        });
    }

    private static final WardenTuning TUNING = WardenTuning.DEFAULT;
    private static final int GESTURES = TUNING.refuseTicks() + TUNING.waveTicks();
    private static final int LONGEST = 700;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + LONGEST + 100;
    private static final int X = 61008;
    private static final int Z = 61264;
    private static final int STEP = 128;
    private static final int Y = TestLayers.worldY(TestLayers.SURFACE, 100);
    /** The gate is to the south of each. */
    private static final float GATE = 0;

    private record Post(ServerLevel level, Vec3 at, Warden warden, MockPlayer person) {
        /** The person stands {@code blocks} north of it, on its side of the gate. */
        void comes(double blocks) {
            person.teleportTo(level, at.add(0, 0, -blocks), 0f, 0f);
        }
    }

    /** Runs {@code step} each tick with the ticks since the warden stood, until it says that the test is over. */
    private static void run(GameTestHelper helper, int slot, BiPredicate<Post, Integer> step) {
        Post[] post = {null};
        int[] tick = {0};
        boolean[] over = {false};
        ServerLevel level = helper.getLevel();
        BlockPos place = new BlockPos(X + slot * STEP + 8, Y, Z + 8);
        TestTicks.each(helper, () -> {
            if (post[0] == null || over[0]) {
                return;
            }
            if (step.test(post[0], tick[0]++)) {
                over[0] = true;
                post[0].warden().discard();
                helper.succeed();
                return;
            }
            expect(
                    helper,
                    tick[0] < LONGEST,
                    "over by now, it %s",
                    post[0].warden().gesture());
        });
        FarChunks.awaitEntityTicking(helper, level, place, () -> {
            Vec3 at = Vec3.atBottomCenterOf(place);
            MockPlayer person = MockPlayers.join(helper, "WardenVisitor" + slot);
            person.player().setGameMode(GameType.SURVIVAL);
            person.player().setNoGravity(true);
            Wardens.place(level, List.of(new Wardens.Post(at, GATE, false)));
            post[0] = new Post(level, at, wardens(level, at).getFirst(), person);
            post[0].comes(TUNING.watchBlocks() + 6);
        });
    }

    private static List<Warden> wardens(ServerLevel level, Vec3 at) {
        return level.getEntities(CreatureRegistry.WARDEN, AABB.ofSize(at, 3, 8, 3), Warden::isAlive);
    }

    /**
     * It turns to whoever is in sight, refuses at sixteen blocks, waves, and rests; to come again is to be refused
     * again.
     */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void itRefusesAndThenWavesThrough(GameTestHelper helper) {
        int near = 20;
        int back = near + GESTURES + 100;
        run(helper, 0, (post, tick) -> {
            Gesture gesture = post.warden().gesture();
            if (tick == 5) {
                post.comes(TUNING.watchBlocks() - 2);
            }
            if (tick == near) {
                expect(helper, gesture == Gesture.RESTS, "it only watches so far off, it %s", gesture);
                post.comes(TUNING.haltBlocks() - 2);
            }
            int since = tick - near;
            if (since > 2 && since < TUNING.refuseTicks() - 2) {
                expect(helper, gesture == Gesture.REFUSES, "%s ticks on it %s", since, gesture);
            } else if (since > TUNING.refuseTicks() + 2 && since < GESTURES - 2) {
                expect(helper, gesture == Gesture.WAVES, "%s ticks on it %s", since, gesture);
                // Half a turn, from whoever came to the gate behind it.
                if (since > TUNING.refuseTicks() + 180 / TUNING.turnDegrees() + 2) {
                    expect(helper, off(post.warden().getYRot(), GATE) < 1, "it waves to %s", post.warden());
                }
            } else if (since > GESTURES + 4 && tick < back) {
                expect(helper, gesture == Gesture.RESTS, "it does so once: %s ticks on it %s", since, gesture);
            }
            if (tick == back) {
                post.comes(TUNING.watchBlocks() + 6);
            }
            if (tick == back + 5) {
                post.comes(TUNING.haltBlocks() - 2);
            }
            return tick > back + 5 && gesture == Gesture.REFUSES;
        });
    }

    /**
     * The first time a charter's member is refused, the recording is sent to it, and the palm stays up for as long as
     * that is on the screen. The next time it is not sent again, and the palm is up as long as for anybody.
     */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theRecordingPlaysOnceForACharter(GameTestHelper helper) {
        int near = 10;
        int waves = near + TUNING.recordingTicks();
        int back = waves + TUNING.waveTicks() + 20;
        MockPlayer[] mate = {null};
        run(helper, 8, (post, tick) -> {
            Gesture gesture = post.warden().gesture();
            MinecraftServer server = post.level().getServer();
            if (tick == 5) {
                TestCharters.found(helper, server, post.person().player());
                mate[0] = MockPlayers.join(helper, "WardenMate");
                CharterId charter = Charters.readableCharterOf(
                                server, post.person().player().getUUID())
                        .orElseThrow()
                        .id();
                TestCharters.join(helper, server, charter, post.person().player(), mate[0].player());
                // A second warden of the hall, which sees them in the same tick.
                Wardens.place(post.level(), List.of(new Wardens.Post(beside(post), GATE, true)));
            }
            if (tick <= 5) {
                return false;
            }
            Warden second = wardens(post.level(), beside(post)).getFirst();
            if (tick == near || tick == back + 5) {
                expect(helper, halts(post) == (tick == near ? 0 : 1), "sent %s times by tick %s", halts(post), tick);
                post.comes(TUNING.haltBlocks() - 2);
            }
            if (tick > near + 2 && tick < waves - 2) {
                expect(helper, gesture == Gesture.REFUSES, "at %s of the recording it %s", tick - near, gesture);
                expect(helper, second.gesture() == Gesture.REFUSES, "the second one %s meanwhile", second.gesture());
                expect(helper, halts(post) == 1, "sent %s times", halts(post));
            } else if (tick > waves + 2 && tick < waves + TUNING.waveTicks() - 2) {
                expect(helper, gesture == Gesture.WAVES, "after the recording it %s", gesture);
            }
            if (tick == back) {
                post.comes(TUNING.watchBlocks() + 6);
            }
            if (tick < back + 5 + TUNING.refuseTicks() + 3) {
                return false;
            }
            expect(helper, gesture == Gesture.WAVES, "the second time it is as short as for anybody, it %s", gesture);
            expect(helper, halts(post) == 1, "sent %s times", halts(post));
            // Every member has it in their log, and it is saved with the charter's others.
            TransmissionData data = TransmissionData.get(server);
            TransmissionData saved = TransmissionData.CODEC
                    .parse(
                            NbtOps.INSTANCE,
                            TransmissionData.CODEC
                                    .encodeStart(NbtOps.INSTANCE, data)
                                    .getOrThrow())
                    .getOrThrow();
            CharterId charter = Charters.readableCharterOf(
                            server, mate[0].player().getUUID())
                    .orElseThrow()
                    .id();
            for (TransmissionData each : List.of(data, saved)) {
                expect(
                        helper,
                        each.progress(charter)
                                .received(mate[0].player().getUUID())
                                .contains(HALT),
                        "a crewmate elsewhere has %s",
                        each.progress(charter));
            }
            second.discard();
            return true;
        });
    }

    private static Vec3 beside(Post post) {
        return post.at().add(4, 0, 0);
    }

    /** How often Checkpoint's recording has gone out to the charter of whoever visits. */
    private static long halts(Post post) {
        return Charters.readableCharterOf(
                        post.level().getServer(), post.person().player().getUUID())
                .map(charter -> HALTED.stream().filter(charter.id()::equals).count())
                .orElse(0L);
    }

    /** Its face follows whoever is nearest, a little at a time; with nobody there it looks away from the gate. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void itsFaceFollows(GameTestHelper helper) {
        float[] last = {Float.NaN};
        run(helper, 1, (post, tick) -> {
            float yaw = post.warden().getYRot();
            if (!Float.isNaN(last[0])) {
                float turned = Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - last[0]));
                expect(helper, turned <= TUNING.turnDegrees() + 0.01, "it turns by %s in a tick", turned);
            }
            last[0] = yaw;
            if (tick == 10) {
                expect(helper, off(yaw, 180) < 1, "with nobody there it looks to the north, at %s", yaw);
                post.person().teleportTo(post.level(), post.at().add(TUNING.haltBlocks() + 4, 0, 0), 0f, 0f);
            }
            if (tick == 80) {
                expect(helper, off(yaw, -90) < 1, "it looks to the east, at %s", yaw);
                post.person().player().setGameMode(GameType.SPECTATOR);
            }
            if (tick < 160) {
                return false;
            }
            expect(helper, off(yaw, 180) < 1, "it has no eye for a spectator, it looks at %s", yaw);
            return true;
        });
    }

    private static float off(float yaw, float from) {
        return Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - from));
    }

    /** Nothing harms it or meets it, and it does nothing to whoever stands in it. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void itIsOnlyThere(GameTestHelper helper) {
        run(helper, 2, (post, tick) -> {
            Warden warden = post.warden();
            if (tick == 0) {
                post.comes(0);
                expect(helper, !warden.isPickable(), "a click goes through it");
                expect(helper, !warden.canBeCollidedWith(post.person().player()), "nobody runs into it");
                expect(helper, !warden.canBeHitByProjectile(), "nor does a shot");
            }
            post.person().player().attack(warden);
            warden.hurtServer(post.level(), post.level().damageSources().explosion(null, null), 100);
            expect(helper, warden.isAlive() && warden.position().equals(post.at()), "it stands where it stood");
            if (tick < GESTURES + 20) {
                return false;
            }
            float health = post.person().player().getHealth();
            expect(helper, health == post.person().player().getMaxHealth(), "it harms nobody, they have %s", health);
            expect(helper, post.person().player().position().distanceTo(post.at()) < 0.01, "nor moves them");
            return true;
        });
    }

    /** Ground that loads again puts none beside one that is there, and one in the place of one that is gone. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void eachPostHasOne(GameTestHelper helper) {
        run(helper, 3, (post, tick) -> {
            List<Wardens.Post> posts = List.of(
                    new Wardens.Post(post.at(), GATE, false),
                    new Wardens.Post(post.at().add(0, 0, 4), GATE, false));
            Wardens.place(post.level(), posts);
            Wardens.place(post.level(), posts);
            expect(helper, wardens(post.level(), post.at()).size() == 1, "one stands at the first post");
            List<Warden> second = wardens(post.level(), post.at().add(0, 0, 4));
            expect(helper, second.size() == 1, "one stands at the second");
            second.getFirst().discard();
            Wardens.place(post.level(), posts);
            second = wardens(post.level(), post.at().add(0, 0, 4));
            expect(helper, second.size() == 1, "one stands there again");
            second.getFirst().discard();
            expect(helper, !CreatureRegistry.WARDEN.canSerialize(), "none is saved, or each load would add four");
            return true;
        });
    }

    /** Nobody uses up its gesture from behind a wall: it refuses them once it sees them. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aWallHidesWhoComes(GameTestHelper helper) {
        int open = 40;
        run(helper, 4, (post, tick) -> {
            if (tick == 0) {
                wall(post, Blocks.STONE);
                post.comes(5);
            }
            if (tick == open) {
                expect(helper, post.warden().gesture() == Gesture.RESTS, "it refuses through a wall");
                wall(post, Blocks.AIR);
            }
            if (tick <= open + 2) {
                return false;
            }
            expect(helper, post.warden().gesture() == Gesture.REFUSES, "now it sees them");
            return true;
        });
    }

    private static void wall(Post post, Block block) {
        BlockPos foot = BlockPos.containing(post.at().add(0, 0, -3));
        for (BlockPos cell : BlockPos.betweenClosed(foot.offset(-3, -3, 0), foot.offset(3, 5, 0))) {
            // room-carver: a wall in the open air of this test's own chunk
            post.level().setBlock(cell, block.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** Whoever comes while it is busy with another is refused in their turn. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void theSecondToComeIsRefusedToo(GameTestHelper helper) {
        comeTwo(helper, 5, TUNING.refuseTicks() + 10, 2);
    }

    /** A crew that comes together is refused once, all of them. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void aCrewIsRefusedTogether(GameTestHelper helper) {
        comeTwo(helper, 6, 0, 1);
    }

    /** One comes, and another {@code later} ticks after them: it refuses {@code times} in all. */
    private static void comeTwo(GameTestHelper helper, int slot, int later, int times) {
        MockPlayer mate = MockPlayers.join(helper, "WardenMate" + slot);
        mate.player().setGameMode(GameType.SURVIVAL);
        mate.player().setNoGravity(true);
        int[] refusals = {0};
        Gesture[] last = {Gesture.RESTS};
        run(helper, slot, (post, tick) -> {
            if (tick == 0) {
                post.comes(6);
            }
            if (tick == later) {
                mate.teleportTo(post.level(), post.at().add(2, 0, -6), 0f, 0f);
            }
            Gesture now = post.warden().gesture();
            refusals[0] += now == Gesture.REFUSES && last[0] != Gesture.REFUSES ? 1 : 0;
            last[0] = now;
            if (tick < 3 * GESTURES) {
                return false;
            }
            expect(helper, refusals[0] == times, "it refused %s times", refusals[0]);
            return true;
        });
    }

    /** Glass between them hides nobody: Checkpoint's stand by booths with windows. */
    @GameTest(maxTicks = MAX_TICKS, skyAccess = true)
    public void itSeesThroughGlass(GameTestHelper helper) {
        run(helper, 7, (post, tick) -> {
            if (tick == 0) {
                wall(post, ColonyKit.WINDOW_GLASS);
                post.comes(5);
            }
            if (tick < 5) {
                return false;
            }
            expect(helper, post.warden().gesture() == Gesture.REFUSES, "it does not see them behind glass");
            wall(post, Blocks.AIR);
            return true;
        });
    }

    /**
     * Checkpoint's hall has four, each in the open on the side a crew comes from, and each waves toward the gate with
     * the arm on that side.
     */
    @GameTest
    public void theHallHasFourPosts(GameTestHelper helper) {
        BlockPos middle = new BlockPos(100, 60, -40);
        Vec3 gate = Vec3.atBottomCenterOf(middle).add(4.5, 0, 0);
        List<Wardens.Post> posts = Wardens.posts(middle);
        expect(helper, posts.size() == 4, "it has %s", posts);
        for (Wardens.Post post : posts) {
            Vec3 way = Vec3.directionFromRotation(0, post.gateYaw());
            Vec3 to = gate.subtract(post.at());
            expect(helper, way.x > 0 && way.z * to.z > 0, "from %s it waves %s", post.at(), way);
            Vec3 arm = Vec3.directionFromRotation(0, post.gateYaw() + (post.leftArm() ? -90 : 90));
            expect(helper, arm.x > 0, "from %s its arm is on the far side of the gate", post.at());
        }
        helper.succeed();
    }
}
