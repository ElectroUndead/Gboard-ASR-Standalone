package dev.electroundead.gboardvoice;

import org.junit.Test;

import static org.junit.Assert.*;

public class TinyAsrLidTest {

    @Test
    public void parseLidResultHandlesValidAndMalformedInputs() {
        assertNull(TinyAsrNative.parseLidResult(null));
        assertNull(TinyAsrNative.parseLidResult(""));
        assertNull(TinyAsrNative.parseLidResult("   "));

        TinyAsrNative.LidResult r1 = TinyAsrNative.parseLidResult("ru:0.9530");
        assertNotNull(r1);
        assertEquals("ru", r1.lang);
        assertEquals(0.9530f, r1.probability, 0.0001f);

        TinyAsrNative.LidResult r2 = TinyAsrNative.parseLidResult("uz-Latn:0.8125");
        assertNotNull(r2);
        assertEquals("uz-Latn", r2.lang);
        assertEquals(0.8125f, r2.probability, 0.0001f);

        TinyAsrNative.LidResult r3 = TinyAsrNative.parseLidResult("en");
        assertNotNull(r3);
        assertEquals("en", r3.lang);
        assertEquals(1.0f, r3.probability, 0.0001f);
    }

    @Test
    public void matchPackLanguageResolvesLocaleTagsAndSubtags() {
        TinyAsrModelManager.ModelPack ruEnUk = TinyAsrModelManager.findPack("en-ru-uk");
        assertEquals("ru", TinyAsrModelManager.matchPackLanguage(ruEnUk, "ru-RU"));
        assertEquals("en", TinyAsrModelManager.matchPackLanguage(ruEnUk, "en_US"));
        assertEquals("uk", TinyAsrModelManager.matchPackLanguage(ruEnUk, "uk-UA"));
        assertEquals("ru", TinyAsrModelManager.matchPackLanguage(ruEnUk, "de-DE")); // fallback to default

        TinyAsrModelManager.ModelPack uz = TinyAsrModelManager.findPack("uz");
        assertEquals("uz-Latn", TinyAsrModelManager.matchPackLanguage(uz, "uz"));
        assertEquals("uz-Cyrl", TinyAsrModelManager.matchPackLanguage(uz, "uz-Cyrl"));
        assertEquals("uz-Latn", TinyAsrModelManager.matchPackLanguage(uz, "uz_Latn_UZ"));
    }

    @Test
    public void formatTinyAsrLangLabelsMatchSwiftKeyConventions() {
        assertEquals("Авто·голос", VoiceSettings.formatTinyAsrLangShort(VoiceSettings.TINYASR_LANG_AUTO_VOICE));
        assertEquals("Авто·раскл.", VoiceSettings.formatTinyAsrLangShort(VoiceSettings.TINYASR_LANG_AUTO_LAYOUT));
        assertEquals("RU", VoiceSettings.formatTinyAsrLangShort("ru"));
        assertEquals("Авто (по голосу · TinyLID)", VoiceSettings.formatTinyAsrLangFull(VoiceSettings.TINYASR_LANG_AUTO_VOICE));
        assertEquals("Авто (по раскладке)", VoiceSettings.formatTinyAsrLangFull(VoiceSettings.TINYASR_LANG_AUTO_LAYOUT));
    }

    @Test
    public void shouldAcceptLidResultRejectsLowConfidenceNoise() {
        assertFalse(TinyAsrModelManager.shouldAcceptLidResult("uk", 0.0441f));
        assertFalse(TinyAsrModelManager.shouldAcceptLidResult("en", 0.21f));
        assertFalse(TinyAsrModelManager.shouldAcceptLidResult("", 0.99f));
        assertFalse(TinyAsrModelManager.shouldAcceptLidResult(null, 0.99f));
        assertTrue(TinyAsrModelManager.shouldAcceptLidResult("ky", 0.22f));
        assertTrue(TinyAsrModelManager.shouldAcceptLidResult("ky", 0.329f));
        assertTrue(TinyAsrModelManager.shouldAcceptLidResult("ru", 0.7851f));
    }

    @Test
    public void languageBundlePresetsAndStrictTinyLidFilterExcludeUnselectedNeighbors() {
        // Preset RU + KY requires en-ru-uk + kk-ky, and filters TinyLID strictly to [ru, ky] (excluding kk and uk!)
        java.util.List<String> ruKy = VoiceSettings.parseEnabledLangsCsv("ru, ky, ru");
        assertEquals(java.util.Arrays.asList("ru", "ky"), ruKy);
        assertEquals("ru,ky", VoiceSettings.formatEnabledLangsCsv(ruKy));

        java.util.List<TinyAsrModelManager.ModelPack> reqPacks =
                TinyAsrModelManager.resolveRequiredPacksForLanguages(ruKy);
        assertEquals(2, reqPacks.size());
        assertEquals("en-ru-uk", reqPacks.get(0).id);
        assertEquals("kk-ky", reqPacks.get(1).id);

        java.util.List<String> activeLangs = TinyAsrModelManager.filterEnabledLanguagesForRuntime(
                ruKy, reqPacks, reqPacks.get(0));
        assertEquals(java.util.Arrays.asList("ru", "ky"), activeLangs);
        assertArrayEquals(new String[]{"ru", "ky"},
                TinyAsrModelManager.collectLidCandidatesForLanguages(activeLangs));

        // Preset RU + UZ normalizes uz-Latn -> uz for tinylid.bin while keeping uz-Latn for ASR
        java.util.List<String> ruUz = java.util.Arrays.asList("ru", "uz-Latn");
        java.util.List<TinyAsrModelManager.ModelPack> reqUz =
                TinyAsrModelManager.resolveRequiredPacksForLanguages(ruUz);
        assertEquals(2, reqUz.size());
        assertEquals("uz", reqUz.get(1).id);
        assertArrayEquals(new String[]{"ru", "uz"},
                TinyAsrModelManager.collectLidCandidatesForLanguages(ruUz));
    }

