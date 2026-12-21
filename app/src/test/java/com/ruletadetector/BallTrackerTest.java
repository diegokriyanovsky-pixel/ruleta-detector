package com.ruletadetector;

import org.junit.Test;
import static org.junit.Assert.*;

public class BallTrackerTest {
  @Test public void acceptsCompactBallCandidates() {
    assertTrue(BallTracker.compactShape(5, 4));
    assertTrue(BallTracker.compactShape(8, 5));
    assertTrue(BallTracker.compactShape(3, 3));
  }

  @Test public void rejectsRadialAndAngularStreaks() {
    assertFalse(BallTracker.compactShape(3, 10));
    assertFalse(BallTracker.compactShape(12, 2));
    assertFalse(BallTracker.compactShape(18, 5));
  }

  @Test public void rejectsOversizedComponents() {
    assertFalse(BallTracker.compactShape(13, 4));
    assertFalse(BallTracker.compactShape(4, 11));
  }
}
