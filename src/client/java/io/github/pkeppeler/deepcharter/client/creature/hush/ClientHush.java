package io.github.pkeppeler.deepcharter.client.creature.hush;

import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.creature.hush.HushRipplePayload;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.creature.hush.HushStatePayload;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * What this client knows of the Hush (#920): the lobes the server draws down, eased between two of its states, and the
 * ripples that still cross the skin. The resting skin needs nothing from the server ({@link HushShape}).
 */
public final class ClientHush {
    /** Ticks a ripple crosses the skin for; one stronger than 1 that much longer. */
    private static final int RIPPLE_TICKS = 40;
    /** The most ripples kept: the oldest goes first. */
    private static final int MOST_RIPPLES = 16;
    /** Share of the way to the server's last state that a lobe goes each tick. */
    private static final double EASE = 0.4;
    /** Ticks without word from the server after which a lobe is taken to be up. */
    private static final int SILENT_TICKS = 60;

    /** A ripple that {@code loud} made over (x, z), {@code age} ticks ago. */
    static final class Ripple {
        final double x;
        final double z;
        /** How strongly it shows: 1 is a crest some 1 block high. */
        final double strength;

        /** How long it crosses the skin for: a loud noise is seen to run far. */
        final double ticks;

        int age;

        Ripple(HushRipplePayload from) {
            x = from.x();
            z = from.z();
            strength = Math.min(MOST, FAINTEST + from.loud() / DOUBLED);
            ticks = RIPPLE_TICKS * Math.max(1, strength);
        }
    }

    /** What the faintest noise shows at, so that a step is seen from the floor, some 29 blocks under the skin. */
    private static final double FAINTEST = 0.4;
    /** The loudness that adds 1 to that. */
    private static final double DOUBLED = 45;

    static final double MOST = 2;

    private static final class Moving {
        HushShape.Lobe before;
        HushShape.Lobe now;
        HushShape.Lobe goal;
        int silent;

        Moving(HushShape.Lobe at) {
            before = at;
            now = at;
            goal = at;
        }
    }

    private static final Map<UUID, Moving> LOBES = new HashMap<>();
    private static final List<Ripple> RIPPLES = new ArrayList<>();

    private ClientHush() {}

    /** Blocks within which a lobe that has come down is on a body, across the floor and up or down. */
    private static final double REACH = 6;

    /** Whether a lobe has come down to {@code body}, which is in the Quiet of {@code level}, or close by it. */
    public static boolean reachesNear(Level level, AABB body) {
        int feet = Mth.floor(body.minY);
        if (!HushShape.inQuiet(level, feet)) {
            return false;
        }
        double rest = HushShape.restHeight(LayerChain.layerAt(level, feet)
                .orElseThrow(() -> new IllegalStateException("the Quiet is in a layer")));
        double x = body.getCenter().x;
        double z = body.getCenter().z;
        // As the server measures a grip: from the resting height, whatever the skin sags or rises to here.
        return LOBES.values().stream()
                .anyMatch(lobe -> lobe.now.depth() > 0.5
                        && Math.hypot(lobe.now.x() - x, lobe.now.z() - z) <= REACH
                        && body.maxY >= rest - lobe.now.depth() - REACH
                        && body.minY <= rest + REACH);
    }

    static void init() {
        ClientPlayNetworking.registerGlobalReceiver(HushStatePayload.TYPE, (payload, context) -> lobe(payload));
        ClientPlayNetworking.registerGlobalReceiver(HushRipplePayload.TYPE, (payload, context) -> ripple(payload));
        ClientTickEvents.END_CLIENT_TICK.register(ClientHush::tick);
        ClientDisconnect.onLeave("hush", ClientHush::forget);
    }

    private static void forget() {
        LOBES.clear();
        RIPPLES.clear();
    }

    private static void lobe(HushStatePayload payload) {
        HushShape.Lobe goal = new HushShape.Lobe(payload.x(), payload.z(), payload.depth());
        Moving moving = LOBES.computeIfAbsent(payload.badger(), id -> new Moving(goal));
        moving.goal = goal;
        moving.silent = 0;
    }

    private static void ripple(HushRipplePayload payload) {
        if (RIPPLES.size() >= MOST_RIPPLES) {
            RIPPLES.removeFirst();
        }
        RIPPLES.add(new Ripple(payload));
    }

    private static void tick(Minecraft client) {
        if (client.isPaused()) {
            return;
        }
        RIPPLES.removeIf(ripple -> ++ripple.age >= ripple.ticks);
        LOBES.values().removeIf(lobe -> {
            lobe.before = lobe.now;
            if (++lobe.silent > SILENT_TICKS) {
                lobe.goal = new HushShape.Lobe(lobe.goal.x(), lobe.goal.z(), 0);
            }
            lobe.now = between(lobe.now, lobe.goal, EASE);
            return lobe.goal.depth() <= 0 && lobe.now.depth() < 0.01;
        });
    }

    private static HushShape.Lobe between(HushShape.Lobe from, HushShape.Lobe to, double share) {
        return new HushShape.Lobe(
                Mth.lerp(share, from.x(), to.x()),
                Mth.lerp(share, from.z(), to.z()),
                Mth.lerp(share, from.depth(), to.depth()));
    }

    /** The lobes as they hang {@code partial} of the way through this tick. */
    static List<HushShape.Lobe> lobes(float partial) {
        return LOBES.values().stream()
                .map(lobe -> between(lobe.before, lobe.now, partial))
                .toList();
    }

    static List<Ripple> ripples() {
        return RIPPLES;
    }
}
