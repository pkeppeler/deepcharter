package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;

/**
 * #2587: a press that takes money answers on the page with what was bought, or its page shows the result. Every action
 * of every Deep Charter terminal is listed here as {@code <terminal>/<action>}, so a new one fails until it is. What
 * the lines say when pressed is checked where each is sold: {@code RepairStationTest}, {@code PadTest},
 * {@code FuelCanTest}, and for the tug and the restore {@code DoneOnScreenClientTest} and
 * {@code ProspectorChassisTest}.
 */
public class TerminalPurchaseLineTest {
    private sealed interface Press {
        /** Takes money, and answers with the line of {@code key}. */
        record Says(String key) implements Press {}

        /** Takes money and says no line, because {@code shown} already tells the player. */
        record Shows(String shown) implements Press {}

        /** Takes no money, and is no ware. */
        record Free() implements Press {}

        /** A ware that takes no money, {@code why}. */
        record FreeWare(String why) implements Press {}
    }

    private static final Press PACKED = new Press.Says("message.deepcharter.terminal.packed");
    private static final Press FREE = new Press.Free();

    private static final Map<String, Press> ACTIONS = Map.ofEntries(
            Map.entry("company_store/buy", PACKED),
            Map.entry("company_store/suit_buy", new Press.Shows("the track's row moves to the next tier")),
            Map.entry("contract_terminal/charter_apply", FREE),
            Map.entry("contract_terminal/charter_approve", FREE),
            Map.entry("contract_terminal/charter_confirm_remove", FREE),
            Map.entry("contract_terminal/charter_deny", FREE),
            Map.entry("contract_terminal/charter_found", FREE),
            Map.entry("contract_terminal/charter_keep_outposts", FREE),
            Map.entry("contract_terminal/charter_leave", FREE),
            Map.entry("contract_terminal/charter_open_signing", FREE),
            Map.entry("contract_terminal/charter_remove", FREE),
            Map.entry("contract_terminal/charter_report_straight", FREE),
            Map.entry("contract_terminal/charter_require_approval", FREE),
            Map.entry("contract_terminal/charter_revive", FREE),
            Map.entry("contract_terminal/charter_share_outposts", FREE),
            Map.entry("fuel_pump/buy", PACKED),
            Map.entry("fuel_pump/buy_fuel", new Press.Shows("the tank's gauge fills")),
            Map.entry("fuel_pump/fill_can", new Press.Says("message.deepcharter.fuel.can_filled")),
            Map.entry("fuel_pump/fill_fuel", new Press.Shows("the tank's gauge fills")),
            Map.entry("fuel_pump/load_coolant", new Press.Shows("the coolant line fills")),
            Map.entry("fuel_pump/pad_send", new Press.Shows("the trip moves the player")),
            Map.entry("fuel_pump/select_pod", FREE),
            Map.entry("hangar_console/buy_tug", new Press.Says("deepcharter.hangar.tug_bought")),
            Map.entry("hangar_console/cancel_scrap", FREE),
            Map.entry("hangar_console/cancel_write_off", FREE),
            Map.entry("hangar_console/confirm_scrap", FREE),
            Map.entry(
                    "hangar_console/confirm_write_off",
                    new Press.Shows("the page turns to say which pod is written off and which stands in the bay")),
            Map.entry("hangar_console/move_parts", FREE),
            Map.entry("hangar_console/paint_pod", new Press.Shows("the paint shop marks the paint now worn")),
            Map.entry("hangar_console/restore_wreck", new Press.Says("deepcharter.hangar.restored")),
            Map.entry("hangar_console/scrap_wreck", FREE),
            Map.entry("hangar_console/select_pod", FREE),
            Map.entry("hangar_console/take_mole", new Press.Shows("the Mole's status line changes")),
            Map.entry("hangar_console/take_tow_job", FREE),
            Map.entry("hangar_console/write_off", new Press.FreeWare("the first press only asks")),
            Map.entry("hoist_house/buy_pad_plate", PACKED),
            Map.entry("hoist_house/pad_send", new Press.Shows("the trip moves the player")),
            Map.entry("ore_processor/fuse_spoil", FREE),
            Map.entry("ore_processor/press_crates", FREE),
            Map.entry("ore_processor/sell_cargo", FREE),
            Map.entry("ore_processor/sell_inventory", FREE),
            Map.entry("ore_processor/withdraw_ore", FREE),
            Map.entry("ore_processor/work_order_deliver", FREE),
            Map.entry("repair_station/buy", PACKED),
            Map.entry("repair_station/buy_catalyst", PACKED),
            Map.entry("repair_station/repair", new Press.Shows("the hull line rises")),
            Map.entry("repair_station/repair_total", new Press.Shows("the hull line rises")),
            Map.entry("repair_station/scrape_flue", new Press.FreeWare("the flue scrape costs nothing")),
            Map.entry("repair_station/select_pod", FREE),
            Map.entry("repair_station/service_engine", new Press.Shows("the soot rows drop or go")),
            Map.entry("upgrade_terminal/fuse_buy", new Press.Shows("the fuse's row says it is carried")),
            Map.entry("upgrade_terminal/select_pod", FREE),
            Map.entry("upgrade_terminal/upgrade_buy", new Press.Shows("the track shows the tier now fitted")));

    @GameTest
    public void everyActionIsListedWithWhatItSaysWhenItTakesMoney(GameTestHelper helper) {
        Set<String> seen = new HashSet<>();
        for (TerminalType type : TerminalTypes.all()) {
            if (!type.id().getNamespace().equals("deepcharter")) {
                continue;
            }
            for (Identifier action : TerminalActions.registered(type)) {
                String name = type.id().getPath() + "/" + action.getPath();
                seen.add(name);
                Press press = ACTIONS.get(name);
                expect(
                        helper,
                        press != null,
                        "%s is not listed: if it takes money, list the line it says (Terminals.say) or what already shows the result",
                        name);
                expect(
                        helper,
                        !(press instanceof Press.Free)
                                || TerminalWares.of(type).stream()
                                        .noneMatch(ware -> ware.action().equals(action)),
                        "%s is sold as a ware, so it is not listed as free: say what it says or shows",
                        name);
                if (press instanceof Press.Says says) {
                    expect(
                            helper,
                            Language.getInstance().has(says.key()),
                            "%s says %s, which the lang file lacks",
                            name,
                            says.key());
                }
            }
        }
        Set<String> gone = new HashSet<>(ACTIONS.keySet());
        gone.removeAll(seen);
        expect(helper, gone.isEmpty(), "listed actions no terminal registers: %s", gone);
        helper.succeed();
    }
}
