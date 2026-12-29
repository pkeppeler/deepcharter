package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.geckolib.animation.RawAnimation;
import com.geckolib.cache.GeckoLibResources;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.creature.machine.MachineAssets;
import io.github.pkeppeler.deepcharter.client.creature.machine.MachineRenderState;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit.Act;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import io.github.pkeppeler.deepcharter.creature.warden.Warden;
import io.github.pkeppeler.deepcharter.creature.warden.Warden.Gesture;
import io.github.pkeppeler.deepcharter.creature.warden.WardenTuning;
import io.github.pkeppeler.deepcharter.creature.warden.Wardens;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for the bodies of the Company's machines (#930): in every tick of a visit, on foot and in a pod, a
 * Recovery unit is drawn as what the server has it do; and so is a warden in every tick of its two gestures.
 */
public class CompanyMachinesClientTest implements FabricClientGameTest {
    /** Ticks for which the client may still draw what the server has just left. */
    private static final int LAG = 4;
    /** Ticks for which it is seen to get up from a hull it has let go. */
    private static final int GETS_UP = 12;
    /** The longest a visit takes. */
    private static final int LONGEST = 1400;
    /** Ticks into an act at which its picture is taken. */
    private static final int PICTURE = 25;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            OpenGround.prepare(context, server);
            context.runOnClient(client -> {
                for (MachineAssets assets : List.of(MachineAssets.RECOVERY_UNIT, MachineAssets.WARDEN)) {
                    assets.poses().forEach(pose -> baked(assets, pose));
                }
            });
            warden(context, server);
            server.runOnServer(minecraftServer -> {
                ServerPlayer player = first(minecraftServer.getPlayerList().getPlayers());
                player.setGameMode(GameType.SURVIVAL);
                Charters.found(minecraftServer, player.getUUID(), "Repossessed");
                player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            });
            Set<Act> foot = visit(context, server, "foot");
            require(
                    foot.containsAll(List.of(Act.COMES, Act.SHACKLES, Act.CARRIES)),
                    "a visit on foot has all its acts, it had " + foot);
            server.runOnServer(minecraftServer -> {
                ServerPlayer player = first(minecraftServer.getPlayerList().getPlayers());
                PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
                pod.setPos(player.position());
                PodComponents.register(
                        pod,
                        Charters.readableCharterOf(minecraftServer, player.getUUID())
                                .orElseThrow()
                                .id());
                player.level().addFreshEntity(pod);
                require(HoldLoads.add(pod, OreRegistry.stack(OreType.IRONIUM)), "the hold takes an ore");
                require(player.startRiding(pod), "the player boards");
            });
            ClientWait.until(
                    context,
                    "the client aboard",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            Set<Act> aboard = visit(context, server, "pod");
            require(
                    aboard.containsAll(List.of(Act.COMES, Act.GRIPS, Act.DRINKS, Act.CARRIES)),
                    "a visit to a pod has all its acts, it had " + aboard);
        }
    }

    /** A warden refuses the player beside it, waves, and rests; then it is gone. */
    private static void warden(ClientGameTestContext context, TestServerContext server) {
        int id = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = first(minecraftServer.getPlayerList().getPlayers());
            Vec3 at = player.position().add(0, 0, 8);
            Wardens.place(player.level(), List.of(new Wardens.Post(at, 90, false)));
            return first(player.level().getEntities(CreatureRegistry.WARDEN, Warden::isAlive))
                    .getId();
        });
        Set<Gesture> seen = EnumSet.noneOf(Gesture.class);
        int behind = 0;
        for (int tick = 0; tick < WardenTuning.DEFAULT.refuseTicks() + WardenTuning.DEFAULT.waveTicks() + 40; tick++) {
            Gesture now = server.computeOnServer(minecraftServer ->
                    first(minecraftServer.getPlayerList().getPlayers()).level().getEntity(id) instanceof Warden warden
                            ? warden.gesture()
                            : Gesture.RESTS);
            seen.add(now);
            boolean right = context.computeOnClient(client -> {
                if (client.level == null || !(client.level.getEntity(id) instanceof Warden warden)) {
                    return false;
                }
                MachineRenderState state =
                        (MachineRenderState) client.getEntityRenderDispatcher().extractEntity(warden, 1f);
                String pose = switch (now) {
                    case RESTS -> "rest";
                    case REFUSES -> "refuse";
                    case WAVES -> "wave";
                };
                return Objects.equals(RawAnimation.begin().thenLoop(MachineAssets.WARDEN.animation(pose)), state.pose)
                        && state.alert == (now == Gesture.REFUSES);
            });
            behind = right ? 0 : behind + 1;
            require(behind <= 2 * LAG, "a warden that " + now + " is not drawn so for " + behind + " ticks");
            if (tick % PICTURE == PICTURE - 1) {
                context.takeScreenshot("warden-" + tick);
            }
            context.waitTick(); // tick-wait: the gestures are followed tick by tick
        }
        require(seen.equals(EnumSet.allOf(Gesture.class)), "it refuses and waves, it did " + seen);
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = first(minecraftServer.getPlayerList().getPlayers());
            player.level().getEntities(CreatureRegistry.WARDEN, Warden::isAlive).forEach(Warden::discard);
        });
    }

    private static <T> T first(List<? extends T> players) {
        return players.getFirst();
    }

    /** Follows a unit from its sending until it is gone, and says what it did. */
    private static Set<Act> visit(ClientGameTestContext context, TestServerContext server, String where) {
        int id = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = first(minecraftServer.getPlayerList().getPlayers());
            Optional<RecoveryUnit> unit = player.getVehicle() instanceof PodEntity pod
                    ? RecoveryUnits.send(player.level(), pod)
                    : RecoveryUnits.send(player.level(), player);
            return unit.orElseThrow(() -> new AssertionError("no unit is sent")).getId();
        });
        ClientWait.until(
                context, "the unit on the client", client -> unit(client, id).isPresent());
        Set<Act> seen = EnumSet.noneOf(Act.class);
        Act last = Act.LEAVES;
        int since = 0;
        int behind = 0;
        for (int tick = 0; tick < LONGEST; tick++) {
            Optional<Act> act = server.computeOnServer(minecraftServer ->
                    first(minecraftServer.getPlayerList().getPlayers()).level().getEntity(id)
                                    instanceof RecoveryUnit unit
                            ? Optional.of(unit.act())
                            : Optional.empty());
            if (act.isEmpty()) {
                return seen;
            }
            Act now = act.get();
            since = now == last ? since + 1 : 0;
            last = now;
            seen.add(now);
            int into = since;
            boolean right = context.computeOnClient(client -> isDrawnAs(client, id, now, into));
            behind = right ? 0 : behind + 1;
            require(behind <= LAG, where + ": it is not drawn as one that " + now + " for " + behind + " ticks");
            if (since == PICTURE) {
                context.takeScreenshot("recovery-unit-" + where + "-" + now);
            }
            context.waitTick(); // tick-wait: the visit is followed tick by tick
        }
        throw new AssertionError(where + ": the visit goes on after " + LONGEST + " ticks, it " + last);
    }

    private static Optional<RecoveryUnit> unit(Minecraft client, int id) {
        return client.level != null && client.level.getEntity(id) instanceof RecoveryUnit unit
                ? Optional.of(unit)
                : Optional.empty();
    }

    private static boolean isDrawnAs(Minecraft client, int id, Act act, int since) {
        Optional<RecoveryUnit> there = unit(client, id);
        if (there.isEmpty()) {
            return false;
        }
        RecoveryUnit unit = there.get();
        ClientSession.player(client).lookAt(EntityAnchorArgument.Anchor.EYES, unit.position());
        MachineRenderState state =
                (MachineRenderState) client.getEntityRenderDispatcher().extractEntity(unit, 1f);
        List<String> poses = switch (act) {
            case COMES, LEAVES -> List.of("walk", "stand");
            case GRIPS -> List.of("grip");
            case DRINKS -> List.of("drink");
            case SHACKLES -> List.of("shackle");
            case CARRIES -> List.of("carry");
        };
        boolean holds = act == Act.GRIPS || act == Act.DRINKS || act == Act.SHACKLES;
        boolean flat = act == Act.GRIPS || act == Act.DRINKS;
        return poses.stream()
                        .map(pose -> RawAnimation.begin().thenLoop(MachineAssets.RECOVERY_UNIT.animation(pose)))
                        .anyMatch(loop -> Objects.equals(loop, state.pose))
                && state.alert == holds
                && (flat ? state.up != null : state.up == null || since <= GETS_UP);
    }

    private static void baked(MachineAssets assets, String pose) {
        require(
                !GeckoLibResources.getBakedModels().getModel(assets.resource()).isMissingno(),
                "GeckoLib did not bake " + assets.resource());
        require(
                Objects.requireNonNull(
                                GeckoLibResources.getBakedAnimations().cache().get(assets.resource()), "no animations")
                        .animations()
                        .containsKey(assets.animation(pose)),
                "GeckoLib did not load " + assets.animation(pose));
    }
}
