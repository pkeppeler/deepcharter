package io.github.pkeppeler.deepcharter.client.market;

import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * One work order of the ore processor screen: the order's title, its progress, and, while the charter owes, how its pay
 * divides (#2277). Its message is the "DELIVER ORE" label. A finished order is inactive.
 */
public final class OrderRowButton extends LinesButton {
    /** As wide as the processor screen's other buttons at their widest. */
    static final int WIDTH = 200;

    OrderRowButton(
            int x,
            int y,
            int width,
            Component message,
            List<String> lines,
            boolean endsWithSplit,
            boolean open,
            OnPress onPress) {
        super(x, y, width, message, lines, endsWithSplit, onPress);
        this.active = open;
    }

    // test-seam: OreProcessorClientTest reads which order a row is for
    public String title() {
        return lines().getFirst();
    }

    public String progress() {
        return lines().get(1);
    }
}
