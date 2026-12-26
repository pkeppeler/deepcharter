package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.geckolib.cache.GeckoLibResources;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.constant.DataTickets;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import io.github.pkeppeler.deepcharter.client.creature.DrifterAssets;
import io.github.pkeppeler.deepcharter.client.creature.DrifterRenderState;
import io.github.pkeppeler.deepcharter.client.creature.DrifterRenderer;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import io.github.pkeppeler.deepcharter.test.support.ChainProbe;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrifterFrames;
import io.github.pkeppeler.deepcharter.test.support.DrifterNoise;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.SacProbe;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #1204: every form of a Drifter is drawn by {@link DrifterRenderer} from the files of its own,
 * GeckoLib bakes every bone and every animation of each, each form is drawn with the translucent type and the glow
 * layer, and the form the server gives a drifter is the one its client copy draws, also when the server changes it. And
 * for #1212: the client shows the server's swell and burst, from the stage it comes into view at to the end. And for
 * #1205: a spore sac breathes out spores at rest, none for what it missed out of view, holds still as it swells, and
 * shows its torn skin only as it bursts. And for #1206: a chain is drawn with its head to the noise it is drawn to, the
 * other forms as they were, and lets out one puff from each link as it bursts, from the head down.
 */
public class DrifterClientTest implements FabricClientGameTest {
    private static final double SPREAD_BLOCKS = 4;
    private static final double AHEAD_BLOCKS = 6;
    private static final double UP_BLOCKS = 2;
    private static final Logger LOGGER = LoggerFactory.getLogger(DrifterClientTest.class);
    /** Drifters in view for the frame time, three of each form: more than twice what a zone holds. */
    private static final int CROWD = 9;
    /** Ticks into the swell. */
    private static final int HALF_SWOLLEN = 30;
    /** Specks in one puff, and ticks longer than one breath of a sac at rest. */
    private static final int PUFF = 9;

    private static final int OUT_OF_VIEW = 90;
    /** Ticks longer than two pants. */
    private static final int TWO_PANTS = 42;
    /** Looks at a held swell: with the ticks its light takes to go steady, well within the 40 it is held for. */
    private static final int HELD_LOOKS = 10;
    /** Degrees off the noise at which a chain has turned to it, and blocks from its box within which its links pop. */
    private static final float TURNED = 15f;

