package dev.electroundead.gboardvoice;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class VoicePanelConfigTest {

    @Test
    public void defaultConfigMatchesStandardGboardLayout() {
        VoicePanelConfig cfg = VoicePanelConfig.defaultConfig();
        assertEquals(VoicePanelConfig.PRESET_STANDARD, cfg.presetId);
        assertEquals(VoicePanelConfig.HEIGHT_STANDARD, cfg.heightPreset);
        assertTrue(cfg.showTopBar);
        assertTrue(cfg.showStatus);
        assertTrue(cfg.showWaveform);
        assertTrue(cfg.showTimer);
        assertTrue(cfg.showToolsRow);
        assertEquals(VoicePanelConfig.PAUSE_POS_RIGHT, cfg.pausePosition);
        assertEquals(VoicePanelConfig.PAUSE_SIZE_M, cfg.pauseSize);
        assertEquals(VoicePanelConfig.SURFACE_CARD, cfg.surfaceStyle);
        assertEquals(VoicePanelConfig.ACCENT_THEME, cfg.accentColor);
        assertEquals(
                Arrays.asList(
                        VoicePanelConfig.ACTION_SELECT,
                        VoicePanelConfig.ACTION_COPY,
                        VoicePanelConfig.ACTION_CLEAR,
                        VoicePanelConfig.ACTION_NEWLINE),
                cfg.row1);
        assertEquals(
                Arrays.asList(
                        VoicePanelConfig.ACTION_CANCEL,
                        VoicePanelConfig.ACTION_BACKSPACE_WORD,
                        VoicePanelConfig.ACTION_DONE),
                cfg.row2);
    }

    @Test
    public void presetsProduceDistinctValidLayouts() {
        VoicePanelConfig minimal = VoicePanelConfig.fromPreset(VoicePanelConfig.PRESET_MINIMAL);
        assertEquals(VoicePanelConfig.PRESET_MINIMAL, minimal.presetId);
        assertEquals(VoicePanelConfig.HEIGHT_COMPACT, minimal.heightPreset);
        assertFalse(minimal.showToolsRow);
        assertFalse(minimal.showStatus);
        assertEquals(VoicePanelConfig.PAUSE_POS_CENTER, minimal.pausePosition);
        assertEquals(VoicePanelConfig.SURFACE_CAPSULE, minimal.surfaceStyle);
        assertFalse(minimal.row2.isEmpty());

        VoicePanelConfig editor = VoicePanelConfig.fromPreset(VoicePanelConfig.PRESET_EDITOR);
        assertEquals(VoicePanelConfig.PRESET_EDITOR, editor.presetId);
        assertEquals(VoicePanelConfig.HEIGHT_TALL, editor.heightPreset);
        assertTrue(editor.row1.contains(VoicePanelConfig.ACTION_PASTE));
        assertTrue(editor.row2.contains(VoicePanelConfig.ACTION_LANGUAGE));

        VoicePanelConfig oneHand = VoicePanelConfig.fromPreset(VoicePanelConfig.PRESET_ONE_HAND);
        assertEquals(VoicePanelConfig.PRESET_ONE_HAND, oneHand.presetId);
        assertEquals(VoicePanelConfig.PAUSE_POS_RIGHT, oneHand.pausePosition);
        assertEquals(VoicePanelConfig.PAUSE_SIZE_L, oneHand.pauseSize);
        assertEquals(VoicePanelConfig.SURFACE_GLASS, oneHand.surfaceStyle);
        assertEquals(VoicePanelConfig.ACCENT_EMERALD, oneHand.accentColor);
    }

    @Test
    public void jsonRoundTripPreservesAllFields() {
        VoicePanelConfig original = VoicePanelConfig.fromPreset(VoicePanelConfig.PRESET_EDITOR);
        original.showTopBar = false;
        original.showTimer = false;
        original.pausePosition = VoicePanelConfig.PAUSE_POS_LEFT;
        original.pauseSize = VoicePanelConfig.PAUSE_SIZE_S;
        original.surfaceStyle = VoicePanelConfig.SURFACE_GLASS;
        original.accentColor = VoicePanelConfig.ACCENT_VIOLET;
        original.markCustom();

        String json = original.toJson();
        VoicePanelConfig restored = VoicePanelConfig.fromJson(json);

        assertEquals(original, restored);
        assertEquals(VoicePanelConfig.PRESET_CUSTOM, restored.presetId);
        assertFalse(restored.showTopBar);
        assertFalse(restored.showTimer);
        assertEquals(VoicePanelConfig.PAUSE_POS_LEFT, restored.pausePosition);
        assertEquals(VoicePanelConfig.PAUSE_SIZE_S, restored.pauseSize);
        assertEquals(VoicePanelConfig.SURFACE_GLASS, restored.surfaceStyle);
        assertEquals(VoicePanelConfig.ACCENT_VIOLET, restored.accentColor);
    }

    @Test
    public void malformedOrPartialJsonFallsBackCleanlyWithoutLockout() {
        assertEquals(VoicePanelConfig.defaultConfig(), VoicePanelConfig.fromJson(null));
        assertEquals(VoicePanelConfig.defaultConfig(), VoicePanelConfig.fromJson(""));
        assertEquals(VoicePanelConfig.defaultConfig(), VoicePanelConfig.fromJson("{not-json"));

        String hostile = "{"
                + "\"preset\":\"unknown_preset\","
                + "\"height\":\"giant\","
                + "\"pausePos\":\"floating\","
                + "\"pauseSize\":\"xxl\","
                + "\"surface\":\"wood\","
                + "\"accent\":\"neon\","
                + "\"row1\":[\"copy\",\"bogus\",\"copy\",\"paste\"],"
                + "\"row2\":[\"bogus\"]"
                + "}";
        VoicePanelConfig parsed = VoicePanelConfig.fromJson(hostile);
        assertEquals(VoicePanelConfig.PRESET_CUSTOM, parsed.presetId);
        assertEquals(VoicePanelConfig.HEIGHT_STANDARD, parsed.heightPreset);
        assertEquals(VoicePanelConfig.PAUSE_POS_RIGHT, parsed.pausePosition);
        assertEquals(VoicePanelConfig.PAUSE_SIZE_M, parsed.pauseSize);
        assertEquals(VoicePanelConfig.SURFACE_CARD, parsed.surfaceStyle);
        assertEquals(VoicePanelConfig.ACCENT_THEME, parsed.accentColor);
        assertEquals(Arrays.asList(VoicePanelConfig.ACTION_COPY, VoicePanelConfig.ACTION_PASTE), parsed.row1);
        assertEquals(Collections.singletonList(VoicePanelConfig.ACTION_DONE), parsed.row2);
    }

    @Test
    public void rowMutationsRespectBoundsLockoutGuardAndMarkCustom() {
        VoicePanelConfig cfg = VoicePanelConfig.defaultConfig();

        // Shift right then left
        int moved = cfg.moveAction(0, 0, 1);
        assertEquals(1, moved);
        assertEquals(VoicePanelConfig.ACTION_SELECT, cfg.row1.get(1));
        assertEquals(VoicePanelConfig.PRESET_CUSTOM, cfg.presetId);
        assertEquals(1, cfg.moveAction(0, 1, 99)); // out of bounds no-op

        // Replace action and reject duplicate in same row
        assertTrue(cfg.replaceAction(0, 0, VoicePanelConfig.ACTION_PASTE));
        assertEquals(VoicePanelConfig.ACTION_PASTE, cfg.row1.get(0));
        assertFalse(cfg.replaceAction(0, 0, VoicePanelConfig.ACTION_SELECT));

        // Add up to MAX_ROW_ACTIONS (6), reject duplicates and 7th item
        assertFalse(cfg.addAction(0, VoicePanelConfig.ACTION_PASTE));
        assertTrue(cfg.addAction(0, VoicePanelConfig.ACTION_SEND));
        assertTrue(cfg.addAction(0, VoicePanelConfig.ACTION_LANGUAGE));
        assertEquals(6, cfg.row1.size());
        assertFalse(cfg.addAction(0, VoicePanelConfig.ACTION_SETTINGS));

        // Row 1 can be emptied completely
        while (!cfg.row1.isEmpty()) {
            assertTrue(cfg.removeAction(0, 0));
        }
        assertTrue(cfg.row1.isEmpty());

        // Row 2 cannot remove its last remaining button (anti-lockout)
        assertTrue(cfg.removeAction(1, 0));
        assertTrue(cfg.removeAction(1, 0));
        assertEquals(1, cfg.row2.size());
        assertFalse(cfg.removeAction(1, 0));
        assertEquals(1, cfg.row2.size());
    }

    @Test
    public void copyIsDeepAndSummaryIncludesLabels() {
        VoicePanelConfig a = VoicePanelConfig.fromPreset(VoicePanelConfig.PRESET_ONE_HAND);
        VoicePanelConfig b = a.copy();
        b.removeAction(0, 0);
        assertNotEquals(a.row1, b.row1);
        assertEquals("Одна рука · Жидкое стекло · Изумруд", a.describeSummary());
    }

    @Test
    public void landscapeSplitDecisionAndAdaptiveBodyHeightWorkAcrossScreens() {
        assertFalse(VoicePanelEditorController.isLandscapeSplitDimensions(false, 393, 851));
        assertTrue(VoicePanelEditorController.isLandscapeSplitDimensions(true, 851, 393));
        assertTrue(VoicePanelEditorController.isLandscapeSplitDimensions(true, 780, 360));
        assertFalse(VoicePanelEditorController.isLandscapeSplitDimensions(false, 800, 1280));

        int landH = VoicePanelEditorController.computeBodyHeightDp(true, 393, false);
        assertTrue("Landscape editor body should stay compact enough to keep footer on screen", landH >= 112 && landH <= 184);
        int tightLandH = VoicePanelEditorController.computeBodyHeightDp(true, 320, true);
        assertEquals(146, tightLandH);

        int tallPortraitH = VoicePanelEditorController.computeBodyHeightDp(false, 851, false);
        assertEquals(226, tallPortraitH);
        int smallPortraitH = VoicePanelEditorController.computeBodyHeightDp(false, 600, false);
        assertEquals(180, smallPortraitH);
    }
}
