package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.pod.LiningKeys;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.terminal.RepairScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.hangar.HangarParts;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.layer.StructureKind;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrders;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.HandbookChaptersOneToFiveTest;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.Arrival;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import io.github.pkeppeler.deepcharter.test.support.M2SliceEndState;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Evidence scenario "m2-slice" for #85: the whole M2 vertical slice, in order, on one dedicated server. The real client is the
 * player, and a mock crewmate joins the same charter. The colony's terminals, the founding Mole, the pump, the drill and the breach,
 * the processor, the upgrade terminal, the scanner, the handbook, the lampless figure, PROSPECTOR-0002's wreck and note, the tow,
 * the hangar's restoration and the Founder's hands work order all use the mod's real systems. What is skipped (grinding, the long
 * climbs and descents, the crafting of parts) is stated on screen as it happens. See the PR's list of shortcuts.
 */
public class M2SliceScenario extends EvidenceScenario {
    static {
        M2SliceEndState.watchCrossings();
    }

    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 6;
    private static final int WAIT_TICKS = 600;
    /** Chat lines (the join messages) stay on screen for 10 seconds. */
    private static final int CHAT_FADE_TICKS = 220;

    /** A player stands here, 2.5 blocks south of the upgrade terminal, to use a terminal. */
    private static final double VIEW_DZ = -5.5;
    /** The Mole is set this far east of where the player stands at the upgrade terminal: parked, out of the view. */
    private static final double UPGRADE_PARK_DX = 3.5;
    /** The real drill bores this far down before the rest of the way to the floor of the world is skipped. */
    private static final int BORE_SHOWN_BLOCKS = 14;
    /** The tow starts this far west of the pad's edge, and the Mole is driven until the wreck is inside the pad, which it is by this much. */
    private static final int TOW_RUN_BLOCKS = 12;

    private static final int TOW_INTO_PAD_BLOCKS = 6;
    /** The bore site starts this far outside the pad's edge, and is looked for over this many blocks. */
    private static final int BORE_OFF_PAD = 4;

    private static final int BORE_SEARCH_BLOCKS = 24;
    /** The Mole is set this far above the floor of the overworld for the rest of the bore. */
    private static final int BORE_RESUMED_ABOVE_FLOOR = 6; // fixed-pos: a height above the floor, not a world Y

    /** The room at the floor of layer 1, in the Deep Claim, far from everything else. */
    private static final int X = 4000;

    private static final int Z = 4000;
    private static final int FLOOR_Y = TestLayers.worldY(1, LayerTuning.DEFAULT.crustThickness() + 1);
    private static final int ROOM_WEST = 6;
    private static final int ROOM_EAST = 16;
    private static final int ROOM_RADIUS_Z = 6;

    private final Arrival<CharterId> charter = new Arrival<>("charter", "foundTheCharter() founds it");
    private final Arrival<UUID> mole = new Arrival<>("mole", "repairFoundingMole() repairs it");
    private final Arrival<UUID> prospector = new Arrival<>("prospector", "lamplessFigure() finds it");
    /** Read by the render thread, which draws it over the world and over every screen. */
    private static volatile Component caption = Component.empty();

    private static boolean captionsRegistered;
    /** The colony and the pad's centre at the height a player stands on it: the colony's own, read from the world, never a fixed height. */
    private record Site(ColonySite.Placed colony, Vec3 pad) {}

    private int captured;
    private int beat;

    @Override
    protected String name() {
        return "m2-slice";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        registerCaptions();
        try (TwoPlayerServer server = TwoPlayerServer.start(context)) {
            ColonySite.Placed colony = server.server()
                    .computeOnServer(minecraft -> Colony.placed(minecraft)
                            .orElseThrow(() -> new AssertionError("the colony was not built when the world started")));
            Run run = new Run(
                    server,
                    context,
                    new Site(colony, Vec3.atLowerCornerOf(colony.center()).add(0, 1, 0)));
            run.play();
        }
    }

    // ---------------------------------------------------------------- beats

