package dev.electroundead.gboardvoice;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java data model for the customizable Gboard ASR dictation panel.
 * Keeps zero Android framework dependencies so every preset, mutation, and JSON
 * round-trip can be verified directly in JVM unit tests.
 */
public final class VoicePanelConfig {
    public static final int SCHEMA_VERSION = 1;
    public static final int MAX_ROW_ACTIONS = 6;

    // Action IDs (15 real working Gboard ASR actions)
    public static final String ACTION_SELECT = "select";
    public static final String ACTION_COPY = "copy";
    public static final String ACTION_PASTE = "paste";
    public static final String ACTION_CLEAR = "clear";
    public static final String ACTION_CLEAR_ALL = "clear_all";
    public static final String ACTION_LANGUAGE = "language";
    public static final String ACTION_ENGINE = "engine";
    public static final String ACTION_INSERT_TARGET = "insert_target";
    public static final String ACTION_NEWLINE = "newline";
    public static final String ACTION_SEND = "send";
    public static final String ACTION_PUNCTUATION = "punctuation";
    public static final String ACTION_BACKSPACE_WORD = "backspace_word";
    public static final String ACTION_CANCEL = "cancel";
    public static final String ACTION_DONE = "done";
    public static final String ACTION_SETTINGS = "settings";

    // Presets
    public static final String PRESET_STANDARD = "standard";
    public static final String PRESET_MINIMAL = "minimal";
    public static final String PRESET_EDITOR = "editor";
    public static final String PRESET_ONE_HAND = "one_hand";
    public static final String PRESET_CUSTOM = "custom";

    public static final String[] PRESET_IDS = {
            PRESET_STANDARD, PRESET_MINIMAL, PRESET_EDITOR, PRESET_ONE_HAND
    };

    // Heights
    public static final String HEIGHT_COMPACT = "compact";
    public static final String HEIGHT_STANDARD = "standard";
    public static final String HEIGHT_TALL = "tall";

    public static final String[] HEIGHT_IDS = {
            HEIGHT_COMPACT, HEIGHT_STANDARD, HEIGHT_TALL
    };

    // Pause position
    public static final String PAUSE_POS_LEFT = "left";
    public static final String PAUSE_POS_CENTER = "center";
    public static final String PAUSE_POS_RIGHT = "right";

    public static final String[] PAUSE_POS_IDS = {
            PAUSE_POS_LEFT, PAUSE_POS_CENTER, PAUSE_POS_RIGHT
    };

    // Pause size
    public static final String PAUSE_SIZE_S = "s";
    public static final String PAUSE_SIZE_M = "m";
    public static final String PAUSE_SIZE_L = "l";

    public static final String[] PAUSE_SIZE_IDS = {
            PAUSE_SIZE_S, PAUSE_SIZE_M, PAUSE_SIZE_L
    };

    // Surface style
    public static final String SURFACE_CARD = "card";
    public static final String SURFACE_GLASS = "glass";
    public static final String SURFACE_CAPSULE = "capsule";

    public static final String[] SURFACE_IDS = {
            SURFACE_CARD, SURFACE_GLASS, SURFACE_CAPSULE
    };

    // Accent colors
    public static final String ACCENT_THEME = "theme";
    public static final String ACCENT_RED = "red";
    public static final String ACCENT_BLUE = "blue";
    public static final String ACCENT_EMERALD = "emerald";
    public static final String ACCENT_VIOLET = "violet";
    public static final String ACCENT_AMBER = "amber";

    public static final String[] ACCENT_IDS = {
            ACCENT_THEME, ACCENT_RED, ACCENT_BLUE, ACCENT_EMERALD, ACCENT_VIOLET, ACCENT_AMBER
    };

    public static final class ActionMeta {
        public final String id;
        public final String label;
        public final String shortLabel;
        public final boolean compactIcon;
        public final boolean primaryAccent;

