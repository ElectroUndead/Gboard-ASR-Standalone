package dev.electroundead.gboardvoice;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class VoiceSettingsBackupTest {

    @Test
    public void panelConfigRoundTripsThroughVoiceSettingsBackupJson() throws Exception {
        VoicePanelConfig cfg = VoicePanelConfig.fromPreset(VoicePanelConfig.PRESET_ONE_HAND);
        cfg.showTopBar = false;
        cfg.addAction(0, VoicePanelConfig.ACTION_LANGUAGE);

        JSONObject root = new JSONObject();
        VoiceSettingsBackup.writePanelConfig(root, cfg);

        assertTrue(root.has(VoiceSettings.KEY_PANEL_CONFIG));
        VoicePanelConfig restored = VoiceSettingsBackup.readPanelConfig(root);
        assertNotNull(restored);
        assertEquals(cfg, restored);
    }

    @Test
    public void legacyV1BackupWithoutPanelConfigReturnsNullWithoutError() throws Exception {
        JSONObject legacyRoot = new JSONObject("{\"schema\":1,\"provider\":\"gigaam_dev\"}");
        assertNull(VoiceSettingsBackup.readPanelConfig(legacyRoot));
    }

    @Test
    public void corruptedPanelConfigInBackupFallsBackToDefaultSafely() throws Exception {
        JSONObject broken = new JSONObject();
        broken.put(VoiceSettings.KEY_PANEL_CONFIG, "{broken");
        VoicePanelConfig restored = VoiceSettingsBackup.readPanelConfig(broken);
        assertEquals(VoicePanelConfig.defaultConfig(), restored);
    }
}
