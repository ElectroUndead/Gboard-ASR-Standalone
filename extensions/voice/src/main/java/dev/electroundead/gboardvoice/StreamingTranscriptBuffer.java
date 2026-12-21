package dev.electroundead.gboardvoice;

import java.util.Locale;

/**
 * Pure-Java incremental buffer for experimental pseudo-streaming dictation.
 *
 * <p>Callers must invoke {@link #advanceSegments} and {@link #decodeFull} on a single worker
 * thread per session so segment boundaries and finalization cannot race.
 */
final class StreamingTranscriptBuffer {
    static final int SAMPLE_RATE = 16000;
    static final int MIN_TAIL_SAMPLES = SAMPLE_RATE / 5; // 200 ms
    static final int SEGMENT_TRIGGER_SAMPLES = 18 * SAMPLE_RATE; // 18 s
    static final int SEARCH_BACK_SAMPLES = 5 * SAMPLE_RATE; // search quiet split in [13s, 18s]
    static final int OVERLAP_SAMPLES = SAMPLE_RATE / 2; // 500 ms left context overlap
    static final int ENERGY_WINDOW_SAMPLES = 320; // 20 ms
    private static final int MAX_OVERLAP_WORDS = 8;

    interface Transcriber {
        String transcribe(float[] slice) throws Exception;
    }

    interface ChunkLogger {
        void onChunk(int chunkIndex, int fromSample, int toSample, int rawChars, int totalChars, long elapsedMs);
    }

    private int doneSamples = 0;
    private int chunkCount = 0;
    private String doneText = "";

    int getDoneSamples() {
        return doneSamples;
    }

    int getChunkCount() {
        return chunkCount;
    }

    String getDoneText() {
        return doneText;
    }

    /**
     * Finalizes any completed segments beyond {@link #SEGMENT_TRIGGER_SAMPLES} so live partial
     * decoding only re-runs on the short active tail.
     */
    void advanceSegments(float[] pcm, int validLength, Transcriber transcriber, ChunkLogger logger) throws Exception {
        if (pcm == null || validLength <= 0 || transcriber == null) {
            return;
        }
        int limit = Math.min(validLength, pcm.length);
        while (limit - doneSamples > SEGMENT_TRIGGER_SAMPLES) {
            int searchFrom = Math.max(doneSamples, doneSamples + SEGMENT_TRIGGER_SAMPLES - SEARCH_BACK_SAMPLES);
            int searchTo = Math.min(limit, doneSamples + SEGMENT_TRIGGER_SAMPLES);
            int cut = findQuietestSplitPoint(pcm, searchFrom, searchTo);
            if (cut <= doneSamples + MIN_TAIL_SAMPLES) {
                cut = searchTo;
            }
            int sliceStart = doneSamples > 0 ? Math.max(0, doneSamples - OVERLAP_SAMPLES) : 0;
            float[] slice = copySlice(pcm, sliceStart, cut);

            long t0 = System.currentTimeMillis();
            String raw = transcriber.transcribe(slice);
            long elapsed = System.currentTimeMillis() - t0;

            String trimmed = raw == null ? "" : raw.trim();
            doneText = mergeWithOverlap(doneText, trimmed);
            doneSamples = cut;
            chunkCount++;
            if (logger != null) {
                logger.onChunk(chunkCount, sliceStart, cut, trimmed.length(), doneText.length(), elapsed);
            }
        }
    }

    /**
     * Advances completed segments, decodes the active tail, and returns the merged transcript
     * without mutating {@code doneText} for the tail portion.
     */
    String decodeFull(float[] pcm, int validLength, Transcriber transcriber, ChunkLogger logger) throws Exception {
        if (pcm == null || validLength <= 0 || transcriber == null) {
            return doneText;
        }
        int limit = Math.min(validLength, pcm.length);
        advanceSegments(pcm, limit, transcriber, logger);
        if (limit - doneSamples < MIN_TAIL_SAMPLES) {
            return doneText;
        }
        int sliceStart = doneSamples > 0 ? Math.max(0, doneSamples - OVERLAP_SAMPLES) : 0;
        float[] tailSlice = copySlice(pcm, sliceStart, limit);
        String rawTail = transcriber.transcribe(tailSlice);
        String tailTrimmed = rawTail == null ? "" : rawTail.trim();
        return mergeWithOverlap(doneText, tailTrimmed);
    }

    static int findQuietestSplitPoint(float[] pcm, int from, int to) {
        int safeFrom = Math.max(0, from);
        int safeTo = Math.min(pcm.length, to);
        if (safeTo - safeFrom <= ENERGY_WINDOW_SAMPLES) {
            return safeTo;
        }
        int bestPos = safeTo;
        double bestEnergy = Double.MAX_VALUE;
        for (int pos = safeFrom; pos + ENERGY_WINDOW_SAMPLES <= safeTo; pos += ENERGY_WINDOW_SAMPLES) {
            double energy = 0.0;
            for (int i = 0; i < ENERGY_WINDOW_SAMPLES; i++) {
                float v = pcm[pos + i];
                energy += (double) v * (double) v;
            }
            if (energy < bestEnergy) {
                bestEnergy = energy;
                bestPos = pos + ENERGY_WINDOW_SAMPLES / 2;
            }
        }
        return bestPos;
    }

    /**
     * Joins {@code existing} and {@code incoming}, trimming any repeated boundary phrase produced
     * by the left audio overlap.
     */
    static String mergeWithOverlap(String existing, String incoming) {
        String a = existing == null ? "" : existing.trim().replaceAll("\\s+", " ");
        String b = incoming == null ? "" : incoming.trim().replaceAll("\\s+", " ");
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;

        String[] aWords = a.split(" ");
        String[] bWords = b.split(" ");
        int maxOverlap = Math.min(MAX_OVERLAP_WORDS, Math.min(aWords.length, bWords.length));
        int matched = 0;

        for (int len = maxOverlap; len >= 1; len--) {
            boolean allEqual = true;
            for (int i = 0; i < len; i++) {
                String aw = normalizeWord(aWords[aWords.length - len + i]);
                String bw = normalizeWord(bWords[i]);
                if (aw.isEmpty() || !aw.equals(bw)) {
                    allEqual = false;
                    break;
                }
            }
            if (allEqual) {
                matched = len;
                break;
            }
        }

        if (matched == 0) {
            return a + " " + b;
        }
        if (matched >= bWords.length) {
            return a;
        }
        StringBuilder sb = new StringBuilder(a);
        for (int i = matched; i < bWords.length; i++) {
            sb.append(' ').append(bWords[i]);
        }
        return sb.toString();
    }

    static String normalizeWord(String word) {
        if (word == null) return "";
        String lower = word.toLowerCase(Locale.ROOT);
        int start = 0;
        int end = lower.length();
        while (start < end && !Character.isLetterOrDigit(lower.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetterOrDigit(lower.charAt(end - 1))) {
            end--;
        }
        return lower.substring(start, end);
    }

    private static float[] copySlice(float[] pcm, int from, int to) {
        int len = Math.max(0, to - from);
        float[] slice = new float[len];
        if (len > 0) {
            System.arraycopy(pcm, from, slice, 0, len);
        }
        return slice;
    }
}
