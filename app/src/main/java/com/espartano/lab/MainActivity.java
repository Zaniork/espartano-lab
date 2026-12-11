package com.espartano.lab;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MainActivity extends Activity {

    static final String SELF = "com.espartano.lab";
    static final int REQ = 77;

    final List<String[]> apps = new ArrayList<>();
    Button bOverlay, bDnd, bWrite;
    RadioGroup modos;
    CheckBox cbDnd, cbBright, cbClean;
    Spinner game;
    SharedPreferences cfg;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        cfg = getSharedPreferences("cfg", MODE_PRIVATE);
        apps.addAll(listApps(this));

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }

        int p = dp(16);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#101418"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(p, dp(40), p, p);
        sv.addView(root);

        root.addView(text("Espartano Render Lab", 26, true));
        root.addView(text("Mostra o seu jogo redesenhado por uma camada que fica por cima "
                + "da tela. O toque passa direto para o jogo.", 14, false));
        boolean novo = Build.VERSION.SDK_INT >= 34;
        root.addView(text("Seu Android: " + Build.VERSION.RELEASE
                + (novo ? " (compativel)" : " (precisa do Android 14 ou mais novo; aqui a camada "
                + "vai se capturar a si mesma e funciona mal)"), 13, false));

        root.addView(text("Permissoes", 16, true));
        bOverlay = button("");
        bOverlay.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        root.addView(bOverlay);
        bDnd = button("");
        bDnd.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)));
        root.addView(bDnd);
        bWrite = button("");
        bWrite.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))));
        root.addView(bWrite);

        root.addView(text("Tipo de render", 16, true));
        modos = new RadioGroup(this);
        for (int i = 0; i < LabService.MODOS.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(2000 + i);
            r.setText(LabService.MODOS[i]);
            r.setTextColor(Color.WHITE);
            modos.addView(r);
        }
        modos.check(2000 + Math.min(cfg.getInt("modo", 0), LabService.MODOS.length - 1));
        root.addView(modos);

        root.addView(text("Jogo para trazer pra frente", 16, true));
        game = new Spinner(this);
        List<String> shown = new ArrayList<>();
        shown.add("(nenhum, eu abro depois)");
        for (String[] a : apps) shown.add(a[0]);
        ArrayAdapter<String> ad = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, shown);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        game.setAdapter(ad);
        root.addView(game);

        root.addView(text("Extras (opcionais)", 16, true));
        cbDnd = check("Nao Perturbe durante o jogo", cfg.getBoolean("dnd", true));
        cbBright = check("Brilho em 35%", cfg.getBoolean("bright", false));
        cbClean = check("Fechar apps em segundo plano a cada 30s", cfg.getBoolean("clean", true));
        root.addView(cbDnd);
        root.addView(cbBright);
        root.addView(cbClean);

        root.addView(text("Como usar", 16, true));
        root.addView(text("1) Abra o jogo e volte para este app pelos recentes.\n"
                + "2) Toque em INICIAR.\n"
                + "3) Na janela do Android escolha \"Compartilhar um app\" (nao a tela inteira) "
                + "e selecione o JOGO.\n"
                + "4) A camada aparece. A bolinha troca o render e liga/desliga a camada.", 13, false));

        Button go = button("INICIAR RENDER LAB");
        go.setOnClickListener(v -> iniciar());
        root.addView(go);

        Button stop = button("PARAR E RESTAURAR TUDO");
        stop.setOnClickListener(v -> {
            stopService(new Intent(this, LabService.class));
            Toast.makeText(this, "Parado", Toast.LENGTH_SHORT).show();
        });
        root.addView(stop);

        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        NotificationManager nm = getSystemService(NotificationManager.class);
        bOverlay.setText("1) Camada sobre o jogo (obrigatorio): "
                + (Settings.canDrawOverlays(this) ? "OK" : "TOQUE PARA LIBERAR"));
        bDnd.setText("2) Nao Perturbe (opcional): "
                + (nm.isNotificationPolicyAccessGranted() ? "OK" : "TOQUE PARA LIBERAR"));
        bWrite.setText("3) Controlar brilho (opcional): "
                + (Settings.System.canWrite(this) ? "OK" : "TOQUE PARA LIBERAR"));
    }

    void iniciar() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Libere a permissao 1 primeiro", Toast.LENGTH_LONG).show();
            return;
        }
        int gi = game.getSelectedItemPosition();
        String gp = gi > 0 ? apps.get(gi - 1)[1] : "";
        cfg.edit()
                .putString("game", gp)
                .putInt("modo", modos.getCheckedRadioButtonId() - 2000)
                .putBoolean("dnd", cbDnd.isChecked())
                .putBoolean("bright", cbBright.isChecked())
                .putBoolean("clean", cbClean.isChecked())
                .apply();

        MediaProjectionManager mpm =
                (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ) return;
        if (res != RESULT_OK || data == null) {
            Toast.makeText(this, "Captura cancelada", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent s = new Intent(this, LabService.class)
                .putExtra("code", res)
                .putExtra("data", data);
        startForegroundService(s);

        final String gp = cfg.getString("game", "");
        if (!gp.isEmpty()) {
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                Intent li = getPackageManager().getLaunchIntentForPackage(gp);
                if (li != null) startActivity(li);
            }, 700);
        }
    }

    static List<String[]> listApps(Context c) {
        PackageManager pm = c.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<String[]> out = new ArrayList<>();
        for (ResolveInfo r : pm.queryIntentActivities(main, 0)) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(SELF)) continue;
            boolean dup = false;
            for (String[] t : out) if (t[1].equals(pkg)) dup = true;
            if (!dup) out.add(new String[]{String.valueOf(r.loadLabel(pm)), pkg});
        }
        Collections.sort(out, (a, b) -> a[0].compareToIgnoreCase(b[0]));
        return out;
    }

    static String homePkg(Context c) {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo h = c.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return (h != null && h.activityInfo != null) ? h.activityInfo.packageName : "";
    }

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        t.setPadding(0, dp(6), 0, dp(6));
        if (bold) t.setTypeface(t.getTypeface(), Typeface.BOLD);
        return t;
    }

    Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        return b;
    }

    CheckBox check(String s, boolean on) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        c.setTextColor(Color.WHITE);
        c.setChecked(on);
        return c;
    }
}
