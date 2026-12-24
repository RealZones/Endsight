package com.endsight.ui;

/**
 * One float that chases a target, framerate-independent.
 *
 * Every hover fade, sliding knob and panel entrance in this package is one of
 * these. Kept deliberately tiny: the value is read during render, so it must cost
 * nothing and must never allocate.
 */
public final class Anim {

    private float value;
    private boolean seeded;
    private int motionEpoch = Starlight.motionEpoch();
    private long lastNs = System.nanoTime();

    /**
     * Starts wherever its first target is, so the first frame shows the state as it is.
     *
     * The menu is rebuilt on every open and a module's settings on every expand, and
     * these used to start at 0: every switch that was already on slid on again each
     * time, which reads as the click having turned them on. Found by opening the menu
     * with features enabled and watching the column of knobs travel.
     */
    public Anim() {
    }

    /** Starts at {@code initial}, for something that should visibly move on first show. */
    public Anim(float initial) {
        this.value = this.from = this.goal = initial;
        this.seeded = true;
    }

    /**
     * Step toward {@code target} and return the new value.
     *
     * Exact exponential decay, not {@code value += (target - value) * dt * speed}. That
     * Euler step is only right at high frame rates: at the 30 fps an unfocused game runs
     * at it moved about 30% further per second than at 240, so hovers felt different
     * depending on focus. It also makes the result independent of how often this is
     * called, so stepping it from a click handler as well as from render changes nothing.
     *
     * The delta is capped: alt-tabbing away for a minute would otherwise come back
     * with dt so large that everything snaps, losing the animation entirely on the
     * one frame a person is actually looking at.
     */
    public float to(float target, float speed) {
        if (!Starlight.motion || motionEpoch != Starlight.motionEpoch()) { set(target); return target; }
        long now = System.nanoTime();
        if (!seeded) {
            seeded = true;
            lastNs = now;
            value = target;
            return value;
        }
        float dt = Math.min((now - lastNs) / 1e9f, 0.1f);
        lastNs = now;
        value = target + (value - target) * (float) Math.exp(-dt * speed);
        if (Math.abs(target - value) < 0.001f) value = target;
        return value;
    }

    /**
     * Move to {@code target} over a fixed {@code ms}, strong ease-out, restarting from
     * wherever it is whenever the target changes.
     *
     * For things that travel a distance - the scroll, a module body opening - where
     * {@link #to}'s decay was the wrong shape. It covers the same fraction of any
     * distance per frame, so a 400-unit body spent its last third of a second creeping
     * the final few units into place, and the list read as lagging behind the click.
     * This starts faster and is simply done at {@code ms}.
     *
     * Two values given the same new target delta in the same moment stay in exact
     * proportion the whole way, which is what keeps the clicked row still in the browser.
     * Do not mix with {@link #to} on one instance.
     */
    public float glide(float target, float ms) {
        if (!Starlight.motion || motionEpoch != Starlight.motionEpoch()) { set(target); return target; }
        long now = System.nanoTime();
        if (!seeded) {
            seeded = true;
            value = from = goal = target;
            return value;
        }
        if (target == goal && value == goal) return value;
        if (target != goal) {
            from = value;
            goal = target;
            startNs = now;
        }
        float t = (now - startNs) / 1e6f / ms;
        value = t >= 1f ? goal : from + (goal - from) * outQuint(t);
        return value;
    }

    private static final long UNSEEN_NS = 250_000_000L;
    private long seenNs, flippedAt;

    /**
     * Keyboard actions paint their new state now, even halfway through a pointer toggle.
     *
     * Also notes when the switch flipped, for its sparks. Only a flip that happens on screen
     * counts: one changed on another page just shows its new state when it is next drawn,
     * or scrolling back to it would set it off.
     */
    public float switchValue(boolean enabled, boolean immediate) {
        float target = enabled ? 1f : 0f;
        long now = System.nanoTime();
        if (!seeded || now - seenNs > UNSEEN_NS) set(target);
        else if (target != goal) flippedAt = System.currentTimeMillis();
        seenNs = now;
        if (immediate) set(target);
        return immediate ? target : glide(target, Theme.SWITCH_MS);
    }

    /** How long ago {@link #switchValue} last saw a flip. */
    long flipAge() { return System.currentTimeMillis() - flippedAt; }
    boolean flippedOn() { return goal > .5f; }

    private float from, goal;
    private long startNs;

    public float value() {
        return value;
    }

    public void set(float v) {
        motionEpoch = Starlight.motionEpoch();
        value = from = goal = v;
        seeded = true;
    }

    /**
     * Strong ease-out for things with a fixed duration (toasts, alerts): fast off the
     * mark, long gentle landing. The start is the moment someone is watching, so it must
     * not be the slow part.
     */
    public static float outQuint(float t) {
        t = Math.max(0f, Math.min(1f, t));
        float u = 1f - t;
        return 1f - u * u * u * u * u;
    }

    /** The softer ease-out, for leaving: an exit should be quieter than the arrival. */
    public static float outCubic(float t) {
        t = Math.max(0f, Math.min(1f, t));
        float u = 1f - t;
        return 1f - u * u * u;
    }

    /** Ease-out that runs a few percent past 1 and settles back: a landing, kept small. */
    public static float outBack(float t) {
        t = Math.max(0f, Math.min(1f, t));
        float c = 1.2f, u = t - 1f;
        return 1f + (c + 1f) * u * u * u + c * u * u;
    }
}
