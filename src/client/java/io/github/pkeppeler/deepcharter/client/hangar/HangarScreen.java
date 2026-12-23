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
import io.github.pkeppeler.deepcharter.hangar.TowJob;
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
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The online screen of the hangar console: buy a bare Mole for a player who has none (free when one is due), restore or
 * scrap the wreck nearest the console, write off the player's own wreck, move the charter's parts to its bigger parked
 * pod, or open the paint shop ({@link HangarPaintScreen}) for the parked pod the header's switch names. The prices are
 * the tuning's, and the server decides every press. A line under the prices says where the player's Mole stands. The
 * server's answer to an action is a new view, which this screen takes in place.
 */
public final class HangarScreen extends CrtScreen implements TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_WIDTH = 268;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 4;
    private static final int CLOSE_WIDTH = 56;
    private static final int MILLIS_PER_TICK = 50;
    /** One wrapped line of the restore prices or the Mole's status, where it is drawn. */
    private record PriceLine(String text, int x, int y) {}

    private TerminalView view;
    private List<PriceLine> priceLines = List.of();
    private List<PriceLine> moleLines = List.of();
    /** The wall-clock time at which the armed Write Off lapses, 0 when it is not armed. */
    private long armedUntilMillis;

    /** Whether the armed Write Off still takes no second press, as last laid out. */
    private boolean confirmLocked;

    /** The write-off button of the last layout; null before the first. */
    private @Nullable CrtButton writeOffButton;

    private final Typewriter typewriter;

    public HangarScreen(TerminalView view) {
        super(Component.translatable(HangarTerminal.TYPE.block().getDescriptionId()));
        this.view = view;
        this.armedUntilMillis = armedUntil(view);
        this.typewriter = typewriter(
                () -> AccountText.greeting(Component.translatable("screen.deepcharter.hangar.welcome")),
                new TypewriterSound());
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
        HangarView hangar = view.feature(HangarView.class).orElse(HangarView.noMole(HangarView.PaintOffer.NO_POD));
        boolean wrecked = hangar.mole() == HangarView.MoleState.WRECKED;
        confirmLocked = locked();
        // Move Parts and the paint shop share the Close row: a third row of buttons would reach the header on the
        // smallest GUI. Each takes its label's width and half the room left.
        Component move = Component.translatable("screen.deepcharter.hangar.move_parts");
        Component paint = Component.translatable("screen.deepcharter.hangar.paint");
        int shared = BUTTON_WIDTH - CLOSE_WIDTH - 2 * GAP;
        int moveText = CrtText.width(font, move.getString());
        int paintText = CrtText.width(font, paint.getString());
        int moveWidth = moveText + (shared - moveText - paintText) / 2;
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
                        paint,
                        button -> minecraft.gui.setScreen(new HangarPaintScreen(view)))
                .about(TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.PAINT_POD))));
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
        List<String> status = wrap(moleLine(hangar));
        // A wreck's own line says what bringing it home costs, so the price list gives way to it. The first tow's line
        // takes the price list's place while the job is open.
        HangarView.Job job = hangar.job();
        boolean working = hangar.mole() == HangarView.MoleState.WORKING || hangar.mole() == HangarView.MoleState.DRY;
        boolean offers = working && job.state() == HangarView.JobState.OFFERED;
        List<String> wrapped = wrecked && job.state() != HangarView.JobState.OFFERED
                ? List.of()
                : wrap(jobLine(job, offers).map(Component::getString).orElse(prices));
        int lineHeight = font.lineHeight + CrtTuning.current().lineSpacing();
        int moleY = closeY - GAP - status.size() * lineHeight;
        // A blank line's gap above the status, so it reads apart from the prices.
        int pricesY = wrapped.isEmpty() ? moleY : moleY - GAP - wrapped.size() * lineHeight;
        priceLines = placed(wrapped, pricesY, lineHeight);
        moleLines = placed(status, moleY, lineHeight);
        // Two rows of buttons: the stack of four would reach the header on the smallest GUI. The ways to bring a wreck
        // home stand in the upper one, above Write Off.
        int lowerY = pricesY - GAP - BUTTON_HEIGHT;
        int upperY = lowerY - GAP - BUTTON_HEIGHT;
        List<CrtButton> upper = new ArrayList<>();
        // A pilot whose Mole works is offered the job where a second Mole would be refused.
        if (offers) {
            upper.add(rowButton(
                            Component.translatable("screen.deepcharter.hangar.take_job"),
                            button -> send(TowJob.TAKE_JOB))
                    .about(Component.translatable("screen.deepcharter.hangar.about.take_job")));
        } else if (!wrecked) {
            // A wreck holds the player's one place, so only without one is there a new Mole to offer.
            Component take = hangar.mole() == HangarView.MoleState.DUE
                    ? Component.translatable("screen.deepcharter.hangar.take_mole_free")
                    : Component.translatable(
                            "screen.deepcharter.hangar.take_mole", Money.format(tuning.newMolePrice()));
            upper.add(rowButton(take, button -> send(HangarTerminal.TAKE_MOLE))
                    .about(TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.TAKE_MOLE))));
        }
        // The server restores the nearest wreck, so the button names that one's price.
        long restoreMoney = tuning.restoreCost(
                        nearestWreck().map(PodEntity::chassis).orElse(Chassis.MOLE))
                .money();
        upper.add(rowButton(
                        Component.translatable("screen.deepcharter.hangar.restore", Money.format(restoreMoney)),
                        button -> send(HangarTerminal.RESTORE_WRECK))
                .about(restoreAbout()));
        upper.add(rowButton(
                        job.freeTug()
                                ? Component.translatable("screen.deepcharter.hangar.buy_tug_free")
                                : Component.translatable(
                                        "screen.deepcharter.hangar.buy_tug", Money.format(tuning.tugPrice())),
                        button -> send(HangarTerminal.BUY_TUG))
                .about(TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.BUY_TUG))));
        // Each takes its label's width and an equal share of the room left.
        int labels = upper.stream()
                .mapToInt(button -> CrtText.width(font, button.getMessage().getString()))
                .sum();
        int padding = (BUTTON_WIDTH - (upper.size() - 1) * GAP - labels) / upper.size();
        int x = left;
        for (int i = 0; i < upper.size(); i++) {
            CrtButton button = upper.get(i);
            int width = i == upper.size() - 1
                    ? left + BUTTON_WIDTH - x
                    : CrtText.width(font, button.getMessage().getString()) + padding;
            button.setPosition(x, upperY);
            button.setWidth(width);
            addRenderableWidget(button);
            x += width + GAP;
        }
        Component scrap = Component.translatable("screen.deepcharter.hangar.scrap");
        boolean confirms = armed();
        Component off = Component.translatable(
                confirms ? "screen.deepcharter.hangar.write_off_confirm" : "screen.deepcharter.hangar.write_off",
                Money.format(tuning.writeOffCost()));
        // Each takes its label's width and half the room left: the write-off names its debt and is the longer.
        int scrapText = CrtText.width(font, scrap.getString());
        int scrapWidth = scrapText + (BUTTON_WIDTH - GAP - scrapText - CrtText.width(font, off.getString())) / 2;
        addRenderableWidget(new CrtButton(
                        left, lowerY, scrapWidth, BUTTON_HEIGHT, scrap, button -> send(HangarTerminal.SCRAP_WRECK))
                // Scrap pays nothing and costs nothing, so it is no ware; the row still says what it does.
                .about(Component.translatable("screen.deepcharter.hangar.about.scrap_wreck")));
        CrtButton writeOff = new CrtButton(
                        left + scrapWidth + GAP,
                        lowerY,
                        BUTTON_WIDTH - scrapWidth - GAP,
                        BUTTON_HEIGHT,
                        off,
                        button -> send(confirms ? HangarTerminal.CONFIRM_WRITE_OFF : HangarTerminal.WRITE_OFF))
                .about(TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.WRITE_OFF)));
        writeOff.active = !confirmLocked;
        addRenderableWidget(writeOff);
        writeOffButton = writeOff;
    }

    /**
     * Keeps the keys where they were, which vanilla drops on a rebuild: on the write-off button, whose label changes
     * when it arms, else on the button with the same label. Without it the second press of a write-off lands on the
     * first widget.
     */
    @Override
    protected void rebuildWidgets() {
        GuiEventListener before = getFocused();
        boolean onWriteOff = before != null && before == writeOffButton;
        Optional<String> other = !onWriteOff && before instanceof Button button
                ? Optional.of(button.getMessage().getString())
                : Optional.empty();
        super.rebuildWidgets();
        if (onWriteOff) {
            setFocused(writeOffButton);
        }
        other.ifPresent(label -> children().stream()
                .filter(child -> child instanceof Button button
                        && button.getMessage().getString().equals(label))
                .findFirst()
                .ifPresent(this::setFocused));
    }

    /** The line the first tow puts in the price list's place: an offer shows only with its button. */
    private static Optional<Component> jobLine(HangarView.Job job, boolean offers) {
        return switch (job.state()) {
            case NONE -> Optional.empty();
            case OFFERED ->
                offers
                        ? Optional.of(Component.translatable(
                                job.fuse()
                                        ? "screen.deepcharter.hangar.job.offered_fuse"
                                        : "screen.deepcharter.hangar.job.offered",
                                job.depth(),
                                Money.format(HangarTuning.DEFAULT.jobBounty())))
                        : Optional.of(Component.translatable("screen.deepcharter.hangar.job.waiting"));
            case CLEARING -> Optional.of(Component.translatable("screen.deepcharter.hangar.job.clearing"));
            case TAKEN ->
                Optional.of(Component.translatable(
                        "screen.deepcharter.hangar.job.taken",
                        job.depth(),
                        Money.format(HangarTuning.DEFAULT.jobBounty())));
            case HOOKED ->
                Optional.of(Component.translatable(
                        "screen.deepcharter.hangar.job.hooked", Money.format(HangarTuning.DEFAULT.jobBounty())));
        };
    }

    /** A button of the upper row, placed once every label's width is known. */
    private CrtButton rowButton(Component label, Button.OnPress press) {
        return new CrtButton(0, 0, 0, BUTTON_HEIGHT, label, press);
    }

    /** True while the armed Write Off is still too new for its second press. */
    private boolean locked() {
        long unlockAt = armedUntilMillis
                - (HangarView.ARM_WINDOW_TICKS - HangarView.CONFIRM_DELAY_TICKS) * (long) MILLIS_PER_TICK;
        return armed() && System.currentTimeMillis() < unlockAt;
    }

    /**
     * One sentence on where the player's Mole stands, so a refused button has its reason on the screen.
     */
    private String moleLine(HangarView hangar) {
        if (armed()) {
            return Component.translatable(
                            "screen.deepcharter.hangar.mole.armed", Money.format(HangarTuning.DEFAULT.writeOffCost()))
                    .getString();
        }
        return switch (hangar.mole()) {
            case NONE ->
                Component.translatable("screen.deepcharter.hangar.mole.none").getString();
            case DUE ->
                Component.translatable("screen.deepcharter.hangar.mole.due").getString();
            case WORKING ->
                Component.translatable("screen.deepcharter.hangar.mole.working").getString();
            case DRY ->
                Component.translatable(
                                "screen.deepcharter.hangar.mole.dry", Money.format(HangarTuning.DEFAULT.tugPrice()))
                        .getString();
            case WRECKED ->
                Component.translatable(
                                "screen.deepcharter.hangar.mole.wrecked",
                                Money.format(HangarTuning.DEFAULT
                                        .restoreCost(Chassis.MOLE)
                                        .money()),
                                Money.format(HangarTuning.DEFAULT.tugPrice()))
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
        if (confirmLocked && !locked()) {
            rebuildWidgets();
        }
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
                .map(charter -> Component.translatable(
                                "screen.deepcharter.terminal.account", Money.format(charter.balance()))
                        .getString())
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
        Optional<PodEntity> nearest = nearestWreck();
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

    /** The wreck in the console's reach that the server would restore, among the pods the client has loaded. */
    private Optional<PodEntity> nearestWreck() {
        if (minecraft == null || minecraft.level == null) {
            return Optional.empty();
        }
        Vec3 console = Vec3.atCenterOf(view.pos());
        double reach = HangarTuning.DEFAULT.wreckRadius();
        // entity-query: a price and a tooltip line; the console's reach is in the chunks round the player at it, and a
        // miss only shows the Mole's price and leaves the line out
        return minecraft
                .level
                .getEntitiesOfClass(
                        PodEntity.class,
                        new AABB(view.pos()).inflate(reach),
                        pod -> Wrecks.isWreck(pod) && pod.position().distanceTo(console) <= reach)
                .stream()
                .min(Comparator.comparingDouble(pod -> pod.position().distanceToSqr(console)));
    }
}
