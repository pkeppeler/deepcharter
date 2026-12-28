package hitch;

import com.mojang.authlib.GameProfile;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLines;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.CaveIns;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.StartData;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Measures how late the shipped dedicated server's ticks come while bot pilots play (#1175). It is a mod of its own
 * that tools/hitch/run.sh loads beside the shipped jars, so nothing of it is in the game. tools/hitch/report.py reads
 * what it writes: ticks.tsv, a line a server tick, and stacks.tsv, what the server thread was doing in each late one.
 *
 * <p>A bot is a real ServerPlayer on a channel with no network behind it: the server loads, builds and "sends" it its
 * chunks at the shipped view distance. What a real player costs besides is the encoding, on Netty's threads.
 */
public final class HitchProbe implements ModInitializer {
    private static final int PILOTS = Integer.getInteger("hitch.pilots", 1);
    /** The first this many pilots take new ground on every trip. The rest go down and out where they already dug. */
    private static final int EXPLORERS = Integer.getInteger("hitch.explorers", PILOTS);

    private static final String STAGE = System.getProperty("hitch.stage", "fresh");
    private static final double MINUTES = Double.parseDouble(System.getProperty("hitch.minutes", "20"));
    private static final Path OUT = Path.of(System.getProperty("hitch.out", "hitch"));
    /** A server tick that starts this long after the last one's end is looked into, in nanoseconds. */
    private static final long WATCH_NANOS = 100_000_000L;
    /** A gap between two ticks' ends that has its samples written: just over four ticks. */
    private static final long KEEP_NANOS = 220_000_000L;

    private static final int SAMPLE_MILLIS = 10;

