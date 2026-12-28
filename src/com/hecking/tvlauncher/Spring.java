package com.hecking.tvlauncher;

import android.animation.ValueAnimator;
import android.view.Choreographer;

/**
 * A number that follows its target like something with a little weight. A new target bends the motion it
 * already has instead of starting over, so holding a direction down feels like one long glide.
 * It never overshoots, and costs nothing once it has arrived.
 */
final class Spring implements Choreographer.FrameCallback {

    interface Out { void set(float v); }

    private final float speed, near;
    private final Out out;
    private float at, velocity, target;
    private boolean running;
    private long last;

    /** speed: 18 arrives in about a third of a second. near: how close counts as there. */
    Spring(float speed, float near, Out out) {
        this.speed = speed;
        this.near = near;
        this.out = out;
    }

    float at() { return at; }
    float target() { return target; }
    boolean running() { return running; }

    /** Goes there at once. */
    void snap(float v) {
        stop();
        at = target = v;
        out.set(v);
    }

    /** Stays where it is. */
    void stop() {
        if (running) Choreographer.getInstance().removeFrameCallback(this);
        running = false;
        velocity = 0;
    }

    void to(float v) {
        if (!ValueAnimator.areAnimatorsEnabled()) { // animations are switched off in the TV's settings
            snap(v);
            return;
        }
        target = v;
        if (running || at == v) return;
        running = true;
        last = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    public void doFrame(long now) {
        if (!running) return;
        float dt = last == 0 ? 1 / 60f : Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        float off = at - target, push = (velocity + speed * off) * dt, fade = (float) Math.exp(-speed * dt);
        at = target + (off + push) * fade;
        velocity = (velocity - speed * push) * fade;
        if (Math.abs(at - target) < near && Math.abs(velocity) < near * 20) {
            snap(target);
            return;
        }
        Choreographer.getInstance().postFrameCallback(this);
        out.set(at);
    }
}
