package dev.recursivecraft.client;

final class MycelialCarpetPattern {
   static final int IVORY = 15725273;
   static final int GOLD = 14469262;
   static final int TIP = 14476973;

   static long hash(long x, long y, long z) {
      long h = x * 7146057691288625177L ^ y * -7046029254386353131L ^ z * -8857037895871152469L;
      h = (h ^ h >>> 30) * -4658895280553007687L;
      h = (h ^ h >>> 27) * -7723592293110705685L;
      return h ^ h >>> 31;
   }

   static double random(long x, long y, long z) {
      return (double)(hash(x, y, z) >>> 11) * 0x1.0p-53;
   }

   private static double smooth(double t) {
      return t * t * (3.0 - 2.0 * t);
   }

   private static double mix(double a, double b, double t) {
      return a + (b - a) * t;
   }

   static double noise(double x, double y, double z) {
      int ix = (int)Math.floor(x);
      int iy = (int)Math.floor(y);
      int iz = (int)Math.floor(z);
      double fx = smooth(x - (double)ix);
      double fy = smooth(y - (double)iy);
      double fz = smooth(z - (double)iz);
      return mix(
         mix(
            mix(random((long)ix, (long)iy, (long)iz), random((long)(ix + 1), (long)iy, (long)iz), fx),
            mix(random((long)ix, (long)(iy + 1), (long)iz), random((long)(ix + 1), (long)(iy + 1), (long)iz), fx),
            fy
         ),
         mix(
            mix(random((long)ix, (long)iy, (long)(iz + 1)), random((long)(ix + 1), (long)iy, (long)(iz + 1)), fx),
            mix(random((long)ix, (long)(iy + 1), (long)(iz + 1)), random((long)(ix + 1), (long)(iy + 1), (long)(iz + 1)), fx),
            fy
         ),
         fz
      );
   }

   static double cost(double x, double y, double z) {
      return 0.72 + 0.9 * noise(x * 2.7, y * 2.7, z * 2.7);
   }

   static int material(double u, double v, long plane, double x, double y, double z, double score) {
      return sample(u, v, plane, score < -0.65 ? 2 : (score < -0.24 ? 1 : 0));
   }

   static int accent(double u, double v, long plane) {
      return sample(u, v, plane, 3);
   }

   private static int sample(double u, double v, long plane, int stage) {
      int px = (int)Math.floor(u * 16.0);
      int py = (int)Math.floor(v * 16.0);
      int tx = Math.floorDiv(px, 32);
      int ty = Math.floorDiv(py, 32);
      int lx = Math.floorMod(px, 32);
      int ly = Math.floorMod(py, 32);
      long variation = hash((long)tx, (long)ty, plane);
      if ((variation & 1L) != 0L) {
         lx = 31 - lx;
      }

      if ((variation & 2L) != 0L) {
         int swap = lx;
         lx = ly;
         ly = swap;
      }

      return stage == 3 ? MycelialCarpetDesign.accent(lx, 31 - ly) : MycelialCarpetDesign.color(stage, lx, 31 - ly);
   }

   private MycelialCarpetPattern() {
   }
}
