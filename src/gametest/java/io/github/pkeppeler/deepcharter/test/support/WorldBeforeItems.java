package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.test.mixin.MinecraftInstanceAccess;
import net.fabricmc.fabric.impl.client.gametest.threading.ThreadingImpl;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

/**
 * Fails a client GameTest class that reads an item's components before the class has joined a world. Item components
 * are bound only once a world has loaded ("Components not bound yet", #1124), and the client JVM keeps them bound
 * afterwards, so a class that reads them early passes behind a class that joined a world and fails when sharding puts
 * it first (#1574, #1200).
 *
 * <p>{@code ClientGameTestRunnerMixin} calls {@link #begin} before the class is created, and
 * {@code WorldBeforeItemsMixin} calls {@link #check} on every {@code Holder.Reference.components()}, so a static
 * initializer, a field initializer, a helper and a lambda are all checked, on the gametest thread and the client
 * thread. A class is clear once the client has a level, or once its own {@code worldBuilder().create()} or
 * {@code createServer} has returned ({@code WorldBuilderMixin}; a dedicated server binds the components too). The
 * check does not fire while that call runs, nor while a connection is being made (a server join reads components
 * before the level exists).
 *
 * <p>Not seen: a read on any other thread, and a stack that another class built and kept in a static field after its
 * world had loaded, since using a built stack does not ask the item for its components.
 */
public final class WorldBeforeItems {
    private static volatile @Nullable String current;
    private static volatile boolean joined;
    private static volatile boolean creating;

    private WorldBeforeItems() {}

    /** A test class is about to be created: until it has a world of its own, reading an item's components fails. */
    public static void begin(String testClass) {
        current = testClass;
        joined = false;
        creating = false;
    }

    /** {@code worldBuilder().create()} starts: the world loads, and reads components on the way. */
    public static void creating() {
        creating = true;
    }

    /** {@code worldBuilder().create()} returned: the class has its own world. */
    public static void created() {
        creating = false;
        joined = true;
    }

    /** The mixin's check. Throws, naming the class, when the running test class has joined no world of its own. */
    public static void check() {
        String test = current;
        if (test == null || joined || creating) {
            return;
        }
        // Not Minecraft.getInstance(), which Fabric refuses on the gametest thread with a message about itself.
        Minecraft client = MinecraftInstanceAccess.deepcharter$instance();
        if (client.level != null) {
            joined = true;
            return;
        }
        boolean checked = client.isSameThread() || Thread.currentThread() == ThreadingImpl.testThread;
        if (checked && client.getConnection() == null) {
            throw new IllegalStateException(
                    test + " reads an item's components before it has joined a world; the client"
                            + " JVM keeps them bound after an earlier class's world, so this passes only behind one. Join a"
                            + " world first (context.worldBuilder().create()), and build no item stack in a static or field"
                            + " initializer (#1200).");
        }
    }
}
