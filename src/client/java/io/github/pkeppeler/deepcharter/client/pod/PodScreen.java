package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.pod.mixin.SlotPositionAccess;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtMenuScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.menu.SlottedMenu;
import io.github.pkeppeler.deepcharter.ore.LooseOre;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.pod.LooseOreTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLights;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodMovedPayload;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartFitting;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * The pod screen ({@link PodMenu}): the slots of the parts the pod takes in rows, which scroll once there are more
 * than the screen has room for ({@link ScrollList}, #928), with each fitted part's tier on it and its condition in
 * the frame's colour, the fuel slot and its gauge, the hold's mass, the hopper's spoil and the slag rack against
 * their sizes, the hopper's and rack's slots right of the parts, and a page of the hold beside the inventory and its
 * offhand slot, with buttons to turn the page when the hold takes more than one. An empty part slot names the stock
 * part or the empty track when the cursor is on it, and a hold stack's tooltip names the key that dumps it.
 *
 * <p>A window whose content is narrower than all that side by side (#2365) gets a narrow layout with two views over the
 * pack, each with its tab beside it: {@link View#PARTS} and {@link View#CARGO}. It moves the client's slots and nothing
 * else, so the menu, its hold page and every click are the same in both layouts. A shift-click into a slot of the view
 * not shown is said on the message line ({@link #moved}).
 */
public final class PodScreen extends CrtMenuScreen<PodMenu> {
    private static final int SLOT = PodMenu.SLOT_SIZE;
    /** Where the gauge sits, from the content's top left: right of the fuel slot, as tall as a slot's inside. */
    private static final int GAUGE_X = PodMenu.FUEL_X + SLOT + 2;

    private static final int GAUGE_WIDTH = 72;
    private static final int GAUGE_HEIGHT = 12;
    /** The column of readouts right of the gauge. */
    private static final int READOUT_X = GAUGE_X + GAUGE_WIDTH + 12;

    private static final int LINE = 9;
    /** The first readout: four lines end where the frame of the rack's slot starts, under the last one. */
    private static final int READOUTS_Y = PodMenu.RACK_Y - 1 - 4 * LINE;
    /** The line over the hold and the inventory that names them. */
    private static final int LABEL_Y = PodMenu.INVENTORY_Y - 12;

    /**
     * The one line between the parts and the labels. It says a refusal, or else what loose ore costs while the seated
     * player's pack holds some, or else the intro.
     */
    private static final int MESSAGE_Y = LABEL_Y - 12;

    private static final int PAGE_BUTTON = 14;
    /** The widest a ghost slot's tooltip line runs before it wraps: well inside the narrowest GUI's 320. */
    public static final int GHOST_TOOLTIP_WIDTH = 160;

    /** The content the wide layout takes: to the hold's right edge. */
    private static final int WIDE_WIDTH = PodMenu.HOLD_X + PodMenu.HOLD_COLUMNS * SLOT - 1;

    /** Narrow: the rack's row, the last row of parts, so the readouts have the room over it. */
    private static final int NARROW_RACK_Y = PodMenu.PARTS_Y + 3 * SLOT;
    /**
     * Narrow: the content of the narrowest GUI, 320 wide less the CRT's margins, where the panel does not fit. The
     * narrow layout takes no more.
     */
    private static final int NARROW_WIDTH = 272;

    private static final int NARROW_STORES_COLUMNS = 4;
    /** Narrow: the column right of the hold, for the hopper's rows and the strongbox's under them. */
    private static final int NARROW_STORES_X = NARROW_WIDTH - NARROW_STORES_COLUMNS * SLOT + 1;
    /** Narrow: the message line, over the pack with room to wrap once. */
    private static final int NARROW_MESSAGE_Y = PodMenu.INVENTORY_Y - 25;
    /** Narrow: the column right of the offhand, for the pack's name and the buttons. */
    private static final int NARROW_SIDE_X = PodMenu.OFFHAND_X + SLOT + 3;

    /** Narrow: the two tabs share the column, a gap between them. */
    private static final int TAB_WIDTH = (NARROW_WIDTH - NARROW_SIDE_X - 2) / 2;
    /** Narrow: the tabs' row, well under the pack's name, and the page buttons' under it. */
    private static final int TABS_Y = PodMenu.INVENTORY_Y + 40;

    /** The seat button: as wide as the narrow layout's column by the pack. */
    private static final int SEAT_WIDTH = NARROW_WIDTH - NARROW_SIDE_X;

    /** Narrow: the seat button's row, between the pack's name and the tabs. */
    private static final int SEAT_Y = TABS_Y - PAGE_BUTTON - 4;
    /** Narrow: the lights switch's row, at the top of the column by the pack, clear of a fitter's seat buttons. */
    private static final int LIGHTS_Y = PodMenu.INVENTORY_Y;
    /** Wide: the lights switch, with room for its longest label beside the panel's knob. */
    private static final int LIGHTS_WIDTH = 96;

    /** Narrow: the rows of the two seat buttons of a pod with a fitter's seat (#713), which share the same room. */
    private static final int FIRST_SEAT_Y = PodMenu.INVENTORY_Y + 13;

    private static final int SECOND_SEAT_Y = FIRST_SEAT_Y + PAGE_BUTTON - 1;

    /** Between the rack's last slot and the brick press's button. */
    private static final int PRESS_GAP = 1;
    /** Wide: how far the button goes past the hold's edge, to the content's own: its count needs the room. */
    private static final int PRESS_PAST = 1;

    private static final int NARROW_PAGES_Y = TABS_Y + PAGE_BUTTON + 6;
    /** The left edge of the parts, and in the narrow layout of the hold: the pack's, a frame in from the content's. */
    private static final int PACK_X = 1;
    /** Where a slot of the view not shown waits: far off any window. */
    private static final int PARKED = -10_000;

    /** What the narrow layout shows over the pack. The wide one shows both. */
    public enum View {
        /** The part slots, the fuel slot and its gauge, the readouts and the slag rack. */
        PARTS,
        /** A page of the hold, the spoil hopper and the strongbox. */
        CARGO
    }

    /** A slot's place from the content's top left. */
    private record Spot(int x, int y) {}

    /** Where the bar of the rows of parts sits, between them and the hopper: from the content's left edge. */
    private static final int BAR_X = PodMenu.PART_COLUMNS * SLOT + 1;

    /** The map's parts, which have the last places: a new one shows in the scanner's view, so few look for it here. */
    private static final Set<ComponentTrack> LAST = EnumSet.range(ComponentTrack.MAP_MEMORY, ComponentTrack.MAP_XRAY);

    /** The tracks with a slot on this pod's screen, in the order of their places, as last laid out. */
    private List<ComponentTrack> tracks = List.of();

    /** The rows of parts: as many as the tracks take, {@link PodMenu#PART_ROWS} of them on the screen. */
    private final ScrollList partRows = new ScrollList(
            "screen.deepcharter.pod.scroll",
            () -> Mth.positiveCeilDiv(tracks.size(), PodMenu.PART_COLUMNS),
            () -> PodMenu.PART_ROWS,
            this::placeSlots);

    /** Every slot's place in the wide layout, by its index, as the menu made them. */
    private final List<Spot> wide;

    private boolean narrow;
    private View view = View.PARTS;
    private @Nullable CrtButton previous;
    private @Nullable CrtButton next;
    private @Nullable CrtButton partsTab;
    private @Nullable CrtButton cargoTab;
    /** To each work seat, or from it (#923, #713): shown aboard a pod that has it. */
    private final Map<PodSeat, CrtButton> seats = new EnumMap<>(PodSeat.class);
    /** What the server said a click moved, until the next click or view. */
    private @Nullable Component note;
    /** Works the brick press for one batch (#2508): shown beside the rack while the pod has a press that works. */
    private @Nullable CrtButton press;
    /** Whether the press's button has its tooltip now. */
    private boolean pressTipped;
    /** The offer that each seat button's tooltip was made for. */
    private final Map<PodSeat, PodSeats.Swap> tipped = new EnumMap<>(PodSeat.class);
    /** The lamps' switch (#2820). */
    private @Nullable CrtButton lights;
    /** The lamps' state the switch's label and tooltip were made for. */
    private PodLights.@Nullable Lamps lit;
    /** Whether the switch's tooltip was made for a wreck, which fuel does nothing for. */
    private boolean litWreck;
    /** Whether the switch has its tooltip now. */
    private boolean litTipped;
    /** Whether {@link #note} is of a swapped part, which both layouts say; a move is said in the narrow one. */
    private boolean swapNote;

    public PodScreen(PodMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, Component.translatable("screen.deepcharter.pod.intro"), new TypewriterSound());
        this.wide = menu.slots.stream().map(slot -> new Spot(slot.x, slot.y)).toList();
    }

    /** Shows {@code shown} in the narrow layout, as its tab does. */
    public void show(View shown) {
        if (view != shown) {
            note = null;
        }
        view = shown;
        placeSlots();
        showButtons();
    }

    /** Whether {@code slot} is on the screen: not one of the narrow layout's other view, nor in a row scrolled off. */
    public boolean shows(Slot slot) {
        return slot.x != PARKED;
    }

    /** Scrolls the rows of parts, if need be, to show {@code track}'s slot. */
    private void reveal(ComponentTrack track) {
        int place = tracks.indexOf(track);
        if (place < 0) {
            return;
        }
        int row = place / PodMenu.PART_COLUMNS;
        if (row < partRows.first()) {
            partRows.scrollTo(row);
        } else if (row >= partRows.first() + PodMenu.PART_ROWS) {
            partRows.scrollTo(row - PodMenu.PART_ROWS + 1);
        }
    }

    /** The bar beside the rows of parts, while they scroll and their view shows. */
    // test-seam: the layout test checks what lies on the bar, and a client test clicks its arrow, as with CrtScreen
    public Optional<ScrollList.Bar> scrollBar() {
        return partRows.bar();
    }

    /**
     * The server put a shift-click into menu slot {@code slot}, as {@code line} says: said if it is out of view. A
     * swapped part ({@link PodMovedPayload#ANY_SLOT}) is said whatever is in view. A part's row is scrolled to first.
     */
    void moved(int slot, Component line) {
        if (slot != PodMovedPayload.ANY_SLOT) {
            for (ComponentTrack track : ComponentTrack.values()) {
                if (menu.partSlot(track).index == slot) {
                    reveal(track);
                }
            }
        }
        if (slot == PodMovedPayload.ANY_SLOT || !shows(menu.getSlot(slot))) {
            note = line;
            swapNote = slot == PodMovedPayload.ANY_SLOT;
        }
    }

    @Override
    protected void slotClicked(Slot slot, int slotId, int button, ContainerInput input) {
        note = null;
        super.slotClicked(slot, slotId, button, input);
        // A part taken up is about to be put on its slot, which may be in a row scrolled off.
        PartFitting.Fittable.of(menu.getCarried()).ifPresent(part -> reveal(part.track()));
    }

    /** Whether the pointer is over the rows of parts or their bar. */
    private boolean overParts(double x, double y) {
        int top = topPos + PodMenu.PARTS_Y - 1;
        return drawn(View.PARTS)
                && x >= leftPos
                && x < leftPos + BAR_X + CrtTuning.current().scrollBarWidth()
                && y >= top
                && y < top + PodMenu.PART_ROWS * SLOT;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        return (partRows.scrolls() && overParts(x, y) && partRows.mouseScrolled(scrollY))
                || super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return partRows.barClicked(event.x(), event.y()) || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return partRows.barDragged(event.y()) || super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        partRows.barReleased();
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int first = partRows.first();
        // A key that moves nothing, at either end of the rows, is not theirs.
        return (drawn(View.PARTS) && partRows.keyPressed(event, this) && partRows.first() != first)
                || super.keyPressed(event);
    }

    private boolean noteShown() {
        return (narrow || swapNote) && note != null && menu.refusal().isEmpty();
    }

    /** Whether what {@code part} holds is drawn now: the wide layout draws both. */
    private boolean drawn(View part) {
        return !narrow || view == part;
    }

    private void placeSlots() {
        for (Slot slot : menu.slots) {
            move(slot, wide.get(slot.index));
        }
        placeParts();
        if (!narrow) {
            return;
        }
        place(menu.fuelSlot(), View.PARTS, new Spot(PodMenu.FUEL_X, PodMenu.PARTS_Y));
        for (int i = 0; i < PodLining.MOST_RACK_SLOTS; i++) {
            place(menu.rackSlot(i), View.PARTS, new Spot(PodMenu.FUEL_X + i * SLOT, NARROW_RACK_Y));
        }
        for (int i = 0; i < PodMenu.HOLD_WINDOW; i++) {
            int x = PACK_X + i % PodMenu.HOLD_COLUMNS * SLOT;
            place(menu.holdSlot(i), View.CARGO, new Spot(x, PodMenu.PARTS_Y + i / PodMenu.HOLD_COLUMNS * SLOT));
        }
        for (int i = 0; i < PodLining.HOPPER_SLOTS; i++) {
            int x = NARROW_STORES_X + i % NARROW_STORES_COLUMNS * SLOT;
            place(menu.hopperSlot(i), View.CARGO, new Spot(x, PodMenu.PARTS_Y + i / NARROW_STORES_COLUMNS * SLOT));
        }
        for (int i = 0; i < PodStrongbox.SLOTS; i++) {
            place(menu.strongboxSlot(i), View.CARGO, new Spot(NARROW_STORES_X + i * SLOT, PodMenu.STRONGBOX_Y));
        }
    }

    /**
     * The tracks this pod's chassis takes, and any that holds a part all the same: a slot that would refuse every part
     * is not shown (#928). All of them while the client does not track the pod.
     */
    private List<ComponentTrack> tracksHere() {
        Optional<PodEntity> pod = menu.pod();
        return Arrays.stream(ComponentTrack.values())
                .filter(track -> pod.isEmpty()
                        || pod.get().chassis().takes(track)
                        || menu.partSlot(track).hasItem())
                // A stable sort: the rest stay in the tracks' own order.
                .sorted(Comparator.comparing(LAST::contains))
                .toList();
    }

    /** The parts are in the same place in both layouts: the rows scrolled to, and their bar beside them. */
    private void placeParts() {
        tracks = tracksHere();
        partRows.beginLayout();
        for (ComponentTrack track : ComponentTrack.values()) {
            int place = tracks.indexOf(track);
            int row = Math.floorDiv(place, PodMenu.PART_COLUMNS) - partRows.first();
            boolean shown = drawn(View.PARTS) && place >= 0 && row >= 0 && row < PodMenu.PART_ROWS;
            int x = PACK_X + place % PodMenu.PART_COLUMNS * SLOT;
            move(menu.partSlot(track), shown ? new Spot(x, PodMenu.PARTS_Y + row * SLOT) : new Spot(PARKED, PARKED));
        }
        if (drawn(View.PARTS)) {
            int top = topPos + PodMenu.PARTS_Y - 1;
            partRows.placeBar(leftPos + BAR_X, top, top + PodMenu.PART_ROWS * SLOT);
        }
    }

    /** Puts {@code slot} of the view {@code part} at {@code spot}, or parks it while the other view shows. */
    private void place(Slot slot, View part, Spot spot) {
        move(slot, view == part ? spot : new Spot(PARKED, PARKED));
    }

    private static void move(Slot slot, Spot spot) {
        SlotPositionAccess access = (SlotPositionAccess) slot;
        access.deepcharter$setX(spot.x());
        access.deepcharter$setY(spot.y());
    }

    @Override
    protected void init() {
        super.init();
        narrow = contentRight() - leftPos < WIDE_WIDTH;
        placeSlots();
        int right = leftPos + (narrow ? NARROW_WIDTH : WIDE_WIDTH);
        int y = topPos + (narrow ? NARROW_PAGES_Y : LABEL_Y - 2);
        partsTab = addTab(View.PARTS, leftPos + NARROW_SIDE_X, "screen.deepcharter.pod.view_parts");
        cargoTab = addTab(View.CARGO, leftPos + NARROW_SIDE_X + TAB_WIDTH + 2, "screen.deepcharter.pod.view_cargo");
        previous = addRenderableWidget(new CrtButton(
                narrow ? leftPos + NARROW_SIDE_X : right - 2 * PAGE_BUTTON - 2,
                y,
                PAGE_BUTTON,
                PAGE_BUTTON - 2,
                Component.literal("<"),
                button -> turn(PodMenu.MenuButton.PREVIOUS_PAGE)));
        next = addRenderableWidget(new CrtButton(
                right - PAGE_BUTTON,
                y,
                PAGE_BUTTON,
                PAGE_BUTTON - 2,
                Component.literal(">"),
                button -> turn(PodMenu.MenuButton.NEXT_PAGE)));
        // Wide: at the end of the title's line, over the hold. Narrow: in the column by the pack, over the tabs.
        tipped.clear();
        seats.put(PodSeat.OPERATOR, addSeat(right - SEAT_WIDTH, PodMenu.MenuButton.SWAP_SEAT));
        seats.put(PodSeat.FITTER, addSeat(right - SEAT_WIDTH, PodMenu.MenuButton.SWAP_FITTER));
        lit = null;
        litTipped = false;
        lights = addRenderableWidget(new CrtButton(
                narrow ? leftPos + NARROW_SIDE_X : leftPos + PACK_X + PodMenu.HOLD_COLUMNS * SLOT - 1 - LIGHTS_WIDTH,
                topPos + (narrow ? LIGHTS_Y : LABEL_Y - 2),
                narrow ? SEAT_WIDTH : LIGHTS_WIDTH,
                PAGE_BUTTON - 2,
                Component.empty(),
                button -> {
                    note = null;
                    turn(lit == PodLights.Lamps.OFF ? PodMenu.MenuButton.LIGHTS_ON : PodMenu.MenuButton.LIGHTS_OFF);
                }));
        // Right of the rack's slots in either layout, where the bricks go.
        int pressX = (narrow ? PodMenu.FUEL_X : PodMenu.RACK_X) + PodMenu.RACK_ROOM * SLOT + PRESS_GAP;
        press = addRenderableWidget(new CrtButton(
                leftPos + pressX,
                topPos + (narrow ? NARROW_RACK_Y : PodMenu.RACK_Y) + 1,
                (narrow ? NARROW_WIDTH : WIDE_WIDTH + PRESS_PAST) - pressX,
                PAGE_BUTTON,
                Component.empty(),
                button -> {
                    note = null;
                    turn(PodMenu.MenuButton.PRESS_BRICK);
                }));
        pressTipped = false;
        showButtons();
    }

    /** The press's button says what a press makes, or how far the batch under way is and takes no second one. */
    private void showPress() {
        CrtButton button = Objects.requireNonNull(press, "<built by init()>");
        button.visible =
                drawn(View.PARTS) && menu.pod().filter(PodPress::fitted).isPresent();
        PodPress.State state = menu.pod().map(PodPress::of).orElse(PodPress.State.NONE);
        button.active = !state.working();
        // The tip would lie on the rack's count and on what the press answers, so it goes while they have news.
        boolean tips = !state.working() && note == null && menu.refusal().isEmpty();
        if (tips != pressTipped) {
            pressTipped = tips;
            button.setTooltip(tips ? Tooltip.create(pressTip(fitting())) : null);
        }
        button.setMessage(
                state.working()
                        ? Component.translatable("screen.deepcharter.pod.pressing", state.made(), state.batch())
                        : Component.translatable("screen.deepcharter.pod.press", brickOffer()));
    }

    /** The bricks a press of the button would make now. */
    private int brickOffer() {
        LocalPlayer player = minecraft.player;
        return player == null
                ? 0
                : menu.pod()
                        .map(pod -> PodPress.makes(pod, player.getInventory()))
                        .orElse(0);
    }

    /** Whether the player works the press from the fitter's seat, where the pod need not stand still (#713). */
    private boolean fitting() {
        LocalPlayer player = minecraft.player;
        return player != null
                && menu.pod().filter(pod -> PodSeat.isFitter(pod, player)).isPresent();
    }

    private static Component pressTip(boolean fitting) {
        PodPressTuning tuning = PodPressTuning.DEFAULT;
        return Component.translatable(
                fitting ? "screen.deepcharter.pod.press_tip_fitter" : "screen.deepcharter.pod.press_tip",
                tuning.batch(),
                tuning.batch() * PodLiningTuning.DEFAULT.spoilPerBrick(),
                String.format(Locale.ROOT, "%.1f", tuning.batchSeconds()));
    }

    private CrtButton addSeat(int wideX, PodMenu.MenuButton press) {
        return addRenderableWidget(new CrtButton(
                narrow ? leftPos + NARROW_SIDE_X : wideX,
                narrow ? topPos + SEAT_Y : topPos,
                SEAT_WIDTH,
                PAGE_BUTTON - 2,
                Component.empty(),
                button -> turn(press)));
    }

    /** What the button of {@code workSeat} would do: nothing on foot, or in a pod with no such seat. */
    private PodSeats.Swap seatOffer(PodSeat workSeat) {
        LocalPlayer player = minecraft.player;
        return menu.seated() && player != null
                ? menu.pod().map(pod -> PodSeats.offer(pod, player, workSeat)).orElse(PodSeats.Swap.NONE)
                : PodSeats.Swap.NONE;
    }

    private void showSeats() {
        seats.forEach(this::showSeat);
        // The launcher's is first in either layout, and by itself where it always was.
        CrtButton launcher = button(PodSeat.OPERATOR);
        CrtButton fitter = button(PodSeat.FITTER);
        if (narrow) {
            launcher.setY(topPos + (fitter.visible ? FIRST_SEAT_Y : SEAT_Y));
            fitter.setY(topPos + SECOND_SEAT_Y);
        } else {
            launcher.setX(fitter.getX() - (fitter.visible ? SEAT_WIDTH + 2 : 0));
        }
    }

    private CrtButton button(PodSeat workSeat) {
        return Objects.requireNonNull(seats.get(workSeat), "<built by init()>");
    }

    private void showSeat(PodSeat workSeat, CrtButton button) {
        PodSeats.Swap offer = seatOffer(workSeat);
        button.visible = offer != PodSeats.Swap.NONE;
        button.active = offer.moves();
        boolean launcher = workSeat == PodSeat.OPERATOR;
        button.setMessage(Component.translatable(
                switch (offer) {
                    case TO_LAUNCHER, TO_FITTER, NOT_AT_REST, TAKEN, FITTER_TAKEN, NONE ->
                        launcher ? "screen.deepcharter.pod.seat_launcher" : "screen.deepcharter.pod.seat_fitter";
                    case TO_CONTROLS, FULL, FRONT_TAKEN -> "screen.deepcharter.pod.seat_controls";
                    case TO_NAVIGATOR -> "screen.deepcharter.pod.seat_navigator";
                }));
        if (tipped.put(workSeat, offer) != offer) {
            String tip = launcher ? "screen.deepcharter.pod.seat_tip" : "screen.deepcharter.pod.seat_tip_fitter";
            button.setTooltip(Tooltip.create(offer.line().orElseGet(() -> Component.translatable(tip))));
        }
    }

    /** The switch says ON or OFF, or which of the part and the power is missing, and then takes no press. */
    private void showLights() {
        CrtButton button = Objects.requireNonNull(lights, "<built by init()>");
        Optional<PodLights.Lamps> now = menu.pod().map(PodLights::lamps);
        button.visible = now.isPresent();
        // A wreck has no power either, so the lamps' state alone does not tell a dry pod from one.
        boolean wreck = menu.pod().filter(Wrecks::isWreck).isPresent();
        // The tip would lie on the line a press has just put up, so it goes while that line has news.
        boolean tips = note == null && menu.refusal().isEmpty();
        if (now.isEmpty() || (now.get() == lit && wreck == litWreck && tips == litTipped)) {
            return;
        }
        lit = now.get();
        litWreck = wreck;
        litTipped = tips;
        button.active = lit == PodLights.Lamps.ON || lit == PodLights.Lamps.OFF;
        String state = lit.name().toLowerCase(Locale.ROOT);
        button.setMessage(Component.translatable("screen.deepcharter.pod.lights." + state));
        String tip =
                "screen.deepcharter.pod.lights_tip." + (wreck && lit == PodLights.Lamps.NO_POWER ? "wreck" : state);
        button.setTooltip(tips ? Tooltip.create(Component.translatable(tip)) : null);
    }

    private CrtButton addTab(View shown, int x, String label) {
        return addRenderableWidget(new CrtButton(
                x, topPos + TABS_Y, TAB_WIDTH, PAGE_BUTTON, Component.translatable(label), button -> show(shown)));
    }

    private void turn(PodMenu.MenuButton button) {
        if (minecraft.player != null
                && minecraft.gameMode != null
                && menu.clickMenuButton(minecraft.player, button.id())) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button.id());
        }
    }

    private void showButtons() {
        CrtButton parts = Objects.requireNonNull(partsTab, "<built by init()>");
        CrtButton cargo = Objects.requireNonNull(cargoTab, "<built by init()>");
        parts.visible = narrow;
        cargo.visible = narrow;
        parts.selected(view == View.PARTS);
        cargo.selected(view == View.CARGO);
        boolean paged = menu.pages() > 1 && drawn(View.CARGO);
        CrtButton back = Objects.requireNonNull(previous, "<built by init()>");
        CrtButton forward = Objects.requireNonNull(next, "<built by init()>");
        back.visible = paged;
        forward.visible = paged;
        back.active = menu.page() > 0;
        forward.active = menu.page() + 1 < menu.pages();
        showSeats();
        showLights();
        showPress();
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        // The parts come a moment after the screen opens, and one may come or go while it is open.
        if (!tracksHere().equals(tracks)) {
            placeSlots();
        }
        showButtons();
    }

    @Override
    protected boolean labelsBeside() {
        return false;
    }

    @Override
    protected int refusalTop(int below) {
        return messageTop();
    }

    @Override
    protected int introTop() {
        return messageTop();
    }

    private int messageTop() {
        return narrow ? NARROW_MESSAGE_Y : MESSAGE_Y;
    }

    @Override
    protected boolean introShown() {
        // The intro is about the part slots over it.
        return drawn(View.PARTS) && menu.refusal().isEmpty() && !looseOreShown() && !noteShown();
    }

    /** Whether the message line says what loose ore costs: from a seat, with ore in the pack and no refusal to show. */
    private boolean looseOreShown() {
        return menu.seated() && menu.refusal().isEmpty() && !noteShown() && packHoldsOre();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick);
        CrtTuning tuning = CrtTuning.current();
        for (ComponentTrack track : ComponentTrack.values()) {
            Optional<PodMenu.Condition> condition = menu.condition(track);
            if (condition.isPresent() && condition.get() != PodMenu.Condition.WORKING) {
                Slot slot = menu.partSlot(track);
                int x = leftPos + slot.x;
                int y = topPos + slot.y;
                CrtDraw.border(graphics, x - 1, y - 1, x + SLOT - 1, y + SLOT - 1, tuning.refusalColor());
            }
        }
        // The offhand's frame is lit, so it does not read as a tenth hotbar slot.
        Slot offhand = menu.offhandSlot();
        int offhandX = leftPos + offhand.x;
        int offhandY = topPos + offhand.y;
        CrtDraw.border(
                graphics, offhandX - 1, offhandY - 1, offhandX + SLOT - 1, offhandY + SLOT - 1, tuning.phosphorColor());
        partRows.drawBar(graphics);
        partRows.bar().ifPresent(bar -> hiddenFaults(graphics, tuning, bar));
        gaugeBox().ifPresent(box -> gauge(graphics, tuning, box));
        readouts(graphics, tuning);
    }

    /**
     * Frames the bar's arrow toward a part in a row scrolled off that does not work as fitted, in the colour of its own
     * frame.
     */
    private void hiddenFaults(GuiGraphicsExtractor graphics, CrtTuning tuning, ScrollList.Bar bar) {
        for (boolean above : new boolean[] {true, false}) {
            if (!hiddenFaults(above).isEmpty()) {
                CrtDraw.border(
                        graphics,
                        bar.left(),
                        above ? bar.top() : bar.trackBottom(),
                        bar.right(),
                        above ? bar.trackTop() : bar.bottom(),
                        tuning.refusalColor());
            }
        }
    }

    /**
     * The tracks whose part does not work as fitted, in a row scrolled off {@code above} or below the rows shown, the
     * nearest row first.
     */
    private List<ComponentTrack> hiddenFaults(boolean above) {
        return tracks.stream()
                .filter(track -> menu.condition(track)
                        .filter(condition -> condition != PodMenu.Condition.WORKING)
                        .isPresent())
                .filter(track -> !shows(menu.partSlot(track)))
                .filter(track -> above == (row(track) < partRows.first()))
                .sorted(Comparator.comparingInt(track -> above ? -row(track) : 0))
                .toList();
    }

    /** The row of parts {@code track} is in, from the top. */
    private int row(ComponentTrack track) {
        return tracks.indexOf(track) / PodMenu.PART_COLUMNS;
    }

    /** Each part's name and its fault, as its own slot's tooltip says them. */
    private List<Component> faultLines(List<ComponentTrack> faulty) {
        return faulty.stream()
                .flatMap(track -> Stream.concat(
                        Stream.of(menu.partSlot(track).getItem().getHoverName()), menu.conditionLines(track).stream()))
                .toList();
    }

    /** What the pointer on a framed arrow of the bar reads (#2770): empty off the bar and on an arrow with no frame. */
    private List<Component> arrowLines(int x, int y) {
        Optional<ScrollList.Bar> shown = partRows.bar();
        if (shown.isEmpty() || x < shown.get().left() || x >= shown.get().right()) {
            return List.of();
        }
        ScrollList.Bar bar = shown.get();
        if (y >= bar.top() && y < bar.trackTop()) {
            return faultLines(hiddenFaults(true));
        }
        return y >= bar.trackBottom() && y < bar.bottom() ? faultLines(hiddenFaults(false)) : List.of();
    }

    /** The narrator says which rows of parts show, and which part out of view does not work and why. */
    @Override
    public Component getNarrationMessage() {
        Component rows = partRows.narrate(super.getNarrationMessage());
        List<Component> faults = faultLines(Stream.concat(hiddenFaults(true).stream(), hiddenFaults(false).stream())
                .toList());
        return faults.isEmpty()
                ? rows
                : Component.literal(rows.getString() + ". "
                        + faults.stream().map(Component::getString).collect(Collectors.joining(". ")));
    }

    /** Where the tank's gauge is on the screen, right of the fuel slot; empty while its view does not show. */
    public Optional<ScreenRectangle> gaugeBox() {
        return drawn(View.PARTS)
                ? Optional.of(
                        new ScreenRectangle(leftPos + GAUGE_X, topPos + PodMenu.PARTS_Y + 1, GAUGE_WIDTH, GAUGE_HEIGHT))
                : Optional.empty();
    }

    /** The tank's gauge: a frame and a bar as full as the tank. */
    private void gauge(GuiGraphicsExtractor graphics, CrtTuning tuning, ScreenRectangle box) {
        int x = box.left();
        int y = box.top();
        CrtDraw.border(graphics, x, y, x + GAUGE_WIDTH, y + GAUGE_HEIGHT, tuning.dimColor());
        int tank = Math.max(1, menu.tankTenths());
        int filled = Math.round((GAUGE_WIDTH - 2) * Math.min(1f, (float) menu.fuelTenths() / tank));
        if (filled > 0) {
            graphics.fill(x + 1, y + 1, x + 1 + filled, y + GAUGE_HEIGHT - 1, tuning.phosphorColor());
        }
    }

    private static String tenths(int tenths) {
        return String.format(Locale.ROOT, "%d.%d", tenths / 10, tenths % 10);
    }

    /**
     * The readouts right of the gauge: the hold's mass, the hopper's spoil and the rack's slag brick, each store
     * against its size, so a fused brick has a place on screen (#1649).
     */
    public List<String> readouts() {
        PodLiningTuning lining = PodLiningTuning.DEFAULT;
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("screen.deepcharter.pod.mass", OreEncumbrance.shown(menu.massTenths())));
        lines.add(
                menu.spoil() >= 0
                        ? Component.translatable("screen.deepcharter.pod.spoil", menu.spoil(), lining.spoilCapacity())
                        : Component.translatable("screen.deepcharter.pod.no_hopper"));
        lines.add(Component.translatable(
                "screen.deepcharter.pod.gauge", tenths(menu.fuelTenths()), OreEncumbrance.shown(menu.tankTenths())));
        // A stock pod with no hopper and no brick has no rack line: brick is the Brickworks' business (#2206). The
        // line is last, over the rack's slot.
        if (menu.rackShown()) {
            lines.add(Component.translatable("screen.deepcharter.pod.rack", menu.bricks(), menu.rackSize()));
        }
        return lines.stream()
                .map(line -> line.getString().toUpperCase(Locale.ROOT))
                .toList();
    }

    /** The readouts, and the names over the hold and the pack. */
    private void readouts(GuiGraphicsExtractor graphics, CrtTuning tuning) {
        // Over the rack's slot in either layout: four lines end where its frame starts.
        int y = topPos + (narrow ? NARROW_RACK_Y - 1 - 4 * LINE : READOUTS_Y);
        int readoutX = leftPos + (narrow ? PodMenu.FUEL_X : READOUT_X);
        List<String> lines = drawn(View.PARTS) ? readouts() : List.of();
        for (int i = 0; i < lines.size(); i++) {
            // The rack's line is the last: one that holds more than it takes is in the refusals' colour.
            boolean over = i == lines.size() - 1 && menu.rackOver();
            int colour = over ? tuning.refusalColor() : tuning.phosphorColor();
            CrtDraw.glowText(graphics, font, lines.get(i), readoutX, y, colour);
            y += LINE;
        }
        // Narrow: the page is said by the page buttons, so the count fits between a long serial and the hold's edge.
        Component hold = !narrow && menu.pages() > 1
                ? Component.translatable(
                        "screen.deepcharter.pod.hold_page",
                        menu.occupied(),
                        menu.capacity(),
                        menu.page() + 1,
                        menu.pages())
                : Component.translatable("screen.deepcharter.pod.hold", menu.occupied(), menu.capacity());
        // Narrow: on the title's line, in both views, so a stack shift-clicked into the hold still shows somewhere.
        // In the cargo view it ends at the hold's right edge, to read as the hold's and not the stores'.
        String held = hold.getString().toUpperCase(Locale.ROOT);
        // A hold of less than a row is narrower than the grid.
        int columns = Math.min(PodMenu.HOLD_COLUMNS, menu.shown());
        int heldRight = view == View.CARGO ? leftPos + PACK_X + columns * SLOT - 1 : contentRight();
        CrtDraw.glowText(
                graphics,
                font,
                held,
                narrow ? heldRight - CrtText.width(font, held) : leftPos + PodMenu.HOLD_X,
                narrow ? topPos : topPos + LABEL_Y,
                tuning.phosphorColor());
        // Narrow: the hopper's count over its column, as the readouts that say it are in the other view.
        if (narrow && view == View.CARGO && menu.hopperShown() && menu.spoil() >= 0) {
            String spoil = Component.translatable(
                            "screen.deepcharter.pod.spoil", menu.spoil(), PodLiningTuning.DEFAULT.spoilCapacity())
                    .getString()
                    .toUpperCase(Locale.ROOT);
            int x = leftPos + NARROW_WIDTH - 1 - CrtText.width(font, spoil);
            CrtDraw.glowText(graphics, font, spoil, x, topPos, tuning.phosphorColor());
        }
        if (narrow && view == View.CARGO && menu.pages() > 1) {
            String paged = Component.translatable("screen.deepcharter.pod.page", menu.page() + 1, menu.pages())
                    .getString()
                    .toUpperCase(Locale.ROOT);
            CrtDraw.glowText(
                    graphics,
                    font,
                    paged,
                    leftPos + (NARROW_SIDE_X + NARROW_WIDTH - CrtText.width(font, paged)) / 2,
                    topPos + NARROW_PAGES_Y + 2,
                    tuning.phosphorColor());
        }
        if (noteShown()) {
            String said = Objects.requireNonNull(note, "shown").getString().toUpperCase(Locale.ROOT);
            wrappedText(graphics, said, topPos + messageTop(), tuning.phosphorColor());
        }
        if (looseOreShown()) {
            String loose = Component.translatable(
                            "screen.deepcharter.pod.loose", Math.round(LooseOreTuning.DEFAULT.weightFactor()))
                    .getString()
                    .toUpperCase(Locale.ROOT);
            wrappedText(graphics, loose, topPos + messageTop(), tuning.refusalColor());
        }
        // Narrow: beside the hotbar, so it heads no button, and in the parts' view only: the page buttons have that
        // row in the cargo's.
        if (drawn(View.PARTS)) {
            CrtDraw.glowText(
                    graphics,
                    font,
                    Component.translatable("screen.deepcharter.pod.pack")
                            .getString()
                            .toUpperCase(Locale.ROOT),
                    leftPos + (narrow ? NARROW_SIDE_X : 1),
                    topPos + (narrow ? PodMenu.OFFHAND_Y + 5 : LABEL_Y),
                    tuning.dimColor());
        }
    }

    /** A fitted part's slot carries its tier, as a stack carries its count. */
    @Override
    protected void extractSlot(GuiGraphicsExtractor graphics, Slot slot, int mouseX, int mouseY) {
        super.extractSlot(graphics, slot, mouseX, mouseY);
        if (!isPart(slot) || !slot.hasItem()) {
            return;
        }
        ComponentItems.labelOf(slot.getItem()).ifPresent(label -> {
            String tier = String.valueOf(label.tier());
            int color = menu.condition(ComponentItems.trackOf(slot.getItem()).orElseThrow())
                            .filter(condition -> condition == PodMenu.Condition.WORKING)
                            .isPresent()
                    ? CrtTuning.current().phosphorColor()
                    : CrtTuning.current().refusalColor();
            graphics.text(font, tier, slot.x + SLOT - 1 - font.width(tier), slot.y + SLOT - 1 - font.lineHeight, color);
        });
    }

    /** Whether the player's pack holds ore, loose or in a container: what the loose-ore line is about. */
    private boolean packHoldsOre() {
        return minecraft.player != null && LooseOre.inPack(minecraft.player).any();
    }

    private boolean isPart(Slot slot) {
        return slot instanceof SlottedMenu.RuleSlot typed && typed.rule().locks();
    }

    /** A fitted part's tooltip says how it works on this pod; a hold stack's names the key that dumps it. */
    @Override
    protected List<Component> getTooltipFromContainerItem(ItemStack stack) {
        List<Component> lines = new ArrayList<>(super.getTooltipFromContainerItem(stack));
        Slot hovered = hoveredSlot;
        if (hovered != null && (menu.isHold(hovered) || menu.isStore(hovered))) {
            Component drop = minecraft.options.keyDrop.getTranslatedKeyMessage();
            lines.add(Component.translatable("screen.deepcharter.pod.dump_tip", drop, drop));
        }
        if (hovered != null && menu.isHopper(hovered)) {
            lines.add(hopperTip());
        }
        // A shift-click fits a unit without the cursor ever reaching an empty slot, so the unit says it too (#2217).
        if (hovered != null
                && !isPart(hovered)
                && PartFitting.Fittable.of(stack).isPresent()) {
            lines.add(replaces(stack).orElseGet(PodMenu::fittedForGood));
        }
        if (hovered != null && isPart(hovered)) {
            lines.remove(ComponentItems.fitLine(true));
            lines.remove(ComponentItems.fitLine(false));
            ComponentItems.trackOf(stack).ifPresent(track -> lines.addAll(menu.conditionLines(track)));
        }
        return lines;
    }

    /**
     * What putting {@code unit} on its filled slot does to the part there, said before it is done. Empty for an empty
     * slot, or a unit that would not fit.
     */
    private Optional<Component> replaces(ItemStack unit) {
        PartFitting.Fittable part = PartFitting.Fittable.of(unit).orElseThrow();
        ComponentTrack track = part.track();
        SlottedMenu.RuleSlot slot = menu.partSlot(track);
        // A pod with no papers takes no unit. Whose pod another is the client cannot tell, so the lines say no "your".
        Optional<PodEntity> pod = menu.pod();
        Optional<CharterId> owner = pod.flatMap(PodComponents::registration).map(PodComponents.Registration::owner);
        if (owner.isEmpty() || !slot.hasItem() || slot.rule().refusal(unit).isPresent()) {
            return Optional.empty();
        }
        if (part.label().isPresent()) {
            // A void part of another charter drops at the pod: it is not handed to the player.
            boolean own =
                    PodComponents.partOf(pod.orElseThrow(), track, owner.get()).isPresent();
            return Optional.of(Component.translatable(
                    own ? "screen.deepcharter.pod.replaces_dropped" : "screen.deepcharter.pod.replaces_void"));
        }
        int tier = part.tier();
        // Only a void part of another charter is under a tier 1 unit that fits.
        return Optional.of(
                tier == 1
                        ? Component.translatable("screen.deepcharter.pod.replaces_void")
                        : Component.translatable("screen.deepcharter.pod.replaces", tier - 1));
    }

    /**
     * An empty part slot names what is there: the stock part, or nothing yet. The empty offhand names itself and the
     * key that fills it.
     */
    @Override
    protected void extractTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        super.extractTooltip(graphics, mouseX, mouseY);
        Slot hovered = hoveredSlot;
        if (hovered == menu.offhandSlot()
                && !hovered.hasItem()
                && menu.getCarried().isEmpty()) {
            Component swap = minecraft.options.keySwapOffhand.getTranslatedKeyMessage();
            graphics.setTooltipForNextFrame(
                    font, Component.translatable("screen.deepcharter.pod.offhand", swap), mouseX, mouseY);
        }
        ItemStack carried = menu.getCarried();
        PartFitting.Fittable.of(carried)
                .filter(part -> menu.partSlot(part.track()) == hovered)
                .flatMap(part -> replaces(carried))
                .ifPresent(line -> graphics.setTooltipForNextFrame(font, ghostTooltip(font, line), mouseX, mouseY));
        List<FormattedCharSequence> arrow = arrowLines(mouseX, mouseY).stream()
                .flatMap(line -> ghostTooltip(font, line).stream())
                .toList();
        if (!arrow.isEmpty()) {
            graphics.setTooltipForNextFrame(font, arrow, mouseX, mouseY);
        }
        if (hovered != null) {
            List<FormattedCharSequence> tip = emptySlotTooltip(hovered);
            if (!tip.isEmpty()) {
                graphics.setTooltipForNextFrame(font, tip, mouseX, mouseY);
            }
        }
    }

    /**
     * What an empty slot's tooltip says under the cursor: what is there, and on a part slot that a fitted part stays,
     * said before the player drops a unit on it (#2217). Empty for a filled slot, a slot with nothing to say, and a
     * carried stack over anything but a part slot.
     */
    private List<FormattedCharSequence> emptySlotTooltip(Slot slot) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        if (!(slot instanceof SlottedMenu.RuleSlot typed) || slot.hasItem()) {
            return lines;
        }
        if (menu.getCarried().isEmpty()) {
            // Wrapped, so a long ghost line (the strongbox's, #1878) fits the narrowest GUI.
            if (menu.isHopper(slot)) {
                lines.addAll(ghostTooltip(font, hopperTip()));
            } else {
                typed.rule().ghost().ifPresent(ghost -> lines.addAll(ghostTooltip(font, ghost.label())));
            }
        }
        if (isPart(slot)) {
            lines.addAll(ghostTooltip(font, PodMenu.fittedForGood()));
        }
        return lines;
    }

    /** What the hopper is for, and how full it is: on every one of its slots. */
    private Component hopperTip() {
        return Component.translatable(
                "screen.deepcharter.pod.hopper_tip", menu.hopperCount(), PodLiningTuning.DEFAULT.spoilCapacity());
    }

    /** A ghost slot's tooltip, wrapped at {@link #GHOST_TOOLTIP_WIDTH}. */
    public static List<FormattedCharSequence> ghostTooltip(Font font, Component label) {
        return font.split(label, GHOST_TOOLTIP_WIDTH);
    }
}
