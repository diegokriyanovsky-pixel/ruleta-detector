package com.ruletadetector;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Polar bright-object tracker for the ball lane. Experimental; requires real-table calibration. */
final class BallTracker {
  static final class Result {
    final double angle;
    final double confidence;
    final int pixels;
    Result(double a,double c,int n){angle=a;confidence=c;pixels=n;}
  }

  static Result detect(Bitmap b,Bitmap prior,double cx,double cy,double radius,double tolerance,double previous) {
    if(radius<=0||tolerance<3)return null;
    final int angles=360, radial=17;
    boolean[][] hit=new boolean[angles][radial];
    int[][] lum=new int[angles][radial];
    for(int a=0;a<angles;a++){
      if(!Double.isNaN(previous)){
        double d=Math.abs(Math.atan2(Math.sin(Math.toRadians(a)-previous),Math.cos(Math.toRadians(a)-previous)));
        if(d>Math.toRadians(70))continue;
      }
      double ar=Math.toRadians(a),co=Math.cos(ar),si=Math.sin(ar);
      for(int r=0;r<radial;r++){
        double rr=radius-tolerance+(2.0*tolerance*r/(radial-1));
        int x=(int)Math.round(cx+co*rr),y=(int)Math.round(cy+si*rr);
        if(x<0||y<0||x>=b.getWidth()||y>=b.getHeight())continue;
        int color=b.getPixel(x,y),red=Color.red(color),green=Color.green(color),blue=Color.blue(color);
        int bright=(red+green+blue)/3;
        int sat=Math.max(red,Math.max(green,blue))-Math.min(red,Math.min(green,blue));
        int motion=0;
        if(prior!=null&&prior.getWidth()==b.getWidth()&&prior.getHeight()==b.getHeight()){
          int old=prior.getPixel(x,y);
          motion=Math.abs(bright-(Color.red(old)+Color.green(old)+Color.blue(old))/3);
        }
        lum[a][r]=bright+Math.min(70,motion);
        hit[a][r]=bright>=145&&sat<=125&&motion>=10;
      }
    }
    boolean[][] seen=new boolean[angles][radial];
    double best=-1,bestAngle=Double.NaN,bestConfidence=0;int bestCount=0;
    int[] qa=new int[angles*radial],qr=new int[angles*radial];
    for(int a0=0;a0<angles;a0++)for(int r0=0;r0<radial;r0++){
      if(!hit[a0][r0]||seen[a0][r0])continue;
      int head=0,tail=0,count=0;double sx=0,sy=0,brightness=0;
      qa[tail]=a0;qr[tail++]=r0;seen[a0][r0]=true;
      while(head<tail){
        int a=qa[head],r=qr[head++];count++;double w=Math.max(1,lum[a][r]-135);
        sx+=Math.cos(Math.toRadians(a))*w;sy+=Math.sin(Math.toRadians(a))*w;brightness+=lum[a][r];
        for(int da=-1;da<=1;da++)for(int dr=-1;dr<=1;dr++){
          if(da==0&&dr==0)continue;int na=(a+da+angles)%angles,nr=r+dr;
          if(nr<0||nr>=radial||seen[na][nr]||!hit[na][nr])continue;
          seen[na][nr]=true;qa[tail]=na;qr[tail++]=nr;
        }
      }
      if(count<3||count>90)continue;
      double angle=Math.atan2(sy,sx);if(angle<0)angle+=2*Math.PI;
      if(!Double.isNaN(previous)){
        double delta=Math.abs(Math.atan2(Math.sin(angle-previous),Math.cos(angle-previous)));
        if(delta>Math.toRadians(70))continue;
      }
      double mean=brightness/count;
      double confidence=Math.min(1.0,(mean-145)/105.0)*Math.min(1.0,count/10.0);
      double score=confidence*Math.sqrt(count);
      if(score>best){best=score;bestAngle=angle;bestConfidence=confidence;bestCount=count;}
    }
    return bestAngle==bestAngle?new Result(bestAngle,bestConfidence,bestCount):null;
  }
  private BallTracker(){}
}
