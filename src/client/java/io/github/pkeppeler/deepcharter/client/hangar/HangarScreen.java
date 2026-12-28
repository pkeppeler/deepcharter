package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.PodSwitch;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalNoticeLine;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.hangar.TowJob;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.BadgerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.CrawlerTuning;
import io.github.pkeppeler.deepcharter.pod.HaulerTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The online screen of the hangar console: buy a bare Mole for a player who has none (free when one is due), restore or
 * scrap a wreck by the console ({@link HangarScrapScreen}), give up a lost pod ({@link
 * HangarWriteOffScreen}), move the charter's parts to
 * its bigger parked pod, or open the paint shop ({@link HangarPaintScreen}) for the parked pod the header's switch
 * names. The prices are the tuning's, and the server decides every press. A line under the prices says where the
 * player's Mole stands. The server's answer to an action is a new view, which this screen takes in place.
 */
public final class HangarScreen extends TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_WIDTH = 268;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 4;
    private static final int CLOSE_WIDTH = 56;
    /** One wrapped line of the restore prices or the Mole's status, where it is drawn. */
    private record PriceLine(String text, int x, int y) {}

    private List<PriceLine> priceLines = List.of();
    private List<PriceLine> moleLines = List.of();
    private final Typewriter typewriter;

    public HangarScreen(TerminalView view) {
        super(Component.translatable(HangarTerminal.TYPE.block().getDescriptionId()), view, MARGIN);
        this.typewriter = typewriter(
                () -> AccountText.greeting(Component.translatable("screen.deepcharter.hangar.welcome")),
                new TypewriterSound());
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
                        button -> press(button, HangarTerminal.MOVE_PARTS, new CompoundTag()))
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
        HangarTuning.Rare prospector = tuning.prospectorCatalyst();
        HangarTuning.Rare badger = tuning.restoreCost(Chassis.BADGER).rare().orElseThrow();
        HangarTuning.Rare hauler = tuning.restoreCost(Chassis.HAULER).rare().orElseThrow();
        String prices = Component.translatable(
                        "screen.deepcharter.hangar.restore_prices",
                        Money.format(HangarPrices.restoringOwn(0)),
                        Money.format(HangarPrices.restoring(Chassis.PROSPECTOR)),
                        prospector.count(),
                        capitals(prospector),
                        Money.format(HangarPrices.restoring(Chassis.BADGER)),
                        badger.count(),
                        capitals(badger),
                        Money.format(HangarPrices.restoring(Chassis.HAULER)),
                        hauler.count(),
                        capitals(hauler),
                        Money.format(HangarPrices.restoring(Chassis.CRAWLER)))
                .getString();
        List<String> status = wrap(moleLine(hangar));
        // A wreck's own line says what bringing it home costs, so the price list gives way to it. The first tow's line
        // takes the price list's place while the job is open.
        HangarView.Job job = hangar.job();
        boolean working = hangar.mole() == HangarView.MoleState.WORKING || hangar.mole() == HangarView.MoleState.DRY;
        boolean offers = working && job.state() == HangarView.JobState.OFFERED;
        // What the console just did, such as a scrap, takes its room too.
        boolean said = !view.notices().isEmpty();
        List<String> wrapped = said || (wrecked && job.state() != HangarView.JobState.OFFERED)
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
                            button -> press(button, TowJob.TAKE_JOB, new CompoundTag()))
                    .about(Component.translatable("screen.deepcharter.hangar.about.take_job")));
        } else if (!wrecked) {
            // A wreck holds the player's one place, so only without one is there a new Mole to offer.
            Component take = hangar.mole() == HangarView.MoleState.DUE
                    ? Component.translatable("screen.deepcharter.hangar.take_mole_free")
                    : Component.translatable(
                            "screen.deepcharter.hangar.take_mole",
                            Money.format(HangarPrices.newMole(hangar.lastMole())));
            Component about = TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.TAKE_MOLE));
            upper.add(rowButton(take, button -> press(button, HangarTerminal.TAKE_MOLE, new CompoundTag()))
                    .about(
                            hangar.lastMole() == 0
                                    ? about
                                    : and(
                                            about,
                                            Component.translatable(
                                                    "screen.deepcharter.hangar.about.take_mole_last",
                                                    hangar.lastMole()))));
        }
        // The price is the one of the wreck that the server would restore; with none in reach there is none to name.
        upper.add(rowButton(
                        hangar.restore()
                                .map(wreck -> Component.translatable(
                                        "screen.deepcharter.hangar.restore", Money.format(wreck.dollars())))
                                .orElseGet(() -> Component.translatable("screen.deepcharter.hangar.restore_none")),
                        button -> press(
                                button,
                                hangar.restore().map(HangarView.Restore::pod),
                                HangarTerminal.RESTORE_WRECK,
                                new CompoundTag()))
                .about(restoreAbout(hangar.restore())));
        upper.add(rowButton(
                        job.freeTug()
                                ? Component.translatable("screen.deepcharter.hangar.buy_tug_free")
                                : Component.translatable(
                                        "screen.deepcharter.hangar.buy_tug", Money.format(HangarPrices.tug())),
                        button -> press(button, HangarTerminal.BUY_TUG, new CompoundTag()))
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
        List<HangarView.Lost> lost = hangar.lost();
        Component off = lost.size() == 1
                ? Component.translatable(
                        "screen.deepcharter.hangar.write_off_for",
                        Money.format(HangarPrices.writeOff(lost.getFirst().depth())))
                : Component.translatable("screen.deepcharter.hangar.write_off");
        // Each takes its label's width and half the room left: the write-off names its debt and is the longer.
        int scrapText = CrtText.width(font, scrap.getString());
        int scrapWidth = scrapText + (BUTTON_WIDTH - GAP - scrapText - CrtText.width(font, off.getString())) / 2;
        addRenderableWidget(new CrtButton(
                        left,
                        lowerY,
                        scrapWidth,
                        BUTTON_HEIGHT,
                        scrap,
                        button -> minecraft.gui.setScreen(new HangarScrapScreen(asking())))
                // Scrap pays nothing and costs nothing, so it is no ware; the row still says what it does.
                .about(Component.translatable("screen.deepcharter.hangar.about.scrap_wreck")));
        addRenderableWidget(new CrtButton(
                        left + scrapWidth + GAP,
                        lowerY,
                        BUTTON_WIDTH - scrapWidth - GAP,
                        BUTTON_HEIGHT,
                        off,
                        button -> minecraft.gui.setScreen(new HangarWriteOffScreen(asking())))
                .about(TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.WRITE_OFF))));
    }

    /**
     * The view a question opens with: without the console's lines, so that what an earlier scrap or write-off did does
     * not stand over the next one.
     */
    private TerminalView asking() {
        return new TerminalView(view.pos(), view.type(), view.feature(), List.of(), view.pods());
    }

    /** Keeps the keys on the button with the same label, which vanilla drops on a rebuild. */
    @Override
    protected void rebuildWidgets() {
        GuiEventListener before = getFocused();
        Optional<String> other = before instanceof Button button
                ? Optional.of(button.getMessage().getString())
                : Optional.empty();
        super.rebuildWidgets();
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
                                Money.format(HangarPrices.towJob())))
                        : Optional.of(Component.translatable("screen.deepcharter.hangar.job.waiting"));
            case CLEARING -> Optional.of(Component.translatable("screen.deepcharter.hangar.job.clearing"));
            case TAKEN ->
                Optional.of(Component.translatable(
                        "screen.deepcharter.hangar.job.taken", job.depth(), Money.format(HangarPrices.towJob())));
            case HOOKED ->
                Optional.of(Component.translatable(
                        "screen.deepcharter.hangar.job.hooked", Money.format(HangarPrices.towJob())));
        };
    }

    /** A button of the upper row, placed once every label's width is known. */
    private CrtButton rowButton(Component label, Button.OnPress press) {
        return new CrtButton(0, 0, 0, BUTTON_HEIGHT, label, press);
    }

    /**
     * One sentence on where the player's Mole stands, so a refused button has its reason on the screen.
     */
    private String moleLine(HangarView hangar) {
        return switch (hangar.mole()) {
            case NONE ->
                Component.translatable("screen.deepcharter.hangar.mole.none").getString();
            case DUE ->
                Component.translatable("screen.deepcharter.hangar.mole.due").getString();
            case WORKING ->
                Component.translatable("screen.deepcharter.hangar.mole.working").getString();
            case DRY ->
                Component.translatable("screen.deepcharter.hangar.mole.dry", Money.format(HangarPrices.tug()))
                        .getString();
            case WRECKED ->
                Component.translatable(
                                "screen.deepcharter.hangar.mole.wrecked",
                                Money.format(HangarPrices.restoringOwn(ownDepth(hangar))),
                                Money.format(HangarPrices.tug()))
                        .getString();
        };
    }

    /** How deep the viewer's own Mole was lost. */
    private static int ownDepth(HangarView hangar) {
        return hangar.lost().stream()
                .filter(HangarView.Lost::own)
                .mapToInt(HangarView.Lost::depth)
                .findFirst()
                .orElse(0);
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

    /** The console's lines, when it has any. */
    @Override
    protected int noticeHeight() {
        return TerminalNoticeLine.height(font, view, contentWidth(MARGIN));
    }

    /** Where the welcome starts: under the header, and under the console's lines when it has any. */
    private int welcomeTop() {
        return contentTop(MARGIN) + font.lineHeight + 14 + noticeHeight();
    }

    /** The y below the header text once the welcome has typed out in full: the welcome lines, then the account line. */
    // test-seam: the account line is drawn blank in a world without a charter, so no drawn text marks where the header
    // ends; the layout test pins that no button starts above it
    public int headerBottom() {
        int welcomeLines =
                CrtText.wrap(font, typewriter.text(), contentWidth(MARGIN)).size();
        int welcomeBottom = welcomeTop()
                + Math.max(welcomeLines, 1)
                        * (font.lineHeight + CrtTuning.current().lineSpacing());
        return welcomeBottom + GAP + font.lineHeight;
    }

    /** The content area, which a row's tip stays inside. */
    public AboutTip.Bounds tipBounds() {
        return new AboutTip.Bounds(
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN),
                contentBottom(MARGIN),
                welcomeTop(),
                headerBottom() - font.lineHeight - GAP);
    }

    /**
     * The readouts the tip must not cover: the account line, the price lines and the Mole's status, as they stand once
     * the welcome has typed out.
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
        int below = drawTypewriter(graphics, typewriter, contentLeft(MARGIN), welcomeTop(), contentWidth(MARGIN));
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

    /** The name of what a restore takes as the price line writes it, in capitals. */
    static String capitals(HangarTuning.Rare rare) {
        return rare.title().toUpperCase(Locale.ROOT);
    }

    /**
     * The restore button's tooltip: what it does, which wreck it would take when that is the crew's own, and when it
     * is a Badger, a Hauler or a Crawler, what that is (#2164, #2550, #713), since no other screen says.
     */
    private static Component restoreAbout(Optional<HangarView.Restore> wreck) {
        Component about = TerminalWares.about(HangarTerminal.TYPE, HangarTerminal.ware(HangarTerminal.RESTORE_WRECK));
        if (wreck.isEmpty()) {
            return about;
        }
        HangarView.Restore near = wreck.get();
        if (near.own()) {
            about = and(
                    about,
                    Component.translatable(
                            "screen.deepcharter.hangar.about.restore_own",
                            near.serial().orElse(""),
                            near.depth()));
        }
        if (near.chassis().equals(Chassis.HAULER)) {
            Chassis hauler = Chassis.HAULER;
            return and(
                    about,
                    Component.translatable(
                            "screen.deepcharter.hangar.about.restore_hauler",
                            hauler.seats(),
                            hauler.tierCap(),
                            hauler.boreWidth(),
                            hauler.boreHeight(),
                            Math.round((HaulerTuning.DEFAULT.hullTimes() - 1f) * 100),
                            Math.round((1f - HaulerTuning.DEFAULT.oreWeightShare()) * 100)));
        }
        if (near.chassis().equals(Chassis.CRAWLER)) {
            Chassis crawler = Chassis.CRAWLER;
            return and(
                    about,
                    Component.translatable(
                            "screen.deepcharter.hangar.about.restore_crawler",
                            crawler.seats(),
                            crawler.tierCap(),
                            crawler.cap(ComponentTrack.DRILL),
                            Math.round((CrawlerTuning.DEFAULT.hullTimes() - 1f) * 100),
                            Math.round((1f - CrawlerTuning.DEFAULT.heatShare()) * 100)));
        }
        if (!near.chassis().equals(Chassis.BADGER)) {
            return about;
        }
        Chassis badger = Chassis.BADGER;
        int faster = Math.round((1f - BadgerTuning.DEFAULT.drillTimeShare()) * 100);
        return and(
                about,
                Component.translatable(
                        "screen.deepcharter.hangar.about.restore_badger",
                        badger.seats(),
                        badger.tierCap(),
                        badger.boreWidth(),
                        faster));
    }

    private static Component and(Component about, Component more) {
        return Component.empty().append(about).append(" ").append(more);
    }
}
