package com.ruletadetector;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.media.Image;
import android.media.ImageReader;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;

public class MainActivity extends Activity {
    private static final int REQUEST_CAPTURE = 4102;
    private TextView status, details;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Handler handler;
    private int frames = 0;
    private long greenPixels = 0;
    private int screenW, screenH, density;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        handler = new Handler(Looper.getMainLooper());
        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 28, 24, 24);
        root.setBackgroundColor(Color.rgb(14, 20, 29));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("RULETA TRACKER");
        title.setTextColor(Color.WHITE);
        title.setTextSize(26);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView intro = new TextView(this);
        intro.setText("Prototipo de análisis visual en pantalla\nRuleta europea · seguimiento experimental");
        intro.setTextColor(Color.LTGRAY);
        intro.setTextSize(15);
        intro.setGravity(Gravity.CENTER);
        intro.setPadding(0, 12, 0, 24);
        root.addView(intro);

        Button start = new Button(this);
        start.setText("INICIAR CAPTURA DE PANTALLA");
        root.addView(start);
        start.setOnClickListener(v -> requestCapture());

        Button stop = new Button(this);
        stop.setText("DETENER CAPTURA");
        root.addView(stop);
        stop.setOnClickListener(v -> stopCapture());

        status = new TextView(this);
        status.setTextColor(Color.rgb(100, 230, 150));
        status.setTextSize(19);
        status.setPadding(0, 24, 0, 10);
        status.setText("Estado: esperando autorización");
        root.addView(status);

        details = new TextView(this);
        details.setTextColor(Color.WHITE);
        details.setTextSize(15);
        details.setText("Fotogramas analizados: 0\nSeñal verde: sin datos\n\nEsta versión comprueba la captura de pantalla y busca píxeles verdes. No calcula todavía RPM reales ni predice el bolsillo de caída.");
        root.addView(details);

        TextView warning = new TextView(this);
        warning.setTextColor(Color.LTGRAY);
        warning.setTextSize(13);
        warning.setPadding(0, 28, 0, 0);
        warning.setText("Usalo solo como herramienta experimental. La ruleta es aleatoria y ninguna estimación garantiza resultados. No realiza apuestas.");
        root.addView(warning);
        setContentView(scroll);
    }

    private void requestCapture() {
        MediaProjectionManager manager = (MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CAPTURE && resultCode == Activity.RESULT_OK && data != null) {
            try {
                DisplayMetrics metrics = new DisplayMetrics();
                WindowManager wm = (WindowManager)getSystemService(WINDOW_SERVICE);
                wm.getDefaultDisplay().getRealMetrics(metrics);
                screenW = metrics.widthPixels;
                screenH = metrics.heightPixels;
                density = metrics.densityDpi;
                reader = ImageReader.newInstance(screenW, screenH, android.graphics.PixelFormat.RGBA_8888, 2);
                projection = ((MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE)).getMediaProjection(resultCode, data);
                projection.registerCallback(new MediaProjection.Callback() {
                    @Override public void onStop() { runOnUiThread(() -> stopCapture()); }
                }, handler);
                display = projection.createVirtualDisplay("RuletaTracker", screenW, screenH, density,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);
                status.setText("Estado: captura activa");
                handler.post(analyzer);
            } catch (Exception e) {
                status.setText("Error al iniciar: " + e.getMessage());
            }
        } else {
            status.setText("Estado: permiso de captura cancelado");
        }
    }

    private final Runnable analyzer = new Runnable() {
        @Override public void run() {
            if (reader == null) return;
            Image image = null;
            try {
                image = reader.acquireLatestImage();
                if (image != null) {
                    Image.Plane plane = image.getPlanes()[0];
                    java.nio.ByteBuffer buffer = plane.getBuffer();
                    int pixelStride = plane.getPixelStride();
                    int rowStride = plane.getRowStride();
                    int rowPadding = rowStride - pixelStride * screenW;
                    Bitmap bitmap = Bitmap.createBitmap(screenW + rowPadding / pixelStride, screenH, Bitmap.Config.ARGB_8888);
                    bitmap.copyPixelsFromBuffer(buffer);
                    int step = 8;
                    long green = 0, sampled = 0;
                    for (int y = 0; y < screenH; y += step) {
                        for (int x = 0; x < screenW; x += step) {
                            int c = bitmap.getPixel(x, y);
                            int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
                            if (g > 90 && g > r * 1.35 && g > b * 1.20) green++;
                            sampled++;
                        }
                    }
                    bitmap.recycle();
                    frames++;
                    greenPixels = green;
                    final long gCount = green;
                    final long total = sampled;
                    runOnUiThread(() -> details.setText("Fotogramas analizados: " + frames +
                            "\nMuestra verde: " + gCount + " / " + total +
                            "\nPorcentaje verde: " + String.format(java.util.Locale.US, "%.2f", total == 0 ? 0 : 100.0*gCount/total) +
                            "%\n\nLa señal verde detecta color en toda la pantalla; todavía no identifica el cero de la rueda ni calcula RPM."));
                }
            } catch (Exception ignored) {
            } finally {
                if (image != null) image.close();
            }
            if (projection != null) handler.postDelayed(this, 120);
        }
    };

    private void stopCapture() {
        if (handler != null) handler.removeCallbacks(analyzer);
        if (display != null) { display.release(); display = null; }
        if (reader != null) { reader.close(); reader = null; }
        if (projection != null) { projection.stop(); projection = null; }
        if (status != null) status.setText("Estado: captura detenida");
    }

    @Override protected void onDestroy() {
        stopCapture();
        super.onDestroy();
    }
}
