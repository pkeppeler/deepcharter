package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarPaintScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodGeoRenderer;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.client.theme.PodPaintLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.ScreenLayoutClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "pod-colours" for #1601: three pods of one charter, two Moles and a Prospector, stand parked at a
 * hangar console, each in its own paint. The console's pod switch names each by serial with a chip of its paint, at 427
 * and 320 wide; the paint shop offers the six paints, the second Mole takes a free first coat of cobalt, the shop then
 * shows the repaint price, and the pod in the bay wears its new paint.
 *
 * <p>The stage is a stone pad where the world's player starts, who is the camera and the charter's founder. The frames
 * are one segment, logged as {@code [pod-colours-segment] screens <first>-<last>}, which is how the GIF is cut.
 */
public class PodColoursScenario extends EvidenceScenario {
    private static final int PAD_HALF = 14;
    private static final int PAD_CLEARANCE = 8;
    private static final double EYE = 1.62;
    private static final int SETTLE_POLLS = 5;
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 8;
    private static final int[] WIDTHS = {427, 320};
    private static final int HEIGHT = 240;
    /** Where the cursor waits: off the window, so nothing shows a tooltip. */
    private static final double OFF_SCREEN = -10_000;
    /** The pods face the camera, which stands north (-z) of them. */
    private static final float FACING_CAMERA = 180f;
    /** Where the six paints stand in a row, blocks south of the pad's middle. */
    private static final int ROW_Z = 10;
    /** GUI pixels of glass kept round the switch in the close-up, and how many times it is scaled up. */
    private static final int CLOSE_UP_MARGIN = 3;

    private static final int CLOSE_UP_ZOOM = 3;
    /** The paint the second Mole takes at the shop. */
    private static final HullPaint PICKED = HullPaint.COBALT;

    private int framesTaken;

    /** The pad, the console beside it and the three pods parked at it, west to east. */
    private record Stage(BlockPos pad, BlockPos console, List<PodEntity> pods) {}

