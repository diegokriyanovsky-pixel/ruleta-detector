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
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.util.DisplayMetrics;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.Locale;

public class MainActivity extends Activity {
  private static final int REQ=4102;
  // European single-zero wheel order, clockwise as commonly viewed from above.
  private static final int[] EUROPEAN={0,32,15,19,4,21,2,25,17,34,6,27,13,36,11,30,8,23,10,5,24,16,33,1,20,14,31,9,22,18,29,7,28,12,35,3,26};
  private MediaProjection projection;
  private VirtualDisplay virtualDisplay;
  private ImageReader reader;
  private Handler handler;
  private int sw,sh,dpi,frames=0;
  private EditText cx,cy,rad,ballBand,wheelBand,zeroAngle,dropFactor;
  private TextView state,metrics;
  private WindowManager wm;
  private TextView hud;
  private WindowManager.LayoutParams hudParams;
  private long lastTime=0;
  private double lastBall=Double.NaN,lastWheel=Double.NaN;
  private double ballRpm=0,wheelRpm=0,ballAngle=Double.NaN,wheelAngle=Double.NaN;
  private double ballAccel=0;
  private boolean running=false,overlayVisible=false;
  private String latestReport="Esperando captura";

  @Override public void onCreate(Bundle b){super.onCreate(b);handler=new Handler(Looper.getMainLooper());ui();}
  private EditText field(LinearLayout p,String hint,String value){
    EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);e.setText(value);
    e.setTextColor(Color.WHITE);e.setHintTextColor(Color.GRAY);p.addView(e);return e;
  }
  private void ui(){
    ScrollView sc=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(22,24,22,24);root.setBackgroundColor(Color.rgb(12,18,27));sc.addView(root);
    TextView h=new TextView(this);h.setText("RULETA TRACKER · EXPERIMENTAL");h.setTextSize(23);h.setTextColor(Color.WHITE);h.setGravity(Gravity.CENTER);root.addView(h);
    TextView desc=new TextView(this);desc.setText("Ruleta europea · calibración visual. Abrí la mesa en pantalla completa y ajustá el centro y los anillos antes de iniciar.");desc.setTextColor(Color.LTGRAY);desc.setPadding(0,12,0,14);root.addView(desc);
    cx=field(root,"Centro X (% ancho)","50");cy=field(root,"Centro Y (% alto)","50");rad=field(root,"Radio exterior (% ancho)","35");
    ballBand=field(root,"Anillo de bola (% del radio)","94");wheelBand=field(root,"Anillo de rueda (% del radio)","78");
    zeroAngle=field(root,"Ángulo del bolsillo CERO (grados)","0");
    dropFactor=field(root,"Factor experimental de desaceleración (0,90 a 0,999)","0.985");
    Button calibrate=new Button(this);calibrate.setText("MOSTRAR AYUDA DE CALIBRACIÓN");root.addView(calibrate);
    calibrate.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Calibración").setMessage("1. Usá una mesa europea de un solo cero. 2. Ajustá centro X/Y al centro de la rueda. 3. Ajustá radio exterior hasta coincidir con la pista. 4. Configurá los anillos sobre la trayectoria visible de bola y marcadores de rueda. 5. Poné el ángulo del centro del bolsillo 0 respecto del eje horizontal. La imagen debe permanecer quieta y sin zoom. La detección visual todavía necesita validación en distintas mesas.").setPositiveButton("OK",null).show());
    Button go=new Button(this);go.setText("INICIAR CAPTURA EN VIVO");root.addView(go);go.setOnClickListener(v->requestCapture());
    Button stop=new Button(this);stop.setText("DETENER CAPTURA");root.addView(stop);stop.setOnClickListener(v->stopCapture());
    Button overlayButton=new Button(this);overlayButton.setText("ACTIVAR HUD FLOTANTE");root.addView(overlayButton);overlayButton.setOnClickListener(v->toggleOverlay());
    state=new TextView(this);state.setTextColor(Color.GREEN);state.setTextSize(18);state.setPadding(0,18,0,10);state.setText("Estado: detenido");root.addView(state);
    metrics=new TextView(this);metrics.setTextColor(Color.WHITE);metrics.setTextSize(15);root.addView(metrics);
    TextView note=new TextView(this);note.setTextColor(Color.LTGRAY);note.setPadding(0,20,0,0);note.setText("IMPORTANTE: los ángulos se extraen del máximo luminoso de cada anillo; no equivalen todavía a una detección certificada de la bola ni de cada bolsillo. El sector y el número son una extrapolación experimental, no una predicción fiable. No realiza apuestas.");root.addView(note);
    setContentView(sc);wm=(WindowManager)getSystemService(WINDOW_SERVICE);refresh("detenido");
  }
  private double val(EditText e,double d){try{return Double.parseDouble(e.getText().toString().trim().replace(',','.'));}catch(Exception ex){return d;}}
  private void requestCapture(){
    MediaProjectionManager m=(MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);
    startActivityForResult(m.createScreenCaptureIntent(),REQ);
  }
  @Override protected void onActivityResult(int r,int c,Intent data){
    super.onActivityResult(r,c,data);if(r!=REQ)return;
    if(c!=RESULT_OK||data==null){state.setText("Permiso cancelado");return;}
    try{
      DisplayMetrics dm=new DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(dm);sw=dm.widthPixels;sh=dm.heightPixels;dpi=dm.densityDpi;
      reader=ImageReader.newInstance(sw,sh,PixelFormat.RGBA_8888,3);
      projection=((MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE)).getMediaProjection(c,data);
      projection.registerCallback(new MediaProjection.Callback(){@Override public void onStop(){runOnUiThread(()->stopCapture());}},handler);
      virtualDisplay=projection.createVirtualDisplay("RuletaTracker",sw,sh,dpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,handler);
      running=true;lastTime=0;lastBall=Double.NaN;lastWheel=Double.NaN;ballRpm=0;wheelRpm=0;ballAccel=0;frames=0;
      state.setText("Captura activa");handler.post(loop);
    }catch(Exception ex){state.setText("Error de captura: "+ex.getMessage());}
  }
  private final Runnable loop=new Runnable(){public void run(){
    if(!running||reader==null)return;Image im=null;
    try{
      im=reader.acquireLatestImage();
      if(im!=null){
        Image.Plane pl=im.getPlanes()[0];ByteBuffer buf=pl.getBuffer();int stride=pl.getPixelStride(),row=pl.getRowStride();
        Bitmap bm=Bitmap.createBitmap(row/stride,sh,Bitmap.Config.ARGB_8888);bm.copyPixelsFromBuffer(buf);
        double x=sw*val(cx,50)/100.0,y=sh*val(cy,50)/100.0,R=sw*val(rad,35)/100.0;
        double ba=peak(bm,x,y,R*val(ballBand,94)/100.0,Math.max(2,R*0.018));
        double wa=peak(bm,x,y,R*val(wheelBand,78)/100.0,Math.max(2,R*0.025));
        long now=System.nanoTime();
        if(lastTime>0){double dt=(now-lastTime)/1e9;double old=ballRpm;
          ballRpm=updateRpm(lastBall,ba,dt,ballRpm);wheelRpm=updateRpm(lastWheel,wa,dt,wheelRpm);
          if(dt>0&&dt<1)ballAccel=0.75*ballAccel+0.25*((ballRpm-old)/dt);
        }
        lastBall=ba;lastWheel=wa;lastTime=now;ballAngle=ba;wheelAngle=wa;frames++;
        bm.recycle();
        final String out=buildReport();
        runOnUiThread(()->{metrics.setText(out);latestReport=out;updateHud(out);});
      }
    }catch(Exception ex){runOnUiThread(()->state.setText("Lectura: "+ex.getMessage()));}
    finally{if(im!=null)im.close();}
    if(running)handler.postDelayed(this,100);
  }};
  private String buildReport(){
    double zero=normalize(val(zeroAngle,0));
    double rel=Double.NaN;
    if(!Double.isNaN(ballAngle)&&!Double.isNaN(wheelAngle))rel=normalize(Math.toDegrees(ballAngle-wheelAngle)-zero);
    int pocket=-1;String number="Sin lectura";
    if(!Double.isNaN(rel)){int ix=((int)Math.round(rel/360.0*37))%37;pocket=EUROPEAN[ix];number=Integer.toString(pocket);}
    double factor=Math.max(0.90,Math.min(0.999,val(dropFactor,0.985)));
    // A deliberately rough short-horizon extrapolation; it is not a calibrated physical model.
    double projected=Double.NaN;
    if(!Double.isNaN(rel)&&Math.abs(ballRpm)>1){
      double predictedBall=ballRpm;double predictedWheel=wheelRpm;double angle=rel;
      for(int i=0;i<80;i++){
        predictedBall*=factor;predictedWheel*=0.9995;
        angle=normalize(angle+(predictedBall-predictedWheel)*6.0/60.0);
      }
      projected=angle;
    }
    String forecast="No disponible";
    if(!Double.isNaN(projected)){
      int ix=((int)Math.round(projected/360.0*37))%37;
      forecast=Integer.toString(EUROPEAN[ix])+" · sector estimado ±2 bolsillos";
    }
    return String.format(Locale.US,
      "Fotogramas: %d\nBola: %s | %.1f RPM\nRueda: %s | %.1f RPM\nVelocidad angular relativa: %.1f RPM\nÁngulo relativo al cero: %s\nBolsillo bajo la referencia angular: %s\nEstimación experimental de caída: %s\n\nCentro: %.0f%%, %.0f%% · Radio: %.0f%%",
      frames,angle(ballAngle),ballRpm,angle(wheelAngle),wheelRpm,ballRpm-wheelRpm,
      Double.isNaN(rel)?"sin lectura":String.format(Locale.US,"%.1f°",rel),number,forecast,
      val(cx,50),val(cy,50),val(rad,35));
  }
  private double normalize(double d){d%=360;if(d<0)d+=360;return d;}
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
      hud=new TextView(this);hud.setTextColor(Color.WHITE);hud.setTextSize(13);hud.setPadding(18,14,18,14);
      hud.setBackgroundColor(0xDD101820);hud.setText("RULETA TRACKER\n"+latestReport);
      int type=Build.VERSION.SDK_INT>=26?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY:WindowManager.LayoutParams.TYPE_PHONE;
      hudParams=new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,type,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
      hudParams.gravity=Gravity.TOP|Gravity.END;hudParams.x=12;hudParams.y=100;
      wm.addView(hud,hudParams);overlayVisible=true;
    }catch(Exception e){Toast.makeText(this,"No se pudo activar el HUD: "+e.getMessage(),Toast.LENGTH_LONG).show();}
  }
  private void updateHud(String report){if(overlayVisible&&hud!=null)hud.setText("RULETA TRACKER\n"+report);}
  private void removeHud(){try{if(hud!=null)wm.removeView(hud);}catch(Exception ignored){}hud=null;overlayVisible=false;}
  private void refresh(String s){state.setText("Estado: "+s);}
  private void stopCapture(){
    running=false;if(handler!=null)handler.removeCallbacks(loop);
    if(virtualDisplay!=null){virtualDisplay.release();virtualDisplay=null;}
    if(reader!=null){reader.close();reader=null;}
    if(projection!=null){projection.stop();projection=null;}
    if(state!=null)refresh("detenido");
  }
  @Override protected void onDestroy(){stopCapture();removeHud();super.onDestroy();}
}
