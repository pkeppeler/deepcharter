package io.github.pkeppeler.deepcharter.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.HeldFlag;
import io.github.pkeppeler.deepcharter.creature.PlayerHolds;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.TestLaterStart;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.test.support.balance.Entries;
import io.github.pkeppeler.deepcharter.transmission.ActThree;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionEvents;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.SharedConstants;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #62: each transmission fires once and in order, repair transmissions replay for a charter founded later,
 * bonuses are credited exactly once (also across a restart, a replay and a full account), every member of a charter is sent what they
 * missed on their own login, and unreadable or broken data never fails a tick, a login or a crossing.
 *
 * <p>Every test of the run shares one world. A test that needs exact state passes a {@link TransmissionData} of its own and makes its
 * charters with {@link #directCharter}, so no hook touches the world's data. A test that goes through the hooks swaps a fresh
 * {@link TransmissionData} into the world's storage for the length of one server tick, in {@link #withFreshWorldData}, and puts the old
 * one back: nothing a test writes is seen by another, and no production reset exists. The two real-trigger tests span many ticks, so they
 * use the world's data as it is and only look at their own player.
 */
public class TransmissionsTest {
    /** What each player has been sent, in order. A Fabric event cannot be unregistered, so this filters by player UUID. */
    private static final Map<UUID, List<Identifier>> DELIVERED = new ConcurrentHashMap<>();
    /** Players for whom the test's second listener throws, to see that a throwing listener loses nothing. */
    private static final Set<UUID> THROWING = ConcurrentHashMap.newKeySet();
    /** Real ticks for a zone or breach trigger to fire: the zone poll every 20 ticks, or a fall and a crossing. */
    private static final int TRIGGER_TICKS = 400;
    /** Columns of the two real-trigger tests. */
    private static final double BREACH_COLUMN = 28400.5;

    private static final double ZONE_COLUMN = 28600.5;
    private static final String LANG_RESOURCE = "/assets/deepcharter/lang/en_us.json";

    static {
        TransmissionEvents.DELIVERED.register((server, charter, player, transmission) -> DELIVERED
                .computeIfAbsent(player.getUUID(), uuid -> new CopyOnWriteArrayList<>())
                .add(transmission.id()));
        TransmissionEvents.DELIVERED.register((server, charter, player, transmission) -> {
            if (THROWING.contains(player.getUUID())) {
                throw new IllegalStateException("a listener of the test throws");
            }
        });
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name);
    }

    private static List<Identifier> ids(String... names) {
        return Stream.of(names).map(TransmissionsTest::id).toList();
    }

    private static String uniqueName() {
        return "Tx " + UUID.randomUUID().toString().substring(0, 8);
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    /**
     * A charter made straight in the world's charter data, so no charter event fires and none of this feature's own hooks run. The
     * Director and the crew are the given players, in that order.
     */
    private static CharterId directCharter(GameTestHelper helper, UUID director, UUID... crew) {
        CharterData data = CharterData.get(server(helper));
        CharterId id = CharterId.random();
        expectDone(helper, data.found(director, uniqueName(), id), "founding");
        for (UUID member : crew) {
            expectDone(helper, data.apply(member, id), "applying");
            expectDone(helper, data.approve(director, member), "approving");
        }
        return id;
    }

    /** A charter founded through {@code Charters}, with its events, and so with this feature's founding hook. */
    private static CharterId foundedCharter(GameTestHelper helper, UUID founder) {
        String name = uniqueName();
        expectDone(helper, Charters.found(server(helper), founder, name), "founding");
        return Charters.findByName(server(helper), name).orElseThrow().id();
    }

    /**
     * Runs {@code body} with {@code replacement} as the world's transmission data and puts the world's own data back afterwards, in the
     * same server tick, so no other test sees either.
     */
    private static void withWorldData(
            GameTestHelper helper, TransmissionData replacement, Consumer<TransmissionData> body) {
        WorldData.with(server(helper), TransmissionData.TYPE, replacement, () -> body.accept(replacement));
    }

    private static void withFreshWorldData(GameTestHelper helper, Consumer<TransmissionData> body) {
        withWorldData(helper, new TransmissionData(), body);
    }

    private static void expectDone(GameTestHelper helper, Optional<CharterRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw helper.assertionException("%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    private static List<Identifier> deliveredTo(MockPlayer player) {
        return DELIVERED.getOrDefault(player.player().getUUID(), List.of());
    }

    private static long account(GameTestHelper helper, CharterId charter) {
        return Charters.findOrThrow(server(helper), charter).orElseThrow().account();
    }

    /** One row of the script's trigger lines ({@code docs/lore/transmissions.md}), as the data file must say it. */
    private record Canon(
            String sender,
            Transmission.Framing framing,
            Transmission.Trigger trigger,
            Optional<Integer> loop,
            Optional<Transmission.Bonus> bonus,
            boolean replay) {
        Canon paid(Transmission.Bonus tier) {
            return new Canon(sender, framing, trigger, loop, Optional.of(tier), replay);
        }

        Canon replayed() {
            return new Canon(sender, framing, trigger, loop, bonus, true);
        }
    }

    private static Canon live(String sender, Transmission.Trigger trigger) {
        return framed(Transmission.Framing.LIVE, sender, trigger);
    }

    private static Canon framed(Transmission.Framing framing, String sender, Transmission.Trigger trigger) {
        return new Canon(sender, framing, trigger, Optional.empty(), Optional.empty(), false);
    }

    private static Canon relay(String pod, Transmission.Trigger trigger, int loop) {
        return new Canon(pod, Transmission.Framing.RELAY, trigger, Optional.of(loop), Optional.empty(), false);
    }

    /**
     * The data file says what the script's trigger lines say: T01 to T38, then the surface arrival, each with its
     * sender, framing, trigger, bonus tier, and whether it replays (the power-on, which is world-wide). T03 to T05
     * announced the later repairs and went with them (#2198).
     */
    @GameTest
    public void theCatalogMatchesTheScriptsTriggerLines(GameTestHelper helper) {
        Transmission.Trigger event = new Transmission.Trigger.Event();
        Map<String, Canon> expected = new LinkedHashMap<>();
        expected.put("t01", live("personnel", event));
        expected.put("t01_road", live("personnel", event));
        expected.put("t01_lit", live("personnel", event));
        expected.put("t01_road_lit", live("personnel", event));
        expected.put("t02", live("personnel", event).replayed());
        expected.put("t06", live("personnel", event));
        expected.put("t07", live("personnel", zone(1, 0, false)).paid(Transmission.Bonus.B1));
        expected.put("t08", live("hal", zone(1, 1, false)));
        expected.put("t09", live("personnel", zone(1, 1, true)).paid(Transmission.Bonus.B2));
        expected.put(
                "t10",
                new Canon(
                        "unknown",
                        Transmission.Framing.UNKNOWN,
                        zone(1, 2, false),
                        Optional.empty(),
                        Optional.empty(),
                        false));
        expected.put(
                "t11", live("personnel", new Transmission.Trigger.Breach(2)).paid(Transmission.Bonus.B2));
        expected.put("t12", relay("mole_0388", zone(2, 0, false), 14_002));
        expected.put("t13", live("hal", zone(2, 0, false)));
        expected.put("t14", live("personnel", zone(2, 1, false)).paid(Transmission.Bonus.B2));
        expected.put("t15", relay("prospector_0002", zone(2, 1, false), 15_048));
        expected.put("t16", live("hal", zone(2, 2, false)));
        expected.put("t17", live("personnel", event).paid(Transmission.Bonus.B3));
        expected.put(
                "t18", live("personnel", new Transmission.Trigger.Breach(3)).paid(Transmission.Bonus.B3));
        expected.put("t19", live("personnel", zone(3, 0, false)).paid(Transmission.Bonus.B3));
        expected.put("t20", live("hal", zone(3, 0, false)));
        expected.put("t21", relay("badger_0031", zone(3, 1, false), 15_157));
        expected.put("t22", live("none", zone(3, 2, false)));
        expected.put(
                "t23", live("personnel", new Transmission.Trigger.Breach(4)).paid(Transmission.Bonus.B3));
        expected.put("t24", live("personnel", zone(4, 0, false)));
        expected.put("t25", framed(Transmission.Framing.CONVOY, "convoy_nine", zone(4, 1, false)));
        expected.put("t26", relay("hauler_0009", zone(4, 1, false), 14_002));
        expected.put("t27", live("hal", zone(4, 2, false)));
        expected.put("t28", live("personnel", zone(4, 3, false)));
        expected.put(
                "t29", live("personnel", new Transmission.Trigger.Breach(5)).paid(Transmission.Bonus.B4));
        expected.put("t30", live("personnel", zone(5, 0, false)).paid(Transmission.Bonus.B4));
        expected.put("t31", live("many_sources", zone(5, 1, false)));
        expected.put("t32", live("many_sources_hal", zone(5, 2, false)));
        expected.put("t33", live("template_0", zone(5, 2, false)));
        expected.put("t34", live("company", new Transmission.Trigger.Breach(6)));
        expected.put("t35", live("chairman", zone(6, 0, false)));
        expected.put("t36", framed(Transmission.Framing.UNKNOWN, "unknown", zone(6, 1, false)));
        expected.put("t37", live("chairman", zone(6, 1, false)));
        // By the wardens' recording, which is not all of the zone it stands in.
        expected.put("t38", live("checkpoint_6", event));
        expected.put("surface_arrival", live("company", new Transmission.Trigger.Breach(LayerChain.SURFACE)));

        List<Identifier> order =
                TransmissionCatalog.all().stream().map(Transmission::id).toList();
        if (!order.equals(expected.keySet().stream().map(TransmissionsTest::id).toList())) {
            throw helper.assertionException(
                    "the catalog should list T01 to T38 in order, then the surface arrival, lists %s", order);
        }
        expected.forEach((name, canon) -> {
            Transmission transmission = TransmissionCatalog.require(id(name));
            Canon actual = new Canon(
                    transmission.sender(),
                    transmission.framing(),
                    transmission.trigger(),
                    transmission.loop(),
                    transmission.bonus(),
                    transmission.replay());
            if (!actual.equals(canon)) {
                throw helper.assertionException("%s should be %s, is %s", name, canon, actual);
            }
        });
        // Written out here, not read from the tuning, so the test checks the amounts rather than repeating them.
        Map<Transmission.Bonus, Long> amounts = Map.of(
                Transmission.Bonus.B1,
                100L,
                Transmission.Bonus.B2,
                250L,
                Transmission.Bonus.B3,
                500L,
                Transmission.Bonus.B4,
                10_000L);
        amounts.forEach((bonus, amount) -> {
            if (Entries.of("bonus/" + bonus.getSerializedName()).dollars() != amount) {
                throw helper.assertionException(
                        "%s should be worth %s, is %s",
                        bonus,
                        amount,
                        Entries.of("bonus/" + bonus.getSerializedName()).dollars());
            }
        });
        helper.succeed();
    }

    private static Transmission.Trigger zone(int layer, int zone, boolean lowerHalf) {
        return new Transmission.Trigger.Zone(layer, zone, lowerHalf);
    }

    /** A relay's loop counter gains one a day; a relay without one, or a loop counter on anything else, does not load. */
    @GameTest
    public void aRelayCountsOneLoopADayAndOnlyARelayHasALoopCounter(GameTestHelper helper) {
        Transmission t12 = TransmissionCatalog.require(id("t12"));
        if (t12.loopOn(0) != 14_002 || t12.loopOn(3) != 14_005) {
            throw helper.assertionException(
                    "t12 loops 14,002 on day 0 and one more each day: %s, %s", t12.loopOn(0), t12.loopOn(3));
        }
        Identifier any = id("t99");
        Transmission.Trigger event = new Transmission.Trigger.Event();
        expectThrows(
                helper,
                "a relay with no loop counter",
                () -> new Transmission(
                        any,
                        "mole_0388",
                        Transmission.Framing.RELAY,
                        event,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        false,
                        false));
        expectThrows(
                helper,
                "a live transmission with a loop counter",
                () -> new Transmission(
                        any,
                        "personnel",
                        Transmission.Framing.LIVE,
                        event,
                        Optional.of(1),
                        Optional.empty(),
                        Optional.empty(),
                        false,
                        false));
        expectThrows(
                helper,
                "the loop of a live transmission",
                () -> TransmissionCatalog.require(id("t01")).loopOn(0));
        helper.succeed();
    }

    /** A missing lang key would reach a player as a thrown packet handler, so it fails here, in the tests. */
    @GameTest
    public void everyTransmissionHasItsLangKeys(GameTestHelper helper) {
        JsonObject lang;
        try (InputStream stream = TransmissionsTest.class.getResourceAsStream(LANG_RESOURCE)) {
            if (stream == null) {
                throw helper.assertionException("missing resource %s", LANG_RESOURCE);
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                lang = JsonParser.parseReader(reader).getAsJsonObject();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (Transmission transmission : TransmissionCatalog.all()) {
            for (String key : List.of(
                    transmission.senderKey(),
                    transmission.framing().headerKey(),
                    transmission.framing().endKey(),
                    transmission.bodyKey(),
                    transmission.whenKey())) {
                // T22 is the script's empty message (#2752): no sender and no text, on purpose.
                boolean emptyByScript = transmission.id().equals(id("t22"))
                        && (key.equals(transmission.bodyKey()) || key.equals(transmission.senderKey()));
                if (!lang.has(key) || (lang.get(key).getAsString().isBlank() != emptyByScript)) {
                    throw helper.assertionException("%s needs the lang key %s", transmission.id(), key);
                }
            }
        }
        // T19 is the misfire: the script prints its template's fields as they are.
        String misfire =
                lang.get(TransmissionCatalog.require(id("t19")).bodyKey()).getAsString();
        for (String field :
                List.of("[CREW_NAME]", "[DEPTH_MILESTONE]", "[BONUS_AMOUNT]", "[ACCOUNT]", "[SHIFT_TYPE]")) {
            if (!misfire.contains(field)) {
                throw helper.assertionException("T19 prints %s literally, reads %s", field, misfire);
            }
        }
        helper.succeed();
    }

    /** In layer 5 every Company header has an echo line; nothing else has one, there or above. */
    @GameTest
    public void onlyTheCompanysLayerFiveHeadersEcho(GameTestHelper helper) {
        List<Identifier> echoing = TransmissionCatalog.all().stream()
                .filter(Transmission::echoes)
                .map(Transmission::id)
                .toList();
        if (!echoing.equals(ids("t29", "t30", "t33"))) {
            throw helper.assertionException("T29, T30 and T33 echo, not %s", echoing);
        }
        helper.succeed();
    }

    /**
     * #2752: a crew whose deepest point is past many messages that never fired is not sent them all. The charter is
     * paid for each, every one is in its log, and only the deepest plays, saying how many came. A member who was away
     * hears the same at their login.
     */
    @GameTest
    public void aCrewPastItsMessagesHearsOnlyTheDeepest(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        MockPlayer crew = joinListening(helper, "tx-catch-up");
        UUID awayId = UUID.randomUUID();
        List<Identifier> story = ids(
                "t07", "t08", "t09", "t10", "t11", "t12", "t13", "t14", "t15", "t16", "t18", "t19", "t20", "t21", "t22",
                "t23", "t24", "t25", "t26", "t27", "t28", "t29", "t30", "t31", "t32", "t33");
        // T07 $100; T09, T11, T14 $250 each; T18, T19, T23 $500 each; T29, T30 $10,000 each.
        long paid = 100 + 3 * 250 + 3 * 500 + 2 * 10_000;
        helper.startSequence()
                .thenExecute(() -> withFreshWorldData(helper, data -> {
                    UUID director = crew.player().getUUID();
                    CharterId charter = directCharter(helper, director, awayId);
                    // The member who is away has been here before, and is behind by nothing.
                    Transmissions.fire(server, charter, id("t02"));
                    data.markSent(charter, awayId, 1);
                    Charters.recordDeepestPoint(server, charter, depthOfZoneFloor(5, 2));
                    TransmissionTriggers.catchUp(server, data, charter, Integer.MAX_VALUE);
                    TransmissionTriggers.catchUp(server, data, charter, Integer.MAX_VALUE);

                    List<Identifier> log =
                            Stream.concat(Stream.of(id("t02")), story.stream()).toList();
                    expectLog(helper, server, crew, log, "everything passed is in the log");
                    if (account(helper, charter) != paid) {
                        throw helper.assertionException(
                                "each bonus is paid once: %s, not %s", account(helper, charter), paid);
                    }
                    MockPlayer back = MockPlayers.join(helper, "tx-catch-away", awayId);
                    expectDelivered(helper, back, ids("t33"), "a member who was away hears only the deepest");
                    expectLog(helper, server, back, log, "and reads the rest in the log");
                    // The charter outlives the swap, and the world's own zone poll would catch it up again.
                    expectDone(helper, Charters.leave(server, director), "the director leaving");
                    expectDone(helper, Charters.leave(server, awayId), "the other leaving");
                }))
                .thenIdle(2)
                .thenExecute(() -> {
                    int filed = story.size() - 1;
                    expectSent(
                            helper,
                            crew,
                            List.of(sent("t02", 0), sent("t33", filed)),
                            "only the deepest of what was passed plays");
                    long told =
                            crew.payloadsOf(TransmissionPayload.class).getLast().filedBonus();
                    // T33 pays nothing itself, so the sum of those filed is all the catch-up paid.
                    if (told != paid) {
                        throw helper.assertionException("the sum of what was filed is sent with it: %s", told);
                    }
                })
                .thenSucceed();
    }

    /**
     * A crew that is in the Arteries already as its messages come to its world has all of layer 6's so far, the
     * Chairman's first notice among them, and hears his second. Checkpoint's own is left to its wardens.
     */
    @GameTest
    public void aCrewInTheArteriesIsInActThreeAtOnce(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        TransmissionData data = new TransmissionData();
        CharterId charter = directCharter(helper, UUID.randomUUID());
        IntStream.rangeClosed(1, 5)
                .boxed()
                .flatMap(layer -> Stream.concat(
                        TransmissionCatalog.forBreach(layer).stream(),
                        IntStream.range(0, Zones.count(layer))
                                .boxed()
                                .flatMap(zone -> TransmissionCatalog.forZone(layer, zone, true).stream())))
                .forEach(passed -> data.fire(charter, passed));
        int before = data.progress(charter).fired().size();
        Charters.recordDeepestPoint(server, charter, depthOfZoneFloor(6, 1));
        TransmissionTriggers.catchUp(server, data, charter, Integer.MAX_VALUE);
        TransmissionData.Progress now = data.progress(charter);
        List<Identifier> added = now.fired().subList(before, now.fired().size());
        if (!added.equals(ids("t34", "t35", "t36", "t37")) || !now.filed().containsAll(ids("t34", "t35", "t36"))) {
            throw helper.assertionException("it is told %s, of which filed %s", added, now.filed());
        }
        if (now.filed().contains(id("t37"))) {
            throw helper.assertionException("the second notice should play");
        }
        helper.succeed();
    }

    /** A crew that has passed only the place it is in is not caught up: its messages play as it stands there. */
    @GameTest
    public void aSinglePlaceIsLeftToPlayAsTheCrewStandsThere(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        TransmissionData data = new TransmissionData();
        CharterId charter = directCharter(helper, UUID.randomUUID());
        List<Identifier> before = ids("t07", "t08", "t09", "t10", "t11", "t12", "t13", "t14", "t15", "t16", "t18");
        before.forEach(passed -> data.fire(charter, TransmissionCatalog.require(passed)));
        Charters.recordDeepestPoint(server, charter, depthOfZoneFloor(3, 0));
        TransmissionTriggers.catchUp(server, data, charter, Integer.MAX_VALUE);
        if (!data.progress(charter).fired().equals(before)) {
            throw helper.assertionException(
                    "T19 and T20 share the place the crew is at, and are not filed: %s",
                    data.progress(charter).fired());
        }
        helper.succeed();
    }

    /** A later start (#2345) has filed what its crew passed, so the catch-up has nothing to file or pay. */
    @GameTest
    public void aLaterStartLeavesNothingToCatchUp(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        for (Stage stage : Stage.values()) {
            WorldData.with(server, TransmissionData.TYPE, new TransmissionData(), () -> {
                TransmissionData data = TransmissionData.get(server);
                CharterId charter = directCharter(helper, UUID.randomUUID());
                TransmissionTriggers.passTo(
                        server, charter, stage.layer(), stage.zone(), stage.bottom(), List.of(id("t17")));
                // The depth the game records for the stage (LaterStart): the foot of its shaft.
                Charters.recordDeepestPoint(
                        server, charter, Depth.of(server.overworld(), TestLaterStart.foot(server.overworld(), stage)));
                List<Identifier> passed = data.progress(charter).fired();
                // No stage begins past the Chairman's first notice: that one is still to come, by the zone.
                if (ActThree.entered(server, charter)) {
                    throw helper.assertionException("%s begins in act 3, with %s", stage, passed);
                }
                TransmissionTriggers.catchUp(server, data, charter, Integer.MAX_VALUE);
                if (!data.progress(charter).fired().equals(passed) || account(helper, charter) != 0) {
                    throw helper.assertionException(
                            "%s: the catch-up added to %s, giving %s, and paid %s",
                            stage, passed, data.progress(charter).fired(), account(helper, charter));
                }
            });
        }
        helper.succeed();
    }

    /** The real zone poll catches a crew up, with no call of the test's own. */
    @GameTest(maxTicks = TRIGGER_TICKS)
    public void theZonePollCatchesACrewUp(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        MockPlayer crew = MockPlayers.join(helper, "tx-poll-catch");
        CharterId charter = foundedCharter(helper, crew.player().getUUID());
        Charters.recordDeepestPoint(server, charter, depthOfZoneFloor(5, 2));
        helper.succeedWhen(() -> {
            List<Identifier> delivered = deliveredTo(crew);
            if (!delivered.contains(id("t33")) || delivered.contains(id("t19"))) {
                throw helper.assertionException("only T33 of what was passed is delivered: %s", delivered);
            }
        });
    }

    /**
     * T28 counts the charter's Continuity Events: each death of a member from here on, in the payload every member is
     * sent. Data saved before there was a count loads with none, and nothing filed.
     */
    @GameTest
    public void theCharterCountsItsMembersDeaths(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        MockPlayer director = joinListening(helper, "tx-dies");
        MockPlayer crew = joinListening(helper, "tx-lives");
        helper.startSequence()
                .thenExecute(() -> withFreshWorldData(helper, data -> {
                    CharterId charter = directCharter(
                            helper, director.player().getUUID(), crew.player().getUUID());
                    director.player()
                            .hurtServer(
                                    director.player().level(),
                                    director.player().damageSources().genericKill(),
                                    Float.MAX_VALUE);
                    if (data.progress(charter).continuityEvents() != 1) {
                        throw helper.assertionException(
                                "one death is one Continuity Event: %s", data.progress(charter));
                    }
                    Transmissions.fire(server, charter, id("t28"));
                }))
                .thenIdle(2)
                .thenExecute(() -> {
                    TransmissionPayload sent = sentTo(helper, crew);
                    List<String> names = List.of(
                            crew.player().getGameProfile().name(),
                            director.player().getGameProfile().name());
                    if (sent.deaths() != 1 || !sent.crew().equals(names)) {
                        throw helper.assertionException(
                                "a member is sent the count and the crew, their own name first: %s", sent);
                    }
                    expectSurvivesTheWire(helper, sent);
                })
                .thenSucceed();
    }

    /** The flag a player's client waits by (#2752) follows a hold on them: here a limpet on the suit, on and off. */
    @GameTest(maxTicks = 60)
    public void theHeldFlagFollowsAHold(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "tx-held");
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> expectHeld(helper, mock, false, "nothing holds one who has just joined"))
                .thenWaitUntil(() -> awaitSuitSecondPast(helper, mock))
                .thenExecute(() ->
                        mock.player().setAttached(SuitLimpet.STATE, Versioned.of(new SuitLimpet.State(true, 0, 0, 0))))
                .thenIdle(2)
                .thenExecute(() -> {
                    expectHeld(helper, mock, true, "a limpet on the suit holds");
                    mock.player().removeAttached(SuitLimpet.STATE);
                })
                .thenIdle(2)
                .thenExecute(() -> expectHeld(helper, mock, false, "the hold is over"))
                .thenSucceed();
    }

    /** A change of level takes the flag off at once, before the next look (#2752). */
    @GameTest(maxTicks = 60)
    public void theHeldFlagIsOffAtAChangeOfLevel(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "tx-held-away");
        helper.startSequence()
                .thenWaitUntil(() -> awaitSuitSecondPast(helper, mock))
                .thenExecute(() ->
                        mock.player().setAttached(SuitLimpet.STATE, Versioned.of(new SuitLimpet.State(true, 0, 0, 0))))
                .thenIdle(2)
                .thenExecute(() -> {
                    expectHeld(helper, mock, true, "a limpet on the suit holds");
                    ServerLevel nether = Objects.requireNonNull(server(helper).getLevel(Level.NETHER), "a nether");
                    mock.teleportTo(nether, new Vec3(0.5, 64, 0.5), 0, 0);
                    if (!PlayerHolds.any(mock.player())) {
                        throw helper.assertionException("the hold should still be on in the other level");
                    }
                    expectHeld(helper, mock, false, "in another level, until the server has looked again");
                    mock.player().removeAttached(SuitLimpet.STATE);
                })
                .thenSucceed();
    }

    /**
     * Passes in the tick after {@code mock}'s suit second. A limpet on a mock player ends at the next one, so one put
     * on now holds for the ticks that follow.
     */
    private static void awaitSuitSecondPast(GameTestHelper helper, MockPlayer mock) {
        int since = (server(helper).getTickCount() + mock.player().getId()) % SharedConstants.TICKS_PER_SECOND;
        if (since != 1) {
            throw helper.assertionException("the suit second is %s ticks past", since);
        }
    }

    private static void expectHeld(GameTestHelper helper, MockPlayer mock, boolean held, String what) {
        if (held && !PlayerHolds.any(mock.player())) {
            throw helper.assertionException("%s: the hold has ended", what);
        }
        if (HeldFlag.on(mock.player()) != held) {
            throw helper.assertionException("%s: the flag reads %s", what, !held);
        }
    }

    /** The first saved form had neither a count nor filed marks: it loads with none, and is written as today's. */
    @GameTest
    public void theFirstSavedVersionLoads(GameTestHelper helper) {
        CharterId charter = CharterId.random();
        CompoundTag entry = new CompoundTag();
        entry.put(
                "charter", CharterId.CODEC.encodeStart(NbtOps.INSTANCE, charter).getOrThrow());
        ListTag fired = new ListTag();
        fired.add(StringTag.valueOf("deepcharter:t02"));
        entry.put("fired", fired);
        entry.put("cursors", new ListTag());
        entry.put("pending_bonuses", new ListTag());
        ListTag charters = new ListTag();
        charters.add(entry);
        CompoundTag saved = versioned(1);
        saved.put("charters", charters);
        saved.put("replays", new ListTag());

        TransmissionData data =
                TransmissionData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        TransmissionData.Progress progress = data.progress(charter);
        if (!progress.fired().equals(ids("t02"))
                || progress.continuityEvents() != 0
                || !progress.filed().isEmpty()) {
            throw helper.assertionException("version 1 loads with no count and nothing filed: %s", progress);
        }
        Tag written = TransmissionData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        if (!(written instanceof CompoundTag compound) || compound.getIntOr("version", 0) != TransmissionData.VERSION) {
            throw helper.assertionException("it is written back as version %s: %s", TransmissionData.VERSION, written);
        }
        helper.succeed();
    }

    /** The depth of the lowest row of a zone of a layer: a crew's deepest point once that zone is dug through. */
    private static int depthOfZoneFloor(int layer, int zone) {
        CampaignBands.Band band = CampaignBands.layer(layer);
        return LayerTuning.DEFAULT.seaLevel()
                - Zones.span(Zones.count(layer), band.minY(), band.height(), zone)
                        .low();
    }

    /**
     * #1615: the log a member opens lists every transmission they have been sent, in the order the charter received
     * them, under the charter's name. A member who is offline when one fires has not been sent it, so it is not in
     * their log until they log in: the log never shows what has not reached the player.
     */
    @GameTest
    public void theLogListsWhatTheMemberHasReceivedInOrder(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        withFreshWorldData(helper, data -> {
            MockPlayer director = MockPlayers.join(helper, "tx-log1");
            MockPlayer crew = MockPlayers.join(helper, "tx-log2");
            CharterId charter = directCharter(
                    helper, director.player().getUUID(), crew.player().getUUID());
            crew.leave();
            Transmissions.fire(server, charter, id("t08"));
            Transmissions.fire(server, charter, id("t01"));
            expectLog(helper, server, director, ids("t08", "t01"), "the online member's log");
            expectLog(helper, server, crew, List.of(), "an offline member has been sent nothing yet");
            Transmissions.deliverOnLogin(server, crew.player());
            expectLog(helper, server, crew, ids("t08", "t01"), "the log once the member has logged in");
            String name = Charters.findOrThrow(server, charter).orElseThrow().name();
            if (!Transmissions.log(server, director.player()).charter().equals(name)) {
                throw helper.assertionException("the log should carry the charter's name %s", name);
            }
        });
        helper.succeed();
    }

    /** A player in no charter has an empty log, and asking for it changes nothing. */
    @GameTest
    public void aPlayerInNoCharterHasAnEmptyLog(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        withFreshWorldData(helper, data -> {
            MockPlayer loner = MockPlayers.join(helper, "tx-log-loner");
            expectLog(helper, server, loner, List.of(), "a player in no charter");
        });
        helper.succeed();
    }

    private static void expectLog(
            GameTestHelper helper, MinecraftServer server, MockPlayer player, List<Identifier> expected, String what) {
        List<Identifier> log = Transmissions.log(server, player.player()).received();
        if (!log.equals(expected)) {
            throw helper.assertionException("%s should list %s, lists %s", what, expected, log);
        }
    }

    @GameTest
    public void eachTransmissionFiresOnceAndInOrder(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        TransmissionData data = new TransmissionData();
        MockPlayer crew = MockPlayers.join(helper, "tx-order");
        CharterId charter =
                directCharter(helper, UUID.randomUUID(), crew.player().getUUID());

        Transmissions.fire(server, data, charter, id("t08"));
        Transmissions.fire(server, data, charter, id("t01"));
        Transmissions.fire(server, data, charter, id("t08"));
        Transmissions.fire(server, data, charter, id("t10"));
        Transmissions.fire(server, data, charter, id("t01"));

        if (!deliveredTo(crew).equals(ids("t08", "t01", "t10"))) {
            throw helper.assertionException(
                    "with a member online each should be sent at once, once, in order: %s", deliveredTo(crew));
        }
        TransmissionData.Progress progress = data.progress(charter);
        if (!progress.fired().equals(ids("t08", "t01", "t10"))
                || !progress.unsent(crew.player().getUUID()).isEmpty()) {
            throw helper.assertionException(
                    "the fired set keeps all three and the member has been sent them: %s", progress);
        }
        helper.succeed();
    }

    /** A charter of three, one online when a transmission fires: the two offline members are each sent it on their next login, once. */
    @GameTest
    public void everyMemberIsSentWhatTheyMissedOnTheirOwnLogin(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        withFreshWorldData(helper, data -> {
            MockPlayer director = MockPlayers.join(helper, "tx-m1");
            MockPlayer second = MockPlayers.join(helper, "tx-m2");
            MockPlayer third = MockPlayers.join(helper, "tx-m3");
            CharterId charter = directCharter(
                    helper,
                    director.player().getUUID(),
                    second.player().getUUID(),
                    third.player().getUUID());
            // All three are sent the first while online, so each has a place: a member with none was approved while
            // offline, and their login hears only the latest (#1954). A charter made directly skips the join that
            // would give the crew their place.
            Transmissions.fire(server, charter, id("t01"));
            // The two crew members are offline when the next fires. They keep the player objects they logged in with,
            // which a login passes in.
            second.leave();
            third.leave();

            Transmissions.fire(server, charter, id("t17"));
            if (!deliveredTo(director).equals(ids("t01", "t17"))
                    || !deliveredTo(second).equals(ids("t01"))
                    || !deliveredTo(third).equals(ids("t01"))) {
                throw helper.assertionException(
                        "only the online member is sent it at once: %s, %s, %s",
                        deliveredTo(director), deliveredTo(second), deliveredTo(third));
            }

            Transmissions.deliverOnLogin(server, second.player());
            Transmissions.deliverOnLogin(server, second.player());
            if (!deliveredTo(second).equals(ids("t01", "t17"))
                    || !deliveredTo(third).equals(ids("t01"))) {
                throw helper.assertionException(
                        "the second member's login sends it once, and only to them: %s, %s",
                        deliveredTo(second), deliveredTo(third));
            }
            Transmissions.fire(server, charter, id("t18"));
            Transmissions.deliverOnLogin(server, third.player());
            Transmissions.deliverOnLogin(server, second.player());
            if (!deliveredTo(third).equals(ids("t01", "t17", "t18"))
                    || !deliveredTo(second).equals(ids("t01", "t17", "t18"))
                    || !deliveredTo(director).equals(ids("t01", "t17", "t18"))) {
                throw helper.assertionException(
                        "each member has been sent each once, in order: %s, %s, %s",
                        deliveredTo(director), deliveredTo(second), deliveredTo(third));
            }
        });
        helper.succeed();
    }

    /**
     * #1954: a member who joins a charter with five transmissions on record has all five filed in their comms log and
     * is sent only the latest to play, carrying the four filed before it, so its panel says so. The bonuses stay paid
     * once. Leaving forgets their place; after two more fire, a return files all seven and plays the latest. The mock
     * reads what it was sent on its own tick, so the payloads are checked after it.
     */
    @GameTest
    public void aMemberWhoJoinsLaterHasTheStoryFiledAndHearsOnlyTheLatest(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        MockPlayer crew = joinListening(helper, "tx-join");
        helper.startSequence()
                .thenExecute(() -> withFreshWorldData(helper, data -> {
                    UUID director = UUID.randomUUID();
                    CharterId charter = directCharter(helper, director);
                    List<Identifier> story = ids("t02", "t09", "t17", "t18", "t08");
                    story.forEach(fired -> Transmissions.fire(server, charter, fired));
                    long paid = account(helper, charter);

                    UUID crewId = crew.player().getUUID();
                    expectDone(helper, Charters.apply(server, crewId, charter), "applying");
                    expectDone(helper, Charters.approve(server, director, crewId), "approving");
                    expectDelivered(helper, crew, ids("t08"), "joining delivers only the latest");
                    expectLog(helper, server, crew, story, "a member who joins later reads the charter's whole log");
                    if (account(helper, charter) != paid) {
                        throw helper.assertionException(
                                "joining pays no bonus again: the account was %s and is %s",
                                paid, account(helper, charter));
                    }

                    expectDone(helper, Charters.leave(server, crewId), "leaving");
                    if (data.progress(charter).cursors().containsKey(crewId)) {
                        throw helper.assertionException(
                                "leaving should forget the member's place: %s", data.progress(charter));
                    }
                    Transmissions.fire(server, charter, id("t10"));
                    Transmissions.fire(server, charter, id("t13"));
                    expectDone(helper, Charters.apply(server, crewId, charter), "applying again");
                    expectDone(helper, Charters.approve(server, director, crewId), "approving again");
                    expectDelivered(helper, crew, ids("t08", "t13"), "a member who returns hears only the latest");
                    expectLog(
                            helper,
                            server,
                            crew,
                            ids("t02", "t09", "t17", "t18", "t08", "t10", "t13"),
                            "a member who returns reads the whole log, the two fired while away included");
                }))
                .thenIdle(2)
                .thenExecute(() -> expectSent(
                        helper,
                        crew,
                        List.of(sent("t08", 4), sent("t13", 6)),
                        "each join sends only the latest, with how many were filed before it"))
                .thenSucceed();
    }

    /**
     * #1954: one transmission on record plays as it is, with nothing filed. A member approved while offline is given no
     * place, and their next login files the story and sends only the latest, with the count, as a join online does.
     */
    @GameTest
    public void aSingleTransmissionPlaysAndAnOfflineJoinerHearsOnlyTheLatestOnLogin(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        MockPlayer single = joinListening(helper, "tx-join-one");
        UUID awayId = UUID.randomUUID();
        helper.startSequence()
                .thenExecute(() -> withFreshWorldData(helper, data -> {
                    UUID director = UUID.randomUUID();
                    CharterId charter = directCharter(helper, director);
                    Transmissions.fire(server, charter, id("t17"));

                    UUID singleId = single.player().getUUID();
                    expectDone(helper, Charters.apply(server, singleId, charter), "applying");
                    expectDone(helper, Charters.approve(server, director, singleId), "approving");
                    expectDelivered(helper, single, ids("t17"), "one transmission on record plays");

                    Transmissions.fire(server, charter, id("t18"));
                    Transmissions.fire(server, charter, id("t02"));
                    expectDone(helper, Charters.apply(server, awayId, charter), "applying while offline");
                    expectDone(helper, Charters.approve(server, director, awayId), "approving while offline");
                    if (data.progress(charter).cursors().containsKey(awayId)) {
                        throw helper.assertionException(
                                "a member approved while offline has no place yet: %s", data.progress(charter));
                    }
                    // Back as a player who comes back to the server: the join runs the real login hook. The mock
                    // announces no channel before it, so the payload and its count are not seen here; the count is
                    // fileThenSend's, which the online join above checks.
                    MockPlayer back = MockPlayers.join(helper, "tx-join-away", awayId);
                    expectDelivered(helper, back, ids("t02"), "an offline joiner's login delivers only the latest");
                    expectLog(helper, server, back, ids("t17", "t18", "t02"), "an offline joiner reads the whole log");
                }))
                .thenIdle(2)
                .thenExecute(() -> expectSent(
                        helper,
                        single,
                        List.of(sent("t17", 0), sent("t18", 0), sent("t02", 0)),
                        "one on record plays with nothing filed, and later ones play as they fire"))
                .thenSucceed();
    }

    /** A transmission as a member is sent it: its id and how many were filed before it. */
    private record Sent(Identifier transmission, int filed) {}

    private static Sent sent(String name, int filed) {
        return new Sent(id(name), filed);
    }

    private static void expectDelivered(
            GameTestHelper helper, MockPlayer member, List<Identifier> expected, String what) {
        if (!deliveredTo(member).equals(expected)) {
            throw helper.assertionException("%s: expected %s, delivered %s", what, expected, deliveredTo(member));
        }
    }

    private static void expectSent(GameTestHelper helper, MockPlayer member, List<Sent> expected, String what) {
        List<Sent> sent = member.payloadsOf(TransmissionPayload.class).stream()
                .map(payload -> new Sent(payload.transmission(), payload.filed()))
                .toList();
        if (!sent.equals(expected)) {
            throw helper.assertionException("%s: expected %s sent, was sent %s", what, expected, sent);
        }
    }

    @GameTest
    public void theFrozenSignatureFiresOnTheRunningServer(GameTestHelper helper) {
        withFreshWorldData(helper, data -> {
            CharterId charter = directCharter(helper, UUID.randomUUID());
            Transmissions.fire(charter, id("t17"));
            Transmissions.fire(charter, id("t17"));
            if (!data.progress(charter).fired().equals(ids("t17"))) {
                throw helper.assertionException("fire(CharterId, Identifier) should fire once on the running server");
            }
        });
        helper.succeed();
    }

    @GameTest
    public void firingForAnUnknownCharterOrTransmissionFailsLoud(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        TransmissionData data = new TransmissionData();
        CharterId charter = directCharter(helper, UUID.randomUUID());
        expectThrows(
                helper, "an unknown charter", () -> Transmissions.fire(server, data, CharterId.random(), id("t01")));
        expectThrows(helper, "an unknown transmission", () -> Transmissions.fire(server, data, charter, id("t99")));
        if (!data.progress(charter).fired().isEmpty()) {
            throw helper.assertionException("a failed fire must change nothing");
        }
        helper.succeed();
    }

    @GameTest
    public void thePowerOnReplaysForACharterFoundedLater(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        TransmissionData data = new TransmissionData();
        CharterId first = directCharter(helper, UUID.randomUUID());
        Transmissions.fire(server, data, first, id("t07"));
        Transmissions.fire(server, data, first, id("t02"));

        MockPlayer founder = MockPlayers.join(helper, "tx-replay");
        CharterId later = directCharter(helper, founder.player().getUUID());
        Transmissions.replayTo(server, data, later);
        if (!deliveredTo(founder).equals(ids("t02"))) {
            throw helper.assertionException(
                    "the new charter is sent the power-on and nothing else: %s", deliveredTo(founder));
        }
        if (account(helper, later) != 0) {
            throw helper.assertionException("a replay pays no bonus, the account is %s", account(helper, later));
        }
        // A replayed transmission has fired for the new charter: firing it again changes nothing, and replaying again
        // adds nothing.
        Transmissions.fire(server, data, later, id("t02"));
        Transmissions.replayTo(server, data, later);
        if (deliveredTo(founder).size() != 1 || account(helper, later) != 0) {
            throw helper.assertionException(
                    "t02 should not be sent or paid again to the new charter: %s", deliveredTo(founder));
        }
        if (!data.progress(later).fired().equals(ids("t02"))) {
            throw helper.assertionException(
                    "the replays belong to the new charter's fired set: %s", data.progress(later));
        }
        helper.succeed();
    }

    /**
     * The whole path with the hooks: a charter founded through {@code Charters} is welcomed (T01), then sent the
     * power-on the world has had.
     */
    @GameTest
    public void foundingACharterSendsItThePowerOnTheWorldHasHad(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        withFreshWorldData(helper, data -> {
            CharterId first = directCharter(helper, UUID.randomUUID());
            Transmissions.fire(server, first, id("t02"));
            Transmissions.fire(server, first, id("t18"));

            MockPlayer founder = MockPlayers.join(helper, "tx-found");
            CharterId later = foundedCharter(helper, founder.player().getUUID());
            if (!deliveredTo(founder).equals(ids("t01_road", "t02"))) {
                throw helper.assertionException(
                        "founding should send t01, then t02, the power-on, and not t18: %s", deliveredTo(founder));
            }
            Transmissions.fire(server, later, id("t02"));
            if (deliveredTo(founder).size() != 2) {
                throw helper.assertionException("t02 should not be sent twice: %s", deliveredTo(founder));
            }
        });
        helper.succeed();
    }

    @GameTest
    public void bonusesAreCreditedExactlyOnce(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        TransmissionData data = new TransmissionData();
        CharterId charter = directCharter(helper, UUID.randomUUID());

        for (int repeat = 0; repeat < 3; repeat++) {
            Transmissions.fire(server, data, charter, id("t07"));
        }
        if (account(helper, charter) != 100) {
            throw helper.assertionException("B1 is $100, credited once: the account is %s", account(helper, charter));
        }
        Transmissions.fire(server, data, charter, id("t09"));
        if (account(helper, charter) != 350) {
            throw helper.assertionException("B2 is $250: the account is %s", account(helper, charter));
        }
        Transmissions.fire(server, data, charter, id("t17"));
        if (account(helper, charter) != 850) {
            throw helper.assertionException("B3 is $500: the account is %s", account(helper, charter));
        }
        for (String name : List.of("t07", "t09", "t17", "t07")) {
            Transmissions.fire(server, data, charter, id(name));
        }
        if (account(helper, charter) != 850) {
            throw helper.assertionException("nothing is credited twice: the account is %s", account(helper, charter));
        }

        // A charter founded later is replayed the power-on, and is paid nothing.
        Transmissions.fire(server, data, charter, id("t02"));
        CharterId later = directCharter(helper, UUID.randomUUID());
        Transmissions.replayTo(server, data, later);
        if (!data.progress(later).fired().equals(ids("t02")) || account(helper, later) != 0) {
            throw helper.assertionException(
                    "the replay should reach the new charter without paying it: %s, account %s",
                    data.progress(later), account(helper, later));
        }
        helper.succeed();
    }

    @GameTest
    public void bonusesAreNotCreditedAgainAfterARestart(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        CharterId charter = directCharter(helper, UUID.randomUUID());
        Path dir = tempDir();
        try {
            try (SavedDataStorage first = storage(server, dir)) {
                Transmissions.fire(server, first.computeIfAbsent(TransmissionData.TYPE), charter, id("t07"));
                first.saveAndJoin();
            }
            if (account(helper, charter) != 100) {
                throw helper.assertionException(
                        "B1 should be credited once before the restart: %s", account(helper, charter));
            }
            try (SavedDataStorage second = storage(server, dir)) {
                TransmissionData data = second.computeIfAbsent(TransmissionData.TYPE);
                Transmissions.fire(server, data, charter, id("t07"));
                if (account(helper, charter) != 100
                        || !data.progress(charter).fired().equals(ids("t07"))) {
                    throw helper.assertionException(
                            "B1 must not be credited again after a restart: account %s, %s",
                            account(helper, charter), data.progress(charter));
                }
            }
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    /**
     * A bonus the account cannot take is kept, and paid once when there is room: on the next fire, login or zone poll. The account is
     * filled to the brim, so a deposit of any size is refused.
     */
    @GameTest
    public void aBonusThatAFullAccountRefusesIsKeptAndPaidOnce(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        TransmissionData data = new TransmissionData();
        CharterId charter = directCharter(helper, UUID.randomUUID());
        expectDone(helper, TestMoney.deposit(server, charter, Long.MAX_VALUE), "filling the account");

        Transmissions.fire(server, data, charter, id("t07"));
        if (account(helper, charter) != Long.MAX_VALUE
                || !data.progress(charter).pending().equals(List.of(Transmission.Bonus.B1))
                || !data.progress(charter).fired().equals(ids("t07"))) {
            throw helper.assertionException(
                    "the refused B1 should wait, the transmission still fired: account %s, %s",
                    account(helper, charter), data.progress(charter));
        }
        // Still full: the next fire tries again and keeps it.
        Transmissions.fire(server, data, charter, id("t01"));
        if (!data.progress(charter).pending().equals(List.of(Transmission.Bonus.B1))) {
            throw helper.assertionException("a full account keeps the bonus waiting: %s", data.progress(charter));
        }
        expectDone(helper, TestMoney.spend(server, charter, 100), "making room");
        Transmissions.fire(server, data, charter, id("t08"));
        if (account(helper, charter) != Long.MAX_VALUE
                || !data.progress(charter).pending().isEmpty()) {
            throw helper.assertionException(
                    "B1 should be paid once there is room: account %s, %s",
                    account(helper, charter), data.progress(charter));
        }
        expectDone(helper, TestMoney.spend(server, charter, 100), "making room again");
        Transmissions.fire(server, data, charter, id("t07"));
        Transmissions.fire(server, data, charter, id("t01"));
        if (account(helper, charter) != Long.MAX_VALUE - 100) {
            throw helper.assertionException("a paid bonus is not paid again: %s", account(helper, charter));
        }

        // A login and a zone poll retry as well.
        TransmissionData other = new TransmissionData();
        CharterId second = directCharter(helper, UUID.randomUUID());
        expectDone(helper, TestMoney.deposit(server, second, Long.MAX_VALUE), "filling the second account");
        Transmissions.fire(server, other, second, id("t07"));
        expectDone(helper, TestMoney.spend(server, second, 100), "making room for the second");
        Transmissions.payPending(server, other, second);
        if (account(helper, second) != Long.MAX_VALUE
                || !other.progress(second).pending().isEmpty()) {
            throw helper.assertionException("paying what is pending should credit B1: %s", account(helper, second));
        }
        helper.succeed();
    }

    @GameTest
    public void theFiredSetTheCursorsAndThePendingBonusesSurviveARestart(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        CharterId charter = CharterId.random();
        UUID member = UUID.randomUUID();
        Path dir = tempDir();
        try {
            try (SavedDataStorage first = storage(server, dir)) {
                TransmissionData data = first.computeIfAbsent(TransmissionData.TYPE);
                requireFired(helper, data, charter, "t01", true);
                requireFired(helper, data, charter, "t02", true);
                data.markSent(charter, member, 2);
                requireFired(helper, data, charter, "t08", true);
                data.addPending(charter, Transmission.Bonus.B2);
                data.file(charter, id("t08"));
                data.countContinuityEvent(charter);
                first.saveAndJoin();
            }
            try (SavedDataStorage second = storage(server, dir)) {
                TransmissionData data = second.computeIfAbsent(TransmissionData.TYPE);
                TransmissionData.Progress progress = data.progress(charter);
                if (!progress.fired().equals(ids("t01", "t02", "t08"))
                        || !progress.unsent(member).equals(ids("t08"))
                        || !progress.pending().equals(List.of(Transmission.Bonus.B2))
                        || !progress.filed().equals(ids("t08"))
                        || progress.continuityEvents() != 1) {
                    throw helper.assertionException("the state should load as saved: %s", progress);
                }
                List<Identifier> replayed = data.replayTo(CharterId.random());
                if (!replayed.equals(ids("t02"))) {
                    throw helper.assertionException(
                            "the replay list should load as saved, a new charter is replayed %s", replayed);
                }
                requireFired(helper, data, charter, "t02", false);
                requireFired(helper, data, charter, "t08", false);
            }
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    @GameTest
    public void dataOfAnotherVersionIsKeptAndFailsLoudOnExplicitUse(GameTestHelper helper) {
        for (CompoundTag saved : List.of(versioned(TransmissionData.VERSION + 1), versioned(0), new CompoundTag())) {
            saved.putString("shape", "from another build");
            TransmissionData data =
                    TransmissionData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
            if (data.isReadable()) {
                throw helper.assertionException("data of another version must not be usable: %s", saved);
            }
            expectThrows(helper, "reading unreadable transmission data", () -> data.progress(CharterId.random()));
            expectThrows(
                    helper,
                    "firing into unreadable transmission data",
                    () -> data.fire(CharterId.random(), TransmissionCatalog.require(id("t01"))));
            Tag written =
                    TransmissionData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
            if (!saved.equals(written)) {
                throw helper.assertionException(
                        "unreadable data must be written back unchanged: saved %s, written %s", saved, written);
            }
        }
        CompoundTag brokenBody = versioned(TransmissionData.VERSION);
        brokenBody.putString("charters", "not a list");
        TransmissionData data =
                TransmissionData.CODEC.parse(NbtOps.INSTANCE, brokenBody).getOrThrow();
        expectThrows(helper, "using a body that does not parse", () -> data.replayTo(CharterId.random()));
        if (data.isReadable()
                || !brokenBody.equals(TransmissionData.CODEC
                        .encodeStart(NbtOps.INSTANCE, data)
                        .getOrThrow())) {
            throw helper.assertionException(
                    "a body that does not parse is unusable and must be written back unchanged");
        }
        helper.succeed();
    }

    /** Act 3 begins with the Chairman's first notice and with nothing before it, for the charter that got it alone. */
    @GameTest
    public void theFirstNoticeBeginsActThree(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        CharterId charter = directCharter(
                helper, MockPlayers.join(helper, "tx-act-three").player().getUUID());
        CharterId other = directCharter(
                helper, MockPlayers.join(helper, "tx-act-two").player().getUUID());
        TransmissionData data = TransmissionData.get(server);
        data.fire(charter, TransmissionCatalog.require(id("t34")));
        if (ActThree.entered(server, charter)) {
            throw helper.assertionException("an earlier message begins act 3");
        }
        data.fire(charter, TransmissionCatalog.require(id("t35")));
        if (!ActThree.entered(server, charter) || ActThree.entered(server, other)) {
            throw helper.assertionException("the first notice should begin act 3 for its own charter alone");
        }
        helper.succeed();
    }

    /**
     * With unreadable data in the world, nothing a player does may throw: a zone poll, a login, a crossing, a founding and a direct fire
     * each do nothing and leave the data as it was. Only an explicit read of the data throws.
     */
    @GameTest
    public void unreadableDataNeverFailsATickALoginOrACrossing(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        TransmissionData unreadable = TransmissionData.CODEC
                .parse(NbtOps.INSTANCE, UnreadableChecks.futureData())
                .getOrThrow();
        MockPlayer crew = MockPlayers.join(helper, "tx-unreadable");
        CharterId charter = directCharter(helper, crew.player().getUUID());
        ServerLevel one = TestLayers.level(server, 1);
        ServerLevel two = TestLayers.level(server, 2);
        LayerChain.Band twoBand = TestLayers.band(two, 2);
        crew.player().setNoGravity(true);
        crew.teleportTo(two, new Vec3(BREACH_COLUMN, twoBand.minY() + twoBand.height() / 2, BREACH_COLUMN), 0, 0);

        expectThrows(helper, "an explicit read of unreadable data", () -> unreadable.progress(charter));
        TransmissionData world = server.getDataStorage().computeIfAbsent(TransmissionData.TYPE);
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put("zone poll", () -> TransmissionTriggers.pollZones(server));
        paths.put(
                "power poll",
                () -> WorldData.with(
                        server, TownPower.TYPE, TownPowers.on(), () -> TransmissionTriggers.pollPower(server)));
        paths.put("act 3", () -> {
            if (ActThree.entered(server, charter)) {
                throw helper.assertionException("nobody is in act 3 by data that cannot be read");
            }
        });
        paths.put("a warden's palm", () -> {
            if (TransmissionTriggers.onHalted(server, crew.player())) {
                throw helper.assertionException("Checkpoint's recording is not sent by data that cannot be read");
            }
        });
        paths.put("login", () -> Transmissions.deliverOnLogin(server, crew.player()));
        paths.put("crossing", () -> BreachEvents.CROSSED.invoker().onCrossed(crew.player(), one, two, 1, 2));
        paths.put("fire", () -> Transmissions.fire(charter, id("t01")));
        paths.put("deliver", () -> Transmissions.deliver(server, TransmissionData.get(server), charter));
        paths.put("replay", () -> Transmissions.replayTo(server, TransmissionData.get(server), charter));
        paths.put("log", () -> Transmissions.log(server, crew.player()));
        paths.put("pay pending", () -> Transmissions.payPending(server, TransmissionData.get(server), charter));
        paths.put(
                "forget",
                () -> Transmissions.forget(
                        server,
                        TransmissionData.get(server),
                        charter,
                        crew.player().getUUID()));
        AtomicInteger visits = new AtomicInteger();
        paths.put("charter events", () -> {
            int visit = visits.incrementAndGet();
            MockPlayer founder = MockPlayers.join(helper, "tx-unreadable-founder-" + visit);
            foundedCharter(helper, founder.player().getUUID());
            if (visit == 1) {
                UUID applicant = UUID.randomUUID();
                expectDone(helper, Charters.apply(server, applicant, charter), "applying");
                expectDone(helper, Charters.approve(server, crew.player().getUUID(), applicant), "approving");
                expectDone(helper, Charters.leave(server, crew.player().getUUID()), "leaving");
            }
        });
        UnreadableChecks.assertSavedDataNoThrow(helper, "transmissions", server, TransmissionData.TYPE, paths);
        if (world != server.getDataStorage().computeIfAbsent(TransmissionData.TYPE)) {
            throw helper.assertionException("the world's own data must be put back");
        }
        if (!deliveredTo(crew).isEmpty()) {
            throw helper.assertionException("nothing is sent from unreadable data: %s", deliveredTo(crew));
        }
        helper.succeed();
    }

    /**
     * A saved id that the data file no longer lists is skipped, and the rest are sent; a listener that throws loses nothing.
     */
    @GameTest
    public void aMissingIdIsSkippedAndAThrowingListenerLosesNothing(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        MockPlayer crew = MockPlayers.join(helper, "tx-broken");
        UUID crewId = crew.player().getUUID();
        CharterId charter = directCharter(helper, crewId);

        CompoundTag entry = new CompoundTag();
        entry.put(
                "charter", CharterId.CODEC.encodeStart(NbtOps.INSTANCE, charter).getOrThrow());
        ListTag fired = new ListTag();
        fired.add(StringTag.valueOf("deepcharter:t99"));
        fired.add(StringTag.valueOf("deepcharter:t01"));
        entry.put("fired", fired);
        entry.put("cursors", new ListTag());
        entry.put("pending_bonuses", new ListTag());
        ListTag charters = new ListTag();
        charters.add(entry);
        CompoundTag saved = versioned(TransmissionData.VERSION);
        saved.put("charters", charters);
        saved.put("replays", new ListTag());
        TransmissionData data =
                TransmissionData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();

        Transmissions.deliver(server, data, charter);
        if (!deliveredTo(crew).equals(ids("t01"))
                || !data.progress(charter).unsent(crewId).isEmpty()) {
            throw helper.assertionException(
                    "t99 should be skipped and t01 sent: %s, %s", deliveredTo(crew), data.progress(charter));
        }

        THROWING.add(crewId);
        try {
            Transmissions.fire(server, data, charter, id("t06"));
            Transmissions.fire(server, data, charter, id("t07"));
        } finally {
            THROWING.remove(crewId);
        }
        if (!deliveredTo(crew).equals(ids("t01", "t06", "t07"))
                || !data.progress(charter).unsent(crewId).isEmpty()) {
            throw helper.assertionException(
                    "a throwing listener should lose nothing: %s, %s", deliveredTo(crew), data.progress(charter));
        }
        helper.succeed();
    }

    /**
     * Guards the datafixer type of {@link TransmissionData#TYPE}: a file saved by an older Minecraft goes through the real fixer on
     * load and must come out unchanged. Keep it green on every Minecraft bump.
     */
    @GameTest
    public void aFileFromAnOlderMinecraftLoadsUnchanged(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        int olderDataVersion = 4000;
        CharterId charter = CharterId.random();
        Path dir = tempDir();
        try {
            try (SavedDataStorage first = storage(server, dir)) {
                TransmissionData data = first.computeIfAbsent(TransmissionData.TYPE);
                requireFired(helper, data, charter, "t02", true);
                requireFired(helper, data, charter, "t13", true);
                data.markSent(charter, UUID.randomUUID(), 1);
                first.saveAndJoin();
            }
            Path file = savedFile(dir);
            CompoundTag stamped = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            if (NbtUtils.getDataVersion(stamped) <= olderDataVersion) {
                throw helper.assertionException(
                        "the test needs a saved DataVersion above %s, got %s",
                        olderDataVersion, NbtUtils.getDataVersion(stamped));
            }
            Tag savedBody = Objects.requireNonNull(stamped.get("data"), "the stamped save has no data tag");
            NbtIo.writeCompressed(NbtUtils.addDataVersion(stamped, olderDataVersion), file);

            try (SavedDataStorage second = storage(server, dir)) {
                TransmissionData loaded = second.computeIfAbsent(TransmissionData.TYPE);
                Tag reloaded = TransmissionData.CODEC
                        .encodeStart(NbtOps.INSTANCE, loaded)
                        .getOrThrow();
                if (!reloaded.equals(savedBody)
                        || !loaded.progress(charter).fired().equals(ids("t02", "t13"))) {
                    throw helper.assertionException(
                            "the fixer changed the transmission data: saved %s, loaded %s", savedBody, reloaded);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TRIGGER_TICKS)
    public void aBreachCrossingFiresItsTransmissionAndItsBonusForTheCharter(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel one = TestLayers.level(server, 1);
        ServerLevel two = TestLayers.level(server, 2);
        // The crew crosses once the arrival area in layer 2 is loaded, so the crossing does not load it on the
        // server thread.
        int arrival = (int) BREACH_COLUMN / 16;
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.rect(two, arrival - 2, arrival - 2, arrival + 2, arrival + 2),
                () -> crossBreach(helper, one));
    }

    private static void crossBreach(GameTestHelper helper, ServerLevel one) {
        MockPlayer crew = MockPlayers.join(helper, "tx-breach");
        CharterId charter = foundedCharter(helper, crew.player().getUUID());
        crew.player().setPermanentlyInvulnerable(true);
        crew.player().setNoGravity(true);
        // A crossing is seen from the layer last seen: the crew is first seen in layer 1, then goes below its floor.
        crew.teleportTo(one, new Vec3(BREACH_COLUMN, TestLayers.worldY(1, 100), BREACH_COLUMN), 0, 0);
        helper.runAfterDelay(
                20,
                () -> crew.teleportTo(
                        one, new Vec3(BREACH_COLUMN, TestLayers.band(one, 1).minY() - 1, BREACH_COLUMN), 0, 0));
        helper.succeedWhen(() -> {
            List<Identifier> delivered = deliveredTo(crew);
            if (!delivered.contains(id("t11"))) {
                throw helper.assertionException("crossing into layer 2 should send t11, sent %s", delivered);
            }
            // The zone poll may have fired layer 1's zone transmissions on the way down: the account holds each bonus
            // sent live, once. Founding replayed the repairs other tests fired into the shared world, and a replay
            // pays nothing.
            long paid = delivered.stream()
                    .map(TransmissionCatalog::require)
                    .filter(transmission -> !transmission.replay())
                    .flatMap(transmission -> transmission.bonus().stream())
                    .mapToLong(bonus ->
                            Entries.of("bonus/" + bonus.getSerializedName()).dollars())
                    .sum();
            if (delivered.stream().filter(id("t11")::equals).count() != 1 || account(helper, charter) != paid) {
                throw helper.assertionException(
                        "t11 is sent once and pays B2 once: %s, account %s", delivered, account(helper, charter));
            }
        });
    }

    /** The climb out of layer 1 into the surface fires the surface arrival; the climb from layer 3 to 2 fires nothing, and neither does a descent into 1. */
    @GameTest
    public void climbingOutIntoTheSurfaceFiresTheSurfaceArrivalAndNoOtherAscentDoes(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel surface = TestLayers.level(server, LayerChain.SURFACE);
        ServerLevel one = TestLayers.level(server, 1);
        ServerLevel two = TestLayers.level(server, 2);
        withFreshWorldData(helper, data -> {
            MockPlayer crew = MockPlayers.join(helper, "tx-surface");
            CharterId charter = directCharter(helper, crew.player().getUUID());
            BreachEvents.CROSSED.invoker().onCrossed(crew.player(), two, one, 2, 1);
            BreachEvents.CROSSED.invoker().onCrossed(crew.player(), surface, one, LayerChain.SURFACE, 1);
            BreachEvents.CROSSED.invoker().onCrossed(crew.player(), two, one, 3, 2);
            if (!deliveredTo(crew).isEmpty()) {
                throw helper.assertionException(
                        "only the climb into the surface sends something, sent %s", deliveredTo(crew));
            }
            BreachEvents.CROSSED.invoker().onCrossed(crew.player(), one, surface, 1, LayerChain.SURFACE);
            BreachEvents.CROSSED.invoker().onCrossed(crew.player(), one, surface, 1, LayerChain.SURFACE);
            if (!deliveredTo(crew).equals(ids("surface_arrival"))
                    || !data.progress(charter).fired().equals(ids("surface_arrival"))) {
                throw helper.assertionException(
                        "climbing out of layer 1 should send the surface arrival once: %s", deliveredTo(crew));
            }
        });
        helper.succeed();
    }

    @GameTest(maxTicks = TRIGGER_TICKS)
    public void standingInAZoneFiresItsTransmissionForTheCharter(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel two = TestLayers.level(server, 2);
        LayerChain.Band twoBand = TestLayers.band(two, 2);
        MockPlayer crew = MockPlayers.join(helper, "tx-zone");
        foundedCharter(helper, crew.player().getUUID());
        crew.player().setPermanentlyInvulnerable(true);
        // Held in place, so the player stays in the zone it was put in.
        crew.player().setNoGravity(true);
        // The middle third of layer 2 is zone 1 and the bottom third is zone 2.
        int middle = twoBand.minY() + twoBand.height() / 2;
        int bottom = twoBand.minY() + 4;
        if (Zones.of(two, middle).orElseThrow().index() != 1
                || Zones.of(two, bottom).orElseThrow().index() != 2) {
            throw helper.assertionException("the test's heights should be in zones 1 and 2");
        }
        crew.teleportTo(two, new Vec3(ZONE_COLUMN, middle, ZONE_COLUMN), 0, 0);
        boolean[] moved = {false};
        helper.succeedWhen(() -> {
            List<Identifier> delivered = deliveredTo(crew);
            if (!delivered.containsAll(ids("t14", "t15"))) {
                throw helper.assertionException(
                        "standing in zone 1 of layer 2 should send t14 and t15, sent %s", delivered);
            }
            if (!moved[0]) {
                moved[0] = true;
                crew.teleportTo(two, new Vec3(ZONE_COLUMN, bottom, ZONE_COLUMN), 0, 0);
            }
            if (!delivered.contains(id("t16"))) {
                throw helper.assertionException("standing in zone 2 of layer 2 should send t16, sent %s", delivered);
            }
            if (delivered.contains(id("t12")) || delivered.contains(id("t13"))) {
                throw helper.assertionException(
                        "t12 and t13 are for zone 0, which this player never entered: %s", delivered);
            }
        });
    }

    /** T09 waits for the lower half of the Stone Benches: the upper half sends T08 alone, the lower half then sends T09. */
    @GameTest(maxTicks = TRIGGER_TICKS)
    public void theLowerHalfOfTheStoneBenchesSendsT09(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel one = TestLayers.level(server, 1);
        LayerChain.Band oneBand = TestLayers.band(one, 1);
        Zones.Span benches = Zones.span(oneBand, 1);
        int upper = benches.high() - 2;
        int lower = benches.low() + 2;
        MockPlayer crew = MockPlayers.join(helper, "tx-half");
        foundedCharter(helper, crew.player().getUUID());
        crew.player().setPermanentlyInvulnerable(true);
        crew.player().setNoGravity(true);
        crew.teleportTo(one, new Vec3(ZONE_COLUMN + 64, upper, ZONE_COLUMN + 64), 0, 0);
        boolean[] moved = {false};
        helper.succeedWhen(() -> {
            List<Identifier> delivered = deliveredTo(crew);
            if (!delivered.contains(id("t08"))) {
                throw helper.assertionException("the upper Stone Benches should send t08, sent %s", delivered);
            }
            if (!moved[0]) {
                if (delivered.contains(id("t09"))) {
                    throw helper.assertionException("t09 waits for the lower half, sent %s", delivered);
                }
                moved[0] = true;
                crew.teleportTo(one, new Vec3(ZONE_COLUMN + 64, lower, ZONE_COLUMN + 64), 0, 0);
            }
            if (!delivered.contains(id("t09"))) {
                throw helper.assertionException("the lower Stone Benches should send t09, sent %s", delivered);
            }
        });
    }

    /**
     * The fuse's event of the script: T02 goes to every charter, and pays nothing before the first dig.
     * Called on the hook's handler, not the event, so no other feature's listener changes the shared
     * world. T06 is the hangar's to fire as it issues a charter's first Mole ({@code FoundingMoleHangarTest}).
     */
    @GameTest
    public void thePowerOnGoesToEveryCharterAndPaysNoCash(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        withFreshWorldData(
                helper,
                data -> WorldData.with(server, CharterData.TYPE, new CharterData(), () -> {
                    MockPlayer crew = MockPlayers.join(helper, "tx-fuse");
                    CharterId fitters = foundedCharter(helper, crew.player().getUUID());
                    MockPlayer other = MockPlayers.join(helper, "tx-neighbour");
                    CharterId neighbours = foundedCharter(helper, other.player().getUUID());
                    WorldData.with(
                            server, TownPower.TYPE, TownPowers.on(), () -> TransmissionTriggers.pollPower(server));
                    if (!deliveredTo(crew).equals(ids("t01_road", "t02"))
                            || !deliveredTo(other).equals(ids("t01_road", "t02"))
                            || account(helper, fitters) != 0
                            || account(helper, neighbours) != 0) {
                        throw helper.assertionException(
                                "both charters should hear T02 and neither be paid: %s with %s, %s with %s",
                                deliveredTo(crew),
                                account(helper, fitters),
                                deliveredTo(other),
                                account(helper, neighbours));
                    }
                }));
        helper.succeed();
    }

    private static void requireFired(
            GameTestHelper helper, TransmissionData data, CharterId charter, String name, boolean expected) {
        boolean fired = data.fire(charter, TransmissionCatalog.require(id(name)));
        if (fired != expected) {
            throw helper.assertionException("firing %s should return %s, returned %s", name, expected, fired);
        }
    }

    private static CompoundTag versioned(int version) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", version);
        return tag;
    }

    private static void expectThrows(GameTestHelper helper, String what, Runnable action) {
        try {
            action.run();
        } catch (IllegalStateException | IllegalArgumentException e) {
            return;
        }
        throw helper.assertionException("%s should throw", what);
    }

    private static SavedDataStorage storage(MinecraftServer server, Path dir) {
        return new SavedDataStorage(dir, server.getFixerUpper(), server.registryAccess());
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("transmission-saved-data");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path savedFile(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(path -> path.toString().endsWith(".dat"))
                    .findFirst()
                    .orElseThrow();
        }
    }

    private static void deleteTree(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The server fills no field: the client replaces {@code [DIRECTOR]} with the payload's {@code director}. Any transmission carries it. */
    private static void fireThenExpect(GameTestHelper helper, CharterId charter, Runnable expectations) {
        helper.startSequence()
                .thenExecute(() -> withFreshWorldData(
                        helper, data -> Transmissions.fire(server(helper), data, charter, id("t01"))))
                .thenIdle(2)
                .thenExecute(expectations)
                .thenSucceed();
    }

    private static MockPlayer joinListening(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.announceChannel(TransmissionPayload.TYPE);
        return mock;
    }

    private static TransmissionPayload sentTo(GameTestHelper helper, MockPlayer member) {
        List<TransmissionPayload> sent = member.payloadsOf(TransmissionPayload.class);
        if (sent.size() != 1) {
            throw helper.assertionException(
                    "%s should have been sent exactly one transmission payload, was sent %s",
                    member.player().getGameProfile().name(), sent);
        }
        return sent.getFirst();
    }

    private static void expectDirector(GameTestHelper helper, MockPlayer member, String expected) {
        String actual = sentTo(helper, member).director();
        if (!actual.equals(expected)) {
            throw helper.assertionException(
                    "the payload sent to %s should name the Director %s, names %s",
                    member.player().getGameProfile().name(), expected, actual);
        }
    }

    /** The mock records the payload object, so encode and decode it as the connection does. */
    private static void expectSurvivesTheWire(GameTestHelper helper, TransmissionPayload sent) {
        RegistryFriendlyByteBuf buffer =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), server(helper).registryAccess());
        TransmissionPayload.CODEC.encode(buffer, sent);
        TransmissionPayload received = TransmissionPayload.CODEC.decode(buffer);
        if (!received.equals(sent)) {
            throw helper.assertionException(
                    "the payload should survive the wire, sent %s and received %s", sent, received);
        }
    }

    @GameTest
    public void anOnlineDirectorIsNamedInThePayloadSentToEveryMember(GameTestHelper helper) {
        MockPlayer director = joinListening(helper, "tx-dir-online");
        MockPlayer crew = joinListening(helper, "tx-crew-online");
        CharterId charter =
                directCharter(helper, director.player().getUUID(), crew.player().getUUID());
        fireThenExpect(helper, charter, () -> {
            expectDirector(helper, crew, "tx-dir-online");
            expectDirector(helper, director, "tx-dir-online");
        });
    }

    @GameTest
    public void anOfflineDirectorTheServerKnowsIsNamedFromTheNameCache(GameTestHelper helper) {
        UUID director = UUID.randomUUID();
        String cached = "Cäched Ünï \u65E5\u672C " + uniqueName();
        server(helper).services().nameToIdCache().add(new NameAndId(director, cached));
        MockPlayer crew = joinListening(helper, "tx-crew-cached");
        CharterId charter = directCharter(helper, director, crew.player().getUUID());
        fireThenExpect(helper, charter, () -> {
            expectDirector(helper, crew, cached);
            expectSurvivesTheWire(helper, sentTo(helper, crew));
        });
    }

    @GameTest
    public void anOfflineDirectorTheServerDoesNotKnowIsTheStandIn(GameTestHelper helper) {
        MockPlayer crew = joinListening(helper, "tx-crew-unknown");
        CharterId charter =
                directCharter(helper, UUID.randomUUID(), crew.player().getUUID());
        fireThenExpect(helper, charter, () -> expectDirector(helper, crew, "the Director"));
    }
}
