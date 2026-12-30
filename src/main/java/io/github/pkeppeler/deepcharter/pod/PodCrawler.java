package io.github.pkeppeler.deepcharter.pod;

/**
 * The Crawler's lean toward heat (#713, SPEC section 7, ADR 0314): its hull takes {@link CrawlerTuning#heatShare} of
 * the harm that heat does another chassis with the same radiator, and is thicker by {@link CrawlerTuning#hullTimes}.
 */
public final class PodCrawler {
    private PodCrawler() {}

    static void init() {
        PodStats.MODIFY.register(
                PodStats.BASE,
                (pod, stats) -> pod.chassis().equals(Chassis.CRAWLER)
                        ? stats.withMaxHull(stats.maxHull() * CrawlerTuning.DEFAULT.hullTimes())
                        : stats);
    }

    /** What {@code chassis} multiplies the harm of heat by, over its radiator: the one place that says so. */
    static float heatShare(Chassis chassis) {
        return chassis.equals(Chassis.CRAWLER) ? CrawlerTuning.DEFAULT.heatShare() : 1f;
    }
}
