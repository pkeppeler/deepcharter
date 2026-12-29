package io.github.pkeppeler.deepcharter.client.fuel;

import io.github.pkeppeler.deepcharter.charter.CharterView;
import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.pad.PadScreen;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.PodSwitch;
import io.github.pkeppeler.deepcharter.client.terminal.ShownPod;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalNoticeLine;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.HoveredItemScreen;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.fuel.CoolantPump;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelPrices;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pad.PadView;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import org.jspecify.annotations.Nullable;

/**
 * The online screen of the fuel pump: the account, the tank of the pod parked at the pump, and the original's buttons,
 * a few fixed amounts, FILL UP, a fuel can for the pack (#2275: bought, then filled) and a spare tank (the reserve
 * tank, #2205). The screen shows what this client can see (the synced pod and charter) and greys out what would
 * certainly be refused; it never decides. The server checks every press and answers with the new view, which {@link
 * #update} takes in place.
 */
public final class FuelPumpScreen extends TerminalViewScreen implements HoveredItemScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_WIDTH = 70;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 6;
    private static final int PADS_WIDTH = 56;

    private final Typewriter typewriter;
    private final List<CrtButton> buyButtons = new ArrayList<>();
    private @Nullable CrtButton fillButton;
    private @Nullable CrtButton coolantButton;
    private @Nullable CrtButton padsButton;
    private @Nullable CrtButton spareButton;
    private @Nullable CrtButton canButton;
    /** Where the coolant line was last drawn, so a test can hold its tip rect to it; -1 before the first frame. */
    private int coolantLineY = -1;

    public FuelPumpScreen(TerminalView view) {
        super(Component.translatable(typeOf(view).block().getDescriptionId()), view, MARGIN);
        this.typewriter = typewriter(
                Component.translatable("screen.deepcharter.fuel_pump.online", Money.format(price())),
                new TypewriterSound());
    }

    /** What a litre costs here: the server charges the price of the band the pump stands in, in the level that is the client's own. */
    private long price() {
        return OutpostRates.fuelPricePerLitre(
                Objects.requireNonNull(Minecraft.getInstance().level, "a pump screen opens in a world"),
                view.pos().getY());
    }

    private static TerminalType typeOf(TerminalView view) {
        return TerminalTypes.get(view.type())
                .orElseThrow(() -> new IllegalStateException("unknown terminal type " + view.type()));
    }

    @Override
    protected void update(TerminalView newer) {
        boolean podsChanged = !view.pods().equals(newer.pods())
                || !view.feature(PadView.class)
                        .map(PadView::awake)
                        .equals(newer.feature(PadView.class).map(PadView::awake));
        view = newer;
        // Only the pod switch and PADS come from the view: a buy keeps the buttons and the focus on the one pressed.
        if (podsChanged) {
            rebuildWidgets();
        } else {
            // The button this answer releases is greyed again here, not only at the next frame.
            refreshButtons(pod());
        }
    }

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    @Override
    protected Optional<Component> keptOfGreeting() {
        return Optional.of(Component.translatable("screen.deepcharter.fuel_pump.price", Money.format(price())));
    }

    /** The view's risk line, which the text below it moves down by. */
    @Override
    protected int noticeHeight() {
        return TerminalNoticeLine.height(font, view, contentWidth(MARGIN));
    }

    @Override
    protected void layout() {
        buyButtons.clear();
        PodSwitch.add(
                font,
                view,
                title.getString().toUpperCase(Locale.ROOT),
                contentLeft(MARGIN),
                contentRight(MARGIN),
                contentTop(MARGIN),
                this::addRenderableWidget,
                this::addRenderableOnly);
        int closeY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        // The row of purchases and FILL UP takes the room there is, down to narrower buttons: at the smallest GUI (320
        // wide) it would leave the screen.
        int columns = FuelTuning.DEFAULT.purchaseSteps().size() + 1;
        int buttonWidth = Math.min(BUTTON_WIDTH, (contentWidth(MARGIN) - (columns - 1) * GAP) / columns);
        addRenderableWidget(new CrtButton(
                contentLeft(MARGIN),
                closeY,
                buttonWidth,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.terminal.close"),
                button -> onClose()));
        // The coolant row (#1666) shares the close row: the canisters are a second, smaller purchase.
        coolantButton = addRenderableWidget(new CrtButton(
                        contentLeft(MARGIN) + buttonWidth + GAP,
                        closeY,
                        buttonWidth,
                        BUTTON_HEIGHT,
                        Component.translatable("screen.deepcharter.fuel_pump.load_coolant"),
                        button -> press(button, CoolantPump.LOAD, new CompoundTag()))
                .about(TerminalWares.about(TerminalTypes.FUEL_PUMP, FuelPump.ware(CoolantPump.LOAD))));
        // The fuel can (#2275): one button, which sells a can to a player with none and fills the one they carry.
        canButton = addRenderableWidget(new CrtButton(
                        contentLeft(MARGIN) + 2 * (buttonWidth + GAP),
                        closeY,
                        buttonWidth,
                        BUTTON_HEIGHT,
                        canLabel(),
                        button -> can(button))
                .about(canAbout()));
        // The reserve tank (#2205), in the close row's last column: the pilot's way to carry fuel out of reach of it.
        spareButton = addRenderableWidget(new CrtButton(
                        contentLeft(MARGIN) + 3 * (buttonWidth + GAP),
                        closeY,
                        buttonWidth,
                        BUTTON_HEIGHT,
                        Component.translatable(
                                "screen.deepcharter.fuel_pump.spare",
                                Money.format(Consumable.RESERVE_FUEL_TANK.price())),
                        button -> pressForEach(RepairStation.BUY, itemArgs(Consumable.RESERVE_FUEL_TANK)))
                .about(TerminalWares.about(TerminalTypes.FUEL_PUMP, RepairStation.ware(Consumable.RESERVE_FUEL_TANK))));
        // The pads (#2208) are pressed here from the seat, on every pump once the Hoist House runs them.
        padsButton = view.feature(PadView.class).filter(PadView::awake).isPresent()
                ? addRenderableWidget(new CrtButton(
                                contentRight(MARGIN) - PADS_WIDTH,
                                closeY,
                                PADS_WIDTH,
                                BUTTON_HEIGHT,
                                Component.translatable("screen.deepcharter.pad.open"),
                                button -> minecraft.gui.setScreen(new PadScreen(view))))
                        .about(Component.translatable("screen.deepcharter.pad.open.about"))
                : null;
        int rowY = closeY - GAP - BUTTON_HEIGHT;
        Component buyAbout = TerminalWares.about(TerminalTypes.FUEL_PUMP, FuelPump.ware(FuelPump.BUY));
        int x = contentLeft(MARGIN);
        for (int litres : FuelTuning.DEFAULT.purchaseSteps()) {
            buyButtons.add(addRenderableWidget(new CrtButton(
                            x,
                            rowY,
                            buttonWidth,
                            BUTTON_HEIGHT,
                            Component.translatable("screen.deepcharter.fuel_pump.buy", litres),
                            button -> buy(litres))
                    .about(buyAbout)));
            x += buttonWidth + GAP;
        }
        fillButton = addRenderableWidget(new CrtButton(
                        x,
                        rowY,
                        buttonWidth,
                        BUTTON_HEIGHT,
                        Component.translatable("screen.deepcharter.fuel_pump.fill"),
                        button -> press(button, FuelPump.FILL, new CompoundTag()))
                .about(TerminalWares.about(TerminalTypes.FUEL_PUMP, FuelPump.ware(FuelPump.FILL))));
        placePads(rows());
    }

    private void buy(int litres) {
        CompoundTag args = new CompoundTag();
        args.putInt(FuelPump.LITRES_KEY, litres);
        pressForEach(FuelPump.BUY, args);
    }

    private void can(Button button) {
        if (carriesCan()) {
            press(button, FuelCan.FILL, new CompoundTag());
            return;
        }
        press(button, RepairStation.BUY, itemArgs(Consumable.FUEL_CAN));
    }

    private static CompoundTag itemArgs(Consumable item) {
        CompoundTag args = new CompoundTag();
        args.putString(RepairStation.ITEM_KEY, item.itemId().toString());
        return args;
    }

    private boolean carriesCan() {
        return minecraft.player != null && FuelCan.carriesReadableOne(minecraft.player);
    }

    private boolean canHasRoom() {
        return minecraft.player != null && FuelCan.toFill(minecraft.player).isPresent();
    }

    /** What the button does now: sell a can at its price, or fill the one carried. */
    private Component canLabel() {
        if (!carriesCan()) {
            return Component.translatable(
                    "screen.deepcharter.fuel_pump.can", Money.format(Consumable.FUEL_CAN.price()));
        }
        return Component.translatable(
                canHasRoom() ? "screen.deepcharter.fuel_pump.fill_can" : "screen.deepcharter.fuel_pump.can_full");
    }

    private Component canAbout() {
        return TerminalWares.about(
                TerminalTypes.FUEL_PUMP,
                carriesCan() ? FuelPump.ware(FuelCan.FILL) : RepairStation.ware(Consumable.FUEL_CAN));
    }

    /** Greys the button out with the reason when the server would refuse it. */
    private void refreshCan(CrtButton can) {
        boolean carried = carriesCan();
        long shortfall = (carried ? price() : Consumable.FUEL_CAN.price()) - balance();
        boolean full = carried && !canHasRoom();
        can.setMessage(canLabel());
        boolean waiting = carried
                ? awaits(FuelCan.FILL, new CompoundTag())
                : awaits(RepairStation.BUY, itemArgs(Consumable.FUEL_CAN));
        can.active = !waiting && !full && shortfall <= 0;
        if (full) {
            can.about(FuelCan.whyNotFilled(Objects.requireNonNull(minecraft.player, "a player carries it")));
        } else if (shortfall > 0) {
            can.about(Component.translatable("screen.deepcharter.fuel_pump.spare_short", Money.format(shortfall)));
        } else {
            can.about(canAbout());
        }
    }

    /** The pod the screen shows: the one the server will fuel. */
    private Optional<PodEntity> pod() {
        if (minecraft == null || minecraft.level == null) {
            return Optional.empty();
        }
        return ShownPod.of(minecraft.level, view);
    }

    private long balance() {
        return ClientCharter.view().map(CharterView::balance).orElse(0L);
    }

    private static Component fuelAbout(boolean wreck, Identifier action) {
        return wreck ? PodFuel.wreckRefusal() : TerminalWares.about(TerminalTypes.FUEL_PUMP, FuelPump.ware(action));
    }

    /** Greys out the buttons that would certainly be refused: no pod, no room, or too poor. FILL needs only a dollar. */
    private void refreshButtons(Optional<PodEntity> pod) {
        float room = pod.map(found -> PodStats.of(found).tankLitres() - FuelPump.litres(found))
                .orElse(0f);
        long price = price();
        // The server takes no money to fuel a wreck (#2372): the fuel buttons grey out and their tips say why.
        boolean wreck = pod.map(Wrecks::isWreck).orElse(false);
        List<Integer> steps = FuelTuning.DEFAULT.purchaseSteps();
        Component buyAbout = fuelAbout(wreck, FuelPump.BUY);
        for (int i = 0; i < buyButtons.size(); i++) {
            int litres = steps.get(i);
            buyButtons.get(i).active = !wreck && room >= litres - 0.001f && balance() >= litres * price;
            buyButtons.get(i).about(buyAbout);
        }
        CrtButton fill = Objects.requireNonNull(fillButton, "FILL UP button is built by layout() in init()");
        fill.active = !awaits(FuelPump.FILL, new CompoundTag()) && !wreck && room > 0.001f && balance() >= price;
        fill.about(fuelAbout(wreck, FuelPump.FILL));
        CrtButton coolant = Objects.requireNonNull(coolantButton, "COOLANT button is built by layout() in init()");
        Optional<String> greyed = coolantGreyed(pod);
        coolant.active = !awaits(CoolantPump.LOAD, new CompoundTag()) && greyed.isEmpty();
        CrtButton spare = Objects.requireNonNull(spareButton, "SPARE TANK button is built by layout() in init()");
        long shortfall = Consumable.RESERVE_FUEL_TANK.price() - balance();
        spare.active = shortfall <= 0;
        Component spareLine =
                TerminalWares.about(TerminalTypes.FUEL_PUMP, RepairStation.ware(Consumable.RESERVE_FUEL_TANK));
        spare.about(
                shortfall <= 0
                        ? spareLine
                        : Component.translatable("screen.deepcharter.fuel_pump.spare_short", Money.format(shortfall)));
        refreshCan(Objects.requireNonNull(canButton, "the can button is built by layout() in init()"));
        // A greyed button says why in its tip (#1666): no part, a full rack or too poor.
        coolant.about(greyed.<Component>map(Component::translatable)
                .orElseGet(() -> TerminalWares.about(TerminalTypes.FUEL_PUMP, FuelPump.ware(CoolantPump.LOAD))));
    }

    /**
     * Why COOLANT would certainly be refused, as the lang key of its greyed tip, or empty when it would not. No
     * pod reads as no part: the pod switch and the tank line already say there is none.
     */
    public Optional<String> coolantGreyed(Optional<PodEntity> pod) {
        String key = "screen.deepcharter.fuel_pump.coolant_greyed.";
        if (pod.isEmpty() || PodCoolant.tier(pod.get()) == 0) {
            return Optional.of(key + "no_part");
        }
        if (CoolantPump.room(pod.get()) <= 0) {
            return Optional.of(key + "full");
        }
        return balance() < CoolantPump.price(1).dollars() ? Optional.of(key + "poor") : Optional.empty();
    }

    /** The fuel can button, whose label changes with what the player carries. */
    // test-seam: FuelPumpClientTest reads its state under either label
    public CrtButton canButton() {
        return Objects.requireNonNull(canButton, "the can button is built by layout() in init()");
    }

    /** The Y the coolant line was last drawn at, -1 before the first frame. */
    // test-seam: FuelPumpClientTest holds the tip's readout rect to the line as drawn, which only the frame knows
    public int coolantLineY() {
        return coolantLineY;
    }

    /** The COOLANT button, for a test that reads its place and state. */
    // test-seam: FuelPumpClientTest pins the button's bounds against CLOSE, which a label lookup cannot give
    public CrtButton coolantButton() {
        return Objects.requireNonNull(coolantButton, "COOLANT button is built by layout() in init()");
    }

    @Override
    public @Nullable Item hoveredItem() {
        if (canButton != null && canButton.isHovered()) {
            return RepairRegistry.item(Consumable.FUEL_CAN);
        }
        return spareButton != null && spareButton.isHovered()
                ? RepairRegistry.item(Consumable.RESERVE_FUEL_TANK)
                : null;
    }

    /** The content area, which a row's tip stays inside. */
    public AboutTip.Bounds tipBounds() {
        return new AboutTip.Bounds(
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN),
                contentBottom(MARGIN),
                contentTop(MARGIN) + font.lineHeight + 14 + noticeHeight(),
                contentTop(MARGIN)
                        + font.lineHeight
                        + 14
                        + noticeHeight()
                        + Math.max(
                                        CrtText.wrap(font, typewriter.text(), contentWidth(MARGIN))
                                                .size(),
                                        1)
                                * (font.lineHeight + CrtTuning.current().lineSpacing()));
    }

    /**
     * Where the readout lines go: the account, what the charter owes under it while it owes (#2196), the tank and the
     * coolant. Where they would reach the purchase row (a small GUI under a long risk notice), the account and the tank
     * share a row and the rows close up.
     */
    private record Rows(int account, int debt, int tank, int coolant, boolean shared) {}

    /** PADS sits at the end of the account line, which moves down as the intro types out. */
    private void placePads(Rows rows) {
        if (padsButton != null) {
            // Beside a one-line intro its top edge would stand in the refusal's room.
            padsButton.setY(Math.max(rows.account() - (BUTTON_HEIGHT - font.lineHeight) / 2, refusalBottom() + 1));
        }
    }

    private Rows rows() {
        int introLines = Math.max(
                CrtText.wrap(font, typewriter.text(), contentWidth(MARGIN)).size(), 1);
        int intro = contentTop(MARGIN)
                + font.lineHeight
                + 14
                + noticeHeight()
                + introLines * (font.lineHeight + CrtTuning.current().lineSpacing());
        int debtRows = AccountText.debtLine().isPresent() ? 1 : 0;
        int step = font.lineHeight + GAP;
        int account = intro + GAP;
        int coolant = account + (2 + debtRows) * step;
        int purchases = contentBottom(MARGIN) - 2 * BUTTON_HEIGHT - GAP;
        if (coolant + font.lineHeight <= purchases) {
            return new Rows(account, account + step, coolant - step, coolant, false);
        }
        int close = font.lineHeight + 1;
        // Clear of the refusal's room, which starts lower under a notice.
        int top = Math.max(intro + GAP / 2, refusalBottom() + 1);
        return new Rows(top, top + close, top, top + (1 + debtRows) * close, true);
    }

    /**
     * The readouts the tip must not cover, as they stand once the intro has typed out: the account, the tank, the
     * coolant and, while the charter owes, the debt.
     */
    public List<AboutTip.Rect> tipReadouts() {
        Rows rows = rows();
        List<AboutTip.Rect> readouts = new ArrayList<>(List.of(
                new AboutTip.Rect(contentLeft(MARGIN), rows.account(), contentWidth(MARGIN), font.lineHeight),
                new AboutTip.Rect(contentLeft(MARGIN), rows.tank(), contentWidth(MARGIN), font.lineHeight),
                new AboutTip.Rect(contentLeft(MARGIN), rows.coolant(), contentWidth(MARGIN), font.lineHeight)));
        if (AccountText.debtLine().isPresent()) {
            readouts.add(new AboutTip.Rect(contentLeft(MARGIN), rows.debt(), contentWidth(MARGIN), font.lineHeight));
        }
        return readouts;
    }

    /** The coolant rack of the pod at the pump (#1666), or that it has no coolant system; nothing with no pod. */
    public static String coolantLine(Optional<PodEntity> pod) {
        if (pod.isEmpty()) {
            return "";
        }
        if (PodCoolant.tier(pod.get()) == 0) {
            return Component.translatable("screen.deepcharter.fuel_pump.no_coolant")
                    .getString();
        }
        int perCanister = PodCoolantTuning.DEFAULT.quenchesPerCanister();
        int holds = PodCoolant.capacity(pod.get()) / perCanister;
        return Component.translatable(
                        holds == 1
                                ? "screen.deepcharter.fuel_pump.coolant_one"
                                : "screen.deepcharter.fuel_pump.coolant",
                        String.format(Locale.ROOT, "%.1f", PodCoolant.canisters(pod.get())),
                        holds,
                        Money.format(FuelPrices.coolantCanister()))
                .getString();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        CrtTuning tuning = CrtTuning.current();
        CrtDraw.header(
                graphics,
                font,
                PodSwitch.title(
                        font,
                        view,
                        title.getString().toUpperCase(Locale.ROOT),
                        contentLeft(MARGIN),
                        contentRight(MARGIN)),
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN));
        TerminalNoticeLine.draw(graphics, font, view, contentLeft(MARGIN), contentTop(MARGIN), contentWidth(MARGIN));
        drawTypewriter(
                graphics,
                typewriter,
                contentLeft(MARGIN),
                contentTop(MARGIN) + font.lineHeight + 14 + noticeHeight(),
                contentWidth(MARGIN));
        Optional<PodEntity> pod = pod();
        Rows rows = rows();
        String account = ClientCharter.view()
                .map(charter -> Component.translatable("screen.deepcharter.terminal.account", Money.format(balance()))
                        .getString())
                .orElse("");
        CrtDraw.glowText(graphics, font, account, contentLeft(MARGIN), rows.account(), tuning.phosphorColor());
        AccountText.debtLine()
                .ifPresent(debt -> CrtDraw.glowText(
                        graphics, font, debt.getString(), contentLeft(MARGIN), rows.debt(), tuning.phosphorColor()));
        String tank = pod.map(found -> Component.translatable(
                                "screen.deepcharter.fuel_pump.tank",
                                String.format(Locale.ROOT, "%.1f", FuelPump.litres(found)),
                                String.format(
                                        Locale.ROOT, "%.0f", PodStats.of(found).tankLitres()))
                        .getString())
                .orElseGet(() -> Component.translatable("screen.deepcharter.fuel_pump.no_pod")
                        .getString());
        int tankX = contentLeft(MARGIN) + (rows.shared() ? CrtText.width(font, account) + 3 * GAP : 0);
        CrtDraw.glowText(graphics, font, tank, tankX, rows.tank(), tuning.phosphorColor());
        int y = rows.coolant();
        CrtDraw.glowText(graphics, font, coolantLine(pod), contentLeft(MARGIN), y, tuning.phosphorColor());
        coolantLineY = y;
        placePads(rows);
        refreshButtons(pod);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        AboutTip.draw(graphics, font, this, tipBounds(), tipReadouts(), mouseX, mouseY);
    }
}
