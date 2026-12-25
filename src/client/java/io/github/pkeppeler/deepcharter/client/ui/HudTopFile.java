package io.github.pkeppeler.deepcharter.client.ui;

import com.google.gson.JsonObject;
import java.nio.file.Path;

/**
 * The HUD's top margin and whether its hint has shown (#2251), kept in {@code config/deepcharter-hud.json} as
 * {@code {"version": 1, "topMargin": <screen pixels>, "hinted": <boolean>}} ({@link SettingsFile}).
 */
public final class HudTopFile {
    private final SettingsFile file;
    private int margin;
    private boolean hinted;

    private HudTopFile(Path file) {
        this.file = new SettingsFile(file);
        if (!this.file.read(root -> {
            margin = Math.clamp(root.get("topMargin").getAsInt(), 0, HudTop.MOST);
            hinted = root.has("hinted") && root.get("hinted").getAsBoolean();
        })) {
            margin = 0;
        }
    }

    /** The settings kept in {@code file}, which need not exist yet. */
    public static HudTopFile in(Path file) {
        return new HudTopFile(file);
    }

    public int margin() {
        return margin;
    }

    /**
     * Whether the hint has shown. A file that cannot be read says so: it cannot keep that it showed, and the hint is
     * once ever.
     */
    public boolean hinted() {
        return hinted || !file.isWritable();
    }

    public void save(int newMargin, boolean newHinted) {
        margin = newMargin;
        hinted = newHinted;
        JsonObject root = new JsonObject();
        root.addProperty("topMargin", margin);
        root.addProperty("hinted", hinted);
        file.write(root);
    }
}
