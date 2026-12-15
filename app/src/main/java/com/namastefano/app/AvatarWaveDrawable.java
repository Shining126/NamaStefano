package com.namastefano.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Random;

/**
 * {@link Drawable} circolare che genera sfondi profilo in stile <b>mesh-gradient morbido a 3 colori</b>
 * (senza iniziali incorporate, applicate separatamente dalla UI) selezionando uno degli 11 stili
 * cromatici curati oppure derivandolo da un colore RGB personalizzato ricevuto dal server.
 * <p>
 * Espone inoltre helper per esportare lo sfondo profilo in immagine PNG {@code 256×256} (senza iniziali),
 * salvarlo/caricarlo su disco locale e renderizzare in forma circolare qualsiasi immagine PNG/JPEG/WebP
 * ricevuta da <b>Diamond Sync System</b>.
 */
public class AvatarWaveDrawable extends Drawable {

    /** Dimensione standard (lato in pixel) del file PNG esportato e inviato al server. */
    public static final int EXPORT_SIZE_PX = 256;

    /** Nome file locale nella directory interna dell'app ({@code files/avatar_profile.png}). */
    private static final String AVATAR_FILE_NAME = "avatar_profile.png";

    /**
     * Gli 11 stili mesh-gradient esatti: {deepTopRight, midAura, brightBottomLeft}.
     */
    private static final int[][] MESH_STYLES = {
            // 1) Midnight Violet -> Royal Amethyst -> Orchid Radiance
            {0xFF2E0854, 0xFF800080, 0xFFDA70D6},
            // 2) Deep Woodland -> Verdant Surge -> Neon Lime Pulse
            {0xFF002200, 0xFF008000, 0xFF39FF14},
            // 3) Onyx -> Magenta -> Yellow
            {0xFF0A0A0A, 0xFFFF00FF, 0xFFFFFF00},
            // 4) Espresso -> Burnt Peach -> Soft Apricot
            {0xFF4E2C23, 0xFFE2725B, 0xFFFFDAB9},
            // 5) Midnight Violet -> Blue Violet -> Lavender
            {0xFF240A24, 0xFF9932CC, 0xFFE6E6FA},
            // 6) Onyx -> Blue Slate -> Alabaster Grey
            {0xFF0A0A0A, 0xFF536878, 0xFFE5E4E2},
            // 7) Inferno -> Periwinkle -> Bright Snow
            {0xFFAA0003, 0xFFBFB4DC, 0xFFFAFBFD},
            // 8) Magenta Flame -> Cotton Candy -> Lilac Whisper
            {0xFFC71585, 0xFFFFB6C1, 0xFFFFF0F5},
            // 9) Dark Wine -> Ash Grey -> Linen
            {0xFF6F1D1B, 0xFFADBDAB, 0xFFF0E5DE},
            // 10) Onyx -> Indigo -> Blue Violet
            {0xFF0B0B0D, 0xFF4B0082, 0xFF8A2BE2},
            // 11) Indigo Ink -> Classic Crimson -> Green Yellow
            {0xFF240060, 0xFFDB123C, 0xFFADFF30}
    };

    private final int deepColor;
    private final int midColor;
    private final int lightColor;
    private final float angleOffsetDeg;
    private final boolean circularClip;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();

    private int cachedW = -1;
    private int cachedH = -1;
    private Shader mainAuraShader;
    private Shader deepCornerShader;
    private Shader lightCornerShader;

    public AvatarWaveDrawable(long seed) {
        this(seed, true);
    }

    private AvatarWaveDrawable(long seed, boolean circularClip) {
        Random rng = new Random(seed == 0L ? 1262026L : seed);
        int idx = rng.nextInt(MESH_STYLES.length);
        int[] style = MESH_STYLES[idx];

        this.deepColor = style[0];
        this.midColor = style[1];
        this.lightColor = style[2];
        this.angleOffsetDeg = (rng.nextFloat() - 0.5f) * 44f;
        this.circularClip = circularClip;

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setColor(Color.parseColor("#33FFFFFF"));
    }