    private final List<Bot> bots = new ArrayList<>();
    private final ConcurrentLinkedQueue<String> tickLines = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<String> stackLines = new ConcurrentLinkedQueue<>();
    private final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    private volatile long lastEnd;
    private volatile Thread serverThread;
    private volatile boolean over;
    private final List<Object[]> samples = new ArrayList<>();
    private RandomAccessFile schedstat;
    private long started;
    private long tickStart;
    private boolean stageAsked;
    private boolean begun;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            serverThread = Thread.currentThread();
            try {
                Files.createDirectories(OUT);
                String self =
                        Files.readSymbolicLink(Path.of("/proc/thread-self")).toString();
                schedstat = new RandomAccessFile("/proc/" + self + "/schedstat", "r");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            Thread sampler = new Thread(this::sample, "hitch-sampler");
            sampler.setDaemon(true);
            sampler.setPriority(Thread.MAX_PRIORITY);
            sampler.start();
            Thread writer = new Thread(this::write, "hitch-writer");
            writer.setDaemon(true);
            writer.start();
        });
        ServerTickEvents.START_SERVER_TICK.register(server -> tickStart = System.nanoTime());
        ServerTickEvents.END_SERVER_TICK.register(this::endTick);
    }

    private void endTick(MinecraftServer server) {
        if (over) {
            return;
        }
        if (Colony.placed(server).isEmpty()) {
            lastEnd = System.nanoTime();
            return;
        }
        play(server);
        for (Bot bot : bots) {
            bot.network();
        }
        long now = System.nanoTime();
        long gap = lastEnd == 0 ? 0 : now - lastEnd;
        long runtime = 0;
        long waited = 0;
        try {
            schedstat.seek(0);
            String[] fields = schedstat.readLine().split(" ");
            runtime = Long.parseLong(fields[0]);
            waited = Long.parseLong(fields[1]);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        long gcMillis = 0;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (!bean.getName().contains("Concurrent")) {
                gcMillis += bean.getCollectionTime();
            }
        }
        long process = ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean())
                .getProcessCpuTime();
        StringBuilder line = new StringBuilder()
                .append(server.getTickCount())
                .append('\t')
                .append(tickStart)
                .append('\t')
                .append(now)
                .append('\t')
                .append(runtime)
                .append('\t')
                .append(waited)
                .append('\t')
                .append(gcMillis)
                .append('\t')
                .append(process)
                .append('\t')
                .append(server.overworld().getChunkSource().getLoadedChunksCount());
        for (Bot bot : bots) {
            line.append('\t').append(bot.report());
        }
        tickLines.add(line.toString());
        List<Object[]> kept;
        synchronized (samples) {
            kept = gap >= KEEP_NANOS ? List.copyOf(samples) : List.of();
            samples.clear();
            lastEnd = now;
        }
        for (Object[] sample : kept) {
            StringBuilder stack = new StringBuilder()
                    .append(server.getTickCount())
                    .append('\t')
                    .append((long) sample[0])
                    .append('\t')
                    .append(sample[1]);
            stack.append('\t');
            StackTraceElement[] frames = (StackTraceElement[]) sample[2];
            for (int i = 0; i < frames.length; i++) {
                String owner = frames[i].getClassName();
                stack.append(i == 0 ? "" : ";")
                        .append(owner.substring(owner.lastIndexOf('.') + 1))
                        .append(owner.startsWith("io.github.pkeppeler") ? "!" : "")
                        .append('.')
                        .append(frames[i].getMethodName());
            }
            stackLines.add(stack.toString());
        }
        if (started != 0 && now - started > MINUTES * 60e9) {
            over = true;
            server.halt(false);
        }
    }

    private void sample() {
        while (!over) {
            try {
                Thread.sleep(SAMPLE_MILLIS);
            } catch (InterruptedException e) {
                return;
            }
            long end = lastEnd;
            long now = System.nanoTime();
            if (end == 0 || now - end < WATCH_NANOS) {
                continue;
            }
            StackTraceElement[] frames = serverThread.getStackTrace();
            Object[] sample = {now, serverThread.getState(), frames};
            synchronized (samples) {
                if (lastEnd == end) {
                    samples.add(sample);
                }
            }
        }
    }

    private void write() {
        try (PrintWriter ticks = new PrintWriter(Files.newBufferedWriter(OUT.resolve("ticks.tsv")));
                PrintWriter stacks = new PrintWriter(Files.newBufferedWriter(OUT.resolve("stacks.tsv")))) {
            while (true) {
                boolean last = over;
                for (String line = tickLines.poll(); line != null; line = tickLines.poll()) {
                    ticks.println(line);
                }
                for (String line = stackLines.poll(); line != null; line = stackLines.poll()) {
                    stacks.println(line);
                }
                ticks.flush();
                stacks.flush();
                if (last) {
                    return;
                }
                Thread.sleep(1000);
            }
        } catch (IOException | InterruptedException e) {
            System.err.println("hitch probe could not write: " + e);
        }
    }

    /** Brings the crew on, one every five seconds, and starts the stage once all are on. */
    private void play(MinecraftServer server) {
        if (bots.size() < PILOTS && server.getTickCount() % 100 == 0) {
            Bot bot = new Bot(server, bots.size());
            bots.add(bot);
        }
        if (bots.size() < PILOTS) {
            return;
        }
        if (!stageAsked && server.getTickCount() % 100 == 50) {
            stageAsked = true;
            if (!STAGE.equals("fresh")) {
                server.getCommands()
                        .performPrefixedCommand(server.createCommandSourceStack(), "deepcharter start " + STAGE);
            } else {
                for (Bot bot : bots) {
                    bot.signOn(bots.getFirst().player.getUUID());
                }
            }
        }
        // Asked only until they are: it picks each one's pod.
        if (!begun && stageAsked && bots.stream().allMatch(Bot::ready)) {
            begun = true;
            started = System.nanoTime();
            System.out.println("[hitch] begun " + STAGE + " with " + PILOTS + " at tick " + server.getTickCount());
        }
        if (begun) {
            for (Bot bot : bots) {
                bot.step();
            }
        }
    }

    private static Input keys(String held) {
        return new Input(
                held.contains("w"),
                held.contains("s"),
                held.contains("a"),
                held.contains("d"),
                held.contains("^"),
                false,
                held.contains("+"));
    }

    /** A pilot: joins, takes a pod, and goes round the same trip as a crew does, each in a direction of its own. */
    private static final class Bot {
        private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        private final MinecraftServer server;
        private final int number;
        private final EmbeddedChannel channel;
        private final Connection connection;
        private final ServerPlayer player;
        private PodEntity pod;
        private String phase = "join";
        private int inPhase;
        private int trip;
        private Vec3 last = Vec3.ZERO;
        private boolean moved;
        private Vec3 mark = Vec3.ZERO;
        private int stuck;
        private int turned;
        private int target;
        private double shaftX;
        private double shaftZ;
        private double boreX;
        private double boreZ;
        private double spurY;
        private double homeX;
        private int blasts;
        private boolean tunnelled;
        private String afterBlast = "";
        private double homeZ;
        private int leg;
        private final Set<String> told = new HashSet<>();
        private int crewWidth;
        private boolean lit;

        Bot(MinecraftServer server, int number) {
            this.server = server;
            this.number = number;
            GameProfile profile =
                    new GameProfile(UUID.nameUUIDFromBytes(("hitch" + number).getBytes()), "Pilot" + number);
            CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
            connection = new Connection(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(connection);
            ClientInformation plain = cookie.clientInformation();
            ClientInformation far = new ClientInformation(
                    plain.language(),
                    12,
                    plain.chatVisibility(),
                    plain.chatColors(),
                    plain.modelCustomisation(),
                    plain.mainHand(),
                    plain.textFilteringEnabled(),
                    plain.allowsListing(),
                    plain.particleStatus());
            player = new ServerPlayer(server, server.overworld(), profile, far);
            BlockPos home =
                    Colony.anchor(server, ColonyAnchor.CONTINUITY_OFFICE).orElseThrow();
            player.setPos(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
            server.getPlayerList().placeNewPlayer(connection, player, cookie);
            player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        }

        void signOn(UUID director) {
            if (number == 0) {
                Charters.found(server, director, "Hitch");
                return;
            }
            Charter charter = Charters.allOrThrow(server).iterator().next();
            Charters.signOn(server, player.getUUID(), charter.id());
            Charters.approve(server, director, player.getUUID());
            BlockPos bay = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
            player.teleportTo(
                    server.overworld(), bay.getX() + 8.5, bay.getY() + 1, bay.getZ() + 0.5, Set.of(), 0, 0, true);
        }

        /** Whether the hangar has issued a pod and, in a later start, the kit is on it and the shaft dug. */
        boolean ready() {
            StartData.Started stage = StartData.get(server).started().orElse(null);
            if (stage != null && (!stage.isDug() || stage.unfitted().contains(player.getUUID()))) {
                return false;
            }
            Optional<PodEntity> mole = Hangar.moleOf(server, player.getUUID());
            if (mole.isEmpty()) {
                return false;
            }
            pod = mole.get();
            crewWidth = pod.chassis().boreWidth();
            if (stage != null) {
                // The bigger pods stand in the bay or before its door, unowned but by the charter: one each.
                List<PodEntity> big = server.overworld()
                        .getEntitiesOfClass(
                                PodEntity.class,
                                pod.getBoundingBox().inflate(48),
                                other -> other.chassis().tierCap()
                                                > pod.chassis().tierCap()
                                        && other.hull() > 0);
                big.sort(java.util.Comparator.comparing(PodEntity::getUUID));
                for (PodEntity other : big) {
                    crewWidth = Math.max(crewWidth, other.chassis().boreWidth());
                }
                if (number < big.size()) {
                    pod = big.get(number);
                }
            }
            return true;
        }

        private void go(String next) {
            phase = next;
            inPhase = 0;
            stuck = 0;
            mark = pod.position();
        }

        private void hold(String held) {
            player.setLastClientInput(keys(held));
        }

        private void face(int side) {
            int[] way = SIDES[side & 3];
            pod.setYRot(way[0] == 1 ? -90 : way[0] == -1 ? 90 : way[1] == 1 ? 0 : 180);
        }

        private void put(double x, double y, double z) {
            pod.teleportTo(x, y, z);
            pod.setDeltaMovement(Vec3.ZERO);
        }

        /** One tick of the pilot. Hull and tank are topped up, so a bot's bad luck does not end the measurement. */
        void step() {
            inPhase++;
            if (!player.isAlive() || pod.isRemoved()) {
                if (inPhase % 200 == 0) {
                    System.out.println(
                            "[hitch] " + number + " lost its pod or its life in " + phase + " at " + player.position());
                }
                return;
            }
            player.setHealth(player.getMaxHealth());
            player.getFoodData().setFoodLevel(20);
            if (pod.hull() > 0) {
                pod.setHull(pod.maxHull());
            }
            if (inPhase % 100 == 0) {
                PodFuel.fillTank(pod);
            }
            if (!phase.equals("on_foot")
                    && !phase.equals("cave_in")
                    && player.getVehicle() != pod
                    && !phase.equals("join")) {
                player.teleportTo(server.overworld(), pod.getX(), pod.getY(), pod.getZ(), Set.of(), 0, 0, true);
                player.startRiding(pod, true, true);
            }
            if (player.isPassenger()) {
                // What a passenger's client sends every tick. The server moves the player's chunk loading along on
                // this packet alone: without it nothing new loads round a pod, and it stops at the last loaded chunk.
                player.connection.handleMovePlayer(
                        new ServerboundMovePlayerPacket.Rot(player.getYRot(), player.getXRot(), pod.onGround(), false));
            }
            boolean falling = !pod.onGround() && pod.getDeltaMovement().y < -0.45;
            if (pod.position().distanceToSqr(mark) > 1) {
                mark = pod.position();
                stuck = 0;
            } else {
                stuck += pod.drilling() ? 0 : 1;
            }
            BlockPos dig = ObjectiveLines.digGround(server).orElseThrow();
            StartData.Started stage = StartData.get(server).started().orElse(null);
            switch (phase) {
                case "join" -> {
                    if (inPhase > 40 + number * 60) {
                        install(ComponentTrack.BRACE, 1);
                        go("town_drive");
                        put(
                                dig.getX() + 0.5 + SIDES[number][0] * 7,
                                dig.getY() + 1.1,
                                dig.getZ() + 0.5 + SIDES[number][1] * 7);
                    }
                }
                case "town_drive" -> {
                    // Round the yard: forward with a turn, a stop, and back.
                    hold(inPhase % 120 < 80 ? "wd+" : inPhase % 120 < 90 ? "" : "sa");
                    if (inPhase == 1 && stage == null && trip > 0) {
                        // What a crew buys from its first hauls.
                        install(ComponentTrack.DRILL, Math.min(3, 1 + trip));
                        install(ComponentTrack.ENGINE, Math.min(3, 1 + trip));
                    }
                    if (inPhase > 400) {
                        if (number == 0 && !lit) {
                            lit = true;
                            System.out.println("[hitch] town lit: " + Terminals.powerOn(player));
                        }
                        enterShaft(dig, stage);
                    }
                }
                case "shaft_down" -> {
                    // A Hauler can roll a block onto the rim as it is set down: over the shaft again, until it falls.
                    if (stage != null && pod.getY() > dig.getY() - 2 && inPhase % 40 == 0 && inPhase <= 400) {
                        put(shaftX, pod.getY() + 0.5, shaftZ);
                        stuck = 0;
                    }
                    hold(falling ? "^" : "+");
                    // Down the dug shaft; from its foot each pilot has a bore of its own, a few blocks aside.
                    if (stage != null && pod.getY() < shaftFoot(stage) + 5 && pod.onGround()) {
                        go(stage.stage() == Stage.WRECK_FOUND && trip % 2 == 0 ? "to_wreck" : "crust");
                        leg = 0;
                    } else if (stage == null && pod.drilling()) {
                        go("drill_down");
                    } else if (stuck > 100) {
                        System.out.println("[hitch] " + number + " stuck in the shaft at " + pod.position());
                        go("drill_down");
                    }
                }
                case "crust" -> {
                    // The shaft ends over a layer's crust, which no drill takes sideways.
                    hold(falling ? "^+" : "+");
                    if (pod.getY() < shaftFoot(stage) - 9 && pod.onGround() || stuck > 200) {
                        go("spur");
                    }
                }
                case "spur" -> {
                    hold("w");
                    if (inPhase == 1) {
                        face(number);
                        spurY = pod.getY();
                    }
                    if (Math.abs(pod.getX() - shaftX) + Math.abs(pod.getZ() - shaftZ) > 6 || stuck > 120) {
                        boreX = pod.getX();
                        boreZ = pod.getZ();
                        System.out.println("[hitch] " + number + " bores at " + pod.position());
                        go("drill_down");
                    }
                }
                case "to_wreck" -> toWreck(stage);
                case "drill_down" -> {
                    if (pod.getY() <= target
                            || pod.getY()
                                    < CampaignBands.layer(CampaignBands.lastLayer())
                                                    .minY()
                                            + 12) {
                        hold("");
                        if (!tunnelled) {
                            // Once a trip: back here from a step aside, the charges already spent still count.
                            tunnelled = true;
                            blasts = 0;
                            turned = 0;
                        }
                        go("side_drill");
                    } else if (stuck > 60) {
                        blocked("drill_down");
                    } else {
                        hold(falling ? "^+" : "+");
                    }
                }
                case "blast" -> {
                    hold("");
                    if (inPhase > 160) {
                        go(afterBlast);
                    }
                }
                case "aside" -> {
                    hold("w");
                    if (inPhase > 20 * (2 + turned) || stuck > 40) {
                        go("drill_down");
                    }
                }
                case "side_drill" -> {
                    // Out into new ground, always the same way, so a long run reaches chunks nobody has built.
                    hold("w");
                    double out = Math.abs(pod.getX() - boreX) + Math.abs(pod.getZ() - boreZ);
                    if (stuck > 60 && blasts < 4) {
                        blocked("side_drill");
                    } else if (out > 40 + 24 * further() || stuck > 120 || inPhase > 20 * 75) {
                        System.out.println("[hitch] " + number + " side tunnel ended " + (int) out + " out at y "
                                + (int) pod.getY() + (stuck > 120 ? " (stuck)" : ""));
                        go("charge");
                    } else if (inPhase % 10 == 0) {
                        face(number);
                    }
                }
                case "charge" -> {
                    hold(inPhase < 10 ? "" : inPhase < 130 ? "s" : "");
                    if (inPhase == 5) {
                        System.out.println("[hitch] " + number + " charge: "
                                + PodCharge.set(pod, RepairTuning.DEFAULT, PodCharge.Kind.BLASTING)
                                        .map(Object::toString)
                                        .orElse("set"));
                    }
                    if (inPhase > 260) {
                        go("cave_in");
                    }
                }
                case "cave_in" -> {
                    hold("");
                    if (inPhase == 1) {
                        player.stopRiding();
                    }
                    if (inPhase == 20) {
                        BlockPos feet = player.blockPosition();
                        System.out.println("[hitch] " + number + " cave-in over "
                                + CaveIns.looseRoof(server.overworld(), feet).size() + " loose blocks");
                        CaveIns.shake(server.overworld(), feet);
                    }
                    if (inPhase == 120) {
                        bolt();
                    }
                    if (inPhase > 160) {
                        go("climb");
                    }
                }
                case "climb" -> climb(dig);
                case "sell" -> {
                    hold("");
                    if (inPhase == 20) {
                        BlockPos terminal = Colony.anchor(server, ColonyAnchor.ORE_PROCESSOR)
                                .orElseThrow();
                        put(terminal.getX() + 4.5, terminal.getY() + 0.5, terminal.getZ() + 0.5 + (number - 1.5) * 3);
                    }
                    if (inPhase == 60) {
                        BlockPos terminal = Colony.anchor(server, ColonyAnchor.ORE_PROCESSOR)
                                .orElseThrow();
                        System.out.println("[hitch] " + number + " sells: " + Terminals.open(player, terminal) + " "
                                + Terminals.act(player, terminal, OreProcessor.SELL_CARGO, new CompoundTag())
                                + " hold " + pod.cargo().occupied());
                    }
                    if (inPhase > 100) {
                        trip++;
                        put(
                                dig.getX() + 0.5 + SIDES[number][0] * 7,
                                dig.getY() + 1.1,
                                dig.getZ() + 0.5 + SIDES[number][1] * 7);
                        go(trip % 2 == 1 && number < EXPLORERS ? "far_drive" : "town_drive");
                    }
                }
                case "far_drive" -> {
                    // Over the surface on the rotor, a minute straight out over ground nobody has built, and back.
                    if (inPhase == 1) {
                        // Off the pad straight up: a roof of the town stands over the way out to one side.
                        put(pod.getX(), 105, pod.getZ());
                    }
                    boolean out = inPhase < 20 * 60;
                    double left = SIDES[number][0] != 0
                            ? Math.abs(pod.getX() - dig.getX())
                            : Math.abs(pod.getZ() - dig.getZ());
                    if (!out && (left < 10 || inPhase > 20 * 150)) {
                        System.out.println(
                                "[hitch] " + number + " far drive over, " + (int) left + " blocks from the yard");
                        go("town_drive");
                        break;
                    }
                    if (inPhase == 20 * 60) {
                        System.out.println("[hitch] " + number + " far drive turns " + (int) left + " blocks out");
                    }
                    face(out ? number : number ^ 1);
                    hold(pod.getY() < 110 ? "w+^" : "w+");
                }
                default -> throw new IllegalStateException(phase);
            }
        }

        private void install(ComponentTrack track, int tier) {
            Charters.readableCharterOf(server, player.getUUID()).ifPresent(charter -> {
                if (PodComponents.registration(pod).isEmpty()) {
                    PodComponents.register(pod, charter.id());
                }
                PodComponents.install(pod, ComponentItems.mint(server, track, tier, charter.id()));
            });
        }

        private int shaftFoot(StartData.Started stage) {
            if (stage == null) {
                return Integer.MAX_VALUE / 2;
            }
            return switch (stage.stage()) {
                        case LAYER_2, WRECK_FOUND -> CampaignBands.LAYER_1.minY();
                        case LAYER_3 -> CampaignBands.LAYER_2.minY();
                        case LAYER_4 -> CampaignBands.LAYER_3.minY();
                        case LAYER_5 -> CampaignBands.LAYER_4.minY();
                        case LAYER_4_BOTTOM -> CampaignBands.LAYER_4.minY() + 60;
                    }
                    + 4;
        }

        /** How far a trip goes past the first one's end: a pilot who stays in the crew's shafts never goes further. */
        private int further() {
            return number < EXPLORERS ? trip : 0;
        }

        /** Over the stage's shaft, or the bot's own last bore, or new ground. */
        private void enterShaft(BlockPos dig, StartData.Started stage) {
            blasts = 0;
            turned = 0;
            tunnelled = false;
            face(number);
            if (stage != null && stage.shaft().isPresent()) {
                double half = crewWidth / 2.0 - (crewWidth - 1) / 2;
                shaftX = stage.shaft().get().getX() + half;
                shaftZ = stage.shaft().get().getZ() + half;
                target = shaftFoot(stage) - 24 - 14 * further() - 5 * number;
                put(shaftX, stage.shaft().get().getY() + 1.2 + number * 4, shaftZ);
                go("shaft_down");
            } else {
                shaftX = dig.getX() + SIDES[number][0] * 6;
                shaftZ = dig.getZ() + SIDES[number][1] * 6;
                target = -80 - 45 * further() - 6 * number;
                boreX = shaftX;
                boreZ = shaftZ;
                put(shaftX, dig.getY() + 1.2, shaftZ);
                go(trip == 0 ? "drill_down" : "shaft_down");
            }
        }

        /** Through the passage a later start digs to the Prospector's wreck: to its corner, along to its end, and in. */
        private void toWreck(StartData.Started stage) {
            StructureSite site = LayerStructures.prospector(server.overworld()).orElseThrow();
            BlockPos origin = site.origin();
            // The middle of the passage, which is as wide as the crew pod: StageShaft.passage.
            double half = crewWidth / 2.0 - (crewWidth - 1) / 2;
            double x = origin.getX() + half;
            double z = origin.getZ() + half;
            double[][] stops = site.alongZ()
                    ? new double[][] {{shaftX, z + 25}, {x, z + 25}, {x, z + 14}}
                    : new double[][] {{x + 25, shaftZ}, {x + 25, z}, {x + 14, z}};
            double dx = stops[leg][0] - pod.getX();
            double dz = stops[leg][1] - pod.getZ();
            if (Math.abs(dx) < 1 && Math.abs(dz) < 1 || (stuck > 200)) {
                System.out.println("[hitch] " + number + " wreck leg " + leg + (stuck > 200 ? " stuck" : " done")
                        + " at " + pod.position() + ", ahead "
                        + server.overworld().getBlockState(pod.blockPosition().relative(pod.getDirection(), 2)));
                // The passage is no wider than the bore: the last part of a block, so the pod turns the corner clear.
                if (stuck <= 200) {
                    put(stops[leg][0], pod.getY(), stops[leg][1]);
                }
                stuck = 0;
                if (++leg == stops.length) {
                    boreX = pod.getX();
                    boreZ = pod.getZ();
                    go("drill_down");
                }
                return;
            }
            face(Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? 0 : 1) : (dz > 0 ? 2 : 3));
            hold("w+");
        }

        /** Stopped by Densestone, which the drill refuses: a charge, as a pilot sets one, and if that fails, round it. */
        private void blocked(String then) {
            if (blasts < 4) {
                blasts++;
                boolean set = PodCharge.set(pod, RepairTuning.DEFAULT, PodCharge.Kind.BLASTING)
                        .isEmpty();
                System.out.println(
                        "[hitch] " + number + " blocked in " + then + " at " + pod.position() + ", charge set: " + set);
                if (set) {
                    afterBlast = then;
                    go("blast");
                    return;
                }
            }
            aside();
        }

        /** A roof bolt over the player's head, set with the driver as a player sets one. */
        private void bolt() {
            BlockPos roof = player.blockPosition().above(2);
            while (roof.getY() < player.getY() + 5
                    && server.overworld().getBlockState(roof).isAir()) {
                roof = roof.above();
            }
            player.getInventory().add(new ItemStack(RepairRegistry.item(Consumable.BOLT), 4));
            ItemStack driver = new ItemStack(RepairRegistry.item(Consumable.BOLT_DRIVER));
            player.setItemInHand(InteractionHand.MAIN_HAND, driver);
            System.out.println("[hitch] " + number + " bolt: "
                    + driver.useOn(new UseOnContext(
                                    player,
                                    InteractionHand.MAIN_HAND,
                                    new BlockHitResult(
                                            Vec3.atCenterOf(roof).add(0, -0.5, 0), Direction.DOWN, roof, false)))
                            .getClass()
                            .getSimpleName());
        }

        private void aside() {
            face(number + ++turned);
            go("aside");
        }

        private void climb(BlockPos dig) {
            // Back down the tunnel, then the rotor. The way back through a drilled tunnel is dug ground: nothing new
            // loads on it, so the pod is put at the shaft's foot when it is not there within its time.
            if (inPhase == 1) {
                homeX = boreX;
                homeZ = boreZ;
            }
            if (boreX != shaftX || boreZ != shaftZ) {
                StartData.Started stage = StartData.get(server).started().orElseThrow();
                if (pod.getY() >= spurY - 0.5 || (stuck > 100 && inPhase > 500)) {
                    // Along the spur, a few blocks of ground that is loaded already, to the shaft.
                    boreX = homeX = shaftX;
                    boreZ = homeZ = shaftZ;
                    put(shaftX, Math.max(spurY, pod.getY()) + 0.1, shaftZ);
                    stuck = 0;
                }
            }
            double dx = homeX - pod.getX();
            double dz = homeZ - pod.getZ();
            if (Math.abs(dx) + Math.abs(dz) > 0.7 && inPhase < 20 * 25) {
                face(number + (number % 2 == 0 ? 1 : -1));
                hold("w+");
                return;
            }
            if (Math.abs(dx) + Math.abs(dz) > 0.05) {
                put(homeX, pod.getY(), homeZ);
            }
            hold("^");
            if (pod.getY() > dig.getY() + 2) {
                hold("");
                go("sell");
            } else if (stuck > 100) {
                System.out.println("[hitch] " + number + " stuck in the climb at " + pod.position() + ", lifted home");
                put(shaftX, dig.getY() + 3, shaftZ);
                go("sell");
            }
        }

        /** Answers what a client would, and drops the rest. */
        void network() {
            player.hasChangedDimension();
            connection.tick();
            channel.flushOutbound();
            for (Object out = channel.readOutbound(); out != null; out = channel.readOutbound()) {
                if (out instanceof ClientboundChunkBatchFinishedPacket) {
                    player.connection.handleChunkBatchReceived(new ServerboundChunkBatchReceivedPacket(10f));
                } else if (out instanceof ClientboundKeepAlivePacket alive) {
                    player.connection.handleKeepAlive(new ServerboundKeepAlivePacket(alive.getId()));
                } else if (out instanceof ClientboundSystemChatPacket said
                        && said.overlay()
                        && told.add(said.content().getString())
                        && told.size() < 60) {
                    System.out.println("[hitch] " + number + " reads in " + phase + ": "
                            + said.content().getString());
                } else if (out instanceof ClientboundPlayerPositionPacket moved) {
                    player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(
                            moved.id(),
                            player.getX(),
                            player.getY(),
                            player.getZ(),
                            player.getYRot(),
                            player.getXRot()));
                }
            }
        }

        String report() {
            Vec3 at = pod == null ? player.position() : pod.position();
            Vec3 speed = pod == null ? Vec3.ZERO : pod.getDeltaMovement();
            moved = pod != null && at.distanceToSqr(last) > 1e-6 && at.distanceToSqr(last) < 25;
            last = at;
            String label = phase.equals("climb") && at.y > 20 ? "climb_top" : phase;
            return String.format(
                    Locale.ROOT, "%s,%d,%.2f,%.2f,%.2f,%.3f", label, moved ? 1 : 0, at.x, at.y, at.z, speed.length());
        }
    }
}
