package io.github.pkeppeler.deepcharter.handbook.placed;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerTuning;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowTuning;
import io.github.pkeppeler.deepcharter.handbook.HandbookRegistry;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote.By;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData.Place;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData.Sheet;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.layer.MinersLampBlock;
import io.github.pkeppeler.deepcharter.layer.Mole0117Block;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * Sets the Notes of layers 3 to 5 while people play (#2760, ADR 0326), each once for a charter, as its crew comes near
 * the Note's zone: beside the way they are going, on ground nobody has explored and nobody can see now. So a world that
 * exists gets them too, in what is left of it. A look every few ticks tries one place for one Note, reads only chunks
 * that are loaded, and loads none.
 */
public final class NotePlacer {
    /** Blocks kept past the ground of the Undertow's fight, which begins at the Lymphium. */
    private static final int LAIR_MARGIN = 16;

    /**
     * Blocks from the middle of a clearing of the Halls that are the Great Listener's: its floor is 20, and a stride.
     */
    private static final int LISTENER_REACH = GreatListenerTuning.DEFAULT.lair().radius() + 3;

    /** Where a crew has been lately: a place every second, for ten of them. */
    private static final int TRAIL_TICKS = 20;

    private static final int TRAIL_LENGTH = 10;

    /** A crew that went this far across the ground in that time goes sideways. */
    private static final double SIDEWAYS = 8;

    /** Rows a crew has gone down in the last three seconds, at least, that is on its way down. */
    private static final double SINKING = 1;

    /** Blocks from a pod's middle to the rock beside its bore: the widest bore is four. */
    private static final int BORE_WALL = 4;

    /** Rows a floor lies under a crew, at least, for them to come down to it. */
    private static final int BELOW = 12;

    /** Turns off a crew's way, in degrees, tried one after another. */
    private static final int[] TURNS = {0, 25, -25, 50, -50, 80, -80};

    /** Places on the ground that one look judges in full. */
    private static final int JUDGED = 6;

    /** And for MOLE-0117, of the few that hold it. */
    private static final int MOLES_JUDGED = 24;

    /** Blocks by which the ring round a crew widens with each look in vain. */
    private static final int RING_STEP = 4;

    /** Blocks from a convoy pod's middle to a sheet beside it: one clear of its side. */
    private static final int BESIDE_POD = 2;

    /** Pods are looked for when a crew is this near the line. */
    private static final int CONVOY_NEAR = 128;

    private static final int LAID = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** The placer of each level, server thread only. */
    private static final Map<ServerLevel, NotePlacer> PLACERS = new HashMap<>();

    /** One Note that one charter has yet to find. */
    private record Due(Charter charter, PlacedNote note, List<ServerPlayer> crew, long now) {
        Key key() {
            return new Key(charter.id(), note);
        }
    }

    private record Key(CharterId charter, PlacedNote note) {}

    /** Looks in vain, when the last was, and when the next may be: seldom, where a whole zone has been walked. */
    private record Vain(int looks, long last, long next) {
        static final Vain NONE = new Vain(0, Long.MIN_VALUE, Long.MIN_VALUE);

        Vain another(long now, PlacedNotesTuning tuning) {
            int over = Math.max(0, looks + 1 - tuning.eagerLooks());
            return new Vain(looks + 1, now, now + Math.min(tuning.mostPause(), (long) over * tuning.lookTicks()));
        }
    }

    /** The rounds of crackles in this visit, and when the last began. A visit that is over has no round left. */
    private record Heard(int rounds, long last) {}

    /** A crew's way past a place: the column, and the floor it comes down to there, if there is one. */
    private record Way(BlockPos column, Optional<Integer> floor, boolean down, int top) {}

    private final ServerLevel level;
    private final PlacedNotesTuning tuning = PlacedNotesTuning.DEFAULT;
    private final NoteGround ground;
    private final Explorers explorers;
    private final RandomSource random = RandomSource.create();
    /** The columns beside a way in which a Note may lie, and those in which MOLE-0117 may, the nearest first. */
    private final List<BlockPos> ring;

    private final List<BlockPos> moleRing;
    private final Map<UUID, Deque<Vec3>> trails = new HashMap<>();
    private final Map<Key, Vain> looks = new HashMap<>();
    /** What each charter has heard of the radio in its MOLE-0117. */
    private final Map<CharterId, Heard> heard = new HashMap<>();

    private int turn;
    private int searches;

    // test-seam: a test runs one of its own in the level all tests share
    public NotePlacer(ServerLevel level) {
        this.level = level;
        this.ground = new NoteGround(level);
        this.explorers = new Explorers(level);
        this.ring = ring(tuning.nearest(), tuning.farthest());
        this.moleRing = ring(tuning.nearest(), tuning.moleFarthest());
        moleRing.sort(Comparator.comparingDouble(column -> column.distSqr(BlockPos.ZERO)));
    }

    private static List<BlockPos> ring(int nearest, int farthest) {
        List<BlockPos> ring = new ArrayList<>();
        for (int dx = -farthest; dx <= farthest; dx++) {
            for (int dz = -farthest; dz <= farthest; dz++) {
                double off = Math.hypot(dx, dz);
                if (off >= nearest && off <= farthest) {
                    ring.add(new BlockPos(dx, 0, dz));
                }
            }
        }
        return ring;
    }

    public static void init() {
        MoleRadioPayload.register();
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> PLACERS.clear());
        ServerPlayerEvents.LEAVE.register(player -> PLACERS.values().forEach(placer -> placer.left(player.getUUID())));
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            // The world itself: a campaign is its overworld, and any other level of that type is a test's.
            if (level.dimension() == Level.OVERWORLD
                    && LayerChain.isCampaign(level)
                    && level.getServer().getTickCount() % PlacedNotesTuning.DEFAULT.lookTicks() == 0
                    && !level.players().isEmpty()) {
                PLACERS.computeIfAbsent(level, NotePlacer::new).look(level.players(), level.getGameTime());
            }
        });
    }

    /** {@code player} leaves, and their map has been saved: what they explored until now is read from that. */
    // test-seam: a test has a placer of its own, which the event does not reach
    public void left(UUID player) {
        explorers.left(player);
    }

    /** The places within {@code blocks} across of a MOLE-0117 of {@code level}, at any height of Black Water. */
    public static Predicate<BlockPos> byMole(ServerLevel level, double blocks) {
        List<Vec3> moles = PlacedNotesData.readable(level.getServer()).stream()
                .flatMap(data -> data.moles().stream())
                .map(Sheet::at)
                .filter(at -> at.dimension().equals(level.dimension()))
                .map(at -> middle(PlacedNote.MOLE, at.pos()))
                .toList();
        if (moles.isEmpty()) {
            return pos -> false;
        }
        Zones.Span rows = PlacedNote.MOLE.rows(LayerChain.campaignLayers(level).get(PlacedNote.MOLE.layer() - 1));
        return pos -> pos.getY() >= rows.low()
                && pos.getY() <= rows.high()
                && moles.stream()
                        .anyMatch(mole -> Math.hypot(pos.getX() + 0.5 - mole.x, pos.getZ() + 0.5 - mole.z) <= blocks);
    }

    /** One look at the tick {@code now}, for the charters of {@code players}. A tick callback, so it never throws. */
    // test-seam: a test's players are in a level that the tick leaves alone
    public void look(List<ServerPlayer> players, long now) {
        try {
            MinecraftServer server = level.getServer();
            Optional<PlacedNotesData> data = PlacedNotesData.readable(server);
            List<ServerPlayer> crew = players.stream()
                    .filter(player -> !player.isSpectator() && !player.isCreative())
                    .toList();
            if (data.isEmpty() || crew.isEmpty()) {
                return;
            }
            crew.forEach(this::follow);
            List<Due> due = new ArrayList<>();
            byCharter(server, crew).forEach((charter, members) -> tend(data.get(), charter, members, now, due));
            if (!due.isEmpty() && explorers.isReady()) {
                search(data.get(), due.get(Math.floorMod(turn++, due.size())));
            }
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error(
                    "The Notes of {} could not be looked after",
                    level.dimension().identifier(),
                    e);
        }
    }

    /** Whether it knows what everybody has explored: before, it looks for no place. */
    // test-seam: a world that thousands of tests' players have been in has as many maps to read first
    public boolean isReady() {
        return explorers.isReady();
    }

    /** How often it has looked for a place so far. */
    // test-seam: a test tells a look in vain from none, and counts them
    public int searches() {
        return searches;
    }

    private void follow(ServerPlayer player) {
        if (level.getServer().getTickCount() % TRAIL_TICKS < tuning.lookTicks()) {
            Deque<Vec3> trail = trails.computeIfAbsent(player.getUUID(), id -> new ArrayDeque<>());
            trail.addFirst(player.position());
            if (trail.size() > TRAIL_LENGTH) {
                trail.removeLast();
            }
        }
    }

    private static Map<Charter, List<ServerPlayer>> byCharter(MinecraftServer server, List<ServerPlayer> crew) {
        Map<Charter, List<ServerPlayer>> charters = new LinkedHashMap<>();
        for (ServerPlayer player : crew) {
            Charters.readableCharterOf(server, player.getUUID())
                    .ifPresent(charter -> charters.computeIfAbsent(charter, any -> new ArrayList<>())
                            .add(player));
        }
        return charters;
    }

    /** Looks after what is set for {@code charter}, and adds what is due to it now to {@code due}. */
    private void tend(PlacedNotesData data, Charter charter, List<ServerPlayer> crew, long now, List<Due> due) {
        for (PlacedNote note : PlacedNote.values()) {
            data.place(charter.id(), note)
                    .ifPresent(known -> known.old().forEach(old -> clearAway(data, charter.id(), note, old)));
            if (Notes.hasFound(level.getServer(), charter.id(), note.id())) {
                continue;
            }
            Optional<Place> place = data.place(charter.id(), note);
            if (place.isPresent()
                    && !place.get().met()
                    && isMet(note, place.get().sheet())) {
                data.put(charter.id(), note, place.get().meet());
                continue;
            }
            if (note.by() == By.MOLE) {
                place.ifPresent(known -> sound(charter.id(), known.sheet(), crew, now));
            }
            List<ServerPlayer> there =
                    crew.stream().filter(player -> isComing(note, player)).toList();
            if (!there.isEmpty() && (place.isEmpty() || isWanted(note, place.get()))) {
                Due one = new Due(charter, note, there, now);
                if (now >= vain(one).next()) {
                    due.add(one);
                }
            }
        }
    }

    /**
     * Whether {@code player} is in the Note's zone, or on the way down to it: one who explores the hall over it may go
     * down anywhere yet.
     */
    private boolean isComing(PlacedNote note, ServerPlayer player) {
        Zones.Span rows = rows(note);
        int y = player.getBlockY();
        if (y < rows.low() || y > rows.high() + tuning.approachRows()) {
            return false;
        }
        if (note.by() == By.CONVOY && !isByConvoy(player)) {
            return false;
        }
        if (y <= rows.high()) {
            return true;
        }
        Vec3 gone = gone(player, 3);
        return gone.y <= -SINKING && !isSideways(gone) && isInBore(player);
    }

    /** How far {@code player} has come in the last {@code seconds}, as far back as is known. */
    private Vec3 gone(ServerPlayer player, int seconds) {
        Vec3 now = player.position();
        return Optional.ofNullable(trails.get(player.getUUID())).stream()
                .flatMap(Deque::stream)
                .limit(seconds)
                .reduce((newer, older) -> older)
                .map(now::subtract)
                .orElse(Vec3.ZERO);
    }

    /** Whether rock stands close round {@code player}: past a pod's own bore, and nearer than a hall's walls. */
    private boolean isInBore(ServerPlayer player) {
        BlockPos at = player.blockPosition();
        return Direction.Plane.HORIZONTAL.stream()
                        .filter(way -> !ground.isOpen(at.relative(way, BORE_WALL)))
                        .count()
                >= 3;
    }

    private static boolean isSideways(Vec3 gone) {
        return Math.hypot(gone.x, gone.z) > SIDEWAYS;
    }

    private boolean isByConvoy(ServerPlayer player) {
        BlockPos at = player.blockPosition().atY(0);
        return ConvoyNine.line(level).stops().stream()
                .anyMatch(stop -> new BlockPos(stop.x(), 0, stop.z()).closerThan(at, CONVOY_NEAR));
    }

    private Zones.Span rows(PlacedNote note) {
        return note.rows(LayerChain.campaignLayers(level).get(note.layer() - 1));
    }

    /** Whether somebody, of whatever charter, is by the sheet and could see it. */
    private boolean isMet(PlacedNote note, Sheet sheet) {
        Vec3 at = middle(note, sheet.at().pos());
        return level.players().stream()
                .anyMatch(player -> !player.isSpectator()
                        && player.getEyePosition().closerThan(at, tuning.metBlocks())
                        && ground.isInView(player.getEyePosition(), at));
    }

    private static Vec3 middle(PlacedNote note, BlockPos at) {
        return note.by() == By.MOLE
                ? Vec3.atLowerCornerWithOffset(at, Mole0117Block.SIDE / 2.0, Mole0117Block.HEIGHT + 0.1, 1)
                : Vec3.atBottomCenterOf(at).add(0, 0.2, 0);
    }

    /**
     * Whether a Note that was set is to be set again: it is gone, by a command or a hand in creative, or nobody met it
     * and the crews have gone another way. MOLE-0117 never wanders.
     */
    private boolean isWanted(PlacedNote note, Place place) {
        BlockPos at = place.sheet().at().pos();
        if (ground.canRead(at, 1) && !isStill(note, place.sheet())) {
            return true;
        }
        return note.by() != By.MOLE
                && !place.met()
                && place.moves() < tuning.mostMoves()
                && !(note.by() == By.CONVOY && isByPod(at))
                && isAlone(note, at);
    }

    /** Whether {@code at} is beside a place of the convoy's line: the sheet there is where it belongs, met or not. */
    private boolean isByPod(BlockPos at) {
        return ConvoyNine.line(level).stops().stream()
                .anyMatch(
                        stop -> Math.max(Math.abs(stop.x() - at.getX()), Math.abs(stop.z() - at.getZ())) <= BESIDE_POD);
    }

    /**
     * Whether nobody is over, under or near {@code at}, nor near enough to make out a lamp there: a crew right over it
     * is on its way there.
     */
    private boolean isAlone(PlacedNote note, BlockPos at) {
        double away = Math.max(tuning.awayBlocks(), note.sight());
        return level.players().stream()
                .noneMatch(player -> Math.hypot(player.getX() - at.getX(), player.getZ() - at.getZ()) < away);
    }

    /** Whether the sheet lies there as it was set. Its chunk is loaded. */
    private boolean isStill(PlacedNote note, Sheet sheet) {
        BlockState state = ground.state(sheet.at().pos());
        return note.by() == By.MOLE
                ? state.is(LayerBlocks.MOLE_0117)
                : state.is(HandbookRegistry.NOTE) && state.getValue(NoteBlock.NOTE) == note.number();
    }

    /** Takes a sheet that nobody met, and its lamp, once nobody is near: each only as it was set. */
    private void clearAway(PlacedNotesData data, CharterId charter, PlacedNote note, Sheet old) {
        BlockPos at = old.at().pos();
        if (!ground.canRead(at, 2) || !isAlone(note, at)) {
            return;
        }
        if (isStill(note, old)) {
            takeAway(at);
        }
        old.lamp().filter(by -> ground.state(by).is(LayerBlocks.MINERS_LAMP)).ifPresent(this::takeAway);
        data.place(charter, note).ifPresent(place -> data.put(charter, note, place.without(old)));
    }

    private void takeAway(BlockPos at) {
        level.setBlock(at, (isWet(at) ? Blocks.WATER : Blocks.AIR).defaultBlockState(), LAID);
    }

    /**
     * The radio in MOLE-0117, for a crew that has not found its log: a round of crackles as somebody comes near, and
     * again each minute while anybody stays, a few times. Then it is silent for some minutes, and so it is for one who
     * leaves and comes back.
     */
    private void sound(CharterId charter, Sheet mole, List<ServerPlayer> crew, long now) {
        Vec3 at = middle(PlacedNote.MOLE, mole.at().pos());
        List<ServerPlayer> near = crew.stream()
                .filter(player -> player.position().closerThan(at, tuning.hearBlocks()))
                .toList();
        Heard before = heard.getOrDefault(charter, new Heard(0, now - tuning.hearAgain()));
        long since = now - before.last();
        if (near.isEmpty()) {
            if (crew.stream().noneMatch(player -> player.position().closerThan(at, tuning.hearLeaves()))) {
                heard.put(charter, new Heard(tuning.hearRounds(), before.last()));
            }
        } else if (since >= tuning.hearAgain()) {
            heard.put(charter, new Heard(1, now));
            near.forEach(player -> MoleRadioPayload.send(player, at));
        } else if (since >= tuning.hearRound() && before.rounds() < tuning.hearRounds()) {
            heard.put(charter, new Heard(before.rounds() + 1, now));
            near.forEach(player -> MoleRadioPayload.send(player, at));
        }
    }

    /** One look for a place, and the Note set there if it has one. */
    private void search(PlacedNotesData data, Due due) {
        PlacedNote note = due.note();
        CharterId charter = due.charter().id();
        searches++;
        if (explorers.isAnyUnreadable(due.charter().roster())) {
            return;
        }
        ServerPlayer member = due.crew().get(random.nextInt(due.crew().size()));
        Optional<Sheet> sheet = switch (note.by()) {
            case MOLE -> shared(data, member).or(() -> mole(note, due, member));
            case CONVOY -> besideConvoy(note, due, member);
            case LAMP -> sheet(note, due, look(due, member));
        };
        if (sheet.isEmpty()) {
            looks.put(due.key(), vain(due).another(due.now(), tuning));
            return;
        }
        looks.remove(due.key());
        data.put(
                charter,
                note,
                data.place(charter, note)
                        .map(place -> place.moveTo(sheet.get()))
                        .orElseGet(() -> Place.first(sheet.get())));
        DeepCharter.LOGGER.info(
                "Note N{} lies at {} for charter {}",
                note.number(),
                sheet.get().at().pos().toShortString(),
                due.charter().name());
    }

    private int tried(Due due) {
        return vain(due).looks();
    }

    /** A crew that comes back after a while starts anew: it may be somewhere else. */
    private Vain vain(Due due) {
        Vain vain = looks.getOrDefault(due.key(), Vain.NONE);
        return vain.last() + tuning.forgetTicks() < due.now() ? Vain.NONE : vain;
    }

    /** Where {@code member} is going, as this look has it: the next of several guesses. */
    private Optional<Way> look(Due due, ServerPlayer member) {
        Zones.Span rows = rows(due.note());
        int tried = tried(due);
        Vec3 from = member.position();
        Vec3 gone = gone(member, TRAIL_LENGTH);
        int top = Math.min(member.getBlockY(), rows.high());
        boolean sideways = isSideways(gone);
        if ((!sideways && tried % 2 == 0) || member.getBlockY() > rows.high()) {
            BlockPos column = member.blockPosition();
            Optional<Integer> floor = hallFloor(column, top, rows.low());
            return Optional.of(new Way(column, floor, true, top)).filter(way -> isBelow(way, member));
        }
        double angle = sideways
                ? Math.atan2(gone.z, gone.x) + Math.toRadians(TURNS[tried % TURNS.length])
                : random.nextDouble() * 2 * Math.PI;
        // Nearer first; past what can be seen where nothing hides a place that is near.
        int out = tried / TURNS.length % 2 == 0 ? tuning.ahead() : due.note().sight() + tuning.farthest();
        BlockPos column = BlockPos.containing(from.add(out * Math.cos(angle), 0, out * Math.sin(angle)));
        Optional<Integer> floor = hallFloor(column.above(tuning.wayRows()), top + tuning.wayRows(), rows.low())
                .filter(y -> Math.abs(y - member.getBlockY()) <= tuning.wayRows());
        return floor.map(y -> new Way(column, floor, false, y + tuning.wayRows()));
    }

    /** Whether a crew that comes straight down has all of {@code way} before it yet. */
    private static boolean isBelow(Way way, ServerPlayer member) {
        return way.floor().isEmpty() || way.floor().get() < member.getBlockY() - BELOW;
    }

    /** The first floor of a hall going down the column of {@code at} from {@code top}; its chunk must be loaded. */
    private Optional<Integer> hallFloor(BlockPos at, int top, int low) {
        if (!ground.canRead(at, tuning.farthest() + tuning.untouched())) {
            return Optional.empty();
        }
        int open = 0;
        for (int y = top; y >= low; y--) {
            if (ground.isOpen(at.atY(y))) {
                open++;
            } else {
                if (open >= tuning.hallRows()) {
                    return Optional.of(y + 1);
                }
                open = 0;
            }
        }
        return Optional.empty();
    }

    /** The floors beside {@code way} from which it is seen, those nearest its own floor first. */
    private List<BlockPos> beside(PlacedNote note, Way way, int tried) {
        boolean mole = note.by() == By.MOLE;
        int farthest = mole ? tuning.moleFarthest() : tuning.farthest();
        if (!ground.canRead(way.column(), farthest + tuning.untouched())) {
            return List.of();
        }
        Zones.Span rows = rows(note);
        int low = way.down() ? rows.low() : Math.max(rows.low(), way.top() - 2 * tuning.wayRows());
        // The Mole needs more ground than a sheet and has to lie somewhere: all of them for it, the next few each time.
        List<BlockPos> columns = IntStream.range(0, mole ? tuning.moleColumns() : tuning.columns())
                .mapToObj(one -> mole
                        ? moleRing.get((tried / 2 * tuning.moleColumns() + one) % moleRing.size())
                        : ring.get(random.nextInt(ring.size())))
                .map(way.column()::offset)
                .toList();
        return floors(
                columns,
                Math.min(way.top(), rows.high()),
                low,
                way.down() ? tuning.hallRows() : 3,
                way.floor().orElse(way.top()));
    }

    /**
     * The floors in {@code columns} under {@code open} open rows or more, those nearest the row {@code wanted} first.
     */
    private List<BlockPos> floors(List<BlockPos> columns, int top, int low, int open, int wanted) {
        List<BlockPos> floors = new ArrayList<>();
        for (BlockPos at : columns) {
            int free = 0;
            for (int y = top; y >= low; y--) {
                if (ground.isOpen(at.atY(y))) {
                    free++;
                    continue;
                }
                if (free >= open) {
                    floors.add(at.atY(y + 1));
                }
                free = 0;
            }
        }
        floors.sort(Comparator.comparingInt(at -> Math.abs(at.getY() - wanted)));
        return floors;
    }

    /** Whether a Note at {@code at} is in plain view of a crew's eyes as they come by on {@code way}. */
    private boolean isSeenFrom(Way way, PlacedNote note, BlockPos at) {
        BlockPos eye = way.column().atY(at.getY() + 2);
        return ground.isOpen(eye) && ground.isClear(Vec3.atCenterOf(eye), middle(note, at));
    }

    /** A sheet with its lamp beside {@code way}, set. */
    private Optional<Sheet> sheet(PlacedNote note, Due due, Optional<Way> way) {
        boolean seenWillDo = tried(due) >= tuning.patientLooks();
        return way.stream()
                .flatMap(one -> beside(note, one, tried(due)).stream()
                        .filter(ground::holdsSheet)
                        .limit(JUDGED)
                        .filter(at -> isSeenFrom(one, note, at)))
                .filter(at -> isFree(note, at, seenWillDo))
                .flatMap(at -> ground.lampBeside(at, way.orElseThrow().column().atY(at.getY())).stream()
                        .map(lamp -> lay(note, at, lamp)))
                .findFirst();
    }

    /** Whether a Note may come at {@code at} now: on the world's own ground, that nobody knows and nobody can see. */
    private boolean isFree(PlacedNote note, BlockPos at, boolean seenWillDo) {
        return !isInLair(note, at)
                && ground.isUntouched(at, tuning.untouched())
                && !isKnown(at, seenWillDo)
                && isVacant(note, at)
                && !isInSight(note, middle(note, at));
    }

    /** Whether no pod and no creature is where the Note or its lamp will be, nor round where the Mole will be. */
    private boolean isVacant(PlacedNote note, BlockPos at) {
        return note.by() == By.MOLE
                ? ground.isVacant(
                        at, at.offset(Mole0117Block.SIDE - 1, Mole0117Block.HEIGHT - 1, Mole0117Block.SIDE - 1), 2)
                : ground.isVacant(at, at, 1);
    }

    /**
     * Whether a creature has its place there, or may get it. The Great Listener only ever lies in the middle of a
     * clearing, two chunks by two, in which no spire grows.
     */
    private boolean isInLair(PlacedNote note, BlockPos at) {
        return switch (note) {
            // The floor of its lair shuts off the wells below it, so the zone under the Halls counts too.
            case HALLS, PRINTOUT ->
                ChunkPos.rangeClosed(ChunkPos.containing(at), 3)
                        .filter(chunk -> isClearing(chunk) && isClearing(new ChunkPos(chunk.x() + 1, chunk.z() + 1)))
                        .map(corner -> new BlockPos(corner.getMinBlockX() + 16, at.getY(), corner.getMinBlockZ() + 16))
                        .anyMatch(middle -> middle.distChessboard(at) <= LISTENER_REACH);
            case BASIN -> {
                BlockPos node = ConvoyNine.head(level, at.getY());
                double clear = UndertowTuning.DEFAULT.lairBlocks() + LAIR_MARGIN;
                yield node.closerThan(at, clear);
            }
            case MEMO, SPORES, HYMN, MOLE -> false;
        };
    }

    private boolean isClearing(ChunkPos chunk) {
        return CrystalSpireFeature.clearing(level.getSeed(), chunk);
    }

    /**
     * Whether somebody has explored {@code at}. The best scanner shows all of the ground round its pod, so for its crew
     * nothing is new: after looks enough it will do that nobody has been near.
     */
    private boolean isKnown(BlockPos at, boolean seenWillDo) {
        return seenWillDo ? explorers.haveBeenNear(at, tuning.walked()) : explorers.haveSeen(at);
    }

    private boolean isInSight(PlacedNote note, Vec3 at) {
        return level.players().stream()
                .anyMatch(player -> player.getEyePosition().closerThan(at, note.sight())
                        && ground.isInView(player.getEyePosition(), at));
    }

    /** Sets the Note, and its lamp, in the look that judged the ground. */
    private Sheet lay(PlacedNote note, BlockPos at, BlockPos lamp) {
        level.setBlock(at, NoteBlock.stateOf(note.number()).setValue(NoteBlock.WATERLOGGED, isWet(at)), LAID);
        level.setBlock(
                lamp,
                LayerBlocks.MINERS_LAMP.defaultBlockState().setValue(MinersLampBlock.WATERLOGGED, isWet(lamp)),
                LAID);
        LightSync.holdSendUntilLit(level, ChunkPos.containing(at));
        LightSync.holdSendUntilLit(level, ChunkPos.containing(lamp));
        return new Sheet(GlobalPos.of(level.dimension(), at), Optional.of(lamp));
    }

    private boolean isWet(BlockPos at) {
        return !ground.state(at).getFluidState().isEmpty();
    }

    /**
     * The hymn sheet, beside the first pod behind the head whose ground nobody has explored. By the common rule where
     * no pod is, in a world whose road was made before the convoy, or all of them have been seen.
     */
    private Optional<Sheet> besideConvoy(PlacedNote note, Due due, ServerPlayer member) {
        ConvoyNine.Line line = ConvoyNine.line(level);
        Zones.Span rows = rows(note);
        List<ConvoyNine.Stop> followers = line.stops().subList(1, line.stops().size());
        for (ConvoyNine.Stop stop : followers) {
            BlockPos column = new BlockPos(stop.x(), rows.low(), stop.z());
            if (!ground.canRead(column, tuning.untouched()) || !ground.hasEntities(column, column, BESIDE_POD + 1)) {
                // It may be the one, once it is there with whoever is by it: a sheet beside a later pod never moves.
                return Optional.empty();
            }
            Optional<BlockPos> pod = BlockPos.betweenClosedStream(column, column.atY(rows.high()))
                    .filter(at -> ground.state(at).is(LayerBlocks.DROWNED_POD))
                    .map(BlockPos::immutable)
                    .findFirst();
            if (pod.isEmpty()) {
                continue;
            }
            List<BlockPos> sides = List.of(
                    pod.get().relative(stop.facing().getClockWise(), BESIDE_POD),
                    pod.get().relative(stop.facing().getCounterClockWise(), BESIDE_POD));
            List<BlockPos> fresh = sides.stream()
                    .flatMap(side -> BlockPos.betweenClosedStream(side.below(2), side.above(2))
                            .map(BlockPos::immutable))
                    .filter(at -> ground.holdsSheet(at)
                            && !explorers.haveSeen(at)
                            && ground.isUntouched(at, tuning.untouched())
                            && isVacant(note, at))
                    .filter(at -> ground.lampBeside(at, column).isPresent())
                    .toList();
            if (!fresh.isEmpty()) {
                // One that somebody looks at now waits.
                return fresh.stream()
                        .filter(at -> !isInSight(note, middle(note, at)))
                        .flatMap(at -> ground.lampBeside(at, column).map(lamp -> lay(note, at, lamp)).stream())
                        .findFirst();
            }
        }
        return sheet(note, due, look(due, member));
    }

    /** MOLE-0117 of another charter that lies near enough to {@code member}. */
    private Optional<Sheet> shared(PlacedNotesData data, ServerPlayer member) {
        return data.moles().stream()
                .filter(mole -> mole.at().dimension().equals(level.dimension())
                        && mole.at()
                                .pos()
                                .atY(member.getBlockY())
                                .closerThan(member.blockPosition(), tuning.moleShared())
                        && (!ground.canRead(mole.at().pos(), 1) || isStill(PlacedNote.MOLE, mole)))
                .findFirst();
    }

    /** MOLE-0117 beside the way of {@code member}, or, once no place there will do, anywhere round them, set. */
    private Optional<Sheet> mole(PlacedNote note, Due due, ServerPlayer member) {
        int tried = tried(due);
        Stream<BlockPos> beside = look(due, member).stream()
                .flatMap(one -> beside(note, one, tried).stream()
                        .filter(ground::holdsMole)
                        .limit(MOLES_JUDGED)
                        .filter(at -> isSeenFrom(one, note, at)));
        return Stream.concat(beside, tried < tuning.moleLooks() ? Stream.of() : round(note, member, tried))
                .filter(at -> isFree(note, at, tried >= tuning.patientLooks()) && !explorers.haveBeenIn(under(at)))
                .findFirst()
                .map(this::layMole);
    }

    /**
     * Places for MOLE-0117 round {@code member}, farther out the longer it is looked for: they need not come by it, for
     * a wreck locator leads there. Ahead of them on their way down, and in all of the zone after a while.
     */
    private Stream<BlockPos> round(PlacedNote note, ServerPlayer member, int tried) {
        Zones.Span rows = rows(note);
        int reach = Math.min(tuning.moleRing(), tuning.moleFarthest() + RING_STEP * (tried - tuning.moleLooks()));
        BlockPos from = member.blockPosition();
        List<BlockPos> columns = Stream.generate(() -> from.offset(
                        random.nextIntBetweenInclusive(-reach, reach),
                        0,
                        random.nextIntBetweenInclusive(-reach, reach)))
                .limit(tuning.moleColumns())
                .filter(at -> Math.hypot(at.getX() - from.getX(), at.getZ() - from.getZ()) <= reach)
                .filter(at -> ground.canRead(at, tuning.untouched()))
                .toList();
        int top = tried >= tuning.patientLooks() ? rows.high() : Math.min(rows.high(), from.getY() + tuning.wayRows());
        return floors(columns, top, rows.low(), tuning.hallRows(), from.getY()).stream()
                .filter(ground::holdsMole)
                .limit(JUDGED);
    }

    /** The cells under a Mole at {@code corner} and one block round it, down to the layer's floor. */
    private BoundingBox under(BlockPos corner) {
        int floor = LayerChain.campaignLayers(level)
                .get(PlacedNote.MOLE.layer() - 1)
                .minY();
        return BoundingBox.fromCorners(
                corner.offset(-1, 0, -1).atY(floor), corner.offset(Mole0117Block.SIDE, -1, Mole0117Block.SIDE));
    }

    private Sheet layMole(BlockPos corner) {
        Direction facing = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        Mole0117Block.cells(corner, facing, isWet(corner)).forEach((at, state) -> level.setBlock(at, state, LAID));
        LightSync.holdSendUntilLit(
                level, corner, corner.offset(Mole0117Block.SIDE - 1, Mole0117Block.HEIGHT, Mole0117Block.SIDE - 1));
        return new Sheet(GlobalPos.of(level.dimension(), corner), Optional.empty());
    }
}