    /** Costruttore da 3 colori RGB espliciti (usato per generare sfondi da colore RGB del server). */
    public AvatarWaveDrawable(int deepColor, int midColor, int lightColor, float angleOffsetDeg, boolean circularClip) {
        this.deepColor = deepColor;
        this.midColor = midColor;
        this.lightColor = lightColor;
        this.angleOffsetDeg = angleOffsetDeg;
        this.circularClip = circularClip;

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setColor(Color.parseColor("#33FFFFFF"));
    }

    /** Crea un mesh-gradient armonioso a 3 toni partendo da un singolo colore RGB base (es. impostazione RGB server). */
    public static AvatarWaveDrawable fromBaseRgb(int baseColor, boolean circularClip) {
        float[] hsv = new float[3];
        Color.colorToHSV(baseColor, hsv);
        int deep = Color.HSVToColor(new float[]{hsv[0], Math.min(1f, hsv[1] * 1.15f), Math.max(0.14f, hsv[2] * 0.36f)});
        int mid = baseColor | 0xFF000000;
        int light = Color.HSVToColor(new float[]{(hsv[0] + 18f) % 360f, Math.max(0.18f, hsv[1] * 0.55f), Math.min(1f, hsv[2] * 1.25f + 0.22f)});
        return new AvatarWaveDrawable(deep, mid, light, -10f, circularClip);
    }

    /** Numero totale di stili mesh-gradient disponibili. */
    public static int styleCount() {
        return MESH_STYLES.length;
    }

    /** Restituisce l'indice dello stile (0..10) determinato dal seed indicato. */
    public static int styleIndexForSeed(long seed) {
        return new Random(seed == 0L ? 1262026L : seed).nextInt(MESH_STYLES.length);
    }

    /** Restituisce i 3 colori ARGB {deep, mid, light} dello stile associato al seed. */
    public static int[] styleColorsForSeed(long seed) {
        int idx = styleIndexForSeed(seed);
        return new int[]{MESH_STYLES[idx][0], MESH_STYLES[idx][1], MESH_STYLES[idx][2]};
    }

    /** Restituisce il colore principale (midAura) in formato {@code #RRGGBB} per il seed indicato. */
    public static String primaryHexForSeed(long seed) {
        int[] cols = styleColorsForSeed(seed);
        return colorToHex(cols[1]);
    }

    /** Restituisce la terna esadecimale {@code [#deep, #mid, #light]} per il seed indicato. */
    public static String[] paletteHexForSeed(long seed) {
        int[] cols = styleColorsForSeed(seed);
        return new String[]{colorToHex(cols[0]), colorToHex(cols[1]), colorToHex(cols[2])};
    }

    /** Converte un colore int ARGB in stringa {@code #RRGGBB} maiuscola. */
    public static String colorToHex(int color) {
        return String.format(Locale.ROOT, "#%06X", (0xFFFFFF & color));
    }

    // ==================== RENDER PNG (SENZA INIZIALI) & PERSISTENZA LOCALE ====================

    /** Renderizza lo sfondo profilo del seed come {@link Bitmap} quadrato {@code sizePx × sizePx} senza iniziali. */
    public static Bitmap renderSquareBitmap(long seed, int sizePx) {
        int s = Math.max(64, sizePx);
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        AvatarWaveDrawable d = new AvatarWaveDrawable(seed, false);
        d.setBounds(0, 0, s, s);
        d.draw(c);
        return bmp;
    }

    /** Renderizza lo sfondo profilo derivato da un colore RGB base come {@link Bitmap} quadrato senza iniziali. */
    public static Bitmap renderSquareBitmapFromRgb(int baseColor, int sizePx) {
        int s = Math.max(64, sizePx);
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        AvatarWaveDrawable d = fromBaseRgb(baseColor, false);
        d.setBounds(0, 0, s, s);
        d.draw(c);
        return bmp;
    }

