package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

/**
 * Evidence scenario "spare-fuel" for #2254: the chat line that comes with a first Mole, with a pack that has room and
 * one that is full; the readout's line while drilling on a low tank, at the default and the narrowest GUI; the pod
 * screen; and a stranded pod whose pilot carries the fuel.
 */
public class SpareFuelScenario extends EvidenceScenario {
    /** Ticks to wait for the hangar to issue the Mole. */
    private static final int ISSUE_TICKS = 600;

    private static final int DRILL_FRAMES = 20;
    private static final int TICKS_PER_FRAME = 4;
    /** A window the narrowest GUI, 320 x 240, comes out of at scale 2. */
    private static final int NARROW_WINDOW_WIDTH = 640;

    private static final int NARROW_WINDOW_HEIGHT = 480;
    /** Ticks for the chat lines of the issue to fade. */
    private static final int FADE_TICKS = 260;

    @Override
    protected String name() {
        return "spare-fuel";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = world(context)) {
            // A pack with room for two biofuel only, so two drop.
            singleplayer.getServer().runOnServer(server -> {
                Inventory pack = player(server).getInventory();
                pack.add(new ItemStack(FuelRegistry.BIOFUEL, FuelRegistry.BIOFUEL.getDefaultMaxStackSize() - 2));
                while (pack.getFreeSlot() >= 0) {
                    pack.add(new ItemStack(Items.STONE, 64));
                }
            });
            issue(context, singleplayer);
            screenshot(context, "full-pack-line");
        }
        try (TestSingleplayerContext singleplayer = world(context)) {
            issue(context, singleplayer);
            screenshot(context, "issue-line");
            context.waitTicks(FADE_TICKS);

            BlockPos yard = singleplayer
                    .getServer()
                    .computeOnServer(server -> Colony.placed(server)
                            .orElseThrow(() -> new AssertionError("the colony was not built"))
                            .center()
                            .offset(-34, 1, -18));
            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server)
                            .teleportTo(
                                    server.overworld(),
                                    yard.getX(),
                                    yard.getY(),
                                    yard.getZ(),
                                    Set.of(),
                                    180f,
                                    30f,
                                    true));
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = mole(server).orElseThrow();
                pod.teleportTo(yard.getX(), yard.getY(), yard.getZ());
                if (!player(server).startRiding(pod, true, false)) {
                    throw new AssertionError("the player could not board the Mole");
                }
            });
            ClientWait.until(
                    context,
                    "the player riding the Mole",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            clearMessages(context);

            // Drilling: the tank crosses into low under the pilot's eyes.
            tank(singleplayer, PodTuning.DEFAULT.fuel().lowFuelPercent() + 0.3f);
            context.getInput().holdKey(options -> options.keySprint);
            ClientWait.until(
                    context,
                    "the tank low",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodFuel.isLow(pod.fuel()));
            clearMessages(context);
            screenshot(context, "low-drilling");
            for (int i = 0; i < DRILL_FRAMES; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            context.getInput().resizeWindow(NARROW_WINDOW_WIDTH, NARROW_WINDOW_HEIGHT);
            context.waitTicks(20);
            // Not an evidence frame, which is 854 x 480: this one is copied from the run's screenshots.
            context.takeScreenshot("low-drilling-320");
            context.getInput().resizeWindow(854, 480);
            context.getInput().releaseKey(options -> options.keySprint);
            context.waitTicks(40);

            context.getInput().pressKey(options -> options.keyInventory);
            ClientWait.screen(context, PodScreen.class);
            context.waitTicks(20);
            screenshot(context, "pod-screen");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            context.waitTicks(10);

            tank(singleplayer, 0f);
            context.waitTicks(40);
            clearMessages(context);
            screenshot(context, "stranded");
        }
    }

    private static TestSingleplayerContext world(ClientGameTestContext context) {
        TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create();
        ClientWait.until(context, "the player in the world", client -> client.player != null && client.level != null);
        EvidenceWorld.pin(context, singleplayer);
        singleplayer.getServer().runOnServer(server -> player(server).setGameMode(GameType.SURVIVAL));
        return singleplayer;
    }

    /** Founds a charter and waits for the Mole, then waves off what would cover the chat. */
    private void issue(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(server -> Charters.found(server, player(server).getUUID(), "Spare Fuel"));
        for (int i = 0;
                i < ISSUE_TICKS
                        && !singleplayer
                                .getServer()
                                .computeOnServer(server -> mole(server).isPresent());
                i++) {
            context.waitTick();
        }
        clearMessages(context);
    }

    private static void tank(TestSingleplayerContext singleplayer, float fuel) {
        singleplayer
                .getServer()
                .runOnServer(server -> mole(server).orElseThrow().setFuel(fuel));
    }

    /** Waves off the transmissions and step popups that would cover the chat. */
    private static void clearMessages(ClientGameTestContext context) {
        for (int i = 0; i < 3; i++) {
            context.waitTicks(10);
            context.getInput().pressKey(InputConstants.KEY_Z);
        }
        context.waitTicks(10);
    }

    /** The player's issued Mole, once it is loaded. */
    private static Optional<PodEntity> mole(MinecraftServer server) {
        return HangarData.readable(server)
                .flatMap(data -> data.slotOf(player(server).getUUID()))
                .map(slot -> server.overworld().getEntity(slot.pod()))
                .filter(PodEntity.class::isInstance)
                .map(PodEntity.class::cast);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
