package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for the Crawler chassis (#713), read as {@code CrawlerTuning.DEFAULT.thing()}. The SPEC's table leans it
 * toward heat; {@link PodCrawler} applies the leans.
 *
 * @param hullTimes a Crawler's hull against any other chassis' with the same hull part
 * @param heatShare the share of any heat's harm that reaches a Crawler's hull, against any other chassis' with the same
 *                  radiator (ADR 0314)
 */
public record CrawlerTuning(float hullTimes, float heatShare) {
    public static final CrawlerTuning DEFAULT = new CrawlerTuning(2f, 0.67f);

    public CrawlerTuning {
        if (!(hullTimes >= 1f)) {
            throw new IllegalArgumentException("a Crawler's hull is no thinner than another's, got " + hullTimes);
        }
        if (!(heatShare > 0f && heatShare < 1f)) {
            throw new IllegalArgumentException(
                    "the Crawler leans toward heat: its share of it is under 1, got " + heatShare);
        }
    }
}
