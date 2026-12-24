package dev.recursivecraft.content;

/** Tick-driven interpolation only; work state and completion events come from the server. */
public final class MachineWorkAnimation {
    public static final int STOPPED = 0, WAITING = 1, ACTIVE = 2;
    private final double maximumSpeed;
    private float previousDeployment, deployment, previousPulse, pulse;
    private double previousPhase, phase, speed;

    public MachineWorkAnimation(double maximumSpeed) {
        if (!Double.isFinite(maximumSpeed) || maximumSpeed <= 0) throw new IllegalArgumentException();
        this.maximumSpeed = maximumSpeed;
    }

    public static int mode(boolean enabled, boolean working) {
        return !enabled ? STOPPED : working ? ACTIVE : WAITING;
    }

    public void tick(int mode) {
        previousDeployment = deployment;
        previousPhase = phase;
        previousPulse = pulse;
        float target = mode == ACTIVE ? 1 : 0;
        deployment += Math.clamp(target - deployment, -1F / 30, 1F / 30);
        double targetSpeed = mode == ACTIVE ? maximumSpeed : 0;
        speed += Math.clamp(targetSpeed - speed, -maximumSpeed / 24, maximumSpeed / 24);
        phase += speed;
        pulse = Math.max(0, pulse - 1F / 12);
    }

    public void flash() { pulse = 1; }

    public float deployment(float partial) {
        float t = previousDeployment + (deployment - previousDeployment) * Math.clamp(partial, 0, 1);
        return t * t * (3 - 2 * t);
    }

    public double phase(float partial) {
        return previousPhase + (phase - previousPhase) * Math.clamp(partial, 0, 1);
    }

    public float pulse(float partial) {
        return previousPulse + (pulse - previousPulse) * Math.clamp(partial, 0, 1);
    }

    /** Positive Y retracts the original bit into its drive housing. */
    public float drillLift(float partial) {
        float open = deployment(partial);
        return .36F * (1 - open) + .035F * open * (float)Math.sin(Math.toRadians(phase(partial) * .35));
    }

    public float carriageX(float partial) {
        return .68F * deployment(partial) * (float)Math.sin(Math.toRadians(phase(partial)));
    }
}
