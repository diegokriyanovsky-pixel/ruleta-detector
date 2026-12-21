package com.ruletadetector;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaMetadataRetriever;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.view.WindowManager;
import android.util.DisplayMetrics;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.Locale;

public class MainActivity extends Activity {
  private static final int REQ=4102;
  private static final int REQ_VIDEO=4103;
  // European single-zero wheel order, clockwise as commonly viewed from above.
  private static final int[] EUROPEAN={0,32,15,19,4,21,2,25,17,34,6,27,13,36,11,30,8,23,10,5,24,16,33,1,20,14,31,9,22,18,29,7,28,12,35,3,26};
  private MediaProjection projection;
  private VirtualDisplay virtualDisplay;
  private ImageReader reader;
  private Handler handler;
  private int sw,sh,dpi,frames=0,captureWidth=0,captureHeight=0;
  private double calibratedCx=Double.NaN,calibratedCy=Double.NaN,calibratedRadius=Double.NaN,calibratedVerticalScale=0.68;
  private EditText cx,cy,rad,ballBand,wheelBand,zeroAngle,dropFactor;
  private TextView state,metrics,betClock;
  private CountDownTimer betTimer;
  private long betMillisRemaining=10000;
  private WindowManager wm;
  private TextView hud;
  private FrameLayout hudLayer;
  private LaserView laser;
  private WindowManager.LayoutParams hudParams;
  private long lastTime=0;
  private double lastBall=Double.NaN,lastWheel=Double.NaN;
  private double ballRpm=0,wheelRpm=0,ballAngle=Double.NaN,wheelAngle=Double.NaN;
  private double ballAccel=0,wheelAccel=0,ballConfidence=0;
  private boolean running=false,overlayVisible=false,trackingValid=false,betClockRunning=false;
  private String latestReport="Esperando captura";