        public ActionMeta(String id, String label, String shortLabel, boolean compactIcon, boolean primaryAccent) {
            this.id = id;
            this.label = label;
            this.shortLabel = shortLabel;
            this.compactIcon = compactIcon;
            this.primaryAccent = primaryAccent;
        }
    }

    public static final ActionMeta[] ALL_ACTIONS = {
            new ActionMeta(ACTION_SELECT, "Выделить", "Выделить", false, false),
            new ActionMeta(ACTION_COPY, "Копировать", "Копировать", false, false),
            new ActionMeta(ACTION_PASTE, "Вставить", "Вставить", false, false),
            new ActionMeta(ACTION_CLEAR, "Стереть", "Стереть", false, false),
            new ActionMeta(ACTION_CLEAR_ALL, "Очистить всё", "Очистить", false, false),
            new ActionMeta(ACTION_LANGUAGE, "Язык", "Язык", false, false),
            new ActionMeta(ACTION_ENGINE, "Движок", "Движок", false, false),
            new ActionMeta(ACTION_INSERT_TARGET, "В поле / В окно", "В поле", false, false),
            new ActionMeta(ACTION_NEWLINE, "Перенос строки", "\u21b5", true, false),
            new ActionMeta(ACTION_SEND, "Отправить", "Отправить", false, false),
            new ActionMeta(ACTION_PUNCTUATION, "Точка / Запятая", ". ,", false, false),
            new ActionMeta(ACTION_BACKSPACE_WORD, "Удалить слово", "\u232b", true, false),
            new ActionMeta(ACTION_CANCEL, "Отмена", "Отмена", false, false),
            new ActionMeta(ACTION_DONE, "Готово", "Готово", false, true),
            new ActionMeta(ACTION_SETTINGS, "Настройки", "Настройки", false, false)
    };

    private static final Map<String, ActionMeta> ACTION_MAP = new LinkedHashMap<>();

    static {
        for (ActionMeta meta : ALL_ACTIONS) {
            ACTION_MAP.put(meta.id, meta);
        }
    }

    public String presetId = PRESET_STANDARD;
    public String heightPreset = HEIGHT_STANDARD;
    public boolean showTopBar = true;
    public boolean showStatus = true;
    public boolean showWaveform = true;
    public boolean showTimer = true;
    public boolean showToolsRow = true;
    public String pausePosition = PAUSE_POS_RIGHT;
    public String pauseSize = PAUSE_SIZE_M;
    public String surfaceStyle = SURFACE_CARD;
    public String accentColor = ACCENT_THEME;
    public final List<String> row1 = new ArrayList<>();
    public final List<String> row2 = new ArrayList<>();

    public VoicePanelConfig() {
        applyPreset(PRESET_STANDARD);
    }

    public static VoicePanelConfig defaultConfig() {
        return fromPreset(PRESET_STANDARD);
    }

    public static VoicePanelConfig fromPreset(String presetId) {
        VoicePanelConfig cfg = new VoicePanelConfig();
        cfg.applyPreset(presetId);
        return cfg;
    }