    private static final double SCATTER_BLOCKS = 4;
    private static final int LINKS = 8;
    /** The game makes a living thing facing up to 6.3 degrees off south, at random; the noise is to the north. */
    private static final float MADE_FACING = 7f;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        context.runOnClient(DrifterClientTest::bakedBonesAndAnimations);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            TestServerContext server = singleplayer.getServer();
            Map<DrifterVariant, UUID> made = new EnumMap<>(DrifterVariant.class);
            Function<DrifterVariant, UUID> idOf =
                    variant -> Objects.requireNonNull(made.get(variant), "a drifter was made for each form");
            server.runOnServer(minecraftServer -> {
                ServerPlayer player =
                        minecraftServer.getPlayerList().getPlayers().getFirst();
                Vec3 centre = player.position().add(0, UP_BLOCKS, AHEAD_BLOCKS);
                for (DrifterVariant variant : DrifterVariant.values()) {
                    Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, player.level());
                    drifter.setNoAi(true);
                    drifter.setNoGravity(true);
                    drifter.setVariant(variant);
                    drifter.setPos(centre.add((variant.ordinal() - 1) * SPREAD_BLOCKS, 0, 0));
                    player.level().addFreshEntity(drifter);
                    made.put(variant, drifter.getUUID());
                }
            });
            ClientWait.until(
                    context,
                    "the three drifters on the client",
                    client -> client.level != null
                            && made.values().stream().allMatch(id -> clientDrifter(client, id) != null));
            context.waitTick(); // tick-wait: one frame draws the posed models; nothing else is awaited
            for (DrifterVariant variant : DrifterVariant.values()) {
                context.runOnClient(client -> {
                    Drifter drifter = requireDrifter(client, idOf.apply(variant));
                    require(
                            drifter.variant() == variant,
                            "the server made a " + variant + " and the client copy is a " + drifter.variant());
                    require(
                            drawnRight(client, drifter, variant).isEmpty(),
                            drawnRight(client, drifter, variant).toString());
                });
            }
            ClientWait.until(context, "the breath of a spore sac at rest", client -> SacProbe.specks() > 0);
            missedBreathsAreGone(context);
            // The server changes a form: the client copy follows, and is drawn from the new form's files.
            server.runOnServer(minecraftServer -> TestEntities.require(
                            minecraftServer
                                    .getPlayerList()
                                    .getPlayers()
                                    .getFirst()
                                    .level(),
                            idOf.apply(DrifterVariant.JELLYFISH),
                            Drifter.class)
                    .setVariant(DrifterVariant.CHAIN));
            ClientWait.until(
                    context,
                    "the changed form on the client",
                    client -> requireDrifter(client, idOf.apply(DrifterVariant.JELLYFISH))
                                    .variant()
                            == DrifterVariant.CHAIN);
            context.runOnClient(client -> require(
                    drawnRight(
                                    client,
                                    requireDrifter(client, idOf.apply(DrifterVariant.JELLYFISH)),
                                    DrifterVariant.CHAIN)
                            .isEmpty(),
                    "a changed drifter is drawn wrong"));
            server.runOnServer(minecraftServer -> made.values()
                    .forEach(id ->
                            TestEntities.require(level(minecraftServer), id).discard()));
            try {
                aChainTurnsAndPopsLinkByLink(context, server);
                swellsAndBurstsOnTheClient(context, server);
            } finally {
                DrifterNoise.stop();
            }
        }
    }

    /** The way the client draws {@code drifter} facing. */
    private static float drawnYaw(Minecraft client, Drifter drifter, float partialTick) {
        GeoRenderState state =
                (GeoRenderState) client.getEntityRenderDispatcher().extractEntity(drifter, partialTick);
        return Objects.requireNonNull(state.getGeckolibData(DataTickets.ENTITY_BODY_YAW), "every form has a yaw");
    }

    /**
     * A chain south of the player, drawn to them, comes round to face north; then it is shot, and each of its links
     * pops once, the head, which is nearest, first.
     */
    private static void aChainTurnsAndPopsLinkByLink(ClientGameTestContext context, TestServerContext server) {
        UUID id = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.CREATIVE);
            Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, player.level());
            drifter.setVariant(DrifterVariant.CHAIN);
            drifter.setPos(player.position().add(0, UP_BLOCKS, 2 * AHEAD_BLOCKS));
            player.level().addFreshEntity(drifter);
            DrifterNoise.make(player.level(), player.position());
            return drifter.getUUID();
        });
        ClientWait.until(context, "the chain on the client", client -> clientDrifter(client, id) != null);
        ClientWait.until(context, "the chain turning", client -> {
            Drifter drifter = requireDrifter(client, id);
            if (Math.abs(Mth.degreesDifference(drifter.yBodyRotO, drifter.yBodyRot)) < 1f) {
                return false;
            }
            float start = drawnYaw(client, drifter, 0f);
            require(
                    Math.abs(Mth.degreesDifference(start, drifter.yBodyRotO)) < 0.01f,
                    "a turning chain is drawn at " + start + " as a tick starts, not at " + drifter.yBodyRotO);
            return true;
        });
        ClientWait.until(
                context,
                "the chain drawn with its head to the noise",
                client -> Math.abs(Mth.degreesDifference(180f, drawnYaw(client, requireDrifter(client, id), 1f)))
                        < TURNED);
        require(context.computeOnClient(client -> ChainProbe.pops()).isEmpty(), "a link popped before the burst");
        int before = server.computeOnServer(minecraftServer ->
                TestEntities.require(level(minecraftServer), id).getId());
        Vec3 box = shoot(server, id);
        DrifterNoise.stop();
        ClientWait.until(context, "the chain gone", client -> clientDrifter(client, id) == null);
        List<Vec3> pops = context.computeOnClient(client -> ChainProbe.pops());
        require(pops.size() == LINKS, pops.size() + " puffs for the " + LINKS + " links of a chain");
        require(pops.getFirst().z < pops.getLast().z, "the head does not pop first: " + pops);
        require(
                pops.stream().allMatch(at -> at.distanceTo(box) < SCATTER_BLOCKS),
                "links popped away from the chain at " + box + ": " + pops);
        popsAgainUnderAnOldId(context, server, before);
        // The next part must find no gas before the player.
        context.waitTicks(DrifterTuning.DEFAULT.cloud().ticks()); // tick-wait: the gas thins out
    }

    /** Pops the chain {@code id} as an explosion does, and says where it was. */
    private static Vec3 shoot(TestServerContext server, UUID id) {
        return server.computeOnServer(minecraftServer -> {
            ServerLevel level = level(minecraftServer);
            Drifter drifter = TestEntities.require(level, id, Drifter.class);
            drifter.hurtServer(level, level.damageSources().explosion(null, null), 100f);
            require(drifter.hasBurst(), "the chain did not burst when it was shot");
            return drifter.position();
        });
    }

    /** After a restart a new chain can have the number of one that burst: it lets out its puffs all the same. */
    private static void popsAgainUnderAnOldId(ClientGameTestContext context, TestServerContext server, int number) {
        int popped = context.computeOnClient(client -> ChainProbe.pops().size());
        UUID id = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, player.level());
            drifter.setId(number);
            drifter.setNoAi(true);
            drifter.setVariant(DrifterVariant.CHAIN);
            drifter.setPos(player.position().add(0, UP_BLOCKS, 2 * AHEAD_BLOCKS));
            player.level().addFreshEntity(drifter);
            return drifter.getUUID();
        });
        ClientWait.until(
                context,
                "the second chain on the client, under the number of the first",
                client -> clientDrifter(client, id) != null
                        && requireDrifter(client, id).getId() == number);
        context.waitTicks(2); // tick-wait: it is drawn whole before it bursts
        shoot(server, id);
        ClientWait.until(context, "the second chain gone", client -> clientDrifter(client, id) == null);
        int now = context.computeOnClient(client -> ChainProbe.pops().size());
        require(
                now == popped + LINKS,
                "the second chain let out " + (now - popped) + " puffs for its " + LINKS + " links");
    }

    private static ServerLevel level(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst().level();
    }

    /** What the server sends of a drifter when it comes into a player's view, and how far that one had swelled. */
    private record Sent(int swell, List<SynchedEntityData.DataValue<?>> values) {}

    /**
     * One who comes near a drifter that is half swollen sees it at that stage from the first frame, before the client
     * has ticked it: nothing starts over for them.
     */
    private static void comesIntoViewAtItsStage(ClientGameTestContext context, Sent sent) {
        context.runOnClient(client -> {
            Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, ClientLight.clientLevel(client));
            drifter.getEntityData().assignValues(sent.values());
            float swell = drifter.swell(0f) * DrifterTuning.DEFAULT.armTicks();
            require(
                    Math.abs(swell - sent.swell()) < 1.0e-3,
                    "a drifter " + sent.swell() + " ticks swollen comes into view at " + swell);
        });
    }

    /**
     * The noise stops: the flare of the swell goes out and its light sinks, before the swell itself has gone back.
     * Then it starts again, and so does the flicker.
     */
    private static void aHeldSwellGoesSteady(ClientGameTestContext context, TestServerContext server, UUID id) {
        // The client may be some ticks behind: it has to flicker first, or the light it rests at passes for a held one.
        ClientWait.until(context, "the flicker of a swell", client -> {
            Drifter drifter = requireDrifter(client, id);
            return drifter.swellTicks() >= HALF_SWOLLEN && drifter.steady(1f) == 0f;
        });
        DrifterNoise.stop();
        ClientWait.until(
                context, "a steady light", client -> requireDrifter(client, id).steady(1f) == 1f);
        for (int i = 0; i < HELD_LOOKS; i++) {
            context.waitTick(); // tick-wait: one look a tick at the light, which must not flicker
            context.runOnClient(client -> {
                Drifter drifter = requireDrifter(client, id);
                require(drifter.swellTicks() >= HALF_SWOLLEN, "the swell went back while it was held");
                DrifterRenderState state =
                        (DrifterRenderState) client.getEntityRenderDispatcher().extractEntity(drifter, 1f);
                require(state.flare == 0f, "a held swell still flares: " + state.flare);
                require(state.light < 0.75f, "a held swell is as bright as one at rest: " + state.light);
            });
        }
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            DrifterNoise.make(player.level(), player.position());
        });
        ClientWait.until(
                context,
                "the flicker again",
                client -> requireDrifter(client, id).steady(1f) == 0f);
    }

    /** A sac out of view for longer than a breath lets out one puff at most as it comes back, not all it missed. */
    private static void missedBreathsAreGone(ClientGameTestContext context) {
        turn(context, 180f);
        context.waitTicks(OUT_OF_VIEW); // tick-wait: more than one breath goes by unseen
        context.computeOnClient(client -> SacProbe.takeMost());
        int before = context.computeOnClient(client -> SacProbe.specks());
        turn(context, 0f);
        ClientWait.until(context, "the next breath of the sac", client -> SacProbe.specks() > before);
        int most = context.computeOnClient(client -> SacProbe.takeMost());
        require(most <= PUFF, "a sac that came back into view let out " + most + " specks in one frame");
    }

    private static void turn(ClientGameTestContext context, float yaw) {
        context.runOnClient(
                client -> Objects.requireNonNull(client.player, "in a world").setYRot(yaw));
        context.waitTicks(2); // tick-wait: a frame is drawn that way
    }

    /** A swollen sac is drawn in one pose, whatever its loop does under it: it holds its breath. */
    private static void aSwollenSacHoldsItsBreath(
            ClientGameTestContext context, TestServerContext server, Sent swollen) {
        UUID id = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            Drifter still = TestEntities.create(CreatureRegistry.DRIFTER, player.level());
            still.setNoAi(true);
            still.setPos(player.position().add(0, UP_BLOCKS, AHEAD_BLOCKS));
            player.level().addFreshEntity(still);
            return still.getUUID();
        });
        ClientWait.until(context, "the still sac on the client", client -> clientDrifter(client, id) != null);
        context.runOnClient(client -> {
            Drifter drifter = requireDrifter(client, id);
            drifter.getEntityData().assignValues(swollen.values());
            drifter.setVariant(DrifterVariant.SAC);
        });
        context.waitTicks(5); // tick-wait: it is drawn at that stage, with nothing left between two ticks
        float[] first = context.computeOnClient(client -> SacProbe.pose());
        require(first[0] > 1.1f, "a half swollen sac is drawn " + first[0] + " times as wide as at rest");
        for (int i = 0; i < TWO_PANTS; i++) {
            context.waitTick(); // tick-wait: one look a tick at the pose, which must not move
            float[] now = context.computeOnClient(client -> SacProbe.pose());
            for (int k = 0; k < now.length; k++) {
                require(
                        Math.abs(now[k] - first[k]) < 1.0e-4f,
                        "a swollen sac still breathes: " + Arrays.toString(first) + ", then " + Arrays.toString(now));
            }
        }
        server.runOnServer(minecraftServer ->
                TestEntities.require(level(minecraftServer), id).discard());
    }

    private static Sent halfSwollen(ClientGameTestContext context, TestServerContext server, UUID id) {
        AtomicReference<Sent> sent = new AtomicReference<>();
        ClientWait.until(
                context,
                "the drifter half swollen",
                () -> server.computeOnServer(minecraftServer -> {
                    Drifter drifter = TestEntities.require(level(minecraftServer), id, Drifter.class);
                    if (drifter.swellTicks() < HALF_SWOLLEN) {
                        return false;
                    }
                    sent.set(new Sent(
                            drifter.swellTicks(),
                            Objects.requireNonNull(drifter.getEntityData().getNonDefaultValues(), "it is swollen")));
                    return true;
                }),
                () -> "a drifter still at rest");
        return sent.get();
    }

    /**
     * A spore sac that comes at the player swells on the client as on the server, a tick at a time and never back, is
     * drawn larger and brighter as it does, then plays its burst and is gone from the client too.
     */
    private static void swellsAndBurstsOnTheClient(ClientGameTestContext context, TestServerContext server) {
        UUID id = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            // The gas leaves a creative player alone, and the drifter does not.
            player.setGameMode(GameType.CREATIVE);
            Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, player.level());
            drifter.setVariant(DrifterVariant.SAC);
            drifter.setPos(player.position().add(0, UP_BLOCKS, AHEAD_BLOCKS));
            player.level().addFreshEntity(drifter);
            DrifterNoise.make(player.level(), player.position());
            return drifter.getUUID();
        });
        ClientWait.until(context, "the drifter on the client", client -> clientDrifter(client, id) != null);
        Sent sent = halfSwollen(context, server, id);
        aHeldSwellGoesSteady(context, server, id);
        comesIntoViewAtItsStage(context, sent);
        int breathed = context.computeOnClient(client -> SacProbe.specks());
        AtomicInteger last = new AtomicInteger();
        AtomicInteger flares = new AtomicInteger();
        Set<Integer> burst = new TreeSet<>();
        ClientWait.until(context, "the drifter swollen, burst and gone", client -> {
            Drifter drifter = clientDrifter(client, id);
            if (drifter == null) {
                return true;
            }
            int swell = drifter.swellTicks();
            require(swell >= last.get(), "the swell went from " + last.get() + " back to " + swell);
            last.set(swell);
            float yaw = drawnYaw(client, drifter, 1f);
            require(Math.abs(yaw) < MADE_FACING, "a spore sac drawn to a noise turned to " + yaw);
            DrifterRenderState state =
                    (DrifterRenderState) client.getEntityRenderDispatcher().extractEntity(drifter, 1f);
            if (drifter.hasBurst()) {
                burst.add(Math.round(state.burst));
            } else if (swell > HALF_SWOLLEN && state.flare > 0f) {
                flares.incrementAndGet();
            }
            return false;
        });
        int full = DrifterTuning.DEFAULT.armTicks();
        require(last.get() == full, "the client saw a swell of " + last.get() + ", not " + full);
        int since = context.computeOnClient(client -> SacProbe.specks()) - breathed;
        require(since == 0, "a sac that holds its breath let out " + since + " specks");
        context.runOnClient(client -> {
            require(!SacProbe.tornWhileWhole(), "the torn skin of a sac was drawn over it before it burst");
            require(SacProbe.tornInBurst(), "the torn skin of a sac was never drawn");
        });
        require(flares.get() > 0, "a swollen drifter was never drawn with its flare");
        require(
                burst.size() >= DrifterTuning.DEFAULT.huskTicks() / 2,
                "the client saw only " + burst + " of the burst");
        DrifterNoise.stop();
        // Its gas hangs before the player for a while, and would be in the measure.
        context.waitTicks(DrifterTuning.DEFAULT.cloud().ticks() + 100); // tick-wait: the gas thins out
        aSwollenSacHoldsItsBreath(context, server, sent);
        frameTimes(context, server, sent);
    }

    /**
     * Logs what a frame costs with {@value #CROWD} drifters in view, at rest and swollen, beside none: a measurement
     * for a PR to compare with main on one machine, not a pass line.
     */
    private static void frameTimes(ClientGameTestContext context, TestServerContext server, Sent swollen) {
        double none = DrifterFrames.medianMillis(context);
        List<UUID> crowd =
                server.computeOnServer(minecraftServer -> DrifterFrames.crowd(level(minecraftServer), CROWD));
        ClientWait.until(
                context,
                "the crowd on the client",
                client -> crowd.stream().allMatch(id -> clientDrifter(client, id) != null));
        double rest = DrifterFrames.medianMillis(context);
        context.runOnClient(client -> crowd.forEach(id -> {
            Drifter drifter = requireDrifter(client, id);
            DrifterVariant form = drifter.variant();
            drifter.getEntityData().assignValues(swollen.values());
            drifter.setVariant(form);
        }));
        double swell = DrifterFrames.medianMillis(context);
        LOGGER.info(
                "[drifter-frame] {} ms with none in view, {} with {} at rest, {} with them swollen",
                String.format("%.2f", none),
                String.format("%.2f", rest),
                CROWD,
                String.format("%.2f", swell));
    }

    private static @Nullable Drifter clientDrifter(Minecraft client, UUID id) {
        return ClientLight.clientLevel(client)
                .getEntities(
                        CreatureRegistry.DRIFTER,
                        new AABB(Objects.requireNonNull(client.player, "in a world")
                                        .blockPosition())
                                .inflate(32),
                        drifter -> drifter.getUUID().equals(id))
                .stream()
                .findFirst()
                .orElse(null);
    }

    private static Drifter requireDrifter(Minecraft client, UUID id) {
        return Objects.requireNonNull(clientDrifter(client, id), "the drifter is not on the client");
    }

    /**
     * What is wrong with the way a drifter of {@code variant} is drawn: its renderer, its form in the state, its files,
     * the translucent type and the glow layer.
     */
    private static List<String> drawnRight(Minecraft client, Drifter drifter, DrifterVariant variant) {
        List<String> wrong = new ArrayList<>();
        if (!(client.getEntityRenderDispatcher().getRenderer(drifter) instanceof DrifterRenderer renderer)) {
            wrong.add("the " + variant + " is not drawn by DrifterRenderer");
            return wrong;
        }
        DrifterRenderState state =
                (DrifterRenderState) client.getEntityRenderDispatcher().extractEntity(drifter, 1f);
        if (state.variant != variant) {
            wrong.add("the render state has the " + state.variant + ", not the " + variant);
        }
        if (!RenderTypes.entityTranslucent(DrifterAssets.texture(variant))
                .equals(renderer.getRenderType(state, DrifterAssets.texture(variant)))) {
            wrong.add("the " + variant + " is not drawn with the translucent render type");
        }
        if (renderer.getRenderLayers().stream().noneMatch(AutoGlowingGeoLayer.class::isInstance)) {
            wrong.add("the " + variant + " has no glow layer");
        }
        if (client.getResourceManager()
                .getResource(DrifterAssets.glowmask(variant))
                .isEmpty()) {
            wrong.add("the " + variant + " has no glowmask file");
        }
        return wrong;
    }

    /** The bones each form's file names, which GeckoLib must bake and the animations move. */
    private static List<String> bonesOf(DrifterVariant variant) {
        return switch (variant) {
            case JELLYFISH ->
                Stream.of(
                                Stream.of("root", "body", "bell", "core"),
                                IntStream.range(0, 8).mapToObj(i -> "petal_" + i),
                                IntStream.range(0, 4).mapToObj(i -> "arm_" + i),
                                IntStream.range(0, 6)
                                        .boxed()
                                        .flatMap(i -> Stream.of("a", "b", "c")
                                                .map(segment -> "tendril_" + i + "_" + segment)))
                        .flatMap(stream -> stream)
                        .toList();
            case SAC ->
                Stream.of(
                                Stream.of("root", "body", "gills"),
                                IntStream.range(0, 3)
                                        .boxed()
                                        .flatMap(
                                                i -> Stream.of("a", "b").map(segment -> "thread_" + i + "_" + segment)))
                        .flatMap(stream -> stream)
                        .toList();
            case CHAIN ->
                Stream.of(
                                Stream.of("root", "veil"),
                                IntStream.range(0, LINKS)
                                        .boxed()
                                        .flatMap(i -> Stream.of("bulb_", "link_", "halo_")
                                                .map(part -> part + i)),
                                IntStream.range(0, LINKS - 1).mapToObj(i -> "string_" + i))
                        .flatMap(stream -> stream)
                        .toList();
        };
    }

    /** GeckoLib baked each model with every bone its file names, and loaded each of its animations. */
    private static void bakedBonesAndAnimations(Minecraft client) {
        for (DrifterVariant variant : DrifterVariant.values()) {
            BakedGeoModel baked = GeckoLibResources.getBakedModels().getModel(DrifterAssets.resource(variant));
            require(
                    !baked.isMissingno(),
                    "GeckoLib did not bake " + DrifterAssets.resource(variant) + ": it draws its missing-model cube");
            List<String> missing = bonesOf(variant).stream()
                    .filter(bone -> baked.getBone(bone).isEmpty())
                    .toList();
            require(missing.isEmpty(), "GeckoLib's " + DrifterAssets.resource(variant) + " lacks the bones " + missing);
            Identifier resource = DrifterAssets.resource(variant);
            for (String animation : List.of(
                    DrifterAssets.idle(variant),
                    DrifterAssets.drawn(variant),
                    DrifterAssets.swell(variant),
                    DrifterAssets.burst(variant),
                    DrifterAssets.flicker(variant))) {
                var held = GeckoLibResources.getBakedAnimations().cache().get(resource);
                require(
                        held != null && held.animations().containsKey(animation),
                        "GeckoLib did not load the animation " + animation + " of " + resource);
            }
        }
    }
}
