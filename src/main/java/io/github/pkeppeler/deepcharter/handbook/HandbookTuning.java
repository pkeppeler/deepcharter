package io.github.pkeppeler.deepcharter.handbook;

/**
 * Tunables for the handbook feature, read as {@code HandbookTuning.DEFAULT.thing()}.
 *
 * @param progressPollTicks    how often each online player's directive advancements are checked, in ticks. A vanilla trigger
 *                             completes a directive up to this long after it happens; {@code Directives.fire} does not wait
 * @param triggerPollTicks     how often the directives that watch the world are checked: a pod's pilot, and a terminal that was
 *                             repaired before the charter began
 * @param findProspectorBlocks how close a player must come to a Prospector wreck to have found it: a wreck site's bay reaches
 *                             six blocks from its middle
 * @param pencilReachBlocks    how close to a structure a player must come to have reached the place a pencil path points to, in
 *                             blocks beyond its bounds (the edge cell is inside; N blocks out is in, N + 1 is out)
 * @param readsPerSecond       how many entries a second one player may report as read; more are dropped. The whole book
 *                             has about 50 parts and chapters, so paging through it with the arrow key held stays under
 *                             it
 */
public record HandbookTuning(
        int progressPollTicks,
        int triggerPollTicks,
        int findProspectorBlocks,
        int pencilReachBlocks,
        int readsPerSecond) {
    public static final HandbookTuning DEFAULT = new HandbookTuning(10, 10, 10, 8, 60);

    public HandbookTuning {
        if (progressPollTicks < 1) {
            throw new IllegalArgumentException("progressPollTicks must be at least 1, got " + progressPollTicks);
        }
        if (triggerPollTicks < 1) {
            throw new IllegalArgumentException("triggerPollTicks must be at least 1, got " + triggerPollTicks);
        }
        if (findProspectorBlocks < 1) {
            throw new IllegalArgumentException("findProspectorBlocks must be at least 1, got " + findProspectorBlocks);
        }
        if (pencilReachBlocks < 1) {
            throw new IllegalArgumentException("pencilReachBlocks must be at least 1, got " + pencilReachBlocks);
        }
        if (readsPerSecond < 1) {
            throw new IllegalArgumentException("readsPerSecond must be at least 1, got " + readsPerSecond);
        }
    }
}
