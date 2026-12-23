package io.github.pkeppeler.deepcharter.client.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The HUD's top margin and whether its hint has shown (#2251), kept in {@code config/deepcharter-hud.json} as
 * {@code {"version": 1, "topMargin": <screen pixels>, "hinted": <boolean>}}. As the catalogue's favourites file is: a
 * file of another version, or one that does not parse, is read as empty and never written over (a newer build may own
 * it), so that run's choices live in memory only.
 */
public final class HudTopFile {
    private static final int VERSION = 1;

    private final Path file;
    private int margin;
    private boolean hinted;
    private boolean writable = true;

    private HudTopFile(Path file) {
        this.file = file;
        load();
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
        return hinted || !writable;
    }

    public void save(int newMargin, boolean newHinted) {
        margin = newMargin;
        hinted = newHinted;
        if (!writable) {
            return;
        }
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        root.addProperty("topMargin", margin);
        root.addProperty("hinted", hinted);
        try {
            Files.createDirectories(file.getParent());
            // Written beside and moved over, so a crash never leaves half a file.
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, root.toString(), StandardCharsets.UTF_8);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            DeepCharter.LOGGER.warn("Cannot write the HUD settings to {}; they stay in memory", file, e);
        }
    }

    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (!root.has("version") || root.get("version").getAsInt() != VERSION) {
                writable = false;
                DeepCharter.LOGGER.warn("The HUD settings file {} has another version; they stay in memory", file);
                return;
            }
            margin = Math.clamp(root.get("topMargin").getAsInt(), 0, HudTop.MOST);
            hinted = root.has("hinted") && root.get("hinted").getAsBoolean();
        } catch (IOException
                | JsonParseException
                | IllegalStateException
                | NumberFormatException
                | UnsupportedOperationException
                | NullPointerException e) {
            writable = false;
            margin = 0;
            DeepCharter.LOGGER.warn("The HUD settings file {} cannot be read; they stay in memory", file, e);
        }
    }
}
