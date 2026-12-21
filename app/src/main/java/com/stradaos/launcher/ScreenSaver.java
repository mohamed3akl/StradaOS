package com.stradaos.launcher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Date;
import java.util.Random;

/**
 * Salvapantallas de StradaOS: si nadie toca la pantalla durante unos segundos (5 por defecto, ver «saver_secs»), tapa
 * la pantalla con un reloj grande (hora, día y fecha) y lo que suena (la emisora de la radio o la canción). Un toque lo
 * cierra sin tocar lo que hay debajo.
 *
 * Solo ve los toques de la pantalla de StradaOS donde está puesto (inicio, radio, música): las demás apps no le avisan.
 * Uso: crear en onCreate, llamar a onResume/onPause y pasarle los toques y las teclas desde dispatchTouchEvent y
 * dispatchKeyEvent.
 */
final class ScreenSaver {

    /** Lo que suena y si ahora se puede mostrar. */
    interface Source {
        /** {etiqueta (por ejemplo «RADIO»), título, subtítulo} o null si no suena nada. */
        String[] media();
        /** Carátula de la canción, o null. */
        Bitmap art();
        /** false para no mostrarlo ahora (por ejemplo, navegando). */
        boolean allowed();
    }

    /** Opciones del ajuste, en segundos (0 = apagado). */
    static final int[] SECS = {0, 5, 30, 60, 300};
    static final String[] LABELS = {"Apagado", "5 s", "30 s", "1 min", "5 min"};

    static int seconds(SharedPreferences p) { return p.getInt("saver_secs", 5); }

    private final Activity act;
    private final SharedPreferences prefs;
    private float s = 1f;
    private final Source src;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();

    private FrameLayout overlay;
    private LinearLayout box, mediaRow;
    private TextView timeTv, dateTv, labelTv, titleTv, subTv;
    private ImageView artIv;
    private boolean resumed, showing, swallow;

    ScreenSaver(Activity a, SharedPreferences p, Source source) {
        act = a;
        prefs = p;
        src = source;
    }

    private final Runnable idle = new Runnable() { public void run() { show(); } };

    private final Runnable tick = new Runnable() {
        public void run() {
            if (!showing) return;
            render();
            h.postDelayed(this, 2000);
        }
    };

    /** Cada minuto el reloj se corre un poco: así no queda marcado en la pantalla. */
    private final Runnable drift = new Runnable() {
        public void run() {
            if (!showing || box == null) return;
            box.setTranslationX((rnd.nextFloat() - 0.5f) * 80 * s);
            box.setTranslationY((rnd.nextFloat() - 0.5f) * 50 * s);
            h.postDelayed(this, 60000);
        }
    };

    void onResume() {
        resumed = true;
        restart();
    }

    void onPause() {
        resumed = false;
        h.removeCallbacks(idle);
        hide();
    }

    /** Desde dispatchTouchEvent. true: el toque es del salvapantallas (lo cerró) y no debe llegar a la pantalla. */
    boolean onTouch(MotionEvent e) {
        int a = e.getActionMasked();
        if (showing && a == MotionEvent.ACTION_DOWN) {
            hide();
            swallow = true;                       // el resto de este toque tampoco llega a la pantalla
        }
        boolean eat = swallow;
        if (swallow && (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)) swallow = false;
        restart();
        return eat;
    }

    /** Desde dispatchKeyEvent (botones del volante, teclas): cierra el salvapantallas, la tecla sigue funcionando. */
    void onKey(KeyEvent e) {
        if (showing && e.getAction() == KeyEvent.ACTION_DOWN) hide();
        restart();
    }

    /** Vuelve a contar desde cero (también al cambiar el ajuste). */
    void restart() {
        h.removeCallbacks(idle);
        int secs = seconds(prefs);
        if (resumed && secs > 0) h.postDelayed(idle, secs * 1000L);
    }

    private void show() {
        if (!resumed || showing) return;
        // con una ventana abierta encima (un diálogo) o si la pantalla no lo permite ahora, se espera otra vuelta
        if (!act.hasWindowFocus() || (src != null && !src.allowed())) { restart(); return; }
        if (overlay == null) build();
        showing = true;
        render();
        box.setTranslationX(0);
        box.setTranslationY(0);
        overlay.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.bringToFront();
        overlay.animate().alpha(1f).setDuration(400).start();
        h.postDelayed(tick, 2000);
        h.postDelayed(drift, 60000);
    }

    private void hide() {
        h.removeCallbacks(tick);
        h.removeCallbacks(drift);
        if (!showing) return;
        showing = false;
        if (overlay != null) { overlay.animate().cancel(); overlay.setVisibility(View.GONE); }
    }

    boolean isShowing() { return showing; }

    // ───────────────────────── vista ─────────────────────────