    /** Comprime lo sfondo profilo del seed in PNG ({@code 256×256}, senza iniziali) pronto per l'upload. */
    public static byte[] renderPngBytes(long seed, int sizePx) {
        Bitmap bmp = renderSquareBitmap(seed, sizePx);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            return out.toByteArray();
        } finally {
            bmp.recycle();
        }
    }

    /** Comprime un {@link Bitmap} derivato da RGB base in PNG ({@code 256×256}, senza iniziali). */
    public static byte[] renderPngBytesFromRgb(int baseColor, int sizePx) {
        Bitmap bmp = renderSquareBitmapFromRgb(baseColor, sizePx);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            return out.toByteArray();
        } finally {
            bmp.recycle();
        }
    }

    /** Restituisce il file locale dell'immagine profilo sincronizzata ({@code files/avatar_profile.png}). */
    public static File getAvatarFile(Context ctx) {
        return new File(ctx.getFilesDir(), AVATAR_FILE_NAME);
    }

    /**
     * Salva i byte dell'immagine profilo su disco locale (verificando che siano un'immagine valida)
     * e restituisce l'hash SHA-256 esadecimale dei byte salvati, oppure {@code null} se non valida.
     */
    public static String saveAvatarBytesToDisk(Context ctx, byte[] imageBytes) {
        if (ctx == null || imageBytes == null || imageBytes.length == 0) return null;
        // Verifica che sia effettivamente decodificabile come Bitmap (PNG / JPEG / WebP)
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length, opts);
        if (opts.outWidth <= 0 || opts.outHeight <= 0) {
            return null;
        }
        File file = getAvatarFile(ctx);
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(imageBytes);
            fos.flush();
            return sha256Hex(imageBytes);
        } catch (Exception e) {
            return null;
        }
    }

    /** Legge i byte grezzi dell'immagine profilo salvata su disco locale, oppure {@code null} se assente. */
    public static byte[] loadAvatarBytesFromDisk(Context ctx) {
        if (ctx == null) return null;
        File file = getAvatarFile(ctx);
        if (!file.exists() || file.length() <= 0) return null;
        try (java.io.FileInputStream fis = new java.io.FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Restituisce il {@link Drawable} circolare da mostrare nell'app:
     * usa il file {@code avatar_profile.png} sincronizzato se presente su disco,
     * altrimenti ripiega sul generatore procedurale {@link AvatarWaveDrawable} da {@code avatar_seed}.
     */
    public static Drawable resolveProfileDrawable(Context ctx, PrefsManager prefs) {
        if (ctx != null) {
            File file = getAvatarFile(ctx);
            if (file.exists() && file.length() > 0) {
                Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
                if (bmp != null) {
                    return new CircularBitmapAvatarDrawable(bmp);
                }
            }
        }
        return new AvatarWaveDrawable(prefs.getUserAvatarSeed());
    }

    /** Calcola l'impronta SHA-256 esadecimale minuscola dei byte dell'immagine avatar. */
    public static String sha256Hex(byte[] data) {
        if (data == null || data.length == 0) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * {@link Drawable} circolare che ritaglia in cerchio con {@link BitmapShader} qualsiasi immagine
     * profilo PNG/JPEG/WebP ricevuta dal server (senza iniziali incorporate).
     */
    private static class CircularBitmapAvatarDrawable extends Drawable {
        private final Bitmap bitmap;
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix shaderMatrix = new Matrix();
        private BitmapShader shader;

        CircularBitmapAvatarDrawable(Bitmap bitmap) {
            this.bitmap = bitmap;
            this.shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            this.bmpPaint.setShader(shader);
            this.ringPaint.setStyle(Paint.Style.STROKE);
            this.ringPaint.setColor(Color.parseColor("#33FFFFFF"));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0 || bitmap.isRecycled()) return;

            float scale = Math.max((float) w / bitmap.getWidth(), (float) h / bitmap.getHeight());
            float dx = b.left + (w - bitmap.getWidth() * scale) * 0.5f;
            float dy = b.top + (h - bitmap.getHeight() * scale) * 0.5f;
            shaderMatrix.reset();
            shaderMatrix.setScale(scale, scale);
            shaderMatrix.postTranslate(dx, dy);
            shader.setLocalMatrix(shaderMatrix);

            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float r = Math.min(w, h) * 0.5f;
            canvas.drawCircle(cx, cy, r, bmpPaint);
            ringPaint.setStrokeWidth(Math.max(1.5f, r * 0.04f));
            canvas.drawCircle(cx, cy, r - ringPaint.getStrokeWidth() * 0.5f, ringPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            bmpPaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            bmpPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        int w = b.width();
        int h = b.height();
        if (w <= 0 || h <= 0) return;

        float cx = b.exactCenterX();
        float cy = b.exactCenterY();
        float r = Math.min(w, h) * 0.5f;

        if (w != cachedW || h != cachedH) {
            cachedW = w;
            cachedH = h;

            // Aura radiale principale centrata in alto-destra: mostra bene deep + mid dentro il cerchio
            mainAuraShader = new RadialGradient(
                    cx + r * 0.28f, cy - r * 0.42f, Math.max(1f, r * 1.95f),
                    new int[]{
                            deepColor,
                            blend(deepColor, midColor, 0.35f),
                            midColor,
                            withAlpha(midColor, 185),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.26f, 0.56f, 0.78f, 1f},
                    Shader.TileMode.CLAMP);

            // Arco profondo ben visibile nella parte alta del cerchio (come nelle card di riferimento)
            deepCornerShader = new RadialGradient(
                    cx + r * 0.12f, cy - r * 0.78f, Math.max(1f, r * 1.32f),
                    new int[]{
                            deepColor,
                            withAlpha(deepColor, 170),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.50f, 1f},
                    Shader.TileMode.CLAMP);

            // Bagliore luminoso morbido solo nell'angolo in basso a sinistra (non copre tutto il cerchio)
            lightCornerShader = new RadialGradient(
                    cx - r * 0.68f, cy + r * 0.72f, Math.max(1f, r * 1.05f),
                    new int[]{
                            withAlpha(lightColor, 200),
                            withAlpha(lightColor, 80),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.50f, 1f},
                    Shader.TileMode.CLAMP);
        }

        int save = canvas.save();
        if (circularClip) {
            clipPath.reset();
            clipPath.addCircle(cx, cy, r, Path.Direction.CW);
            canvas.clipPath(clipPath);
        }

        // Ruota lievemente la composizione radiale attorno al centro del cerchio
        canvas.rotate(angleOffsetDeg, cx, cy);

        // 1) Base luminosa (colore chiaro/vivace inferiore)
        paint.setShader(null);
        paint.setColor(lightColor);
        canvas.drawRect(b.left - r, b.top - r, b.right + r, b.bottom + r, paint);

        // 2) Grande sfumatura radiale mesh (profondo -> colore medio centrale -> trasparente)
        paint.setShader(mainAuraShader);
        canvas.drawRect(b.left - r, b.top - r, b.right + r, b.bottom + r, paint);

        // 3) Arco profondo in alto
        paint.setShader(deepCornerShader);
        canvas.drawRect(b.left - r, b.top - r, b.right + r, b.bottom + r, paint);

        // 4) Luce vellutata in basso a sinistra
        paint.setShader(lightCornerShader);
        canvas.drawRect(b.left - r, b.top - r, b.right + r, b.bottom + r, paint);
        paint.setShader(null);

        // 5) Sottilissimo riflesso lungo il bordo circolare (solo quando disegnato in cerchio nella UI)
        if (circularClip) {
            ringPaint.setStrokeWidth(Math.max(1.5f, r * 0.04f));
            canvas.drawCircle(cx, cy, r - ringPaint.getStrokeWidth() * 0.5f, ringPaint);
        }

        canvas.restoreToCount(save);
    }

    private static int blend(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
        return Color.rgb(r, g, b);
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
