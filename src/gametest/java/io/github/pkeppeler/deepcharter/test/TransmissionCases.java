package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.minecraft.resources.Identifier;

/** What the two transmission classes share: the overlay's state, the ids and the pixel counters. */
abstract class TransmissionCases implements FabricClientGameTest {
    /** The overlay's state, for a wait's failure message. */
    static String seen() {
        return "overlay transmission " + TransmissionOverlay.transmission().map(Transmission::id) + ", active "
                + TransmissionOverlay.active() + ", typed " + TransmissionOverlay.typed() + ", header '"
                + TransmissionOverlay.headerShown() + "'";
    }

    static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name);
    }

    /** Pixels of the phosphor green of the text, 0x7CFC9A, give or take what the scanlines and scaling do to it. */
    static long greenPixels(Path screenshot) {
        return countPixels(screenshot, (red, green, blue) -> near(red, 0x7C) && near(green, 0xFC) && near(blue, 0x9A));
    }

    static boolean near(int channel, int expected) {
        return Math.abs(channel - expected) <= 12;
    }

    interface Colour {
        boolean matches(int red, int green, int blue);
    }

    static long countPixels(Path screenshot, Colour colour) {
        try {
            BufferedImage image = ImageIO.read(screenshot.toFile());
            long count = 0;
            for (int x = 0; x < image.getWidth(); x++) {
                for (int y = 0; y < image.getHeight(); y++) {
                    int argb = image.getRGB(x, y);
                    if (colour.matches((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF)) {
                        count++;
                    }
                }
            }
            return count;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
