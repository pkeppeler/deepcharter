package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.menu.MirrorContainer;
import io.github.pkeppeler.deepcharter.menu.SlotRule;
import io.github.pkeppeler.deepcharter.menu.SlottedMenu;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartFitting;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import io.netty.buffer.ByteBuf;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuProvider;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/**
 * The pod screen (ADR 0102): one slot for each part track, the fuel slot, the spoil hopper's and the slag rack's
 * slots, and a page of the hold, over the player's inventory and the offhand beside it. It opens for who may use the
 * pod ({@link PodComponents#mayUse}): by sneak and use from outside, or by the inventory key from a seat
 * ({@link PodEntity#openCustomInventoryScreen}).
 *
 * <ul>
 *   <li><b>Parts.</b> Each track's slot shows the part fitted on it, or a faded stock or empty ghost. A
 *       unit dragged or shift-clicked into its track's slot is fitted by {@link PartFitting}'s
 *       rules, and a fitted part stays: the slots mirror the pod's parts and lock.</li>
 *   <li><b>Fuel.</b> The fuel slot holds one stack of pod fuel ({@link PodFuelSlot}), which feeds the tank as it has
 *       room. The gauge reads the tank.</li>
 *   <li><b>Hopper and rack.</b> The blocks the drill mined, which take only {@code deepcharter:waste_rock} up to the
 *       hopper's limit, and slag brick up to the rack's (#2274). Both are the {@link PodLining} state itself, so the
 *       drill, the processor and two open screens act on the same stacks. A shift-click from the pack tries them before
 *       the hold, and Q dumps under the pod.</li>
 *   <li><b>Hold.</b> {@link PodCargo}'s slots, a page at a time; anything moves in and out as with a chest, as far as
 *       the cargo bay's size. The slots are the hold itself, not a copy, so two open screens share them. Q on a stack
 *       dumps it under the pod ({@link PodDump}). Ore moves as any item does; in the pack it is loose ore, which costs
 *       the pod ({@link PodLooseOre}).</li>
 * </ul>
 *
 * <p>The server's menu decides every click; the client's predicts from the data slots the server keeps in step. Walking
 * away, leaving the seat the screen was opened from, losing the pod or losing the right to it closes the screen.
 */
public final class PodMenu extends SlottedMenu {
    /** How many hold slots one page shows: four rows of nine, beside the inventory. */
    public static final int HOLD_WINDOW = 36;

    public static final int HOLD_COLUMNS = 9;
    /** Part slots in each row. */
    public static final int PART_COLUMNS = 7;
    /**
     * Rows of parts the screen has room for (#2361): another would cover the refusal line and the pack's label. The
     * screen scrolls the tracks past them, so any number of tracks fits (#928).
     */
    public static final int PART_ROWS = 4;
    /** Where the first part slot sits in the screen's image: just under the title's rule. */
    public static final int PARTS_Y = 18;

    public static final int FUEL_X = 145;
    /** Where the inventory and the hold start, at the bottom of the screen. */
    public static final int INVENTORY_Y = 116;

    /**
     * Where the hold starts: past the inventory and the offhand slot beside it, its last column at the content's right
     * edge.
     */
    public static final int HOLD_X = 185;

    /**
     * Where the colony strongbox's locked slots sit (#1878): a row of four above the hold's right end, on the last row
     * of parts and under the rack's, shown only while a strongbox is fitted or they still hold something.
     */
    public static final int STRONGBOX_X = HOLD_X + (HOLD_COLUMNS - PodStrongbox.SLOTS) * SLOT_SIZE;

    public static final int STRONGBOX_Y = PARTS_Y + (PART_ROWS - 1) * SLOT_SIZE;

    /** The spoil hopper's slots sit right of the parts, in rows of this many. */
    public static final int HOPPER_COLUMNS = 6;

    /** The room between the parts and the hopper, for the bar of the parts' rows. */
    private static final int PART_BAR_ROOM = 10;

    public static final int HOPPER_X = FRAME + PART_COLUMNS * SLOT_SIZE + PART_BAR_ROOM;
    public static final int HOPPER_Y = PARTS_Y + SLOT_SIZE;

    /** Where the first rack slot sits, under the SLAG RACK readout: the rack grows to the right (#2311). */
    public static final int RACK_X = HOPPER_X + HOPPER_COLUMNS * SLOT_SIZE + 4;

    public static final int RACK_Y = PARTS_Y + 2 * SLOT_SIZE;
    /**
     * How many rack slots fit right of {@link #RACK_X}: the brick press's button takes the rest of the row (#2508). The
     * layout test holds the rack to it, so a larger rack that does not fit fails there.
     */
    public static final int RACK_ROOM = 2;

    /** The offhand slot, between the inventory and the hold on the hotbar's row, as the vanilla inventory has it. */
    public static final int OFFHAND_X = 165;

    public static final int OFFHAND_Y = INVENTORY_Y + INVENTORY_HEIGHT - SLOT_SIZE;
    /** Blocks from the pod within which a player outside can keep the screen open. */
    private static final double REACH = 8;

    /** The screen's buttons, each with the id its press sends ({@link #clickMenuButton}). No two share one. */
    public enum MenuButton {
        /** The hold's previous page. */
        PREVIOUS_PAGE(0),
        /** The hold's next page. */
        NEXT_PAGE(1),
        /** The rider changes seats, to the operator's or from it ({@link PodSeats#swap}, #923). */
        SWAP_SEAT(2),
        /** Somebody aboard works the brick press for one batch ({@link PodPress}, #2508). */
        PRESS_BRICK(3),
        /** The rider goes to the fitter's seat, or leaves it (#713). */
        SWAP_FITTER(4),
        /** The pod's lamps are asked for ({@link PodLights}, #2820). */
        LIGHTS_ON(5),
        /** The pod's lamps are asked out. */
        LIGHTS_OFF(6);

        /** Fails at class load on an id held twice. */
        private static final Map<Integer, MenuButton> BY_ID =
                Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(MenuButton::id, Function.identity()));

        private final int id;

        MenuButton(int id) {
            this.id = id;
        }

