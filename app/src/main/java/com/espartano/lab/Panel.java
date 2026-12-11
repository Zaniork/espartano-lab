package com.espartano.lab;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class Panel {

    public interface Callback {
        String modoTexto();

        void trocarModo();

        String camadaTexto();

        void trocarCamada();

        void limparAgora();

        void fecharTudo();
    }

    final Context ctx;
    final WindowManager wm;
    final Callback cb;

    LinearLayout box, painel;
    WindowManager.LayoutParams lp;
    Button bModo, bCamada;

    public Panel(Context c, WindowManager w, Callback cb) {
        this.ctx = c;
        this.wm = w;
        this.cb = cb;
    }

    public void mostrar() {
        float dens = ctx.getResources().getDisplayMetrics().density;

        box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView bolinha = new TextView(ctx);
        bolinha.setText("⚡");
        bolinha.setTextSize(22);
        bolinha.setTextColor(Color.WHITE);
        bolinha.setGravity(Gravity.CENTER);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(Color.argb(200, 30, 136, 229));
        bolinha.setBackground(gd);
        box.addView(bolinha, new LinearLayout.LayoutParams(
                (int) (48 * dens), (int) (48 * dens)));

        painel = new LinearLayout(ctx);
        painel.setOrientation(LinearLayout.VERTICAL);
        painel.setBackgroundColor(Color.argb(235, 16, 20, 24));
        painel.setPadding((int) (8 * dens), (int) (8 * dens),
                (int) (8 * dens), (int) (8 * dens));
        painel.setVisibility(View.GONE);

        bModo = botao("Render: " + cb.modoTexto(), v -> {
            cb.trocarModo();
            bModo.setText("Render: " + cb.modoTexto());
        });
        bCamada = botao("Camada: " + cb.camadaTexto(), v -> {
            cb.trocarCamada();
            bCamada.setText("Camada: " + cb.camadaTexto());
        });
        painel.addView(bModo);
        painel.addView(bCamada);
        painel.addView(botao("Limpar RAM agora", v -> cb.limparAgora()));
        painel.addView(botao("Fechar Render Lab", v -> cb.fecharTudo()));
        box.addView(painel);

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = (int) (8 * dens);
        lp.y = (int) (120 * dens);

        bolinha.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy;
            float tx, ty;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = lp.x;
                        sy = lp.y;
                        tx = e.getRawX();
                        ty = e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - tx);
                        int dy = (int) (e.getRawY() - ty);
                        if (Math.abs(dx) > 10 || Math.abs(dy) > 10) moved = true;
                        if (moved) {
                            lp.x = sx + dx;
                            lp.y = sy + dy;
                            atualizar();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            painel.setVisibility(
                                    painel.getVisibility() == View.GONE ? View.VISIBLE : View.GONE);
                            atualizar();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        try {
            wm.addView(box, lp);
        } catch (Exception ignored) {
        }
    }

    void atualizar() {
        try {
            wm.updateViewLayout(box, lp);
        } catch (Exception ignored) {
        }
    }

    public void fechar() {
        if (box == null) return;
        try {
            wm.removeView(box);
        } catch (Exception ignored) {
        }
        box = null;
    }

    Button botao(String s, View.OnClickListener l) {
        Button b = new Button(ctx);
        b.setText(s);
        b.setTextSize(12);
        b.setOnClickListener(l);
        return b;
    }
}
