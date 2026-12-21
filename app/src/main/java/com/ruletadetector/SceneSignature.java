package com.ruletadetector;

import java.util.Arrays;

/** Shared robust scene-change metric for live capture and offline video analysis. */
final class SceneSignature {
  static int distance(int[] before,int[] after) {
    if(before==null||after==null||before.length==0||before.length!=after.length)return Integer.MAX_VALUE;
    int[] differences=new int[before.length];
    for(int i=0;i<before.length;i++)differences[i]=Math.abs(before[i]-after[i]);
    Arrays.sort(differences);
    // Ignore localized motion (ball, wheel, dealer hands); a cut or zoom changes
    // most of the frame and therefore raises this upper-percentile difference.
    return differences[Math.min(differences.length-1,(int)(differences.length*0.80))];
  }
  private SceneSignature(){}
}
