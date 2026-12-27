package io.github.pkeppeler.deepcharter.test.support;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjIntConsumer;
import java.util.function.ToIntFunction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.PlayerList;

/**
 * The one way a server GameTest changes the server's simulation or view distance, which every test shares. A test holds
 * a distance until it ends, however it ends, and the last to let go puts back what the server had before the first.
 *
 * <p>Two tests that each saved and restored it themselves left it changed for the rest of the run (#2669): the second
 * saved what the first had set, and restored that last. So {@link #judge} fails a test that sets one any other way.
 * Server thread only.
 */
public final class ServerDistances {
    /** A distance of the server, in chunks. */
    private enum Distance {
        SIMULATION("simulation", PlayerList::getSimulationDistance, PlayerList::setSimulationDistance),
        VIEW("view", PlayerList::getViewDistance, PlayerList::setViewDistance);

        private final String text;
        private final ToIntFunction<PlayerList> read;
        private final ObjIntConsumer<PlayerList> write;
        /** The tests that hold it. */
        private final List<GameTestInfo> holders = new ArrayList<>();
        /** What the server had before any test ran. */
        private int own;
        /** What the tests that hold it asked for. */
        private int held;

        Distance(String text, ToIntFunction<PlayerList> read, ObjIntConsumer<PlayerList> write) {
            this.text = text;
            this.read = read;
            this.write = write;
        }

        private int expected() {
            return holders.isEmpty() ? own : held;
        }

        private void hold(GameTestHelper helper, int chunks) {
            GameTestInfo test = MockPlayers.testInfo(helper);
            if (!holders.isEmpty() && held != chunks) {
                throw new IllegalStateException(test.id() + " asks for a " + text + " distance of " + chunks + " while "
                        + holders.getFirst().id() + " holds it at " + held
                        + ": give one of them an environment of its own");
            }
            PlayerList players = helper.getLevel().getServer().getPlayerList();
            holders.add(test);
            held = chunks;
            write.accept(players, chunks);
            TestCleanups.onFinish(helper, () -> {
                holders.remove(test);
                if (holders.isEmpty()) {
                    write.accept(players, own);
                }
            });
        }

        private void judge(GameTestInfo test, PlayerList players) {
            int now = read.applyAsInt(players);
            int expected = expected();
            if (now == expected) {
                return;
            }
            write.accept(players, expected);
            if (!test.hasFailed()) {
                test.fail(Component.literal(test.id() + " set the server's " + text + " distance to " + now + ", from "
                        + expected + ". Every server test shares it: hold it with ServerDistances, which puts it back"
                        + " when the last test that holds it ends."));
            }
        }
    }

    private static boolean noted;

    private ServerDistances() {}

    /** Holds the server's simulation distance at {@code chunks} until the test ends. */
    public static void holdSimulation(GameTestHelper helper, int chunks) {
        Distance.SIMULATION.hold(helper, chunks);
    }

    /** Holds the server's view distance at {@code chunks} until the test ends. */
    public static void holdView(GameTestHelper helper, int chunks) {
        Distance.VIEW.hold(helper, chunks);
    }

    /** Notes the server's own distances the first time, before the tick of the first {@code test}. */
    static void note(GameTestInfo test) {
        if (noted) {
            return;
        }
        noted = true;
        PlayerList players = test.getLevel().getServer().getPlayerList();
        for (Distance distance : Distance.values()) {
            distance.own = distance.read.applyAsInt(players);
        }
    }

    /** Fails {@code test} if it changed a distance in this tick without holding it, and puts it back. */
    static void judge(GameTestInfo test) {
        PlayerList players = test.getLevel().getServer().getPlayerList();
        for (Distance distance : Distance.values()) {
            distance.judge(test, players);
        }
    }
}