        public int id() {
            return id;
        }
    }

    /** The data slot of the hold's size, as the server sends it. */
    public static final int CAPACITY = 0;

    private static final int REACH_SLOTS = 1;
    private static final int OCCUPIED = 2;
    private static final int FUEL_TENTHS = 3;
    private static final int TANK_TENTHS = 4;
    private static final int MASS_TENTHS = 5;
    private static final int SPOIL = 6;
    private static final int BRICKS = 7;
    private static final int HOPPER = 8;
    private static final int DATA = 9;

    public static final ExtendedMenuType<PodMenu, Opening> TYPE = Registry.register(
            BuiltInRegistries.MENU,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod"),
            new ExtendedMenuType<>(PodMenu::new, Opening.STREAM_CODEC));

    /**
     * What the client needs to build the menu.
     *
     * @param pod    the pod's entity id, so the client can read the parts' condition from the pod it tracks
     * @param seated the screen was opened from a seat of the pod, so leaving the seat closes it
     */
    public record Opening(int pod, boolean seated) {
        public static final StreamCodec<ByteBuf, Opening> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Opening::pod, ByteBufCodecs.BOOL, Opening::seated, Opening::new);
    }

    /** The server's menu's pod and the player it acts for. */
    private record Server(PodEntity pod, ServerPlayer player) {}

    private final Opening opening;
    /** The pod: the server's always, the client's when it tracks the entity. */
    private final Optional<PodEntity> pod;
    /** What the server's menu acts on; empty on the client, which only predicts. */
    private final Optional<Server> server;

    private final MirrorContainer parts;
    private final Container fuel;
    private final Container hold;
    private final ContainerData data;
    private final DataSlot page = DataSlot.standalone();
    /** A unit a player in creative keeps, from its fit until the click that made it ends. */
    private @Nullable ItemStack kept;

    private final Map<ComponentTrack, RuleSlot> partSlots = new EnumMap<>(ComponentTrack.class);
    private final RuleSlot fuelSlot;
    private final RuleSlot[] holdSlots = new RuleSlot[HOLD_WINDOW];
    private final Container strongbox;
    private final RuleSlot[] strongboxSlots = new RuleSlot[PodStrongbox.SLOTS];
    private final Container hopper;
    private final Container rack;
    private final RuleSlot[] hopperSlots = new RuleSlot[PodLining.HOPPER_SLOTS];
    private final RuleSlot[] rackSlots = new RuleSlot[PodLining.MOST_RACK_SLOTS];
    private final Inventory pack;
    private final Slot offhandSlot;

    /** The client's menu. */
    public PodMenu(int containerId, Inventory inventory, Opening opening) {
        this(
                containerId,
                inventory,
                opening,
                // entity-query: the server just opened this pod for this player, so the client tracks it; a miss only
                // leaves the parts' condition unshown, and the server decides every click.
                inventory.player.level().getEntity(opening.pod()) instanceof PodEntity seen
                        ? Optional.of(seen)
                        : Optional.empty(),
                Optional.empty());
    }

    private PodMenu(
            int containerId, Inventory inventory, Opening opening, Optional<PodEntity> pod, Optional<Server> server) {
        super(TYPE, containerId);
        this.opening = opening;
        this.pack = inventory;
        this.pod = pod;
        this.server = server;
        ComponentTrack[] tracks = ComponentTrack.values();
        this.parts = new MirrorContainer(tracks.length);
        if (server.isPresent()) {
            PodEntity own = server.get().pod();
            this.fuel = PodFuelSlot.container(own);
            this.hold = new HoldView(own);
            this.strongbox = new StrongboxView(own);
            this.hopper = new StoreView(own, false, PodLining.HOPPER_SLOTS);
            this.rack = new StoreView(own, true, PodLining.MOST_RACK_SLOTS);
            this.data = new ServerData(own);
        } else {
            this.fuel = new SimpleContainer(1);
            this.hold = new SimpleContainer(HOLD_WINDOW);
            this.strongbox = new SimpleContainer(PodStrongbox.SLOTS);
            this.hopper = new SimpleContainer(PodLining.HOPPER_SLOTS);
            this.rack = new SimpleContainer(PodLining.MOST_RACK_SLOTS);
            this.data = new SimpleContainerData(DATA);
        }
        addDataSlots(data);
        addDataSlot(page);
        for (int i = 0; i < tracks.length; i++) {
            ComponentTrack track = tracks[i];
            int x = FRAME + i % PART_COLUMNS * SLOT_SIZE;
            int y = PARTS_Y + i / PART_COLUMNS * SLOT_SIZE;
            partSlots.put(track, addRuleSlot(parts, i, x, y, partRule(track)));
        }
        this.fuelSlot = addRuleSlot(fuel, 0, FUEL_X, PARTS_Y, fuelRule());
        // Before the hold's slots, so a shift-click from the pack puts mined rock and slag brick here first.
        for (int i = 0; i < hopperSlots.length; i++) {
            hopperSlots[i] = addRuleSlot(
                    hopper,
                    i,
                    HOPPER_X + i % HOPPER_COLUMNS * SLOT_SIZE,
                    HOPPER_Y + i / HOPPER_COLUMNS * SLOT_SIZE,
                    hopperRule(i));
        }
        for (int i = 0; i < rackSlots.length; i++) {
            rackSlots[i] = addRuleSlot(rack, i, RACK_X + i * SLOT_SIZE, RACK_Y, rackRule(i));
        }
        for (int i = 0; i < HOLD_WINDOW; i++) {
            int x = HOLD_X + i % HOLD_COLUMNS * SLOT_SIZE;
            int y = INVENTORY_Y + i / HOLD_COLUMNS * SLOT_SIZE;
            holdSlots[i] = addRuleSlot(hold, i, x, y, holdRule(i));
        }
        for (int i = 0; i < PodStrongbox.SLOTS; i++) {
            strongboxSlots[i] = addRuleSlot(strongbox, i, STRONGBOX_X + i * SLOT_SIZE, STRONGBOX_Y, strongboxRule());
        }
        addPlayerInventory(inventory, INVENTORY_Y);
        this.offhandSlot = addSlot(new Slot(inventory, Inventory.SLOT_OFFHAND, OFFHAND_X, OFFHAND_Y));
        refresh();
    }

    /**
     * Registers the way to open it from outside: sneak and use on the pod. The seat's way is on {@link PodEntity}. With
     * a tow cable in either hand the sneak-click is the cable's: it switches the pick between overlapping pods (#1961).
     */
    public static void init() {
        PodMovedPayload.register();
        UseEntityCallback.EVENT.register((user, level, hand, entity, hit) -> {
            if (!(entity instanceof PodEntity target)
                    || !user.isSecondaryUseActive()
                    || user.isSpectator()
                    // Either hand: with the cable in the off hand the main hand's event comes first.
                    || user.getMainHandItem().is(PodRegistry.TOW_CABLE)
                    || user.getOffhandItem().is(PodRegistry.TOW_CABLE)) {
                return InteractionResult.PASS;
            }
            if (user instanceof ServerPlayer server) {
                // action-bar: deepcharter.pod.screen.refusal.gone deepcharter.pod.screen.refusal.not_yours
                open(server, target).ifPresent(server::sendOverlayMessage);
            }
            return InteractionResult.SUCCESS;
        });
    }

    /**
     * Server only: opens the pod screen of {@code pod} for {@code player}, or says why not. Who may open it is who may
     * board it ({@link PodComponents#mayUse}).
     */
    public static Optional<Component> open(ServerPlayer player, PodEntity pod) {
        if (player.isSpectator()
                || !pod.isAlive()
                || PodEvents.WRITTEN_OFF.invoker().isWrittenOff(pod)) {
            return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.gone"));
        }
        if (!mayOpen(player, pod)) {
            return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.not_yours"));
        }
        Opening opening = new Opening(pod.getId(), player.getVehicle() == pod);
        Component title = PodComponents.registration(pod)
                .<Component>map(registration -> Component.literal(registration.serial()))
                .orElseGet(() -> Component.translatable("container.deepcharter.pod"));
        player.openMenu(new ExtendedMenuProvider<Opening>() {
            @Override
            public Opening getScreenOpeningData(ServerPlayer opener) {
                return opening;
            }

            @Override
            public Component getDisplayName() {
                return title;
            }

            @Override
            public AbstractContainerMenu createMenu(int id, Inventory inventory, Player opener) {
                return new PodMenu(
                        id, inventory, opening, Optional.of(pod), Optional.of(new Server(pod, (ServerPlayer) opener)));
            }
        });
        return Optional.empty();
    }

    /** Whether {@code player} may use the pod's screen and its hold: the rule {@link #open} states. */
    static boolean mayOpen(ServerPlayer player, PodEntity pod) {
        return PodComponents.mayUse(player, pod);
    }

    // ---- what the screen reads ----

    /** The pod, on the client only while it tracks the entity. */
    public Optional<PodEntity> pod() {
        return pod;
    }

    /** The slot of {@code track}'s part. */
    public RuleSlot partSlot(ComponentTrack track) {
        return Objects.requireNonNull(partSlots.get(track), "every track has a slot");
    }

    /** The fuel slot. */
    // test-seam: a test clicks the fuel slot as the player sees it; the screen draws it with the other slots
    public RuleSlot fuelSlot() {
        return fuelSlot;
    }

    /** The player's offhand slot, beside the pack. */
    public Slot offhandSlot() {
        return offhandSlot;
    }

    /** Hold slot {@code index} of the page shown, counted from the top left. */
    // test-seam: a test clicks a hold slot by its place on the page, as the player sees it; the screen draws all slots
    public RuleSlot holdSlot(int index) {
        return holdSlots[index];
    }

    /** Strongbox slot {@code index} (#1878), counted from the left. */
    public RuleSlot strongboxSlot(int index) { // test-seam: the tests click the slots the screen draws from slots
        return strongboxSlots[index];
    }

    /** Whether {@code slot} is one of the strongbox's locked slots (#1878). */
    public boolean isStrongbox(Slot slot) {
        return slot.container == strongbox;
    }

    /**
     * Whether the strongbox's slots show: while the pod has a working strongbox, or they still hold something. The
     * client reads the pod's synced parts and the slots' synced stacks.
     */
    public boolean strongboxShown() {
        if (pod.isPresent() && PodStrongbox.fitted(pod.get())) {
            return true;
        }
        for (RuleSlot slot : strongboxSlots) {
            if (slot != null && slot.hasItem()) {
                return true;
            }
        }
        return false;
    }

    /** Hopper slot {@code index}, counted from the left. */
    public RuleSlot hopperSlot(int index) { // test-seam: the tests click the slots the screen draws from slots
        return hopperSlots[index];
    }

    /** Rack slot {@code index}, counted from the left. */
    public RuleSlot rackSlot(int index) { // test-seam: the tests click the slots the screen draws from slots
        return rackSlots[index];
    }

    /**
     * Whether the hopper's slots show: while the pod has a working spoil hopper, or they still hold something. The
     * client reads the pod's synced parts and the slots' synced stacks.
     */
    public boolean hopperShown() {
        return pod.map(PodLining::hasHopper).orElse(false) || !hopper.isEmpty();
    }

    /**
     * Whether the rack's slots show: while the pod has a working hopper, liner or heat shield, the rack holds brick, or
     * the player carries slag brick to put in it. A stock pod early in the game shows no rack (#2206).
     */
    public boolean rackShown() {
        return pod.map(PodLining::usesBrick).orElse(false)
                || !rack.isEmpty()
                || getCarried().is(SlagBrick.item())
                || pack.hasAnyMatching(stack -> stack.is(SlagBrick.item()));
    }

    /**
     * The slag bricks the pod's rack holds when full. The server counts them; the client reads the parts of the pod it
     * tracks, and takes the stock rack while it tracks none.
     */
    public int rackSize() {
        return pod.map(PodLining::rackSize).orElseGet(() -> PodLining.rackSize(0));
    }

    /**
     * Whether the rack holds more than it takes: a larger rack was moved to another pod. As a hold over its bay's size
     * does ({@link PodCargo#isOver(int, int)}), it keeps them all and takes none until it fits.
     */
    public boolean rackOver() {
        return PodCargo.isOver(bricks(), rackSize());
    }

    /** How many of the rack's slots there are to see: its own, and any past them that hold brick from a larger one. */
    private int shownRackSlots() {
        int shown = PodLining.rackSlots(rackSize());
        for (int i = shown; i < rack.getContainerSize(); i++) {
            if (!rack.getItem(i).isEmpty()) {
                shown = i + 1;
            }
        }
        return shown;
    }

    private static int count(Container container) {
        int count = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            count += container.getItem(i).getCount();
        }
        return count;
    }

    private static int countOf(Container container, ItemStack like) {
        int count = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (!like.isEmpty() && ItemStack.isSameItemSameComponents(stack, like)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /** How many blocks the hopper holds, as the screen's slots show them. */
    public int hopperCount() {
        return count(hopper);
    }

    /** The hold's size: the cargo bay's slots. */
    public int capacity() {
        return data.get(CAPACITY);
    }

    /** How many hold slots hold something. */
    public int occupied() {
        return data.get(OCCUPIED);
    }

    /** How many hold slots the screen shows: the bay's size, or more while a shrunk bay still holds what it held. */
    public int shown() {
        return Math.max(data.get(CAPACITY), data.get(REACH_SLOTS));
    }

    /** The hold page shown, from 0. */
    public int page() {
        return page.get();
    }

    /** How many pages the hold takes, at least one. */
    public int pages() {
        return Math.max(1, (shown() + HOLD_WINDOW - 1) / HOLD_WINDOW);
    }

    /** The litres in the tank, in tenths. */
    public int fuelTenths() {
        return data.get(FUEL_TENTHS);
    }

    /** The tank's size in litres, in tenths. */
    public int tankTenths() {
        return data.get(TANK_TENTHS);
    }

    /** The mass of the hold, the strongbox, the hopper and the rack, in tenths of a pod unit. */
    public int massTenths() {
        return data.get(MASS_TENTHS);
    }

    /** The spoil in the hopper, or -1 for a pod with no hopper fitted. */
    public int spoil() {
        return data.get(HOPPER) != 0 ? data.get(SPOIL) : -1;
    }

    /** The slag bricks in the rack. */
    public int bricks() {
        return data.get(BRICKS);
    }

    /** How a track's fitted part works now: as fitted, held down to the chassis' cap, or not at all. */
    public enum Condition {
        WORKING,
        CAPPED,
        VOID
    }

    /**
     * How the part on {@code track} works, read from the pod; empty for no part, or a pod the client does not track.
     */
    public Optional<Condition> condition(ComponentTrack track) {
        if (pod.isEmpty()) {
            return Optional.empty();
        }
        Optional<PartLabel> label = PodComponents.partOf(pod.get(), track);
        if (label.isEmpty()) {
            return Optional.empty();
        }
        int working = PodComponents.effectiveTier(pod.get(), track);
        if (working == 0) {
            return Optional.of(Condition.VOID);
        }
        return Optional.of(working < label.get().tier() ? Condition.CAPPED : Condition.WORKING);
    }

    /**
     * What the part on {@code track}'s tooltip says of how it works here: its {@link #condition}, which for a part held
     * to the chassis' cap names the tier fitted and the tier it works at; a capped engine also says what it lifts in
     * this pod, since the part's own "Lifts" line is its full tier's (#1672). Empty when {@link #condition} is.
     */
    public List<Component> conditionLines(ComponentTrack track) {
        Optional<Condition> condition = condition(track);
        if (condition.isEmpty() || pod.isEmpty()) {
            return List.of();
        }
        String key =
                "screen.deepcharter.pod.condition." + condition.get().name().toLowerCase(Locale.ROOT);
        return switch (condition.get()) {
            case WORKING, VOID -> List.of(Component.translatable(key));
            case CAPPED -> {
                int fitted =
                        PodComponents.partOf(pod.get(), track).orElseThrow().tier();
                int working = PodComponents.effectiveTier(pod.get(), track);
                Component line = Component.translatable(key, fitted, working);
                yield track == ComponentTrack.ENGINE
                        ? List.of(
                                line,
                                Component.translatable(
                                        "screen.deepcharter.pod.condition.capped_lift",
                                        PodLoad.shownEngineLift(working)))
                        : List.of(line);
            }
        };
    }

    // ---- rules ----

    private SlotRule partRule(ComponentTrack track) {
        Component name = Component.translatable("item.deepcharter.part_" + track.id());
        Component ghost = UpgradeTuning.DEFAULT.value(track, 0) > 0f
                ? Component.translatable("screen.deepcharter.pod.stock", name)
                : Component.translatable("screen.deepcharter.pod.none", name);
        // The passive listener, the return gauge and the map parts have no unit: only a loose part of theirs goes in.
        ItemStack shown = new ItemStack(track.hasUnit() ? PartUnits.unit(track) : ComponentItems.item(track));
        return SlotRule.of(
                        stack -> PartFitting.Fittable.of(stack)
                                .filter(part -> part.track() == track)
                                .isPresent(),
                        // Names neither the track nor the stack in hand, whose name a player can make any length.
                        stack -> track.hasUnit()
                                ? Component.translatable("deepcharter.pod.screen.refusal.not_a_unit")
                                : Component.translatable("deepcharter.pod.screen.refusal.sold_part", name))
                .checked(stack -> partRefusal(PartFitting.Fittable.of(stack).orElseThrow()))
                .ghost(shown, ghost)
                .locking()
                .holdingOne();
    }

    /** Why {@code part} cannot go in now: the server's fitting rules, or on the client what it can see. */
    private Optional<Component> partRefusal(PartFitting.Fittable part) {
        if (server.isPresent()) {
            Server own = server.get();
            if (own.pod().isRemoved()) {
                return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.gone"));
            }
            return PartFitting.check(own.player(), own.pod(), part).map(refusal -> refusal.message(own.pod(), part));
        }
        // The client sees the pod's parts, owner and chassis: what the tiers refuse it says, the rest the server
        // decides and says.
        return pod.flatMap(seen -> PodComponents.registration(seen)
                .flatMap(registration -> PartFitting.tierRefusal(seen, part, registration.owner()))
                .map(refusal -> refusal.message(seen, part)));
    }

    private SlotRule fuelRule() {
        return SlotRule.of(
                        stack -> stack.is(PodFuelItems.TAG),
                        stack -> Component.translatable("deepcharter.pod.screen.refusal.not_fuel"))
                .checked(stack -> fuelRefusal(stack))
                .ghost(new ItemStack(Items.COAL), Component.translatable("screen.deepcharter.pod.fuel"));
    }

    private Optional<Component> fuelRefusal(ItemStack stack) {
        // A wreck's state is synced, so the client predicts this refusal and its click moves what the server's does.
        if (pod.map(Wrecks::isWreck).orElse(false)) {
            return Optional.of(PodFuel.wreckRefusal());
        }
        if (server.isEmpty()) {
            return Optional.empty();
        }
        PodEntity own = server.get().pod();
        if (own.isRemoved()) {
            return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.gone"));
        }
        if (!PodFuelSlot.isReadable(own)) {
            return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.fuel_unreadable"));
        }
        // The client goes by the synced tag; only the server has the litres table.
        return PodFuelItems.litresOf(stack).isPresent()
                ? Optional.empty()
                : Optional.of(Component.translatable("deepcharter.pod.screen.refusal.not_fuel"));
    }

    private SlotRule hopperRule(int index) {
        SlotRule rule = SlotRule.of(
                        SlagBrick::isWasteRock,
                        stack -> Component.translatable("deepcharter.pod.screen.refusal.not_spoil"))
                .checked(stack -> hopperRefusal(index, stack));
        // One ghost block says what the row is for. The screen writes the tooltip itself, with the count, so the ghost
        // has no label.
        ItemStack icon = index == 0 ? new ItemStack(Items.STONE) : ItemStack.EMPTY;
        return rule.ghost(icon, Component.empty());
    }

    private SlotRule rackRule(int index) {
        return SlotRule.of(
                        stack -> stack.is(SlagBrick.item()),
                        stack -> Component.translatable("deepcharter.pod.screen.refusal.not_brick"))
                .checked(stack -> rackRefusal(index, stack))
                .ghost(
                        new ItemStack(SlagBrick.item()),
                        Component.translatable(
                                "screen.deepcharter.pod.rack_slot", PodLiningTuning.DEFAULT.bricksPerSlot()));
    }

    /**
     * Why the pod's lining stores take nothing now: the pod is gone, or its lining state cannot be read, which
     * {@code unreadable} says of the store clicked.
     */
    private Optional<Component> storeRefusal(String unreadable) {
        if (server.isPresent()) {
            PodEntity own = server.get().pod();
            if (own.isRemoved()) {
                return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.gone"));
            }
            if (PodLining.readable(own).isEmpty()) {
                return Optional.of(Component.translatable(unreadable));
            }
        }
        return Optional.empty();
    }

    private Optional<Component> hopperRefusal(int index, ItemStack stack) {
        Optional<Component> store = storeRefusal("deepcharter.pod.screen.refusal.hopper_unreadable");
        if (store.isPresent()) {
            return store;
        }
        if (pod.isPresent() && !PodLining.hasHopper(pod.get())) {
            return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.no_hopper"));
        }
        int limit = PodLiningTuning.DEFAULT.spoilCapacity();
        return full(hopper, index, stack, limit)
                ? Optional.of(Component.translatable("deepcharter.pod.screen.refusal.hopper_full", limit))
                : Optional.empty();
    }

    private Optional<Component> rackRefusal(int index, ItemStack stack) {
        Optional<Component> store = storeRefusal("deepcharter.pod.screen.refusal.rack_unreadable");
        if (store.isPresent()) {
            return store;
        }
        int limit = rackSize();
        if (rackOver()) {
            return Optional.of(PodLining.rackOverLine(bricks(), limit));
        }
        return full(rack, index, stack, limit)
                ? Optional.of(Component.translatable("deepcharter.pod.screen.refusal.rack_full", limit))
                : Optional.empty();
    }

    /**
     * Whether slot {@code index} of a store at its {@code limit} takes no more of {@code stack}: it is empty or holds
     * the same item. A different item in it can still be swapped for one of no more blocks.
     */
    private static boolean full(Container store, int index, ItemStack stack, int limit) {
        ItemStack there = store.getItem(index);
        return count(store) >= limit && (there.isEmpty() || ItemStack.isSameItemSameComponents(there, stack));
    }

    /** A store's limit is shared by its slots: a slot holds what the others leave of it. */
    @Override
    protected int maxStack(RuleSlot slot) {
        if (!isStore(slot)) {
            return super.maxStack(slot);
        }
        int others = count(slot.container) - slot.getItem().getCount();
        return isHopper(slot)
                ? Math.max(0, PodLiningTuning.DEFAULT.spoilCapacity() - others)
                : Math.clamp(rackSize() - others, 0, PodLiningTuning.DEFAULT.bricksPerSlot());
    }

    private SlotRule strongboxRule() {
        return SlotRule.of(stack -> true, stack -> Component.empty())
                .checked(stack -> strongboxRefusal())
                .ghost(
                        new ItemStack(PartUnits.unit(ComponentTrack.STRONGBOX)),
                        Component.translatable("screen.deepcharter.pod.strongbox"));
    }

    /** Why the strongbox takes nothing now: no working strongbox fitted, or its state cannot be read. */
    private Optional<Component> strongboxRefusal() {
        if (server.isPresent()) {
            PodEntity own = server.get().pod();
            if (own.isRemoved()) {
                return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.gone"));
            }
            if (PodStrongbox.readable(own).isEmpty()) {
                return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.strongbox_unreadable"));
            }
        }
        if (pod.isPresent() && !PodStrongbox.fitted(pod.get())) {
            return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.no_strongbox"));
        }
        return Optional.empty();
    }

    private SlotRule holdRule(int window) {
        return SlotRule.of(stack -> true, stack -> Component.empty()).checked(stack -> holdRefusal(window));
    }

    /**
     * Why hold slot {@code window} of the page takes nothing now: past the bay's size, a full bay, or no hold to put it
     * in. A hold with more in it than its bay takes ({@link PodCargo#isOver(int, int)}) takes nothing anywhere.
     */
    private Optional<Component> holdRefusal(int window) {
        if (server.isPresent()) {
            PodEntity own = server.get().pod();
            if (own.isRemoved()) {
                return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.gone"));
            }
            if (!own.cargo().isReadable()) {
                return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.hold_unreadable"));
            }
        }
        if (PodCargo.isOver(occupied(), capacity())) {
            return Optional.of(PodCargo.overLine(occupied(), capacity()));
        }
        if (holdIndex(window) >= capacity()) {
            return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.past_the_bay", capacity()));
        }
        if (hold.getItem(window).isEmpty() && occupied() >= capacity()) {
            return Optional.of(Component.translatable("deepcharter.pod.screen.refusal.hold_full", capacity()));
        }
        return Optional.empty();
    }

    /** The hold slot that slot {@code window} of the page shows. */
    private int holdIndex(int window) {
        return page() * HOLD_WINDOW + window;
    }

    /** Whether the screen was opened from a seat, so the pack's ore is loose ore. */
    public boolean seated() {
        return opening.seated();
    }

    /** Whether {@code slot} is one of the hold's. */
    public boolean isHold(Slot slot) {
        return slot.container == hold;
    }

    /** Whether {@code slot} is one of the spoil hopper's. */
    public boolean isHopper(Slot slot) {
        return slot.container == hopper;
    }

    /** Whether {@code slot} is one of the spoil hopper's or the slag rack's. */
    public boolean isStore(Slot slot) {
        return slot.container == hopper || slot.container == rack;
    }

    /** A shift-click on the offhand sends it to the pack, as in the vanilla inventory, not into the hold. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index != offhandSlot.index) {
            return super.quickMoveStack(player, index);
        }
        if (!offhandSlot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = offhandSlot.getItem();
        ItemStack before = stack.copy();
        if (!moveToInventory(stack)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            offhandSlot.setByPlayer(ItemStack.EMPTY);
        } else {
            offhandSlot.setChanged();
        }
        offhandSlot.onTake(player, stack);
        return before;
    }

    /** A unit shift-clicked from the inventory goes to its track's slot or is refused there, never into the hold. */
    @Override
    protected boolean routes(RuleSlot slot, ItemStack stack) {
        if (isHold(slot) && PartFitting.Fittable.of(stack).isPresent()) {
            return false;
        }
        if (isStrongbox(slot)) {
            // The locked slots take only what a click puts in them: a shift-click from the pack never falls through
            // to them when the hold is full.
            return false;
        }
        return super.routes(slot, stack);
    }

    /** The line that says a fitted part stays. */
    public static Component fittedForGood() {
        return Component.translatable("deepcharter.pod.screen.refusal.fitted_for_good");
    }

    /** A full hold says so, as a click on an empty slot of it does. */
    @Override
    protected Optional<Component> noRoom(ItemStack stack) {
        return PartFitting.Fittable.of(stack).isEmpty() && occupied() >= capacity()
                ? Optional.of(Component.translatable("deepcharter.pod.screen.refusal.hold_full", capacity()))
                : Optional.empty();
    }

    /**
     * A unit put on a filled part slot, by a click, a number key or a shift-click from the pack, fits over the part
     * there by the rules of using it on the pod, or is refused with their reason (#2412). The vanilla rules would do
     * nothing: the slot is locked.
     */
    @Override
    protected boolean settles(int index, int button, ContainerInput input, Player player) {
        if (index < 0 || index >= slots.size()) {
            return false;
        }
        Slot clicked = slots.get(index);
        ItemStack unit = switch (input) {
            case PICKUP -> getCarried();
            case SWAP ->
                Inventory.isHotbarSlot(button) || button == Inventory.SLOT_OFFHAND
                        ? player.getInventory().getItem(button)
                        : ItemStack.EMPTY;
            case QUICK_MOVE ->
                clicked.container == pack && index != offhandSlot.index ? clicked.getItem() : ItemStack.EMPTY;
            // enum-default: no other input puts a stack on a slot
            default -> ItemStack.EMPTY;
        };
        Optional<PartFitting.Fittable> part = PartFitting.Fittable.of(unit);
        if (part.isEmpty()) {
            return false;
        }
        RuleSlot target = partSlot(part.get().track());
        if (!target.hasItem() || (input != ContainerInput.QUICK_MOVE && clicked != target)) {
            return false;
        }
        Optional<Component> why = target.rule().refusal(unit);
        if (why.isPresent()) {
            tell(player, why.get());
            return true;
        }
        // The item goes first, as in a use on the pod. The client only takes it: the server shows the new part.
        unit.consume(1, player);
        pack.setChanged();
        server.ifPresent(own -> swap(own, part.get()));
        return true;
    }

    /** Server only: fits {@code part} over the part in its slot, and says what became of that part. */
    private void swap(Server own, PartFitting.Fittable part) {
        ComponentTrack track = part.track();
        // The slot's rule passed, so the pod is registered to the player's charter.
        CharterId owner = PodComponents.registration(own.pod()).orElseThrow().owner();
        // A part that does not count for the owner is another charter's, void here: fitting drops it at the pod.
        boolean isVoid = PodComponents.partOf(own.pod(), track, owner).isEmpty();
        Optional<PartFitting.Replaced> replaced = PartFitting.fit(own.player(), own.pod(), part);
        refresh();
        Component name = Component.translatable("item.deepcharter.part_" + track.id());
        int tier = part.tier();
        Component line = isVoid
                ? Component.translatable("screen.deepcharter.pod.swapped_void", name)
                : replaced.map(old -> old.message(track, tier))
                        .orElseGet(
                                () -> Component.translatable("screen.deepcharter.pod.swapped", name, tier, tier - 1));
        sendMoved(own.player(), PodMovedPayload.ANY_SLOT, line);
    }

    /** A fitted part stays for good. Ore moves between the hold and the pack like any item (ADR 0110). */
    @Override
    protected Optional<Component> keeps(RuleSlot slot) {
        return slot.container == parts ? Optional.of(fittedForGood()) : Optional.empty();
    }

    /** A hold slot past what the hold shows is not there, nor is the strongbox while it does not show. */
    @Override
    protected boolean active(RuleSlot slot) {
        if (slot.container == hopper) {
            return hopperShown();
        }
        if (slot.container == rack) {
            return rackShown() && slot.getContainerSlot() < shownRackSlots();
        }
        if (isStrongbox(slot)) {
            return strongboxShown();
        }
        return !isHold(slot) || holdIndex(slot.getContainerSlot()) < shown();
    }

    // ---- changes ----

    @Override
    protected void placed(RuleSlot slot, ItemStack stack) {
        if (server.isEmpty() || slot.container != parts) {
            return;
        }
        // The item is spent in the fit: the refresh below shows the part in its place. As in a use on the pod, a player
        // in creative keeps it: given back after the click, which still has the slot it came from to clear.
        if (server.get().player().hasInfiniteMaterials()) {
            kept = stack.copy();
        }
        PartFitting.fit(
                server.get().player(),
                server.get().pod(),
                PartFitting.Fittable.of(stack).orElseThrow());
        refresh();
    }

    /**
     * Q on a hold, hopper, rack or strongbox stack dumps one of it under the pod ({@link PodDump}), Ctrl+Q the whole
     * stack, as vanilla drops them, but never into the world at the player. The client takes it from the slot at once;
     * the server drops it, checking {@link #stillValid} again though the click packet already has.
     */
    @Override
    public void clicked(int index, int button, ContainerInput input, Player player) {
        if (input == ContainerInput.THROW
                && index >= 0
                && index < slots.size()
                && slots.get(index) instanceof RuleSlot slot
                && (isHold(slot) || isStrongbox(slot) || isStore(slot))
                && slot.isActive()
                && slot.hasItem()
                && getCarried().isEmpty()) {
            dump(slot, button == 0 ? 1 : slot.getItem().getCount(), player);
            return;
        }
        ItemStack sent = input == ContainerInput.QUICK_MOVE
                        && index >= 0
                        && index < slots.size()
                        && !(slots.get(index) instanceof RuleSlot)
                ? slots.get(index).getItem().copy()
                : ItemStack.EMPTY;
        int held = countOf(hold, sent);
        // Every typed slot as it was, so what a shift-click claims below is what a slot gained, whatever it came from.
        List<ItemStack> before = server.isPresent() && !sent.isEmpty()
                ? ruleSlots().stream().map(slot -> slot.getItem().copy()).toList()
                : List.of();
        super.clicked(index, button, input, player);
        if (kept != null) {
            player.getInventory().add(kept);
            kept = null;
        }
        int toHold = countOf(hold, sent) - held;
        if (server.isPresent() && !before.isEmpty()) {
            tellMoved(server.get().player(), before);
        }
        // A shift-click past a store's limit, or fuel a wreck's slot passes by, goes on to the hold: say so, on the
        // server, which tells the client.
        if (server.isEmpty() || toHold <= 0) {
            return;
        }
        if (sent.is(PodFuelItems.TAG) && pod.map(Wrecks::isWreck).orElse(false)) {
            tell(player, Component.translatable("deepcharter.pod.screen.refusal.wreck_stowed"));
        } else if (SlagBrick.isWasteRock(sent)
                && hopperShown()
                && count(hopper) >= PodLiningTuning.DEFAULT.spoilCapacity()) {
            tell(player, Component.translatable("deepcharter.pod.screen.refusal.overflow"));
        } else if (sent.is(SlagBrick.item()) && rackShown() && count(rack) >= rackSize()) {
            // Over its size it took none and one brick out would not help, so it says how many have to go.
            tell(
                    player,
                    rackOver()
                            ? PodLining.rackOverLine(bricks(), rackSize())
                            : Component.translatable("deepcharter.pod.screen.refusal.rack_overflow"));
        }
    }

    /**
     * Tells the client the first typed slot that gained something since {@code before}, in the order a shift-click
     * tries them. A click that filled none says nothing, nor does a swapped part here: {@link #swap} says it.
     */
    private void tellMoved(ServerPlayer player, List<ItemStack> before) {
        for (int i = 0; i < before.size(); i++) {
            RuleSlot slot = ruleSlots().get(i);
            ItemStack now = slot.getItem();
            ItemStack was = before.get(i);
            boolean same = ItemStack.isSameItemSameComponents(now, was);
            if (!now.isEmpty()
                    && (!same || now.getCount() > was.getCount())
                    && !(slot.container == parts && !was.isEmpty())) {
                movedLine(slot, now).ifPresent(line -> sendMoved(player, slot.index, line));
                return;
            }
        }
    }

    /** What to say of a shift-click that put {@code now} in {@code slot}. */
    private Optional<Component> movedLine(RuleSlot slot, ItemStack now) {
        if (slot.container == parts) {
            ComponentTrack track = ComponentTrack.values()[slot.getContainerSlot()];
            Component name = Component.translatable("item.deepcharter.part_" + track.id());
            return ComponentItems.labelOf(now)
                    .map(label ->
                            Component.translatable("message.deepcharter.upgrade.fitting.fitted", name, label.tier()));
        }
        @Nullable String key = null;
        if (slot == fuelSlot) {
            key = "screen.deepcharter.pod.to_fuel_slot";
        } else if (isHopper(slot)) {
            key = "screen.deepcharter.pod.to_hopper";
        } else if (isStore(slot)) {
            key = "screen.deepcharter.pod.to_rack";
        } else if (isHold(slot)) {
            key = "screen.deepcharter.pod.to_hold";
        }
        return Optional.ofNullable(key).map(Component::translatable);
    }

    /** Says on the screen how a batch of the brick press ended, as a refusal if it was {@code halted}. Server only. */
    void sayPress(Component line, boolean halted) {
        server.ifPresent(own -> {
            if (halted) {
                tell(own.player(), line);
            } else {
                sendMoved(own.player(), PodMovedPayload.ANY_SLOT, line);
            }
        });
    }

    private void sendMoved(ServerPlayer player, int to, Component line) {
        if (ServerPlayNetworking.canSend(player, PodMovedPayload.TYPE)) {
            ServerPlayNetworking.send(player, new PodMovedPayload(containerId, to, line));
        }
    }

    private void dump(RuleSlot slot, int count, Player player) {
        if (server.isEmpty()) {
            slot.remove(count);
            return;
        }
        PodEntity own = server.get().pod();
        if (!stillValid(player) || own.isRemoved()) {
            return;
        }
        if (isStore(slot)) {
            if (PodLining.readable(own).isPresent()) {
                PodDump.dumpStoreSlot(own, slot.container == rack, slot.getContainerSlot(), count);
            }
        } else if (isStrongbox(slot)) {
            if (PodStrongbox.readable(own).isPresent()) {
                PodDump.dumpStrongboxSlot(own, slot.getContainerSlot(), count);
            }
        } else if (own.cargo().isReadable()) {
            PodDump.dumpSlot(own, holdIndex(slot.getContainerSlot()), count);
        }
    }

    @Override
    public boolean clickMenuButton(Player clicker, int id) {
        MenuButton button = MenuButton.BY_ID.get(id);
        if (button == null) {
            return false;
        }
        return switch (button) {
            // The client only says it was pressed: its own seat changes when the server's assignment arrives.
            case SWAP_SEAT -> {
                server.ifPresent(own -> swapSeat(own.pod(), own.player(), PodSeat.OPERATOR));
                yield true;
            }
            case SWAP_FITTER -> {
                server.ifPresent(own -> swapSeat(own.pod(), own.player(), PodSeat.FITTER));
                yield true;
            }
            case PRESS_BRICK -> {
                forgetRefusal();
                server.flatMap(own -> PodPress.start(own.pod(), own.player()))
                        .ifPresent(halt -> tell(clicker, halt.line()));
                yield true;
            }
            case LIGHTS_ON -> switchLights(true);
            case LIGHTS_OFF -> switchLights(false);
            case PREVIOUS_PAGE -> showPage(page() - 1);
            case NEXT_PAGE -> showPage(page() + 1);
        };
    }

    private boolean switchLights(boolean on) {
        forgetRefusal();
        server.ifPresent(own -> PodLights.turn(own.pod(), own.player(), on)
                .ifPresent(line -> sendMoved(own.player(), PodMovedPayload.ANY_SLOT, line)));
        return true;
    }

    private boolean showPage(int next) {
        if (next < 0 || next >= pages()) {
            return false;
        }
        page.set(next);
        return true;
    }

    /** The rider's press: they move and the screen closes on the seat's own view, or they are told why not. */
    private static void swapSeat(PodEntity pod, ServerPlayer rider, PodSeat workSeat) {
        PodSeats.Swap swap = rider.getVehicle() == pod && mayOpen(rider, pod)
                ? PodSeats.swap(pod, rider, workSeat)
                : PodSeats.Swap.NONE;
        if (swap.moves()) {
            rider.closeContainer();
        }
        if (swap == PodSeats.Swap.TO_LAUNCHER) {
            rider.sendOverlayMessage(
                    Component.translatable("deepcharter.pod.seat.at_launcher", Component.keybind("key.inventory")));
        } else if (swap == PodSeats.Swap.TO_FITTER) {
            // action-bar: deepcharter.pod.seat.at_fitter
            rider.sendOverlayMessage(PodSeats.fitterLine());
        } else {
            // action-bar: deepcharter.pod.seat.not_at_rest deepcharter.pod.seat.taken deepcharter.pod.seat.full
            // action-bar: deepcharter.pod.seat.fitter_taken deepcharter.pod.seat.front_taken
            swap.line().ifPresent(rider::sendOverlayMessage);
        }
    }

    @Override
    public void broadcastChanges() {
        refresh();
        super.broadcastChanges();
    }

    /** Fills the part slots from the pod's parts, and keeps the page within the hold. Server only. */
    private void refresh() {
        if (server.isEmpty()) {
            return;
        }
        PodEntity own = server.get().pod();
        for (ComponentTrack track : ComponentTrack.values()) {
            ItemStack shown = PodComponents.partOf(own, track)
                    .map(label -> ComponentItems.stackOf(track, label))
                    .orElse(ItemStack.EMPTY);
            int index = track.ordinal();
            if (!ItemStack.matches(parts.getItem(index), shown)) {
                parts.setItem(index, shown);
            }
        }
        if (page() >= pages()) {
            page.set(pages() - 1);
        }
    }

    @Override
    public boolean stillValid(Player viewer) {
        if (server.isEmpty()) {
            return true;
        }
        PodEntity own = server.get().pod();
        if (!own.isAlive() || own.isRemoved()) {
            return false;
        }
        boolean near = opening.seated() ? viewer.getVehicle() == own : viewer.distanceToSqr(own) <= REACH * REACH;
        return near && mayOpen(server.get().player(), own);
    }

    /** The server's numbers for the client, read from the pod on each broadcast. */
    private record ServerData(PodEntity pod) implements ContainerData {
        @Override
        public int get(int index) {
            return switch (index) {
                case CAPACITY -> PodStats.of(pod).cargoSlots();
                case REACH_SLOTS -> pod.cargo().reach();
                case OCCUPIED -> pod.cargo().occupied();
                case FUEL_TENTHS ->
                    Math.round(pod.fuel()
                            / PodTuning.DEFAULT.shell().fullFuel()
                            * PodStats.of(pod).tankLitres()
                            * 10f);
                case TANK_TENTHS -> Math.round(PodStats.of(pod).tankLitres() * 10f);
                // The strongbox's locked slots (#1878), the hopper and the rack (#2274) weigh on the pod as the hold
                // does, so the readout counts them all.
                case MASS_TENTHS ->
                    OreEncumbrance.tenths(pod.cargoMass() + PodStrongbox.mass(pod) + PodLining.mass(pod));
                case SPOIL ->
                    PodLining.readable(pod).map(PodLining.State::spoil).orElse(0);
                case BRICKS ->
                    PodLining.readable(pod).map(PodLining.State::bricks).orElse(0);
                case HOPPER -> PodLining.hasHopper(pod) ? 1 : 0;
                default -> throw new IndexOutOfBoundsException("no pod screen number " + index);
            };
        }

        @Override
        public void set(int index, int value) {
            throw new UnsupportedOperationException("the pod screen's numbers are read from the pod");
        }

        @Override
        public int getCount() {
            return DATA;
        }
    }

    /**
     * The page of the hold the server's menu shows: hold slot {@code page * HOLD_WINDOW + i} as container slot {@code
     * i}. It hands out the hold's own stacks, so a click changes the hold and nothing else; a pod that is gone shows
     * nothing.
     */
    private final class HoldView implements Container {
        private final PodEntity owner;

        HoldView(PodEntity owner) {
            this.owner = owner;
        }

        private boolean gone() {
            return owner.isRemoved();
        }

        @Override
        public int getContainerSize() {
            return HOLD_WINDOW;
        }

        @Override
        public boolean isEmpty() {
            for (int i = 0; i < HOLD_WINDOW; i++) {
                if (!getItem(i).isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public ItemStack getItem(int window) {
            return gone() ? ItemStack.EMPTY : owner.cargo().liveStackAt(holdIndex(window));
        }

        @Override
        public ItemStack removeItem(int window, int count) {
            return gone()
                    ? ItemStack.EMPTY
                    : owner.cargo().removeAt(owner, HoldReason.BY_HAND, holdIndex(window), count);
        }

        @Override
        public ItemStack removeItemNoUpdate(int window) {
            ItemStack there = getItem(window);
            if (!there.isEmpty()) {
                owner.cargo().setLiveAt(owner, HoldReason.BY_HAND, holdIndex(window), ItemStack.EMPTY);
            }
            return there;
        }

        @Override
        public void setItem(int window, ItemStack stack) {
            if (!gone() && owner.cargo().isReadable()) {
                owner.cargo().setLiveAt(owner, HoldReason.BY_HAND, holdIndex(window), stack);
            }
        }

        @Override
        public void setChanged() {
            if (!gone()) {
                owner.cargo().changed(owner, HoldReason.BY_HAND);
            }
        }

        @Override
        public boolean stillValid(Player viewer) {
            return !gone();
        }

        @Override
        public void clearContent() {
            throw new UnsupportedOperationException("the pod screen never empties the hold wholesale");
        }
    }

    /**
     * The spoil hopper's or the slag rack's slots on the server's menu, read from and written to the pod's {@link
     * PodLining} state, which the drill, the processor and the lining change too. The attached stacks are never changed
     * in place: each slot hands out its own copy, taken again when the state's stack changes, and {@link #setChanged}
     * writes back only the copies a click changed, so a stale copy never undoes a change made elsewhere.
     */
    private static final class StoreView implements Container {
        private final PodEntity owner;
        private final boolean rack;
        private final ItemStack[] shown;
        private final ItemStack[] read;

        StoreView(PodEntity owner, boolean rack, int size) {
            this.owner = owner;
            this.rack = rack;
            this.shown = new ItemStack[size];
            this.read = new ItemStack[size];
            Arrays.fill(shown, ItemStack.EMPTY);
            Arrays.fill(read, ItemStack.EMPTY);
        }

        private Optional<PodLining.State> state() {
            return owner.isRemoved() ? Optional.empty() : PodLining.readable(owner);
        }

        @Override
        public int getContainerSize() {
            return shown.length;
        }

        @Override
        public boolean isEmpty() {
            for (int i = 0; i < shown.length; i++) {
                if (!getItem(i).isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public ItemStack getItem(int index) {
            Optional<PodLining.State> state = state();
            if (state.isEmpty()) {
                return ItemStack.EMPTY;
            }
            ItemStack there = state.get().store(rack).get(index);
            if (!ItemStack.matches(there, read[index])) {
                read[index] = there.copy();
                shown[index] = there.copy();
            }
            return shown[index];
        }

        @Override
        public ItemStack removeItem(int index, int count) {
            if (state().isEmpty() || count <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack there = getItem(index).copy();
            ItemStack split = there.split(count);
            setItem(index, there);
            return split;
        }

        @Override
        public ItemStack removeItemNoUpdate(int index) {
            ItemStack there = getItem(index).copy();
            setItem(index, ItemStack.EMPTY);
            return there;
        }

        @Override
        public void setItem(int index, ItemStack stack) {
            state().ifPresent(state -> {
                write(state.withStore(rack, index, stack));
                read[index] = stack.copy();
                shown[index] = stack;
            });
        }

        @Override
        public void setChanged() {
            state().ifPresent(state -> {
                PodLining.State next = state;
                for (int index = 0; index < shown.length; index++) {
                    if (!ItemStack.matches(shown[index], read[index])) {
                        next = next.withStore(rack, index, shown[index]);
                        read[index] = shown[index].copy();
                    }
                }
                write(next);
            });
        }

        private void write(PodLining.State state) {
            owner.setAttached(PodLining.STATE, Versioned.of(state));
        }

        @Override
        public boolean stillValid(Player viewer) {
            return !owner.isRemoved();
        }

        @Override
        public void clearContent() {
            throw new UnsupportedOperationException("the pod screen never empties a store wholesale");
        }
    }

    /**
     * The strongbox's slots (#1878) on the server's menu, read from and written to the pod's {@link PodStrongbox}
     * attachment on every change, so what a wreck sends home is never also in the menu. A stack it hands out is the
     * attachment's own; a click that changes it in place (a merge) is written back by {@link #setChanged}. While the
     * box cannot be read it shows nothing and takes nothing.
     */
    private record StrongboxView(PodEntity owner) implements Container {
        private Optional<PodStrongbox> box() {
            return owner.isRemoved() ? Optional.empty() : PodStrongbox.readable(owner);
        }

        @Override
        public int getContainerSize() {
            return PodStrongbox.SLOTS;
        }

        @Override
        public boolean isEmpty() {
            return box().map(found -> !found.holdsAnything()).orElse(true);
        }

        @Override
        public ItemStack getItem(int index) {
            return box().map(found -> found.slots().get(index)).orElse(ItemStack.EMPTY);
        }

        @Override
        public ItemStack removeItem(int index, int count) {
            Optional<PodStrongbox> found = box();
            if (found.isEmpty() || count <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack there = found.get().slots().get(index).copy();
            ItemStack split = there.split(count);
            owner.setAttached(PodStrongbox.STATE, Versioned.of(found.get().with(index, there)));
            return split;
        }

        @Override
        public ItemStack removeItemNoUpdate(int index) {
            ItemStack there = getItem(index).copy();
            setItem(index, ItemStack.EMPTY);
            return there;
        }

        @Override
        public void setItem(int index, ItemStack stack) {
            box().ifPresent(found -> owner.setAttached(PodStrongbox.STATE, Versioned.of(found.with(index, stack))));
        }

        @Override
        public void setChanged() {
            // A stack handed out by getItem may have been grown or shrunk in place: write the box back from them.
            box().ifPresent(found ->
                    owner.setAttached(PodStrongbox.STATE, Versioned.of(new PodStrongbox(found.slots()))));
        }

        @Override
        public boolean stillValid(Player viewer) {
            return !owner.isRemoved();
        }

        @Override
        public void clearContent() {
            throw new UnsupportedOperationException("the pod screen never empties the strongbox wholesale");
        }
    }
}
