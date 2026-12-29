package io.github.pkeppeler.deepcharter.client.handbook;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.FormattedCharSequence;

/**
 * The parts of a page that run on (#2767), one after the other, cut into sheets. A paragraph that fits a sheet of its
 * own is never split. A part's margin note starts level with the part; below another note it moves down, at most to the
 * part's last line, and past that it takes the part down with it. A note never leaves the sheet: a part whose note has
 * no room starts the next one.
 */
final class RunOn {
    private RunOn() {}

    /** One part: its lines, and the lines of its margin note, if it has one. */
    record Part(List<SheetFlow.Line> lines, List<FormattedCharSequence> note) {}

    /** Line {@code index} of part {@code part}, both from 0, with the top of its letters at {@code y}. */
    record PlacedLine(SheetFlow.Line line, int y, int part, int index) {}

    /** A margin note with its first line at {@code y}. */
    record PlacedNote(List<FormattedCharSequence> lines, int y) {}

    record Sheet(List<PlacedLine> lines, List<PlacedNote> notes) {
        /** The parts that stand on the sheet, whole or in part. */
        List<Integer> parts() {
            return lines.stream().map(PlacedLine::part).distinct().toList();
        }
    }

    /**
     * Where a sheet's parts go: from {@code top}, each line's first {@code inkHeight} pixels ending at or above
     * {@code bottom}; and its notes, {@code notePitch} a line, ending at or above {@code noteBottom} with
     * {@code noteGap} between two.
     */
    record Area(int top, int bottom, int inkHeight, int noteBottom, int notePitch, int noteGap) {}

    /** The sheets {@code parts} take: at least one, empty if there are no parts. */
    static List<Sheet> sheets(List<Part> parts, Area area) {
        List<Sheet> sheets = new ArrayList<>(List.of(empty()));
        int y = area.top();
        int noteTop = area.top();
        for (int number = 0; number < parts.size(); number++) {
            Part part = parts.get(number);
            int noteHeight = part.note().size() * area.notePitch();
            int start = noteHeight == 0 ? y : Math.max(y, noteTop - lastLine(part.lines()));
            int noteY = Math.max(start, noteTop);
            for (int index = 0; index < part.lines().size(); index++) {
                SheetFlow.Line line = part.lines().get(index);
                int at = index == 0 ? start : y;
                boolean noteLeaves = index == 0 && noteHeight > 0 && noteY + noteHeight > area.noteBottom();
                if (!sheets.getLast().lines().isEmpty()
                        && (at + reach(part.lines(), index, area) > area.bottom() || noteLeaves)) {
                    sheets.add(empty());
                    at = area.top();
                    noteTop = area.top();
                    noteY = area.top();
                }
                sheets.getLast().lines().add(new PlacedLine(line, at, number, index));
                if (index == 0 && noteHeight > 0) {
                    sheets.getLast().notes().add(new PlacedNote(part.note(), noteY));
                    noteTop = noteY + noteHeight + area.noteGap();
                }
                y = at + line.pitch();
            }
        }
        return List.copyOf(sheets);
    }

    /** The one of {@code sheets} with line {@code index} of part {@code part}, or with its last if it has fewer. */
    static int sheetOf(List<Sheet> sheets, int part, int index) {
        int found = 0;
        for (int sheet = 0; sheet < sheets.size(); sheet++) {
            if (sheets.get(sheet).lines().stream().anyMatch(line -> line.part() == part && line.index() <= index)) {
                found = sheet;
            }
        }
        return found;
    }

    private static Sheet empty() {
        return new Sheet(new ArrayList<>(), new ArrayList<>());
    }

    /** How far below its first line a part's last line starts. */
    private static int lastLine(List<SheetFlow.Line> lines) {
        return SheetFlow.height(lines.subList(0, lines.size() - 1));
    }

    /**
     * How far below the top of line {@code index} the letters that must stay on its sheet end: its paragraph's when it
     * opens one that fits a sheet of its own, else the line's.
     */
    private static int reach(List<SheetFlow.Line> lines, int index, Area area) {
        if (index > 0 && !lines.get(index).opensParagraph()) {
            return area.inkHeight();
        }
        int end = index + 1;
        while (end < lines.size() && !lines.get(end).opensParagraph()) {
            end++;
        }
        int reach = lastLine(lines.subList(index, end)) + area.inkHeight();
        return area.top() + reach > area.bottom() ? area.inkHeight() : reach;
    }
}
