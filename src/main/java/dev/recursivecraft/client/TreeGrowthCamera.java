package dev.recursivecraft.client;

/** Fit small plans. Once cards reach their readable size, move the viewport, not the scale. */
final class TreeGrowthCamera {
    static final long MOVE_MILLIS = 320;
    // A 160x54 card stays at least 40x14 GUI pixels; keep the full card at every zoom.
    static final float READABLE = .25F;
    record Bounds(float left, float top, float right, float bottom) {
        float width() { return Math.max(1, right - left); }
        float height() { return Math.max(1, bottom - top); }
    }
    record Frame(float zoom, float panX, float panY) { }

    private Frame frame;
    private Frame origin, destination;
    private long movementStart, duration;
    private Frame goal;
    private Frame velocity;
    private long sampledAt;
    private float rate;
    private static final Frame STILL = new Frame(0, 0, 0);
    private int viewportWidth, viewportHeight;

    static Frame overview(Bounds bounds, int width, int height) {
        float zoom = Math.min(1F, Math.min(Math.max(1, width - 24) / bounds.width(),
                Math.max(1, height - 40) / bounds.height()));
        return new Frame(zoom, (bounds.left() + bounds.right()) * .5F * zoom - width * .5F,
                (bounds.top() + bounds.bottom()) * .5F * zoom - (height - 20) * .5F);
    }

    static int clampPan(int content, int viewport, int proposed) {
        return content <= viewport ? Math.round((content - viewport) / 2F) : Math.clamp(proposed, 0, content - viewport + 20);
    }

    Frame update(Bounds bounds, int width, int height, long now) {
        return update(bounds, new Bounds(bounds.left(), bounds.top(), bounds.left()+160, bounds.top()+54),
                width, height, now);
    }

    // At the floor, retain the previous view independently on each axis. Crossing
    // the edge buys some space ahead; merely changing the focus is not a pan.
    private static float followAxis(float lo, float hi, float start, float end, int size,
                                    float previous, float zoom) {
        lo *= READABLE;
        hi *= READABLE;
        start *= READABLE;
        end *= READABLE;
        float center = size * .5F;
        if (hi - lo <= size) {
            if (zoom == READABLE && lo >= previous && hi <= previous + size) return previous;
            return (lo + hi) * .5F - center;
        }
        float min = lo - 8, max = hi - size + 8;
        float pan = zoom > 0 ? (previous + center) * (READABLE / zoom) - center : min;
        pan = Math.clamp(pan, min, zoom == READABLE ? max + size * .25F : max);
        if (start >= pan && end <= pan + size) return pan;
        // Don't clamp a forward lead to the current tip: more columns may be due
        // in only 48 ms, before the camera has finished this move.
        return Math.clamp((start + end) * .5F - center, min, max + size * .25F);
    }

    private Frame target(Bounds full, Bounds focus, int width, int height) {
        Frame fit = overview(full, width, height);
        if (fit.zoom() >= READABLE) return fit;
        Frame prior = goal == null ? STILL : goal;
        float x = followAxis(full.left(), full.right(), focus.left(), focus.right(),
                width, prior.panX(), prior.zoom());
        float y = followAxis(full.top(), full.bottom(), focus.top(), focus.bottom(),
                Math.max(1, height-20), prior.panY(), prior.zoom());
        return new Frame(READABLE, x, y);
    }

    Frame update(Bounds full, Bounds focus, int width, int height, long now) {
        if (frame == null || viewportWidth != width || viewportHeight != height) {
            goal = null;
            startAt(target(full, focus, width, height), width, height);
            sampledAt = now;
            return frame;
        }
        // Sample the previous trajectory before accepting the newest growth front.
        // Retargeting preserves velocity instead of repeatedly restarting an ease-in.
        if (!frame.equals(goal)) track(Math.max(0, now - sampledAt));
        sampledAt = now;
        Frame next = target(full, focus, width, height);
        if (Math.abs(next.zoom()-goal.zoom()) >= .0005F || Math.abs(next.panX()-goal.panX()) >= 1.5F
                || Math.abs(next.panY()-goal.panY()) >= 1.5F) {
            goal = next;
            // A very distant jump gets a longer flight. Ordinary growth stays responsive.
            float screens = Math.max(Math.abs(goal.panX()-frame.panX()) / Math.max(1,width),
                    Math.abs(goal.panY()-frame.panY()) / Math.max(1,height));
            rate = .046F / (float)Math.sqrt(Math.clamp(screens, 1F, 9F));
        }
        return frame;
    }

    private void track(long elapsed) {
        if (elapsed == 0) return;
        float dz = frame.zoom() - goal.zoom();
        float dx = frame.panX() - goal.panX(), dy = frame.panY() - goal.panY();
        // Exact critically damped response in milliseconds, independent of frame rate.
        float decay = (float)Math.exp(-rate * elapsed);
        float z = velocity.zoom() + rate * dz;
        float x = velocity.panX() + rate * dx, y = velocity.panY() + rate * dy;
        velocity = new Frame((velocity.zoom()-rate*z*elapsed)*decay,
                (velocity.panX()-rate*x*elapsed)*decay, (velocity.panY()-rate*y*elapsed)*decay);
        float zoom = Math.clamp(goal.zoom()+(dz+z*elapsed)*decay, READABLE, 1F);
        float px = goal.panX()+(dx+x*elapsed)*decay, py = goal.panY()+(dy+y*elapsed)*decay;
        if (Math.abs(zoom-goal.zoom()) < .0001F && Math.abs(px-goal.panX()) < .1F
                && Math.abs(py-goal.panY()) < .1F) {
            frame = goal;
            velocity = STILL;
        } else frame = new Frame(zoom, px, py);
    }

    void startAt(Frame visible, int width, int height) {
        viewportWidth = width;
        viewportHeight = height;
        frame = goal = visible;
        velocity = STILL;
        origin = destination = null;
    }

    boolean travellingTo(Frame target) { return target.equals(destination); }

    void moveTo(Frame next, long now) {
        origin = frame;
        goal = next;
        destination = frame.equals(next) ? null : next;
        movementStart = now;
        // Longer routes get more travel time without holding up very deep trees indefinitely.
        double screens = Math.max(Math.abs(next.panX()-frame.panX()) / Math.max(1,viewportWidth),
                Math.abs(next.panY()-frame.panY()) / Math.max(1,viewportHeight));
        duration = MOVE_MILLIS + Math.min(880L, Math.round(240 * Math.log(Math.max(1, screens))));
    }

    Frame advance(long now) {
        if (destination == null) return frame;
        float t = Math.clamp((now-movementStart)/(float)duration,0,1);
        if (t >= 1) {
            frame = destination;
            destination = null;
            return frame;
        }
        float blend = t*t*(3-2*t);
        return frame = new Frame(origin.zoom()+(destination.zoom()-origin.zoom())*blend,
                origin.panX()+(destination.panX()-origin.panX())*blend,
                origin.panY()+(destination.panY()-origin.panY())*blend);
    }

    boolean moving() { return frame != null && !frame.equals(goal); }

    void reset() { frame = origin = destination = goal = null; }
}
