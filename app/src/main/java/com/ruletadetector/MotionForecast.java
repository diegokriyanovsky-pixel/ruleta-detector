package com.ruletadetector;

/** Short-horizon angular projection using measured RPM and RPM/s. */
final class MotionForecast {
  private MotionForecast() {}

  static double advanceDegrees(double rpm, double accelerationRpmPerSecond, double seconds) {
    if (!finite(rpm) || !finite(accelerationRpmPerSecond) || !finite(seconds) || seconds <= 0) return 0;
    double a = clamp(accelerationRpmPerSecond, -120, 120);
    // For a slowing object, fit the local exponential law omega(t)=omega0*exp(-t/tau).
    if (Math.abs(rpm) > 0.05 && rpm * a < -1e-6) {
      double tau = clamp(-rpm / a, 0.25, 120.0);
      return rpm * 6.0 * tau * (1.0 - Math.exp(-seconds / tau));
    }
    // If the object is not slowing, retain a bounded local constant-acceleration model.
    return rpm * 6.0 * seconds + 0.5 * a * 6.0 * seconds * seconds;
  }

  static double projectRelativeDegrees(double relativeDegrees,
      double ballRpm, double ballAcceleration,
      double wheelRpm, double wheelAcceleration, double seconds) {
    if (!finite(relativeDegrees)) return Double.NaN;
    return normalize(relativeDegrees
        + advanceDegrees(ballRpm, ballAcceleration, seconds)
        - advanceDegrees(wheelRpm, wheelAcceleration, seconds));
  }

  private static double normalize(double angle) {
    angle %= 360.0;
    return angle < 0 ? angle + 360.0 : angle;
  }
  private static double clamp(double v, double lo, double hi) {
    return Math.max(lo, Math.min(hi, v));
  }
  private static boolean finite(double v) {
    return !Double.isNaN(v) && !Double.isInfinite(v);
  }
}