    public void applyPreset(String id) {
        row1.clear();
        row2.clear();
        if (PRESET_MINIMAL.equals(id)) {
            presetId = PRESET_MINIMAL;
            heightPreset = HEIGHT_COMPACT;
            showTopBar = true;
            showStatus = false;
            showWaveform = true;
            showTimer = true;
            showToolsRow = false;
            pausePosition = PAUSE_POS_CENTER;
            pauseSize = PAUSE_SIZE_M;
            surfaceStyle = SURFACE_CAPSULE;
            accentColor = ACCENT_THEME;
            row2.addAll(Arrays.asList(ACTION_CANCEL, ACTION_DONE));
        } else if (PRESET_EDITOR.equals(id)) {
            presetId = PRESET_EDITOR;
            heightPreset = HEIGHT_TALL;
            showTopBar = true;
            showStatus = true;
            showWaveform = true;
            showTimer = true;
            showToolsRow = true;
            pausePosition = PAUSE_POS_RIGHT;
            pauseSize = PAUSE_SIZE_M;
            surfaceStyle = SURFACE_CARD;
            accentColor = ACCENT_BLUE;
            row1.addAll(Arrays.asList(
                    ACTION_SELECT, ACTION_COPY, ACTION_PASTE, ACTION_CLEAR, ACTION_PUNCTUATION));
            row2.addAll(Arrays.asList(
                    ACTION_CANCEL, ACTION_BACKSPACE_WORD, ACTION_LANGUAGE, ACTION_NEWLINE, ACTION_DONE));
        } else if (PRESET_ONE_HAND.equals(id)) {
            presetId = PRESET_ONE_HAND;
            heightPreset = HEIGHT_STANDARD;
            showTopBar = true;
            showStatus = true;
            showWaveform = true;
            showTimer = true;
            showToolsRow = true;
            pausePosition = PAUSE_POS_RIGHT;
            pauseSize = PAUSE_SIZE_L;
            surfaceStyle = SURFACE_GLASS;
            accentColor = ACCENT_EMERALD;
            row1.addAll(Arrays.asList(ACTION_PASTE, ACTION_CLEAR, ACTION_NEWLINE, ACTION_SEND));
            row2.addAll(Arrays.asList(ACTION_BACKSPACE_WORD, ACTION_DONE));
        } else {
            presetId = PRESET_STANDARD;
            heightPreset = HEIGHT_STANDARD;
            showTopBar = true;
            showStatus = true;
            showWaveform = true;
            showTimer = true;
            showToolsRow = true;
            pausePosition = PAUSE_POS_RIGHT;
            pauseSize = PAUSE_SIZE_M;
            surfaceStyle = SURFACE_CARD;
            accentColor = ACCENT_THEME;
            row1.addAll(Arrays.asList(ACTION_SELECT, ACTION_COPY, ACTION_CLEAR, ACTION_NEWLINE));
            row2.addAll(Arrays.asList(ACTION_CANCEL, ACTION_BACKSPACE_WORD, ACTION_DONE));
        }
    }

    public VoicePanelConfig copy() {
        VoicePanelConfig c = new VoicePanelConfig();
        c.presetId = this.presetId;
        c.heightPreset = this.heightPreset;
        c.showTopBar = this.showTopBar;
        c.showStatus = this.showStatus;
        c.showWaveform = this.showWaveform;
        c.showTimer = this.showTimer;
        c.showToolsRow = this.showToolsRow;
        c.pausePosition = this.pausePosition;
        c.pauseSize = this.pauseSize;
        c.surfaceStyle = this.surfaceStyle;
        c.accentColor = this.accentColor;
        c.row1.clear();
        c.row1.addAll(this.row1);
        c.row2.clear();
        c.row2.addAll(this.row2);
        return c;
    }

    public List<String> getRow(int rowIndex) {
        return rowIndex == 0 ? row1 : row2;
    }

    public void markCustom() {
        presetId = PRESET_CUSTOM;
    }

    public int moveAction(int rowIndex, int index, int delta) {
        List<String> row = getRow(rowIndex);
        if (index < 0 || index >= row.size()) return index;
        int target = index + delta;
        if (target < 0 || target >= row.size() || target == index) return index;
        Collections.swap(row, index, target);
        markCustom();
        return target;
    }

    public boolean replaceAction(int rowIndex, int index, String newActionId) {
        if (!isValidAction(newActionId)) return false;
        List<String> row = getRow(rowIndex);
        if (index < 0 || index >= row.size()) return false;
        if (newActionId.equals(row.get(index))) return false;
        if (row.contains(newActionId)) return false;
        row.set(index, newActionId);
        markCustom();
        return true;
    }

    public boolean removeAction(int rowIndex, int index) {
        List<String> row = getRow(rowIndex);
        if (index < 0 || index >= row.size()) return false;
        if (rowIndex == 1 && row.size() <= 1) return false;
        row.remove(index);
        markCustom();
        return true;
    }

