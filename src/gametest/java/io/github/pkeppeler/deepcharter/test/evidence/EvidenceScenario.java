package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.SignalDecayTuning;
import io.github.pkeppeler.deepcharter.test.ClientTestLog;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Base class for PR evidence scenarios. Run with tools/record-evidence.sh, which sets
 * DEEPCHARTER_EVIDENCE to the scenario name and DEEPCHARTER_EVIDENCE_DIR to build/evidence.
 * A plain runClientGameTest skips every scenario.
 *
 * Output (rendered inside the game only, never captured from the desktop):
 *   build/evidence/NAME/frames/frame-0001.png ...   frame sequence, assembled by ffmpeg
 *   build/evidence/NAME/screenshots/*.png            still screenshots
 */
public abstract class EvidenceScenario implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("EvidenceScenario");

    /** Above the layer 1 signal decay (#502), so the gauges are live: the decay starts {@code onset} slabs above the floor, and a stock console shrinks that. */
    protected static final int LIVE_GAUGES_LOCAL_Y =
            SignalDecayTuning.DEFAULT.band(1).onset() + 4;

    /** {@link #LIVE_GAUGES_LOCAL_Y} as a world Y in layer 1: a layer is a band of the campaign level. */
    protected static final int LIVE_GAUGES_FLOOR_Y = TestLayers.worldY(1, LIVE_GAUGES_LOCAL_Y);

    /** Where a scenario carves a room in a layer, counted from the layer's floor: 60 slabs above the live-gauges floor, so the gauges stay live. */
    protected static final int LAYER_ROOM_LOCAL_Y = LIVE_GAUGES_LOCAL_Y + 60;

    /** {@link #LAYER_ROOM_LOCAL_Y} as a world Y in layer 1. */
    protected static final int LAYER_ROOM_Y = TestLayers.worldY(1, LAYER_ROOM_LOCAL_Y);

    /** Where a scenario builds a slab or hall in the overworld's sky, clear of the terrain. */
    // fixed-pos: the overworld has no anchor to derive a sky slab from; 200 sits 120 under its 320 build limit
    protected static final int SKY_SLAB_Y = 200;

    /** The size of a player's default window, which is also the size of every frame and still. */
    private static final int WIDTH = 854;

    private static final int HEIGHT = 480;
    private static final float FLOAT_YAW_EAST = -90f;
    private static final float FLOAT_PITCH_DOWN = 85f;
    private static final int MINE_LIMIT_TICKS = 160;

    /** How many times {@link #zoomStill} scales a crop up. */
    private static final int ZOOM = 8;

    private int frame;

    /** Pass as {@code ticksPerFrame} to {@link #mineBlock} to mine without recording a frame. */
    protected static final int NO_FRAMES = 0;

    /** The pace most terminal scenarios record at: see {@link #pacing}. */
    protected static final Pacing TERMINAL_PACING = new Pacing(3, 45, 8);

    /** Hides the HUD, the chat and the hand, or shows them again. */
    protected static void setHudHidden(ClientGameTestContext context, boolean hidden) {
        context.runOnClient(client -> {
            if (client.gui.hud.isHidden() != hidden) {
                client.gui.hud.toggle(); // hud-toggle: the caller shows it again
            }
        });
    }

    /** The scenario name: also the output directory name and the argument to record-evidence.sh. */
    protected abstract String name();

    /** Drive the game, calling {@link #frame} and {@link #screenshot} as things happen. */
    protected abstract void run(ClientGameTestContext context);

    /** The scenario's output directory, derived from the environment each time it is read. */
    private Path outputDir() {
        String root = System.getenv("DEEPCHARTER_EVIDENCE_DIR");
        if (root == null) {
            throw new IllegalStateException("DEEPCHARTER_EVIDENCE_DIR is not set; run via tools/record-evidence.sh");
        }
        return Path.of(root).toAbsolutePath().resolve(name());
    }

    private Path framesDir() {
        return outputDir().resolve("frames");
    }

    /** Where stills go, for a scenario that takes one larger than a frame. */
    protected final Path screenshotsDir() {
        return outputDir().resolve("screenshots");
    }

    @Override
    public final void runTest(ClientGameTestContext context) {
        // One name from tools/record-evidence.sh, several with commas from the weekly run (tools/evidence_weekly.py).
        String wanted = System.getenv("DEEPCHARTER_EVIDENCE");
        if (wanted == null || !List.of(wanted.split(",")).contains(name())) {
            return;
        }
        // A recording is long by design and the CI job limit bounds it.
        ClientTestLog.startUntimed(this);
        // The weekly run reads these three lines.
        LOGGER.info("EVIDENCE START {}", name());
        try {
            record(context);
        } catch (Throwable failure) {
            LOGGER.error(
                    "EVIDENCE FAIL {} {}",
                    name(),
                    failure.toString().lines().findFirst().orElse(""));
            throw failure;
        }
        LOGGER.info("EVIDENCE PASS {}", name());
    }

    private void record(ClientGameTestContext context) {
        try {
            deleteTree(outputDir());
            Files.createDirectories(framesDir());
            Files.createDirectories(screenshotsDir());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        // A recording shows the game as a player sees it, transmissions included.
        try (var _ = QuietTransmissions.shown()) {
            run(context);
        }
        if (frame == 0) {
            throw new AssertionError("Scenario " + name() + " produced no frames");
        }
    }

    /** Add one frame to the recording. */
    protected final void frame(ClientGameTestContext context) {
        frame++;
        shoot(context, String.format("frame-%04d", frame), framesDir());
    }

    /**
     * Lets the first player out of the pod and floats them, as a spectator, at ({@code x}, {@code y}, {@code z}) looking nearly straight
     * down, facing east: the cab frame blocks a look up the shaft from the seat. Terminal: only frames and stills may follow.
     */
    protected final void floatAbovePod(TestSingleplayerContext singleplayer, double x, double y, double z) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(player.level(), x, y, z, Set.of(), FLOAT_YAW_EAST, FLOAT_PITCH_DOWN, true);
        });
    }

    /**
     * Puts the first player's feet at {@code feet} in the overworld, turned to look from {@code eye} at {@code target}.
     */
    protected static void teleportLooking(TestSingleplayerContext singleplayer, Vec3 feet, Vec3 eye, Vec3 target) {
        Aim aim = Aim.from(eye, target);
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(
                                server.overworld(), feet.x, feet.y, feet.z, Set.of(), aim.yaw(), aim.pitch(), true));
    }

    /**
     * Marks every transmission with a bonus fired for {@code charter}, so a scenario that drops through a breach and its
     * zones keeps the balance its stills show: the breach and the zones on the way down would pay Personnel's bonuses.
     */
    protected static void markBonusesFired(MinecraftServer server, CharterId charter) {
        TransmissionData data = TransmissionData.get(server);
        TransmissionCatalog.all().stream()
                .filter(transmission -> transmission.bonus().isPresent())
                .forEach(transmission -> data.fire(charter, transmission));
    }

    /** Waits for the client to have joined the world: a player and a level. */
    protected static void awaitWorld(ClientGameTestContext context) {
        ClientWait.until(
                context, "the player and level of the world", client -> client.player != null && client.level != null);
    }

    /** Records {@code frames} frames, one a tick. */
    protected final void tickFrames(ClientGameTestContext context, int frames) {
        for (int i = 0; i < frames; i++) {
            context.waitTicks(1); // tick-wait: one frame a tick, the recording's frame rate
            frame(context);
        }
    }

    /**
     * Records {@code ticks} ticks at {@code framesPerTick} evenly spaced frames each, so three a tick are the frames a
     * client at 60 a second draws. {@link #frame} cannot: a screenshot waits at least a tick for its image, so two
     * calls are never frames of one tick. Here a tick's frames are drawn in one client task, and their images are
     * written as they come back over the ticks that follow.
     */
    protected final void framesWithinTicks(ClientGameTestContext context, int ticks, int framesPerTick) {
        requireDefaultWindow(context);
        AtomicInteger pending = new AtomicInteger();
        for (int tick = 0; tick < ticks; tick++) {
            context.waitTick(); // tick-wait: the frames of each tick are drawn
            int first = frame + 1;
            frame += framesPerTick;
            context.runOnClient(client -> {
                for (int i = 0; i < framesPerTick; i++) {
                    Path file = framesDir().resolve(String.format("frame-%04d.png", first + i));
                    pending.incrementAndGet();
                    draw(client, new PartialTick((i + 1) / (float) framesPerTick), image -> {
                        try (image) {
                            image.writeToFile(file);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                        pending.decrementAndGet();
                    });
                }
            });
        }
        ClientWait.until(context, "every frame written", _ -> pending.get() == 0);
    }

    /**
     * Records {@code ticks} ticks at the speed of play: fifteen frames a second, the pace {@code record-evidence.sh}
     * plays them at, which is three in four ticks. {@code eachTick} runs before each tick and may press a key; it must
     * not wait.
     */
    protected final void filmAtSpeed(ClientGameTestContext context, int ticks, Runnable eachTick) {
        requireDefaultWindow(context);
        AtomicInteger pending = new AtomicInteger();
        for (int tick = 0; tick < ticks; tick++) {
            eachTick.run();
            context.waitTick(); // tick-wait: the film's own pace
            if (tick % 4 == 3) {
                continue;
            }
            Path file = framesDir().resolve(String.format("frame-%04d.png", ++frame));
            pending.incrementAndGet();
            context.runOnClient(client -> draw(client, new PartialTick(1), image -> {
                try (image) {
                    image.writeToFile(file);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                pending.decrementAndGet();
            }));
        }
        ClientWait.until(context, "every frame written", _ -> pending.get() == 0);
    }

    /**
     * Draws one frame without running a tick, as Fabric's screenshot does, and hands its image over when it is read.
     */
    private static void draw(Minecraft client, DeltaTracker time, Consumer<NativeImage> then) {
        client.gameRenderer.update(time);
        client.gameRenderer.extract(time, true);
        client.gameRenderer.render();
        RenderSystem.getDevice().createCommandEncoder().submit();
        Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), then);
    }

    /** A clock held {@code partialTick} of the way through the tick just run. */
    private record PartialTick(float partialTick) implements DeltaTracker {
        @Override
        public float getGameTimeDeltaTicks() {
            return partialTick;
        }

        @Override
        public float getGameTimeDeltaPartialTick(boolean ignoreFrozenGame) {
            return partialTick;
        }

        @Override
        public float getRealtimeDeltaTicks() {
            return partialTick;
        }
    }

    /**
     * A lit chamber round the column ({@code x}, {@code z}): a solid stone box 13 blocks square from two rows under {@code floorY} to
     * eight above it, an 11-block room cut inside it from {@code floorY} up seven rows, and glowstone at each of {@code lamps}. The stone
     * is laid first, so no worldgen lava is in or beside the room.
     */
    protected static void stoneChamber(ServerLevel level, int x, int z, int floorY, BlockPos... lamps) {
        fillAround(level, x, z, floorY - 2, floorY - 1, 6, Blocks.STONE);
        fillAround(level, x, z, floorY, floorY + 8, 6, Blocks.STONE);
        // room-carver: a room cut inside the solid stone box built just above, so no worldgen lava is in or beside it
        fillAround(level, x, z, floorY, floorY + 7, 5, Blocks.AIR);
        for (BlockPos lamp : lamps) {
            level.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /** A square of {@code block} {@code radius} blocks out from the column ({@code x}, {@code z}), from {@code yFrom} to {@code yTo}. */
    private static void fillAround(ServerLevel level, int x, int z, int yFrom, int yTo, int radius, Block block) {
        for (int bx = x - radius; bx <= x + radius; bx++) {
            for (int y = yFrom; y <= yTo; y++) {
                for (int bz = z - radius; bz <= z + radius; bz++) {
                    level.setBlock(new BlockPos(bx, y, bz), block.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
    }

    /**
     * Right-clicks {@code target} as a player does: looks at its middle, waits for the crosshair to rest on it, then
     * presses the use key, so the game's own path ({@code Minecraft.startUseItem}) picks the entity and sends the
     * interaction.
     */
    protected static void rightClick(ClientGameTestContext context, Entity target) {
        context.getInput().lookAt(BlockPos.containing(target.getBoundingBox().getCenter()));
        ClientWait.until(
                context,
                "the crosshair on " + target,
                client -> client.hitResult instanceof EntityHitResult hit && hit.getEntity() == target);
        context.getInput().pressKey(options -> options.keyUse);
    }

    /**
     * The client's copy of the server entity with network id {@code id}, waited for until the client holds it. The
     * integrated server and its client share ids, so this finds a scenario's own entity where another of its type
     * shares the level (the colony's pod does).
     */
    protected static <T extends Entity> T clientEntity(ClientGameTestContext context, int id, Class<T> type) {
        ClientWait.until(
                context,
                type.getSimpleName() + " " + id + " in the client's world",
                client -> type.isInstance(ClientLight.clientLevel(client).getEntity(id)));
        return context.computeOnClient(client -> TestEntities.require(ClientLight.clientLevel(client), id, type));
    }

    /** The first player's level's copy of the pod with network id {@code podId}. */
    protected static PodEntity podOnServer(MinecraftServer server, int podId) {
        return TestEntities.require(
                server.getPlayerList().getPlayers().getFirst().level(), podId, PodEntity.class);
    }

    /**
     * Looks at the block and mines it as the attack button does, through the game mode: one start and then one continue on every tick, with a
     * swing, so the crack shows. A frame every {@code ticksPerFrame} ticks. (The test client's mouse is not grabbed, so a held button does nothing.)
     */
    protected final void mineBlock(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos target, int ticksPerFrame) {
        context.getInput().lookAt(target);
        for (int tick = 0; tick < MINE_LIMIT_TICKS; tick++) {
            boolean first = tick == 0;
            context.runOnClient(client -> {
                if (first) {
                    ClientSession.gameMode(client).startDestroyBlock(target, Direction.SOUTH);
                } else {
                    ClientSession.gameMode(client).continueDestroyBlock(target, Direction.SOUTH);
                }
                ClientSession.player(client).swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
            });
            context.waitTicks(1); // tick-wait: the mining is one call a tick
            if (ticksPerFrame != NO_FRAMES && tick % ticksPerFrame == 1) {
                frame(context);
            }
            if (singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> server.overworld().getBlockState(target).isAir())) {
                return;
            }
        }
        throw new AssertionError("the block at " + target.toShortString() + " was not broken in " + MINE_LIMIT_TICKS
                + " ticks bare handed");
    }

    /** The world position of a point in the structure's own axes, {@code y} up from the floor of its hollow; {@code u} and {@code v} are from the middle of the origin block. */
    protected static Vec3 at(StructureSite site, double u, double y, double v) {
        BlockPos origin = site.origin();
        return new Vec3(
                origin.getX() + 0.5 + (site.alongZ() ? v : u),
                origin.getY() + y,
                origin.getZ() + 0.5 + (site.alongZ() ? u : v));
    }

    /** Take a named still screenshot. */
    protected final void screenshot(ClientGameTestContext context, String screenshotName) {
        shoot(context, screenshotName, screenshotsDir());
    }

    /**
     * A still of the window at whatever size it has now, published with the others. It is no frame: {@link #screenshot}
     * is for the default window.
     */
    protected final void resizedStill(ClientGameTestContext context, String screenshotName) {
        Path taken = context.takeScreenshot(screenshotName);
        try {
            Files.createDirectories(screenshotsDir());
            Files.copy(taken, screenshotsDir().resolve(screenshotName + ".png"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new AssertionError("could not keep the still " + screenshotName, e);
        }
    }

    /**
     * How {@link #typeOut} and {@link #still} pace their frames: ticks between two frames, the most frames a screen's
     * typing may take, and the frames held before a still.
     */
    protected record Pacing(int ticksPerFrame, int typingFrames, int holdFrames) {}

    /** The pace of {@link #typeOut} and {@link #still}; a scenario that records at another pace overrides it. */
    protected Pacing pacing() {
        return TERMINAL_PACING;
    }

    /**
     * Records a frame every {@link Pacing#ticksPerFrame} ticks until {@code done}, for at most
     * {@link Pacing#typingFrames}.
     */
    protected final void typeOut(ClientGameTestContext context, BooleanSupplier done) {
        Pacing pacing = pacing();
        for (int i = 0; i < pacing.typingFrames() && !done.getAsBoolean(); i++) {
            context.waitTicks(pacing.ticksPerFrame());
            frame(context);
        }
    }

    /** {@link #typeOut} until the typewriter of the open terminal screen is done. */
    protected final void typeOut(ClientGameTestContext context) {
        typeOut(
                context,
                () -> context.computeOnClient(
                        client -> ClientSession.screen(client, Screen.class) instanceof TerminalViewScreen view
                                && view.typewriter().done()));
    }

    /** Holds the picture for {@link Pacing#holdFrames} frames, then takes the still {@code screenshotName}. */
    protected final void still(ClientGameTestContext context, String screenshotName) {
        Pacing pacing = pacing();
        for (int i = 0; i < pacing.holdFrames(); i++) {
            context.waitTicks(pacing.ticksPerFrame());
            frame(context);
        }
        screenshot(context, screenshotName);
    }

    /**
     * Saves {@code zoomName}: the rectangle at ({@code x}, {@code y}), {@code width} by {@code height} GUI pixels, of the still {@code screenshotName}
     * already taken, scaled up {@link #ZOOM} times with nearest-neighbour so each GUI pixel stays a sharp block.
     */
    protected final void zoomStill(
            ClientGameTestContext context,
            String screenshotName,
            String zoomName,
            int x,
            int y,
            int width,
            int height) {
        int guiScale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        try {
            BufferedImage full = ImageIO.read(
                    screenshotsDir().resolve(screenshotName + ".png").toFile());
            BufferedImage crop = full.getSubimage(x * guiScale, y * guiScale, width * guiScale, height * guiScale);
            BufferedImage out =
                    new BufferedImage(crop.getWidth() * ZOOM, crop.getHeight() * ZOOM, BufferedImage.TYPE_INT_ARGB);
            for (int py = 0; py < out.getHeight(); py++) {
                for (int px = 0; px < out.getWidth(); px++) {
                    out.setRGB(px, py, crop.getRGB(px / ZOOM, py / ZOOM));
                }
            }
            ImageIO.write(
                    out, "png", screenshotsDir().resolve(zoomName + ".png").toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Saves {@code stackName}: the same rectangle at ({@code x}, {@code y}), {@code width} by {@code height} GUI
     * pixels, cut from each of {@code screenshotNames} (stills already taken), scaled up {@code zoom} times with
     * nearest-neighbour and stacked top to bottom, so one image compares a detail across several stills.
     */
    protected final void stackStills(
            ClientGameTestContext context,
            List<String> screenshotNames,
            String stackName,
            int x,
            int y,
            int width,
            int height,
            int zoom) {
        int guiScale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        int cropWidth = width * guiScale;
        int cropHeight = height * guiScale;
        BufferedImage out = new BufferedImage(
                cropWidth * zoom, cropHeight * zoom * screenshotNames.size(), BufferedImage.TYPE_INT_ARGB);
        try {
            for (int i = 0; i < screenshotNames.size(); i++) {
                BufferedImage crop = ImageIO.read(screenshotsDir()
                                .resolve(screenshotNames.get(i) + ".png")
                                .toFile())
                        .getSubimage(x * guiScale, y * guiScale, cropWidth, cropHeight);
                int top = i * cropHeight * zoom;
                for (int py = 0; py < cropHeight * zoom; py++) {
                    for (int px = 0; px < cropWidth * zoom; px++) {
                        out.setRGB(px, top + py, crop.getRGB(px / zoom, py / zoom));
                    }
                }
            }
            ImageIO.write(
                    out, "png", screenshotsDir().resolve(stackName + ".png").toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void shoot(ClientGameTestContext context, String fileName, Path dir) {
        requireDefaultWindow(context);
        context.takeScreenshot(TestScreenshotOptions.of(fileName)
                .disableCounterPrefix()
                .withSize(WIDTH, HEIGHT)
                .withDestinationDir(dir));
    }

    private static void requireDefaultWindow(ClientGameTestContext context) {
        int[] window = context.computeOnClient(client ->
                new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
        if (window[0] != WIDTH || window[1] != HEIGHT) {
            throw new AssertionError("The client window is " + window[0] + "x" + window[1] + " but evidence frames are "
                    + WIDTH + "x" + HEIGHT
                    + ": a frame of another size resizes the window and lays the GUI out differently from a player's."
                    + " Launch the client at the default " + WIDTH + "x" + HEIGHT
                    + " window; HiDPI scaling or a resized window breaks evidence frames");
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var paths = Files.walk(dir)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }
}
