package io.github.pkeppeler.deepcharter.client.pod;

/**
 * Client entry point for pods, called from DeepCharterClient.
 * Each part of the pod feature registers itself from here, one line per part.
 */
public final class PodClientInit {
    private PodClientInit() {}

    public static void init() {
        PodClientRegistry.register();
        PodPaint.init();
        PodStatusHud.init();
        PodChase.init();
        CockpitHud.init();
        ActionBarStepsAside.init();
        ChatKeepsClear.init();
        FrontCameraFeed.init();
        LowFuelBeep.init();
        HullAlarmCue.init();
        SignalDecayCue.init();
        PilotFire.init();
        LiningKeys.register();
        LavaSpits.register();
        SonarKeys.register();
        LooseOreTooltip.init();
        SonarHud.init();
        OperatorHud.init();
        FitterHud.init();
        SonarMarksHud.init();
    }
}
