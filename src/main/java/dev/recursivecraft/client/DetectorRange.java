package dev.recursivecraft.client;

/** Spherical block range, including the boundary in every direction. */
public final class DetectorRange {
    private DetectorRange() { }
    public static boolean contains(int cx,int cy,int cz,int x,int y,int z,int radius) {
        long dx=(long)x-cx,dy=(long)y-cy,dz=(long)z-cz;
        return dx*dx+dy*dy+dz*dz <= (long)radius*radius;
    }
}
