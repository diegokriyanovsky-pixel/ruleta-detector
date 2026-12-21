package com.ruletadetector;

import org.junit.Test;
import static org.junit.Assert.*;

public class BallTrackerTest {
  private static final int W=320,H=320;
  private int[] frameAt(double degrees,boolean stationaryReflection){
    int[] p=new int[W*H];
    java.util.Arrays.fill(p,0xFF303030);
    drawBall(p,degrees);
    if(stationaryReflection)drawBall(p,210);
    return p;
  }
  private void drawBall(int[] p,double degrees){
    double a=Math.toRadians(degrees);
    int cx=160+(int)Math.round(Math.cos(a)*105),cy=160+(int)Math.round(Math.sin(a)*105);
    for(int y=cy-5;y<=cy+5;y++)for(int x=cx-5;x<=cx+5;x++){
      if((x-cx)*(x-cx)+(y-cy)*(y-cy)<=25)p[y*W+x]=0xFFFFFFFF;
    }
  }

  @Test public void detectsBallOnPerspectiveEllipse() {
    int[] prior=new int[W*H],current=new int[W*H];
    java.util.Arrays.fill(prior,0xFF303030);
    java.util.Arrays.fill(current,0xFF303030);
    drawEllipseBall(prior,25);
    drawEllipseBall(current,45);
    BallTracker.Result result=BallTracker.detectPixels(current,prior,W,H,160,160,105,10,Double.NaN,0.68);
    assertNotNull("ball on a perspective ellipse should be detected",result);
    assertTrue("ellipse-normalized angle should be followed: "+Math.toDegrees(result.angle),
      Math.abs(Math.toDegrees(result.angle)-45)<7);
  }
  private void drawEllipseBall(int[] p,double degrees){
    double a=Math.toRadians(degrees);
    int x=160+(int)Math.round(Math.cos(a)*105),y=160+(int)Math.round(Math.sin(a)*105*0.68);
    for(int yy=y-5;yy<=y+5;yy++)for(int xx=x-5;xx<=x+5;xx++)
      if((xx-x)*(xx-x)+(yy-y)*(yy-y)<=25)p[yy*W+xx]=0xFFFFFFFF;
  }

  @Test public void followsMovingBrightObjectBetweenFrames(){
    int[] prior=frameAt(25,false),current=frameAt(45,false);
    BallTracker.Result result=BallTracker.detectPixels(current,prior,W,H,160,160,105,10,Double.NaN);
    assertNotNull("moving bright object should be detected",result);
    double degrees=Math.toDegrees(result.angle);
    assertTrue("detected angle should follow the moved object: "+degrees,Math.abs(degrees-45)<7);
    assertTrue(result.confidence>0);
    assertTrue(result.pixels>=3);
  }

  @Test public void detectsSmallBallAtLargeRadius(){
    int[] prior=new int[W*H],current=new int[W*H];
    java.util.Arrays.fill(prior,0xFF303030);
    java.util.Arrays.fill(current,0xFF303030);
    drawSmallBall(prior,35);
    drawSmallBall(current,45);
    BallTracker.Result result=BallTracker.detectPixels(current,prior,W,H,160,160,140,10,Double.NaN);
    assertNotNull("small moving ball should be detected at a larger radius",result);
    assertTrue("detected angle should be close to 45 degrees: "+Math.toDegrees(result.angle),
      Math.abs(Math.toDegrees(result.angle)-45)<5);
  }

  private void drawSmallBall(int[] p,double degrees){
    double a=Math.toRadians(degrees);
    int cx=160+(int)Math.round(Math.cos(a)*140),cy=160+(int)Math.round(Math.sin(a)*140);
    for(int y=cy-2;y<=cy+2;y++)for(int x=cx-2;x<=cx+2;x++)
      if((x-cx)*(x-cx)+(y-cy)*(y-cy)<=4)p[y*W+x]=0xFFFFFFFF;
  }


  @Test public void followsBallWhenItChangesRadialLane(){
    int[] prior=new int[W*H],current=new int[W*H];
    java.util.Arrays.fill(prior,0xFF303030);
    java.util.Arrays.fill(current,0xFF303030);
    drawBallAt(prior,25,100);
    drawBallAt(current,45,138);
    BallTracker.Result result=BallTracker.detectPixels(current,prior,W,H,160,160,119,40,Double.NaN);
    assertNotNull("ball should remain detectable while changing radial lane",result);
    assertTrue("angle should follow the ball: "+Math.toDegrees(result.angle),
      Math.abs(Math.toDegrees(result.angle)-45)<7);
  }

  private void drawBallAt(int[] p,double degrees,int radius){
    double a=Math.toRadians(degrees);
    int cx=160+(int)Math.round(Math.cos(a)*radius),cy=160+(int)Math.round(Math.sin(a)*radius);
    for(int y=cy-5;y<=cy+5;y++)for(int x=cx-5;x<=cx+5;x++)
      if((x-cx)*(x-cx)+(y-cy)*(y-cy)<=25)p[y*W+x]=0xFFFFFFFF;
  }

  @Test public void prefersCandidateNearPredictedAngularPosition(){
    int[] prior=new int[W*H],current=new int[W*H];
    java.util.Arrays.fill(prior,0xFF303030);
    java.util.Arrays.fill(current,0xFF303030);
    drawBall(prior,25);drawBall(current,45);
    drawBall(prior,55);drawBall(current,75);
    BallTracker.Result result=BallTracker.detectPixels(current,prior,W,H,160,160,105,10,
      Math.toRadians(25),1.0,Math.toRadians(45));
    assertNotNull(result);
    assertTrue("tracker should prefer the candidate on the predicted path: "+Math.toDegrees(result.angle),
      Math.abs(Math.toDegrees(result.angle)-45)<7);
  }

  @Test public void rejectsStationaryBrightReflection(){
    int[] prior=frameAt(210,true),current=frameAt(210,true);
    assertNull(BallTracker.detectPixels(current,prior,W,H,160,160,105,10,Double.NaN));
  }

  @Test public void respectsTrackingAngleGate(){
    int[] prior=frameAt(20,false),current=frameAt(160,false);
    assertNull(BallTracker.detectPixels(current,prior,W,H,160,160,105,10,Math.toRadians(0)));
  }

  @Test public void rejectsInvalidPixelBuffers(){
    assertNull(BallTracker.detectPixels(new int[4],new int[4],2,2,1,1,0,2,Double.NaN));
  }

  @Test public void acceptsCompactBallCandidates(){
    assertTrue(BallTracker.compactShape(5,4));
    assertTrue(BallTracker.compactShape(8,5));
    assertTrue(BallTracker.compactShape(3,3));
  }

  @Test public void rejectsRadialAndAngularStreaks(){
    assertFalse(BallTracker.compactShape(3,10));
    assertFalse(BallTracker.compactShape(12,2));
    assertFalse(BallTracker.compactShape(18,5));
  }

  @Test public void rejectsOversizedComponents(){
    assertFalse(BallTracker.compactShape(13,4));
    assertFalse(BallTracker.compactShape(4,11));
  }
}