    public boolean canAddAction(int rowIndex, String actionId) {
        if (!isValidAction(actionId)) return false;
        List<String> row = getRow(rowIndex);
        return row.size() < MAX_ROW_ACTIONS && !row.contains(actionId);
    }

    public boolean addAction(int rowIndex, String actionId) {
        if (!canAddAction(rowIndex, actionId)) return false;
        getRow(rowIndex).add(actionId);
        markCustom();
        return true;
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("v", SCHEMA_VERSION);
            obj.put("preset", presetId);
            obj.put("height", heightPreset);
            obj.put("showTopBar", showTopBar);
            obj.put("showStatus", showStatus);
            obj.put("showWaveform", showWaveform);
            obj.put("showTimer", showTimer);
            obj.put("showToolsRow", showToolsRow);
            obj.put("pausePos", pausePosition);
            obj.put("pauseSize", pauseSize);
            obj.put("surface", surfaceStyle);
            obj.put("accent", accentColor);
            obj.put("row1", new JSONArray(row1));
            obj.put("row2", new JSONArray(row2));
            return obj.toString();
        } catch (Throwable ignored) {
            return "{}";
        }
    }

    public static VoicePanelConfig fromJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            return defaultConfig();
        }
        try {
            JSONObject obj = new JSONObject(json);
            VoicePanelConfig cfg = defaultConfig();
            if (obj.has("preset")) {
                cfg.presetId = normalizePreset(obj.optString("preset", PRESET_CUSTOM));
            }
            if (obj.has("height")) {
                cfg.heightPreset = normalizeEnum(obj.optString("height", HEIGHT_STANDARD), HEIGHT_IDS, HEIGHT_STANDARD);
            }
            if (obj.has("showTopBar")) cfg.showTopBar = obj.optBoolean("showTopBar", true);
            if (obj.has("showStatus")) cfg.showStatus = obj.optBoolean("showStatus", true);
            if (obj.has("showWaveform")) cfg.showWaveform = obj.optBoolean("showWaveform", true);
            if (obj.has("showTimer")) cfg.showTimer = obj.optBoolean("showTimer", true);
            if (obj.has("showToolsRow")) cfg.showToolsRow = obj.optBoolean("showToolsRow", true);
            if (obj.has("pausePos")) {
                cfg.pausePosition = normalizeEnum(obj.optString("pausePos", PAUSE_POS_RIGHT), PAUSE_POS_IDS, PAUSE_POS_RIGHT);
            }
            if (obj.has("pauseSize")) {
                cfg.pauseSize = normalizeEnum(obj.optString("pauseSize", PAUSE_SIZE_M), PAUSE_SIZE_IDS, PAUSE_SIZE_M);
            }
            if (obj.has("surface")) {
                cfg.surfaceStyle = normalizeEnum(obj.optString("surface", SURFACE_CARD), SURFACE_IDS, SURFACE_CARD);
            }
            if (obj.has("accent")) {
                cfg.accentColor = normalizeEnum(obj.optString("accent", ACCENT_THEME), ACCENT_IDS, ACCENT_THEME);
            }
            if (obj.has("row1")) {
                cfg.row1.clear();
                parseActionRow(obj.optJSONArray("row1"), cfg.row1);
            }
            if (obj.has("row2")) {
                cfg.row2.clear();
                parseActionRow(obj.optJSONArray("row2"), cfg.row2);
                if (cfg.row2.isEmpty()) {
                    cfg.row2.add(ACTION_DONE);
                }
            }
            return cfg;
        } catch (Throwable ignored) {
            return defaultConfig();
        }
    }

    private static void parseActionRow(JSONArray arr, List<String> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length() && out.size() < MAX_ROW_ACTIONS; i++) {
            String action = arr.optString(i, "");
            if (isValidAction(action) && !out.contains(action)) {
                out.add(action);
            }
        }
    }

    private static String normalizePreset(String value) {
        if (PRESET_STANDARD.equals(value)
                || PRESET_MINIMAL.equals(value)
                || PRESET_EDITOR.equals(value)
                || PRESET_ONE_HAND.equals(value)) {
            return value;
        }
        return PRESET_CUSTOM;
    }

    private static String normalizeEnum(String value, String[] allowed, String fallback) {
        if (value != null) {
            for (String item : allowed) {
                if (item.equals(value)) return item;
            }
        }
        return fallback;
    }

    public static boolean isValidAction(String actionId) {
        return actionId != null && ACTION_MAP.containsKey(actionId);
    }

    public static ActionMeta getActionMeta(String actionId) {
        ActionMeta meta = actionId == null ? null : ACTION_MAP.get(actionId);
        return meta != null ? meta : ACTION_MAP.get(ACTION_DONE);
    }

    public static String getPresetLabel(String presetId) {
        if (PRESET_MINIMAL.equals(presetId)) return "Минимализм";
        if (PRESET_EDITOR.equals(presetId)) return "Редактор";
        if (PRESET_ONE_HAND.equals(presetId)) return "Одна рука";
        if (PRESET_CUSTOM.equals(presetId)) return "Своя";
        return "Стандарт";
    }

    public static String getHeightLabel(String heightPreset) {
        if (HEIGHT_COMPACT.equals(heightPreset)) return "Компактная";
        if (HEIGHT_TALL.equals(heightPreset)) return "Высокая";
        return "Стандартная";
    }

    public static String getPausePosLabel(String pos) {
        if (PAUSE_POS_LEFT.equals(pos)) return "Слева";
        if (PAUSE_POS_CENTER.equals(pos)) return "По центру";
        return "Справа";
    }

    public static String getPauseSizeLabel(String size) {
        if (PAUSE_SIZE_S.equals(size)) return "S";
        if (PAUSE_SIZE_L.equals(size)) return "L";
        return "M";
    }

    public static String getSurfaceLabel(String surfaceStyle) {
        if (SURFACE_GLASS.equals(surfaceStyle)) return "Жидкое стекло";
        if (SURFACE_CAPSULE.equals(surfaceStyle)) return "Капсула";
        return "Карточка";
    }

    public static String getAccentLabel(String accentColor) {
        if (ACCENT_RED.equals(accentColor)) return "Красный";
        if (ACCENT_BLUE.equals(accentColor)) return "Синий";
        if (ACCENT_EMERALD.equals(accentColor)) return "Изумруд";
        if (ACCENT_VIOLET.equals(accentColor)) return "Фиолетовый";
        if (ACCENT_AMBER.equals(accentColor)) return "Янтарный";
        return "В тон темы";
    }

    public String describeSummary() {
        return getPresetLabel(presetId)
                + " \u00b7 " + getSurfaceLabel(surfaceStyle)
                + " \u00b7 " + getAccentLabel(accentColor);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof VoicePanelConfig)) return false;
        VoicePanelConfig that = (VoicePanelConfig) o;
        return showTopBar == that.showTopBar
                && showStatus == that.showStatus
                && showWaveform == that.showWaveform
                && showTimer == that.showTimer
                && showToolsRow == that.showToolsRow
                && Objects.equals(presetId, that.presetId)
                && Objects.equals(heightPreset, that.heightPreset)
                && Objects.equals(pausePosition, that.pausePosition)
                && Objects.equals(pauseSize, that.pauseSize)
                && Objects.equals(surfaceStyle, that.surfaceStyle)
                && Objects.equals(accentColor, that.accentColor)
                && Objects.equals(row1, that.row1)
                && Objects.equals(row2, that.row2);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                presetId, heightPreset, showTopBar, showStatus, showWaveform, showTimer,
                showToolsRow, pausePosition, pauseSize, surfaceStyle, accentColor, row1, row2);
    }
}
