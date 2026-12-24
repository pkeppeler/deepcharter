package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitReading;
import io.github.pkeppeler.deepcharter.client.pod.PodGeoRenderState;
import io.github.pkeppeler.deepcharter.client.pod.PodMotion;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.LooseOreTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for the cockpit's load gauge and overloaded lamp (#1449), read from the pixels of the Ribbon at GUI scale 2: the gauge lights a segment for each tenth
 * of the climb limit the load reaches, with the limit's mark after the tenth; the bar turns the limit colour and the fifth lamp lights, with no key held, once the load
 * reaches the climb limit, whether the weight is in the bay or in the pilot's pack (which reaches the client through the synced extra mass); ore taken out of the bay,
 * as a dump takes it, puts the lamp out. The LOAD title is {@link CockpitTitlesClientTest}'s, with every gauge's.
 */
public class PodLoadClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);

    private static final int GUI_SCALE = 2;
    private static final String OVERLOADED = "hud.deepcharter.pod.overloaded";
    /** The readout's line once the load also passes the brake limit (#1971): a fall lands hard, rotor held or not. */
    private static final String OVERLOADED_FALLS = "hud.deepcharter.pod.overloaded_falls";
    /** Client ticks the pilot holds jump on a pod with no lift: the rotor spins up well within it. */
    private static final int STRAIN_TICKS = 20;
    /** Ironium in the tug pilot's pack: 60 as loose ore, past the tug's brake limit of about 59. */
    private static final int TUG_PACK_IRONIUM = 6;
    /** Blocks a pod with no lift may move up while its rotor strains: none, bar rounding. */
    private static final double STAYS_DOWN = 1e-3;
    /** The lamp the overload lights: the last of the Ribbon's row. */
    private static final int OVERLOAD_LAMP = CockpitHud.LAMPS - 1;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                // The floor stays rock: the pod stands on it under gravity, which the climb limit is
                // worked out against.
                RoomCarver.carve(one, -4, 4, FEET_Y, FEET_Y + 8, -4, 4, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, 4);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, 0.5, FEET_Y, 0.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(0.5, FEET_Y, 0.5);
                one.addFreshEntity(pod);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);

            // A light pod: an empty bay and pack.
            State light = load(context, singleplayer, 0, 0, null);
            expectGauge(light, 0, false, "an empty pod");
            // Near the limit: two einsteinium are 8 tenths of a stock Mole's climb limit.
            State near = load(context, singleplayer, 2, 0, null);
            expectGauge(near, 8, false, "two einsteinium in the bay");
            // At it, with no key held: an ironium in the pack, double as loose ore, makes 50, under the brake limit of
            // 59.
            State at = load(context, singleplayer, 2, 1, OVERLOADED);
            expectGauge(at, 10, true, "two einsteinium in the bay and an ironium in the pack");
            // Over the brake limit too: a third einsteinium makes 60, and the line says a fall lands hard.
            State over = load(context, singleplayer, 3, 0, OVERLOADED_FALLS);
            int overSegments = 12;
            expectGauge(over, overSegments, true, "three einsteinium in the bay");
            // A dump takes ore out of the bay: back under, and the lamp goes out.
            State dumped = load(context, singleplayer, 2, 0, null);
            expectGauge(dumped, 8, false, "a dump of one einsteinium");
            // The pilot's pack weighs on the client too, double as loose ore: two ironium weigh what the third
            // einsteinium does, so the gauge reads as it did over the limit.
            State pack = load(context, singleplayer, 2, 2, OVERLOADED_FALLS);
            expectGauge(pack, overSegments, true, "two einsteinium in the bay and two ironium in the pack");
            // #1963: five einsteinium weigh the whole engine, so the rotor has no lift; held jump still spins it up.
            load(context, singleplayer, 5, 0, OVERLOADED_FALLS);
            aHeldJumpWithNoLiftStrainsTheRotor(context);
            load(context, singleplayer, 0, 0, null);
            theTugsSeatShowsTheBrakeWarning(context, singleplayer);
        }
    }

    /** What the client reads: the cockpit's reading, the readout's keys and the theme. */
    private record Seen(CockpitReading reading, List<String> readout, CockpitLook look) {}

    /** One look at the cockpit: what the client reads, and a shot of the screen. */
    private record State(CockpitReading reading, List<String> readout, BufferedImage shot, CockpitLook look) {}

    /**
     * Puts {@code einsteinium} in the bay and {@code ironium} in the pilot's pack (and nothing else in either), waits for the client to read it, and checks the
     * readout's overload line is {@code overloadLine}, or that it has none when it is null.
     */
    private static State load(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            int einsteinium,
            int ironium,
            @Nullable String overloadLine) {
        boolean overloaded = overloadLine != null;
        // Ore in the pack is loose ore, which weighs double (ADR 0110).
        float expected = einsteinium * OreType.EINSTEINIUM.mass()
                + ironium * OreType.IRONIUM.mass() * LooseOreTuning.DEFAULT.weightFactor();
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            int held = pod.cargo().count(OreType.EINSTEINIUM);
            if (held > einsteinium) {
                pod.cargo().take(pod, HoldReason.DUMPED, OreType.EINSTEINIUM, held - einsteinium);
            }
            for (int i = held; i < einsteinium; i++) {
                pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
            }
            player.getInventory().clearContent();
            if (ironium > 0) {
                player.getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), ironium));
            }
        });
        String what = einsteinium + " einsteinium in the bay and " + ironium + " ironium in the pack";
        ClientWait.until(
                context,
                "the client's load of " + what,
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && Math.abs(PodLoad.of(pod).load() - expected) < 1e-3f
                        && CockpitReading.of(pod, 0).overloaded() == overloaded,
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        ? "load " + PodLoad.of(pod)
                        : "not seated");
        Seen seen = context.computeOnClient(client -> {
            PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
            List<String> keys = PodStatusHud.readout(ClientSession.player(client), pod).stream()
                    .map(line ->
                            line.text().getContents() instanceof TranslatableContents contents ? contents.getKey() : "")
                    .toList();
            return new Seen(CockpitReading.of(pod, 0), keys, CockpitLook.current());
        });
        List<String> overloadLines = seen.readout().stream()
                .filter(key -> key.equals(OVERLOADED) || key.equals(OVERLOADED_FALLS))
                .toList();
        if (!overloadLines.equals(overloadLine == null ? List.of() : List.of(overloadLine))) {
            throw new AssertionError("With " + what + " the readout's overload line should be " + overloadLine
                    + ", got " + seen.readout());
        }
        return new State(
                seen.reading(), seen.readout(), shot(context, "pod-load-" + einsteinium + "-" + ironium), seen.look());
    }

    private static BufferedImage shot(ClientGameTestContext context, String name) {
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.waitTicks(3); // tick-wait: the frame after the synced load draws it
        Path file = context.takeScreenshot(name);
        try {
            return ImageIO.read(file.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int rgb(BufferedImage shot, int guiX, int guiY) {
        return shot.getRGB(guiX * GUI_SCALE, guiY * GUI_SCALE) & 0xFFFFFF;
    }

    /**
     * The gauge lights {@code lit} segments (at most all of them) in the gauge colour, or the limit colour when {@code overloaded}, and the rest are unlit; the limit's
     * mark is in the gap after segment {@code loadLimit}; the overloaded lamp is lit exactly when {@code overloaded}.
     */
    private static void expectGauge(State state, int lit, boolean overloaded, String what) {
        CockpitLook look = state.look();
        CockpitLook.Layout layout = look.ribbon();
        CockpitLook.Gauge gauge = layout.cargo();
        int guiWidth = state.shot().getWidth() / GUI_SCALE;
        int guiHeight = state.shot().getHeight() / GUI_SCALE;
        int left = gauge.area().left(guiWidth);
        int middle = gauge.area().top(guiHeight) + gauge.area().height() / 2;
        int segment = gauge.area().width() / gauge.segments();
        int on = (overloaded ? look.lowColor() : look.cargoColor()) & 0xFFFFFF;
        int off = look.offColor() & 0xFFFFFF;
        for (int i = 0; i < gauge.segments(); i++) {
            int at = rgb(state.shot(), left + i * segment, middle);
            int want = i < Math.min(lit, gauge.segments()) ? on : off;
            if (at != want) {
                throw new AssertionError(
                        "With " + what + " (load " + state.reading().load() + " of the climb limit) segment " + i
                                + " is " + Integer.toHexString(at) + ", expected " + Integer.toHexString(want));
            }
        }
        int mark = rgb(state.shot(), left + layout.loadLimit() * segment - 1, middle);
        if (mark != (look.lowColor() & 0xFFFFFF)) {
            throw new AssertionError("The climb limit's mark after segment " + layout.loadLimit() + " is "
                    + Integer.toHexString(mark) + ", expected the limit colour");
        }
        int brakeAt = CockpitHud.brakeMark(gauge, layout, state.reading(), left);
        int brake = brakeAt < 0 ? -1 : rgb(state.shot(), brakeAt, middle);
        if (brakeAt < 0 || brake != (look.sink().warnColor() & 0xFFFFFF)) {
            throw new AssertionError("With " + what + " the brake limit's mark (at " + brakeAt + ", "
                    + state.reading().brake() + " of the climb limit) is " + Integer.toHexString(brake)
                    + ", expected the SINK warning colour");
        }
        PanelLook.Decal lamps = layout.lamps();
        int size = (lamps.width() - look.lampGap() * (CockpitHud.LAMPS - 1)) / CockpitHud.LAMPS;
        int lamp = rgb(
                state.shot(),
                lamps.left(guiWidth) + OVERLOAD_LAMP * (size + look.lampGap()) + size / 2,
                lamps.top(guiHeight) + lamps.height() / 2);
        int wantLamp = (overloaded ? look.lowColor() : look.offColor()) & 0xFFFFFF;
        if (lamp != wantLamp) {
            throw new AssertionError("With " + what + " the overloaded lamp is " + Integer.toHexString(lamp)
                    + ", expected " + Integer.toHexString(wantLamp));
        }
    }

    /**
     * #1963: the pilot holds jump through the real key binding on a pod with no lift. The server marks the rotor
     * straining and the client sees it, the pod stays on its floor, and the rotor the client draws folds out and turns:
     * the pod is seen to try and fail. Let go, it stops.
     */
    private static void aHeldJumpWithNoLiftStrainsTheRotor(ClientGameTestContext context) {
        double startY =
                context.computeOnClient(client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                        .getY());
        context.getInput().holdKey(options -> options.keyJump);
        try {
            ClientWait.until(
                    context,
                    "the client's pod straining under held jump",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod && pod.straining());
            PodMotion motion = new PodMotion();
            PodGeoRenderState state = new PodGeoRenderState();
            float[] spins = new float[2];
            for (int tick = 0; tick < STRAIN_TICKS; tick++) {
                int at = tick;
                context.runOnClient(client -> {
                    PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
                    state.x = pod.getX();
                    state.z = pod.getZ();
                    state.ageInTicks = at;
                    motion.advance(pod, state, 0f, 1f, 0f);
                    if (at == STRAIN_TICKS / 2) {
                        spins[0] = state.rotorSpin;
                    }
                });
                context.waitTick(); // tick-wait: one frame a tick for the motion, as the renderer advances it
            }
            spins[1] = state.rotorSpin;
            double[] seen = context.computeOnClient(client -> {
                PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
                return new double[] {pod.getY() - startY, pod.straining() ? 1 : 0, pod.flying() ? 1 : 0};
            });
            if (Math.abs(seen[0]) > STAYS_DOWN || seen[1] != 1 || seen[2] != 0) {
                throw new AssertionError("A pod with no lift under held jump strains and stays down: it moved "
                        + seen[0] + ", straining " + seen[1] + ", flying " + seen[2]);
            }
            if (state.rotorOut != 1f || spins[1] == spins[0]) {
                throw new AssertionError("A straining rotor folds out and turns: out " + state.rotorOut + ", spin "
                        + spins[0] + " then " + spins[1]);
            }
            shot(context, "pod-load-straining");
        } finally {
            context.getInput().releaseKey(options -> options.keyJump);
        }
        ClientWait.until(
                context,
                "the rotor no longer straining once jump is let go",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod && !pod.straining());
    }

    /**
     * #1971 came from a tug: its pilot sees the same plate. The pilot moves to a rescue tug and carries six ironium in
     * the pack, 60 as loose ore, past the tug's brake limit: the cockpit is up from the tug's seat and its plate says
     * OVERLOADED: FALLS LAND HARD.
     */
    private static void theTugsSeatShowsTheBrakeWarning(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            player.stopRiding();
            PodEntity tug = TestEntities.create(PodRegistry.TUG, (ServerLevel) pod.level());
            tug.setPos(pod.getX(), pod.getY(), pod.getZ());
            pod.discard();
            tug.level().addFreshEntity(tug);
            if (!player.startRiding(tug)) {
                throw new AssertionError("the player could not mount the tug");
            }
            player.getInventory().clearContent();
            player.getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), TUG_PACK_IRONIUM));
        });
        ClientWait.until(
                context,
                "the tug's cockpit with the plate's brake warning",
                client -> CockpitHud.showsReadout(client)
                        && ClientSession.player(client).getVehicle() instanceof PodEntity tug
                        && tug.chassis().isTug()
                        && PodStatusHud.readout(ClientSession.player(client), tug).stream()
                                .anyMatch(line -> line.text().getContents() instanceof TranslatableContents contents
                                        && contents.getKey().equals(OVERLOADED_FALLS)),
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity seat
                        ? "seated in " + seat.chassis().id() + ", load " + PodLoad.of(seat)
                        : "not seated");
        shot(context, "pod-load-tug");
    }
}
