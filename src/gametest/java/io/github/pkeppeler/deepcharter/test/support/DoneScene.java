package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The colony's hangar console with a charter's two pods in the bay, a pump and an ore processor beside them, for the
 * presses whose pages say what they did (#2534): shared by {@code DoneOnScreenClientTest} and its evidence scenario.
 */
public final class DoneScene {
    /** What the charter has. */
    public static final long FUNDS = 100_000;

    private DoneScene() {}

    /** The console, the pump and the processor, and the charter's Mole and Prospector. */
    public record Places(BlockPos console, BlockPos pump, BlockPos processor, UUID mole, UUID prospector) {}

    /**
     * Stands the player at the console of the built colony with a charter, its Mole (a drill of tier 2, spoil in its
     * hopper) and its stock Prospector in the bay.
     */
    // seats-pod: it stands pods in the bay with nobody aboard, so no seat waits on the light
    public static Places stage(ClientGameTestContext context, TestServerContext server) {
        ClientWait.until(context, "the client in the world", client -> client.player != null && client.level != null);
        BlockPos console = server.computeOnServer(world -> {
            TownPowers.wakeTown(world);
            BlockPos at =
                    HangarConsole.find(world).orElseThrow(() -> new AssertionError("the colony has no hangar console"));
            ServerPlayer player = RefusalScene.player(world);
            player.setPermanentlyInvulnerable(true);
            Vec3 before = Vec3.atBottomCenterOf(at.west(2));
            player.teleportTo(world.overworld(), before.x, before.y, before.z, Set.of(), 0f, 0f, true);
            return at;
        });
        ClientWait.arrived(context, server);
        return server.computeOnServer(world -> {
            ServerPlayer player = RefusalScene.player(world);
            require(Charters.found(world, player.getUUID(), "Done Crew").isEmpty(), "founding should succeed");
            CharterId charter = RefusalScene.charter(world);
            require(TestMoney.deposit(world, charter, FUNDS).isEmpty(), "funding should succeed");
            HangarPods.derelict(world).ifPresent(PodEntity::discard);
            // Founding put the charter's first Mole in the bay.
            PodEntity mole = world
                    .overworld()
                    .getEntitiesOfClass(
                            PodEntity.class,
                            new AABB(console).inflate(32),
                            pod -> PodComponents.ownerCharter(pod)
                                    .filter(owner -> owner.id().equals(charter))
                                    .isPresent())
                    .stream()
                    .findFirst()
                    .orElseGet(() -> park(world, PodRegistry.POD, Chassis.MOLE, charter));
            PodEntity prospector = park(world, PodRegistry.PROSPECTOR, Chassis.PROSPECTOR, charter);
            PodComponents.install(mole, ComponentItems.mint(world, ComponentTrack.DRILL, 2, charter));
            PodLining.modify(mole, state -> LiningStocks.withSpoil(state, 200));
            BlockPos pump = player.blockPosition().north(2);
            return new Places(console, pump, player.blockPosition().south(2), mole.getUUID(), prospector.getUUID());
        });
    }

    private static PodEntity park(
            MinecraftServer server, EntityType<? extends PodEntity> type, Chassis chassis, CharterId charter) {
        ServerLevel level = server.overworld();
        BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
        PodEntity pod = TestEntities.create(type, level, EntitySpawnReason.TRIGGERED);
        pod.setPos(Hangar.freeSlot(level, anchor, chassis).orElseThrow());
        PodComponents.register(pod, charter);
        level.addFreshEntity(pod);
        return pod;
    }

    /** Opens the terminal that stands at {@code at}. */
    public static void open(ClientGameTestContext context, BlockPos at) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(at)));
        ClientWait.until(context, "the terminal's page", client -> client.gui.screen() != null);
    }

    /** Puts a terminal of {@code block} at {@code at} and opens it. */
    public static void place(
            ClientGameTestContext context,
            TestServerContext server,
            BlockPos at,
            net.minecraft.world.level.block.Block block) {
        context.setScreen(() -> null);
        server.runOnServer(world -> {
            world.overworld().setBlock(at, Blocks.AIR.defaultBlockState(), 3);
            world.overworld().setBlock(at, block.defaultBlockState(), 3);
        });
        open(context, at);
    }

    /** Waits for the page to say {@code words} in its own colour, not the refusal's. */
    public static void awaitDone(ClientGameTestContext context, String words) {
        ClientWait.until(
                context,
                "the page saying '" + words + "' in its own colour",
                client -> client.gui.screen() != null
                        && phosphor(client).contains(words)
                        && !RefusalScene.refusals(client).contains(words),
                RefusalScene::said);
    }

    /** What the page draws in its own colour, its rows joined. */
    private static String phosphor(net.minecraft.client.Minecraft client) {
        int colour = CrtTuning.current().phosphorColor();
        return DrawnText.atCursor(RefusalScene.screen(client)).stream()
                .filter(line -> line.color() == colour)
                .map(DrawnText.Drawn::text)
                .collect(Collectors.joining(" "));
    }
}
