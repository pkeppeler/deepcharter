package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.theme.ThemeData;

/**
 * How the text readouts of the HUD look ({@code theme/hud.json}): the pod status at top left, the altimeter at top centre and the
 * account line at the left. Colours are ARGB, lengths are GUI pixels.
 *
 * @param podStatusMargin space between the pod readout and the screen's top and left edges
 * @param podStatusLineGap space between its lines, on top of the font height
 * @param podStatusColor its text
 * @param podBurningColor the warning line that shows while lava burns the hull
 * @param podLiningColor the line that shows while the pilot is lining the slab with slag brick
 * @param podLiningDryColor the warning line that shows when lining stopped for want of slag brick
 * @param podLinerColor the line that shows a pod with a liner the slabs to its next ring
 * @param podSounderColor the lines that show a pod with a seep sounder the gas pockets it hears, and the pocket its drill is bleeding
 * @param podHardLandingColor the warning line that shows while the pod sinks faster than it can land without damage
 * @param podSprintColor the line that shows while the pod runs on its sprint boost
 * @param altimeterMargin space between the altimeter and the top edge
 * @param altimeterColor its text
 * @param accountMargin space between the account line and the left edge
 * @param accountChatGap space between chat's lowest line and the account line under it
 * @param accountY where the account line sits on a GUI too narrow for it under chat, as a fraction of the screen height
 * @param accountColor its text
 * @param objectiveMargin least space between the objective line and the screen's edges
 * @param objectivePad space between the objective line's backing and its text, and between it and the HUD above
 * @param objectiveColor its text
 * @param objectiveBackColor the backing behind it
 * @param movedLineBackColor the backing of the line above the item bar where it is moved off the pod's readout
 * @param movedLineEdgeColor the edge round that backing, which sets the moved line off as a notice of its own
 */
public record HudLook(
        int podStatusMargin,
        int podStatusLineGap,
        int podStatusColor,
        int podBurningColor,
        int podLiningColor,
        int podLiningDryColor,
        int podLinerColor,
        int podSounderColor,
        int podHardLandingColor,
        int podSprintColor,
        int altimeterMargin,
        int altimeterColor,
        int accountMargin,
        int accountChatGap,
        double accountY,
        int accountColor,
        int objectiveMargin,
        int objectivePad,
        int objectiveColor,
        int objectiveBackColor,
        int topMarginBandColor,
        int topMarginEdgeColor,
        int movedLineBackColor,
        int movedLineEdgeColor) {
    public static HudLook current() {
        return UiTheme.current().hud();
    }

    public static HudLook of(ThemeData d) {
        return new HudLook(
                d.integer("podStatusMargin", 0),
                d.integer("podStatusLineGap", 0),
                d.color("podStatusColor"),
                d.color("podBurningColor"),
                d.color("podLiningColor"),
                d.color("podLiningDryColor"),
                d.color("podLinerColor"),
                d.color("podSounderColor"),
                d.color("podHardLandingColor"),
                d.color("podSprintColor"),
                d.integer("altimeterMargin", 0),
                d.color("altimeterColor"),
                d.integer("accountMargin", 0),
                d.integer("accountChatGap", 0),
                d.decimal("accountY", 0, 1),
                d.color("accountColor"),
                d.integer("objectiveMargin", 0),
                d.integer("objectivePad", 0),
                d.color("objectiveColor"),
                d.color("objectiveBackColor"),
                d.color("topMarginBandColor"),
                d.color("topMarginEdgeColor"),
                d.color("movedLineBackColor"),
                d.color("movedLineEdgeColor"));
    }
}
