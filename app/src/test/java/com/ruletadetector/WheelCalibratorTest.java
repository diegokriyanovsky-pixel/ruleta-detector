package com.ruletadetector;

import org.junit.Test;
import static org.junit.Assert.*;

public class WheelCalibratorTest {
  @Test public void findsEllipseCenterRadiusAndPerspectiveScale() {
    int w=320,h=320,cx=160,cy=132,rx=80,ry=52;
    int[] pixels=new int[w*h];
    java.util.Arrays.fill(pixels,0xFF202020);
    for(int y=0;y<h;y++)for(int x=0;x<w;x++){
      double q=Math.sqrt(((x-cx)*(double)(x-cx))/(rx*(double)rx)+
        ((y-cy)*(double)(y-cy))/(ry*(double)ry));
      if(Math.abs(q-1.0)<0.025)pixels[y*w+x]=0xFFE0E0E0;
    }
    WheelCalibrator.Geometry g=WheelCalibrator.detect(w,h,pixels);
    assertNotNull("synthetic roulette rim should be calibrated",g);
    assertTrue("center X: "+g.cx,Math.abs(g.cx-cx)<8);
    assertTrue("center Y: "+g.cy,Math.abs(g.cy-cy)<8);
    assertTrue("radius: "+g.rx,Math.abs(g.rx-rx)<10);
    assertTrue("ellipse scale: "+g.verticalScale,Math.abs(g.verticalScale-(double)ry/rx)<0.12);
  }

  @Test public void findsCloseUpWheelWithLowVerticalCenter() {
    int w=320,h=500,cx=160,cy=119,rx=128,ry=81;
    int[] pixels=new int[w*h];
    java.util.Arrays.fill(pixels,0xFF202020);
    for(int y=0;y<h;y++)for(int x=0;x<w;x++){
      double q=Math.sqrt(((x-cx)*(double)(x-cx))/(rx*(double)rx)+
        ((y-cy)*(double)(y-cy))/(ry*(double)ry));
      if(Math.abs(q-1.0)<0.018)pixels[y*w+x]=0xFFE0E0E0;
    }
    WheelCalibrator.Geometry g=WheelCalibrator.detect(w,h,pixels);
    assertNotNull("close-up wheel should calibrate when its center is above 32% of frame height",g);
    assertTrue(Math.abs(g.cx-cx)<10);
    assertTrue(Math.abs(g.cy-cy)<12);
    assertTrue(Math.abs(g.rx-rx)<12);
  }
}
