package com.espartano.lab;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class LabService extends Service {

    static final String CH = "lab";
    static final String STOP = "STOP";
    static final String[] MODOS = {
            "Preto e branco", "Feio", "Feio extremo", "P&B feio (1 bit)"};
    static final float[] CAMADA_ALPHA = {0.79f, 1.0f, 0.0f};
    static final String[] CAMADA_NOME = {"ligada (79%)", "opaca (100%)", "desligada"};

    WindowManager wm;
    NotificationManager nm;
    SharedPreferences cfg, orig;
    final Handler h = new Handler(Looper.getMainLooper());

    MediaProjection projection;
    MediaProjection.Callback projCb;
    VirtualDisplay vd;
    int vw, vh, vdpi;

    GLSurfaceView glView;
    FilterRenderer renderer;
    WindowManager.LayoutParams glLp;

    LinearLayout box, panel;
    WindowManager.LayoutParams boxLp;
    Button bModo, bCamada;

    int modo = 0;
    int camada = 0;
    String gamePkg = "";
    boolean started = false;

    final Runnable cleaner = new Runnable() {
        @Override
        public void run() {
            limpar(false);
            h.postDelayed(this, 30000);
        }
    };

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        nm = getSystemService(NotificationManager.class);
        cfg = getSharedPreferences("cfg", MODE_PRIVATE);
        orig = getSharedPreferences("orig", MODE_PRIVATE);
    }

    @Override
    public int onStartCommand(Intent in, int flags, int startId) {
        if (in != null && STOP.equals(in.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notif(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(1, notif());
        }
        if (started) return START_NOT_STICKY;
        started = true;

        Intent data = in == null ? null : in.getParcelableExtra("data");
        int code = in == null ? 0 : in.getIntExtra("code", 0);
        if (data == null || !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Sem permissao de captura ou de sobreposicao", Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }

        modo = cfg.getInt("modo", 0);
        gamePkg = cfg.getString("game", "");

        DisplayMetrics dm = new DisplayMetrics();
        Display d = ((DisplayManager) getSystemService(Context.DISPLAY_SERVICE))
                .getDisplay(Display.DEFAULT_DISPLAY);
        d.getRealMetrics(dm);
        vw = dm.widthPixels;
        vh = dm.heightPixels;
        vdpi = dm.densityDpi;

        try {
            MediaProjectionManager mpm =
                    (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            projection = mpm.getMediaProjection(code, data);
            projCb = new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    h.post(() -> stopSelf());
                }

                @Override
                public void onCapturedContentResize(int w, int hh) {
                    h.post(() -> redimensionar(w, hh));
                }
            };
            projection.registerCallback(projCb, h);
        } catch (Exception e) {
            Toast.makeText(this, "Falha ao iniciar captura: " + e.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }

        aplicarSistema();
        montarFiltro();
        montarBolinha();
        if (cfg.getBoolean("clean", true)) h.post(cleaner);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        rm(box);
        rm(glView);
        if (projection != null) {
            try {
                if (projCb != null) projection.unregisterCallback(projCb);
            } catch (Exception ignored) {
            }
        }
        if (vd != null) {
            try {
                vd.release();
            } catch (Exception ignored) {
            }
            vd = null;
        }
        if (projection != null) {
            try {
                projection.stop();
            } catch (Exception ignored) {
            }
            projection = null;
        }
        if (renderer != null) renderer.release();
        restaurarSistema();
        super.onDestroy();
    }

    void montarFiltro() {
        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setEGLConfigChooser(8, 8, 8, 8, 0, 0);
        glView.setZOrderOnTop(true);
        glView.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        glView.setPreserveEGLContextOnPause(true);

        renderer = new FilterRenderer(glView, this::surfacePronta);
        renderer.mode = modo;
        renderer.bufW = vw;
        renderer.bufH = vh;
        glView.setRenderer(renderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);

        glLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        glLp.gravity = Gravity.TOP | Gravity.START;
        glLp.alpha = CAMADA_ALPHA[camada];
        if (Build.VERSION.SDK_INT >= 28) {
            glLp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        wm.addView(glView, glLp);
    }

    void surfacePronta(Surface s) {
        if (projection == null) return;
        try {
            if (vd == null) {
                vd = projection.createVirtualDisplay("espartano", vw, vh, vdpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, s, null, null);
            } else {
                vd.setSurface(s);
            }
        } catch (Exception e) {
            Toast.makeText(this, "Falha na captura: " + e.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }

    void redimensionar(int w, int hh) {
        if (w <= 0 || hh <= 0 || renderer == null) return;
        vw = w;
        vh = hh;
        renderer.setBuffer(w, hh);
        if (vd != null) {
            try {
                vd.resize(w, hh, vdpi);
            } catch (Exception ignored) {
            }
        }
    }

    void aplicarSistema() {
        try {
            if (cfg.getBoolean("dnd", true) && nm.isNotificationPolicyAccessGranted()) {
                if (!orig.contains("o_filter")) {
                    orig.edit().putInt("o_filter", nm.getCurrentInterruptionFilter()).apply();
                }
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
            }
        } catch (Exception ignored) {
        }
        try {
            if (cfg.getBoolean("bright", false) && Settings.System.canWrite(this)) {
                ContentResolver cr = getContentResolver();
                if (!orig.contains("o_bmode")) {
                    try {
                        orig.edit()
                                .putInt("o_bmode", Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE))
                                .putInt("o_bval", Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
                                .apply();
                    } catch (Settings.SettingNotFoundException ignored) {
                    }
                }
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 90);
            }
        } catch (Exception ignored) {
        }
    }

    void restaurarSistema() {
        try {
            if (orig.contains("o_filter") && nm.isNotificationPolicyAccessGranted()) {
                nm.setInterruptionFilter(orig.getInt("o_filter", NotificationManager.INTERRUPTION_FILTER_ALL));
            }
        } catch (Exception ignored) {
        }
        try {
            if (orig.contains("o_bmode") && Settings.System.canWrite(this)) {
                ContentResolver cr = getContentResolver();
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, orig.getInt("o_bval", 128));
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, orig.getInt("o_bmode", 1));
            }
        } catch (Exception ignored) {
        }
        orig.edit().clear().apply();
    }

    void limpar(boolean toast) {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        String home = MainActivity.homePkg(this);
        int n = 0;
        for (String[] a : MainActivity.listApps(this)) {
            if (a[1].equals(gamePkg) || a[1].equals(home)) continue;
            am.killBackgroundProcesses(a[1]);
            n++;
        }
        if (toast) Toast.makeText(this, "Pedi para fechar " + n + " apps", Toast.LENGTH_SHORT).show();
    }

    Notification notif() {
        nm.createNotificationChannel(
                new NotificationChannel(CH, "Render Lab", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(
                this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(
                this, 1, new Intent(this, LabService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Action a = new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "Parar", stop).build();
        return new Notification.Builder(this, CH)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Render Lab ativo")
                .setContentText("Use a bolinha sobre o jogo. Toque aqui para abrir o app.")
                .setContentIntent(open)
                .addAction(a)
                .setOngoing(true)
                .build();
    }

    void montarBolinha() {
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView bubble = new TextView(this);
        bubble.setText("⚡");
        bubble.setTextSize(22);
        bubble.setTextColor(Color.WHITE);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(Color.argb(200, 30, 136, 229));
        bubble.setBackground(gd);
        box.addView(bubble, new LinearLayout.LayoutParams(dp(48), dp(48)));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.argb(225, 16, 20, 24));
        panel.setPadding(dp(8), dp(8), dp(8), dp(8));
        panel.setVisibility(View.GONE);

        bModo = pbtn("Render: " + MODOS[modo], v -> {
            modo = (modo + 1) % MODOS.length;
            renderer.mode = modo;
            glView.requestRender();
            cfg.edit().putInt("modo", modo).apply();
            bModo.setText("Render: " + MODOS[modo]);
        });
        bCamada = pbtn("Camada: " + CAMADA_NOME[camada], v -> {
            camada = (camada + 1) % CAMADA_ALPHA.length;
            glLp.alpha = CAMADA_ALPHA[camada];
            try {
                wm.updateViewLayout(glView, glLp);
            } catch (Exception ignored) {
            }
            bCamada.setText("Camada: " + CAMADA_NOME[camada]);
        });
        panel.addView(bModo);
        panel.addView(bCamada);
        panel.addView(pbtn("Limpar RAM agora", v -> limpar(true)));
        panel.addView(pbtn("Fechar Render Lab", v -> stopSelf()));
        box.addView(panel);

        boxLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        boxLp.gravity = Gravity.TOP | Gravity.START;
        boxLp.x = dp(8);
        boxLp.y = dp(120);

        bubble.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy;
            float tx, ty;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = boxLp.x;
                        sy = boxLp.y;
                        tx = e.getRawX();
                        ty = e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - tx);
                        int dy = (int) (e.getRawY() - ty);
                        if (Math.abs(dx) > 10 || Math.abs(dy) > 10) moved = true;
                        if (moved) {
                            boxLp.x = sx + dx;
                            boxLp.y = sy + dy;
                            wm.updateViewLayout(box, boxLp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            panel.setVisibility(panel.getVisibility() == View.GONE ? View.VISIBLE : View.GONE);
                            wm.updateViewLayout(box, boxLp);
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        wm.addView(box, boxLp);
    }

    void rm(View v) {
        if (v == null) return;
        try {
            wm.removeView(v);
        } catch (Exception ignored) {
        }
    }

    Button pbtn(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(12);
        b.setOnClickListener(l);
        return b;
    }

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
