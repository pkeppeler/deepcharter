package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Client GameTest for the shared terminal scroll list (#517): its clamping, the wheel, the change callback and when it
 * has a hint, and the bar beside a list that holds more than it shows (#1616): none on a list that fits, the arrows lit
 * only toward hidden rows, the thumb's length and place, a click on an arrow or on the track, and a drag of the thumb.
 * It is pure logic, so no screen opens.
 */
public class ScrollListClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        AtomicInteger changes = new AtomicInteger();
        ScrollList list =
                new ScrollList("screen.deepcharter.repair.scroll", () -> 8, () -> 3, changes::incrementAndGet);
        require(
                list.first() == 0 && list.hint().isPresent(),
                "a list longer than the screen starts at row 0 with a hint");
        list.scrollTo(100);
        require(list.first() == 5, "scrolling past the end stops at the last page, got " + list.first());
        list.scrollTo(-4);
        require(
                list.first() == 0 && changes.get() == 2,
                "scrolling before the start stops at row 0; two moves told the screen, got " + changes.get());
        list.scrollTo(0);
        require(changes.get() == 2, "scrolling nowhere does not lay the screen out again");
        require(list.mouseScrolled(-1) && list.first() == 1, "a wheel turn down moves one row down");
        require(list.mouseScrolled(1) && list.first() == 0, "a wheel turn up moves one row up");
        require(!list.mouseScrolled(0), "a wheel that did not turn is not the list's");
        ScrollList fits = new ScrollList("screen.deepcharter.repair.scroll", () -> 3, () -> 3, () -> {});
        require(fits.hint().isEmpty(), "a list that fits has no hint");
        ScrollList unhinted = new ScrollList(() -> 8, () -> 3, () -> {});
        require(unhinted.hint().isEmpty(), "a list built with no hint key has none");
        context.runOnClient(client -> barChecks());
    }

    /** The bar reads the theme's width, so it runs on the client thread. */
    private static void barChecks() {
        ScrollList fits = new ScrollList("screen.deepcharter.repair.scroll", () -> 3, () -> 3, () -> {});
        fits.beginLayout();
        fits.placeBar(0, 0, 60);
        require(fits.bar().isEmpty() && !fits.barClicked(1, 1), "a list that fits places no bar and takes no click");
        ScrollList list = new ScrollList("screen.deepcharter.repair.scroll", () -> 8, () -> 4, () -> {});
        list.beginLayout();
        list.placeBar(10, 20, 120);
        ScrollList.Bar top = list.bar().orElseThrow(() -> new AssertionError("a long list has a bar"));
        require(!list.moreAbove() && list.moreBelow(), "at the top only the down arrow points at hidden rows");
        require(
                top.thumbTop() == top.trackTop() && top.thumbBottom() < top.trackBottom(),
                "at the top the thumb starts at the track's top and stops short of its bottom: " + top);
        int track = top.trackBottom() - top.trackTop();
        require(
                top.thumbBottom() - top.thumbTop() == track / 2,
                "four rows of eight shown make a thumb half the track: " + top);
        require(
                list.barClicked(top.left() + 1, top.bottom() - 1) && list.first() == 1,
                "a click on the down arrow moves one row");
        list.beginLayout();
        list.placeBar(10, 20, 120);
        ScrollList.Bar moved = list.bar().orElseThrow();
        require(
                list.barClicked(moved.left() + 1, moved.thumbBottom()) && list.first() == 4,
                "a click on the track below the thumb moves a page, to the end, got " + list.first());
        list.beginLayout();
        list.placeBar(10, 20, 120);
        ScrollList.Bar end = list.bar().orElseThrow();
        require(
                list.moreAbove() && !list.moreBelow() && end.thumbBottom() == end.trackBottom(),
                "at the end only the up arrow is lit and the thumb ends at the track's bottom: " + end);
        require(
                list.barClicked(end.left() + 1, end.top()) && list.first() == 3,
                "a click on the up arrow moves one row back");
        require(!list.barClicked(end.right(), end.top()), "a click beside the bar is not the bar's");
        list.beginLayout();
        list.placeBar(10, 20, 120);
        ScrollList.Bar grabbed = list.bar().orElseThrow();
        int thumbY = grabbed.thumbTop() + 1;
        require(
                list.barClicked(grabbed.left() + 1, thumbY) && list.first() == 3,
                "a click on the thumb takes hold of it and moves nothing");
        require(
                list.barDragged(thumbY - grabbed.thumbTop() + grabbed.trackTop()) && list.first() == 0,
                "the thumb dragged to the track's top shows the first row, got " + list.first());
        list.barReleased();
        require(!list.barDragged(grabbed.trackBottom()), "a released thumb no longer drags");
    }
}
