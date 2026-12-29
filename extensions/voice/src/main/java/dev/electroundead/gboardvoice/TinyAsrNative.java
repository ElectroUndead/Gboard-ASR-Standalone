package dev.electroundead.gboardvoice;

import android.util.Log;

import java.io.File;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * JNI bridge to libgboard_tinyasr.so (dkaraush/tinyasr).
 * Supports multi-pack LRU cached model loading (up to 2 packs warm in RAM for instant
 * TinyLID switching across packs like en-ru-uk + kk-ky), full-context file transcription,
 * and live streaming sessions.
 */
public final class TinyAsrNative {
    private static final String TAG = "GboardVoice.TinyASR";
    private static final int DEFAULT_BEAM = 0; // 0 = TinyASR default (beam=4)
    static final int MAX_CACHED_MODELS = 2;

    private static volatile boolean sLibLoaded = false;
    private static volatile Throwable sLibError = null;

    private static final class LoadedModel {
        final long handle;
        final String key;
        final String[] languages;

        LoadedModel(long handle, String key, String[] languages) {
            this.handle = handle;
            this.key = key;
            this.languages = languages != null ? languages : new String[0];
        }
    }

    private static final Object LOCK = new Object();
    private static final LinkedHashMap<String, LoadedModel> MODEL_CACHE =
            new LinkedHashMap<>(4, 0.75f, true);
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
        String key = buildCacheKey(asrFile, vadFile, clampThreads(threads));
        synchronized (LOCK) {
            return MODEL_CACHE.containsKey(key);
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
            LoadedModel model = ensureHandleLocked(asrFile, vadFile, effectiveThreads);
            String effectiveLang = resolveLanguageLocked(model.languages, lang);
            String chunksJson = nativeTranscribeFile(model.handle, pcm, effectiveLang, DEFAULT_BEAM);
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
            LoadedModel model = ensureHandleLocked(asrFile, vadFile, effectiveThreads);
            String effectiveLang = resolveLanguageLocked(model.languages, lang);
            long sessionHandle = nativeSessionOpen(model.handle, effectiveLang, DEFAULT_BEAM, false);
            if (sessionHandle == 0L) {
                throw new IllegalStateException("Не удалось запустить стриминг TinyASR");
            }
            return new LiveSession(sessionHandle, model.handle);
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
                if (sessionHandle == 0L || !isHandleAliveLocked(modelHandle)) {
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
                    if (isHandleAliveLocked(modelHandle)) {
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
            for (LoadedModel m : MODEL_CACHE.values()) {
                if (m != null && m.handle != 0L) {
                    nativeClose(m.handle);
                }
            }
            MODEL_CACHE.clear();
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

    private static String buildCacheKey(File asrFile, File vadFile, int effectiveThreads) {
        return asrFile.getAbsolutePath() + "\0" + vadFile.getAbsolutePath() + "\0" + effectiveThreads;
    }

    private static boolean isHandleAliveLocked(long modelHandle) {
        if (modelHandle == 0L) return false;
        for (LoadedModel m : MODEL_CACHE.values()) {
            if (m != null && m.handle == modelHandle) return true;
        }
        return false;
    }

    private static LoadedModel ensureHandleLocked(File asrFile, File vadFile, int effectiveThreads) {
        String key = buildCacheKey(asrFile, vadFile, effectiveThreads);
        LoadedModel cached = MODEL_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        while (MODEL_CACHE.size() >= MAX_CACHED_MODELS) {
            Iterator<Map.Entry<String, LoadedModel>> it = MODEL_CACHE.entrySet().iterator();
            if (!it.hasNext()) break;
            Map.Entry<String, LoadedModel> eldest = it.next();
            it.remove();
            LoadedModel evicted = eldest.getValue();
            if (evicted != null && evicted.handle != 0L) {
                nativeClose(evicted.handle);
                Log.i(TAG, "Evicted TinyASR cached model to respect LRU cap (" + MAX_CACHED_MODELS + ")");
            }
        }
        long t0 = System.currentTimeMillis();
        long h = nativeOpen(asrFile.getAbsolutePath(), vadFile.getAbsolutePath(), effectiveThreads);
        if (h == 0L) {
            throw new IllegalStateException("Не удалось загрузить модель TinyASR: " + asrFile.getName());
        }
        String[] langs = nativeGetLanguages(h);
        LoadedModel created = new LoadedModel(h, key, langs);
        MODEL_CACHE.put(key, created);
        Log.i(TAG, "Loaded TinyASR " + asrFile.getName() + " in " + (System.currentTimeMillis() - t0)
                + "ms (cached=" + MODEL_CACHE.size() + ")");
        return created;
    }

    private static String resolveLanguageLocked(String[] loadedLanguages, String requestedLang) {
        if (loadedLanguages == null || loadedLanguages.length == 0) {
            return (requestedLang == null || requestedLang.trim().isEmpty()) ? "ru" : requestedLang.trim();
        }
        if (requestedLang != null && !requestedLang.trim().isEmpty()) {
            String req = requestedLang.trim().toLowerCase(Locale.US);
            for (String code : loadedLanguages) {
                if (code != null && code.toLowerCase(Locale.US).equals(req)) {
                    return code;
                }
            }
            String prefix = req + "-";
            for (String code : loadedLanguages) {
                if (code != null && code.toLowerCase(Locale.US).startsWith(prefix)) {
                    return code;
                }
            }
        }
        return loadedLanguages[0];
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
