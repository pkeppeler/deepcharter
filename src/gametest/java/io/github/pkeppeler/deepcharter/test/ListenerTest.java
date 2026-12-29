package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.Drifters;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerData;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import io.github.pkeppeler.deepcharter.creature.listener.Listener.Phase;
import io.github.pkeppeler.deepcharter.creature.listener.ListenerTuning;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.DampedHead;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSonar;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.SonarBurstPayload;
import io.github.pkeppeler.deepcharter.pod.SonarBurstTuning;
import io.github.pkeppeler.deepcharter.pod.SonarEcho;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the Listeners (#928), in rooms cut in the Lattice's hornfels over a floor of crystal: one wakes
 * to a ring it has a way to, goes to the place that rang and not to who made it, cuts what it touches there, stands
 * still when nothing rings and goes back after ten seconds of that; it drops down a pod's own shaft and never blocks
 * it; and only a blast breaks one.
 */
public class ListenerTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int LAYER = 5;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 3600;
    private static final ListenerTuning.Body BODY = ListenerTuning.DEFAULT.body();
    private static final ListenerTuning.Ringing RINGING = ListenerTuning.DEFAULT.ringing();
    /** The first room's middle; each test's is 128 on from the one before, as {@code TestSiteTable} claims them. */
    private static final int X = 26432;

    private static final int Z = 30432;
    /** One awake in a room, and a ring that woke it, count 48 blocks round. */
    private static final int STEP = 128;

    private static final int HALF = 13;
    private static final int HEIGHT = 14;
    /** Rows of crystal under the floor. */
    private static final int BED = 30;

    private static final int FLOOR = TestLayers.worldY(LAYER, 120);
    private static final int CHUNK = 16;
    /** Ticks one has to cross a room and more. */
    private static final int COMING_TICKS = 400;

    /** A dry room, a pod in the middle of it, its pilot, and a person on foot. */
    private static final class Room {
        final GameTestHelper helper;
        final ServerLevel level;
        final int x;
        final PodEntity pod;
        final List<Listener> listeners = new ArrayList<>();
        final MockPlayer pilot;
        final MockPlayer walker;
        boolean ready;
        long mark;
        float hull;
        float fuel;
        double height;

        Room(GameTestHelper helper, int index, EntityType<PodEntity> type) {
            this.helper = helper;
            this.level = TestLayers.level(helper, LAYER);
            this.x = X + index * STEP;
            this.pod = TestEntities.create(type, level);
            this.pilot = MockPlayers.join(helper, "listener-pilot-" + index);
            this.walker = MockPlayers.join(helper, "listener-foot-" + index);
        }

        Vec3 at(double dx, double dy, double dz) {
            return new Vec3(x + 0.5 + dx, FLOOR + dy, Z + 0.5 + dz);
        }

        Listener stand(double dx, double dy, double dz) {
            Listener listener = Listeners.stage(level, at(dx, dy, dz));
            listeners.add(listener);
            return listener;
        }

        Listener listener() {
            return listeners.getFirst();
        }

        void fill(int x0, int y0, int z0, int x1, int y1, int z1, Block block) {
            for (BlockPos cell : BlockPos.betweenClosed(x + x0, FLOOR + y0, Z + z0, x + x1, FLOOR + y1, Z + z1)) {
                level.setBlock(cell, block.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        /** The pod pings from where it is, whatever its sonar did a moment ago. */
        void ping() {
            pod.setFuel(100f);
            PodSonar.Result result = PodSonar.ping(pod);
            expect(helper, result == PodSonar.Result.PINGED, "the pod should ping, %s", result);
        }

        long waited() {
            return helper.getTick() - mark;
        }

        void clearUp() {
            listeners.forEach(Listener::discard);
            pod.discard();
            pilot.leave();
            walker.leave();
        }
    }

    /** Room {@code index} with a pod of {@code type}. The sequence goes on once all of it stands. */
    private static GameTestSequence room(GameTestHelper helper, int index, EntityType<PodEntity> type, Room[] into) {
        Room room = new Room(helper, index, type);
        into[0] = room;
        for (MockPlayer mock : List.of(room.pilot, room.walker)) {
            mock.player().setGameMode(GameType.CREATIVE);
            mock.teleportTo(room.level, room.at(0, 0, 0), 0f, 0f);
        }
        TestCleanups.onFinish(helper, () -> room.listeners.forEach(Listener::discard));
        CharterId charter = TestCharters.found(helper, room.level.getServer(), room.pilot.player());
        List<BlockPos> chunks = new ArrayList<>();
        for (int dx = -CHUNK; dx <= CHUNK; dx += CHUNK) {
            for (int dz = -CHUNK; dz <= CHUNK; dz += CHUNK) {
                chunks.add(new BlockPos(room.x + dx, FLOOR, Z + dz));
            }
        }
        FarChunks.awaitAllEntityTicking(helper, room.level, chunks, () -> {
            RoomCarver.carve(
                    room.level,
                    room.x - HALF - 1,
                    room.x + HALF + 1,
                    FLOOR - BED,
                    FLOOR + HEIGHT + 1,
                    Z - HALF - 1,
                    Z + HALF + 1,
                    LayerBlocks.HORNFELS);
            room.fill(-HALF, -BED, -HALF, HALF, -1, HALF, LayerBlocks.LATTICE_CRYSTAL);
            room.fill(-HALF, 0, -HALF, HALF, HEIGHT, HALF, Blocks.AIR);
            PodEntity pod = room.pod;
            pod.setPos(room.at(0, 0, 0));
            pod.setFuel(100f);
            room.level.addFreshEntity(pod);
            PodComponents.register(pod, charter);
            PodComponents.install(pod, ComponentItems.mint(room.level.getServer(), ComponentTrack.HULL, 3, charter));
            pod.setHull(pod.maxHull());
            pod.setOnGround(true);
            room.pilot.player().setGameMode(GameType.SURVIVAL);
            room.walker.player().setGameMode(GameType.SURVIVAL);
            room.walker.teleportTo(room.level, room.at(-HALF + 1, 0, -HALF + 1), 0f, 0f);
            expect(helper, room.pilot.player().startRiding(pod), "the pilot could not board");
            room.ready = true;
        });
        return helper.startSequence()
                .thenWaitUntil(() -> expect(helper, room.ready, "the room is not ready"))
                .thenIdle(5);
    }

    private static GameTestSequence until(GameTestSequence sequence, Room[] into, Phase phase, int ticks) {
        return sequence.thenExecute(() -> into[0].mark = into[0].helper.getTick())
                .thenWaitUntil(() -> {
                    Room room = into[0];
                    expect(
                            room.helper,
                            room.listener().phase() == phase,
                            "it should come to %s, it is at %s, %s, after %s ticks",
                            phase,
                            room.listener().phase(),
                            room.listener().position().subtract(room.at(0, 0, 0)),
                            room.waited());
                })
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(room.helper, room.waited() <= ticks, "%s took %s ticks", phase, room.waited());
                });
    }

    private static Runnable end(Room[] into) {
        return () -> {
            into[0].clearUp();
            into[0].helper.succeed();
        };
    }

    private static boolean told(List<Component> lines, String key) {
        return lines.stream()
                .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("creature.deepcharter." + key));
    }

    /**
     * For a charter that has driven the Great Listener off (#929) none in the Halls wakes: not to their pod's ping, nor
     * to a blast that nobody else is near. For anybody else they wake as ever, there and then.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneWakesForACharterThatHasDrivenTheGreatOneOff(GameTestHelper helper) {
        Room[] into = {null};
        GameTestSequence sequence = room(helper, 18, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    MinecraftServer server = room.level.getServer();
                    CharterId charter = Charters.readableCharterOf(
                                    server, room.pilot.player().getUUID())
                            .orElseThrow()
                            .id();
                    GreatListenerData.update(server, charter, was -> new BossData.Record(1, true));
                    room.walker.player().setGameMode(GameType.SPECTATOR);
                    room.stand(8, 0, -2);
                    room.ping();
                })
                .thenIdle(RINGING.echoTicks())
                .thenExecute(() -> {
                    sleeps(into[0], "their pod's ping");
                    PodCharge.BLASTED
                            .invoker()
                            .onBlasted(into[0].level, AABB.ofSize(into[0].at(0, 1, 0), 2, 2, 2), false);
                })
                .thenIdle(RINGING.echoTicks())
                .thenExecute(() -> {
                    sleeps(into[0], "a blast beside them alone");
                    // Their pod, with nobody in it, and its pilot beside it.
                    into[0].pilot.player().stopRiding();
                    into[0].ping();
                })
                .thenIdle(RINGING.echoTicks())
                .thenExecute(() -> {
                    sleeps(into[0], "their pod with nobody aboard");
                    into[0].walker.player().setGameMode(GameType.SURVIVAL);
                    PodCharge.BLASTED
                            .invoker()
                            .onBlasted(into[0].level, AABB.ofSize(into[0].at(0, 1, 0), 2, 2, 2), false);
                });
        until(sequence, into, Phase.WAKE, RINGING.echoTicks()).thenExecute(end(into));
    }

    private static void sleeps(Room room, String to) {
        expect(
                room.helper,
                room.listener().phase() == Phase.STAND,
                "it should not wake to %s, it is %s",
                to,
                room.listener().phase());
    }

    /**
     * The whole of it, by a pod's own drill: the first run of crystal is unheard, the next wakes one, which says what
     * woke it, takes its time, walks over and cuts; the drill stops and it stands still where it is, costing nothing
     * more; and after ten seconds it goes back to where it stood.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aDrillInCrystalBringsOneAndSilenceSendsItBack(GameTestHelper helper) {
        Room[] into = {null};
        GameTestSequence sequence = room(helper, 0, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    // Past what plain rock is heard at, also where another test's alarm lets it hear half as far again.
                    into[0].stand(12, 0, 9);
                    into[0].pilot.setInput(SPRINT);
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    expect(helper, into[0].pod.drilling(), "the pod should be drilling");
                    expect(
                            helper,
                            into[0].listener().phase() == Phase.STAND,
                            "the first crystal after the crossing is unheard, it is %s",
                            into[0].listener().phase());
                    into[0].pilot.setInput(Input.EMPTY);
                })
                .thenIdle(RINGING.graceGapTicks() + 5)
                .thenExecute(() -> {
                    into[0].hull = into[0].pod.hull();
                    into[0].pilot.setInput(SPRINT);
                });
        sequence = until(sequence, into, Phase.WAKE, 60)
                .thenExecute(() -> into[0].mark = helper.getTick())
                .thenWaitUntil(() -> expect(
                        helper,
                        into[0].pod.hull() < into[0].hull,
                        "no cut yet, it is %s at %s",
                        into[0].listener().phase(),
                        into[0].listener().position()))
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            room.waited() >= BODY.wakeTicks() + BODY.raiseTicks(),
                            "the tell is %s ticks or more, it cut after %s",
                            BODY.wakeTicks() + BODY.raiseTicks(),
                            room.waited());
                    expect(helper, room.waited() <= COMING_TICKS, "it took %s ticks", room.waited());
                    expect(
                            helper,
                            Math.abs(room.hull - room.pod.hull() - BODY.hull()) < 0.01,
                            "a cut takes %s hull, it took %s",
                            BODY.hull(),
                            room.hull - room.pod.hull());
                    expect(
                            helper,
                            told(room.pilot.chatMessages(), "listener_woke_drill"),
                            "the pilot is told what woke it, with the first in the chat: %s",
                            room.pilot.chatMessages());
                    expect(
                            helper,
                            told(room.pilot.chatMessages(), "listener_first"),
                            "the first is explained: %s",
                            room.pilot.chatMessages());
                    expect(
                            helper,
                            told(room.walker.chatMessages(), "listener_first"),
                            "and to who is on foot near it, whoever rang: %s",
                            room.walker.chatMessages());
                    room.pilot.setInput(Input.EMPTY);
                });
        until(sequence, into, Phase.FREEZE, RINGING.quietTicks() + 10)
                .thenExecute(() -> into[0].hull = into[0].pod.hull())
                .thenIdle(BODY.giveUpTicks() - 20)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            room.listener().phase() == Phase.FREEZE,
                            "it stands still for all of the ten seconds, it is %s",
                            room.listener().phase());
                    expect(helper, room.pod.hull() == room.hull, "a still one costs nothing");
                })
                .thenIdle(25)
                .thenExecute(() -> expect(
                        helper,
                        into[0].listener().phase() == Phase.HOME
                                || into[0].listener().phase() == Phase.DUST,
                        "it gives up, it is %s",
                        into[0].listener().phase()))
                .thenExecute(end(into));
    }

    private static boolean isCut(MockPlayer person) {
        DamageSource last = person.player().getLastDamageSource();
        return last != null && last.getMsgId().equals("deepcharter.listener");
    }

    /** It goes to the place and not to the person: one who stands four blocks from what rang is safe. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itCutsWhoStandsWhereItRangAndNobodyBesideIt(GameTestHelper helper) {
        Room[] into = {null};
        Vec3[] decoy = {null};
        float[] health = {0, 0};
        GameTestSequence sequence = room(helper, 1, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    room.stand(-10, 0, 8);
                    decoy[0] = room.at(6, 0, 8);
                    // On its way there and four blocks short of it.
                    room.walker.teleportTo(room.level, room.at(1, 0, 8), 0f, 0f);
                    DrawSources.addDecoy(room.level, decoy[0], 40, room.level.getGameTime() + 900);
                    room.hull = room.pod.hull();
                });
        until(sequence, into, Phase.WALK, 120)
                .thenWaitUntil(() -> expect(
                        helper,
                        into[0].listener().position().distanceTo(decoy[0]) < 2.5,
                        "it is still %s from the decoy",
                        into[0].listener().position().distanceTo(decoy[0])))
                .thenIdle(60)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(helper, !isCut(room.walker), "it passed somebody quiet and left them alone");
                    expect(helper, room.pod.hull() == room.hull, "and the pod too");
                    room.walker.teleportTo(room.level, decoy[0].add(1, 0, 0), 0f, 0f);
                })
                .thenWaitUntil(() -> {
                    float before = health[0];
                    // Its suit may take some of it before the cut does.
                    health[0] = into[0].walker.player().getHealth();
                    expect(helper, isCut(into[0].walker), "who stands at the ring is cut");
                    health[1] = before - health[0];
                })
                .thenExecute(() -> {
                    expect(
                            helper,
                            Math.abs(health[1] - BODY.personDamage()) < 0.01,
                            "a cut takes %s health, it took %s",
                            BODY.personDamage(),
                            health[1]);
                    DamageSource last = into[0].walker.player().getLastDamageSource();
                    expect(
                            helper,
                            last != null && !last.scalesWithDifficulty(),
                            "and as much on every difficulty: %s",
                            last);
                    DrawSources.removeDecoy(into[0].level, decoy[0]);
                    end(into).run();
                });
    }

    /** What it cannot reach it does not hear: behind a wall it stands, and with a gap in the wall it comes. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itHearsThroughOpenSpaceAlone(GameTestHelper helper) {
        Room[] into = {null};
        GameTestSequence sequence = room(helper, 2, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    room.fill(6, 0, -HALF, 6, HEIGHT, HALF, LayerBlocks.HORNFELS);
                    room.stand(10, 0, 0);
                    room.ping();
                })
                .thenIdle(RINGING.echoTicks())
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            room.listener().phase() == Phase.STAND,
                            "it is behind a wall and hears nothing, it is %s",
                            room.listener().phase());
                    room.fill(6, 0, 4, 6, 2, 5, Blocks.AIR);
                    room.ping();
                });
        until(sequence, into, Phase.WAKE, RINGING.echoTicks())
                .thenIdle(2)
                .thenExecute(() -> expect(
                        helper,
                        told(into[0].pilot.chatMessages(), "listener_woke_ping"),
                        "the crew that pinged is told so: %s",
                        into[0].pilot.chatMessages()))
                .thenExecute(end(into));
    }

    /** A pod at the bottom of its own shaft, 3 wide: one drops in after it, cuts, and is no cork. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itDropsDownAThreeWideShaftAndNeverBlocksIt(GameTestHelper helper) {
        shaft(helper, 3, PodRegistry.PROSPECTOR, 1, 1);
    }

    /** The same in a shaft 4 wide. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itDropsDownAFourWideShaftAndNeverBlocksIt(GameTestHelper helper) {
        shaft(helper, 4, PodRegistry.BADGER, 1, 2);
    }

    /**
     * The shaft runs from {@code low} blocks west and north of the middle to {@code high} east and south. The pod at
     * its bottom pings, for a ring that is over before the pod climbs; then it climbs past one that is still, one that
     * is awake and one that is stunned.
     */
    private static void shaft(GameTestHelper helper, int index, EntityType<PodEntity> type, int low, int high) {
        Room[] into = {null};
        int deep = 20;
        double middle = (high - low + 1) / 2.0 - 0.5;
        GameTestSequence sequence = room(helper, index, type, into).thenExecute(() -> {
            Room room = into[0];
            room.fill(-low, -deep, -low, high, -1, high, Blocks.AIR);
            room.pod.setPos(room.at(middle, -deep, middle));
            room.pod.setOnGround(true);
            room.stand(9, 0, 0);
            room.hull = room.pod.hull();
        });
        sequence = sequence.thenIdle(5);
        for (Phase phase : List.of(Phase.FREEZE, Phase.CUT, Phase.STUNNED)) {
            sequence = sequence.thenExecute(() -> {
                        Room room = into[0];
                        room.hull = room.pod.hull();
                        room.mark = helper.getTick();
                    })
                    .thenWaitUntil(() -> {
                        Room room = into[0];
                        // One ping after another, until it has come down and cut.
                        room.pod.setFuel(100f);
                        PodSonar.ping(room.pod);
                        expect(
                                helper,
                                room.pod.hull() < room.hull,
                                "it has not cut the pod in its shaft: %s at %s",
                                room.listener().phase(),
                                room.listener().position().subtract(room.at(0, 0, 0)));
                    })
                    .thenExecute(() -> {
                        Room room = into[0];
                        expect(helper, room.waited() <= 2 * COMING_TICKS, "it took %s ticks", room.waited());
                        expect(
                                helper,
                                room.listener().getY() >= room.pod.getBoundingBox().maxY - 0.1,
                                "it stands on the roof, %s over the pod's floor",
                                room.listener().getY() - room.pod.getY());
                    });
            if (phase == Phase.FREEZE) {
                sequence = until(sequence, into, Phase.FREEZE, RINGING.echoTicks() + 20);
            } else if (phase == Phase.STUNNED) {
                sequence = sequence.thenExecute(() -> {
                    Room room = into[0];
                    Listeners.stun(room.level, room.pod.position(), 24, 100);
                    expect(
                            helper,
                            room.listener().phase() == Phase.STUNNED,
                            "the burst should reach it, it is %s",
                            room.listener().phase());
                });
            }
            sequence = sequence.thenExecute(() -> {
                        Room room = into[0];
                        room.height = room.pod.getY();
                        room.mark = helper.getTick();
                        room.pilot.setInput(JUMP);
                    })
                    .thenIdle(40)
                    .thenExecute(() -> {
                        Room room = into[0];
                        double climbed = room.pod.getY() - room.height;
                        expect(helper, climbed > 4, "with one %s over it the pod climbed %s", phase, climbed);
                        expect(
                                helper,
                                room.listener().getY() < room.pod.getY(),
                                "the pod has passed it: it is at %s, the pod at %s",
                                room.listener().getY(),
                                room.pod.getY());
                        // Down again for the next, with one that stands over the shaft anew.
                        room.pilot.setInput(Input.EMPTY);
                        room.listener().discard();
                        room.listeners.clear();
                        room.pod.setPos(room.at(middle, -deep, middle));
                        room.pod.setHull(room.pod.maxHull());
                        room.stand(9, 0, 0);
                    })
                    .thenIdle(RINGING.echoTicks() + 10);
        }
        sequence.thenExecute(end(into));
    }

    private static final int ALARM_TICKS = DrifterTuning.DEFAULT.alarm().ticks();

    /** A blow does nothing, two blasts break it, and it leaves nothing behind but the alarm. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void onlyABlastBreaksOneAndThatRaisesTheAlarm(GameTestHelper helper) {
        Room[] into = {null};
        room(helper, 5, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    Listener listener = room.stand(9, 0, 0);
                    room.walker.player().attack(listener);
                    expect(
                            helper,
                            listener.getHealth() == listener.getMaxHealth(),
                            "a blow takes nothing, it has %s",
                            listener.getHealth());
                    AABB beside = AABB.ofSize(listener.position().add(1, 0.5, 0), 1, 1, 1);
                    // The zone's alarm is one for all: a test beside this one may have raised it.
                    long before = DrifterAlarm.ticksLeft(room.level, FLOOR);
                    PodCharge.hurtCreatures(room.level, beside, 4);
                    expect(helper, listener.phase() != Phase.DUST, "one blast does not break it");
                    expect(
                            helper,
                            DrifterAlarm.ticksLeft(room.level, FLOOR) == before,
                            "one that stands raises no alarm");
                    PodCharge.hurtCreatures(room.level, beside, 4);
                    expect(helper, listener.phase() == Phase.DUST, "two do, it is %s", listener.phase());
                    int held = Listeners.stun(room.level, listener.position(), 2, 20);
                    expect(helper, held == 0, "a burst holds no dust, it counts %s", held);
                    expect(
                            helper,
                            DrifterAlarm.ticksLeft(room.level, FLOOR) == ALARM_TICKS,
                            "and the zone's alarm begins, it has %s ticks left",
                            DrifterAlarm.ticksLeft(room.level, FLOOR));
                })
                .thenIdle(BODY.dustTicks() + 5)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            told(room.walker.actionBarMessages(), "listener_glances"),
                            "who struck it is told what would break it: %s",
                            room.walker.actionBarMessages());
                    expect(helper, room.listener().isRemoved(), "the dust is gone");
                    List<ItemEntity> left =
                            room.level.getEntitiesOfClass(ItemEntity.class, AABB.ofSize(room.at(9, 0, 0), 8, 8, 8));
                    expect(helper, left.isEmpty(), "it leaves nothing to collect, it left %s", left);
                })
                .thenExecute(end(into));
    }

    /** Two are awake for one pod at once, and a third only under the alarm. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void onePodKeepsTwoAwakeAndTheAlarmAThird(GameTestHelper helper) {
        Room[] into = {null};
        Vec3[] decoy = {null};
        room(helper, 6, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    for (int z : new int[] {-10, -5, 5, 10}) {
                        room.stand(11, 0, z);
                    }
                    decoy[0] = room.at(-10, 0, 0);
                    DrawSources.addDecoy(room.level, decoy[0], 40, room.level.getGameTime() + 2000);
                })
                .thenIdle(4 * BODY.wakeEvery() + 40)
                .thenExecute(() -> {
                    Room room = into[0];
                    long awake = room.listeners.stream()
                            .filter(listener -> listener.phase().awake())
                            .count();
                    // Another test's alarm may ring in this zone, and may have begun a moment ago.
                    boolean alarm = DrifterAlarm.isRinging(room.level, FLOOR);
                    expect(
                            helper,
                            awake == BODY.awake() || (alarm && awake == BODY.awake() + BODY.awakeAlarm()),
                            "%s should be awake, %s are, alarm %s",
                            BODY.awake(),
                            awake,
                            alarm);
                    DrifterAlarm.raise(room.level, FLOOR);
                })
                .thenIdle(4 * BODY.wakeEvery() + 40)
                .thenExecute(() -> {
                    Room room = into[0];
                    long awake = room.listeners.stream()
                            .filter(listener -> listener.phase().awake())
                            .count();
                    expect(
                            helper,
                            awake == BODY.awake() + BODY.awakeAlarm(),
                            "under the alarm %s should be awake, %s are: %s",
                            BODY.awake() + BODY.awakeAlarm(),
                            awake,
                            room.listeners.stream()
                                    .map(one ->
                                            one.phase() + " " + one.position().subtract(room.at(0, 0, 0)))
                                    .toList());
                    DrawSources.removeDecoy(room.level, decoy[0]);
                })
                .thenExecute(end(into));
    }

    /** The gallery's near end, where the pod stands: a length of its own, for rings heard 64 blocks off. */
    private static final BlockPos GALLERY = new BlockPos(26432, FLOOR, 30728);

    private static final int GALLERY_LONG = 64;

    /**
     * Under the alarm three are awake for one pod, also while they come from farther off than a ring is heard without
     * it: five stand 52 to 60 blocks away, and a blast rings every two seconds.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noMoreThanThreeComeFromAsFarAsTheAlarmCarries(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        MockPlayer pilot = MockPlayers.join(helper, "listener-gallery");
        pilot.player().setGameMode(GameType.CREATIVE);
        pilot.teleportTo(level, Vec3.atBottomCenterOf(GALLERY), 0f, 0f);
        CharterId charter = TestCharters.found(helper, level.getServer(), pilot.player());
        PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
        List<Listener> five = new ArrayList<>();
        TestCleanups.onFinish(helper, () -> five.forEach(Listener::discard));
        List<BlockPos> chunks = new ArrayList<>();
        for (int dx = -CHUNK; dx < GALLERY_LONG + CHUNK; dx += CHUNK) {
            for (int dz = -CHUNK; dz <= CHUNK; dz += CHUNK) {
                chunks.add(GALLERY.offset(dx, 0, dz));
            }
        }
        boolean[] ready = {false};
        long[] most = {0};
        FarChunks.awaitAllEntityTicking(helper, level, chunks, () -> {
            RoomCarver.carve(
                    level,
                    GALLERY.offset(-6, -3, -7),
                    GALLERY.offset(GALLERY_LONG + 1, 7, 7),
                    LayerBlocks.HORNFELS.defaultBlockState());
            RoomCarver.carve(
                    level,
                    GALLERY.offset(-4, 0, -5),
                    GALLERY.offset(GALLERY_LONG - 1, 5, 5),
                    Blocks.AIR.defaultBlockState());
            pod.setPos(Vec3.atBottomCenterOf(GALLERY));
            pod.setFuel(100f);
            level.addFreshEntity(pod);
            PodComponents.register(pod, charter);
            PodComponents.install(pod, ComponentItems.mint(level.getServer(), ComponentTrack.HULL, 3, charter));
            pod.setHull(pod.maxHull());
            pilot.player().setGameMode(GameType.SURVIVAL);
            expect(helper, pilot.player().startRiding(pod), "the pilot could not board");
            for (int n = 0; n < 5; n++) {
                five.add(Listeners.stage(level, Vec3.atBottomCenterOf(GALLERY.offset(52 + 2 * n, 0, 2 * n - 4))));
            }
            DrifterAlarm.raise(level, FLOOR);
            ready[0] = true;
        });
        TestTicks.each(helper, () -> {
            if (!ready[0]) {
                return;
            }
            if (helper.getTick() % 40 == 0) {
                PodCharge.BLASTED
                        .invoker()
                        .onBlasted(level, AABB.ofSize(Vec3.atCenterOf(GALLERY.above(3)), 1, 1, 1), false);
            }
            most[0] = Math.max(
                    most[0], five.stream().filter(one -> one.phase().awake()).count());
        });
        helper.startSequence()
                .thenWaitUntil(() -> expect(helper, ready[0], "the gallery is not ready"))
                .thenIdle(6 * BODY.wakeEvery() + 40)
                .thenExecute(() -> {
                    ready[0] = false;
                    int may = BODY.awake() + BODY.awakeAlarm();
                    expect(helper, most[0] == may, "%s may be awake for one pod, %s were", may, most[0]);
                    five.forEach(Listener::discard);
                    pod.discard();
                    pilot.leave();
                    helper.succeed();
                });
    }

    /**
     * A burst that does not go out costs nothing and stuns nobody, and whoever asked for it reads why: the pilot, whose
     * sonar it is not, and the navigator of a pod with no fuel to spare or no power at all.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aRefusedBurstStunsNobodyAndCostsNothing(GameTestHelper helper) {
        Room[] into = {null};
        GameTestSequence sequence = room(helper, 16, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    TestCharters.join(
                            helper,
                            room.level.getServer(),
                            Charters.charterOfOrThrow(
                                            room.level.getServer(),
                                            room.pilot.player().getUUID())
                                    .orElseThrow()
                                    .id(),
                            room.pilot.player(),
                            room.walker.player());
                    expect(helper, room.walker.player().startRiding(room.pod), "the navigator could not board");
                    fit(room, ComponentTrack.SONAR_BURST);
                    room.stand(9, 0, 0);
                })
                .thenIdle(5);
        sequence = refused(sequence, into, true, 100f, "not_navigator");
        sequence = refused(sequence, into, false, PodTuning.DEFAULT.fuel().urgentFuelPercent() + 1, "burst_low_power");
        sequence = refused(sequence, into, false, 0f, "no_power");
        sequence.thenExecute(() -> {
                    into[0].pod.setFuel(100f);
                    // As a refuel does: a full tank alone leaves a pod that ran dry dark.
                    into[0].pod.setStranded(false);
                })
                .thenIdle(2)
                .thenExecute(() -> into[0].walker.send(new SonarBurstPayload()))
                .thenIdle(PAYLOAD_TICKS)
                .thenExecute(() -> expect(
                        helper,
                        into[0].listener().phase() == Phase.STUNNED,
                        "with fuel and a navigator it goes out, the Listener is %s",
                        into[0].listener().phase()))
                .thenExecute(end(into));
    }

    /** Ticks in which the server has answered a payload. */
    private static final int PAYLOAD_TICKS = 3;

    private static GameTestSequence refused(
            GameTestSequence sequence, Room[] into, boolean pilot, float fuel, String line) {
        return sequence.thenExecute(() -> into[0].pod.setFuel(fuel))
                // A pod that runs dry goes dark at its own next tick.
                .thenIdle(2)
                .thenExecute(() -> {
                    into[0].fuel = into[0].pod.fuel();
                    (pilot ? into[0].pilot : into[0].walker).send(new SonarBurstPayload());
                })
                .thenIdle(PAYLOAD_TICKS)
                .thenExecute(() -> {
                    Room room = into[0];
                    MockPlayer who = pilot ? room.pilot : room.walker;
                    expect(
                            room.helper,
                            room.listener().phase() == Phase.STAND,
                            "%s: it stuns nobody, the Listener is %s",
                            line,
                            room.listener().phase());
                    // A burst takes many times what an idle pod does in these ticks.
                    expect(
                            room.helper,
                            room.fuel - room.pod.fuel() < 1,
                            "%s: it cost %s",
                            line,
                            room.fuel - room.pod.fuel());
                    expect(
                            room.helper,
                            who.actionBarMessages().stream()
                                    .anyMatch(shown -> shown.getContents() instanceof TranslatableContents contents
                                            && contents.getKey().equals("deepcharter.pod.sonar." + line)),
                            "%s should be told, they read %s",
                            line,
                            who.actionBarMessages());
                });
    }

    /** A pod that has left the layer and come back cuts its first crystal unheard again. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aPodThatComesBackIsUnheardAtFirst(GameTestHelper helper) {
        Room[] into = {null};
        GameTestSequence sequence = room(helper, 17, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> into[0].pilot.setInput(SPRINT))
                .thenIdle(30)
                .thenExecute(() -> into[0].pilot.setInput(Input.EMPTY))
                .thenIdle(RINGING.graceGapTicks() + 5)
                .thenExecute(() -> {
                    Room room = into[0];
                    room.pilot.setInput(SPRINT);
                    room.stand(9, 0, 9);
                });
        until(sequence, into, Phase.WAKE, 60)
                .thenExecute(() -> {
                    Room room = into[0];
                    room.pilot.setInput(Input.EMPTY);
                    room.listener().discard();
                    room.listeners.clear();
                    BlockPos pocket = new BlockPos(room.x, TestLayers.worldY(4, 100), Z);
                    RoomCarver.carve(
                            room.level,
                            pocket.offset(-4, -2, -4),
                            pocket.offset(4, 6, 4),
                            LayerBlocks.HORNFELS.defaultBlockState());
                    RoomCarver.carve(
                            room.level,
                            pocket.offset(-3, 0, -3),
                            pocket.offset(3, 5, 3),
                            Blocks.AIR.defaultBlockState());
                    room.pod.setPos(Vec3.atBottomCenterOf(pocket));
                })
                .thenIdle(45)
                .thenExecute(() -> into[0].pod.setPos(into[0].at(6, 0, -6)))
                .thenIdle(BODY.wakeEvery())
                .thenExecute(() -> {
                    Room room = into[0];
                    room.pod.setFuel(100f);
                    room.stand(9, 0, 9);
                    room.pilot.setInput(SPRINT);
                })
                .thenIdle(50)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(helper, room.pod.drilling(), "the pod should be drilling");
                    expect(
                            helper,
                            room.listener().phase() == Phase.STAND,
                            "the first crystal after it came back is unheard, it is %s",
                            room.listener().phase());
                })
                .thenExecute(end(into));
    }

    /** One that a burst holds counts as what it was: one that walked is one of those awake, one that stood is not. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aStunnedOneCountsAsWhatItWas(GameTestHelper helper) {
        Room[] into = {null};
        Vec3[] decoy = {null};
        boolean[] alarm = {false};
        int held = 2000;
        room(helper, 14, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    for (int z : new int[] {-10, -5, 5, 10}) {
                        room.stand(11, 0, z);
                    }
                    // Two that stand are held as they stand: the other two are all that may wake.
                    for (Listener asleep : room.listeners.subList(0, 2)) {
                        Listeners.stun(room.level, asleep.position(), 0.5, held);
                    }
                    decoy[0] = room.at(-10, 0, 0);
                    DrawSources.addDecoy(room.level, decoy[0], 40, room.level.getGameTime() + held);
                })
                .thenWaitUntil(() -> {
                    for (Listener free : into[0].listeners.subList(2, 4)) {
                        expect(
                                helper,
                                free.phase() == Phase.WALK || free.phase() == Phase.CUT,
                                "those that are held as they stand keep nobody asleep, it is %s",
                                free.phase());
                    }
                })
                .thenExecute(() -> {
                    Room room = into[0];
                    for (Listener walker : room.listeners.subList(2, 4)) {
                        Listeners.stun(room.level, walker.position(), 0.5, held);
                    }
                    room.stand(11, 0, 0);
                    room.stand(11, 0, 2);
                    alarm[0] = DrifterAlarm.isRinging(room.level, FLOOR);
                })
                .thenIdle(4 * BODY.wakeEvery() + 40)
                .thenExecute(() -> {
                    Room room = into[0];
                    // Another test's alarm may ring in this zone, and leaves room for more.
                    boolean rings = alarm[0] || DrifterAlarm.isRinging(room.level, FLOOR);
                    long more = room.listeners.subList(4, 6).stream()
                            .filter(listener -> listener.phase() != Phase.STAND)
                            .count();
                    expect(
                            helper,
                            more <= (rings ? BODY.awakeAlarm() : 0),
                            "two that are held as they walk are two of those awake, %s more woke, alarm %s",
                            more,
                            rings);
                    DrawSources.removeDecoy(room.level, decoy[0]);
                })
                .thenExecute(end(into));
    }

    /** A pod with nobody aboard in its way stops it: it stands against the hull, never in it, and leaves it whole. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itStopsAtAnEmptyPodInItsWay(GameTestHelper helper) {
        Room[] into = {null};
        Vec3[] decoy = {null};
        double[] near = {Double.MAX_VALUE};
        boolean[] inside = {false};
        GameTestSequence sequence = room(helper, 15, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    room.pilot.player().stopRiding();
                    room.pilot.teleportTo(room.level, room.at(HALF - 1, 0, HALF - 1), 0f, 0f);
                    room.hull = room.pod.hull();
                    room.stand(9, 0, 0);
                    decoy[0] = room.at(-9, 0, 0);
                    DrawSources.addDecoy(room.level, decoy[0], 40, room.level.getGameTime() + 1000);
                });
        until(sequence, into, Phase.WALK, 120)
                .thenExecute(() -> into[0].mark = helper.getTick())
                .thenWaitUntil(() -> {
                    Room room = into[0];
                    AABB hull = room.pod.getBoundingBox();
                    AABB body = room.listener().getBoundingBox();
                    near[0] =
                            Math.min(near[0], hull.distanceToSqr(room.listener().position()));
                    inside[0] |= hull.intersects(body.deflate(0.01));
                    expect(helper, room.waited() > COMING_TICKS / 2, "it is still on its way");
                })
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(helper, !inside[0], "it never walks into the hull");
                    expect(helper, near[0] < 1, "it came up to the hull, %s blocks off", Math.sqrt(near[0]));
                    expect(helper, room.pod.hull() == room.hull, "and leaves an empty pod whole");
                    DrawSources.removeDecoy(room.level, decoy[0]);
                })
                .thenExecute(end(into));
    }

    /** With no way back it falls to dust; with one it walks home and stands again. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itWalksHomeWhereItCan(GameTestHelper helper) {
        Room[] into = {null};
        Vec3[] stood = {null};
        GameTestSequence sequence = room(helper, 7, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    stood[0] = room.stand(10, 0, 8).position();
                    // Long enough for a walk of 12 blocks and more, which it then has to go back.
                    DrawSources.addDecoy(room.level, room.at(-9, 0, 8), 40, room.level.getGameTime() + 160);
                });
        sequence = until(sequence, into, Phase.WALK, 120);
        sequence = until(sequence, into, Phase.FREEZE, 160);
        sequence = until(sequence, into, Phase.HOME, BODY.giveUpTicks() + 5)
                .thenIdle(5)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            told(room.pilot.actionBarMessages(), "listener_leaves"),
                            "the crew near the decoy is told that it is over: %s",
                            room.pilot.actionBarMessages());
                    // A burst on the way holds it, and then it goes on as deaf as it was.
                    Listeners.stun(room.level, room.listener().position(), 5, 40);
                    expect(helper, room.listener().phase() == Phase.STUNNED, "the burst holds it");
                });
        sequence = until(sequence, into, Phase.HOME, 45)
                .thenExecute(() ->
                        DrawSources.addDecoy(into[0].level, into[0].at(0, 0, 4), 40, into[0].level.getGameTime() + 20));
        until(sequence, into, Phase.STAND, COMING_TICKS)
                .thenExecute(() -> expect(
                        helper,
                        into[0].listener().position().distanceTo(stood[0]) < 0.1,
                        "it stands %s from where it stood",
                        into[0].listener().position().distanceTo(stood[0])))
                .thenExecute(() -> into[0].ping())
                .thenIdle(RINGING.echoTicks())
                .thenExecute(() -> expect(
                        helper,
                        into[0].listener().phase() == Phase.STAND,
                        "who waited it out is rid of it for a while, it is %s",
                        into[0].listener().phase()))
                .thenExecute(end(into));
    }

    /**
     * The way home goes down six steps: it asks for no way while it falls from one to the next, and comes down to
     * where it stood.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itWalksHomeDownSteps(GameTestHelper helper) {
        Room[] into = {null};
        Vec3[] stood = {null};
        int steps = 6;
        GameTestSequence sequence = room(helper, 11, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    for (int step = 1; step <= steps; step++) {
                        room.fill(-HALF, step - 1, 5, 5 - step, step - 1, 9, LayerBlocks.HORNFELS);
                    }
                    stood[0] = room.stand(10, 0, 7).position();
                    DrawSources.addDecoy(
                            room.level, room.at(-8, steps, 7), 40, room.level.getGameTime() + COMING_TICKS);
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        into[0].listener().getY() > FLOOR + steps - 0.1,
                        "it should climb the steps, it is at %s",
                        into[0].listener().position().subtract(into[0].at(0, 0, 0))))
                .thenExecute(() -> DrawSources.removeDecoy(into[0].level, into[0].at(-8, steps, 7)));
        sequence = until(sequence, into, Phase.HOME, BODY.giveUpTicks() + 30);
        until(sequence, into, Phase.STAND, COMING_TICKS)
                .thenExecute(() -> expect(
                        helper,
                        into[0].listener().position().distanceTo(stood[0]) < 0.1,
                        "it stands %s from where it stood",
                        into[0].listener().position().distanceTo(stood[0])))
                .thenExecute(end(into));
    }

    /** One that a pod stands on gives way to a free side; with none, at the bottom of a shaft, it is dust. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itGivesWayToAPodAndIsDustUnderOneInAShaft(GameTestHelper helper) {
        Room[] into = {null};
        room(helper, 12, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> into[0].stand(0.8, 0, 0))
                .thenIdle(80)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            room.listener().phase() == Phase.STAND
                                    && !room.listener()
                                            .getBoundingBox()
                                            .deflate(0.11)
                                            .intersects(room.pod.getBoundingBox()),
                            "it stands whole beside the hull, it is %s at %s",
                            room.listener().phase(),
                            room.listener().position().subtract(room.at(0, 0, 0)));
                    room.listener().discard();
                    room.listeners.clear();
                    room.fill(-1, -6, -1, 1, -1, 1, Blocks.AIR);
                    room.pod.setPos(room.at(0, -6, 0));
                    room.pod.setOnGround(true);
                    room.stand(0, -6, 0);
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        into[0].listener().phase() == Phase.DUST,
                        "with no side free it is dust, it is %s",
                        into[0].listener().phase()))
                .thenExecute(end(into));
    }

    /**
     * Crystal broken by hand is heard 16 blocks off, and half as far again under the alarm; a pocket of gas that goes
     * off rings nothing, and a charge in its place does.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theAlarmCarriesAHandFartherAndGasRingsNothing(GameTestHelper helper) {
        Room[] into = {null};
        boolean[] quiet = {false};
        BlockPos[] pocket = {null};
        GameTestSequence sequence = room(helper, 13, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    // 19.7 blocks from the crystal that is broken.
                    room.stand(8, 0, -2);
                    quiet[0] = !DrifterAlarm.isRinging(room.level, FLOOR);
                    breakCrystal(room, -10, -10);
                })
                .thenIdle(RINGING.handTicks())
                .thenExecute(() -> {
                    Room room = into[0];
                    // Another test's alarm may ring in this zone.
                    if (quiet[0] && !DrifterAlarm.isRinging(room.level, FLOOR)) {
                        expect(
                                helper,
                                room.listener().phase() == Phase.STAND,
                                "19.7 blocks off it hears no hand, it is %s",
                                room.listener().phase());
                    }
                    room.listener().discard();
                    room.listeners.clear();
                    room.stand(8, 0, -2);
                    DrifterAlarm.raise(room.level, FLOOR);
                })
                .thenIdle(BODY.wakeEvery())
                .thenExecute(() -> breakCrystal(into[0], -11, -10));
        sequence = until(sequence, into, Phase.WAKE, RINGING.handTicks())
                .thenIdle(2)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            told(room.walker.chatMessages(), "listener_woke_hand"),
                            "who broke it is told so: %s",
                            room.walker.chatMessages());
                    room.listener().discard();
                    room.listeners.clear();
                    room.stand(8, 0, 6);
                    pocket[0] = BlockPos.containing(room.at(9, -1, -9));
                    room.level.setBlock(pocket[0], HazardBlocks.GAS_POCKET.defaultBlockState(), Block.UPDATE_CLIENTS);
                })
                .thenIdle(BODY.wakeEvery())
                .thenExecute(() -> GasHazard.vent(into[0].level, pocket[0]))
                .thenIdle(RINGING.echoTicks())
                .thenExecute(() -> {
                    expect(
                            helper,
                            into[0].listener().phase() == Phase.STAND,
                            "gas rings nothing, it is %s",
                            into[0].listener().phase());
                    PodCharge.BLASTED.invoker().onBlasted(into[0].level, new AABB(pocket[0]), false);
                });
        until(sequence, into, Phase.WAKE, RINGING.echoTicks()).thenExecute(end(into));
    }

    private static void breakCrystal(Room room, int dx, int dz) {
        BlockPos crystal = BlockPos.containing(room.at(dx, -1, dz));
        room.walker.teleportTo(room.level, room.at(dx - 1, 0, dz - 1), 0f, 0f);
        expect(
                room.helper,
                room.walker.player().gameMode.destroyBlock(crystal),
                "the hand should break the crystal at %s",
                crystal);
    }

    /** A part of the pod's own charter, fitted. */
    private static void fit(Room room, ComponentTrack track) {
        CharterId charter = Charters.charterOfOrThrow(
                        room.level.getServer(), room.pilot.player().getUUID())
                .orElseThrow()
                .id();
        PodComponents.install(room.pod, ComponentItems.mint(room.level.getServer(), track, 1, charter));
    }

    /**
     * A burst holds the one near for five seconds, noise or not, and is a ring to the one out of its reach. It is
     * refused without the part, and again until it has charged.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aBurstStunsTheNearAndCallsTheFar(GameTestHelper helper) {
        Room[] into = {null};
        SonarBurstTuning burst = SonarBurstTuning.DEFAULT;
        room(helper, 8, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    room.pod.setPos(room.at(-10, 0, -10));
                    room.stand(-4, 0, -10);
                    room.stand(11, 0, 11);
                    expect(
                            helper,
                            PodSonarBurst.burst(room.pod).refusal().equals(Optional.of(PodSonarBurst.Refusal.NO_PART)),
                            "no part, no burst");
                    fit(room, ComponentTrack.SONAR_BURST);
                    float before = room.pod.fuel();
                    PodSonarBurst.Outcome out = PodSonarBurst.burst(room.pod);
                    expect(helper, out.refusal().isEmpty() && out.stunned() == 1, "with the part it bursts, %s", out);
                    expect(helper, room.pod.fuel() < before, "and pays for it");
                    expect(
                            helper,
                            PodSonarBurst.burst(room.pod).refusal().equals(Optional.of(PodSonarBurst.Refusal.CHARGING)),
                            "and then it charges");
                    expect(
                            helper,
                            room.listeners.getFirst().phase() == Phase.STUNNED
                                    && room.listeners.getLast().phase() == Phase.STAND,
                            "the near one is stunned and the far one is not: %s, %s",
                            room.listeners.getFirst().phase(),
                            room.listeners.getLast().phase());
                    // It would go to this, if it could.
                    DrawSources.addDecoy(room.level, room.at(-9, 0, -6), 12, room.level.getGameTime() + 400);
                })
                .thenIdle(RINGING.echoTicks())
                .thenExecute(() -> {
                    Room room = into[0];
                    Vec3 far = room.pod.position().add(0, burst.noiseBlocks() - 4, 0);
                    expect(
                            helper,
                            Drifters.heardBy(room.level, far, 1)
                                    .filter(noise -> noise.kind() == Drifters.Kind.BURST)
                                    .isPresent(),
                            "drifters %s blocks off hear it, they hear %s",
                            burst.noiseBlocks() - 4,
                            Drifters.heardBy(room.level, far, 1));
                    expect(
                            helper,
                            room.listeners.getLast().phase().awake(),
                            "the one out of its reach comes to it, it is %s",
                            room.listeners.getLast().phase());
                    expect(
                            helper,
                            room.listeners.getFirst().phase() == Phase.STUNNED,
                            "the near one is still held, whatever rings, it is %s",
                            room.listeners.getFirst().phase());
                })
                .thenIdle(burst.stunTicks() - RINGING.echoTicks() + 5)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            room.listeners.getFirst().phase() != Phase.STUNNED,
                            "and is let go after %s ticks",
                            burst.stunTicks());
                    DrawSources.removeDecoy(room.level, room.at(-9, 0, -6));
                })
                .thenExecute(end(into));
    }

    /**
     * Under a damped head crystal rings 12 blocks and no farther, and takes half as long again; rock is cut as fast as
     * ever.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aDampedHeadIsQuietAndSlowInCrystalAlone(GameTestHelper helper) {
        Room[] into = {null};
        double[] rows = new double[4];
        GameTestSequence sequence = room(helper, 9, PodRegistry.PROSPECTOR, into)
                // Farther off than a damped head is heard under the alarm that another room may have raised.
                .thenExecute(() -> into[0].stand(13, 0, 13))
                .thenIdle(5);
        // Crystal, then rock, each without the head and with it.
        for (int n = 0; n < 4; n++) {
            int run = n;
            sequence = sequence.thenExecute(() -> {
                        Room room = into[0];
                        room.fill(
                                -1,
                                -BED,
                                -1,
                                1,
                                -1,
                                1,
                                run % 2 == 0 ? LayerBlocks.LATTICE_CRYSTAL : LayerBlocks.SILTSTONE);
                        room.pod.setPos(room.at(0, 0, 0));
                        room.pod.setFuel(100f);
                        if (run == 2) {
                            fit(room, ComponentTrack.DAMPED_HEAD);
                        }
                        room.height = room.pod.getY();
                        room.pilot.setInput(SPRINT);
                    })
                    // Crystal is slow: a row takes seconds, and the ratio needs a few rows.
                    .thenIdle(run % 2 == 0 ? 900 : 300)
                    .thenExecute(() -> {
                        Room room = into[0];
                        rows[run] = room.height - room.pod.getY();
                        room.pilot.setInput(Input.EMPTY);
                        if (run == 2) {
                            expect(
                                    helper,
                                    room.listener().phase() == Phase.STAND,
                                    "18 blocks off it hears no crystal under a damped head, it is %s",
                                    room.listener().phase());
                        }
                    })
                    .thenIdle(RINGING.graceGapTicks() + 5);
        }
        sequence.thenExecute(() -> {
                    double rock = rows[1] / rows[3];
                    expect(
                            helper,
                            Math.abs(rows[0] / DampedHead.SLOWER - rows[2]) < 1,
                            "crystal takes half as long again, %s rows became %s",
                            rows[0],
                            rows[2]);
                    expect(
                            helper,
                            Math.abs(rock - 1) < 0.2,
                            "rock takes as long as before, %s rows became %s",
                            rows[1],
                            rows[3]);
                })
                .thenExecute(end(into));
    }

    /**
     * An Echo is in one ping's picture and gone from the next: contacts that moved where nothing is, which the
     * listener's part never hears; and the navigator is told once what to do about them.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void anEchoIsGoneFromTheNextPing(GameTestHelper helper) {
        Room[] into = {null};
        List<SonarEcho> first = new ArrayList<>();
        room(helper, 10, PodRegistry.PROSPECTOR, into)
                .thenExecute(() -> {
                    Room room = into[0];
                    TestCharters.join(
                            helper,
                            room.level.getServer(),
                            Charters.charterOfOrThrow(
                                            room.level.getServer(),
                                            room.pilot.player().getUUID())
                                    .orElseThrow()
                                    .id(),
                            room.pilot.player(),
                            room.walker.player());
                    expect(helper, room.walker.player().startRiding(room.pod), "the navigator could not board");
                    fit(room, ComponentTrack.LISTENER);
                    long seed = 0;
                    while (RandomSource.create(seed).nextDouble() >= 0.2) {
                        seed++;
                    }
                    Listeners.seedEchoes(room.pod, RandomSource.create(seed));
                    room.ping();
                    first.addAll(moved(room));
                    expect(helper, !first.isEmpty(), "the ping has an Echo");
                    for (SonarEcho echo : first) {
                        double away = Math.sqrt(echo.pos().distToCenterSqr(room.pod.position()));
                        expect(
                                helper,
                                away > 8 && away <= SonarTuning.DEFAULT.rangeBlocks() + 1,
                                "it lies in the ping's reach and off the hull, %s away",
                                away);
                    }
                })
                .thenIdle(SonarTuning.DEFAULT.cooldownTicks() + 5)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(helper, PodListening.heard(room.pod).isEmpty(), "the geophone hears nothing");
                    room.ping();
                    expect(helper, moved(room).isEmpty(), "the next ping has none: %s", moved(room));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    Room room = into[0];
                    expect(
                            helper,
                            told(room.walker.chatMessages(), "echo_gone"),
                            "the navigator is told what to do: %s",
                            room.walker.chatMessages());
                    expect(helper, !told(room.pilot.chatMessages(), "echo_gone"), "and nobody else");
                })
                .thenExecute(end(into));
    }

    private static List<SonarEcho> moved(Room room) {
        return PodSonar.reading(room.pod).orElseThrow().echoes().stream()
                .filter(echo -> echo.kind() == SonarKind.MOVED)
                .toList();
    }
}
