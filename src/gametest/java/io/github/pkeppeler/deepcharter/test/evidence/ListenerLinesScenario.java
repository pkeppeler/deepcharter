package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import io.github.pkeppeler.deepcharter.creature.listener.ListenerTuning;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.creature.listener.Rings;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ListenerScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "listener-lines" (#928), stills alone: a curtain of damped crystal with it and the two parts in the
 * hand, and each line that the other scenarios do not come to: one that wakes to a hand, a decoy and a hall's machine,
 * and the alarm on the pod's readout.
 */
public class ListenerLinesScenario extends EvidenceScenario {
    private static final double EYE = 1.62;
    private static final Vec3 STAND = ListenerScene.at(3, 0, 6);
    private static final Vec3 PERSON = ListenerScene.at(0, 0, -5);

    /** Whether the scene's machine rings, which a hall would for it. */
    private static boolean machine;

    @Override
    protected String name() {
        return "listener-lines";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            onServer(world, player -> {
                ServerLevel level = ListenerScene.level(player.level().getServer());
                ListenerScene.build(level);
                player.setPermanentlyInvulnerable(true);
                player.setGameMode(GameType.SURVIVAL);
                // The lines after the first encounter's, which stands in the chat.
                ReadMarks.mark(player, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_listener"));
                player.getInventory().clearContent();
                String[] items = {"damped_crystal", "part_damped_head", "part_sonar_burst"};
                for (int slot = 0; slot < items.length; slot++) {
                    Identifier id = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, items[slot]);
                    player.getInventory().setItem(slot, new ItemStack(BuiltInRegistries.ITEM.getValue(id)));
                }
                for (int x = -5; x <= -2; x++) {
                    for (int y = 0; y < 3; y++) {
                        level.setBlock(
                                BlockPos.containing(ListenerScene.at(x, y, 1)),
                                OutpostRegistry.DAMPED_CRYSTAL.defaultBlockState(),
                                Block.UPDATE_ALL);
                    }
                }
                look(player, PERSON, ListenerScene.at(-1, 1.2, 1));
            });
            ClientWait.lightSettled(
                    context,
                    world.getServer(),
                    ListenerScene.LAYER,
                    ListenerScene.X,
                    ListenerScene.Z,
                    ListenerScene.HALF);
            ClientWait.arrived(context, world.getServer());
            context.runOnClient(client -> ObjectiveHud.toggle());
            context.waitTicks(220); // tick-wait: the join lines fade from the chat before the stills
            shoot(context, "lines-1-damped-crystal-and-the-parts");
            onServer(world, player -> look(player, PERSON, STAND.add(0, 1, 0)));

            wakes(
                    context,
                    world,
                    "hand",
                    "lines-2-a-hand",
                    player -> player.gameMode.destroyBlock(BlockPos.containing(ListenerScene.at(0, -1, -6))));
            Vec3 decoy = ListenerScene.at(5, 0, -3);
            wakes(
                    context,
                    world,
                    "decoy",
                    "lines-3-a-decoy",
                    player -> DrawSources.addDecoy(
                            level(player), decoy, 40, level(player).getGameTime() + 100));
            Rings.listen(level -> machine
                    ? List.of(new Rings.Ring(
                            ListenerScene.at(-4, 0, -4), 24, level.getGameTime() + 1, Rings.Cause.MACHINE, null))
                    : List.of());
            wakes(context, world, "machine", "lines-4-a-machine", player -> machine = true);
            machine = false;

            onServer(world, player -> {
                clear(player);
                ListenerScene.pod(
                        level(player),
                        PodRegistry.PROSPECTOR,
                        Map.of(ComponentTrack.HULL, 3, ComponentTrack.LIGHTS, 3),
                        player);
                DrifterAlarm.raise(level(player), ListenerScene.FLOOR_Y);
            });
            context.waitTicks(60); // tick-wait: the pod's readout is told of the alarm once a second
            shoot(context, "lines-5-the-alarm");
        } finally {
            machine = false;
        }
    }

    /** One stands, {@code ring} rings, and it wakes with the line for {@code cause}. */
    private void wakes(
            ClientGameTestContext context,
            TestSingleplayerContext world,
            String cause,
            String still,
            Consumer<ServerPlayer> ring) {
        onServer(world, player -> {
            clear(player);
            Listeners.stage(level(player), STAND);
        });
        // tick-wait: past the time in which one place wakes only one
        context.waitTicks(ListenerTuning.DEFAULT.body().wakeEvery() + 10);
        onServer(world, ring);
        ClientWait.until(context, "the line for " + cause, client -> {
            Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
            return line != null
                    && line.getContents() instanceof TranslatableContents contents
                    && contents.getKey().equals("creature.deepcharter.listener_woke_" + cause);
        });
        context.waitTicks(25); // tick-wait: it has half lifted itself, and the line still stands
        shoot(context, still);
    }

    private void shoot(ClientGameTestContext context, String still) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        frame(context);
        screenshot(context, still);
    }

    private static void clear(ServerPlayer player) {
        level(player).getEntities(CreatureRegistry.LISTENER, one -> true).forEach(Listener::discard);
    }

    private static ServerLevel level(ServerPlayer player) {
        return ListenerScene.level(player.level().getServer());
    }

    private static void onServer(TestSingleplayerContext world, Consumer<ServerPlayer> work) {
        world.getServer()
                .runOnServer(server ->
                        work.accept(server.getPlayerList().getPlayers().getFirst()));
    }

    private static void look(ServerPlayer player, Vec3 feet, Vec3 at) {
        Aim aim = Aim.from(feet.add(0, EYE, 0), at);
        player.teleportTo(level(player), feet.x, feet.y, feet.z, Set.of(), aim.yaw(), aim.pitch(), true);
    }
}
