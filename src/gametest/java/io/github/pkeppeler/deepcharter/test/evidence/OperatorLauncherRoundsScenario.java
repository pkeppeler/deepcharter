package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.OperatorHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.repair.ChargeLauncher;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "operator-launcher-rounds" (#2469), from the operator's seat of a Badger with a mock pilot aboard:
 * the two refusals a flare and a decoy have, a mark over water, and then in the dark a decoy and a flare that land, a
 * drifter that turns from a walker to the decoy, and a Retained by the flare that takes no new hold of the pod.
 */
public class OperatorLauncherRoundsScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 20;
    /** Chat lines (the join messages) stay on screen for 10 seconds. */
    private static final int CHAT_FADE_TICKS = 220;
    /** Ticks from a shot to a round at rest. */
    private static final int LAND_TICKS = 30;

    private static final int FRAMES_PER_TICK = 1;
    /** Blocks down the hall past which the pool's water stands between the camera and the landing place. */
    private static final int FAR_HALF = 18;

    @Override
    protected String name() {
        return "operator-launcher-rounds";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            MockPlayer[] walker = {null};
            Mob[] creature = {null};
            try {
                two.server().runOnServer(server -> {
                    LauncherScene.build(server.overworld());
                    pitAndPool(server.overworld());
                    Vec3 at = LauncherScene.beside();
                    two.mock().teleportTo(server.overworld(), at, 0f, 0f);
                    ServerPlayer real = real(server, two);
                    LauncherScene.prepare(real);
                    real.teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), 0f, 0f, true);
                });
                ClientWait.lightSettled(
                        context,
                        two.server(),
                        TestLayers.SURFACE,
                        LauncherScene.X,
                        LauncherScene.Z,
                        LauncherScene.HALF);
                ClientWait.arrived(context, two.server());
                PodChase.setAutomatic(true);
                EvidencePins.handsHidden = true;
                two.server()
                        .runOnServer(server -> LauncherScene.badger(
                                server.overworld(),
                                two.mock().player(),
                                MockPlayers.join(server, "Spare", server.overworld(), LauncherScene.beside())
                                        .player(),
                                real(server, two)));
                ClientWait.until(
                        context,
                        "the client at the launcher",
                        client -> client.player != null
                                && client.player.getVehicle() instanceof PodEntity pod
                                && PodSeat.isOperator(pod, client.player));
                context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the stills
                context.runOnClient(client -> client.gui.toastManager().clear());

                load(context, two, Consumable.THROWN_DECOY);
                aimUntil(context, Consumable.THROWN_DECOY, Optional.of(ChargeLauncher.Refusal.NO_FLOOR), false);
                still(context, "rounds-no-floor");
                load(context, two, Consumable.THROWN_FLARE);
                aimUntil(context, Consumable.THROWN_FLARE, Optional.of(ChargeLauncher.Refusal.NO_FOOTING), false);
                still(context, "rounds-no-dry-footing");
                load(context, two, Consumable.THROWN_DECOY);
                aimUntil(context, Consumable.THROWN_DECOY, Optional.empty(), true);
                still(context, "rounds-mark-over-water");

                darken(context, two);
                load(context, two, Consumable.THROWN_DECOY);
                fireAt(context, LauncherScene.floor(1, 13));
                still(context, "rounds-dark-decoy-landed");
                load(context, two, Consumable.THROWN_FLARE);
                fireAt(context, LauncherScene.floor(3, 16));
                still(context, "rounds-dark-flare-landed");

                // The drifter hears the walker, and the decoy takes it from them.
                walker[0] = two.server()
                        .computeOnServer(server ->
                                MockPlayers.join(server, "Walker", server.overworld(), LauncherScene.floor(7, 18)));
                two.server()
                        .runOnServer(server -> creature[0] =
                                mob(server.overworld(), CreatureRegistry.DRIFTER, LauncherScene.floor(-1, 19)));
                pace(context, walker[0], 60);
                load(context, two, Consumable.THROWN_DECOY);
                fireAt(context, LauncherScene.floor(1, 9));
                pace(context, walker[0], 100);
                aim(context, LauncherScene.floor(-1, 9));
                still(context, "rounds-drifter-at-decoy");

                // A Retained comes for the dark pod, and a flare by the pod keeps it off.
                // No Retained comes to the pod while the flare by it burns. One beside the flare shows what it does not
                // do: it is not turned away as by a tower.
                two.server().runOnServer(server -> creature[0].discard());
                load(context, two, Consumable.THROWN_FLARE);
                fireAt(context, LauncherScene.floor(2, 7));
                // The view first: the figure wanders, so the still is taken as soon as it stands there.
                aim(context, LauncherScene.floor(0, 10).add(0, 0.5, 0));
                two.server().runOnServer(server -> {
                    // Spectating, so that nothing draws the figure to someone on foot.
                    walker[0].player().setGameMode(GameType.SPECTATOR);
                    creature[0] = mob(server.overworld(), CreatureRegistry.LAMPLESS_FIGURE, LauncherScene.floor(-1, 9));
                });
                framesWithinTicks(context, 6, FRAMES_PER_TICK);
                two.server().runOnServer(server -> {
                    double off = creature[0]
                            .position()
                            .distanceTo(Objects.requireNonNull(real(server, two).getVehicle())
                                    .position());
                    ClientChecks.require(off > 5, "the figure should stand clear of the pod, it is " + off + " off");
                });
                still(context, "rounds-retained-no-new-grab");

                // Under water: the reach the panel names there, and a round flying in it.
                two.server().runOnServer(server -> {
                    ServerLevel level = server.overworld();
                    level.getEntities(CreatureRegistry.LAMPLESS_FIGURE, figure -> true)
                            .forEach(Entity::discard);
                    // The dry shots' rounds, so that the only one seen under water is the one fired there.
                    level.getEntities(RepairRegistry.THROWN_KIT, kit -> true).forEach(Entity::discard);
                    pitFilled(level);
                    LauncherScene.flood(level);
                    // Lamps in the floor, under the water.
                    for (int dz = 2; dz <= 26; dz += 4) {
                        for (int dx : new int[] {-5, -1, 3, 7}) {
                            fill(level, dx, dx, dz, dz, -1, -1, Blocks.SEA_LANTERN);
                        }
                    }
                    real(server, two)
                            .addEffect(new MobEffectInstance(
                                    MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false));
                });
                context.waitTicks(2 * SETTLE_TICKS); // tick-wait: the water reaches the client and is drawn
                load(context, two, Consumable.THROWN_DECOY);
                aimUntil(context, Consumable.THROWN_DECOY, Optional.of(ChargeLauncher.Refusal.NO_FLOOR), false);
                still(context, "rounds-under-water-30-m");
                aim(context, LauncherScene.floor(1, 14));
                still(context, "rounds-under-water-mark");
                fireAt(context, LauncherScene.floor(1, 14));
                framesWithinTicks(context, 30, FRAMES_PER_TICK);
                // The view aside, so that the mark does not lie over the round that now lies where it stood.
                aim(context, LauncherScene.floor(3, 14));
                still(context, "rounds-under-water-landed");
            } finally {
                PodChase.setAutomatic(false);
                EvidencePins.reset();
                two.server().runOnServer(server -> {
                    if (walker[0] != null) {
                        walker[0].leave();
                    }
                });
            }
        }
    }

    private static void pitFilled(ServerLevel level) {
        fill(level, 4, 6, 8, 10, -6, -1, Blocks.STONE);
    }

    /** A hole through the floor's slab to the open sky under it, and a pool two deep sunk in the floor. */
    private static void pitAndPool(ServerLevel level) {
        fill(level, 4, 6, 8, 10, -6, -1, Blocks.AIR);
        fill(level, -8, -2, 9, 24, -2, -1, Blocks.WATER);
        // Lit from under, so that the pool reads as water.
        fill(level, -8, -2, 9, 24, -3, -3, Blocks.SEA_LANTERN);
    }

    private static void fill(
            ServerLevel level, int fromX, int toX, int fromZ, int toZ, int fromY, int toY, Block block) {
        for (BlockPos cell : BlockPos.betweenClosed(
                LauncherScene.X + fromX,
                LauncherScene.FLOOR_Y + fromY,
                LauncherScene.Z + fromZ,
                LauncherScene.X + toX,
                LauncherScene.FLOOR_Y + toY,
                LauncherScene.Z + toZ)) {
            level.setBlock(cell, block.defaultBlockState(), 2);
        }
    }

    /** The hall's lamps out, and the operator's night sight with them. */
    private static void darken(ClientGameTestContext context, TwoPlayerServer two) {
        two.server().runOnServer(server -> {
            ServerLevel level = server.overworld();
            for (BlockPos cell : BlockPos.betweenClosed(
                    LauncherScene.X - LauncherScene.HALF - 1,
                    LauncherScene.FLOOR_Y,
                    LauncherScene.Z - LauncherScene.BACK,
                    LauncherScene.X + LauncherScene.HALF + 1,
                    LauncherScene.FLOOR_Y + 9,
                    LauncherScene.Z + LauncherScene.AHEAD)) {
                if (level.getBlockState(cell).is(Blocks.SEA_LANTERN)) {
                    level.setBlock(cell, Blocks.STONE.defaultBlockState(), 3);
                }
            }
            real(server, two).removeEffect(MobEffects.NIGHT_VISION);
        });
        context.waitTicks(2 * SETTLE_TICKS); // tick-wait: the light goes out and the hall is drawn dark
    }

    private static Mob mob(ServerLevel level, EntityType<? extends Mob> type, Vec3 at) {
        Mob mob = TestEntities.mob(type, level);
        mob.setPos(at);
        level.addFreshEntity(mob);
        return mob;
    }

    /**
     * Turns the view to the first aim of {@code round} that gets {@code refusal}, and with {@code wet} lands over
     * water, searched outward from straight ahead.
     */
    private static void aimUntil(
            ClientGameTestContext context, Consumable round, Optional<ChargeLauncher.Refusal> refusal, boolean wet) {
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            // Shallowest first, at every turn, so that a still looks down the hall and not at its roof.
            for (int step = 0; step <= 120; step++) {
                int down = step % 2 == 0 ? step / 2 : -(step + 1) / 2;
                for (int turn = 0; turn <= 50; turn += 2) {
                    for (int side : new int[] {-1, 1}) {
                        player.setYRot(side * turn);
                        player.setXRot(down);
                        ChargeLauncher.Aim aim = ChargeLauncher.aim(pod, player, round);
                        // The far half of the pool, where the mark shows over the water and not over its near edge.
                        boolean over = aim.at().z() > LauncherScene.Z + FAR_HALF
                                && !player.level()
                                        .getFluidState(BlockPos.containing(aim.at()))
                                        .isEmpty();
                        if (aim.refusal().equals(refusal) && (!wet || over)) {
                            return;
                        }
                    }
                }
            }
            throw new AssertionError("no aim of " + round + " gets " + refusal + " over water " + wet);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the look reaches the server and the camera
    }

    /** The walker strides to and fro for {@code ticks}, which is what a drifter hears, filmed as they go. */
    private void pace(ClientGameTestContext context, MockPlayer walker, int ticks) {
        for (int done = 0; done < ticks; done += 20) {
            walker.setInput(done % 40 == 0 ? Inputs.LEFT : Inputs.RIGHT);
            framesWithinTicks(context, 20, FRAMES_PER_TICK);
        }
        walker.releaseInput();
    }

    private static void load(ClientGameTestContext context, TwoPlayerServer two, Consumable round) {
        two.server()
                .runOnServer(server ->
                        real(server, two).getInventory().setItem(0, new ItemStack(RepairRegistry.item(round), 3)));
        ClientWait.until(
                context,
                round + " in the client's hand",
                client -> OperatorHud.reading(client)
                        .filter(reading -> !reading.reloading())
                        .flatMap(OperatorHud.Reading::charge)
                        .filter(held -> held == round)
                        .isPresent());
    }

    private void fireAt(ClientGameTestContext context, Vec3 target) {
        aim(context, target);
        context.getInput().pressKey(options -> options.keyUse);
        framesWithinTicks(context, LAND_TICKS, FRAMES_PER_TICK);
    }

    private static void aim(ClientGameTestContext context, Vec3 target) {
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            float[] look = LauncherScene.look(player.getEyePosition(), target);
            player.setYRot(look[0]);
            player.setXRot(look[1]);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the look reaches the server and the camera
    }

    private static ServerPlayer real(MinecraftServer server, TwoPlayerServer two) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> !player.getName().getString().equals("Spare")
                        && !player.getName().getString().equals("Walker")
                        && player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }
}