    /** Draws the caption in a dark band at the top of the HUD and of every screen, wrapped to the width of the window. */
    private static void registerCaptions() {
        if (captionsRegistered) {
            return;
        }
        captionsRegistered = true;
        HudElementRegistry.addLast(
                Identifier.fromNamespaceAndPath("deepcharter-test", "m2_slice_caption"),
                (graphics, tracker) -> drawCaption(graphics));
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> ScreenEvents.afterExtract(screen)
                .register((shown, graphics, mouseX, mouseY, delta) -> drawCaption(graphics)));
    }

    private static void drawCaption(GuiGraphicsExtractor graphics) {
        int width = graphics.guiWidth();
        Component text = caption;
        if (text.getString().isEmpty()) {
            return;
        }
        var font = Minecraft.getInstance().font;
        List<FormattedCharSequence> lines = font.split(text, width * 5 / 6);
        graphics.fill(0, 0, width, lines.size() * (font.lineHeight + 1) + 6, 0xB0000000);
        int y = 4;
        for (FormattedCharSequence line : lines) {
            graphics.text(font, line, 4, y, 0xFFFFFFFF, true);
            y += font.lineHeight + 1;
        }
    }

    private final class Run {
        private final TwoPlayerServer two;
        private final ClientGameTestContext ctx;
        private final Site site;

        Run(TwoPlayerServer two, ClientGameTestContext ctx, Site site) {
            this.two = two;
            this.ctx = ctx;
            this.site = site;
        }

        private void play() {
            List<Runnable> beats = List.of(
                    this::foundTheCharter,
                    this::starterItems,
                    this::repairColonyTerminals,
                    this::repairFoundingMole,
                    this::refuel,
                    this::boardAndDrillDown,
                    this::sellOre,
                    this::fitScannerBuyLights,
                    this::diveToTheDeepClaim,
                    this::crossTheBreach,
                    this::lamplessFigure,
                    this::wreckSite,
                    this::towHome,
                    this::repairHullAndRestore,
                    this::workOrder,
                    this::theOldWorkingsFloor);
            for (int i = 0; i < beats.size(); i++) {
                beat = i + 1;
                beats.get(i).run();
            }
        }

        private void foundTheCharter() {
            onServer(server -> {
                ServerPlayer real = real(server);
                real.setPermanentlyInvulnerable(true);
                command(server, "time set noon");
                command(server, "weather clear");
                return null;
            });
            ctx.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            stand(
                    pad(12, 8),
                    Vec3.atCenterOf(TestColony.anchor(site.colony(), ColonyAnchor.STATUE))
                            .add(0, 2, 0));
            say("M2 slice, from the start. Real player and a mock crewmate on a dedicated server.");
            // The join messages: waited out, with the colony in view.
            snap(CHAT_FADE_TICKS / TICKS_PER_FRAME);
            ctx.runOnClient(client -> {
                client.gui.toastManager().clear();
                ClientSession.player(client).getInventory().setSelectedSlot(8);
            });
            still("01-colony-at-spawn");

            say("1. The player founds a charter. The mock crewmate applies and the Director approves.");
            onServer(server -> {
                ServerPlayer real = real(server);
                expectNoRefusal(Charters.found(server, real.getUUID(), "Riggs and Sons"), "founding");
                charter.set(Charters.charterOfOrThrow(server, real.getUUID())
                        .orElseThrow()
                        .id());
                ServerPlayer mock = two.mock().player();
                expectNoRefusal(Charters.apply(server, mock.getUUID(), charter.get()), "applying");
                expectNoRefusal(Charters.approve(server, real.getUUID(), mock.getUUID()), "approving");
                two.mock().teleportTo(server.overworld(), pad(11, 6), 90f, 0f);
                return null;
            });
            snap(HOLD_FRAMES);
            still("02-charter-founded-with-crewmate");
            onServer(server -> {
                Charter founded = Charters.findOrThrow(server, charter.get()).orElseThrow();
                if (!founded.onRoster(two.mock().player().getUUID())
                        || !founded.onRoster(real(server).getUUID())) {
                    throw new AssertionError("both players should be on the charter's roster");
                }
                return null;
            });
        }

        private void starterItems() {
            say("2. Handbook chapter 1. SHORTCUT: a stalk, a crafting table, stone tools, scrap, charcoal, iron and a"
                    + " torch are handed over, not gathered.");
            onServer(server -> {
                ServerPlayer real = real(server);
                stash(real, new ItemStack(HandbookChaptersOneToFiveTest.ours("fungal_stalk"), 4));
                stash(real, new ItemStack(Items.CRAFTING_TABLE));
                stash(real, new ItemStack(Items.STONE_PICKAXE));
                stash(real, new ItemStack(HandbookChaptersOneToFiveTest.ours("scrap_iron"), 3));
                stash(real, new ItemStack(Items.CHARCOAL));
                stash(real, new ItemStack(Items.IRON_INGOT, 3));
                stash(real, new ItemStack(Items.TORCH));
                return null;
            });
            awaitServer(server -> chapterDone(server, "welcome"));
            readHandbook("welcome", "03-handbook-chapter-1-welcome");
        }

        private void repairColonyTerminals() {
            say("3. Handbook chapter 2. SHORTCUT: the parts are handed over, not crafted. They go in through the"
                    + " real terminal screens.");
            onServer(server -> {
                ServerPlayer real = real(server);
                for (TerminalType type : List.of(
                        TerminalTypes.FUEL_PUMP,
                        TerminalTypes.ORE_PROCESSOR,
                        TerminalTypes.UPGRADE_TERMINAL,
                        TerminalTypes.REPAIR_STATION)) {
                    type.parts().forEach(part -> stash(real, new ItemStack(part)));
                }
                HangarParts.ALL.forEach(part -> stash(real, new ItemStack(part)));
                return null;
            });
            repairTerminal(TerminalTypes.FUEL_PUMP, ColonyAnchor.FUEL_PUMP, FuelPumpScreen.class, "04-pump-repaired");
            repairTerminal(
                    TerminalTypes.ORE_PROCESSOR,
                    ColonyAnchor.ORE_PROCESSOR,
                    OreProcessorScreen.class,
                    "05-ore-processor-repaired");
            repairTerminal(
                    TerminalTypes.UPGRADE_TERMINAL,
                    ColonyAnchor.UPGRADE_TERMINAL,
                    UpgradeScreen.class,
                    "06-upgrade-terminal-repaired");
            repairTerminal(
                    TerminalTypes.REPAIR_STATION,
                    ColonyAnchor.REPAIR_STATION,
                    RepairStationScreen.class,
                    "07-repair-station-repaired");
            awaitServer(server -> chapterDone(server, "back_online"));
            readHandbook("back_online", "08-handbook-chapter-2-back-online");
        }

        private void repairFoundingMole() {
            say("4. Handbook chapter 3. The hangar console takes its four parts, and the derelict Mole is repaired"
                    + " and registered to the charter.");
            BlockPos console = onServer(server ->
                    HangarConsole.find(server).orElseThrow(() -> new AssertionError("the colony has no hangar")));
            Vec3 derelict = onServer(server -> HangarPods.derelict(server)
                    .orElseThrow(() -> new AssertionError("the founding Mole is not in the hangar"))
                    .position());
            stand(Vec3.atBottomCenterOf(console.west(2)), derelict.add(0, 1, 0));
            ctx.waitTicks(60);
            snap(HOLD_FRAMES);
            still("09-derelict-mole-in-the-hangar");
            stand(Vec3.atBottomCenterOf(console.west(2)), Vec3.atCenterOf(console));
            ctx.waitTicks(20);
            useKey();
            ClientWait.screen(ctx, RepairScreen.class);
            snap(HOLD_FRAMES);
            insertParts(HangarParts.ALL);
            ClientWait.screen(ctx, HangarScreen.class);
            snap(HOLD_FRAMES);
            still("10-hangar-console-online");
            ctx.setScreen(() -> null);
            awaitServer(server -> HangarPods.derelict(server)
                    .flatMap(PodComponents::registration)
                    .isPresent());
            mole.set(onServer(server -> {
                PodEntity pod = HangarPods.derelict(server).orElseThrow();
                String serial = PodComponents.registration(pod).orElseThrow().serial();
                if (!serial.equals("MOLE-0001")) {
                    throw new AssertionError("the founding Mole should be MOLE-0001, it is " + serial);
                }
                return pod.getUUID();
            }));
            stand(Vec3.atBottomCenterOf(console.west(2)), derelict.add(0, 1, 0));
            ctx.waitTicks(30);
            snap(HOLD_FRAMES);
            still("11-founding-mole-repaired");
        }

        private void refuel() {
            say("5. SHORTCUT: the Mole is moved by hand to the pump, and $60 is granted. The fuel is bought on the"
                    + " real pump screen.");
            onServer(server -> {
                PodEntity pod = pod(server, mole.get());
                pod.setFuel(20f);
                Vec3 park = TestColony.apronPark(site.colony());
                pod.teleportTo(server.overworld(), park.x, park.y, park.z, Set.of(), 0f, 0f, true);
                Charters.deposit(server, charter.get(), 60);
                return null;
            });
            BlockPos pump = TestColony.anchor(site.colony(), ColonyAnchor.FUEL_PUMP);
            openTerminal(
                    TestColony.apronMouthBeside(site.colony(), ColonyAnchor.FUEL_PUMP), pump, FuelPumpScreen.class);
            snap(HOLD_FRAMES);
            still("12-pump-before-fuel");
            click("FILL UP");
            awaitServer(server -> pod(server, mole.get()).fuel() >= 99f);
            snap(HOLD_FRAMES);
            still("13-pump-after-fuel");
            ctx.setScreen(() -> null);
        }

        private void boardAndDrillDown() {
            say("6. Handbook chapter 3 and 4. Board the Mole, fly it, drill down through the floor and into layer"
                    + " 1, then climb back home. SHORTCUT: the Mole is moved to bare ground off the pad, because"
                    + " the pad is Company plate and the drill refuses it. Four ore blocks are planted under the"
                    + " bore, and the long bore down to the floor of the world is skipped.");
            onServer(server -> {
                PodEntity pod = pod(server, mole.get());
                ServerLevel overworld = server.overworld();
                Vec3 site = boreSite(overworld);
                pod.teleportTo(overworld, site.x, site.y, site.z, Set.of(), -90f, 0f, true);
                int ground = (int) site.y - 1;
                int lowX = (int) Math.floor(pod.getX() - 1.0 + 0.5);
                int lowZ = (int) Math.floor(pod.getZ() - 1.0 + 0.5);
                overworld.setBlock(
                        new BlockPos(lowX, ground - 1, lowZ),
                        OreBlocks.of(OreType.IRONIUM).defaultBlockState(),
                        3);
                overworld.setBlock(
                        new BlockPos(lowX + 1, ground - 1, lowZ + 1),
                        OreBlocks.of(OreType.BRONZIUM).defaultBlockState(),
                        3);
                overworld.setBlock(
                        new BlockPos(lowX + 1, ground - 2, lowZ),
                        OreBlocks.of(OreType.IRONIUM).defaultBlockState(),
                        3);
                overworld.setBlock(
                        new BlockPos(lowX, ground - 2, lowZ + 1),
                        OreBlocks.of(OreType.SILVERIUM).defaultBlockState(),
                        3);
                return null;
            });
            Vec3 at = onServer(server -> pod(server, mole.get()).position());
            stand(at.add(-2.5, 0, 0), at.add(0, Chassis.MOLE.height() / 2, 0));
            ctx.waitTicks(20);
            snap(HOLD_FRAMES);
            still("14-the-mole-in-the-colony");
            useKey();
            ClientWait.until(
                    ctx,
                    "the player riding a pod",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            ctx.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            ctx.waitTicks(20);
            still("15-boarded-the-mole");

            // Fly.
            holdDriveKey(options -> options.keyJump);
            snap(7);
            ctx.getInput().releaseKey(options -> options.keyJump);
            awaitServer(server -> directiveDone(server, "meet_the_mole/board_mole")
                    && directiveDone(server, "fuel_is_life/fly_mole"));
            snap(10);
            still("16-flying-the-mole");

            // Drill down: the floor, the dirt, the planted ore, and out of the world into layer 1.
            ctx.runOnClient(client -> ClientSession.player(client).setXRot(40f));
            holdDriveKey(options -> options.keySprint);
            // The real drill bores the first blocks, past the 10 that the directive asks for.
            recordUntil(
                    server -> findPod(server, mole.get())
                            .filter(pod -> pod.getY() < site.pad().y - BORE_SHOWN_BLOCKS)
                            .isPresent(),
                    WAIT_TICKS * 3,
                    "The Mole did not bore " + BORE_SHOWN_BLOCKS + " blocks down",
                    stillOnce(
                            server -> findPod(server, mole.get())
                                    .filter(pod -> pod.getY() < site.pad().y - 1)
                                    .isPresent(),
                            "17-drilling-down-in-the-colony"));
            ctx.getInput().releaseKey(options -> options.keySprint);
            say("6. SHORTCUT: the rest of the bore, down to the floor of the world, is skipped. The Mole is set in"
                    + " a pocket 6 blocks above the floor, and refuelled with coal that is handed over.");
            skipTheBoreToTheFloor();
            refuelWithCoal();
            holdDriveKey(options -> options.keySprint);
            recordUntil(
                    server -> podInLayer(server, mole.get(), 1),
                    WAIT_TICKS * 3,
                    "The Mole did not cross into layer 1",
                    () -> {});
            say("6. Layer 1. The Mole has crossed the breach. The drill goes on, which completes \"drill down\".");
            // The crossing gave the server a new player state, so the held key is pressed again for the server to
            // see it.
            ctx.getInput().releaseKey(options -> options.keySprint);
            snap(2);
            holdDriveKey(options -> options.keySprint);
            // Released the tick the directive is done: a stone slab takes 24 ticks to bore, and below layer 1's ceiling
            // there are caves.
            for (int tick = 0;
                    tick < 40 && !onServer(server -> directiveDone(server, "fuel_is_life/drill_down"));
                    tick++) {
                ctx.waitTicks(1);
                if (tick % TICKS_PER_FRAME == 0) {
                    capture();
                }
            }
            ctx.getInput().releaseKey(options -> options.keySprint);
            awaitServer(server -> directiveDone(server, "fuel_is_life/drill_down"));
            snap(HOLD_FRAMES);
            still("18-layer-1-below-the-colony");

            // Climb back out, through the ceiling of layer 1 and the shaft, to the colony.
            holdDriveKey(options -> options.keyJump);
            recordUntil(
                    server -> podIn(server, mole.get(), Level.OVERWORLD),
                    WAIT_TICKS,
                    "The Mole did not climb back to the overworld",
                    () -> {});
            ctx.getInput().releaseKey(options -> options.keyJump);
            say("6. SHORTCUT: the climb up the rest of the shaft is skipped. The Mole is set down on the pad, home"
                    + " in the colony, with ore in its bay.");
            setMoleOnThePad();
            awaitServer(server -> directiveDone(server, "fuel_is_life/return_to_colony"));
            snap(HOLD_FRAMES);
            still("19-back-in-the-colony");
            awaitServer(server -> chapterDone(server, "meet_the_mole") && chapterDone(server, "fuel_is_life"));
            dismount();
            readHandbook("meet_the_mole", "20-handbook-chapter-3-meet-the-mole");
            readHandbook("fuel_is_life", "21-handbook-chapter-4-fuel-is-life");
        }

        /**
         * Bare ground east of the pad, found in the world: the first flat 2 x 2 patch of ground the drill can bore, with headroom, from the pad's edge outward.
         * The corner of the Mole's footprint is returned, at the height the ground gives.
         */
        private Vec3 boreSite(ServerLevel level) {
            BlockPos center = site.colony().center();
            int edge = ColonyTuning.DEFAULT.padSize() / 2;
            for (int offset = edge + BORE_OFF_PAD; offset < edge + BORE_OFF_PAD + BORE_SEARCH_BLOCKS; offset++) {
                int x = center.getX() + offset;
                int z = center.getZ();
                level.getChunk(x >> 4, z >> 4, ChunkStatus.FULL);
                level.getChunk((x - 1) >> 4, (z - 1) >> 4, ChunkStatus.FULL);
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                boolean boreable = true;
                for (int dx = -1; dx <= 0 && boreable; dx++) {
                    for (int dz = -1; dz <= 0 && boreable; dz++) {
                        BlockPos ground = new BlockPos(x + dx, top - 1, z + dz);
                        boreable = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz) == top
                                && level.getBlockState(ground).getDestroySpeed(level, ground) >= 0
                                && !level.getBlockState(ground).is(HazardBlocks.UNDIGGABLE);
                    }
                }
                if (boreable) {
                    return new Vec3(x, top, z);
                }
            }
            throw new AssertionError("no flat ground the drill can bore within " + BORE_SEARCH_BLOCKS
                    + " blocks east of the pad's edge, from x " + (center.getX() + edge + BORE_OFF_PAD));
        }

        /** Sets the Mole in a sealed pocket in the rock {@link #BORE_RESUMED_ABOVE_FLOOR} blocks above the floor of the campaign level's surface band, under where it is. */
        private void skipTheBoreToTheFloor() {
            BlockPos pocket = onServer(server -> {
                // The descent resumes in the surface band of the campaign level, where the layers are bands of one
                // level, so the drill carries the Mole across each floor in place.
                ServerLevel campaign = TestLayers.level(server, 1);
                PodEntity pod = pod(server, mole.get());
                int x = pod.getBlockX();
                int z = pod.getBlockZ();
                int floor = TestLayers.band(campaign, TestLayers.SURFACE).minY();
                int low = floor + BORE_RESUMED_ABOVE_FLOOR;
                RoomCarver.carve(
                        campaign,
                        new BlockPos(x - 2, low, z - 2),
                        new BlockPos(x + 2, low + 4, z + 2),
                        Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_ALL);
                return new BlockPos(x, low, z);
            });
            ClientWait.lightSettled(ctx, two.server(), 1, pocket.getX(), pocket.getZ(), 2);
            onServer(server -> {
                ServerLevel campaign = TestLayers.level(server, 1);
                PodEntity pod = pod(server, mole.get());
                int x = pocket.getX();
                int z = pocket.getZ();
                int low = pocket.getY();
                Entity arrived = pod.teleport(new TeleportTransition(
                        campaign,
                        new Vec3(x + 0.5, low, z + 0.5),
                        Vec3.ZERO,
                        pod.getYRot(),
                        0f,
                        TeleportTransition.DO_NOTHING));
                if (arrived == null) {
                    throw new AssertionError("the Mole could not be set " + BORE_RESUMED_ABOVE_FLOOR
                            + " blocks above the floor of the world, at " + x + " " + z);
                }
                return null;
            });
            ClientWait.until(
                    ctx,
                    "the player riding a pod near the floor of the surface band",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity
                            && ClientSession.player(client).getY()
                                    < TestLayers.band(ClientLight.clientLevel(client), TestLayers.SURFACE)
                                                    .minY()
                                            + BORE_RESUMED_ABOVE_FLOOR
                                            + 3,
                    client -> "the player at " + ClientSession.player(client).position() + ", riding "
                            + ClientSession.player(client).getVehicle());
            ctx.runOnClient(client -> ClientSession.player(client).setXRot(40f));
        }

        /** Sets the Mole on the pad at the park, as it is when it comes home, whichever level it is in. */
        private void setMoleOnThePad() {
            onServer(server -> {
                PodEntity pod = pod(server, mole.get());
                Vec3 park = TestColony.apronPark(site.colony());
                Entity arrived = pod.teleport(new TeleportTransition(
                        server.overworld(), park, Vec3.ZERO, 0f, 0f, TeleportTransition.DO_NOTHING));
                if (arrived == null) {
                    throw new AssertionError("the Mole could not be set on the pad at " + park);
                }
                return null;
            });
            ClientWait.until(
                    ctx,
                    "the player riding a pod on the pad",
                    client -> ClientLight.clientLevel(client).dimension().equals(Level.OVERWORLD)
                            && ClientSession.player(client).getVehicle() instanceof PodEntity,
                    client -> "the player at " + ClientSession.player(client).position() + " in "
                            + ClientLight.clientLevel(client).dimension().identifier() + ", riding "
                            + ClientSession.player(client).getVehicle());
        }

        private void sellOre() {
            say("7. Handbook chapter 5. The ore the drill brought up is sold at the real ore processor.");
            BlockPos processor = TestColony.anchor(site.colony(), ColonyAnchor.ORE_PROCESSOR);
            stand(TestColony.beforeProcessor(site.colony()), Vec3.atCenterOf(processor));
            ctx.waitTicks(30);
            snap(2);
            still("21a-at-the-processor");
            useKey();
            ClientWait.screen(ctx, OreProcessorScreen.class);
            OreProcessorScreen screen =
                    ctx.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            recordUntilTyped(screen.typewriter()::done, 45);
            snap(HOLD_FRAMES);
            still("22-processor-with-cargo");
            click("SELL ALL POD CARGO");
            awaitServer(server -> directiveDone(server, "every_sale_counts/sell_ore"));
            snap(HOLD_FRAMES);
            still("23-ore-sold");
            ctx.setScreen(() -> null);
        }

        private void fitScannerBuyLights() {
            say("8. Handbook chapters 5 and 6. SHORTCUT: $400 and a scanner unit are handed over, and the Mole is set"
                    + " beside the upgrade terminal, which is off the service apron. The unit is used on the Mole, and"
                    + " the lights are bought on the real upgrade screen.");
            onServer(server -> {
                Charters.deposit(server, charter.get(), 400);
                stash(real(server), new ItemStack(ScannerRegistry.SCANNER_UNIT));
                // The terminal sells only to a pod parked within its radius, and the apron park is out of it (#1911).
                Vec3 beside = pad(UPGRADE_PARK_DX, VIEW_DZ);
                int ground = server.overworld()
                        .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(beside.x), (int)
                                Math.floor(beside.z));
                if (ground != (int) site.pad().y) {
                    throw new AssertionError("the ground beside the upgrade terminal at " + beside + " is at " + ground
                            + ", not the pad's " + site.pad().y);
                }
                pod(server, mole.get())
                        .teleportTo(server.overworld(), beside.x, beside.y, beside.z, Set.of(), 0f, 0f, true);
                return null;
            });
            awaitServer(server -> directiveDone(server, "welcome/craft_scanner"));
            BlockPos terminal = TestColony.anchor(site.colony(), ColonyAnchor.UPGRADE_TERMINAL);
            openTerminal(pad(0, VIEW_DZ), terminal, UpgradeScreen.class);
            UpgradeScreen screen = ctx.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            recordUntilTyped(screen.typewriter()::done, 40);
            snap(HOLD_FRAMES);
            still("24-upgrade-terminal");
            click("SCANNER  T0");
            snap(HOLD_FRAMES);
            still("24b-scanner-tier-1-is-crafted");
            ctx.setScreen(() -> null);
            onServer(server -> {
                ServerPlayer real = real(server);
                PodEntity fitting = pod(server, mole.get());
                fitUnit(real, fitting, new ItemStack(ScannerRegistry.SCANNER_UNIT), "scanner unit");
                // The crafted tier 1 lights too, which the tier 2 bought below is sold over (#1610).
                PodComponents.install(
                        fitting,
                        ComponentItems.mint(
                                server,
                                ComponentTrack.LIGHTS,
                                1,
                                PodComponents.registration(fitting)
                                        .orElseThrow()
                                        .owner()));
                return null;
            });
            awaitServer(server -> directiveDone(server, "seeing_below/install_scanner"));
            openTerminal(pad(0, VIEW_DZ), terminal, UpgradeScreen.class);
            click("SCANNER  T1");
            snap(HOLD_FRAMES);
            still("25-scanner-fitted");
            click("LIGHTS  T1");
            snap(2);
            click("BUY TIER 2  $344  TRADES IN T1 (-$31)"); // over the crafted tier 1 (#536, #1610)
            awaitServer(server -> PodComponents.effectiveTier(pod(server, mole.get()), ComponentTrack.LIGHTS) == 2);
            snap(HOLD_FRAMES);
            still("26-lights-bought");
            ctx.setScreen(() -> null);
            awaitServer(server -> chapterDone(server, "every_sale_counts"));
            readHandbook("every_sale_counts", "27-handbook-chapter-5-every-sale-counts");
        }

        private void diveToTheDeepClaim() {
            say("9. Handbook chapters 6 and 7. SHORTCUT: the Mole is lowered to a room at the floor of layer 1, in"
                    + " the Deep Claim, with ore planted in its walls. The camera has night vision so the dark can"
                    + " be seen.");
            onServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerLevel layerTwo = TestLayers.level(server, 2);
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        one.getChunk(X / 16 + dx, Z / 16 + dz, ChunkStatus.FULL);
                        layerTwo.getChunk(X / 16 + dx, Z / 16 + dz, ChunkStatus.FULL);
                    }
                }
                buildRoom(one);
                return null;
            });
            ClientWait.lightSettled(
                    ctx, two.server(), 1, X + (ROOM_EAST - ROOM_WEST) / 2, Z, (ROOM_EAST + ROOM_WEST) / 2 + 1);
            board(mole.get());
            onServer(server -> {
                real(server)
                        .addEffect(new MobEffectInstance(
                                MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false));
                ServerLevel one = TestLayers.level(server, 1);
                PodEntity pod = pod(server, mole.get());
                pod.setFuel(100f);
                Entity arrived = pod.teleport(new TeleportTransition(
                        one, new Vec3(X, FLOOR_Y, Z), Vec3.ZERO, -90f, 30f, TeleportTransition.DO_NOTHING));
                if (arrived == null) {
                    throw new AssertionError("the Mole could not be moved into layer 1");
                }
                return null;
            });
            ClientWait.until(
                    ctx,
                    "the player riding a pod in layer 1",
                    client -> TestLayers.clientIsIn(client, 1)
                            && ClientSession.player(client).getVehicle() instanceof PodEntity);
            ctx.runOnClient(client -> ClientSession.player(client).setYRot(-90f));
            ctx.waitTicks(60);
            snap(HOLD_FRAMES);
            still("28-the-mole-in-the-deep-claim-room");
            say("9. The scanner reads the ore planted in the walls. The Deep Claim is the floor zone of layer 1.");
            awaitServer(server -> directiveDone(server, "seeing_below/find_ore")
                    && directiveDone(server, "staying_safe/reach_deep_claim"));
            showTransmission("29a-transmission-in-the-deep-claim");
            snap(HOLD_FRAMES);
            still("29-scanner-sees-ore");
            awaitServer(server -> chapterDone(server, "seeing_below"));
            dismount();
            readHandbook("seeing_below", "30-handbook-chapter-6-seeing-below");
            board(mole.get());
        }

        private void crossTheBreach() {
            say("10. Handbook chapter 8. The Mole is refuelled with coal, then the real drill bores the stone and"
                    + " the crust and crosses the breach. SHORTCUT: the coal is handed over.");
            refuelWithCoal();
            snap(HOLD_FRAMES);
            ctx.runOnClient(client -> ClientSession.player(client).setXRot(35f));
            holdDriveKey(options -> options.keySprint);
            recordUntil(
                    server -> podInLayer(server, mole.get(), 2),
                    WAIT_TICKS * 5,
                    "The Mole did not cross into layer 2",
                    stillOnce(
                            server -> findPod(server, mole.get())
                                    .filter(pod -> pod.getY() < FLOOR_Y - 1)
                                    .isPresent(),
                            "31-boring-through-the-crust"));
            ctx.getInput().releaseKey(options -> options.keySprint);
            ClientWait.until(ctx, "the client in layer 2", client -> TestLayers.clientIsIn(client, 2));
            say("10. Layer 2, the Old Workings. The first breach is crossed.");
            awaitServer(server -> directiveDone(server, "first_breach/breach_workings"));
            refuelWithCoal();
            showTransmission("32-layer-2-transmission");
            snap(HOLD_FRAMES);
            still("32-layer-2-the-old-workings");
        }

        /** A rail drift this long runs from u -7, inside the wreck site's scar, out along the site's axis {@code u}. */
        private static final int DRIFT_LENGTH = 40;
        /** Where the Mole is set in the drift, in {@code u}: the drift's open end is at -7, in the scar. */
        private static final double MOLE_AT_U = -10;
        /** Where the figure starts: the far end of the drift is lit by the lava behind it, so it starts where the drift is dark. */
        private static final int FIGURE_AT_U = -27;
        /** The figure walks about 2 blocks a second: the 17 blocks to the Mole take about 8 seconds, and the loop stops when it is this near. */
        private static final double FIGURE_NEAR_BLOCKS = 6;

        private static final int FIGURE_WALK_FRAMES_LIMIT = 200;

        private void lamplessFigure() {
            say("11. SHORTCUT: the Mole is carried to Prospector's Run, the floor of layer 2, to a rail drift cut"
                    + " beside a wreck site.");
            clearTransmission();
            StructureSite site =
                    onServer(server -> LayerStructures.prospector(TestLayers.level(server, StructureKind.WRECK.layer()))
                            .orElseThrow());
            Vec3 bay = at(site, 0, 0, 0);
            Vec3 figureStart = at(site, FIGURE_AT_U, 0, 0);
            Vec3 moleAt = at(site, MOLE_AT_U, 0, 0);
            onServer(server -> {
                ServerLevel level = TestLayers.level(server, 2);
                Vec3 far = at(site, -DRIFT_LENGTH - 3, 0, 3);
                Vec3 near = at(site, 7, 0, -3);
                for (int chunkX = Math.min((int) far.x, (int) near.x) >> 4;
                        chunkX <= Math.max((int) far.x, (int) near.x) >> 4;
                        chunkX++) {
                    for (int chunkZ = Math.min((int) far.z, (int) near.z) >> 4;
                            chunkZ <= Math.max((int) far.z, (int) near.z) >> 4;
                            chunkZ++) {
                        // force-ok: an evidence scenario has no GameTestHelper to release through; its world is
                        // discarded when the run ends
                        level.setChunkForced(chunkX, chunkZ, true);
                    }
                }
                return null;
            });
            // Forced chunks load, and tick their entities: the figure is not added to a chunk that is only loaded.
            awaitEntityTickingInLayer2(List.of(figureStart, bay, moleAt));
            awaitServer(server -> !wrecksAt(server, bay).isEmpty());
            prospector.set(onServer(server -> wrecksAt(server, bay).getFirst().getUUID()));
            LamplessFigure[] figure = {null};
            dismount();
            onServer(server -> {
                cutDrift(TestLayers.level(server, 2), site);
                return null;
            });
            Vec3 driftMiddle = at(site, -(DRIFT_LENGTH + 7) / 2.0, 0, 0);
            ClientWait.lightSettled(
                    ctx, two.server(), 2, (int) driftMiddle.x, (int) driftMiddle.z, (DRIFT_LENGTH - 7) / 2 + 2);
            onServer(server -> {
                ServerLevel level = TestLayers.level(server, 2);
                pod(server, mole.get())
                        .teleportTo(
                                level,
                                moleAt.x,
                                moleAt.y,
                                moleAt.z,
                                Set.of(),
                                yawToward(moleAt, figureStart),
                                0f,
                                true);
                return null;
            });
            standInLayer(2, at(site, MOLE_AT_U - 2.5, 0, 0), moleAt);
            ClientWait.until(
                    ctx,
                    "the drift's rail under the Mole on the client",
                    client -> TestLayers.clientIsIn(client, 2)
                            && ClientLight.clientLevel(client)
                                    .getBlockState(BlockPos.containing(moleAt))
                                    .is(Blocks.RAIL),
                    client -> "the block " + ClientLight.clientLevel(client).getBlockState(BlockPos.containing(moleAt))
                            + " in "
                            + ClientLight.clientLevel(client).dimension().identifier() + ", the chunk being "
                            + ClientLight.clientLevel(client)
                                    .getChunk(BlockPos.containing(moleAt))
                                    .getClass()
                                    .getSimpleName());
            board(mole.get());
            ClientWait.until(ctx, "no screen open", client -> client.gui.screen() == null);
            float towardFigure = yawToward(moleAt, figureStart);
            // From the pilot's own eyes: from behind, the Mole and its rider would stand in front of the drift.
            ctx.runOnClient(client -> {
                client.options.setCameraType(CameraType.FIRST_PERSON);
                ClientSession.player(client).setYRot(towardFigure);
                ClientSession.player(client).setXRot(6f);
            });
            // Arriving in Prospector's Run brings a transmission, and it is read before the figure comes.
            showTransmission("32a-transmission-in-prospectors-run");
            say("11. SHORTCUT: the figure is placed at the far end of the drift. It walks toward the Mole.");
            onServer(server -> {
                ServerLevel level = TestLayers.level(server, 2);
                LamplessFigure made = TestEntities.create(CreatureRegistry.LAMPLESS_FIGURE, level);
                made.setPos(figureStart);
                made.setHeading(site.alongZ() ? Direction.SOUTH : Direction.EAST);
                if (!level.addFreshEntity(made)) {
                    throw new AssertionError("the world did not take the figure at " + figureStart);
                }
                figure[0] = made;
                return null;
            });
            ctx.waitTicks(10);
            boolean shotWalk = false;
            for (int frames = 0;
                    frames < FIGURE_WALK_FRAMES_LIMIT
                            && !onServer(server -> figure[0]
                                            .position()
                                            .distanceTo(pod(server, mole.get()).position())
                                    < FIGURE_NEAR_BLOCKS);
                    frames++) {
                ctx.waitTicks(TICKS_PER_FRAME);
                capture();
                if (!shotWalk
                        && onServer(server -> figure[0]
                                        .position()
                                        .distanceTo(pod(server, mole.get()).position())
                                < 16)) {
                    still("33-the-lampless-figure-walks-out-of-the-dark");
                    shotWalk = true;
                }
            }
            if (!onServer(server ->
                    figure[0].position().distanceTo(pod(server, mole.get()).position()) < FIGURE_NEAR_BLOCKS)) {
                throw new AssertionError("the figure never came near the Mole: "
                        + onServer(server -> figure[0].position() + ", " + figure[0].tickCount + " ticks old, removed "
                                + figure[0].isRemoved() + ", Mole at "
                                + pod(server, mole.get()).position()));
            }
            say("11. It never attacks, and neither a light nor a person near it makes it fade. A dark pod with a"
                    + " pilot draws it: it grabs the hull and drains the tank until it is killed, by the drill or"
                    + " by hand. Here it is killed.");
            snap(3);
            still("34-the-figure-comes-to-the-mole");
            onServer(server -> {
                figure[0].kill(TestLayers.level(server, 2));
                return null;
            });
            for (int frames = 0; frames < 40 && !onServer(server -> figure[0].isRemoved()); frames++) {
                ctx.waitTicks(TICKS_PER_FRAME);
                capture();
            }
            snap(HOLD_FRAMES);
            still("35-the-figure-is-gone");
        }

        /** A 3 x 4 drift with a rail, from u -7 in the scar out {@link #DRIFT_LENGTH} blocks; shell sealed first. */
        private static void cutDrift(ServerLevel level, StructureSite site) {
            // The box that is cut: RoomCarver seals the shell round it, which is the floor, the ceiling, both walls and
            // the far end.
            BlockPos a = BlockPos.containing(at(site, -DRIFT_LENGTH, 0, -1));
            BlockPos b = BlockPos.containing(at(site, -7, 3, 1));
            RoomCarver.carve(level, a, b, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            BlockState rail = Blocks.RAIL
                    .defaultBlockState()
                    .setValue(
                            BlockStateProperties.RAIL_SHAPE,
                            site.alongZ() ? RailShape.NORTH_SOUTH : RailShape.EAST_WEST);
            for (int u = -DRIFT_LENGTH; u <= -7; u++) {
                for (int v = -1; v <= 1; v++) {
                    level.setBlock(BlockPos.containing(at(site, u, -1, v)), Blocks.COBBLESTONE.defaultBlockState(), 2);
                }
                level.setBlock(BlockPos.containing(at(site, u, 0, 0)), rail, 2);
            }
        }

        private void wreckSite() {
            say(
                    "12. Handbook chapter 9. The Mole drives on along the rails, into the site of PROSPECTOR-0002's wreck.");
            StructureSite site =
                    onServer(server -> LayerStructures.prospector(TestLayers.level(server, StructureKind.WRECK.layer()))
                            .orElseThrow());
            Vec3 bay = at(site, 0, 0, 0);
            Vec3 moleAt = at(site, MOLE_AT_U, 0, 0);
            ctx.runOnClient(client -> {
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                ClientSession.player(client).setYRot(yawToward(moleAt, bay));
            });
            // A pod drives along its own facing, not where its pilot looks.
            onServer(server -> {
                pod(server, mole.get()).setYRot(yawToward(moleAt, bay));
                return null;
            });
            ctx.waitTicks(10);
            ClientWait.until(
                    ctx,
                    "the player riding the Mole in layer 2",
                    client -> TestLayers.clientIsIn(client, 2)
                            && ClientSession.player(client).getVehicle() instanceof PodEntity);
            holdDriveKey(options -> options.keyUp);
            recordUntil(
                    server -> pod(server, mole.get()).position().distanceTo(bay) < 7,
                    WAIT_TICKS,
                    "The Mole did not drive into the wreck's site at " + bay + " from " + moleAt + " facing "
                            + yawToward(moleAt, bay),
                    () -> {});
            ctx.getInput().releaseKey(options -> options.keyUp);
            ctx.waitTicks(30);
            snap(HOLD_FRAMES);
            still("36-prospector-0002-wreck-ahead");
            awaitServer(server -> directiveDone(server, "company_property/find_prospector"));
            showTransmission("36a-transmission-at-the-wreck");

            // On foot to Ines's log on the table, with the lamp that still burns.
            dismount();
            say("12. On foot: Ines's log (Note N10) lies on the table, beside the lamp that still burns.");
            Vec3 table = at(site, 0, 1.03, 4);
            standInLayer(2, at(site, 0, 0, 2), table);
            ctx.waitTicks(40);
            snap(HOLD_FRAMES);
            still("37-note-n10-on-the-table");
            useKey();
            awaitServer(server -> Notes.foundFor(server, real(server).getUUID()).contains(Notes.id(10)));
            // The click opens the Note in the handbook; the player reads it and closes it before driving.
            ClientWait.screen(ctx, HandbookScreen.class);
            snap(HOLD_FRAMES);
            still("38-note-n10-found");
            ctx.setScreen(() -> null);

            // The tow cable: the pilot uses it on the wreck.
            say("13. The tow cable goes on the wreck. SHORTCUT: the cable is handed over, not crafted.");
            board(mole.get());
            refuelWithCoal();
            hookWreckWithTowCable();
            snap(HOLD_FRAMES);
            still("39-the-wreck-on-the-cable");
        }

        private static List<PodEntity> wrecksAt(MinecraftServer server, Vec3 bay) {
            return TestLayers.level(server, 2)
                    .getEntitiesOfClass(
                            PodEntity.class,
                            new AABB(BlockPos.containing(bay)).inflate(6),
                            pod -> pod.chassis().equals(Chassis.PROSPECTOR) && Wrecks.isWreck(pod));
        }

        private void towHome() {
            say("14. SHORTCUT: the climb home through three layers is skipped; the Mole and its tow are set at the"
                    + " colony's west edge. The last leg is driven.");
            Vec3 start = onServer(server -> towLane(server.overworld()));
            onServer(server -> {
                PodEntity tower = pod(server, mole.get());
                PodEntity towed = pod(server, prospector.get());
                ServerLevel overworld = server.overworld();
                overworld.getChunk(
                        BlockPos.containing(start).getX() >> 4,
                        BlockPos.containing(start).getZ() >> 4,
                        ChunkStatus.FULL);
                Entity arrived = tower.teleport(
                        new TeleportTransition(overworld, start, Vec3.ZERO, -90f, 0f, TeleportTransition.DO_NOTHING));
                if (arrived == null) {
                    throw new AssertionError("the Mole could not be set at the colony's edge");
                }
                Entity wreck = towed.teleport(new TeleportTransition(
                        overworld, start.add(-3, 0, 0), Vec3.ZERO, -90f, 0f, TeleportTransition.DO_NOTHING));
                if (wreck == null) {
                    throw new AssertionError("the wreck could not be set at the colony's edge");
                }
                return null;
            });
            ClientWait.until(
                    ctx,
                    "the player riding a pod in the overworld with no screen open",
                    client -> ClientLight.clientLevel(client).dimension().equals(Level.OVERWORLD)
                            && ClientSession.player(client).getVehicle() instanceof PodEntity
                            && client.gui.screen() == null);
            ctx.runOnClient(client -> {
                ClientSession.player(client).setYRot(-90f);
                ClientSession.player(client).setXRot(10f);
            });
            ctx.waitTicks(60);
            say("14. Towing the wreck home along the ground, with the real drive keys.");
            snap(HOLD_FRAMES);
            still("40-towing-at-the-edge-of-the-colony");
            holdDriveKey(options -> options.keyUp);
            recordUntil(
                    server -> directiveDone(server, "company_property/tow_prospector"),
                    WAIT_TICKS * 3,
                    "The Mole did not tow the wreck onto the pad",
                    () -> {});
            ctx.getInput().releaseKey(options -> options.keyUp);
            snap(HOLD_FRAMES);
            still("41-the-wreck-towed-home");
        }

        /**
         * Where the Mole is set to tow the wreck east onto the pad: on the plain {@link #TOW_RUN_BLOCKS} west of the pad's edge, in a row (nearest the hangar's
         * row first) whose ground is as level as the pad and clear of buildings from there to just inside the pad's edge.
         */
        private Vec3 towLane(ServerLevel level) {
            BlockPos center = site.colony().center();
            int edge = ColonyTuning.DEFAULT.padSize() / 2;
            int fromX = center.getX() - edge - TOW_RUN_BLOCKS;
            int toX = center.getX() - edge + TOW_INTO_PAD_BLOCKS;
            int hangarZ = TestColony.anchor(site.colony(), ColonyAnchor.HANGAR).getZ();
            int ground = (int) site.pad().y;
            for (int away = 0; away < edge; away++) {
                for (int z : new int[] {hangarZ + away, hangarZ - away}) {
                    boolean clear = true;
                    for (int x = fromX - 4; x <= toX + 1 && clear; x++) {
                        level.getChunk(x >> 4, z >> 4, ChunkStatus.FULL);
                        level.getChunk(x >> 4, (z - 2) >> 4, ChunkStatus.FULL);
                        for (int dz = -2; dz <= 1 && clear; dz++) {
                            clear = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z + dz) == ground;
                        }
                    }
                    if (clear) {
                        return new Vec3(fromX, ground, z);
                    }
                }
            }
            throw new AssertionError("no level, clear row from x " + fromX + " to " + toX + " (ground " + ground
                    + ") within " + edge + " blocks of the hangar's row " + hangarZ);
        }

        /**
         * Chapter 7's lava loop (#1667): the hopper fitted, a slag brick made at the real processor, and one
         * brick lined with the real lining key. The chapter has listed these three steps since #1820; the slice
         * did none of them, so the chapter never closed (#1887).
         */
        private void lavaLoop() {
            say("15. Chapter 7, the lava loop. SHORTCUT: a spoil hopper unit is handed over and used on the Mole, and"
                    + " its bay gets the spoil a bore would keep. The real processor makes slag brick. The step counts"
                    + " any lined brick, lava or not: the pilot lines one with the real key.");
            int bricks = 2;
            onServer(server -> {
                ServerPlayer real = real(server);
                PodEntity fitting = pod(server, mole.get());
                fitUnit(real, fitting, new ItemStack(PartUnits.unit(ComponentTrack.SPOIL_HOPPER)), "spoil hopper unit");
                PodLining.modify(fitting, state -> state.withSpoil(bricks * PodLiningTuning.DEFAULT.spoilPerBrick()));
                return null;
            });
            awaitServer(server -> directiveDone(server, "staying_safe/fit_hopper"));
            BlockPos processor = TestColony.anchor(site.colony(), ColonyAnchor.ORE_PROCESSOR);
            openTerminal(TestColony.beforeProcessor(site.colony()), processor, OreProcessorScreen.class);
            OreProcessorScreen screen =
                    ctx.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            recordUntilTyped(screen.typewriter()::done, 45);
            click("MAKE SLAG BRICK");
            awaitServer(server -> directiveDone(server, "staying_safe/fuse_brick"));
            snap(HOLD_FRAMES);
            still("43a-slag-brick-made");
            ctx.setScreen(() -> null);
            board(mole.get());
            awaitServer(server -> PodLining.of(pod(server, mole.get())).bricks() == bricks);
            ctx.getInput().pressKey(LiningKeys.LINE);
            awaitServer(server -> PodLining.of(pod(server, mole.get())).used() > 0);
            // One brick shows the step; a second press stops the ring before it runs the rack dry.
            if (onServer(server -> PodLining.working(pod(server, mole.get())))) {
                ctx.getInput().pressKey(LiningKeys.LINE);
            }
            awaitServer(server ->
                    directiveDone(server, "staying_safe/line_slab") && !PodLining.working(pod(server, mole.get())));
            snap(HOLD_FRAMES);
            still("43b-one-brick-lined");
            dismount();
        }

        private void repairHullAndRestore() {
            say("15. Handbook chapter 7. The crust cost the Mole hull. SHORTCUT: the Mole is moved by hand to the"
                    + " repair station.");
            BlockPos station = TestColony.anchor(site.colony(), ColonyAnchor.REPAIR_STATION);
            freeWreckFromTowCable();
            dismount();
            onServer(server -> {
                PodEntity tower = pod(server, mole.get());
                if (tower.hull() >= tower.maxHull()) {
                    throw new AssertionError("the Mole should have lost hull on the crust, it has " + tower.hull());
                }
                Vec3 beside = TestColony.apronPark(site.colony());
                tower.teleportTo(server.overworld(), beside.x, beside.y, beside.z, Set.of(), 0f, 0f, true);
                return null;
            });
            openTerminal(
                    TestColony.apronMouthBeside(site.colony(), ColonyAnchor.REPAIR_STATION),
                    station,
                    RepairStationScreen.class);
            snap(HOLD_FRAMES);
            still("42-repair-station");
            click("REPAIR ALL");
            awaitServer(server -> directiveDone(server, "staying_safe/repair_hull"));
            snap(HOLD_FRAMES);
            still("43-hull-repaired");
            ctx.setScreen(() -> null);
            lavaLoop();
            awaitServer(server -> chapterDone(server, "staying_safe") && chapterDone(server, "first_breach"));
            readHandbook("staying_safe", "44-handbook-chapter-7-staying-safe");
            readHandbook("first_breach", "45-handbook-chapter-8-first-breach");

            say(
                    "16. The wreck is in reach of the hangar console. SHORTCUT: $2,500 and the bay locker's 1 Einsteinium are"
                            + " granted. The console restores PROSPECTOR-0002.");
            onServer(server -> {
                Charters.deposit(server, charter.get(), 2_500);
                stash(real(server), OreRegistry.stack(OreType.EINSTEINIUM));
                return null;
            });
            BlockPos console = onServer(server -> HangarConsole.find(server).orElseThrow());
            openTerminal(Vec3.atBottomCenterOf(console.west(2)), console, HangarScreen.class);
            snap(HOLD_FRAMES);
            still("46-hangar-console-with-a-wreck-in-reach");
            clickStartingWith("RESTORE WRECK");
            awaitServer(server -> directiveDone(server, "company_property/restore_prospector"));
            snap(HOLD_FRAMES);
            still("47-prospector-restored");
            ctx.setScreen(() -> null);
            String serial = onServer(server -> PodComponents.registration(pod(server, prospector.get()))
                    .orElseThrow()
                    .serial());
            say("16. The wreck is registered to the charter and keeps its own number: it is " + serial
                    + " still, and its name tag says so.");
            if (!serial.equals("PROSPECTOR-0002")) {
                throw new AssertionError("the restored wreck should keep PROSPECTOR-0002, it is " + serial);
            }
            showTransmission("48-t17-transmission");
            Vec3 wreckAt = onServer(server -> pod(server, prospector.get()).position());
            // The hangar's walls are in the way at ground level, so the camera hovers over them.
            onServer(server -> {
                ServerPlayer real = real(server);
                real.getAbilities().mayfly = true;
                real.getAbilities().flying = true;
                real.onUpdateAbilities();
                return null;
            });
            stand(wreckAt.add(-2, 7, 3), wreckAt.add(0, 1, 0));
            ctx.waitTicks(30);
            snap(HOLD_FRAMES);
            still("49-the-restored-prospector");
            onServer(server -> {
                ServerPlayer real = real(server);
                real.getAbilities().flying = false;
                real.getAbilities().mayfly = false;
                real.onUpdateAbilities();
                return null;
            });
        }

        private void workOrder() {
            say("17. The Founder's hands. SHORTCUT: 10 Bronzium is granted, 4 to the player and 6 to the crewmate,"
                    + " as if mined elsewhere.");
            onServer(server -> {
                for (int i = 0; i < 4; i++) {
                    stash(real(server), OreRegistry.stack(OreType.BRONZIUM));
                }
                for (int i = 0; i < 6; i++) {
                    two.mock().player().getInventory().add(OreRegistry.stack(OreType.BRONZIUM));
                }
                return null;
            });
            BlockPos processor = TestColony.anchor(site.colony(), ColonyAnchor.ORE_PROCESSOR);
            Vec3 viewpoint = TestColony.beforeProcessor(site.colony());
            stand(viewpoint, Vec3.atCenterOf(processor));
            ctx.waitTicks(30);
            useKey();
            ClientWait.screen(ctx, OreProcessorScreen.class);
            OreProcessorScreen screen =
                    ctx.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            recordUntilTyped(screen.typewriter()::done, 45);
            snap(HOLD_FRAMES);
            still("50-the-work-order-on-the-processor");
            click("DELIVER BRONZIUM");
            ClientWait.until(
                    ctx,
                    "the last order line starting 4 / 10",
                    client -> screen.orderLines().getLast().startsWith("4 / 10"),
                    client -> "the order lines " + screen.orderLines());
            snap(HOLD_FRAMES);
            still("51-four-handed-in-by-the-player");
            ctx.setScreen(() -> null);
            say("17. The mock crewmate hands in the other six, on the same charter.");
            onServer(server -> {
                ServerPlayer mock = two.mock().player();
                two.mock().teleportTo(server.overworld(), TestColony.beforeProcessor(site.colony()), 180f, 0f);
                CompoundTag args = new CompoundTag();
                args.putString(
                        WorkOrders.ORDER_KEY, WorkOrder.FOUNDERS_HANDS.id().toString());
                Terminals.act(mock, processor, WorkOrders.DELIVER, args).ifPresent(refusal -> {
                    throw new AssertionError("the crewmate's delivery was refused: " + refusal);
                });
                two.mock().teleportTo(server.overworld(), pad(11, 6), 90f, 0f);
                return null;
            });
            snap(HOLD_FRAMES);
            // The screen of the player who did not hand in does not change, so it is opened again.
            stand(viewpoint, Vec3.atCenterOf(processor));
            ctx.waitTicks(20);
            useKey();
            ClientWait.screen(ctx, OreProcessorScreen.class);
            OreProcessorScreen done =
                    ctx.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            ClientWait.until(
                    ctx,
                    "the last order line ending DONE",
                    client -> done.orderLines().getLast().endsWith("DONE"),
                    client -> "the order lines " + done.orderLines());
            recordUntilTyped(done.typewriter()::done, 45);
            snap(HOLD_FRAMES);
            still("52-work-order-done");
            ctx.setScreen(() -> null);
            BlockPos statue = TestColony.anchor(site.colony(), ColonyAnchor.STATUE);
            // The anchor is the block the Host stands in, over his 5-block plinth: his feet are 5 blocks above
            // the square.
            stand(
                    Vec3.atBottomCenterOf(statue.below(5)).add(0, 1, 12),
                    Vec3.atCenterOf(statue).add(0, 5, 0));
            ctx.waitTicks(60);
            snap(HOLD_FRAMES);
            still("53-the-founders-hands-restored");
        }

        private void theOldWorkingsFloor() {
            say("18. Handbook chapter 9. Both crew board the restored Prospector. SHORTCUT: it is carried to the"
                    + " floor of the Old Workings.");
            StructureSite site =
                    onServer(server -> LayerStructures.prospector(TestLayers.level(server, StructureKind.WRECK.layer()))
                            .orElseThrow());
            Vec3 park = at(site, -4.5, 0, 3.5);
            Vec3 prospectorHere =
                    onServer(server -> pod(server, prospector.get()).position());
            stand(prospectorHere.add(-4, 0, 0), prospectorHere.add(0, 1.2, 0));
            ctx.waitTicks(20);
            board(prospector.get());
            onServer(server -> {
                ServerPlayer mock = two.mock().player();
                // arrived-ok: three blocks from the Prospector the real player sits in, in chunks its ticket holds
                two.mock().teleportTo(server.overworld(), prospectorHere.add(0, 0, 3), 0f, 0f);
                if (!mock.startRiding(pod(server, prospector.get()))) {
                    throw new AssertionError("the crewmate could not take the navigator's seat");
                }
                return null;
            });
            ctx.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
            ctx.waitTicks(20);
            snap(HOLD_FRAMES);
            still("54-two-crew-in-the-prospector");
            onServer(server -> {
                ServerLevel level = TestLayers.level(server, 2);
                PodEntity pod = pod(server, prospector.get());
                Entity arrived = pod.teleport(
                        new TeleportTransition(level, park, Vec3.ZERO, 0f, 0f, TeleportTransition.DO_NOTHING));
                if (arrived == null) {
                    throw new AssertionError("the Prospector could not be carried to the Old Workings");
                }
                return null;
            });
            ClientWait.until(
                    ctx,
                    "the player riding a pod in layer 2",
                    client -> TestLayers.clientIsIn(client, 2)
                            && ClientSession.player(client).getVehicle() instanceof PodEntity);
            awaitServer(server -> directiveDone(server, "company_property/reach_workings_floor"));
            ctx.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            ctx.waitTicks(60);
            snap(HOLD_FRAMES);
            still("55-the-prospector-on-the-floor-of-the-old-workings");
            awaitServer(server -> chapterDone(server, "company_property"));
            readHandbook("company_property", "56-handbook-chapter-9-company-property");

            onServer(server -> {
                M2SliceEndState.require(server, charter.get(), pod(server, prospector.get()));
                return null;
            });
            say("End of the slice. All nine chapters are done, the Prospector is restored and the Founder's hands"
                    + " are back.");
            snap(HOLD_FRAMES);
            still("57-end-state");
        }

        // ---------------------------------------------------------------- directive state

        private boolean directiveDone(MinecraftServer server, String path) {
            return HandbookProgress.completedFor(server, real(server).getUUID())
                    .contains(Identifier.fromNamespaceAndPath("deepcharter", "handbook/" + path));
        }

        private boolean chapterDone(MinecraftServer server, String chapter) {
            Set<Identifier> done =
                    HandbookProgress.completedFor(server, real(server).getUUID());
            return HandbookChapters.all(server.registryAccess()).stream()
                    .filter(entry -> entry.key().identifier().getPath().equals(chapter))
                    .flatMap(entry -> entry.value().directives().stream())
                    .allMatch(entry -> done.contains(entry.id()));
        }

        // ---------------------------------------------------------------- UI helpers

        private void repairTerminal(
                TerminalType type, ColonyAnchor anchor, Class<? extends Screen> online, String name) {
            BlockPos pos = TestColony.anchor(site.colony(), anchor);
            // Two blocks out from the side the terminal faces, its screen in view (the apron's three face it, #1435).
            Direction facing = onServer(
                    server -> server.overworld().getBlockState(pos).getValue(BlockStateProperties.HORIZONTAL_FACING));
            openTerminal(
                    Vec3.atBottomCenterOf(pos).add(facing.getStepX() * 2, 0, facing.getStepZ() * 2),
                    pos,
                    RepairScreen.class);
            snap(HOLD_FRAMES);
            insertParts(type.parts());
            ClientWait.screen(ctx, online);
            snap(HOLD_FRAMES);
            still(name);
            ctx.setScreen(() -> null);
        }

        /** Shift-clicks each of {@code parts} from the inventory into its slot of the open repair screen. */
        private void insertParts(List<Item> parts) {
            RepairScreen screen = ctx.computeOnClient(client -> ClientSession.screen(client, RepairScreen.class));
            for (Item part : parts) {
                Slot held = ctx.computeOnClient(client -> SlotClicks.inventorySlot(screen.getMenu(), part));
                SlotClicks.shiftClick(ctx, screen, held);
                ctx.waitTicks(8);
                snap(2);
            }
        }

        /** Opens the handbook at the chapter's directives, takes a still, and closes it. */
        private void readHandbook(String chapter, String still) {
            ctx.waitTicks(20);
            // The test pack adds a sample chapter that is never finished, which would classify every real chapter
            // after it.
            // So the screen is built as HandbookScreen.open builds it, from the shipped chapters only and the progress
            // the server synced.
            List<HandbookPage> pages = ctx.computeOnClient(ShippedHandbook::pages);
            ctx.setScreen(() -> new HandbookScreen(pages, id -> true, id -> {}, List.of()));
            ClientWait.screen(ctx, HandbookScreen.class);
            HandbookScreen screen = ctx.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
            int page = ctx.computeOnClient(client -> {
                for (int index = 0; index < pages.size(); index++) {
                    if (pages.get(index) instanceof HandbookPage.Chapter found
                            && found.id().getPath().equals(chapter)) {
                        return index;
                    }
                }
                throw new AssertionError("the handbook has no page for chapter " + chapter);
            });
            ctx.runOnClient(client -> screen.goTo(page));
            ctx.waitTicks(HandbookScreenTuning.current().flipTicks());
            snap(HOLD_FRAMES);
            still(still);
            ctx.setScreen(() -> null);
        }

        /** If a transmission is coming, records it from the first letter until it is typed out. */
        private void showTransmission(String still) {
            boolean appeared = false;
            for (int waited = 0; waited < 90 && !appeared; waited += TICKS_PER_FRAME) {
                appeared = ctx.computeOnClient(
                        client -> TransmissionOverlay.transmission().isPresent());
                if (!appeared) {
                    ctx.waitTicks(TICKS_PER_FRAME);
                }
            }
            if (!appeared) {
                return;
            }
            for (int waited = 0;
                    waited < WAIT_TICKS && !ctx.computeOnClient(client -> TransmissionOverlay.typed());
                    waited += TICKS_PER_FRAME) {
                ctx.waitTicks(TICKS_PER_FRAME);
                capture();
            }
            snap(HOLD_FRAMES);
            shoot(still);
            clearTransmission();
        }

        /** Records until no transmission is on screen, so that a still never has one over the view. */
        private void clearTransmission() {
            for (int waited = 0;
                    waited < WAIT_TICKS * 2
                            && ctx.computeOnClient(
                                    client -> TransmissionOverlay.transmission().isPresent());
                    waited += TICKS_PER_FRAME) {
                ctx.waitTicks(TICKS_PER_FRAME);
                capture();
            }
        }

        /** Stands at {@code feet} facing the terminal, uses it, and waits for the screen. */
        private void openTerminal(Vec3 feet, BlockPos terminal, Class<? extends Screen> screen) {
            stand(feet, Vec3.atCenterOf(terminal));
            ctx.waitTicks(30);
            useKey();
            ClientWait.screen(ctx, screen);
        }

        /** The pilot gets out, hooks the wreck behind the Mole with the cable on foot, and boards again. */
        private void hookWreckWithTowCable() {
            onFoot(server -> {
                ServerPlayer real = real(server);
                UseEntity.on(real, real.level(), InteractionHand.MAIN_HAND, pod(server, mole.get()));
                InteractionResult result =
                        UseEntity.on(real, real.level(), InteractionHand.MAIN_HAND, pod(server, prospector.get()));
                if (!result.consumesAction()) {
                    throw new AssertionError("the tow cable was not fitted: " + result);
                }
            });
        }

        /** The pilot gets out, takes the cable off the wreck on foot, and boards again. */
        private void freeWreckFromTowCable() {
            onFoot(server -> {
                ServerPlayer real = real(server);
                InteractionResult result =
                        UseEntity.on(real, real.level(), InteractionHand.MAIN_HAND, pod(server, prospector.get()));
                if (!result.consumesAction()) {
                    throw new AssertionError("the tow cable was not removed: " + result);
                }
            });
        }

        /**
         * The tow cable does nothing from a seat (#1605): the pilot steps out for {@code use}, holding it, and sits
         * down again.
         */
        private void onFoot(Consumer<MinecraftServer> use) {
            onServer(server -> {
                ServerPlayer real = real(server);
                Entity seat = real.getVehicle();
                real.stopRiding();
                real.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
                use.accept(server);
                real.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                if (seat != null && !real.startRiding(seat)) {
                    throw new AssertionError("the pilot could not board again after hooking the cable");
                }
                return null;
            });
        }

        private void click(String label) {
            ctx.clickScreenButton(label);
        }

        private void clickStartingWith(String prefix) {
            String label = ctx.computeOnClient(client -> ClientSession.screen(client, Screen.class).children().stream()
                    .filter(CrtButton.class::isInstance)
                    .map(child -> ((CrtButton) child).getMessage().getString())
                    .filter(text -> text.startsWith(prefix))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no button starts with " + prefix)));
            ctx.clickScreenButton(label);
        }

        /** Holds a drive or fly key once no screen is open: an open screen eats the key, and the beat stalls. */
        private void holdDriveKey(Function<Options, KeyMapping> key) {
            ClientWait.until(ctx, "no screen open before holding a drive key", client -> client.gui.screen() == null);
            ctx.getInput().holdKey(key);
        }

        private void useKey() {
            ctx.getInput().pressKey(options -> options.keyUse);
        }

        // ---------------------------------------------------------------- recording

        private void say(String text) {
            caption = Component.literal(text)
                    .withStyle(text.contains("SHORTCUT") ? ChatFormatting.GOLD : ChatFormatting.WHITE);
        }

        /** One frame of the recording. The caption is drawn by {@link #registerCaptions}. */
        private void capture() {
            ctx.runOnClient(client -> client.gui.toastManager().clear());
            frame(ctx);
            captured++;
        }

        private void snap(int frames) {
            for (int i = 0; i < frames; i++) {
                ctx.waitTicks(TICKS_PER_FRAME);
                capture();
            }
        }

        private void still(String name) {
            clearTransmission();
            shoot(name);
        }

        private void shoot(String name) {
            ctx.waitTicks(1);
            System.out.println("M2SLICE-FRAME " + captured + " beat " + beat + " " + name);
            screenshot(ctx, name);
        }

        /** Records frames until the typewriter has typed everything out, or {@code maxFrames} have passed. */
        private void recordUntilTyped(BooleanSupplier done, int maxFrames) {
            for (int i = 0; i < maxFrames && !done.getAsBoolean(); i++) {
                ctx.waitTicks(TICKS_PER_FRAME);
                capture();
            }
        }

        /** Records frames until the server reaches {@code reached}, running {@code eachFrame} after each; fails after {@code maxTicks}. */
        private void recordUntil(Predicate<MinecraftServer> reached, int maxTicks, String failure, Runnable eachFrame) {
            int ticks = 0;
            while (!onServer(reached::test)) {
                ctx.waitTicks(TICKS_PER_FRAME);
                capture();
                eachFrame.run();
                if ((ticks += TICKS_PER_FRAME) > maxTicks) {
                    throw new AssertionError(failure + " within " + ticks + " ticks, the Mole being "
                            + onServer(server -> describe(findPod(server, mole.get()))) + ", the client having "
                            + ctx.computeOnClient(ClientWait::describe) + ", its chunk "
                            + ctx.computeOnClient(client -> client.level == null || client.player == null
                                    ? "unknown"
                                    : "loaded "
                                            + client.level.hasChunk(
                                                    client.player
                                                            .chunkPosition()
                                                            .x(),
                                                    client.player
                                                            .chunkPosition()
                                                            .z()))
                            + ", held chunks " + LightSync.heldChunks());
                }
            }
        }

        private static String describe(Optional<PodEntity> found) {
            return found.map(pod -> "at " + pod.position() + " in "
                            + pod.level().dimension().identifier() + ", fuel " + pod.fuel() + ", on ground "
                            + pod.onGround() + ", drilling " + pod.drilling() + ", over "
                            + pod.level()
                                    .getBlockState(pod.blockPosition().below())
                                    .getBlock()
                            + ", its chunk sendable "
                            + (((ServerLevel) pod.level())
                                            .getChunkSource()
                                            .chunkMap
                                            .getChunkToSend(pod.chunkPosition().pack())
                                    != null)
                            + " and tracked by "
                            + ((ServerLevel) pod.level())
                                    .players().stream()
                                            .filter(player -> player.getChunkTrackingView()
                                                    .contains(pod.chunkPosition()))
                                            .count()
                            + " players")
                    .orElse("in no level");
        }

        /** Takes {@code name} the first time the server reaches {@code when}. */
        private Runnable stillOnce(Predicate<MinecraftServer> when, String name) {
            boolean[] shot = {false};
            return () -> {
                if (!shot[0] && onServer(when::test)) {
                    still(name);
                    shot[0] = true;
                }
            };
        }

        // ---------------------------------------------------------------- world helpers

        /** A point {@code dx} east and {@code dz} south of the pad's centre, at the height a player stands on the pad. */
        private Vec3 pad(double dx, double dz) {
            return site.pad().add(dx, 0, dz);
        }

        private <T extends @Nullable Object> T onServer(Function<MinecraftServer, T> action) {
            return two.server().computeOnServer(action::apply);
        }

        private void awaitServer(java.util.function.Predicate<MinecraftServer> condition) {
            for (int tick = 0; tick < WAIT_TICKS * 3; tick++) {
                if (onServer(condition::test)) {
                    return;
                }
                ctx.waitTicks(1);
            }
            throw new AssertionError("the server did not reach the awaited state within " + WAIT_TICKS * 3
                    + " ticks (beat " + beat + ")");
        }

        /** Waits on the wall clock, not on ticks (the client and server tick unthrottled), and names the first layer 2 chunk that is not ticking entities. */
        private void awaitEntityTickingInLayer2(List<Vec3> positions) {
            FarChunks.Deadline deadline = FarChunks.deadline();
            while (true) {
                Vec3 waiting = onServer(server -> {
                    ServerLevel level = TestLayers.level(server, 2);
                    return positions.stream()
                            .filter(at -> !level.isPositionEntityTicking(BlockPos.containing(at)))
                            .findFirst()
                            .orElse(null);
                });
                if (waiting == null) {
                    return;
                }
                if (deadline.expired()) {
                    throw new AssertionError(
                            "chunk " + chunkOf(BlockPos.containing(waiting)) + " in layer 2 of the campaign level"
                                    + " was not entity-ticking after " + FarChunks.WAIT_SECONDS
                                    + " s (beat " + beat + ")");
                }
                ctx.waitTicks(1);
            }
        }

        private static ChunkPos chunkOf(BlockPos pos) {
            return new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
        }

        private ServerPlayer real(MinecraftServer server) {
            return server.getPlayerList().getPlayers().stream()
                    .filter(player -> player != two.mock().player())
                    .findFirst()
                    .orElseThrow();
        }

        private static void command(MinecraftServer server, String command) {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
        }

        private static PodEntity pod(MinecraftServer server, UUID id) {
            return findPod(server, id)
                    .orElseThrow(() -> new AssertionError("pod " + id + " is not loaded in any level"));
        }

        /** The pod, wherever it is. Empty for the tick or two in which a crossing has taken it out of one level and not yet put it in the next. */
        private static Optional<PodEntity> findPod(MinecraftServer server, UUID id) {
            for (ServerLevel level : server.getAllLevels()) {
                if (level.getEntity(id) instanceof PodEntity pod) {
                    return Optional.of(pod);
                }
            }
            return Optional.empty();
        }

        private static boolean podInLayer(MinecraftServer server, UUID id, int layer) {
            return findPod(server, id)
                    .filter(pod -> TestLayers.isIn(pod, layer))
                    .isPresent();
        }

        private static boolean podIn(
                MinecraftServer server, UUID id, net.minecraft.resources.ResourceKey<Level> dimension) {
            return findPod(server, id)
                    .filter(pod -> pod.level().dimension().equals(dimension))
                    .isPresent();
        }

        private static void expectNoRefusal(Optional<? extends Object> refusal, String what) {
            refusal.ifPresent(found -> {
                throw new AssertionError(what + " was refused: " + found);
            });
        }

        /** Puts an item in the main inventory, keeping the hotbar free: the hand stays empty for the use key. */
        private static void stash(ServerPlayer player, ItemStack stack) {
            Inventory inventory = player.getInventory();
            for (int slot = 9; slot < 36; slot++) {
                if (inventory.getItem(slot).isEmpty()) {
                    inventory.setItem(slot, stack);
                    return;
                }
            }
            throw new AssertionError("the main inventory is full");
        }

        /** Moves {@code unit} to the hand for the use on the pod, and what the hand held comes back. */
        private static void fitUnit(ServerPlayer real, PodEntity pod, ItemStack unit, String what) {
            ItemStack held = real.getItemInHand(InteractionHand.MAIN_HAND);
            real.setItemInHand(InteractionHand.MAIN_HAND, unit);
            InteractionResult used = UseEntity.on(real, pod.level(), InteractionHand.MAIN_HAND, pod);
            real.setItemInHand(InteractionHand.MAIN_HAND, held);
            if (!used.consumesAction()) {
                throw new AssertionError("the " + what + " should fit the Mole");
            }
        }

        /** Stands the real player on the overworld at {@code feet}, looking at {@code target}. */
        private void stand(Vec3 feet, Vec3 target) {
            standInLayer(0, feet, target);
        }

        private void standInLayer(int layer, Vec3 feet, Vec3 target) {
            Aim aim = Aim.from(feet.add(0, 1.62, 0), target);
            onServer(server -> {
                ServerPlayer real = real(server);
                real.teleportTo(
                        TestLayers.level(server, layer),
                        feet.x,
                        feet.y,
                        feet.z,
                        Set.of(),
                        aim.yaw(),
                        aim.pitch(),
                        true);
                return null;
            });
            ClientWait.until(
                    ctx,
                    "the player at the feet in layer " + layer,
                    client -> TestLayers.clientIsIn(client, layer)
                            && ClientSession.player(client).distanceToSqr(feet) < 1.0);
            ClientWait.arrived(ctx, two.server());
            ctx.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            ctx.waitTicks(4);
        }

        private void dismount() {
            onServer(server -> {
                real(server).stopRiding();
                return null;
            });
            ClientWait.until(
                    ctx,
                    "the player out of the pod",
                    client -> ClientSession.player(client).getVehicle() == null);
            ctx.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        }

        /** Seats the real player in the pod, as a right-click would. */
        private void board(UUID pod) {
            onServer(server -> {
                if (!real(server).startRiding(pod(server, pod))) {
                    throw new AssertionError("the player could not board " + pod);
                }
                return null;
            });
            ClientWait.until(
                    ctx,
                    "the player riding a pod",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            ctx.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        }

        /**
         * Coal on the pod refuels it, as it does in the game: the pilot uses coal on the pod they ride. SHORTCUT: the coal is handed over,
         * not mined, and the run burns more fuel than a player would, because it waits on screens with the engine idling.
         */
        private void refuelWithCoal() {
            onServer(server -> {
                ServerPlayer real = real(server);
                PodEntity pod = TestEntities.vehicle(real, PodEntity.class);
                for (int coal = 0; coal < 6 && pod.fuel() < 90f; coal++) {
                    real.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COAL));
                    UseEntity.on(real, real.level(), InteractionHand.MAIN_HAND, pod);
                }
                real.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                return null;
            });
        }

        private static float yawToward(Vec3 from, Vec3 to) {
            return Aim.from(from, to).yaw();
        }

        /** The room in the Deep Claim: crust, a row of stone with ore in it, an airy room, lamps and ore in the walls. */
        private static void buildRoom(ServerLevel level) {
            RoomCarver.carve(
                    level,
                    X - ROOM_WEST,
                    X + ROOM_EAST,
                    TestLayers.band(level, 1).minY(),
                    TestLayers.band(level, 1).minY() + LayerTuning.DEFAULT.crustThickness() - 1,
                    Z - ROOM_RADIUS_Z,
                    Z + ROOM_RADIUS_Z,
                    LayerBlocks.BREACH_CRUST);
            RoomCarver.carvePocketBelow(level, 1, X - ROOM_WEST, X + ROOM_EAST, Z - ROOM_RADIUS_Z, Z + ROOM_RADIUS_Z);
            // The wall ores sit in this stone shell, so it is carved sealed as well: lava must not be one block
            // behind them.
            RoomCarver.carve(
                    level,
                    X - ROOM_WEST - 1,
                    X + ROOM_EAST + 1,
                    FLOOR_Y - 1,
                    FLOOR_Y + 10,
                    Z - ROOM_RADIUS_Z - 1,
                    Z + ROOM_RADIUS_Z + 1,
                    Blocks.STONE);
            box(level, FLOOR_Y - 1, FLOOR_Y - 1, Blocks.STONE);
            RoomCarver.carve(
                    level,
                    new BlockPos(X - ROOM_WEST, FLOOR_Y, Z - ROOM_RADIUS_Z),
                    new BlockPos(X + ROOM_EAST, FLOOR_Y + 9, Z + ROOM_RADIUS_Z),
                    Blocks.AIR.defaultBlockState(),
                    Block.UPDATE_ALL);
            for (int x = X - 3; x <= X + 11; x += 4) {
                level.setBlock(new BlockPos(x, FLOOR_Y + 3, Z + 4), Blocks.GLOWSTONE.defaultBlockState(), 3);
                level.setBlock(new BlockPos(x, FLOOR_Y + 3, Z - 4), Blocks.GLOWSTONE.defaultBlockState(), 3);
            }
            // Ore under the Mole (it is drilled and collected) and in the walls (the scanner sees it).
            level.setBlock(
                    new BlockPos(X, FLOOR_Y - 1, Z),
                    OreBlocks.of(OreType.GOLDIUM).defaultBlockState(),
                    3);
            level.setBlock(
                    new BlockPos(X + 6, FLOOR_Y + 1, Z + ROOM_RADIUS_Z + 1),
                    OreBlocks.of(OreType.PLATINIUM).defaultBlockState(),
                    3);
            level.setBlock(
                    new BlockPos(X + 9, FLOOR_Y, Z - ROOM_RADIUS_Z - 1),
                    OreBlocks.of(OreType.SILVERIUM).defaultBlockState(),
                    3);
            level.setBlock(
                    new BlockPos(X + ROOM_EAST + 1, FLOOR_Y + 1, Z),
                    OreBlocks.of(OreType.IRONIUM).defaultBlockState(),
                    3);
        }

        private static void box(ServerLevel level, int yFrom, int yTo, Block block) {
            for (int x = X - ROOM_WEST; x <= X + ROOM_EAST; x++) {
                for (int y = yFrom; y <= yTo; y++) {
                    for (int z = Z - ROOM_RADIUS_Z; z <= Z + ROOM_RADIUS_Z; z++) {
                        level.setBlock(new BlockPos(x, y, z), block.defaultBlockState(), 3);
                    }
                }
            }
        }
    }
}