    @Override
    protected String name() {
        return "pod-colours";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            EvidenceWorld.pin(context, singleplayer);
            Stage stage = setUp(context, singleplayer);
            ClientChecks.withHudHidden(context, () -> {
                look(singleplayer, stage);
                settle(context, singleplayer);
                screenshot(context, "pods-in-the-dark");
                light(singleplayer, stage);
                settle(context, singleplayer);
                screenshot(context, "pods-in-their-paints");
            });
            int first = framesTaken + 1;
            for (int width : WIDTHS) {
                open(context, stage.console(), HangarScreen.class, width);
                List<String> names = names(singleplayer, stage);
                for (int i = 0; i < names.size(); i++) {
                    String label = names.get(i) + "  " + (i + 1) + "/" + names.size() + " >";
                    awaitSwitch(context, label);
                    hold(context);
                    screenshot(context, "hangar-switch-" + (i + 1) + "-" + width);
                    context.clickScreenButton(label);
                }
                awaitSwitch(context, names.getFirst() + "  1/" + names.size() + " >");
            }
            // The second Mole goes to the paint shop: its first coat is free.
            open(context, stage.console(), HangarScreen.class, WIDTHS[0]);
            List<String> listed = names(singleplayer, stage);
            String second = serials(singleplayer, stage).get(1);
            int painted = indexOf(singleplayer, stage, second);
            context.clickScreenButton(listed.getFirst() + "  1/3 >");
            awaitSwitch(context, listed.get(1) + "  2/3 >");
            context.clickScreenButton("PAINT POD");
            ClientWait.screen(context, HangarPaintScreen.class);
            for (int width : WIDTHS) {
                resize(context, HangarPaintScreen.class, width);
                hold(context);
                screenshot(context, "paint-shop-free-" + width);
            }
            resize(context, HangarPaintScreen.class, WIDTHS[0]);
            context.clickScreenButton(PICKED.id().toUpperCase(Locale.ROOT));
            ClientWait.until(
                    context,
                    second + " painted " + PICKED,
                    () -> paintOnServer(singleplayer, stage, painted).equals(Optional.of(PICKED)),
                    () -> second + " wears " + paintOnServer(singleplayer, stage, painted));
            for (int width : WIDTHS) {
                resize(context, HangarPaintScreen.class, width);
                hold(context);
                screenshot(context, "paint-shop-repaint-price-" + width);
            }
            System.out.println("[pod-colours-segment] screens " + first + "-" + framesTaken);
            context.setScreen(() -> null);
            ClientChecks.withHudHidden(context, () -> {
                ClientWait.until(
                        context,
                        second + " drawn in " + PICKED,
                        client -> paintShown(client, stage.pods().get(painted))
                                .equals(OptionalInt.of(PodPaintLook.current().colorOf(PICKED))));
                look(singleplayer, stage);
                settle(context, singleplayer);
                screenshot(context, "pods-after-repaint");
            });
            closeUp(context, singleplayer, stage, painted);
            narrowSwitches(context);
            sixPaints(context, singleplayer, stage);
        }
    }

    /**
     * Every paint on the switch, close up: the served pod takes each paint in turn, the console's screen at 320 wide
     * names it, and the switch with its swatch is cut from each still and stacked.
     */
    private void closeUp(ClientGameTestContext context, TestSingleplayerContext world, Stage stage, int index) {
        List<String> stills = new ArrayList<>();
        int[] box = new int[4];
        for (HullPaint paint : HullPaint.values()) {
            world.getServer().runOnServer(server -> PodCoat.paint(pod(server, stage, index), paint));
            open(context, stage.console(), HangarScreen.class, WIDTHS[1]);
            String prefix = serials(world, stage).get(1) + " " + paint.id().toUpperCase(Locale.ROOT) + " ";
            ClientWait.until(
                    context,
                    "the switch naming " + paint,
                    client -> switchButton(client, prefix).isPresent());
            hold(context);
            // The crop is the union of every paint's switch: a longer name makes a wider button.
            context.runOnClient(client -> {
                Button button = switchButton(client, prefix).orElseThrow();
                int left = button.getX() - CrtDraw.SWATCH_GAP - CrtDraw.swatchSize(client.font) - CLOSE_UP_MARGIN;
                int right = button.getRight() + CLOSE_UP_MARGIN;
                box[0] = stills.isEmpty() ? left : Math.min(box[0], left);
                box[2] = stills.isEmpty() ? right : Math.max(box[2], right);
                box[1] = button.getY() - CLOSE_UP_MARGIN;
                box[3] = button.getHeight() + 2 * CLOSE_UP_MARGIN;
            });
            String still = "switch-" + paint.id();
            screenshot(context, still);
            stills.add(still);
        }
        context.setScreen(() -> null);
        stackStills(
                context, stills, "switch-six-paints-close-up", box[0], box[1], box[2] - box[0], box[3], CLOSE_UP_ZOOM);
    }

    /**
     * The switch at its longest on every pod terminal, at 427 and 320 wide: the layout gate's fixture of three pods of
     * PROSPECTOR-999x serials, the served one COBALT. A narrow header drops the switch's count, then the title's last
     * words, and keeps the serial and the paint's name.
     */
    private void narrowSwitches(ClientGameTestContext context) {
        for (TerminalType type : List.of(
                TerminalTypes.FUEL_PUMP,
                TerminalTypes.REPAIR_STATION,
                TerminalTypes.UPGRADE_TERMINAL,
                HangarTerminal.TYPE)) {
            TerminalView view = ScreenLayoutClientTest.longestSwitchView(type);
            for (int width : WIDTHS) {
                context.setScreen(() -> TerminalScreens.create(view));
                ClientWait.until(
                        context,
                        "the " + type.id().getPath() + " screen",
                        client -> client.gui.screen() instanceof CrtScreen);
                context.runOnClient(
                        client -> ClientSession.screen(client, CrtScreen.class).resize(width, HEIGHT));
                context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
                hold(context);
                screenshot(context, "longest-switch-" + type.id().getPath() + "-" + width);
            }
        }
        context.setScreen(() -> null);
    }

    private static Optional<Button> switchButton(Minecraft client, String prefix) {
        return client.gui.screen() == null
                ? Optional.empty()
                : ClientChecks.buttons(client.gui.screen()).stream()
                        .filter(button -> button.getMessage().getString().startsWith(prefix))
                        .findFirst();
    }

    /**
     * Six pods of the charter, one in each paint, in a row lit only by two Company lamps behind it, seen from 10
     * blocks: the light a pod is met in underground, with no light blocks added. The three pods of the console and the
     * light blocks go first.
     */
    private void sixPaints(ClientGameTestContext context, TestSingleplayerContext world, Stage stage) {
        List<PodEntity> six = world.getServer().computeOnServer(server -> {
            ServerLevel level = server.overworld();
            for (int i = 0; i < stage.pods().size(); i++) {
                pod(server, stage, i).discard();
            }
            for (int x = -5; x <= 5; x += 2) {
                for (int z : new int[] {2, 6}) {
                    level.setBlock(stage.pad().offset(x, 3, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            CharterId charter = Charters.charterOfOrThrow(
                            server,
                            server.getPlayerList().getPlayers().getFirst().getUUID())
                    .orElseThrow()
                    .id();
            List<PodEntity> pods = new ArrayList<>();
            HullPaint[] paints = HullPaint.values();
            for (int i = 0; i < paints.length; i++) {
                PodEntity pod = park(level, PodRegistry.POD, stage.pad(), new Vec3(-7.5 + 3 * i, 0, ROW_Z), charter);
                PodCoat.paint(pod, paints[i]);
                pods.add(pod);
            }
            for (int x : new int[] {-4, 4}) {
                BlockPos post = stage.pad().offset(x, 0, ROW_Z + 3);
                level.setBlock(post, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(post.above(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(post.above(2), ColonyBlocks.COMPANY_LAMP.defaultBlockState(), Block.UPDATE_ALL);
            }
            return pods;
        });
        ClientChecks.withHudHidden(context, () -> {
            for (PodEntity pod : six) {
                ClientWait.until(
                        context,
                        "the row's pod drawn in its paint",
                        client -> paintShown(client, pod).isPresent());
            }
            Vec3 eye = Vec3.atBottomCenterOf(stage.pad()).add(0, 3, ROW_Z - 10);
            Vec3 target = Vec3.atBottomCenterOf(stage.pad()).add(0, 1, ROW_Z);
            world.getServer().runOnServer(server -> lookFrom(server, eye, target));
            settle(context, world);
            screenshot(context, "six-paints-lamp-light");
        });
    }

    /**
     * Levels a stone pad where the player starts, makes the player a creative flier on a charter with $100, stands a
     * repaired hangar console at the pad's north edge and parks a Mole, a second Mole and a Prospector in front of it.
     */
    private static Stage setUp(ClientGameTestContext ctx, TestSingleplayerContext world) {
        ClientWait.until(ctx, "the client in the world", client -> client.player != null && client.level != null);
        Stage stage = world.getServer().computeOnServer(server -> {
            ServerPlayer camera = server.getPlayerList().getPlayers().getFirst();
            BlockPos pad = camera.blockPosition();
            ServerLevel level = server.overworld();
            for (int dx = -PAD_HALF; dx <= PAD_HALF; dx++) {
                for (int dz = -PAD_HALF; dz <= PAD_HALF; dz++) {
                    for (int dy = -4; dy < PAD_CLEARANCE; dy++) {
                        level.setBlock(
                                pad.offset(dx, dy, dz),
                                dy < 0 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(),
                                Block.UPDATE_ALL);
                    }
                }
            }
            camera.setGameMode(GameType.CREATIVE);
            camera.getAbilities().mayfly = true;
            camera.getAbilities().flying = true;
            camera.onUpdateAbilities();
            camera.setNoGravity(true);
            camera.setPermanentlyInvulnerable(true);
            if (Charters.found(server, camera.getUUID(), "Paint Bay").isPresent()) {
                throw new AssertionError("founding the charter should succeed");
            }
            CharterId charter = Charters.charterOfOrThrow(server, camera.getUUID())
                    .orElseThrow()
                    .id();
            if (Charters.deposit(server, charter, 100).isPresent()) {
                throw new AssertionError("the deposit should succeed");
            }
            BlockPos console = pad.offset(0, 0, -1);
            RepairState repairs = RepairState.get(server);
            HangarTerminal.TYPE.parts().forEach(part -> repairs.insert(HangarTerminal.TYPE, part));
            level.setBlock(console, HangarTerminal.TYPE.block().defaultBlockState(), Block.UPDATE_ALL);
            List<PodEntity> pods = List.of(
                    park(level, PodRegistry.POD, pad, new Vec3(-3.5, 0, 4), charter),
                    park(level, PodRegistry.POD, pad, new Vec3(0, 0, 4), charter),
                    park(level, PodRegistry.PROSPECTOR, pad, new Vec3(4, 0, 4.5), charter));
            return new Stage(pad, console, pods);
        });
        ctx.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        for (PodEntity pod : stage.pods()) {
            ClientWait.until(
                    ctx,
                    "the pod drawn in its paint",
                    client -> ClientLight.clientLevel(client).getEntity(pod.getId()) instanceof PodEntity shown
                            && renderer(client, shown)
                                    .appearanceOf(shown)
                                    .paint()
                                    .isPresent());
        }
        return stage;
    }

    private static PodEntity park(
            ServerLevel level, EntityType<PodEntity> type, BlockPos pad, Vec3 offset, CharterId owner) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(Vec3.atBottomCenterOf(pad).add(offset));
        pod.setYRot(FACING_CAMERA);
        level.addFreshEntity(pod);
        PodComponents.register(pod, owner);
        pod.setFuel(100f);
        return pod;
    }

    /** The pods' serials, upper case as the switch shows them, in the order the console lists them (nearest first). */
    private static List<String> serials(TestSingleplayerContext world, Stage stage) {
        return world.getServer().computeOnServer(server -> {
            Vec3 console = Vec3.atCenterOf(stage.console());
            return stage.pods().stream()
                    .map(pod -> pod(server, stage, stage.pods().indexOf(pod)))
                    .sorted((a, b) -> Double.compare(
                            a.position().distanceToSqr(console), b.position().distanceToSqr(console)))
                    .map(pod -> PodComponents.registration(pod)
                            .orElseThrow()
                            .serial()
                            .toUpperCase(Locale.ROOT))
                    .toList();
        });
    }

    /** What the switch names each pod, serial and paint, in the order the console lists them. */
    private static List<String> names(TestSingleplayerContext world, Stage stage) {
        List<String> serials = serials(world, stage);
        return serials.stream()
                .map(serial -> serial + " "
                        + paintOnServer(world, stage, indexOf(world, stage, serial))
                                .orElseThrow()
                                .id()
                                .toUpperCase(Locale.ROOT))
                .toList();
    }

    /** The place in the stage's pods of the pod with {@code serial}. */
    private static int indexOf(TestSingleplayerContext world, Stage stage, String serial) {
        return world.getServer().computeOnServer(server -> {
            for (int i = 0; i < stage.pods().size(); i++) {
                if (PodComponents.registration(pod(server, stage, i))
                        .orElseThrow()
                        .serial()
                        .equalsIgnoreCase(serial)) {
                    return i;
                }
            }
            throw new AssertionError("no pod of the stage is " + serial);
        });
    }

    /**
     * Hangs invisible light blocks over the pods, so the paints read in the still: the surface is held at night, where
     * the pods show only by their own lamps (the dark still before this one).
     */
    private static void light(TestSingleplayerContext world, Stage stage) {
        world.getServer().runOnServer(server -> {
            for (int x = -5; x <= 5; x += 2) {
                for (int z : new int[] {2, 6}) {
                    server.overworld()
                            .setBlock(stage.pad().offset(x, 3, z), Blocks.LIGHT.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        });
    }

    /** The paint the server says pod {@code index} of the stage wears. */
    private static Optional<HullPaint> paintOnServer(TestSingleplayerContext world, Stage stage, int index) {
        return world.getServer().computeOnServer(server -> PodCoat.paintOf(pod(server, stage, index)));
    }

    private static PodEntity pod(MinecraftServer server, Stage stage, int index) {
        return TestEntities.require(server.overworld(), stage.pods().get(index).getId(), PodEntity.class);
    }

    /** The colour {@code pod} is drawn in on the client: empty while it is not there or not painted. */
    private static OptionalInt paintShown(Minecraft client, PodEntity pod) {
        return ClientLight.clientLevel(client).getEntity(pod.getId()) instanceof PodEntity shown
                ? renderer(client, shown).appearanceOf(shown).paint()
                : OptionalInt.empty();
    }

    private static PodGeoRenderer renderer(Minecraft client, PodEntity pod) {
        Object drawn = client.getEntityRenderDispatcher().getRenderer(pod);
        if (!(drawn instanceof PodGeoRenderer geo)) {
            throw new AssertionError("the pod is not drawn with the GeckoLib renderer but with " + drawn);
        }
        return geo;
    }

    /** Puts the camera just past the console, looking south at the three pods. */
    private static void look(TestSingleplayerContext world, Stage stage) {
        Vec3 pad = Vec3.atBottomCenterOf(stage.pad());
        world.getServer().runOnServer(server -> lookFrom(server, pad.add(0, 2.4, -0.5), pad.add(0, 0.9, 4.5)));
    }

    /** Puts the camera's eye at {@code eye}, looking at {@code target}. */
    private static void lookFrom(MinecraftServer server, Vec3 eye, Vec3 target) {
        Vec3 d = target.subtract(eye);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-d.y, Math.hypot(d.x, d.z)));
        server.getPlayerList()
                .getPlayers()
                .getFirst()
                .teleportTo(server.overworld(), eye.x, eye.y - EYE, eye.z, Set.of(), yaw, pitch, true);
    }

    /**
     * Waits until the camera's chunk holds its own ticket, then until the light has settled and every section in view
     * has rendered, for {@value #SETTLE_POLLS} polls in a row.
     */
    private static void settle(ClientGameTestContext ctx, TestSingleplayerContext world) {
        ClientWait.arrived(ctx, world.getServer());
        int[] stable = {0};
        ClientWait.until(
                ctx,
                "the view settled",
                () -> {
                    boolean ready = !world.getServer()
                                    .computeOnServer(server ->
                                            server.overworld().getLightEngine().hasLightWork())
                            && ctx.computeOnClient(client -> client.levelRenderer.hasRenderedAllSections());
                    stable[0] = ready ? stable[0] + 1 : 0;
                    return stable[0] >= SETTLE_POLLS;
                },
                () -> ctx.computeOnClient(ClientWait::describe));
    }

    /** Opens the terminal at {@code pos} at a GUI of {@code width} by {@link #HEIGHT}, the cursor off the window. */
    private static void open(ClientGameTestContext context, BlockPos pos, Class<? extends CrtScreen> type, int width) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(pos)));
        ClientWait.screen(context, type);
        resize(context, type, width);
    }

    private static void resize(ClientGameTestContext context, Class<? extends CrtScreen> type, int width) {
        context.runOnClient(client -> ClientSession.screen(client, type).resize(width, HEIGHT));
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
    }

    /** Waits until the open screen's pod switch reads {@code label}. */
    private static void awaitSwitch(ClientGameTestContext context, String label) {
        ClientWait.until(
                context,
                "the pod switch reading '" + label + "'",
                client -> client.gui.screen() != null
                        && ClientChecks.buttons(client.gui.screen()).stream()
                                .anyMatch(button ->
                                        button.getMessage().getString().equals(label)));
    }

    /** Clears the toasts (the repaired console completes a handbook step), then lets the screen settle. */
    private void hold(ClientGameTestContext context) {
        context.runOnClient(client -> client.gui.toastManager().clear());
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the clip is cut at fixed frames
            frame(context);
            framesTaken++;
        }
    }
}