    private void build() {
        android.util.DisplayMetrics dm = act.getResources().getDisplayMetrics();
        s = Math.min(Math.max(dm.widthPixels, dm.heightPixels) / 1024f, Math.min(dm.widthPixels, dm.heightPixels) / 600f);
        overlay = new FrameLayout(act);
        overlay.setBackgroundColor(0xFF000000);
        overlay.setClickable(true);
        box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);

        timeTv = tv(150, 0xFFFFFFFF, false);
        timeTv.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        box.addView(timeTv, wrap());
        dateTv = tv(28, 0xCCFFFFFF, false);
        LinearLayout.LayoutParams dlp = wrap();
        dlp.topMargin = px(4);
        box.addView(dateTv, dlp);

        // lo que suena: carátula (o ícono) a un lado y los textos al otro
        mediaRow = new LinearLayout(act);
        mediaRow.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x1AFFFFFF);
        g.setCornerRadius(20 * s);
        mediaRow.setBackground(g);
        mediaRow.setPadding(px(16), px(14), px(26), px(14));
        artIv = new ImageView(act);
        artIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mediaRow.addView(artIv, new LinearLayout.LayoutParams(px(76), px(76)));
        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(I18n.rtl() ? 0 : px(18), 0, I18n.rtl() ? px(18) : 0, 0);
        labelTv = tv(14, Main.RED, true);
        titleTv = tv(28, 0xFFFFFFFF, true);
        subTv = tv(18, 0xB3FFFFFF, false);
        labelTv.setGravity(I18n.left());          // los textos de lo que suena, alineados al inicio
        titleTv.setGravity(I18n.left());
        subTv.setGravity(I18n.left());
        texts.addView(labelTv);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = px(6);
        texts.addView(titleTv, tlp);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = px(4);
        texts.addView(subTv, slp);
        mediaRow.addView(texts, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams mlp = wrap();
        mlp.topMargin = px(44);
        box.addView(mediaRow, mlp);

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.CENTER;
        overlay.addView(box, blp);
        overlay.setVisibility(View.GONE);
        // encima de todo lo de la actividad (también si la pantalla se reconstruye con setContentView)
        ((ViewGroup) act.getWindow().getDecorView()).addView(overlay,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void render() {
        Date now = new Date();
        String fmt = prefs.getString("clock", "auto");
        boolean h24 = "24".equals(fmt) || ("auto".equals(fmt) && android.text.format.DateFormat.is24HourFormat(act));
        timeTv.setText(I18n.sdf(h24 ? "HH:mm" : "h:mm").format(now));
        String d = I18n.sdf(I18n.datePattern()).format(now);
        String day = d.length() > 0 ? d.substring(0, 1).toUpperCase(I18n.loc) + d.substring(1) : d;
        dateTv.setText(h24 ? day : day + "  ·  " + I18n.sdf("a").format(now));
        String[] m = src != null ? src.media() : null;
        if (m == null || (empty(m[1]) && empty(m[2]))) { mediaRow.setVisibility(View.GONE); return; }
        mediaRow.setVisibility(View.VISIBLE);
        labelTv.setText(m[0] != null ? m[0].toUpperCase(I18n.loc) : "");
        labelTv.setVisibility(empty(m[0]) ? View.GONE : View.VISIBLE);
        titleTv.setText(m[1] != null ? m[1] : "");
        subTv.setText(m[2] != null ? m[2] : "");
        subTv.setVisibility(empty(m[2]) ? View.GONE : View.VISIBLE);
        Bitmap art = src.art();
        if (art != null) {
            artIv.setImageBitmap(art);
            artIv.clearColorFilter();
            artIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            artIv.setPadding(0, 0, 0, 0);
            artIv.setBackground(null);
        } else {
            boolean radio = m[0] != null && m[0].toLowerCase(I18n.loc).contains("radio");
            artIv.setImageBitmap(icon(radio ? "radio" : "music_note"));
            artIv.setColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
            artIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            artIv.setPadding(px(18), px(18), px(18), px(18));
            GradientDrawable c = new GradientDrawable();
            c.setColor(Main.RED);
            c.setCornerRadius(14 * s);
            artIv.setBackground(c);
        }
    }

    private static boolean empty(String x) { return x == null || x.trim().length() == 0; }

    private Bitmap icon(String name) {
        try {
            java.io.InputStream in = act.getAssets().open("ic/" + name + ".png");
            Bitmap b = android.graphics.BitmapFactory.decodeStream(in);
            in.close();
            return b;
        } catch (Throwable e) { return null; }
    }

    private TextView tv(float size, int color, boolean medium) {
        TextView v = new TextView(act);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * s);
        v.setIncludeFontPadding(false);
        v.setSingleLine(true);
        v.setMaxWidth(px(620));
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return v;
    }

    private LinearLayout.LayoutParams wrap() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        return lp;
    }

    private int px(float v) { return (int) (v * s); }
}
