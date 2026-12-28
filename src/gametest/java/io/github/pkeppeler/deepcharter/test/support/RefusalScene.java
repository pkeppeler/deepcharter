package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/**
 * A terminal beside the player on the open pad, and a press the server refuses for a cause its page did not know of
 * (#2431): shared by {@code RefusalOnScreenClientTest} and its evidence scenario.
 */
public final class RefusalScene {
    /** What the charter of {@link #charterWithAPod} has. */
    public static final long FUNDS = 100_000;

    private RefusalScene() {}

    /** Powers the town and opens its buildings; answers the place beside the player where a terminal goes. */
    public static BlockPos stage(MinecraftServer server) {
        TownPowers.switchOn(server);
        TownPowers.openBuildings(server);
        return player(server).blockPosition().east(2);
    }

    /** Fills the player's pack, as a full trip does. */
    public static void fillPack(MinecraftServer server) {
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
            player(server).getInventory().setItem(slot, new ItemStack(Items.DIRT, 64));
        }
    }

    public static void open(
            ClientGameTestContext context,
            TestServerContext server,
            BlockPos at,
            TerminalType type,
            Class<? extends Screen> page) {
        context.setScreen(() -> null);
        server.runOnServer(world -> {
            world.overworld().setBlock(at, Blocks.AIR.defaultBlockState(), 3);
            world.overworld().setBlock(at, type.block().defaultBlockState(), 3);
        });
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(at)));
        ClientWait.screen(context, page);
    }

    /** Presses the first live button whose label starts with {@code label}. */
    public static void press(ClientGameTestContext context, String label) {
        ClientWait.until(
                context,
                "the button " + label,
                client -> client.gui.screen() != null && button(client, label).isPresent(),
                client -> client.gui.screen() == null
                        ? "no page open"
                        : ClientChecks.buttons(screen(client)).stream()
                                .map(ClientChecks::labelOf)
                                .toList()
                                .toString());
        context.clickScreenButton(context.computeOnClient(
                client -> button(client, label).orElseThrow().getMessage().getString()));
    }

    /** What the hangar says to a second write-off press for {@code pod}, home again since the first. */
    public static String goneBeforeWriteOff(PodEntity pod) {
        return PodComponents.registration(pod).orElseThrow().serial() + " was written off or brought home already";
    }

    /** The first live button whose label starts with {@code label}. */
    public static Optional<Button> button(Minecraft client, String label) {
        return ClientChecks.buttons(screen(client)).stream()
                .filter(button ->
                        button.active && button.getMessage().getString().startsWith(label))
                .findFirst();
    }

    public static void awaitRefusal(ClientGameTestContext context, String words) {
        ClientWait.until(
                context,
                "the page saying '" + words + "' in the refusal's colour",
                client -> client.gui.screen() != null && refusals(client).contains(words),
                RefusalScene::said);
    }

    /** What the page draws in the refusal's colour, its rows joined, with the pointer where it is. */
    public static String refusals(Minecraft client) {
        int colour = CrtTuning.current().refusalColor();
        return DrawnText.atCursor(screen(client)).stream()
                .filter(line -> line.color() == colour)
                .map(DrawnText.Drawn::text)
                .collect(Collectors.joining(" "));
    }

    /** What the page says, for a wait that failed; a page that has closed is what it reports. */
    public static String said(Minecraft client) {
        return client.gui.screen() == null ? "no page open" : "the page says " + drawn(client);
    }

    public static List<String> drawn(Minecraft client) {
        return DrawnText.atCursor(screen(client)).stream()
                .map(DrawnText.Drawn::text)
                .toList();
    }

    public static Screen screen(Minecraft client) {
        return Objects.requireNonNull(client.gui.screen(), "a terminal's page is open");
    }

    public static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    public static CharterId charter(MinecraftServer server) {
        return Charters.charterOfOrThrow(server, player(server).getUUID())
                .orElseThrow()
                .id();
    }

    public static PodEntity pod(MinecraftServer server, UUID id) {
        return (PodEntity) Objects.requireNonNull(server.overworld().getEntity(id), "the pod is in the level");
    }

    /** The player's charter with {@link #FUNDS}, and its damaged pod parked beside them. */
    public static UUID charterWithAPod(MinecraftServer server) {
        ServerPlayer player = player(server);
        require(Charters.found(server, player.getUUID(), "Refused Crew").isEmpty(), "founding should succeed");
        require(TestMoney.deposit(server, charter(server), FUNDS).isEmpty(), "funding should succeed");
        PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
        pod.setPos(player.position().add(0, 0, 4));
        server.overworld().addFreshEntity(pod);
        PodComponents.register(pod, charter(server));
        pod.setHull(pod.maxHull() - 40f);
        return pod.getUUID();
    }
}