  @Override public void onCreate(Bundle b){super.onCreate(b);handler=new Handler(Looper.getMainLooper());ui();registerCaptureReceiver();}
  private EditText field(LinearLayout p,String hint,String value){
    EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);e.setText(value);
    e.setTextColor(Color.WHITE);e.setHintTextColor(Color.GRAY);p.addView(e);return e;
  }
  private void ui(){
    ScrollView sc=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(22,24,22,24);root.setBackgroundColor(Color.rgb(12,18,27));sc.addView(root);
    TextView h=new TextView(this);h.setText("RULETA TRACKER · EXPERIMENTAL");h.setTextSize(23);h.setTextColor(Color.WHITE);h.setGravity(Gravity.CENTER);root.addView(h);
    TextView desc=new TextView(this);desc.setText("Prototipo experimental para Roulette 3 - Macao de Pragmatic Play. Valores iniciales ajustados a la toma ampliada de la rueda (centro X 50%, Y 36,5%, radio horizontal 24%, elipse vertical 0,68); si cambia el zoom o la cámara, hay que recalibrar.");desc.setTextColor(Color.LTGRAY);desc.setPadding(0,12,0,14);root.addView(desc);
    cx=field(root,"Centro X (% ancho)","50");cy=field(root,"Centro Y (% alto)","36.5");rad=field(root,"Radio horizontal (% ancho)","24");
    ballBand=field(root,"Anillo de bola (% del radio)","100");wheelBand=field(root,"Anillo de rueda (% del radio)","83");
    zeroAngle=field(root,"Ángulo del bolsillo CERO (grados)","0");
    dropFactor=field(root,"Factor experimental de desaceleración (0,90 a 0,999)","0.985");
    Button calibrate=new Button(this);calibrate.setText("MOSTRAR AYUDA DE CALIBRACIÓN");root.addView(calibrate);
    calibrate.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Calibración").setMessage("1. Usá una mesa europea de un solo cero. 2. Ajustá centro X/Y al centro geométrico de la rueda. 3. Ajustá radio exterior al radio horizontal de la pista. 4. Ajustá anillo de bola al carril donde se ve la bola (valor inicial 100%). 5. Ajustá anillo de rueda al recorrido del bolsillo verde (valor inicial 83%). 6. Configurá el ángulo del cero. Recalibrá cuando la transmisión cambie el zoom o el encuadre.").setPositiveButton("OK",null).show());
    Button go=new Button(this);go.setText("INICIAR CAPTURA EN VIVO");root.addView(go);go.setOnClickListener(v->requestCapture());
    Button video=new Button(this);video.setText("PROBAR CON UN VIDEO");root.addView(video);video.setOnClickListener(v->pickVideo());
    Button bet=new Button(this);bet.setText("INICIAR CONTADOR DE APUESTAS (10 S)");root.addView(bet);bet.setOnClickListener(v->startBetClock());
    betClock=new TextView(this);betClock.setTextColor(Color.YELLOW);betClock.setTextSize(22);betClock.setText("Apuestas: 10.0 s");root.addView(betClock);
    Button stop=new Button(this);stop.setText("DETENER CAPTURA");root.addView(stop);stop.setOnClickListener(v->stopCapture());
    Button overlayButton=new Button(this);overlayButton.setText("ACTIVAR HUD FLOTANTE");root.addView(overlayButton);overlayButton.setOnClickListener(v->toggleOverlay());
    state=new TextView(this);state.setTextColor(Color.GREEN);state.setTextSize(18);state.setPadding(0,18,0,10);state.setText("Estado: detenido");root.addView(state);
    metrics=new TextView(this);metrics.setTextColor(Color.WHITE);metrics.setTextSize(15);root.addView(metrics);
    TextView note=new TextView(this);note.setTextColor(Color.LTGRAY);note.setPadding(0,20,0,0);note.setText("IMPORTANTE: el marcador láser muestra el ángulo del máximo luminoso detectado, no una identificación confirmada de la bola. La estimación de caída no está validada y no debe usarse para apostar.");root.addView(note);
    setContentView(sc);wm=(WindowManager)getSystemService(WINDOW_SERVICE);refresh("detenido");
  }
  private double val(EditText e,double d){try{return Double.parseDouble(e.getText().toString().trim().replace(',','.'));}catch(Exception ex){return d;}}
  private void requestCapture(){
    MediaProjectionManager m=(MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);
    startActivityForResult(m.createScreenCaptureIntent(),REQ);
  }
  private final android.content.BroadcastReceiver captureReceiver=new android.content.BroadcastReceiver(){
    @Override public void onReceive(Context context,Intent intent){
      if(!CaptureService.ACTION_DATA.equals(intent.getAction()))return;
      frames=intent.getIntExtra("frames",frames);
      captureWidth=intent.getIntExtra("captureWidth",0);captureHeight=intent.getIntExtra("captureHeight",0);
      calibratedCx=intent.getDoubleExtra("centerX",Double.NaN);calibratedCy=intent.getDoubleExtra("centerY",Double.NaN);
      calibratedRadius=intent.getDoubleExtra("outerRadius",Double.NaN);calibratedVerticalScale=intent.getDoubleExtra("verticalScale",0.68);
      boolean serviceTracking=intent.getBooleanExtra("trackingValid",false);
      boolean sceneChanged=intent.getBooleanExtra("sceneChanged",false);
      boolean calibrationValid=intent.getBooleanExtra("calibrationValid",false);
      double ba=intent.getDoubleExtra("ballAngle",Double.NaN);
      double wa=intent.getDoubleExtra("wheelAngle",Double.NaN);
      ballAngle=finite(ba)?Math.toRadians(ba):Double.NaN;
      wheelAngle=finite(wa)?Math.toRadians(wa):Double.NaN;
      ballConfidence=intent.getDoubleExtra("ballConfidence",0);
      ballAccel=intent.getDoubleExtra("ballAccel",0);
      wheelAccel=intent.getDoubleExtra("wheelAccel",0);
      ballRpm=intent.getDoubleExtra("ballRpm",0);
      wheelRpm=intent.getDoubleExtra("wheelRpm",0);
      if(!finite(ballAccel))ballAccel=0;
      if(!finite(wheelAccel))wheelAccel=0;
      if(!finite(ballRpm))ballRpm=0;
      if(!finite(wheelRpm))wheelRpm=0;
      if(!finite(ballConfidence))ballConfidence=0;
      trackingValid=calibrationValid&&serviceTracking&&finite(ballAngle)&&finite(wheelAngle)&&ballConfidence>=0.20;
      String out=buildReport();if(sceneChanged)out="CAMBIO DE CÁMARA: recalibrando...\n"+out;metrics.setText(out);latestReport=out;updateHud(out);
    }
  };
  private void registerCaptureReceiver(){
    android.content.IntentFilter f=new android.content.IntentFilter(CaptureService.ACTION_DATA);
    if(Build.VERSION.SDK_INT>=33)registerReceiver(captureReceiver,f,Context.RECEIVER_NOT_EXPORTED);
    else registerReceiver(captureReceiver,f);
  }
  @Override protected void onActivityResult(int r,int c,Intent data){
    super.onActivityResult(r,c,data);if(r==REQ_VIDEO){if(c==RESULT_OK&&data!=null&&data.getData()!=null)analyzeVideo(data.getData());return;}
    if(r!=REQ)return;
    if(c!=RESULT_OK||data==null){state.setText("Permiso cancelado");return;}
    Intent svc=new Intent(this,CaptureService.class);svc.setAction(CaptureService.ACTION_START);
    svc.putExtra("resultCode",c);svc.putExtra("resultData",data);
    svc.putExtra("centerX",val(cx,50));svc.putExtra("centerY",val(cy,36.5));
    svc.putExtra("outerRadius",val(rad,24));svc.putExtra("ballBand",val(ballBand,100));svc.putExtra("wheelBand",val(wheelBand,83));
    try{
      if(Build.VERSION.SDK_INT>=26)startForegroundService(svc);else startService(svc);
      running=true;frames=0;trackingValid=false;ballAngle=Double.NaN;wheelAngle=Double.NaN;ballConfidence=0;ballRpm=0;wheelRpm=0;ballAccel=0;wheelAccel=0;lastBall=Double.NaN;lastWheel=Double.NaN;
      state.setText("Captura en servicio activo");
    }catch(Exception ex){state.setText("No se pudo iniciar captura: "+ex.getMessage());}
  }
  private String buildReport(){
    double zero=normalize(val(zeroAngle,0));
    double rel=Double.NaN;
    if(!Double.isNaN(ballAngle)&&!Double.isNaN(wheelAngle))rel=normalize(Math.toDegrees(ballAngle-wheelAngle)-zero);
    String number="Sin lectura";
    if(!Double.isNaN(rel)){
      int ix=((int)Math.round(rel/360.0*37))%37;
      number=Integer.toString(EUROPEAN[ix])+" (referencia angular, no bolsillo confirmado)";
    }
    String forecast="Sin datos suficientes";
    if(trackingValid&&betClockRunning&&finite(rel)&&finite(ballRpm)&&finite(wheelRpm)&&finite(ballAccel)&&finite(wheelAccel)&&betMillisRemaining>0){
      double t=betMillisRemaining/1000.0;
      // Project ball and rotor independently with an exponential-friction model.
      // This avoids the unphysical constant-acceleration extrapolation used before.
      double projected=normalize(rel
        +MotionForecast.advanceDegrees(ballRpm,ballAccel,t)
        -MotionForecast.advanceDegrees(wheelRpm,wheelAccel,t));
      if(finite(projected)){
        int pi=((int)Math.round(projected/360.0*37))%37;
        forecast="CENTRO: "+EUROPEAN[pi]+" | VECINOS: "+EUROPEAN[(pi+36)%37]+", "+EUROPEAN[(pi+35)%37]+" · "+EUROPEAN[(pi+1)%37]+", "+EUROPEAN[(pi+2)%37]+" (estimación angular experimental; no confirma el bolsillo de caída)";
      }
    }
    return String.format(Locale.US,
      "Fotogramas: %d\nBola: %s | %.1f RPM · %s\nDesaceleración bola: %.1f RPM/s\nCero verde: %s | %.1f RPM · %s\nDesaceleración rueda: %.1f RPM/s\nVelocidad angular relativa: %.1f RPM\nÁngulo relativo a referencia: %s\nReferencia de bolsillo: %s\nSeguimiento: %s | confianza visual: %.0f%%\nEstimación angular al cierre de apuestas: %s\n\nCentro: %.0f%%, %.0f%% · Radio: %.0f%%",
      frames,angle(ballAngle),ballRpm,direction(ballRpm),ballAccel,angle(wheelAngle),wheelRpm,direction(wheelRpm),wheelAccel,ballRpm-wheelRpm,
      Double.isNaN(rel)?"sin lectura":String.format(Locale.US,"%.1f°",rel),number,
      trackingValid?"objeto luminoso seguido (no confirmado como bola)":"sin seguimiento fiable",
      ballConfidence*100,forecast,val(cx,50),val(cy,28),val(rad,29));
  }

  private void pickVideo(){
    Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("video/*");
    try{startActivityForResult(i,REQ_VIDEO);}catch(Exception e){Toast.makeText(this,"No se pudo abrir el selector de videos",Toast.LENGTH_LONG).show();}
  }
  private void analyzeVideo(Uri uri){
    state.setText("Estado: analizando video...");
    new Thread(()->{
      MediaMetadataRetriever retriever=new MediaMetadataRetriever();
      Bitmap previous=null;
      int total=0,ballHits=0,wheelHits=0,sceneCuts=0,ballMisses=0,wheelMisses=0;
      double confidenceSum=0,lastBallVideo=Double.NaN,lastWheelVideo=Double.NaN;
      double ballVideoRpm=0,wheelVideoRpm=0;
      long lastBallUs=0,lastWheelUs=0,durationUs=0;
      try{
        retriever.setDataSource(this,uri);
        String dur=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
        durationUs=(dur==null?0:Long.parseLong(dur))*1000L;
        double ox=0,oy=0,outerRadius=0,ellipseScale=0.68;
        boolean geometryValid=false;
        int[] prevSig=null;
        for(long us=0;us<durationUs;us+=100000L){
          Bitmap frame=retriever.getFrameAtTime(us,MediaMetadataRetriever.OPTION_CLOSEST);
          if(frame==null)continue;
          total++;
          int[] sig=videoSignature(frame);
          boolean cut=prevSig!=null&&videoSignatureDistance(prevSig,sig)>42;
          prevSig=sig;
          if(cut){sceneCuts++;lastBallVideo=Double.NaN;lastWheelVideo=Double.NaN;lastBallUs=0;lastWheelUs=0;ballVideoRpm=0;wheelVideoRpm=0;}
          if(total==1||cut||(!geometryValid&&total%10==0)){
            WheelCalibrator.Geometry g=WheelCalibrator.detect(frame);
            geometryValid=g!=null;
            if(g!=null){ox=g.cx;oy=g.cy;outerRadius=g.rx;ellipseScale=g.verticalScale;}
          }
          if(!cut&&geometryValid){
            double ba=Double.NaN,wa=Double.NaN;
            double expectedBall=Double.NaN;
            if(lastBallUs>0&&!Double.isNaN(lastBallVideo)){
              double dt=(us-lastBallUs)/1e6;
              double projected=lastBallVideo+ballVideoRpm*6.0*Math.max(0,Math.min(0.25,dt))*Math.PI/180.0;
              expectedBall=Math.atan2(Math.sin(projected),Math.cos(projected));
            }
            BallTracker.Result br=BallTracker.detect(frame,previous,ox,oy,outerRadius*val(ballBand,100)/100.0,Math.max(6,outerRadius*.12),lastBallVideo,ellipseScale,expectedBall);
            if(br!=null){ba=br.angle;ballHits++;confidenceSum+=br.confidence;ballMisses=0;}
            else if(++ballMisses>=3){lastBallVideo=Double.NaN;lastBallUs=0;ballVideoRpm=0;}
            wa=videoGreenPeak(frame,ox,oy,outerRadius*val(wheelBand,83)/100.0,Math.max(3,outerRadius*.035),lastWheelVideo,ellipseScale);
            if(!Double.isNaN(wa)){wheelHits++;wheelMisses=0;}
            else if(++wheelMisses>=3){lastWheelVideo=Double.NaN;lastWheelUs=0;wheelVideoRpm=0;}
            if(!Double.isNaN(ba)){if(lastBallUs>0&&!Double.isNaN(lastBallVideo)){double dt=(us-lastBallUs)/1e6;ballVideoRpm=videoRpm(lastBallVideo,ba,dt,ballVideoRpm);}lastBallVideo=ba;lastBallUs=us;}
            if(!Double.isNaN(wa)){if(lastWheelUs>0&&!Double.isNaN(lastWheelVideo)){double dt=(us-lastWheelUs)/1e6;wheelVideoRpm=videoRpm(lastWheelVideo,wa,dt,wheelVideoRpm);}lastWheelVideo=wa;lastWheelUs=us;}
          }
          if(previous!=null)previous.recycle();
          previous=frame.copy(Bitmap.Config.ARGB_8888,false);
          frame.recycle();
        }
        final int frames=total,bh=ballHits,wh=wheelHits,cuts=sceneCuts;final long durationSeconds=durationUs/1000000L;
        final double avg=ballHits==0?0:confidenceSum/ballHits,brpm=ballVideoRpm,wrpm=wheelVideoRpm;
        runOnUiThread(()->{
          state.setText("Estado: análisis de video finalizado");
          String result=String.format(Locale.US,"PRUEBA DE VIDEO (%d s)\nFotogramas analizados: %d\nCambios de escena detectados: %d\nDetecciones candidatas de bola: %d (%.1f%% de frames)\nConfianza media del candidato: %.0f%%\nDetecciones verdes en anillo: %d (%.1f%%)\nRPM estimadas al final: bola %.1f | rueda %.1f\n\nIMPORTANTE: son detecciones heurísticas; los porcentajes no certifican que el objeto sea la bola ni que el verde sea el cero. Los cambios de plano invalidan la calibración fija. Revisá centro y radio para el tramo de video que quieras probar.",
            durationSeconds,frames,cuts,bh,frames==0?0:100.0*bh/frames,avg*100,wh,frames==0?0:100.0*wh/frames,brpm,wrpm);
          metrics.setText(result);latestReport=result;updateHud(result);
        });
      }catch(Exception e){runOnUiThread(()->state.setText("Error al analizar video: "+e.getMessage()));}
      finally{if(previous!=null)previous.recycle();try{retriever.release();}catch(Exception ignored){}}
    }).start();
  }
  private int[] videoSignature(Bitmap b){
    int[] s=new int[144];int k=0;
    for(int gy=0;gy<9;gy++)for(int gx=0;gx<16;gx++){
      int x=Math.min(b.getWidth()-1,gx*b.getWidth()/16),y=Math.min(b.getHeight()-1,gy*b.getHeight()/9);
      int color=b.getPixel(x,y);s[k++]=(Color.red(color)*3+Color.green(color)*6+Color.blue(color))/10;
    }return s;
  }
  private int videoSignatureDistance(int[] a,int[] b){long sum=0;for(int i=0;i<a.length;i++)sum+=Math.abs(a[i]-b[i]);return (int)(sum/a.length);}
  private double videoGreenPeak(Bitmap b,double ox,double oy,double radius,double tolerance,double previous,double verticalScale){
    if(radius<=0||tolerance<2)return Double.NaN;
    // Detect a compact green patch rather than averaging the entire ring.
    double[] score=new double[360];int[] hits=new int[360];
    for(int deg=0;deg<360;deg++){
      if(!Double.isNaN(previous)){
        double d=Math.abs(Math.atan2(Math.sin(Math.toRadians(deg)-previous),Math.cos(Math.toRadians(deg)-previous)));
        if(d>Math.toRadians(85))continue;
      }
      double a=Math.toRadians(deg),co=Math.cos(a),si=Math.sin(a);
      for(double rr=radius-tolerance;rr<=radius+tolerance;rr+=Math.max(1,tolerance/5)){
        int x=(int)Math.round(ox+co*rr),y=(int)Math.round(oy+si*rr*verticalScale);
        if(x<2||y<2||x>=b.getWidth()-2||y>=b.getHeight()-2)continue;
        int localBest=0;
        for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
          int c=b.getPixel(x+dx,y+dy),red=Color.red(c),green=Color.green(c),blue=Color.blue(c);
          int excess=green-Math.max(red,blue);
          if(green>=105&&excess>=28)localBest=Math.max(localBest,excess);
        }
        if(localBest>0){score[deg]+=localBest;hits[deg]++;}
      }
      if(hits[deg]>0)score[deg]/=hits[deg];
    }
    int best=-1;double bestScore=0;
    for(int deg=0;deg<360;deg++){
      int neighbors=0;double cluster=0;
      for(int d=-2;d<=2;d++){int a=(deg+d+360)%360;if(hits[a]>=2){neighbors++;cluster+=score[a];}}
      if(neighbors>=2&&hits[deg]>=2){
        double candidate=cluster/neighbors;
        if(candidate>bestScore){bestScore=candidate;best=deg;}
      }
    }
    return best<0||bestScore<32?Double.NaN:Math.toRadians(best);
  }
  private double videoRpm(double prev,double curr,double dt,double smooth){
    if(dt<=0)return smooth;double d=curr-prev;while(d>Math.PI)d-=2*Math.PI;while(d< -Math.PI)d+=2*Math.PI;
    // dt is supplied in seconds by the video timestamp delta.
    double rpm=d/dt*60/(2*Math.PI);if(Math.abs(rpm)>300)return smooth;return smooth==0?rpm:smooth*.65+rpm*.35;
  }

  private void startBetClock(){
    if(betTimer!=null)betTimer.cancel();
    betMillisRemaining=10000;betClockRunning=true;
    if(metrics!=null){latestReport=buildReport();metrics.setText(latestReport);updateHud(latestReport);}
    betTimer=new CountDownTimer(10000,100){
      @Override public void onTick(long millis){
        betMillisRemaining=millis;
        if(betClock!=null)betClock.setText(String.format(Locale.US,"Apuestas: %.1f s",millis/1000.0));
        if(metrics!=null){latestReport=buildReport();metrics.setText(latestReport);updateHud(latestReport);}
      }
      @Override public void onFinish(){
        betMillisRemaining=0;betClockRunning=false;
        if(betClock!=null)betClock.setText("APUESTAS CERRADAS");
        if(metrics!=null){latestReport=buildReport();metrics.setText(latestReport);updateHud(latestReport);}
      }
    }.start();
  }
  private String direction(double rpm){if(Double.isNaN(rpm)||Math.abs(rpm)<0.5)return "sin lectura";return rpm>0?"horario":"antihorario";}
  private boolean finite(double v){return !Double.isNaN(v)&&!Double.isInfinite(v);}
  private double normalize(double d){if(!finite(d))return Double.NaN;d%=360;if(d<0)d+=360;return d;}
  private String angle(double a){return Double.isNaN(a)?"sin objetivo estable":String.format(Locale.US,"%.1f°",normalize(Math.toDegrees(a)));}
  private double peak(Bitmap b,double ox,double oy,double radius,double tolerance){
    if(radius<=0||tolerance<=0)return Double.NaN;int best=-1;double bestScore=0;
    for(int deg=0;deg<360;deg+=2){double a=Math.toRadians(deg),score=0;int n=0;
      for(double rr=radius-tolerance;rr<=radius+tolerance;rr+=Math.max(1,tolerance/2)){
        int px=(int)Math.round(ox+Math.cos(a)*rr),py=(int)Math.round(oy+Math.sin(a)*rr);
        if(px<0||py<0||px>=sw||py>=sh||px>=b.getWidth())continue;
        int c=b.getPixel(px,py),red=Color.red(c),green=Color.green(c),blue=Color.blue(c);
        int bright=(red+green+blue)/3;
        int saturation=Math.max(red,Math.max(green,blue))-Math.min(red,Math.min(green,blue));
        score+=Math.max(0,bright-95)*(1.0-Math.min(1,saturation/255.0));n++;
      }
      if(n>0){score/=n;if(score>bestScore){bestScore=score;best=deg;}}
    }
    return best<0||bestScore<12?Double.NaN:Math.toRadians(best);
  }
  private double updateRpm(double prev,double curr,double dt,double smooth){
    if(Double.isNaN(prev)||Double.isNaN(curr)||dt<=0)return smooth;
    double d=curr-prev;while(d>Math.PI)d-=2*Math.PI;while(d< -Math.PI)d+=2*Math.PI;
    double rpm=d/dt*60/(2*Math.PI);if(Math.abs(rpm)>300)return smooth;
    return smooth==0?rpm:smooth*0.65+rpm*0.35;
  }
  private void toggleOverlay(){
    if(overlayVisible){removeHud();return;}
    if(Build.VERSION.SDK_INT>=23&&!Settings.canDrawOverlays(this)){
      Intent i=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()));
      startActivity(i);Toast.makeText(this,"Autorizá mostrar sobre otras apps y volvé para activar el HUD.",Toast.LENGTH_LONG).show();return;
    }
    try{
      hudLayer=new FrameLayout(this);
      laser=new LaserView(this);
      hudLayer.addView(laser,new FrameLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT));
      hud=new TextView(this);hud.setTextColor(Color.WHITE);hud.setTextSize(12);hud.setPadding(14,10,14,10);
      hud.setBackgroundColor(0xDD101820);hud.setText("RULETA TRACKER · EXPERIMENTAL\n"+latestReport);
      FrameLayout.LayoutParams panel=new FrameLayout.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,Gravity.TOP|Gravity.END);
      panel.setMargins(8,90,8,8);hudLayer.addView(hud,panel);
      int type=Build.VERSION.SDK_INT>=26?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY:WindowManager.LayoutParams.TYPE_PHONE;
      hudParams=new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT,type,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,PixelFormat.TRANSLUCENT);
      hudParams.gravity=Gravity.TOP|Gravity.START;
      wm.addView(hudLayer,hudParams);overlayVisible=true;laser.setTracking(ballAngle,wheelAngle,trackingValid);
    }catch(Exception e){Toast.makeText(this,"No se pudo activar el HUD: "+e.getMessage(),Toast.LENGTH_LONG).show();}
  }
  private void updateHud(String report){if(overlayVisible&&hud!=null){hud.setText("RULETA TRACKER\n"+report);if(laser!=null)laser.setTracking(ballAngle,wheelAngle,trackingValid);}}
  private void removeHud(){try{if(hudLayer!=null)wm.removeView(hudLayer);}catch(Exception ignored){}hud=null;laser=null;hudLayer=null;overlayVisible=false;}
  private class LaserView extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private double ball=Double.NaN,wheel=Double.NaN;private boolean valid=false;
    LaserView(Context c){super(c);setLayerType(View.LAYER_TYPE_SOFTWARE,null);}
    void setTracking(double b,double w,boolean v){ball=b;wheel=w;valid=v;invalidate();}
    @Override protected void onDraw(Canvas c){
      super.onDraw(c);
      double scaleX=captureWidth>0?(double)getWidth()/captureWidth:1.0;
      double scaleY=captureHeight>0?(double)getHeight()/captureHeight:1.0;
      double centerX=finite(calibratedCx)?calibratedCx*scaleX:getWidth()*val(cx,50)/100.0;
      double centerY=finite(calibratedCy)?calibratedCy*scaleY:getHeight()*val(cy,36.5)/100.0;
      double outerRadius=finite(calibratedRadius)?calibratedRadius*scaleX:getWidth()*val(rad,24)/100.0;
      double vertical=finite(calibratedVerticalScale)?calibratedVerticalScale:0.68;
      double ballRadius=outerRadius*val(ballBand,100)/100.0;
      double wheelRadius=outerRadius*val(wheelBand,83)/100.0;
      p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2f);p.setColor(0x66FFD54F);
      c.drawOval((float)(centerX-ballRadius),(float)(centerY-ballRadius*vertical*scaleY/scaleX),(float)(centerX+ballRadius),(float)(centerY+ballRadius*vertical*scaleY/scaleX),p);
      p.setColor(0x5580CBC4);p.setStrokeWidth(2f);
      c.drawOval((float)(centerX-wheelRadius),(float)(centerY-wheelRadius*0.68),(float)(centerX+wheelRadius),(float)(centerY+wheelRadius*0.68),p);
      if(!valid||Double.isNaN(ball))return;
      double bx=centerX+Math.cos(ball)*ballRadius,by=centerY+Math.sin(ball)*ballRadius*vertical*scaleY/scaleX;
      p.setColor(0xFFFFD54F);p.setStrokeWidth(3.5f);p.setStyle(Paint.Style.STROKE);
      c.drawLine((float)centerX,(float)centerY,(float)bx,(float)by,p);
      p.setColor(0xAAFFD54F);p.setStrokeWidth(5f);
      c.drawArc((float)(centerX-ballRadius),(float)(centerY-ballRadius*0.68),(float)(centerX+ballRadius),(float)(centerY+ballRadius*0.68),
        (float)Math.toDegrees(ball)-12f,24f,false,p);
      p.setStyle(Paint.Style.FILL);p.setColor(0xFFB9F6CA);p.setShadowLayer(18f,0,0,0xFF00E676);
      c.drawCircle((float)bx,(float)by,9f,p);p.clearShadowLayer();
      if(!Double.isNaN(wheel)){
        double wx=centerX+Math.cos(wheel)*wheelRadius,wy=centerY+Math.sin(wheel)*wheelRadius*vertical*scaleY/scaleX;
        p.setColor(0xFF00E676);p.setStyle(Paint.Style.FILL);p.setShadowLayer(14f,0,0,0xFF00E676);
        c.drawCircle((float)wx,(float)wy,7f,p);p.clearShadowLayer();
      }
    }
  }
  private void refresh(String s){state.setText("Estado: "+s);}
  private void stopCapture(){
    running=false;
    try{Intent svc=new Intent(this,CaptureService.class);svc.setAction(CaptureService.ACTION_STOP);startService(svc);}catch(Exception ignored){}
    if(state!=null)refresh("detenido");
  }
  @Override protected void onDestroy(){if(betTimer!=null)betTimer.cancel();stopCapture();removeHud();try{unregisterReceiver(captureReceiver);}catch(Exception ignored){}super.onDestroy();}
}
