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
        assertFalse(TinyAsrModelManager.shouldAcceptLidResult("en", 0.44f));
        assertFalse(TinyAsrModelManager.shouldAcceptLidResult("", 0.99f));
        assertFalse(TinyAsrModelManager.shouldAcceptLidResult(null, 0.99f));
        assertTrue(TinyAsrModelManager.shouldAcceptLidResult("ru", 0.45f));
        assertTrue(TinyAsrModelManager.shouldAcceptLidResult("ru", 0.7851f));
    }
}
