package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.PodSwitch;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.BadgerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The online screen of the hangar console: buy a bare Mole for a player who has none (free when one is due), restore or scrap the wreck
 * nearest the console, write off the player's own wreck, move the charter's parts to its bigger parked pod, or open the
 * paint shop ({@link HangarPaintScreen}) for the parked pod the header's switch names. The
 * prices are the tuning's, and the server decides every press. A line under the prices says where the player's Mole
 * stands. The server's answer to an action is a new view, which this screen takes in place.
 */
public final class HangarScreen extends CrtScreen implements TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_WIDTH = 260;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 4;
    private static final int CLOSE_WIDTH = 56;
    private static final int TICKS_PER_MINUTE = 1200;
    private static final int MILLIS_PER_TICK = 50;
    private static final int HALF_WIDTH = (BUTTON_WIDTH - GAP) / 2;
    /** One wrapped line of the restore prices, where it is drawn. */
    private record PriceLine(String text, int x, int y) {}

    private TerminalView view;
    private List<PriceLine> priceLines = List.of();
    private List<PriceLine> moleLines = List.of();
    /** The wall-clock time at which the armed Write Off lapses, 0 when it is not armed. */
    private long armedUntilMillis;

    private final Typewriter typewriter;

    public HangarScreen(TerminalView view) {
        super(Component.translatable(HangarTerminal.TYPE.block().getDescriptionId()));
        this.view = view;
        this.armedUntilMillis = armedUntil(view);
        this.typewriter =
                typewriter(Component.translatable("screen.deepcharter.hangar.welcome"), new TypewriterSound());
    }

    @Override
    public boolean accepts(TerminalView other) {
        return view.pos().equals(other.pos()) && view.type().equals(other.type());
    }

    @Override
    public void update(TerminalView newer) {
        view = newer;
        armedUntilMillis = armedUntil(newer);
        rebuildWidgets();
    }

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    @Override
    protected void layout() {
        HangarTuning tuning = HangarTuning.DEFAULT;
        int closeY = contentBottom(MARGIN) - BUTTON_HEIGHT;
        int left = contentLeft(MARGIN);
        PodSwitch.add(
                font,
                view,
                title.getString().toUpperCase(Locale.ROOT),
                contentLeft(MARGIN),
                contentRight(MARGIN),
                contentTop(MARGIN),
                this::addRenderableWidget,
                this::addRenderableOnly);
        addRenderableWidget(new CrtButton(
                left,
                closeY,
                CLOSE_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.terminal.close"),
                button -> onClose()));
        // Move Parts and the rescue tug share the Close row: a third row of buttons would reach the header on the
        // smallest GUI. Each takes its label's width and half the room left, so the longer RESCUE TUG keeps the same
        // padding as MOVE PARTS in the panel's font and in the game's.
        Component move = Component.translatable("screen.deepcharter.hangar.move_parts");
        Component tug = Component.translatable("screen.deepcharter.hangar.buy_tug", Money.format(tuning.tugPrice()));
        int shared = BUTTON_WIDTH - CLOSE_WIDTH - 2 * GAP;
        int moveText = CrtText.width(font, move.getString());
        int tugText = CrtText.width(font, tug.getString());
        int moveWidth = moveText + (shared - moveText - tugText) / 2;
        addRenderableWidget(new CrtButton(
                        left + CLOSE_WIDTH + GAP,
                        closeY,
                        moveWidth,
                        BUTTON_HEIGHT,
                        move,
                        button -> send(HangarTerminal.MOVE_PARTS))
                // Moving parts pays nothing and costs nothing, so it is no ware; the row still says what it does.
                .about(Component.translatable("screen.deepcharter.hangar.about.move_parts")));
        addRenderableWidget(new CrtButton(
                        left + CLOSE_WIDTH + 2 * GAP + moveWidth,
                        closeY,
                        shared - moveWidth,
                        BUTTON_HEIGHT,
                        tug,
                        button -> send(HangarTerminal.BUY_TUG))
                .about(TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.BUY_TUG))));
        // The restore prices are text under the restore button, wrapped to the screen, so no price can run off
        // its edge.
        HangarTuning.RestoreCost mole = tuning.restoreCost(Chassis.MOLE);
        HangarTuning.RestoreCost prospector = tuning.restoreCost(Chassis.PROSPECTOR);
        HangarTuning.Catalyst catalyst = tuning.prospectorCatalyst();
        HangarTuning.RestoreCost badger = tuning.restoreCost(Chassis.BADGER);
        HangarTuning.Catalyst badgerCatalyst = badger.catalyst().orElseThrow();
        String prices = Component.translatable(
                        "screen.deepcharter.hangar.restore_prices",
                        Money.format(mole.money()),
                        Money.format(prospector.money()),
                        catalyst.count(),
                        oreName(catalyst),
                        Money.format(badger.money()),
                        badgerCatalyst.count(),
                        oreName(badgerCatalyst))
                .getString();
        HangarView hangar = view.feature(HangarView.class).orElse(HangarView.noMole(HangarView.PaintOffer.NO_POD));
        List<String> status = CrtText.wrap(font, moleLine(hangar), contentWidth(MARGIN));
        List<String> wrapped = wrap(prices);
        int lineHeight = font.lineHeight + CrtTuning.current().lineSpacing();
        int moleY = closeY - GAP - status.size() * lineHeight;
        // A blank line's gap above the status, so it reads apart from the prices.
        int pricesY = moleY - GAP - wrapped.size() * lineHeight;
        priceLines = placed(wrapped, pricesY, lineHeight);
        moleLines = placed(status, moleY, lineHeight);
        // Two rows of buttons: the stack of four would reach the header on the smallest GUI. The upper row holds three,
        // PAINT POD the third (#1601), each its label's width and a third of the room left, as the Close row shares.
        int lowerY = pricesY - GAP - BUTTON_HEIGHT;
        int upperY = lowerY - GAP - BUTTON_HEIGHT;
        int rightX = left + HALF_WIDTH + GAP;
        Component restore = Component.translatable("screen.deepcharter.hangar.restore");
        Component paint = Component.translatable("screen.deepcharter.hangar.paint");
        int restoreText = CrtText.width(font, restore.getString());
        int paintText = CrtText.width(font, paint.getString());
        Component take = hangar.mole() == HangarView.MoleState.DUE
                ? Component.translatable("screen.deepcharter.hangar.take_mole_free")
                : Component.translatable("screen.deepcharter.hangar.take_mole", Money.format(tuning.newMolePrice()));
        int takeText = CrtText.width(font, take.getString());
        int padding = (BUTTON_WIDTH - 2 * GAP - takeText - restoreText - paintText) / 3;
        int takeWidth = takeText + padding;
        int restoreWidth = restoreText + padding;
        addRenderableWidget(new CrtButton(
                        left, upperY, takeWidth, BUTTON_HEIGHT, take, button -> send(HangarTerminal.TAKE_MOLE))
                .about(TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.TAKE_MOLE))));
        // The wreck the server restores or scraps is the nearest one, so the lines under the buttons name the price of
        // each chassis.
        addRenderableWidget(new CrtButton(
                        left + takeWidth + GAP,
                        upperY,
                        restoreWidth,
                        BUTTON_HEIGHT,
                        restore,
                        button -> send(HangarTerminal.RESTORE_WRECK))
                .about(restoreAbout()));
        addRenderableWidget(new CrtButton(
                        left + takeWidth + restoreWidth + 2 * GAP,
                        upperY,
                        BUTTON_WIDTH - takeWidth - restoreWidth - 2 * GAP,
                        BUTTON_HEIGHT,
                        paint,
                        button -> minecraft.gui.setScreen(new HangarPaintScreen(view)))
                .about(TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.PAINT_POD))));
        addRenderableWidget(new CrtButton(
                        left,
                        lowerY,
                        HALF_WIDTH,
                        BUTTON_HEIGHT,
                        Component.translatable("screen.deepcharter.hangar.scrap"),
                        button -> send(HangarTerminal.SCRAP_WRECK))
                // Scrap pays nothing and costs nothing, so it is no ware; the row still says what it does.
                .about(Component.translatable("screen.deepcharter.hangar.about.scrap_wreck")));
        addRenderableWidget(new CrtButton(
                        rightX,
                        lowerY,
                        HALF_WIDTH,
                        BUTTON_HEIGHT,
                        armed()
                                ? Component.translatable(
                                        "screen.deepcharter.hangar.write_off_confirm",
                                        Money.format(tuning.writeOffCost()))
                                : Component.translatable(
                                        "screen.deepcharter.hangar.write_off", Money.format(tuning.writeOffCost())),
                        button -> send(HangarTerminal.WRITE_OFF))
                .about(TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.WRITE_OFF))));
    }

    /**
     * One sentence on where the player's Mole stands, so a refused button has its reason on the screen.
     */
    private String moleLine(HangarView hangar) {
        if (armed()) {
            return Component.translatable(
                            "screen.deepcharter.hangar.mole.armed",
                            Money.format(HangarTuning.DEFAULT.writeOffCost()),
                            HangarTuning.DEFAULT.writeOffTicks() / TICKS_PER_MINUTE)
                    .getString();
        }
        return switch (hangar.mole()) {
            case NONE ->
                Component.translatable("screen.deepcharter.hangar.mole.none").getString();
            case DUE ->
                Component.translatable("screen.deepcharter.hangar.mole.due").getString();
            case OWED_ELSEWHERE ->
                Component.translatable("screen.deepcharter.hangar.mole.owed_elsewhere")
                        .getString();
            case ELSEWHERE ->
                Component.translatable("screen.deepcharter.hangar.mole.elsewhere")
                        .getString();
            case WORKING ->
                Component.translatable("screen.deepcharter.hangar.mole.working").getString();
            case WRECKED ->
                Component.translatable("screen.deepcharter.hangar.mole.wrecked").getString();
            case WRITING_OFF ->
                Component.translatable(
                                "screen.deepcharter.hangar.mole.writing_off",
                                (hangar.writeOffTicksLeft() + TICKS_PER_MINUTE - 1) / TICKS_PER_MINUTE)
                        .getString();
        };
    }

    /** The wall-clock time at which the armed Write Off in {@code shown} lapses, 0 when it is not armed. */
    private static long armedUntil(TerminalView shown) {
        int ticks =
                shown.feature(HangarView.class).map(HangarView::armedTicksLeft).orElse(0);
        return ticks > 0 ? System.currentTimeMillis() + ticks * (long) MILLIS_PER_TICK : 0;
    }

    /** True from the first press on Write Off until the second must come: the screen then shows the terms. */
    private boolean armed() {
        return armedUntilMillis > System.currentTimeMillis();
    }

    private List<String> wrap(String text) {
        return CrtText.wrap(font, text, contentWidth(MARGIN));
    }

    private List<PriceLine> placed(List<String> lines, int y, int lineHeight) {
        int left = contentLeft(MARGIN);
        List<PriceLine> placed = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            placed.add(new PriceLine(lines.get(i), left, y + i * lineHeight));
        }
        return List.copyOf(placed);
    }

    /** The y below the header text once the welcome has typed out in full: the welcome lines, then the account line. */
    // test-seam: the account line is drawn blank in a world without a charter, so no drawn text marks where the header
    // ends; the layout test pins that no button starts above it
    public int headerBottom() {
        int welcomeLines =
                CrtText.wrap(font, typewriter.text(), contentWidth(MARGIN)).size();
        int welcomeBottom = contentTop(MARGIN)
                + font.lineHeight
                + 14
                + Math.max(welcomeLines, 1)
                        * (font.lineHeight + CrtTuning.current().lineSpacing());
        return welcomeBottom + GAP + font.lineHeight;
    }

    private void send(Identifier action) {
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), action, new CompoundTag()));
    }

    /** The content area, which a row's tip stays inside. */
    public AboutTip.Bounds tipBounds() {
        return new AboutTip.Bounds(
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN),
                contentBottom(MARGIN),
                contentTop(MARGIN) + font.lineHeight + 14,
                headerBottom() - font.lineHeight - GAP);
    }

    /**
     * The readouts the tip must not cover: the account line, the price lines and the Mole's status (the write-off
     * terms while it is armed), as they stand once the welcome has typed out.
     */
    public List<AboutTip.Rect> tipReadouts() {
        List<AboutTip.Rect> readouts = new ArrayList<>();
        readouts.add(new AboutTip.Rect(
                contentLeft(MARGIN), headerBottom() - font.lineHeight, contentWidth(MARGIN), font.lineHeight));
        for (PriceLine line : priceLines) {
            readouts.add(AboutTip.Rect.ofText(font, line.text(), line.x(), line.y()));
        }
        for (PriceLine line : moleLines) {
            readouts.add(AboutTip.Rect.ofText(font, line.text(), line.x(), line.y()));
        }
        return readouts;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (armedUntilMillis != 0 && !armed()) {
            // The window lapsed: the button and the status go back to what they were.
            armedUntilMillis = 0;
            rebuildWidgets();
        }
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
        int below = drawTypewriter(
                graphics,
                typewriter,
                contentLeft(MARGIN),
                contentTop(MARGIN) + font.lineHeight + 14,
                contentWidth(MARGIN));
        String account = ClientCharter.view()
                .map(charter -> AccountText.withDebt(
                        Component.translatable("screen.deepcharter.terminal.account", Money.format(charter.balance())),
                        charter))
                .orElse("");
        CrtDraw.glowText(graphics, font, account, contentLeft(MARGIN), below + GAP, tuning.phosphorColor());
        for (PriceLine line : priceLines) {
            CrtDraw.glowText(graphics, font, line.text(), line.x(), line.y(), tuning.phosphorColor());
        }
        for (PriceLine line : moleLines) {
            CrtDraw.glowText(graphics, font, line.text(), line.x(), line.y(), tuning.phosphorColor());
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        AboutTip.draw(graphics, font, this, tipBounds(), tipReadouts(), mouseX, mouseY);
    }

    /** A catalyst ore's name as the price line writes it, in capitals. */
    private static String oreName(HangarTuning.Catalyst catalyst) {
        return OreRegistry.stack(catalyst.ore()).getHoverName().getString().toUpperCase(Locale.ROOT);
    }

    /**
     * The restore button's tooltip: what it does, and when the wreck the console would restore is a Badger, what a
     * Badger is (#2164), since no other screen says. The nearest wreck in the console's reach is the one the server
     * restores; the client finds it among the pods it has loaded, and the line is left out when it finds none.
     */
    private Component restoreAbout() {
        Component about = TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.RESTORE_WRECK));
        if (minecraft == null || minecraft.level == null) {
            return about;
        }
        Vec3 console = Vec3.atCenterOf(view.pos());
        double reach = HangarTuning.DEFAULT.wreckRadius();
        // entity-query: a tooltip line; the console's reach is in the chunks round the player at it, and a miss only
        // leaves the line out
        Optional<PodEntity> nearest = minecraft
                .level
                .getEntitiesOfClass(
                        PodEntity.class,
                        new AABB(view.pos()).inflate(reach),
                        pod -> Wrecks.isWreck(pod) && pod.position().distanceTo(console) <= reach)
                .stream()
                .min(Comparator.comparingDouble(pod -> pod.position().distanceToSqr(console)));
        if (nearest.isEmpty() || !nearest.get().chassis().equals(Chassis.BADGER)) {
            return about;
        }
        Chassis badger = Chassis.BADGER;
        int faster = Math.round((1f - BadgerTuning.DEFAULT.drillTimeShare()) * 100);
        return Component.empty()
                .append(about)
                .append(" ")
                .append(Component.translatable(
                        "screen.deepcharter.hangar.about.restore_badger",
                        badger.seats(),
                        badger.tierCap(),
                        badger.boreWidth(),
                        faster));
    }
}
