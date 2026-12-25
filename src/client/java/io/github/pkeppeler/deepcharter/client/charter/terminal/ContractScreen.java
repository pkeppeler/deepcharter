package io.github.pkeppeler.deepcharter.client.charter.terminal;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractActions;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractState;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminalTuning;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractView;
import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTextField;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The contract terminal's screen: found a charter, join one, revive a dormant one it was once a member of, answer
 * applications, remove crew and set approval as Director, and leave. What it shows is the last {@link ContractState}
 * the server sent; until the first one arrives it shows only the greeting. It decides nothing: every press is a
 * request, the server checks it, and a refusal comes back in the next state, shown under the status.
 *
 * <p>It implements {@link TerminalViewScreen}, so the server's answer to a press updates it in place and the name being typed
 * survives.
 */
public final class ContractScreen extends CrtScreen implements TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int ROW_HEIGHT = 16;
    private static final int ROW_PITCH = 20;
    private static final int COLUMN_WIDTH = 170;
    private static final int COLUMN_GAP = 16;
    private static final int CLOSE_WIDTH = 70;
    private static final int ACTION_WIDTH = 120;
    private static final int ROAD_LEAVE_WIDTH = 90;
    /** The transmissions that send a player down the road. */
    private static final Set<Identifier> ROAD_WORDS = Stream.of("t01_road", "t01_road_lit")
            .map(path -> Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path))
            .collect(Collectors.toUnmodifiableSet());

    private static final int STATUS_Y = 72;
    private static final int ROWS_TOP = 100;
    private static final int FIELD_HEIGHT = 14;
    private static final int CREW_PADDING = 10;
    private static final int SHARE_PADDING = 8;
    private static final int BACK_WIDTH = 50;
    private static final int REQUIRE_APPROVAL_WIDTH = 130;
    private static final int BAR_GAP = 4;
    private static final int MILLIS_PER_TICK = 50;
    /** What a name cut to its button or to the status line ends in. */
    private static final String CUT = "..";
    /** The pixels a cut label leaves free of its button's room, so that it does not touch the borders. */
    private static final int CUT_MARGIN = 4;
    /** The least room between the title and a button at the header's right. */
    private static final int HEADER_GAP = 6;
    /** The widest count and balance a line of this screen is measured with. */
    private static final int WIDEST_COUNT = 99;

    private static final long WIDEST_MONEY = 999_999_999L;
    /** The y, from the top of the rows, under the name field and the found button, where the revive rows start. */
    private static final int BELOW_FOUND = 2 * ROW_PITCH + 2;
    /** The y, from the top of the rows, of a Director's approval button, under the applications. */
    private static final int APPROVAL_Y = ContractTerminalTuning.DEFAULT.applicantRows() * ROW_PITCH;

    private TerminalView view;
    private final Typewriter typewriter;
    private Optional<ContractState> state = Optional.empty();
    private @Nullable CrtTextField nameField;
    /** The last status line {@link #fitted} measured, with the text and width it was measured for. */
    private String fitKey = "";

    private Component fitValue = Component.empty();
    /** Whether {@link #fitValue} holds less than the whole name. */
    private boolean fitCut;
    /** Whether the status line last asked of {@link #statusLine} cuts a name. */
    private boolean statusCut;

    /** True while a Director looks at the crew list instead of the applications. */
    private boolean crewShown;

    private final ScrollList crewList = new ScrollList(this::crewCount, this::crewRows, this::rebuildWidgets);

    /** The wall-clock time at which the armed removal lapses, 0 when none is armed. */
    private long armedUntilMillis;

    /** Whether the armed removal still takes no second press, as last laid out. */
    private boolean confirmLocked;

    /** The crew list's buttons, as last laid out, so a rebuild can give the keys their row back. */
    private final Map<CrtButton, UUID> crewButtons = new HashMap<>();

    public ContractScreen(TerminalView view) {
        super(Component.translatable("block.deepcharter.contract_terminal"));
        this.view = view;
        this.typewriter = typewriter(
                () -> AccountText.greeting(Component.translatable("screen.deepcharter.contract.intro")),
                new TypewriterSound());
    }

    @Override
    public boolean accepts(TerminalView other) {
        return view.pos().equals(other.pos()) && view.type().equals(other.type());
    }

    /**
     * The server's answer to a press. Its one news for this screen is whether the road head offers the way to town; the
     * {@link ContractState} that follows carries the rest.
     */
    @Override
    public void update(TerminalView newer) {
        view = newer;
        rebuildWidgets();
    }

    private boolean offersRoad() {
        return view.feature(ContractView.class).map(ContractView::road).orElse(false);
    }

    /** Shows what the server last said about the player. */
    public void show(ContractState newer) {
        state = Optional.of(newer);
        int ticks = newer.crew().armedTicksLeft();
        armedUntilMillis = ticks > 0 ? System.currentTimeMillis() + ticks * (long) MILLIS_PER_TICK : 0;
        crewShown &= newer.role() == ContractState.Role.DIRECTOR;
        rebuildWidgets();
    }

    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    @Override
    protected Optional<ScrollList> scrolledList() {
        return crewShown ? Optional.of(crewList) : Optional.empty();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return (crewShown && crewList.mouseScrolled(scrollY)) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return (crewShown && crewList.keyPressed(event, this)) || super.keyPressed(event);
    }

    @Override
    public void tick() {
        super.tick();
        if (armedUntilMillis != 0 && (confirmLocked != locked() || !armed())) {
            if (!armed()) {
                armedUntilMillis = 0;
            }
            rebuildWidgets();
        }
    }

    private boolean armed() {
        return armedUntilMillis > System.currentTimeMillis();
    }

    /** True while the armed removal is still too new for its second press. */
    private boolean locked() {
        long unlockAt = armedUntilMillis
                - (ContractState.ARM_WINDOW_TICKS - ContractState.CONFIRM_DELAY_TICKS) * (long) MILLIS_PER_TICK;
        return armed() && System.currentTimeMillis() < unlockAt;
    }

    /**
     * Keeps the keys where they were: on a crew row by its member, on any other button by its label. With nothing
     * focused, or only a widget that is gone, they go to the armed row, so the confirming press is one more Enter.
     * Vanilla drops the focus on a rebuild.
     */
    @Override
    protected void rebuildWidgets() {
        GuiEventListener before = getFocused();
        boolean nowhere = before == null || !children().contains(before);
        Optional<UUID> row = Optional.ofNullable(crewButtons.get(before));
        // Two buttons can read the same, two long charter names cut alike: the place among them is kept.
        Optional<String> other = !nowhere && row.isEmpty() && before instanceof Button button
                ? Optional.of(button.getMessage().getString())
                : Optional.empty();
        int place = other.map(label -> labelled(label).indexOf(before)).orElse(0);
        super.rebuildWidgets();
        Optional<UUID> wanted = nowhere
                ? state.flatMap(shown -> shown.crew().armed())
                        .map(ContractState.Armed::id)
                        .filter(id -> armed())
                : row;
        crewButtons.forEach((button, id) -> {
            if (wanted.equals(Optional.of(id))) {
                setFocused(button);
            }
        });
        other.ifPresent(label -> {
            List<GuiEventListener> alike = labelled(label);
            if (place < alike.size()) {
                setFocused(alike.get(place));
            }
        });
    }

    private List<GuiEventListener> labelled(String label) {
        return children().stream()
                .filter(child -> child instanceof Button button
                        && button.getMessage().getString().equals(label))
                .map(GuiEventListener.class::cast)
                .toList();
    }

    private int crewCount() {
        return state.map(shown -> shown.crew().members().size()).orElse(0);
    }

    /** How many crew rows fit between the top of the rows and the Close row. */
    private int crewRows() {
        int closeY = contentBottom(MARGIN) - ROW_HEIGHT;
        return Math.max(1, (closeY - rowsTop() + ROW_PITCH - ROW_HEIGHT - 2) / ROW_PITCH);
    }

    /** The refusal the server last sent, as the screen shows it. */
    public Optional<Component> refusal() {
        return state.flatMap(ContractState::notice).map(ContractScreen::refused);
    }

    private static Component refused(String refusalKey) {
        return Component.translatable("screen.deepcharter.contract.refused", Component.translatable(refusalKey));
    }

    /** {@code line} in capitals, as the title and a refusal are drawn. */
    private static Component capitals(Component line) {
        return Component.literal(line.getString().toUpperCase(Locale.ROOT));
    }

    /** The y of the status line: the same distance below the top of the content as before the panel. */
    private int statusY() {
        return contentTop(MARGIN) + STATUS_Y - MARGIN;
    }

    /** The y of the greeting: nearer the header when it wraps to three lines, so it stays clear of the status. */
    private int greetingY(String greeting) {
        int lines = CrtText.wrap(font, greeting, contentWidth(MARGIN)).size();
        return contentTop(MARGIN) + font.lineHeight + (lines > 2 ? 8 : 14);
    }

    /** The y of the first row of the lists and the name field. */
    private int rowsTop() {
        return contentTop(MARGIN) + ROWS_TOP - MARGIN;
    }

    @Override
    protected void layout() {
        String typed = nameField == null ? "" : nameField.getValue();
        nameField = null;
        crewButtons.clear();
        confirmLocked = locked();
        // lang-fit: contract_screen
        int left = contentLeft(MARGIN);
        int closeY = contentBottom(MARGIN) - ROW_HEIGHT;
        addRenderableWidget(new CrtButton(
                left,
                closeY,
                CLOSE_WIDTH,
                ROW_HEIGHT,
                Component.translatable("screen.deepcharter.terminal.close"),
                button -> onClose()));
        if (state.isEmpty()) {
            return;
        }
        ContractState shown = state.get();
        int columnWidth = columnWidth();
        int rightX = left + columnWidth + COLUMN_GAP;
        int actionX = actionX();
        if (crewShown) {
            layoutCrew(shown, left, actionX, closeY);
            return;
        }
        switch (shown.role()) {
            case NONE -> {
                CrtTextField name = addRenderableWidget(new CrtTextField(
                        font,
                        left + CrtTextField.FRAME,
                        rowsTop() + CrtTextField.FRAME,
                        columnWidth - 2 * CrtTextField.FRAME,
                        FIELD_HEIGHT,
                        Component.translatable("screen.deepcharter.contract.name_hint")));
                name.setMaxLength(CharterTuning.DEFAULT.maxNameLength());
                name.setValue(typed);
                nameField = name;
                addRenderableWidget(new CrtButton(
                        left,
                        rowsTop() + ROW_PITCH + 2,
                        columnWidth,
                        ROW_HEIGHT,
                        Component.translatable("screen.deepcharter.contract.found"),
                        button -> send(ContractActions.FOUND, name.getValue())));
                rows(
                        shown.revivable(),
                        left,
                        columnWidth,
                        BELOW_FOUND,
                        "screen.deepcharter.contract.revive",
                        ContractActions.REVIVE);
                for (int i = 0; i < shown.charters().size(); i++) {
                    ContractState.Listing listed = shown.charters().get(i);
                    row(
                            listed.name(),
                            rightX,
                            columnWidth,
                            i * ROW_PITCH,
                            listed.open() ? "screen.deepcharter.contract.join" : "screen.deepcharter.contract.apply",
                            ContractActions.APPLY);
                }
            }
            case APPLICANT -> leaveButton(actionX, closeY, ACTION_WIDTH, "screen.deepcharter.contract.withdraw");
            case CREW -> {
                if (offersRoad()) {
                    leaveAndReport(actionX, closeY);
                } else {
                    leaveButton(actionX, closeY, ACTION_WIDTH, "screen.deepcharter.contract.leave");
                }
            }
            case DIRECTOR -> {
                rows(
                        shown.applicants(),
                        left,
                        columnWidth,
                        0,
                        "screen.deepcharter.contract.approve",
                        ContractActions.APPROVE);
                rows(
                        shown.applicants(),
                        rightX,
                        columnWidth,
                        0,
                        "screen.deepcharter.contract.deny",
                        ContractActions.DENY);
                addRenderableWidget(new CrtButton(
                        left,
                        rowsTop() + APPROVAL_Y,
                        columnWidth,
                        ROW_HEIGHT,
                        Component.translatable(
                                shown.open()
                                        ? "screen.deepcharter.contract.approval.toggle_off"
                                        : "screen.deepcharter.contract.approval.toggle_on"),
                        button -> send(
                                shown.open() ? ContractActions.REQUIRE_APPROVAL : ContractActions.OPEN_SIGNING, "")));
                if (offersRoad()) {
                    reportButton(rightX, rowsTop() + APPROVAL_Y, columnWidth);
                }
                if (!shown.crew().members().isEmpty()) {
                    headerButton(
                            Component.translatable(
                                    "screen.deepcharter.contract.crew",
                                    shown.crew().members().size()),
                            () -> showCrew(true));
                }
                Component share = Component.translatable(
                        shown.outpostsShared()
                                ? "screen.deepcharter.contract.outposts.toggle_on"
                                : "screen.deepcharter.contract.outposts.toggle_off");
                int leaveWidth = leaveWidth(share);
                leaveButton(actionX, closeY, leaveWidth, "screen.deepcharter.contract.leave");
                int shareX = actionX + leaveWidth + 6;
                addRenderableWidget(new CrtButton(
                        shareX,
                        closeY,
                        contentRight(MARGIN) - shareX,
                        ROW_HEIGHT,
                        share,
                        button -> send(
                                shown.outpostsShared() ? ContractActions.KEEP_OUTPOSTS : ContractActions.SHARE_OUTPOSTS,
                                "")));
            }
        }
    }

    /**
     * The crew list: a removal button for each member who fits, the rest a scroll away. The one that was pressed asks
     * for the second press under the same name, wherever its row has moved to. With approval off, the way to turn it
     * on is in the Close row.
     */
    private void layoutCrew(ContractState shown, int left, int actionX, int closeY) {
        headerButton(Component.translatable("screen.deepcharter.contract.crew.back"), () -> showCrew(false));
        if (shown.open()) {
            addRenderableWidget(new CrtButton(
                    actionX,
                    closeY,
                    REQUIRE_APPROVAL_WIDTH,
                    ROW_HEIGHT,
                    Component.translatable("screen.deepcharter.contract.crew.require_approval"),
                    button -> send(ContractActions.REQUIRE_APPROVAL, "")));
        }
        crewList.beginLayout();
        int width = crewWidth();
        int rows = crewRows();
        List<ContractState.Member> members = shown.crew().members();
        for (int i = 0; i < rows && crewList.first() + i < members.size(); i++) {
            ContractState.Member member = members.get(crewList.first() + i);
            boolean confirm =
                    armed() && shown.crew().armed().map(ContractState.Armed::id).equals(Optional.of(member.id()));
            CrtButton button = new CrtButton(
                    left,
                    rowsTop() + i * ROW_PITCH,
                    width,
                    ROW_HEIGHT,
                    Component.translatable(
                            confirm
                                    ? "screen.deepcharter.contract.crew.confirm"
                                    : "screen.deepcharter.contract.crew.remove",
                            member.name().toUpperCase(Locale.ROOT)),
                    // The confirming press says it is one: a plain press only ever arms.
                    pressed -> sendRemoval(
                            confirm ? ContractActions.CONFIRM_REMOVE : ContractActions.REMOVE, member.id()));
            button.active = !(confirm && confirmLocked);
            crewButtons.put(button, member.id());
            addRenderableWidget(crewList.shown(button));
        }
        crewList.placeBar(left + width + BAR_GAP, rowsTop(), rowsTop() + rows * ROW_PITCH - (ROW_PITCH - ROW_HEIGHT));
    }

    /** Where the second button of the Close row starts. */
    private int actionX() {
        return contentLeft(MARGIN) + CLOSE_WIDTH + 6;
    }

    /** Leave gives up width on a narrow window, so the sharing button {@code share} labels keeps its label. */
    private int leaveWidth(Component share) {
        return Math.min(
                ACTION_WIDTH,
                contentRight(MARGIN) - actionX() - 6 - CrtText.width(font, share.getString()) - SHARE_PADDING);
    }

    /** The width of the way to town beside a leaving crew member's narrower Leave. */
    private int reportWidth() {
        return contentRight(MARGIN) - actionX() - ROAD_LEAVE_WIDTH - 6;
    }

    /** The width of a crew list's removal button: the content, less the list's scroll bar. */
    private int crewWidth() {
        return contentWidth(MARGIN) - CrtTuning.current().scrollBarWidth() - BAR_GAP;
    }

    /** The width of a button at the header's right: its label and padding, and at least a back button's. */
    private int headerWidth(Component label) {
        return Math.max(BACK_WIDTH, CrtText.width(font, label.getString()) + CREW_PADDING);
    }

    private void showCrew(boolean shown) {
        crewShown = shown;
        rebuildWidgets();
    }

    /** A button at the right end of the header line, where the pod terminals have their pod switch. */
    private void headerButton(Component label, Runnable press) {
        int height = font.lineHeight + CrtTuning.current().headerRuleGap();
        int width = headerWidth(label);
        addRenderableWidget(new CrtButton(
                contentRight(MARGIN) - width,
                contentTop(MARGIN) - (height - font.lineHeight) / 2,
                width,
                height,
                label,
                button -> press.run()));
    }

    private int columnWidth() {
        return Math.min(COLUMN_WIDTH, (contentWidth(MARGIN) - COLUMN_GAP) / 2);
    }

    /** At the Haul Road's head: a narrower leave button, and the way to town filling the rest of the row. */
    private void leaveAndReport(int x, int y) {
        leaveButton(x, y, ROAD_LEAVE_WIDTH, "screen.deepcharter.contract.leave");
        reportButton(x + ROAD_LEAVE_WIDTH + 6, y, reportWidth());
    }

    private void reportButton(int x, int y, int width) {
        addRenderableWidget(new CrtButton(
                x,
                y,
                width,
                ROW_HEIGHT,
                Component.translatable("screen.deepcharter.contract.report_straight"),
                button -> {
                    // The welcome sends them down the road, which is not where they are going.
                    TransmissionOverlay.withdraw(ROAD_WORDS);
                    send(ContractActions.REPORT_STRAIGHT, "");
                }));
    }

    private void leaveButton(int x, int y, int width, String labelKey) {
        addRenderableWidget(new CrtButton(
                x, y, width, ROW_HEIGHT, Component.translatable(labelKey), button -> send(ContractActions.LEAVE, "")));
    }

    /** One button per name in a column, {@code offsetY} pixels below the top of the rows, each sending its action with the full name. */
    private void rows(List<String> names, int x, int columnWidth, int offsetY, String labelKey, Identifier action) {
        for (int i = 0; i < names.size(); i++) {
            row(names.get(i), x, columnWidth, offsetY + i * ROW_PITCH, labelKey, action);
        }
    }

    private void row(String name, int x, int columnWidth, int offsetY, String labelKey, Identifier action) {
        Component label = namedLabel(labelKey, name, columnWidth);
        CrtButton button =
                new CrtButton(x, rowsTop() + offsetY, columnWidth, ROW_HEIGHT, label, pressed -> send(action, name));
        // A cut name reads whole on the button's tooltip.
        String whole =
                Component.translatable(labelKey, name.toUpperCase(Locale.ROOT)).getString();
        if (!label.getString().equals(whole)) {
            button.setTooltip(Tooltip.create(Component.literal(name)));
        }
        addRenderableWidget(button);
    }

    /** The first {@code count} code points of {@code name}: a cut never halves an emoji (#2012). */
    private static String head(String name, int count) {
        return name.substring(0, name.offsetByCodePoints(0, count));
    }

    /** {@code labelKey} with {@code name}, cut and ended in ".." when a button {@code width} wide cannot hold it. */
    private Component namedLabel(String labelKey, String name, int width) {
        String upper = name.toUpperCase(Locale.ROOT);
        Component label = Component.translatable(labelKey, upper);
        if (overButton(label, width) <= 0) {
            return label;
        }
        for (int kept = upper.codePointCount(0, upper.length()) - 1;
                kept >= 0 && overButton(label, width) > -CUT_MARGIN;
                kept--) {
            label = Component.translatable(labelKey, head(upper, kept).stripTrailing() + CUT);
        }
        return label;
    }

    private void send(Identifier action, String name) {
        CompoundTag args = new CompoundTag();
        args.putString(ContractActions.NAME_KEY, name);
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), action, args));
    }

    private void sendRemoval(Identifier action, UUID member) {
        CompoundTag args = new CompoundTag();
        args.putString(ContractActions.ID_KEY, member.toString());
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), action, args));
    }

    private Component status(ContractState shown) {
        if (crewShown) {
            return shown.crew().members().isEmpty()
                    ? Component.translatable("screen.deepcharter.contract.crew.none")
                    : fitted(
                            shown.charter(),
                            name -> Component.translatable(
                                    "screen.deepcharter.contract.status.crew_list",
                                    name,
                                    shown.crew().members().size()));
        }
        return switch (shown.role()) {
            case NONE ->
                Component.translatable("screen.deepcharter.contract.status.none")
                        .append(
                                shown.charterCount() > shown.charters().size()
                                        ? Component.literal(" ")
                                                .append(Component.translatable(
                                                        "screen.deepcharter.contract.more",
                                                        shown.charterCount()
                                                                - shown.charters()
                                                                        .size()))
                                        : Component.empty());
            case APPLICANT ->
                fitted(
                        shown.charter(),
                        name -> Component.translatable("screen.deepcharter.contract.status.applicant", name));
            case CREW ->
                fitted(
                        shown.charter(),
                        name -> Component.translatable("screen.deepcharter.contract.status.crew", name)
                                .append(outpostsState(shown.outpostsShared())));
            case DIRECTOR ->
                fitted(
                        shown.charter(),
                        name -> Component.translatable(
                                shown.open() && shown.applicantCount() == 0
                                        ? "screen.deepcharter.contract.status.director_open"
                                        : "screen.deepcharter.contract.status.director",
                                name,
                                shown.applicantCount()));
        };
    }

    /** Where the line under the status ends. */
    // test-seam: the client test checks the way to town stands below it
    public int statusBottom() {
        return statusY() + 2 * font.lineHeight + 1;
    }

    /** Whether turning approval off would sign waiting applicants on, which a Director is told before the press. */
    private static boolean admits(ContractState shown) {
        return shown.role() == ContractState.Role.DIRECTOR && !shown.open() && shown.applicantCount() > 0;
    }

    /** The first line under the status, if any. */
    // test-seam: the client test reads what a Director at the road head is told
    public Optional<Component> detailLine() {
        return state.flatMap(shown -> details(shown).stream().findFirst());
    }

    /**
     * The lines under the status: who answers a pending application, or how many of a Director's are listed. On the
     * crew list, what goes with an armed member, and how a removed player could come back.
     */
    private List<Component> details(ContractState shown) {
        if (crewShown) {
            List<Component> lines = new ArrayList<>();
            if (armed()) {
                boolean moleGoes =
                        shown.crew().armed().map(ContractState.Armed::hasMole).orElse(false);
                lines.add(Component.translatable(
                        moleGoes ? "screen.deepcharter.contract.crew.mole" : "screen.deepcharter.contract.crew.money"));
            }
            if (shown.open()) {
                lines.add(Component.translatable("screen.deepcharter.contract.crew.open"));
            } else if (!armed() && !shown.crew().members().isEmpty()) {
                lines.add(Component.translatable("screen.deepcharter.contract.crew.apply"));
            }
            return lines;
        }
        // At the road head the way to town stands where this would be drawn beside the approval button.
        if (offersRoad() && admits(shown)) {
            return List.of(
                    Component.translatable("screen.deepcharter.contract.approval.admits_road", shown.applicantCount()));
        }
        // A Director's count of applications not listed comes first: the road's line only fills an empty line.
        if (offersRoad() && shown.applicantCount() <= shown.applicants().size()) {
            return List.of(Component.translatable("screen.deepcharter.contract.road"));
        }
        if (shown.role() == ContractState.Role.APPLICANT) {
            return List.of(Component.translatable("screen.deepcharter.contract.status.applicant_waits"));
        }
        if (shown.applicantCount() > shown.applicants().size()) {
            return List.of(Component.translatable(
                    "screen.deepcharter.contract.shown", shown.applicants().size(), shown.applicantCount()));
        }
        return List.of();
    }

    /** A space and whether the charter's outposts are open to other charters. */
    private static Component outpostsState(boolean shared) {
        return Component.literal(" ")
                .append(Component.translatable(
                        shared
                                ? "screen.deepcharter.contract.outposts.shared"
                                : "screen.deepcharter.contract.outposts.private"));
    }

    /** How many pixels {@code label} runs past what a button {@code width} wide holds. */
    private int overButton(Component label, int width) {
        return CrtText.width(font, label.getString()) - CrtButton.labelRoom(width);
    }

    /** How many pixels {@code line} runs past the content, drawn from {@code x}. */
    private int overLine(Component line, int x) {
        return CrtText.width(font, line.getString()) - (contentRight(MARGIN) - x);
    }

    private int overLine(Component line) {
        return overLine(line, contentLeft(MARGIN));
    }

    /** How far the greeting reaches down into the status line under it. */
    private int overGreeting(String greeting) {
        int lines = CrtText.wrap(font, greeting, contentWidth(MARGIN)).size();
        return greetingY(greeting)
                + lines * (font.lineHeight + CrtTuning.current().lineSpacing())
                - statusY();
    }

    /**
     * How the line of lang key {@code key} fits where this screen puts it, with {@code charter} and {@code player} for
     * the names and the widest counts and balance. The screen must be the open one, so that it measures in the font and
     * the frame it draws in.
     */
    // test-seam: the lang-fit gate (#2167) measures every line of the contract screen against the room it lays out
    public TextFit lineFit(String key, String charter, String player) {
        int column = columnWidth();
        String room = "content " + contentWidth(MARGIN) + " px wide, columns " + column + " px";
        if (key.startsWith("deepcharter.charter.refusal.")) {
            return new TextFit(overLine(capitals(refused(key))), room);
        }
        int over = switch (key) {
            case "block.deepcharter.contract_terminal" -> overLine(capitals(title));
            case "screen.deepcharter.terminal.close" -> overButton(Component.translatable(key), CLOSE_WIDTH);
            case "screen.deepcharter.terminal.debt" ->
                overGreeting(
                        Component.translatable(key, Money.format(WIDEST_MONEY)).getString());
            case "screen.deepcharter.contract.intro" ->
                overGreeting(Component.translatable(key).getString());
            case "screen.deepcharter.contract.name_hint" ->
                CrtText.width(font, Component.translatable(key).getString()) - (column - 2 * CrtTextField.FRAME);
            case "screen.deepcharter.contract.found",
                    "screen.deepcharter.contract.approval.toggle_on",
                    "screen.deepcharter.contract.approval.toggle_off" ->
                overButton(Component.translatable(key), column);
            case "screen.deepcharter.contract.revive",
                    "screen.deepcharter.contract.join",
                    "screen.deepcharter.contract.apply" -> overButton(namedLabel(key, charter, column), column);
            case "screen.deepcharter.contract.approve", "screen.deepcharter.contract.deny" ->
                overButton(namedLabel(key, player, column), column);
            case "screen.deepcharter.contract.crew.remove", "screen.deepcharter.contract.crew.confirm" ->
                overButton(Component.translatable(key, player.toUpperCase(Locale.ROOT)), crewWidth());
            case "screen.deepcharter.contract.crew.require_approval" ->
                overButton(Component.translatable(key), REQUIRE_APPROVAL_WIDTH);
            case "screen.deepcharter.contract.withdraw" -> overButton(Component.translatable(key), ACTION_WIDTH);
            case "screen.deepcharter.contract.leave" -> {
                // the narrowest of the widths it is given: at the road head, and beside either sharing button
                int shared = leaveWidth(Component.translatable("screen.deepcharter.contract.outposts.toggle_on"));
                int kept = leaveWidth(Component.translatable("screen.deepcharter.contract.outposts.toggle_off"));
                yield overButton(Component.translatable(key), Math.min(ROAD_LEAVE_WIDTH, Math.min(shared, kept)));
            }
            case "screen.deepcharter.contract.outposts.toggle_on",
                    "screen.deepcharter.contract.outposts.toggle_off" -> {
                Component share = Component.translatable(key);
                yield overButton(share, contentRight(MARGIN) - actionX() - leaveWidth(share) - 6);
            }
            case "screen.deepcharter.contract.report_straight" ->
                overButton(Component.translatable(key), Math.min(column, reportWidth()));
            case "screen.deepcharter.contract.crew", "screen.deepcharter.contract.crew.back" ->
                overLine(capitals(title)) + HEADER_GAP + headerWidth(Component.translatable(key, WIDEST_COUNT));
            case "screen.deepcharter.contract.status.none" ->
                overLine(Component.translatable(key)
                        .append(" ")
                        .append(Component.translatable("screen.deepcharter.contract.more", WIDEST_COUNT)));
            case "screen.deepcharter.contract.status.applicant", "screen.deepcharter.contract.status.director_open" ->
                overLine(fitted(charter, name -> Component.translatable(key, name)));
            case "screen.deepcharter.contract.status.director", "screen.deepcharter.contract.status.crew_list" ->
                overLine(fitted(charter, name -> Component.translatable(key, name, WIDEST_COUNT)));
            case "screen.deepcharter.contract.status.crew",
                    "screen.deepcharter.contract.outposts.private",
                    "screen.deepcharter.contract.outposts.shared" ->
                overLine(fitted(
                        charter,
                        name -> Component.translatable("screen.deepcharter.contract.status.crew", name)
                                .append(outpostsState(key.endsWith(".shared")))));
            case "screen.deepcharter.contract.shown" ->
                overLine(Component.translatable(key, WIDEST_COUNT, WIDEST_COUNT));
            case "screen.deepcharter.contract.more",
                    "screen.deepcharter.contract.approval.admits_road",
                    "screen.deepcharter.contract.road",
                    "screen.deepcharter.contract.loading",
                    "screen.deepcharter.contract.crew.none",
                    "screen.deepcharter.contract.crew.mole",
                    "screen.deepcharter.contract.crew.money",
                    "screen.deepcharter.contract.crew.open",
                    "screen.deepcharter.contract.crew.apply",
                    "screen.deepcharter.contract.status.applicant_waits" ->
                overLine(Component.translatable(key, WIDEST_COUNT));
            case "screen.deepcharter.contract.approval.admits" ->
                overLine(Component.translatable(key, WIDEST_COUNT), contentLeft(MARGIN) + column + COLUMN_GAP);
            case "screen.deepcharter.contract.refused" ->
                Arrays.stream(CharterRefusal.values())
                        .mapToInt(refusal -> overLine(capitals(refused(refusal.translationKey()))))
                        .max()
                        .orElseThrow();
            default -> throw new IllegalArgumentException("no line of the contract screen says " + key);
        };
        return new TextFit(over, room);
    }

    /**
     * The status line for {@code name}, with the name cut and ended in ".." when the line would be wider than the
     * content: a long charter name must not run off the screen.
     */
    private Component fitted(String name, Function<String, Component> line) {
        Component full = line.apply(name);
        String key = full.getString() + '|' + contentWidth(MARGIN);
        if (key.equals(fitKey)) {
            statusCut = fitCut;
            return fitValue; // the status line is read every frame: measure it once for a given text and width
        }
        Component result = full;
        if (CrtText.width(font, full.getString()) > contentWidth(MARGIN)) {
            int kept = name.codePointCount(0, name.length());
            while (kept > 0
                    && CrtText.width(font, line.apply(head(name, kept) + CUT).getString()) > contentWidth(MARGIN)) {
                kept--;
            }
            result = line.apply(head(name, kept) + CUT);
        }
        fitKey = key;
        fitValue = result;
        fitCut = result != full;
        statusCut = fitCut;
        return result;
    }

    /** The status line as the screen draws it, for a test to read. */
    public Component statusLine() {
        statusCut = false;
        return state.map(this::status).orElse(Component.translatable("screen.deepcharter.contract.loading"));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        CrtTuning tuning = CrtTuning.current();
        CrtDraw.header(
                graphics,
                font,
                capitals(title).getString(),
                contentLeft(MARGIN),
                contentTop(MARGIN),
                contentRight(MARGIN));
        // The crew list gives the greeting's room to what a removal does.
        if (!crewShown) {
            drawTypewriter(
                    graphics, typewriter, contentLeft(MARGIN), greetingY(typewriter.text()), contentWidth(MARGIN));
        }
        int textY = crewShown ? greetingY(typewriter.text()) : statusY();
        String status = statusLine().getString();
        CrtDraw.glowText(graphics, font, status, contentLeft(MARGIN), textY, tuning.phosphorColor());
        // A charter name the status line cuts reads whole on the line's tooltip.
        boolean over = mouseX >= contentLeft(MARGIN)
                && mouseX < contentLeft(MARGIN) + CrtText.width(font, status)
                && mouseY >= textY
                && mouseY < textY + font.lineHeight;
        state.map(ContractState::charter)
                .filter(name -> over && statusCut)
                .ifPresent(name -> graphics.setTooltipForNextFrame(
                        font, List.of(Component.literal(name)), Optional.empty(), mouseX, mouseY));
        List<Component> details = state.map(this::details).orElse(List.of());
        for (int i = 0; i < details.size(); i++) {
            CrtDraw.glowText(
                    graphics,
                    font,
                    details.get(i).getString(),
                    contentLeft(MARGIN),
                    textY + (i + 1) * (font.lineHeight + 1),
                    tuning.phosphorColor());
        }
        // Under more than one line the refusal loses a pixel of gap, so it ends above the first row.
        int refusalY = textY
                + (details.isEmpty()
                        ? font.lineHeight + 4
                        : (details.size() + 1) * font.lineHeight + details.size() - 1);
        refusal()
                .ifPresent(message -> CrtDraw.glowText(
                        graphics,
                        font,
                        capitals(message).getString(),
                        contentLeft(MARGIN),
                        refusalY,
                        tuning.refusalColor()));
        state.filter(shown -> shown.revivableCount() > shown.revivable().size())
                .ifPresent(shown -> CrtDraw.glowText(
                        graphics,
                        font,
                        Component.translatable(
                                        "screen.deepcharter.contract.more",
                                        shown.revivableCount()
                                                - shown.revivable().size())
                                .getString(),
                        contentLeft(MARGIN),
                        rowsTop() + BELOW_FOUND + shown.revivable().size() * ROW_PITCH + 3,
                        tuning.phosphorColor()));
        // With the way to town in its place, the line is the detail line under the status.
        state.filter(shown -> !crewShown && admits(shown) && !offersRoad())
                .ifPresent(shown -> CrtDraw.glowText(
                        graphics,
                        font,
                        Component.translatable("screen.deepcharter.contract.approval.admits", shown.applicantCount())
                                .getString(),
                        contentLeft(MARGIN) + columnWidth() + COLUMN_GAP,
                        rowsTop() + APPROVAL_Y + (ROW_HEIGHT - font.lineHeight) / 2 + 1,
                        tuning.phosphorColor()));
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }
}
