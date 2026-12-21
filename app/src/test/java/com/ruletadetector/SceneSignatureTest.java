package com.ruletadetector;

import org.junit.Test;
import static org.junit.Assert.*;

public class SceneSignatureTest {
  @Test public void localizedWheelMotionDoesNotLookLikeCameraCut() {
    int[] before=new int[144],after=new int[144];
    for(int i=0;i<after.length;i++)after[i]=i<40?180:20;
    assertTrue(SceneSignature.distance(before,after)<42);
  }
  @Test public void globalCameraChangeIsDetected() {
    int[] before=new int[144],after=new int[144];
    java.util.Arrays.fill(after,100);
    assertTrue(SceneSignature.distance(before,after)>42);
  }
  @Test public void invalidSignaturesAreRejected() {
    assertEquals(Integer.MAX_VALUE,SceneSignature.distance(null,new int[4]));
    assertEquals(Integer.MAX_VALUE,SceneSignature.distance(new int[2],new int[3]));
  }
}
