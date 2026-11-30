package com.endsight.zealots;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Which deaths your Death Bow arrows explain.
 *
 * A click is no use as the trigger here: both buttons fire, and under spam most clicks land
 * inside the bow's cooldown and fire nothing. The arrow itself is. Over a minute of play all
 * 68 arrows appeared exactly where the player had stood when firing, at full speed, so an
 * arrow that starts on your own trail while you hold the bow is yours, and it carries the
 * real line of flight with it.
 *
 * The same minute had /debug on, which prints a loot roll for each of your own kills, so it
 * could be told which of its 68 deaths were the player's. Two things held for all 57:
 * something stood within 0.9 of the arrow's path at about the moment it got there, and every
 * bounce kill landed with that hit, not after it - the whole ricochet is one server tick -
 * with no more than six blocks between one and the next. So a death counts when it is on the
 * path, or within a bounce of something that is.
 *
 * Something, not a kill: a zealot or bruiser that survives the hit still bounces the arrow.
 */
final class BowShots {

    /** The arrow's target, plus the eight its tooltip lets it bounce to. */
    private static final int KILLS = 9;
    /** How close to the path counts as hit; the worst measured was 0.91. */
    private static final double HIT = 1.25;
    /** An enderman's height: the arrow may meet it anywhere from the feet up. */
    private static final double TALL = 2.9;
    private static final double BOUNCE = 6.5;
    /**
     * How far a hit may be from when the path says it should come. Ping has no part in it: the
     * arrow and the death travel the same way, so this is only packets arriving in batches.
     * Measured from 180ms early to 70ms late.
     */
    private static final long SLACK_MS = 250;
    /** One ricochet's deaths; the widest measured was 23ms. */
    private static final long BURST_MS = 100;
    private static final long TRAIL_MS = 1_000;
    /** Off your trail by this much is still you: a lag spike moves you between two ticks. */
    private static final double TRAIL = 1.5;
    /** Arrows leave 0.2 below the eye. */
    private static final double BOW_HEIGHT = 1.42;
    private static final double MIN_SPEED = 2.0;
    private static final int FLIGHT_TICKS = 30;
    private static final int STEPS = 5;
    private static final long STEP_MS = 50 / STEPS;

    private record Stood(long at, Vec3 pos) {
    }

    private static final class Shot {
        final long at;
        final Vec3[] path = new Vec3[FLIGHT_TICKS * STEPS];
        final List<Vec3> hits = new ArrayList<>();
        long hitAt;
        int left = KILLS;

        Shot(long at, Vec3 from, Vec3 velocity) {
            this.at = at;
            Vec3 pos = from, v = velocity;
            for (int tick = 0, i = 0; tick < FLIGHT_TICKS; tick++) {
                for (int s = 0; s < STEPS; s++) path[i++] = pos.add(v.scale(s / (double) STEPS));
                pos = pos.add(v);
                v = v.scale(0.99).add(0, -0.05, 0);
            }
        }

        boolean open(long now) {
            return left > 0 && (hits.isEmpty() ? now - at <= FLIGHT_TICKS * 50L : now - hitAt <= BURST_MS);
        }

        /** How far this arrow passes from something with its feet there, around now; infinite if it is not there then. */
        double misses(Vec3 feet, long now) {
            double best = Double.POSITIVE_INFINITY;
            long first = now - at - SLACK_MS, last = now - at + SLACK_MS;
            for (int i = 0; i < path.length; i++) {
                long due = i * STEP_MS;
                if (due < first) continue;
                if (due > last) break;
                Vec3 p = path[i];
                double y = Math.max(feet.y, Math.min(feet.y + TALL, p.y));
                best = Math.min(best, p.distanceTo(new Vec3(feet.x, y, feet.z)));
            }
            return best;
        }

        void spend(Vec3 pos, long now) {
            if (hits.isEmpty()) hitAt = now;
            hits.add(pos);
            left--;
        }
    }

    private final Deque<Stood> trail = new ArrayDeque<>();
    private final List<Shot> shots = new ArrayList<>();

    /** Where you are, each tick you are holding the bow. */
    void stood(Vec3 pos, long now) {
        trail.addLast(new Stood(now, pos));
        forget(now);
    }

    /** An arrow has appeared. Whether it is yours is decided here. */
    void arrow(Vec3 pos, Vec3 velocity, long now) {
        forget(now);
        if (velocity.length() < MIN_SPEED) return;
        for (Stood s : trail) {
            Vec3 off = pos.subtract(s.pos.add(0, BOW_HEIGHT, 0));
            if (Math.abs(off.y) <= TRAIL && off.horizontalDistance() <= TRAIL) {
                shots.add(new Shot(now, pos, velocity));
                return;
            }
        }
    }

    boolean active(long now) {
        forget(now);
        return !shots.isEmpty();
    }

    /**
     * Did one of your arrows cause this death? {@code others} is where every other tracked mob
     * stands. It includes the ones dying in this same ricochet, because deaths do not arrive in
     * the order the arrow hit them: a bounce kill is often read before the target it bounced off.
     */
    boolean explains(Vec3 pos, List<Vec3> others, long now) {
        forget(now);
        Shot best = null;
        Vec3 bounced = null;
        double bestD = Double.POSITIVE_INFINITY;
        for (Shot s : shots) {
            double d = s.misses(pos, now);
            if (d <= HIT && d < bestD) {
                bestD = d;
                best = s;
            }
        }
        if (best == null) {
            for (Shot s : shots) {
                for (Vec3 hit : s.hits) {
                    double d = hit.distanceTo(pos);
                    if (d <= BOUNCE && d < bestD) {
                        bestD = d;
                        best = s;
                        bounced = null;
                    }
                }
                for (Vec3 other : others) {
                    double d = other.distanceTo(pos);
                    if (d > BOUNCE || d >= bestD || s.misses(other, now) > HIT) continue;
                    bestD = d;
                    best = s;
                    bounced = other;
                }
            }
        }
        if (best == null) return false;
        best.spend(pos, now);
        // What it bounced off is part of the chain too, but is not itself a kill.
        if (bounced != null) best.hits.add(bounced);
        return true;
    }

    void clear() {
        trail.clear();
        shots.clear();
    }

    private void forget(long now) {
        while (!trail.isEmpty() && now - trail.peekFirst().at > TRAIL_MS) trail.removeFirst();
        shots.removeIf(s -> !s.open(now));
    }
}
