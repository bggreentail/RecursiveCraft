package dev.recursivecraft.content;

/** Pure client-side interpolation. No world queries, particles, packets or saved item data. */
public final class SpawnerAnimation {
    public static final int STOPPED = 0;
    public static final int WAITING = 1;
    public static final int ACTIVE = 2;
    private float previousOpen;
    private float open;
    private double previousAngle;
    private double angle;
    private double speed;
    private float previousPulse;
    private float pulse;

    public void tick(int mode, boolean simulation) {
        previousOpen = open;
        previousAngle = angle;
        previousPulse = pulse;
        float targetOpen = mode == ACTIVE ? 1 : mode == WAITING ? 0.2F : 0;
        open += Math.clamp(targetOpen - open, -1F / 30, 1F / 30);
        double targetSpeed = mode == ACTIVE ? (simulation ? 2.5 : 1.8) : 0;
        speed += Math.clamp(targetSpeed - speed, -0.12, 0.12);
        // Keep an unwrapped phase so crossing 360 degrees cannot reverse interpolation.
        angle += speed;
        pulse = Math.max(0, pulse - 1F / 12);
    }

    public void flash() {
        pulse = 1;
    }

    public float openness(float partialTick) {
        float t = Math.clamp(partialTick, 0, 1);
        float value = previousOpen + (open - previousOpen) * t;
        return value * value * (3 - 2 * value);
    }

    public double angle(float partialTick) {
        return previousAngle + (angle - previousAngle) * Math.clamp(partialTick, 0, 1);
    }

    public float pulse(float partialTick) {
        return previousPulse + (pulse - previousPulse) * Math.clamp(partialTick, 0, 1);
    }
}
