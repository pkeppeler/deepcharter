package io.github.pkeppeler.deepcharter.client.scanner.xray;

import com.google.gson.JsonObject;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.ui.SettingsFile;
import java.nio.file.Path;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

/**
 * Which ore the player had the 3D view show last (#2292), kept in {@code config/deepcharter-map.json} as
 * {@code {"version": 1, "xrayOre": "near"}}.
 */
public final class XrayOreFile {
    private static @Nullable XrayOreFile shared;

    private final SettingsFile file;
    private XrayOre ore = XrayOre.FIRST;

    private XrayOreFile(Path file) {
        this.file = new SettingsFile(file);
        this.file.read(root -> {
            String id = root.get("xrayOre").getAsString();
            ore = Arrays.stream(XrayOre.values())
                    .filter(known -> known.id().equals(id))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("no ore choice is called " + id));
        });
    }

    /** This client's, read the first time it is asked for. */
    public static XrayOreFile shared() {
        XrayOreFile known = shared;
        if (known == null) {
            Path config = Minecraft.getInstance().gameDirectory.toPath().resolve("config");
            known = in(config.resolve(DeepCharter.MOD_ID + "-map.json"));
            shared = known;
        }
        return known;
    }

    /** The choice kept in {@code file}, which need not exist yet. */
    public static XrayOreFile in(Path file) {
        return new XrayOreFile(file);
    }

    public XrayOre ore() {
        return ore;
    }

    public void save(XrayOre chosen) {
        ore = chosen;
        JsonObject root = new JsonObject();
        root.addProperty("xrayOre", chosen.id());
        file.write(root);
    }
}
