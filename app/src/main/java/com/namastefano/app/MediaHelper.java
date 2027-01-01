package com.namastefano.app;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * Utility per la lettura di file/URI tramite {@link android.content.ContentResolver} e per
 * la decodifica, rotazione EXIF, ridimensionamento e compressione delle immagini prima dell'invio a Gemini AI.
 * <p>
 * Applica limiti di sicurezza sia sui byte letti in streaming ({@value #MAX_READ_BYTES} byte)
 * sia sui pixel sorgente delle immagini ({@value #MAX_SOURCE_PIXELS} pixel).
 */
public class MediaHelper {

    /** Limite massimo in lettura streaming da URI esterni (20 MB). */
    public static final int MAX_READ_BYTES = 20 * 1024 * 1024;

    /** Limite massimo di pixel sorgente decodificabili da un'immagine esterna (100 MP). */
    public static final long MAX_SOURCE_PIXELS = 100_000_000L;

    /** Metadati essenziali (nome visualizzato e dimensione in byte) di un file selezionato via SAF. */
    public static class FileMeta {
        public final String name;
        public final long size;

        public FileMeta(String name, long size) {
            this.name = name;
            this.size = size;
        }
    }

    /** Payload binario pronto per l'invio all'API AI, comprensivo del MIME type finale. */
    public static class PreparedPayload {
        public final byte[] bytes;
        public final String mimeType;

        public PreparedPayload(byte[] bytes, String mimeType) {
            this.bytes = bytes;
            this.mimeType = mimeType;
        }
    }

    /** Restituisce il solo nome file leggibile associato a un URI {@code content://}. */
    public static String getDisplayName(Context context, Uri uri) {
        return readFileMetadata(context, uri, "file").name;
    }

    /** Interroga {@link OpenableColumns} per ottenere nome e dimensione del file puntato dall'URI. */
    public static FileMeta readFileMetadata(Context context, Uri uri, String fallbackName) {
        String name = fallbackName;
        long size = 0;
        try (Cursor c = context.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeIdx = c.getColumnIndex(OpenableColumns.SIZE);
                if (nameIdx >= 0 && !c.isNull(nameIdx)) {
                    name = c.getString(nameIdx);
                }
                if (sizeIdx >= 0 && !c.isNull(sizeIdx)) {
                    size = c.getLong(sizeIdx);
                }
            }
        } catch (Exception ignored) {
            // I metadati SAF possono mancare su alcuni provider di terze parti: usa fallback
        }
        return new FileMeta(name, size);
    }

    /** Legge i byte di un URI in memoria applicando il limite predefinito di 20 MB durante la lettura. */
    public static byte[] readUriBytes(Context context, Uri uri) throws Exception {
        return readUriBytes(context, uri, MAX_READ_BYTES);
    }

    /** Legge i byte di un URI in memoria interrompendo subito la lettura se supera {@code maxBytes}. */
    public static byte[] readUriBytes(Context context, Uri uri, int maxBytes) throws Exception {
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) {
                throw new Exception("Impossibile leggere il file selezionato.");
            }
            return readStreamBounded(is, maxBytes);
        }
    }

    /** Legge da uno stream applicando un limite di byte contato durante lo streaming. */
    static byte[] readStreamBounded(InputStream is, int maxBytes) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = is.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new IllegalArgumentException(
                        "File troppo grande (limite massimo " + (maxBytes / (1024 * 1024)) + " MB).");
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    /**
     * Decodifica un'immagine da URI ridimensionandola entro {@code maxSide} pixel sul lato lungo
     * e applicando automaticamente la rotazione indicata nei metadati EXIF della fotocamera.
     * <p>
     * Verifica inoltre il limite massimo di pixel sorgente ({@value #MAX_SOURCE_PIXELS}) prima di
     * allocare il bitmap, prevenendo decompression bomb e {@link OutOfMemoryError}.
     */
    public static Bitmap decodeOrientedBitmap(Context context, Uri uri, int maxSide) {
        try {
            // Passaggio 1: lettura orientamento EXIF
            int rotationDegrees = 0;
            try (InputStream exifIn = context.getContentResolver().openInputStream(uri)) {
                if (exifIn != null) {
                    ExifInterface exif = new ExifInterface(exifIn);
                    int orientation = exif.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                    if (orientation == ExifInterface.ORIENTATION_ROTATE_90) rotationDegrees = 90;
                    else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) rotationDegrees = 180;
                    else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) rotationDegrees = 270;
                }
            } catch (Exception ignored) {
                // Metadati EXIF opzionali (es. PNG o WebP privi di EXIF)
            }

            // Passaggio 2: lettura dimensioni reali senza allocare i pixel
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = context.getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            long totalPixels = (long) bounds.outWidth * (long) bounds.outHeight;
            if (totalPixels > MAX_SOURCE_PIXELS) {
                AppLogger.w("MEDIA", "Immagine rifiutata: dimensioni oltre il limite consentito");
                return null;
            }

            int sample = 1;
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            while (longest / sample > maxSide * 2) {
                sample *= 2;
            }

            // Passaggio 3: decodifica effettiva sottocampionata
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap decoded;
            try (InputStream is = context.getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                decoded = BitmapFactory.decodeStream(is, null, opts);
            }
            if (decoded == null) return null;

            // Passaggio 4: ridimensionamento preciso al limite maxSide e rotazione EXIF finale
            int w = decoded.getWidth();
            int h = decoded.getHeight();
            float scale = 1f;
            int maxDim = Math.max(w, h);
            if (maxDim > maxSide) {
                scale = (float) maxSide / (float) maxDim;
            }

            if (scale < 1f || rotationDegrees != 0) {
                Matrix m = new Matrix();
                if (scale < 1f) m.postScale(scale, scale);
                if (rotationDegrees != 0) m.postRotate(rotationDegrees);
                Bitmap transformed = Bitmap.createBitmap(decoded, 0, 0, w, h, m, true);
                if (transformed != decoded) decoded.recycle();
                return transformed;
            }
            return decoded;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Prepara una foto per l'invio a Gemini AI: orienta correttamente l'immagine, la scala a max 2048 px
     * e la ricomprime in JPEG 88%. Se la decodifica Bitmap fallisce, ripiega sulla lettura limitata dell'URI.
     */
    public static PreparedPayload prepareImageForAi(Context context, Uri uri, String fallbackMime)
            throws Exception {
        Bitmap bmp = decodeOrientedBitmap(context, uri, 2048);
        if (bmp == null) {
            String safeMime = (fallbackMime != null && fallbackMime.startsWith("image/"))
                    ? fallbackMime : "image/jpeg";
            return new PreparedPayload(readUriBytes(context, uri, GeminiClient.MAX_INPUT_BYTES), safeMime);
        }
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, bos);
            return new PreparedPayload(bos.toByteArray(), "image/jpeg");
        } finally {
            bmp.recycle();
        }
    }
}
