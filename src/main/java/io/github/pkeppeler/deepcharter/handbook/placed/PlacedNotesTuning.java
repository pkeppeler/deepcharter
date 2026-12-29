package io.github.pkeppeler.deepcharter.handbook.placed;

/**
 * Tunables of the Notes the server sets (#2760), read as {@code PlacedNotesTuning.DEFAULT.thing()}.
 *
 * @param lookTicks    ticks between two looks; one look tries one place for one Note of one charter
 * @param approachRows a crew this many rows over a Note's zone has it set: a hall is fallen through in seconds
 * @param columns      columns of ground one look reads
 * @param nearest      blocks from a crew's way to a Note, at least: clear of the bore
 * @param farthest     and at most: inside a lamp's reach
 * @param ahead        blocks ahead of a crew that goes sideways
 * @param hallRows     rows of open space that make a hall: a crate cave or a drift has fewer
 * @param wayRows      rows over or under a crew that goes sideways in which its way ahead is
 * @param untouched    blocks round a Note in which all is the world's own
 * @param walked       blocks round a Note that nobody has been in, where somebody's scanner has shown everything
 * @param patientLooks looks in vain after which ground that was only seen will do
 * @param eagerLooks   looks in vain after which each pause is longer than the last
 * @param mostPause    ticks of the longest
 * @param forgetTicks  ticks without a look after which a crew's looks in vain count no more
 * @param metBlocks    a player this near a Note, with it in view, has met it
 * @param awayBlocks   a Note nobody met is set again once everybody is this far from it across the ground, and out of
 *                     its sight
 * @param mostMoves    how often, at most
 * @param moleShared   blocks within which one MOLE-0117 serves two charters
 * @param moleSolid    rows of whole rock under it
 * @param moleFarthest blocks from a crew's way to it, at most: its lamp is made out from farther than a Note's
 * @param moleColumns  columns of ground one look reads for it
 * @param moleLooks    looks in vain beside the way after which it may lie anywhere round the crew
 * @param moleRing     and then this far from them across the ground, at most: in a wreck locator's reach
 * @param hearBlocks   its radio is heard from this far
 * @param hearLeaves   a visit is over once nobody is within this far, so that a step out of reach costs no round
 * @param hearRound    ticks from one round of its crackles to the next, while somebody stays in reach
 * @param hearRounds   rounds in one visit, at most
 * @param hearAgain    ticks from the last round to the first of another visit
 */
// test-seam: tests hold what is placed to these numbers
public record PlacedNotesTuning(
        int lookTicks,
        int approachRows,
        int columns,
        int nearest,
        int farthest,
        int ahead,
        int hallRows,
        int wayRows,
        int untouched,
        int walked,
        int patientLooks,
        int eagerLooks,
        int mostPause,
        int forgetTicks,
        double metBlocks,
        double awayBlocks,
        int mostMoves,
        double moleShared,
        int moleSolid,
        int moleFarthest,
        int moleColumns,
        int moleLooks,
        int moleRing,
        double hearBlocks,
        double hearLeaves,
        int hearRound,
        int hearRounds,
        int hearAgain) {
    public static final PlacedNotesTuning DEFAULT = new PlacedNotesTuning(
            5, 40, 48, 5, 13, 28, 6, 6, 5, 16, 40, 80, 200, 1200, 16, 96, 3, 192, 4, 20, 96, 24, 100, 40, 56, 1200, 3,
            6000);

    public PlacedNotesTuning {
        if (!(farthest < metBlocks) || !(metBlocks < awayBlocks)) {
            throw new IllegalArgumentException("a Note lies where a crew that passes meets it: " + farthest + ", "
                    + metBlocks + ", " + awayBlocks);
        }
    }
}
