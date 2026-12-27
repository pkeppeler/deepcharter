package io.github.pkeppeler.deepcharter.creature.undertow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Where the Undertow's body lies (#922): the points of its middle line, head first, each following the one before it
 * as a rope does. It has no entity and no blocks, and it passes through rock: nobody sees it but on sonar, and what it
 * does to a pod asks for open water of its own.
 */
final class UndertowBody {
    /** Rows it stays off the floor and the roof of its waters. */
    private static final int OFF_THE_ROCK = 3;
    /** Blocks between two of the coils it lays, and how far off the hull they lie. */
    private static final double COIL_RISE = 1.6;

    private static final double COIL_GAP = 1.5;
    /** Points of the body in one coil. */
    private static final int COIL_POINTS = 5;

    /** How far it winds to each side of its circle, as a share of it, and how often in one round. */
    private static final double WINDING = 0.13;

    private static final int WINDINGS = 5;
    /** Rows it rises and falls by as it goes round. */
    static final double SWELL = 3;
    /** Ways it looks from a pod for a place to lie. */
    private static final int BEARINGS = 16;

    private final UndertowTuning.Body tuning = UndertowTuning.DEFAULT.body();
    private final int low;
    private final int high;
    private final List<Vec3> points = new ArrayList<>();
    /** The middle of its circle, which goes after the crew. */
    private Vec3 centre;

    private double angle;
    private double radius;

    /** Lies in a circle round {@code centre}, between the rows {@code low} and {@code high}. */
    UndertowBody(Vec3 centre, double angle, int low, int high) {
        this.low = low + OFF_THE_ROCK;
        this.high = high - OFF_THE_ROCK;
        this.centre = centre;
        this.angle = angle;
        this.radius = tuning.circle();
        for (int i = 0; i < tuning.points(); i++) {
            points.add(onCircle(angle - i * tuning.spacing() / radius));
        }
    }

    /** Its middle line, head first. */
    List<Vec3> points() {
        return List.copyOf(points);
    }

    /** The points where it is thickest, without its head's tip and its tail: where it can have its mouth. */
    List<Vec3> thick() {
        return IntStream.range(0, points.size())
                .filter(i -> tuning.girthAt(i) >= tuning.girth() * 0.6)
                .mapToObj(points::get)
                .toList();
    }

    Vec3 centre() {
        return centre;
    }

    private Vec3 onCircle(double at) {
        // It rises and falls as it goes, so that two pings do not find it on one row, and it winds.
        double y = Mth.clamp(centre.y + SWELL * Math.sin(at * 2), low, high);
        double out = radius * (1 + WINDING * Math.sin(at * WINDINGS));
        return new Vec3(centre.x + out * Math.cos(at), y, centre.z + out * Math.sin(at));
    }

    /** Places all round {@code pod} where its circle would take it: between how far in and how far out it winds. */
    List<Vec3> placesRound(Vec3 pod) {
        double y = Mth.clamp(pod.y, low, high);
        List<Vec3> places = new ArrayList<>();
        for (double out : new double[] {tuning.circle(), tuning.circle() * (1 - WINDING)}) {
            for (int i = 0; i < BEARINGS; i++) {
                double at = 2 * Math.PI * i / BEARINGS;
                places.add(new Vec3(pod.x + out * Math.cos(at), y, pod.z + out * Math.sin(at)));
            }
        }
        return places;
    }

    /** One tick of its circle round {@code crew}: out of a coil, or after a throw, it swims back out to it. */
    void circle(Vec3 crew) {
        Vec3 off = crew.subtract(centre);
        double away = off.length();
        centre = away <= tuning.follow() ? crew : centre.add(off.scale(tuning.follow() / away));
        radius += Mth.clamp(tuning.circle() - radius, -tuning.closing(), tuning.closing());
        angle += tuning.speed() / Math.max(radius, tuning.spacing());
        lead(onCircle(angle));
    }

    /** Lies down: each point goes to where {@code lying} says that it comes to rest. */
    void lieDown(UnaryOperator<Vec3> lying) {
        points.replaceAll(lying);
    }

    /** Sinks one tick's way, through the floor. */
    void sink() {
        points.replaceAll(point -> point.add(0, -2 * tuning.speed(), 0));
    }

    /** Lies round {@code pod} in {@code coils} coils, its tail off the way it came. */
    void coil(AABB pod, int coils) {
        Vec3 middle = pod.getCenter();
        double around = pod.getXsize() / 2 + COIL_GAP;
        int laid = Math.min(coils * COIL_POINTS, points.size() - 1);
        for (int i = 0; i < laid; i++) {
            double turn = 2 * Math.PI * i / COIL_POINTS;
            points.set(
                    i,
                    new Vec3(
                            middle.x + around * Math.cos(turn),
                            pod.maxY - i * COIL_RISE / COIL_POINTS,
                            middle.z + around * Math.sin(turn)));
        }
        follow(laid);
        centre = middle;
        radius = around;
        angle = 0;
    }

    /** The head goes to {@code to}, and the rest is drawn after it. */
    private void lead(Vec3 to) {
        points.set(0, to);
        follow(1);
    }

    /** Draws each point from {@code first} on after the one before it. */
    private void follow(int first) {
        for (int i = first; i < points.size(); i++) {
            Vec3 before = points.get(i - 1);
            Vec3 off = points.get(i).subtract(before);
            double away = off.length();
            if (away > tuning.spacing()) {
                points.set(i, before.add(off.scale(tuning.spacing() / away)));
            }
        }
    }

    /** The point of its middle line nearest to {@code to}. */
    Vec3 nearest(Vec3 to) {
        return points.stream()
                .min(Comparator.comparingDouble(point -> point.distanceToSqr(to)))
                .orElseThrow();
    }

    /** Blocks between {@code box} and the nearest point of its middle line. */
    double distanceTo(AABB box) {
        return points.stream()
                .mapToDouble(point -> Math.sqrt(box.distanceToSqr(point)))
                .min()
                .orElseThrow();
    }
}