    @Test
    public void multiPackRoutingResolvesRuEnUkPlusKkKyAndNormalizesLidCandidates() {
        java.util.Set<String> downloaded = new java.util.LinkedHashSet<>();
        downloaded.add("kk-ky");
        downloaded.add("en-ru-uk");
        java.util.List<TinyAsrModelManager.ModelPack> ready =
                TinyAsrModelManager.listReadyPacksFromIds("en-ru-uk", downloaded);

        assertEquals(2, ready.size());
        assertEquals("Primary pack must stay first", "en-ru-uk", ready.get(0).id);
        assertEquals("Secondary downloaded pack follows", "kk-ky", ready.get(1).id);

        // Combined TinyLID candidates include RU, EN, UK, KK, KY without duplicates
        String[] cands = TinyAsrModelManager.collectLidCandidatesForPacks(ready);
        assertArrayEquals(new String[]{"ru", "en", "uk", "kk", "ky"}, cands);

        // Language routing across packs
        assertArrayEquals(new String[]{"en-ru-uk", "ru"},
                TinyAsrModelManager.resolvePackAndLang(ready, ready.get(0), "ru-RU"));
        assertArrayEquals(new String[]{"en-ru-uk", "en"},
                TinyAsrModelManager.resolvePackAndLang(ready, ready.get(0), "en"));
        assertArrayEquals(new String[]{"kk-ky", "kk"},
                TinyAsrModelManager.resolvePackAndLang(ready, ready.get(0), "kk"));
        assertArrayEquals(new String[]{"kk-ky", "ky"},
                TinyAsrModelManager.resolvePackAndLang(ready, ready.get(0), "ky-KG"));
        // Unknown language falls back to primary pack default
        assertArrayEquals(new String[]{"en-ru-uk", "ru"},
                TinyAsrModelManager.resolvePackAndLang(ready, ready.get(0), "ja"));

        // Script subtags (uz-Latn/uz-Cyrl, zh-Hans/zh-Hant) normalize cleanly for tinylid.bin
        java.util.List<TinyAsrModelManager.ModelPack> withUzZh = java.util.Arrays.asList(
                TinyAsrModelManager.findPack("en-ru-uk"),
                TinyAsrModelManager.findPack("uz"),
                TinyAsrModelManager.findPack("zh"));
        assertArrayEquals(new String[]{"ru", "en", "uk", "uz", "zh"},
                TinyAsrModelManager.collectLidCandidatesForPacks(withUzZh));
        assertArrayEquals(new String[]{"uz", "uz-Latn"},
                TinyAsrModelManager.resolvePackAndLang(withUzZh, withUzZh.get(0), "uz"));
    }

    @Test
    public void autoFallbackPrefersEnabledBundleOverUnselectedKeyboardLayout() {
        java.util.List<String> ruUz = java.util.Arrays.asList("ru", "uz-Latn");
        // Keyboard layout is en_US, which is NOT in RU+UZ bundle -> must fall back to "ru", NOT "en"
        assertEquals("ru", TinyAsrModelManager.resolveFallbackLanguageForEnabled(ruUz, "en_US"));
        assertEquals("ru", TinyAsrModelManager.resolveFallbackLanguageForEnabled(ruUz, "ru-RU"));
        assertEquals("uz-Latn", TinyAsrModelManager.resolveFallbackLanguageForEnabled(ruUz, "uz_UZ"));
        assertEquals("ru", TinyAsrModelManager.resolveFallbackLanguageForEnabled(ruUz, null));
    }

    @Test
    public void hasValidFileHeaderValidatesTzfTinylidAndOnnxMagicBytes() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("tinyasr_hdr_test").toFile();
        try {
            java.io.File goodTzf = new java.io.File(dir, "en-ru-uk.tzf");
            java.nio.file.Files.write(goodTzf.toPath(), new byte[]{'T', 'Z', 'F', '3', 0, 1});
            assertTrue(TinyAsrModelManager.hasValidFileHeader(goodTzf));

            java.io.File badTzf = new java.io.File(dir, "uz.tzf");
            java.nio.file.Files.write(badTzf.toPath(), new byte[]{'<', 'h', 't', 'm', 'l', '>'});
            assertFalse(TinyAsrModelManager.hasValidFileHeader(badTzf));

            java.io.File goodLid = new java.io.File(dir, "tinylid.bin");
            java.nio.file.Files.write(goodLid.toPath(), new byte[]{'T', 'L', 'I', 'D', 1, 0});
            assertTrue(TinyAsrModelManager.hasValidFileHeader(goodLid));

            java.io.File badLid = new java.io.File(dir, "tinylid.bin.part");
            java.nio.file.Files.write(badLid.toPath(), new byte[]{0, 0, 0, 0});
            assertFalse(TinyAsrModelManager.hasValidFileHeader(badLid));

            java.io.File goodOnnx = new java.io.File(dir, "silero_vad.onnx");
            java.nio.file.Files.write(goodOnnx.toPath(), new byte[]{0x08, 0x08, 0x12, 0x06});
            assertTrue(TinyAsrModelManager.hasValidFileHeader(goodOnnx));

            java.io.File badOnnx = new java.io.File(dir, "silero_vad.onnx.part");
            java.nio.file.Files.write(badOnnx.toPath(), new byte[]{0x1f, (byte) 0x8b, 0x08, 0x00});
            assertFalse(TinyAsrModelManager.hasValidFileHeader(badOnnx));
        } finally {
            for (java.io.File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }
}
