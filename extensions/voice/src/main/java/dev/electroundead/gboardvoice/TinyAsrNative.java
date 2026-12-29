package dev.electroundead.gboardvoice;

import android.util.Log;

import java.io.File;
import java.util.Locale;

/**
 * JNI bridge to libgboard_tinyasr.so (dkaraush/tinyasr).
 * Supports cached model loading, full-context file transcription, and live streaming sessions.
 */
public final class TinyAsrNative {
    private static final String TAG = "GboardVoice.TinyASR";
    private static final int DEFAULT_BEAM = 0; // 0 = TinyASR default (beam=4)

    private static volatile boolean sLibLoaded = false;
    private static volatile Throwable sLibError = null;

    private static final Object LOCK = new Object();
    private static long sHandle = 0L;
    private static String sLoadedAsrPath = null;
    private static String sLoadedVadPath = null;
    private static int sLoadedThreads = 0;
    private static String[] sLoadedLanguages = new String[0];
    private static long sLidHandle = 0L;
    private static String sLoadedLidPath = null;
    private static String sLoadedLidVadPath = null;

    private TinyAsrNative() {}

    public static synchronized boolean ensureLibraryLoaded() {
        if (sLibLoaded) return true;
        if (sLibError != null) return false;
        try {
            System.loadLibrary("gboard_tinyasr");
            sLibLoaded = true;
            return true;
        } catch (Throwable t) {
            sLibError = t;
            Log.e(TAG, "Failed to load libgboard_tinyasr.so", t);
            return false;
        }
    }

    public static String getLibraryError() {
        return sLibError == null ? null : sLibError.toString();
    }

    public static boolean isModelLoaded(File asrFile, File vadFile, int threads) {
        if (asrFile == null || !asrFile.isFile() || vadFile == null || !vadFile.isFile()) {
            return false;
        }
        int effectiveThreads = clampThreads(threads);
        String asrPath = asrFile.getAbsolutePath();
        String vadPath = vadFile.getAbsolutePath();
        synchronized (LOCK) {
            return sHandle != 0L
                    && asrPath.equals(sLoadedAsrPath)
                    && vadPath.equals(sLoadedVadPath)
                    && sLoadedThreads == effectiveThreads;
        }
    }

    public static void preload(File asrFile, File vadFile, int threads) {
        if (asrFile == null || !asrFile.isFile() || vadFile == null || !vadFile.isFile()) return;
        if (!ensureLibraryLoaded()) return;
        int effectiveThreads = clampThreads(threads);
        synchronized (LOCK) {
            ensureHandleLocked(asrFile, vadFile, effectiveThreads);
        }
    }

    public static String transcribeFile(File asrFile, File vadFile, float[] pcm, String lang, int threads) {
        if (!ensureLibraryLoaded()) {
            throw new IllegalStateException("Нативная библиотека TinyASR не загружена: " + getLibraryError());
        }
        if (asrFile == null || !asrFile.isFile() || vadFile == null || !vadFile.isFile()) {
            throw new IllegalStateException("Файлы модели TinyASR не найдены");
        }
        if (pcm == null || pcm.length == 0) return "";
        int effectiveThreads = clampThreads(threads);

        synchronized (LOCK) {
            ensureHandleLocked(asrFile, vadFile, effectiveThreads);
            String effectiveLang = resolveLanguageLocked(lang);
            String chunksJson = nativeTranscribeFile(sHandle, pcm, effectiveLang, DEFAULT_BEAM);
            return TinyAsrTranscriptAccumulator.parseFileChunksJson(chunksJson);
        }
    }

    public static LiveSession openLiveSession(File asrFile, File vadFile, String lang, int threads) {
        if (!ensureLibraryLoaded()) {
            throw new IllegalStateException("Нативная библиотека TinyASR не загружена: " + getLibraryError());
        }
        if (asrFile == null || !asrFile.isFile() || vadFile == null || !vadFile.isFile()) {
            throw new IllegalStateException("Файлы модели TinyASR не найдены");
        }
        int effectiveThreads = clampThreads(threads);
        synchronized (LOCK) {
            ensureHandleLocked(asrFile, vadFile, effectiveThreads);
            String effectiveLang = resolveLanguageLocked(lang);
            long sessionHandle = nativeSessionOpen(sHandle, effectiveLang, DEFAULT_BEAM, false);
            if (sessionHandle == 0L) {
                throw new IllegalStateException("Не удалось запустить стриминг TinyASR");
            }
            return new LiveSession(sessionHandle, sHandle);
        }
    }

