package io.github.pkeppeler.deepcharter.wreck;

/**
 * Server entry point for the wreck feature, called from DeepCharter. Issues: #67, #1676.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class WreckInit {
    private WreckInit() {}

    public static void init() {
        WreckRegistry.register();
        WreckReadout.init();
        WreckSightings.init();
        WreckLocator.init();
        ConvoyWreck.init();
        ConvoyHymn.init();
        ShrineWreck.init();
        CrawlerWreck.init();
        SiphonChalk.init();
        ProspectorTrail.init();
    }
}
