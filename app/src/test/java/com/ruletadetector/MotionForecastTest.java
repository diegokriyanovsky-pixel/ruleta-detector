package com.ruletadetector;

import org.junit.Test;
import static org.junit.Assert.*;

public class MotionForecastTest {
  @Test public void slowingBallUsesExponentialDrag() {
    double d = MotionForecast.advanceDegrees(20, -4, 2);
    double tau = 5.0;
    double expected = 20 * 6 * tau * (1 - Math.exp(-2 / tau));
    assertEquals(expected, d, 1e-9);
    assertTrue(d < 20 * 6 * 2);
  }

  @Test public void constantSpeedHasLinearAdvance() {
    assertEquals(720.0, MotionForecast.advanceDegrees(20, 0, 6), 1e-9);
  }

  @Test public void relativeProjectionSubtractsRotorMotion() {
    double result = MotionForecast.projectRelativeDegrees(350, 10, 0, 5, 0, 1);
    assertEquals(20.0, result, 1e-9);
  }

  @Test public void invalidHorizonDoesNotMove() {
    assertEquals(0.0, MotionForecast.advanceDegrees(20, -2, -1), 0.0);
  }

  @Test public void negativeDirectionNormalizesCorrectly() {
    assertEquals(353.0, MotionForecast.projectRelativeDegrees(5, -2, 0, 0, 0, 1), 1e-9);
  }
}