    public static final class LiveSession {
        private long sessionHandle;
        private final long modelHandle;
        private final TinyAsrTranscriptAccumulator accumulator = new TinyAsrTranscriptAccumulator();

        LiveSession(long sessionHandle, long modelHandle) {
            this.sessionHandle = sessionHandle;
            this.modelHandle = modelHandle;
        }

        public String push(float[] pcm, int offset, int length) {
            if (pcm == null || length <= 0) return accumulator.getCurrentText();
            synchronized (LOCK) {
                if (sessionHandle == 0L || sHandle != modelHandle) {
                    return accumulator.getCurrentText();
                }
                String events = nativeSessionPush(sessionHandle, pcm, offset, length);
                return accumulator.applyEventsJson(events);
            }
        }

        public String finish() {
            synchronized (LOCK) {
                if (sessionHandle == 0L) {
                    return accumulator.getCurrentText();
                }
                try {
                    if (sHandle == modelHandle) {
                        String events = nativeSessionFinish(sessionHandle);
                        return accumulator.applyEventsJson(events);
                    }
                    return accumulator.getCurrentText();
                } finally {
                    nativeSessionClose(sessionHandle);
                    sessionHandle = 0L;
                }
            }
        }

        public void close() {
            synchronized (LOCK) {
                if (sessionHandle != 0L) {
                    nativeSessionClose(sessionHandle);
                    sessionHandle = 0L;
                }
            }
        }
    }

    /** Result of spoken language identification ({@link #nativeLidDetect}). */
    public static final class LidResult {
        public final String lang;
        public final float probability;

        public LidResult(String lang, float probability) {
            this.lang = lang == null ? "" : lang;
            this.probability = probability;
        }
    }

    /** Parses {@code "lang:0.9530"} returned by {@link #nativeLidDetect}, or null when empty/invalid. */
    public static LidResult parseLidResult(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        int colon = s.indexOf(':');
        if (colon <= 0) {
            return new LidResult(s, 1.0f);
        }
        String code = s.substring(0, colon).trim();
        if (code.isEmpty()) return null;
        float prob = 0.0f;
        try {
            prob = Float.parseFloat(s.substring(colon + 1).trim());
        } catch (Throwable ignored) {
        }
        return new LidResult(code, prob);
    }

    /**
     * Detects the spoken language among {@code candidates} using TinyLID.
     * Returns null when TinyLID is unavailable or no speech was heard.
     */
    public static LidResult detectLanguage(
            File lidFile, File vadFile, float[] pcm, String[] candidates, int threads) {
        if (lidFile == null || !lidFile.isFile() || pcm == null || pcm.length < 3200) {
            return null;
        }
        if (!ensureLibraryLoaded()) return null;
        int effectiveThreads = clampThreads(threads);
        String lidPath = lidFile.getAbsolutePath();
        String vadPath = (vadFile != null && vadFile.isFile()) ? vadFile.getAbsolutePath() : "";
        StringBuilder csv = new StringBuilder();
        if (candidates != null) {
            for (String c : candidates) {
                if (c == null || c.trim().isEmpty()) continue;
                if (csv.length() > 0) csv.append(',');
                csv.append(c.trim());
            }
        }
        synchronized (LOCK) {
            try {
                if (sLidHandle == 0L
                        || !lidPath.equals(sLoadedLidPath)
                        || !vadPath.equals(sLoadedLidVadPath)) {
                    if (sLidHandle != 0L) {
                        nativeLidFree(sLidHandle);
                        sLidHandle = 0L;
                        sLoadedLidPath = null;
                        sLoadedLidVadPath = null;
                    }
                    long t0 = System.currentTimeMillis();
                    long h = nativeLidLoad(lidPath, vadPath, Math.min(2, effectiveThreads));
                    if (h == 0L) {
                        Log.w(TAG, "Failed to load TinyLID model: " + lidFile.getName());
                        return null;
                    }
                    sLidHandle = h;
                    sLoadedLidPath = lidPath;
                    sLoadedLidVadPath = vadPath;
                    Log.i(TAG, "Loaded TinyLID " + lidFile.getName() + " in " + (System.currentTimeMillis() - t0) + "ms");
                }
                String raw = nativeLidDetect(sLidHandle, pcm, csv.toString());
                return parseLidResult(raw);
            } catch (Throwable t) {
                Log.w(TAG, "TinyLID detect failed", t);
                return null;
            }
        }
    }

    public static void unload() {
        synchronized (LOCK) {
            if (sHandle != 0L) {
                nativeClose(sHandle);
                sHandle = 0L;
                sLoadedAsrPath = null;
                sLoadedVadPath = null;
                sLoadedThreads = 0;
                sLoadedLanguages = new String[0];
            }
            if (sLidHandle != 0L) {
                nativeLidFree(sLidHandle);
                sLidHandle = 0L;
                sLoadedLidPath = null;
                sLoadedLidVadPath = null;
            }
        }
    }

    private static int clampThreads(int threads) {
        return Math.max(1, Math.min(8, threads));
    }

    private static void ensureHandleLocked(File asrFile, File vadFile, int effectiveThreads) {
        String asrPath = asrFile.getAbsolutePath();
        String vadPath = vadFile.getAbsolutePath();
        if (sHandle == 0L
                || !asrPath.equals(sLoadedAsrPath)
                || !vadPath.equals(sLoadedVadPath)
                || sLoadedThreads != effectiveThreads) {
            if (sHandle != 0L) {
                nativeClose(sHandle);
                sHandle = 0L;
                sLoadedAsrPath = null;
                sLoadedVadPath = null;
                sLoadedLanguages = new String[0];
            }
            long t0 = System.currentTimeMillis();
            long h = nativeOpen(asrPath, vadPath, effectiveThreads);
            if (h == 0L) {
                throw new IllegalStateException("Не удалось загрузить модель TinyASR: " + asrFile.getName());
            }
            sHandle = h;
            sLoadedAsrPath = asrPath;
            sLoadedVadPath = vadPath;
            sLoadedThreads = effectiveThreads;
            String[] langs = nativeGetLanguages(h);
            sLoadedLanguages = langs != null ? langs : new String[0];
            Log.i(TAG, "Loaded TinyASR " + asrFile.getName() + " in " + (System.currentTimeMillis() - t0) + "ms");
        }
    }

    private static String resolveLanguageLocked(String requestedLang) {
        if (sLoadedLanguages.length == 0) {
            return (requestedLang == null || requestedLang.trim().isEmpty()) ? "ru" : requestedLang.trim();
        }
        if (requestedLang != null && !requestedLang.trim().isEmpty()) {
            String req = requestedLang.trim().toLowerCase(Locale.US);
            for (String code : sLoadedLanguages) {
                if (code != null && code.toLowerCase(Locale.US).equals(req)) {
                    return code;
                }
            }
            String prefix = req + "-";
            for (String code : sLoadedLanguages) {
                if (code != null && code.toLowerCase(Locale.US).startsWith(prefix)) {
                    return code;
                }
            }
        }
        return sLoadedLanguages[0];
    }

    private static native long nativeOpen(String asrPath, String vadPath, int threads);
    private static native void nativeClose(long handle);
    private static native String[] nativeGetLanguages(long handle);
    private static native String nativeTranscribeFile(long handle, float[] pcm, String lang, int beam);
    private static native long nativeSessionOpen(long handle, String lang, int beam, boolean lowCpu);
    private static native String nativeSessionPush(long sessionHandle, float[] pcm, int offset, int length);
    private static native String nativeSessionFinish(long sessionHandle);
    private static native void nativeSessionClose(long sessionHandle);
    private static native long nativeLidLoad(String lidPath, String vadPath, int threads);
    private static native void nativeLidFree(long lidHandle);
    private static native String nativeLidDetect(long lidHandle, float[] pcm, String candidatesCsv);
}
