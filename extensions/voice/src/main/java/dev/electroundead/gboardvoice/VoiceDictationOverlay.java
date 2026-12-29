package dev.electroundead.gboardvoice;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.util.DisplayMetrics;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Dynamic Gboard ASR dictation modal with live in-panel customization editor.
 * Preserves the lightweight compact spacebar push-to-talk overlay unchanged.
 */
public final class VoiceDictationOverlay {
    private static final String TAG_MODAL = "gigaam_dictation_modal";
    private static final String TAG_TITLE = "gigaam_dictation_title";
    private static final String TAG_STATUS = "gigaam_dictation_status";
    private static final String TAG_TIMER = "gigaam_dictation_timer";
    private static final String TAG_PREVIEW = "gigaam_dictation_preview";
    private static final String TAG_PREVIEW_SCROLL = "gigaam_dictation_preview_scroll";
    private static final String TAG_LEVEL = "gigaam_dictation_level";
    private static final String TAG_WAVEFORM = "gigaam_dictation_waveform";
    private static final String TAG_PAUSE_BOX = "gigaam_dictation_pause_box";
    private static final String TAG_PAUSE_ICON = "gigaam_dictation_pause_icon";
    private static final String TAG_COPY_BTN = "gigaam_dictation_copy_btn";
    private static final String TAG_LANG_BTN = "gigaam_dictation_lang_btn";
    private static final String TAG_PTT_HINT = "gigaam_dictation_ptt_hint";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static boolean sStreamMode = false;
    private static boolean sLocalStreamSupported = false;
    private static boolean sDirectEditorInsert = false;
    private static boolean sPaused = false;
    private static long sElapsedMs = 0L;
    private static String sStatusText = "";
    private static String sTranscriptText = "";
    private static boolean sEditMode = false;
    private static VoicePanelEditorController sEditorController = null;
    private static PopupWindow sActivePopup = null;
    private static View sPopupHost = null;
    private static View.OnAttachStateChangeListener sHostDetachListener = null;
    private static View.OnLayoutChangeListener sHostLayoutListener = null;
    private static Runnable sPendingReattachRunnable = null;
    private static int sRenderedOrientation = Configuration.ORIENTATION_UNDEFINED;
    private static int sRenderedWidthPx = 0;

    private VoiceDictationOverlay() {}

    public static void show(InputMethodService ims) {
        show(ims, false, true, false, false);
    }

    public static void show(InputMethodService ims, boolean streamMode, boolean localStreamSupported) {
        show(ims, streamMode, localStreamSupported, false, false);
    }

    public static void show(InputMethodService ims, boolean streamMode, boolean localStreamSupported, boolean pushToTalk) {
        show(ims, streamMode, localStreamSupported,
                localStreamSupported && VoiceSettings.isDirectEditorInsert(ims), pushToTalk);
    }

    public static void show(
            InputMethodService ims,
            boolean streamMode,
            boolean localStreamSupported,
            boolean directEditorInsert,
            boolean pushToTalk) {
        if (ims == null) return;
        MAIN.post(() -> {
            try {
                if (pushToTalk) {
                    sEditMode = false;
                    sEditorController = null;
                    dismissActivePopup();
                    Dialog window = ims.getWindow();
                    if (window == null || window.getWindow() == null) return;
                    View decorView = window.getWindow().getDecorView();
                    if (!(decorView instanceof ViewGroup)) return;
                    ViewGroup decor = (ViewGroup) decorView;
                    removeExistingModal(decor);
                    FrameLayout host = findBestFrameHost(decor);
                    if (host == null) return;
                    showCompactPushToTalk(ims, host, streamMode && localStreamSupported);
                    return;
                }

                sStreamMode = streamMode;
                sLocalStreamSupported = localStreamSupported;
                sDirectEditorInsert = directEditorInsert;
                sPaused = VoiceRuntime.isPaused();
                sElapsedMs = VoiceRuntime.getElapsedMs();
                sTranscriptText = "";
                sStatusText = !directEditorInsert ? "Слушаю…" : "Говорите…";
                sEditMode = false;
                sEditorController = null;
                renderDynamicModal(ims, VoiceSettings.getPanelConfig(ims));
            } catch (Throwable ignored) {}
        });
    }

    public static void refreshLiveHeader(InputMethodService ims) {
        if (ims == null) return;
        MAIN.post(() -> {
            try {
                View modal = findModal(ims);
                if (modal == null) return;
                String provider = VoiceSettings.getProvider(ims);
                View title = modal.findViewWithTag(TAG_TITLE);
                if (title instanceof TextView) {
                    ((TextView) title).setText(formatProviderShort(ims, provider) + " \u25be");
                }
                View langBtn = modal.findViewWithTag(TAG_LANG_BTN);
                if (langBtn instanceof TextView) {
                    ((TextView) langBtn).setText(formatLanguageButtonLabel(ims));
                }
            } catch (Throwable ignored) {}
        });
    }

    private static void enterEditMode(InputMethodService ims) {
        if (ims == null || sEditMode) return;
        VoiceRuntime.setPausedFromOverlay(true);
        sPaused = true;
        sStatusText = "На паузе · Редактор панели";
        sEditMode = true;
        VoicePanelConfig current = VoiceSettings.getPanelConfig(ims);
        sEditorController = new VoicePanelEditorController(current, new VoicePanelEditorController.Callbacks() {
            @Override
            public void onDraftChanged() {
                if (sEditMode && sEditorController != null) {
                    renderDynamicModal(ims, sEditorController.getDraft());
                }
            }

            @Override
            public void onSave(VoicePanelConfig config) {
                VoiceSettings.setPanelConfig(ims, config);
                sEditMode = false;
                sEditorController = null;
                sStatusText = sPaused ? "На паузе" : "Слушаю…";
                renderDynamicModal(ims, VoiceSettings.getPanelConfig(ims));
                Toast.makeText(ims, "Панель диктовки сохранена", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onCancel() {
                sEditMode = false;
                sEditorController = null;
                sStatusText = sPaused ? "На паузе" : "Слушаю…";
                renderDynamicModal(ims, VoiceSettings.getPanelConfig(ims));
            }
        });
        renderDynamicModal(ims, sEditorController.getDraft());
    }

    private static void renderDynamicModal(InputMethodService ims, VoicePanelConfig cfg) {
        Dialog window = ims.getWindow();
        if (window == null || window.getWindow() == null) return;
        View decorView = window.getWindow().getDecorView();
        if (!(decorView instanceof ViewGroup)) return;
        ViewGroup decor = (ViewGroup) decorView;
        dismissActivePopup();
        removeExistingModal(decor);
        FrameLayout host = findBestFrameHost(decor);
        if (host == null) return;

        VoicePanelTheme.Palette p = VoicePanelTheme.resolvePalette(ims, cfg);
        VoicePanelTheme.Dimensions dim = VoicePanelTheme.resolveDimensions(cfg);

        FrameLayout modal = new FrameLayout(ims);
        modal.setTag(TAG_MODAL);
        modal.setClickable(false);
        modal.setFocusable(false);

        LinearLayout outerSheet = new LinearLayout(ims);
        outerSheet.setOrientation(LinearLayout.VERTICAL);
        outerSheet.setClickable(sEditMode);
        outerSheet.setFocusable(false);

        // IME-attached PopupWindow is already positioned above the navigation bar;
        // adding bottomInset inside it would create double dead space. Fallback host view
        // still applies resolveBottomNavInset() dynamically via WindowInsets listener.
        boolean willUsePopup = host.getWindowToken() != null;
        int bottomInset = willUsePopup ? 0 : resolveBottomNavInset(ims, decor, host);

        DisplayMetrics dm = ims.getResources().getDisplayMetrics();
        float density = Math.max(1f, dm.density);
        int widthDp = Math.round(dm.widthPixels / density);
        int heightDp = Math.round(dm.heightPixels / density);
        int currentOrientation = ims.getResources().getConfiguration().orientation;
        boolean landscapeSplit = sEditMode && sEditorController != null
                && VoicePanelEditorController.isLandscapeSplitDimensions(
                currentOrientation == Configuration.ORIENTATION_LANDSCAPE, widthDp, heightDp);

        // Live panel card (or live preview card when in edit mode)
        View panelCard = buildPanelCard(ims, cfg, p, dim, sEditMode,
                sEditMode ? 0 : bottomInset);

        if (landscapeSplit) {
            // Landscape 2-column split: live preview on the left, editor dock on the right,
            // keeping tabs, controls, and [Reset / Cancel / Save] completely visible.
            outerSheet.setOrientation(LinearLayout.HORIZONTAL);
            outerSheet.setGravity(Gravity.BOTTOM);
            outerSheet.setPadding(dp(ims, 8), dp(ims, 4), dp(ims, 8), dp(ims, 6) + bottomInset);

            FrameLayout previewHolder = new FrameLayout(ims);
            FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.gravity = Gravity.BOTTOM;
            int splitSideMargin = Math.min(dp(ims, p.sideMarginDp), dp(ims, 10));
            cardLp.leftMargin = splitSideMargin;
            cardLp.rightMargin = splitSideMargin;
            if (p.bottomMarginDp > 0) {
                cardLp.bottomMargin = dp(ims, Math.min(p.bottomMarginDp, 6));
            }
            previewHolder.addView(panelCard, cardLp);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.05f);
            leftLp.rightMargin = dp(ims, 8);
            outerSheet.addView(previewHolder, leftLp);

            int landBodyDp = VoicePanelEditorController.computeBodyHeightDp(
                    true, heightDp, sEditorController.isPickerOpen());
            View editorDock = sEditorController.buildEditorDock(ims, dp(ims, landBodyDp));
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.95f);
            outerSheet.addView(editorDock, rightLp);
        } else {
            if (sEditMode) {
                // Keep outerSheet transparent so the preview shows real surface margins,
                // corner geometry, and frosted Liquid Glass translucency directly over the chat.
                outerSheet.setPadding(0, dp(ims, 4), 0, 0);
            }

            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            int sideMargin = dp(ims, p.sideMarginDp);
            cardLp.leftMargin = sideMargin;
            cardLp.rightMargin = sideMargin;
            if (!sEditMode && p.bottomMarginDp > 0) {
                cardLp.bottomMargin = dp(ims, p.bottomMarginDp) + bottomInset;
            }
            outerSheet.addView(panelCard, cardLp);

            if (sEditMode && sEditorController != null) {
                int portraitBodyDp = VoicePanelEditorController.computeBodyHeightDp(
                        false, heightDp, sEditorController.isPickerOpen());
                View editorDock = sEditorController.buildEditorDock(ims, dp(ims, portraitBodyDp));
                LinearLayout.LayoutParams dockLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dockLp.topMargin = dp(ims, 8);
                dockLp.leftMargin = dp(ims, 6);
                dockLp.rightMargin = dp(ims, 6);
                dockLp.bottomMargin = dp(ims, 6) + bottomInset;
                outerSheet.addView(editorDock, dockLp);
            }
        }

        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        sheetLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        modal.addView(outerSheet, sheetLp);

        // Attach via non-focusable IME child PopupWindow so tall layouts and the live editor
        // get a full-bounds touchableRegion independent of InputMethodService.onComputeInsets().
        boolean shownInPopup = false;
        if (host.getWindowToken() != null) {
            try {
                PopupWindow popup = new PopupWindow(
                        modal,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        false);
                popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                popup.setTouchable(true);
                popup.setOutsideTouchable(false);
                popup.setClippingEnabled(false);
                popup.setAnimationStyle(0);
                popup.setElevation(dp(ims, 24));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    popup.setWindowLayoutType(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG);
                }
                popup.showAtLocation(host, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, 0);
                sActivePopup = popup;
                sPopupHost = host;
                sRenderedOrientation = currentOrientation;
                sRenderedWidthPx = dm.widthPixels;
                sHostDetachListener = new View.OnAttachStateChangeListener() {
                    @Override
                    public void onViewAttachedToWindow(View v) {}

                    @Override
                    public void onViewDetachedFromWindow(View v) {
                        boolean wasEdit = sEditMode;
                        VoicePanelEditorController savedEditor = sEditorController;
                        dismissActivePopup();
                        scheduleReattachOrCancel(ims, wasEdit, savedEditor, 260);
                    }
                };
                sHostLayoutListener = (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    int nowOrient = ims.getResources().getConfiguration().orientation;
                    int nowW = ims.getResources().getDisplayMetrics().widthPixels;
                    if (nowOrient != sRenderedOrientation || Math.abs(nowW - sRenderedWidthPx) > dp(ims, 80)) {
                        MAIN.post(() -> {
                            if (!VoiceRuntime.isRecording() || sActivePopup == null || !sActivePopup.isShowing()) return;
                            VoicePanelConfig activeCfg = (sEditMode && sEditorController != null)
                                    ? sEditorController.getDraft()
                                    : VoiceSettings.getPanelConfig(ims);
                            renderDynamicModal(ims, activeCfg);
                        });
                    }
                };
                host.addOnAttachStateChangeListener(sHostDetachListener);
                host.addOnLayoutChangeListener(sHostLayoutListener);
                shownInPopup = true;
            } catch (Throwable ignored) {
                dismissActivePopup();
            }
        }

        if (!shownInPopup) {
            modal.setElevation(dp(ims, 24));
            modal.setOnApplyWindowInsetsListener((v, insets) -> {
                int dynInset = Math.max(
                        extractNavBottomInset(insets) - host.getPaddingBottom(),
                        resolveBottomNavInset(ims, decor, host));
                applyDynamicBottomInset(ims, panelCard, outerSheet, cfg, p, dim, Math.max(0, dynInset));
                return insets;
            });
            host.addView(modal, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            modal.bringToFront();
            modal.requestApplyInsets();
            modal.post(() -> {
                int postInset = resolveBottomNavInset(ims, decor, host);
                if (postInset > 0) {
                    applyDynamicBottomInset(ims, panelCard, outerSheet, cfg, p, dim, postInset);
                }
            });
        }
    }

    private static void applyDynamicBottomInset(
            InputMethodService ims,
            View panelCard,
            LinearLayout outerSheet,
            VoicePanelConfig cfg,
            VoicePanelTheme.Palette p,
            VoicePanelTheme.Dimensions dim,
            int inset) {
        if (sEditMode) {
            if (outerSheet.getOrientation() == LinearLayout.HORIZONTAL) {
                outerSheet.setPadding(dp(ims, 8), dp(ims, 4), dp(ims, 8), dp(ims, 6) + inset);
            } else if (outerSheet.getChildCount() >= 2) {
                View dock = outerSheet.getChildAt(1);
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) dock.getLayoutParams();
                lp.bottomMargin = dp(ims, 8) + inset;
                dock.setLayoutParams(lp);
            }
        } else if (p.bottomMarginDp > 0) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) panelCard.getLayoutParams();
            lp.bottomMargin = dp(ims, p.bottomMarginDp) + inset;
            panelCard.setLayoutParams(lp);
        } else {
            panelCard.setPadding(
                    dp(ims, dim.padH),
                    dp(ims, dim.padTop),
                    dp(ims, dim.padH),
                    dp(ims, dim.padBottom) + inset);
        }
    }

    private static View buildPanelCard(
            InputMethodService ims,
            VoicePanelConfig cfg,
            VoicePanelTheme.Palette p,
            VoicePanelTheme.Dimensions dim,
            boolean editPreview,
            int internalBottomInset) {
        String provider = VoiceSettings.getProvider(ims);
        String engineName = formatProviderShort(ims, provider);

        LinearLayout root = new LinearLayout(ims);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClickable(true);
        root.setFocusable(false);
        root.setPadding(
                dp(ims, dim.padH),
                dp(ims, dim.padTop),
                dp(ims, dim.padH),
                dp(ims, dim.padBottom) + (p.bottomMarginDp > 0 ? 0 : internalBottomInset));
        root.setBackground(VoicePanelTheme.makePanelBackground(ims, p, false));
        root.setElevation(dp(ims, p.allCornersRounded ? 16 : 12));

        // Fail-safe entry to editor on long-press of panel background (works even when top bar is hidden)
        if (!editPreview) {
            root.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                enterEditMode(ims);
                return true;
            });
        }

        // Inline switchers (engine + language), usable even when top bar is hidden
        HorizontalScrollView engineSwitcher = buildEngineSwitcher(ims, provider, p);
        HorizontalScrollView langSwitcher = buildLanguageSwitcher(ims, p);

        // 1. Optional Top bar
        if (cfg.showTopBar) {
            LinearLayout topBar = new LinearLayout(ims);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);

            TextView enginePill = new TextView(ims);
            enginePill.setTag(TAG_TITLE);
            enginePill.setText(engineName + " \u25be");
            enginePill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            enginePill.setTextColor(p.fgCol);
            enginePill.setTypeface(Typeface.DEFAULT_BOLD);
            enginePill.setSingleLine(true);
            enginePill.setEllipsize(TextUtils.TruncateAt.END);
            enginePill.setPadding(dp(ims, 10), dp(ims, 5), dp(ims, 10), dp(ims, 5));
            enginePill.setBackground(VoicePanelTheme.makeRipplePill(ims, p.cardCol, p.strokeCol, 1, 12, p.rippleCol));
            enginePill.setClickable(true);
            enginePill.setFocusable(false);
            enginePill.setOnClickListener(v -> {
                if (editPreview) return;
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                langSwitcher.setVisibility(View.GONE);
                if (engineSwitcher.getVisibility() == View.VISIBLE) {
                    engineSwitcher.setVisibility(View.GONE);
                    enginePill.setText(engineName + " \u25be");
                } else {
                    engineSwitcher.setVisibility(View.VISIBLE);
                    enginePill.setText(engineName + " \u25b4");
                }
            });
            enginePill.setOnLongClickListener(v -> {
                if (editPreview) return true;
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                VoiceRuntime.openSettingsFromOverlay();
                return true;
            });
            LinearLayout.LayoutParams epLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            epLp.rightMargin = dp(ims, 6);
            topBar.addView(enginePill, epLp);

            boolean isOffline = VoiceSettings.PROVIDER_GIGAAM_DEV.equals(provider)
                    || VoiceSettings.PROVIDER_TINYASR.equals(provider);
            TextView modePill = new TextView(ims);
            modePill.setText(isOffline ? (sStreamMode ? "Стрим" : "По кнопке") : "Облако");
            modePill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            modePill.setTextColor(sLocalStreamSupported ? p.accentFill : p.subCol);
            modePill.setTypeface(Typeface.DEFAULT_BOLD);
            modePill.setSingleLine(true);
            modePill.setPadding(dp(ims, 8), dp(ims, 5), dp(ims, 8), dp(ims, 5));
            modePill.setBackground(VoicePanelTheme.makeRipplePill(
                    ims, p.cardCol, sLocalStreamSupported ? p.accentFill : p.strokeCol, 1, 12, p.rippleCol));
            if (isOffline && !editPreview) {
                modePill.setClickable(true);
                modePill.setFocusable(false);
                modePill.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    VoiceRuntime.toggleDictationModeFromOverlay();
                });
            }
            LinearLayout.LayoutParams mpLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mpLp.rightMargin = dp(ims, 6);
            topBar.addView(modePill, mpLp);

            if (sLocalStreamSupported) {
                TextView targetPill = new TextView(ims);
                targetPill.setText(sDirectEditorInsert ? "\u2192 В поле" : "\u2192 В окно");
                targetPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                targetPill.setTextColor(sDirectEditorInsert ? p.accentFill : p.subCol);
                targetPill.setTypeface(Typeface.DEFAULT_BOLD);
                targetPill.setSingleLine(true);
                targetPill.setPadding(dp(ims, 8), dp(ims, 5), dp(ims, 8), dp(ims, 5));
                targetPill.setBackground(VoicePanelTheme.makeRipplePill(
                        ims, p.cardCol, sDirectEditorInsert ? p.accentFill : p.strokeCol, 1, 12, p.rippleCol));
                if (!editPreview) {
                    targetPill.setClickable(true);
                    targetPill.setFocusable(false);
                    targetPill.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        VoiceRuntime.toggleInsertTargetFromOverlay();
                    });
                }
                topBar.addView(targetPill, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            topBar.addView(new View(ims), new LinearLayout.LayoutParams(0, 1, 1f));

            if (cfg.showTimer) {
                TextView timerTv = new TextView(ims);
                timerTv.setTag(TAG_TIMER);
                timerTv.setText(formatTimerClock(sElapsedMs));
                timerTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                timerTv.setTextColor(sPaused ? p.accentFill : p.recCol);
                timerTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                timerTv.setPadding(dp(ims, 4), 0, dp(ims, 4), 0);
                topBar.addView(timerTv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            // Monochrome vector Edit Pencil button (✎)
            FrameLayout editBtn = new FrameLayout(ims);
            editBtn.setContentDescription("Настроить панель");
            editBtn.setClickable(true);
            editBtn.setFocusable(false);
            editBtn.setBackground(VoicePanelTheme.makeRipplePill(
                    ims,
                    editPreview ? p.accentFill : p.cardCol,
                    editPreview ? p.accentFill : p.strokeCol,
                    1, 10, p.rippleCol));
            editBtn.addView(new VoicePanelTheme.EditPencilIconView(ims, editPreview ? Color.WHITE : p.fgCol),
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            editBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (editPreview) {
                    sEditMode = false;
                    sEditorController = null;
                    sStatusText = sPaused ? "На паузе" : "Слушаю…";
                    renderDynamicModal(ims, VoiceSettings.getPanelConfig(ims));
                } else {
                    enterEditMode(ims);
                }
            });
            LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(dp(ims, 30), dp(ims, 30));
            editLp.rightMargin = dp(ims, 4);
            topBar.addView(editBtn, editLp);

            // Monochrome vector Close button (×)
            FrameLayout closeBtn = new FrameLayout(ims);
            closeBtn.setContentDescription("Закрыть диктовку");
            closeBtn.setClickable(true);
            closeBtn.setFocusable(false);
            closeBtn.setBackground(VoicePanelTheme.makeRipplePill(ims, Color.TRANSPARENT, Color.TRANSPARENT, 0, 15, p.rippleCol));
            closeBtn.addView(new VoicePanelTheme.CloseIconView(ims, p.subCol),
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            closeBtn.setOnClickListener(v -> {
                if (editPreview) return;
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                VoiceRuntime.cancelDictationFromOverlay();
            });
            topBar.addView(closeBtn, new LinearLayout.LayoutParams(dp(ims, 30), dp(ims, 30)));

            root.addView(topBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        root.addView(engineSwitcher, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(langSwitcher, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. Center: optional modal preview + optional status + waveform & pause circle
        LinearLayout center = new LinearLayout(ims);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams centerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        centerLp.topMargin = dp(ims, dim.centerTopGap);
        centerLp.bottomMargin = dp(ims, dim.centerBottomGap);

        boolean showModalPreviewBox = !sDirectEditorInsert && !editPreview;
        if (showModalPreviewBox) {
            ScrollView previewScroll = new ScrollView(ims);
            previewScroll.setTag(TAG_PREVIEW_SCROLL);
            previewScroll.setFillViewport(false);
            previewScroll.setVerticalScrollBarEnabled(true);
            GradientDrawable previewBg = new GradientDrawable();
            previewBg.setColor(p.previewBgCol);
            previewBg.setCornerRadius(dp(ims, 12));
            previewScroll.setBackground(previewBg);
            if (!sLocalStreamSupported && (sTranscriptText == null || sTranscriptText.isEmpty())) {
                previewScroll.setVisibility(View.GONE);
            }

            TextView preview = new TextView(ims);
            preview.setTag(TAG_PREVIEW);
            preview.setText(sTranscriptText == null ? "" : sTranscriptText);
            preview.setHint(sLocalStreamSupported
                    ? "Говорите… текст появится здесь"
                    : "Текст появится после «Паузы» или «Готово»");
            preview.setHintTextColor(p.subCol);
            preview.setTextColor(p.fgCol);
            preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            preview.setGravity(Gravity.START | Gravity.TOP);
            preview.setPadding(dp(ims, 10), dp(ims, 6), dp(ims, 10), dp(ims, 6));
            previewScroll.addView(preview, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(ims, dim.previewHeightDp));
            previewLp.bottomMargin = dp(ims, 6);
            center.addView(previewScroll, previewLp);
        }

        if (cfg.showStatus) {
            TextView statusTv = new TextView(ims);
            statusTv.setTag(TAG_STATUS);
            String st = sStatusText;
            if (editPreview) {
                st = "Превью · " + cfg.describeSummary();
            } else if (st == null || st.isEmpty()) {
                st = sPaused ? "На паузе" : (showModalPreviewBox ? "Слушаю…" : "Говорите…");
            }
            statusTv.setText(st);
            statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, editPreview ? 11 : (showModalPreviewBox ? 12 : 13));
            statusTv.setTextColor(editPreview ? p.accentFill : (showModalPreviewBox ? p.subCol : p.fgCol));
            statusTv.setGravity(Gravity.CENTER);
            statusTv.setSingleLine(true);
            statusTv.setEllipsize(TextUtils.TruncateAt.END);
            statusTv.setPadding(dp(ims, 8), 0, dp(ims, 8), 0);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ims, dim.statusHeightDp));
            stLp.bottomMargin = dp(ims, 6);
            center.addView(statusTv, stLp);
        }

        // Waveform + Pause button respecting pausePosition (left / center / right) & pauseSize (S / M / L)
        FrameLayout pauseBtnBox = new FrameLayout(ims);
        pauseBtnBox.setTag(TAG_PAUSE_BOX);
        pauseBtnBox.setContentDescription(sPaused ? "Продолжить диктовку" : "Пауза диктовки");
        pauseBtnBox.setBackground(VoicePanelTheme.makeOvalRipple(
                ims, sPaused ? p.accentFill : p.recCol, 0x44FFFFFF));
        pauseBtnBox.setClickable(true);
        pauseBtnBox.setFocusable(false);
        VoicePanelTheme.PausePlayIconView pauseIcon = new VoicePanelTheme.PausePlayIconView(ims, Color.WHITE);
        pauseIcon.setTag(TAG_PAUSE_ICON);
        pauseIcon.setPaused(sPaused);
        pauseBtnBox.addView(pauseIcon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pauseBtnBox.setOnClickListener(v -> {
            if (editPreview) return;
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            VoiceRuntime.togglePauseFromOverlay();
        });

        int pausePx = dp(ims, dim.pauseSizeDp);
        VoicePanelTheme.WaveformView waveformView = cfg.showWaveform
                ? new VoicePanelTheme.WaveformView(ims, p.waveCol)
                : null;
        if (waveformView != null) {
            waveformView.setTag(TAG_WAVEFORM);
        }

        if (VoicePanelConfig.PAUSE_POS_CENTER.equals(cfg.pausePosition)) {
            if (waveformView != null) {
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                        dp(ims, dim.waveWidthDp + 24), dp(ims, Math.max(22, dim.waveHeightDp - 8)));
                wlp.gravity = Gravity.CENTER_HORIZONTAL;
                wlp.bottomMargin = dp(ims, 6);
                center.addView(waveformView, wlp);
            }
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(pausePx, pausePx);
            plp.gravity = Gravity.CENTER_HORIZONTAL;
            center.addView(pauseBtnBox, plp);
        } else {
            LinearLayout waveRow = new LinearLayout(ims);
            waveRow.setOrientation(LinearLayout.HORIZONTAL);
            waveRow.setGravity(Gravity.CENTER_VERTICAL
                    | (waveformView != null ? Gravity.CENTER_HORIZONTAL
                    : (VoicePanelConfig.PAUSE_POS_LEFT.equals(cfg.pausePosition)
                    ? Gravity.START : Gravity.END)));

            if (VoicePanelConfig.PAUSE_POS_LEFT.equals(cfg.pausePosition)) {
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(pausePx, pausePx);
                if (waveformView != null) plp.rightMargin = dp(ims, 14);
                waveRow.addView(pauseBtnBox, plp);
                if (waveformView != null) {
                    waveRow.addView(waveformView, new LinearLayout.LayoutParams(
                            dp(ims, dim.waveWidthDp), dp(ims, dim.waveHeightDp)));
                }
            } else {
                if (waveformView != null) {
                    LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                            dp(ims, dim.waveWidthDp), dp(ims, dim.waveHeightDp));
                    wlp.rightMargin = dp(ims, 14);
                    waveRow.addView(waveformView, wlp);
                }
                waveRow.addView(pauseBtnBox, new LinearLayout.LayoutParams(pausePx, pausePx));
            }
            center.addView(waveRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        root.addView(center, centerLp);

        // 3. Dynamic Row 1 (tools bar)
        if (cfg.showToolsRow && (!cfg.row1.isEmpty() || editPreview)) {
            LinearLayout row1View = buildActionRow(
                    ims, cfg.row1, 0, dim.row1HeightDp, Math.max(8, p.buttonCornerDp - 1), p, editPreview, engineSwitcher, langSwitcher);
            LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            r1Lp.bottomMargin = dp(ims, dim.rowGapDp);
            root.addView(row1View, r1Lp);
        }

        // 4. Dynamic Row 2 (bottom bar)
        LinearLayout row2View = buildActionRow(
                ims, cfg.row2, 1, dim.row2HeightDp, p.buttonCornerDp, p, editPreview, engineSwitcher, langSwitcher);
        root.addView(row2View, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return root;
    }

    private static LinearLayout buildActionRow(
            InputMethodService ims,
            List<String> actions,
            int rowIndex,
            int heightDp,
            int cornerDp,
            VoicePanelTheme.Palette p,
            boolean editPreview,
            HorizontalScrollView engineSwitcher,
            HorizontalScrollView langSwitcher) {
        LinearLayout row = new LinearLayout(ims);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        int count = actions.size();
        boolean showAddPlus = editPreview && count < VoicePanelConfig.MAX_ROW_ACTIONS;
        int totalSlots = count + (showAddPlus ? 1 : 0);
        int gapDp = totalSlots >= 5 ? 4 : 6;
        int textSp = totalSlots >= 5 ? 10 : (rowIndex == 0 ? 11 : 12);

        for (int i = 0; i < count; i++) {
            final int idx = i;
            final String actionId = actions.get(i);
            VoicePanelConfig.ActionMeta meta = VoicePanelConfig.getActionMeta(actionId);

            boolean isSelected = editPreview
                    && sEditorController != null
                    && sEditorController.getSelectedRow() == rowIndex
                    && sEditorController.getSelectedIndex() == idx;

            View btn = buildActionButton(
                    ims, actionId, meta, cornerDp, textSp, p, isSelected, editPreview,
                    rowIndex, idx, engineSwitcher, langSwitcher);

            boolean useFixedCompact = meta.compactIcon && totalSlots <= 4;
            LinearLayout.LayoutParams lp = useFixedCompact
                    ? new LinearLayout.LayoutParams(dp(ims, rowIndex == 0 ? 46 : 52), dp(ims, heightDp))
                    : new LinearLayout.LayoutParams(0, dp(ims, heightDp), meta.compactIcon ? 0.72f : 1f);
            if (i < count - 1 || showAddPlus) {
                lp.rightMargin = dp(ims, gapDp);
            }
            row.addView(btn, lp);
        }

        if (showAddPlus) {
            FrameLayout plusBtn = new FrameLayout(ims);
            plusBtn.setContentDescription("Добавить кнопку в ряд " + (rowIndex + 1));
            plusBtn.setClickable(true);
            plusBtn.setFocusable(false);
            plusBtn.setBackground(VoicePanelTheme.makeRipplePill(
                    ims, p.accentSoft, p.accentFill, 1, cornerDp, p.rippleCol));
            plusBtn.addView(new VoicePanelTheme.PlusIconView(ims, p.accentFill),
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            plusBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (sEditorController != null) {
                    sEditorController.onPreviewAddClicked(rowIndex);
                }
            });
            LinearLayout.LayoutParams plusLp = count == 0
                    ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ims, heightDp))
                    : new LinearLayout.LayoutParams(dp(ims, 34), dp(ims, heightDp));
            row.addView(plusBtn, plusLp);
        }

        return row;
    }

    private static View buildActionButton(
            InputMethodService ims,
            String actionId,
            VoicePanelConfig.ActionMeta meta,
            int cornerDp,
            int textSp,
            VoicePanelTheme.Palette p,
            boolean isSelected,
            boolean editPreview,
            int rowIndex,
            int idx,
            HorizontalScrollView engineSwitcher,
            HorizontalScrollView langSwitcher) {
        boolean primary = meta.primaryAccent;
        int fill = primary ? p.accentFill : p.cardCol;
        int stroke = isSelected ? p.accentFill : (primary ? p.accentFill : p.buttonStrokeCol);
        int strokeDp = isSelected ? 2 : 1;
        int fg = primary ? Color.WHITE : p.fgCol;

        View view;
        if (VoicePanelConfig.ACTION_NEWLINE.equals(actionId)) {
            FrameLayout box = new FrameLayout(ims);
            box.setContentDescription(meta.label);
            box.setBackground(VoicePanelTheme.makeRipplePill(ims, fill, stroke, strokeDp, cornerDp, p.rippleCol));
            box.addView(new VoicePanelTheme.EnterIconView(ims, fg),
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            view = box;
        } else if (VoicePanelConfig.ACTION_BACKSPACE_WORD.equals(actionId)) {
            FrameLayout box = new FrameLayout(ims);
            box.setContentDescription(meta.label);
            box.setBackground(VoicePanelTheme.makeRipplePill(ims, fill, stroke, strokeDp, cornerDp, p.rippleCol));
            box.addView(new VoicePanelTheme.BackspaceIconView(ims, fg),
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            view = box;
        } else {
            TextView tv = new TextView(ims);
            String label = resolveDynamicButtonLabel(ims, actionId, meta);
            tv.setText(label);
            tv.setContentDescription(meta.label);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
            tv.setTextColor(fg);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(ims, 4), 0, dp(ims, 4), 0);
            tv.setBackground(VoicePanelTheme.makeRipplePill(ims, fill, stroke, strokeDp, cornerDp, p.rippleCol));
            if (VoicePanelConfig.ACTION_COPY.equals(actionId)) {
                tv.setTag(TAG_COPY_BTN);
            } else if (VoicePanelConfig.ACTION_LANGUAGE.equals(actionId)) {
                tv.setTag(TAG_LANG_BTN);
            }
            view = tv;
        }

        view.setClickable(true);
        view.setFocusable(false);

        if (editPreview) {
            view.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (sEditorController != null) {
                    sEditorController.onPreviewButtonClicked(rowIndex, idx);
                }
            });
            return view;
        }

        view.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            executeAction(ims, actionId, false, engineSwitcher, langSwitcher);
        });

        if (VoicePanelConfig.ACTION_SELECT.equals(actionId)
                || VoicePanelConfig.ACTION_CLEAR.equals(actionId)
                || VoicePanelConfig.ACTION_PUNCTUATION.equals(actionId)) {
            view.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                executeAction(ims, actionId, true, engineSwitcher, langSwitcher);
                return true;
            });
        }
        return view;
    }

    private static String resolveDynamicButtonLabel(Context ctx, String actionId, VoicePanelConfig.ActionMeta meta) {
        if (VoicePanelConfig.ACTION_LANGUAGE.equals(actionId)) {
            return formatLanguageButtonLabel(ctx);
        }
        if (VoicePanelConfig.ACTION_INSERT_TARGET.equals(actionId)) {
            return sDirectEditorInsert ? "\u2192 В поле" : "\u2192 В окно";
        }
        return meta.shortLabel;
    }

    private static String formatLanguageButtonLabel(Context ctx) {
        String code = VoiceRuntime.getCurrentLanguageCodeForOverlay(ctx);
        return code.isEmpty() ? "Язык" : ("Язык: " + code);
    }

    private static void executeAction(
            InputMethodService ims,
            String actionId,
            boolean longPress,
            HorizontalScrollView engineSwitcher,
            HorizontalScrollView langSwitcher) {
        switch (actionId) {
            case VoicePanelConfig.ACTION_SELECT:
                VoiceRuntime.selectDictatedFromOverlay(longPress);
                break;
            case VoicePanelConfig.ACTION_COPY:
                VoiceRuntime.copyFromOverlay();
                break;
            case VoicePanelConfig.ACTION_PASTE:
                VoiceRuntime.pasteFromOverlay();
                break;
            case VoicePanelConfig.ACTION_CLEAR:
                VoiceRuntime.clearDictatedFromOverlay(longPress);
                break;
            case VoicePanelConfig.ACTION_CLEAR_ALL:
                VoiceRuntime.clearDictatedFromOverlay(true);
                break;
            case VoicePanelConfig.ACTION_LANGUAGE: {
                String[][] choices = VoiceRuntime.getLanguageChoicesForOverlay(ims);
                if (choices.length == 0) {
                    setStatus(ims, "Язык доступен для Multi v2 и TinyASR");
                } else {
                    engineSwitcher.setVisibility(View.GONE);
                    langSwitcher.setVisibility(langSwitcher.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                }
                break;
            }
            case VoicePanelConfig.ACTION_ENGINE:
                langSwitcher.setVisibility(View.GONE);
                engineSwitcher.setVisibility(engineSwitcher.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                break;
            case VoicePanelConfig.ACTION_INSERT_TARGET:
                VoiceRuntime.toggleInsertTargetFromOverlay();
                break;
            case VoicePanelConfig.ACTION_NEWLINE:
                VoiceRuntime.insertNewlineFromOverlay();
                break;
            case VoicePanelConfig.ACTION_SEND:
                VoiceRuntime.sendEditorActionFromOverlay();
                break;
            case VoicePanelConfig.ACTION_PUNCTUATION:
                VoiceRuntime.insertPunctuationFromOverlay(longPress ? "," : ".");
                break;
            case VoicePanelConfig.ACTION_BACKSPACE_WORD:
                VoiceRuntime.deleteLastWordFromOverlay();
                break;
            case VoicePanelConfig.ACTION_CANCEL:
                VoiceRuntime.cancelDictationFromOverlay();
                break;
            case VoicePanelConfig.ACTION_DONE:
                VoiceRuntime.stopDictationFromOverlay();
                break;
            case VoicePanelConfig.ACTION_SETTINGS:
                VoiceRuntime.openSettingsFromOverlay();
                break;
            default:
                break;
        }
    }

    private static HorizontalScrollView buildEngineSwitcher(
            InputMethodService ims, String provider, VoicePanelTheme.Palette p) {
        HorizontalScrollView scroll = new HorizontalScrollView(ims);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setVisibility(View.GONE);
        LinearLayout row = new LinearLayout(ims);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(ims, 6), 0, dp(ims, 2));

        List<String[]> quickProviders = new ArrayList<>();
        if (VoiceFeatures.hasGigaAmEngine(ims)) {
            quickProviders.add(new String[]{VoiceSettings.PROVIDER_GIGAAM_DEV, "GigaAM"});
        }
        if (VoiceFeatures.hasTinyAsrEngine(ims)) {
            quickProviders.add(new String[]{VoiceSettings.PROVIDER_TINYASR, "TinyASR"});
        }
        quickProviders.add(new String[]{VoiceSettings.PROVIDER_ELEVENLABS, "ElevenLabs"});
        quickProviders.add(new String[]{VoiceSettings.PROVIDER_DEEPGRAM, "Deepgram"});
        quickProviders.add(new String[]{VoiceSettings.PROVIDER_GROQ, "Groq"});

        for (String[] item : quickProviders) {
            final String pid = item[0];
            boolean active = pid.equals(provider);
            TextView chip = new TextView(ims);
            chip.setText(item[1]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            chip.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            chip.setTextColor(active ? Color.WHITE : p.fgCol);
            chip.setPadding(dp(ims, 10), dp(ims, 5), dp(ims, 10), dp(ims, 5));
            chip.setClickable(true);
            chip.setFocusable(false);
            chip.setBackground(VoicePanelTheme.makeRipplePill(
                    ims, active ? p.accentFill : p.cardCol, active ? p.accentFill : p.strokeCol, 1, 12, p.rippleCol));
            chip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                scroll.setVisibility(View.GONE);
                VoiceRuntime.switchProviderFromOverlay(pid);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(ims, 6);
            row.addView(chip, clp);
        }

        TextView gearChip = new TextView(ims);
        gearChip.setText("Настройки");
        gearChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        gearChip.setTextColor(p.subCol);
        gearChip.setPadding(dp(ims, 9), dp(ims, 5), dp(ims, 9), dp(ims, 5));
        gearChip.setClickable(true);
        gearChip.setFocusable(false);
        gearChip.setBackground(VoicePanelTheme.makeRipplePill(ims, p.cardCol, p.strokeCol, 1, 12, p.rippleCol));
        gearChip.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            VoiceRuntime.openSettingsFromOverlay();
        });
        row.addView(gearChip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.addView(row, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private static HorizontalScrollView buildLanguageSwitcher(
            InputMethodService ims, VoicePanelTheme.Palette p) {
        HorizontalScrollView scroll = new HorizontalScrollView(ims);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setVisibility(View.GONE);
        LinearLayout row = new LinearLayout(ims);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(ims, 6), 0, dp(ims, 2));

        String[][] choices = VoiceRuntime.getLanguageChoicesForOverlay(ims);
        String current = VoiceRuntime.getCurrentLanguageCodeForOverlay(ims);
        for (int i = 0; i < choices.length; i++) {
            final String code = choices[i][0];
            String shortLabel = choices[i][1];
            boolean active = code.equalsIgnoreCase(current)
                    || (VoiceSettings.GIGAAM_MULTI_LANG_AUTO.equals(code) && "авто".equals(current));
            TextView chip = new TextView(ims);
            chip.setText(shortLabel);
            chip.setContentDescription(choices[i][2]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            chip.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            chip.setTextColor(active ? Color.WHITE : p.fgCol);
            chip.setPadding(dp(ims, 10), dp(ims, 5), dp(ims, 10), dp(ims, 5));
            chip.setClickable(true);
            chip.setFocusable(false);
            chip.setBackground(VoicePanelTheme.makeRipplePill(
                    ims, active ? p.accentFill : p.cardCol, active ? p.accentFill : p.strokeCol, 1, 12, p.rippleCol));
            chip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                scroll.setVisibility(View.GONE);
                VoiceRuntime.setLanguageFromOverlay(code);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(ims, 6);
            row.addView(chip, clp);
        }
        scroll.addView(row, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private static String formatProviderShort(Context ctx, String provider) {
        if (VoiceSettings.PROVIDER_TINYASR.equals(provider)) {
            return "TinyASR (" + TinyAsrModelManager.resolveEffectiveLanguage(ctx) + ")";
        } else if (VoiceSettings.PROVIDER_ELEVENLABS.equals(provider)) {
            return "ElevenLabs";
        } else if (VoiceSettings.PROVIDER_DEEPGRAM.equals(provider)) {
            return "Deepgram";
        } else if (VoiceSettings.PROVIDER_GROQ.equals(provider)) {
            return "Groq";
        }
        if (VoiceSettings.isMultilingualVariant(VoiceSettings.getModelVariant(ctx))) {
            String lang = VoiceModelManager.resolveMultilingualEffectiveLanguage(ctx);
            return "GigaAM v2 (" + (lang.isEmpty() ? "авто" : lang) + ")";
        }
        return "GigaAM";
    }

    private static void showCompactPushToTalk(InputMethodService ims, FrameLayout host, boolean showStreamPreview) {
        boolean dark = VoicePanelTheme.isDark(ims);
        int textPrimary = dark ? 0xFFF2F4F7 : 0xFF14161A;
        int textSecondary = dark ? 0xFF9EA4B0 : 0xFF667085;
        int cardColor = dark ? 0xFF1F2229 : 0xFFFFFFFF;
        int strokeColor = dark ? 0x665A9BFF : 0x4D5A9BFF;
        int previewBgColor = dark ? 0xFF282C35 : 0xFFF3F5F8;
        int accent = 0xFF5A9BFF;

        FrameLayout container = new FrameLayout(ims);
        container.setTag(TAG_MODAL);
        container.setClickable(false);
        container.setFocusable(false);

        LinearLayout card = new LinearLayout(ims);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(ims, 14), dp(ims, 11), dp(ims, 14), dp(ims, 11));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(cardColor);
        cardBg.setCornerRadius(dp(ims, 18));
        cardBg.setStroke(dp(ims, 1), strokeColor);
        card.setBackground(cardBg);
        card.setElevation(dp(ims, 6));

        LinearLayout row = new LinearLayout(ims);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(ims);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(accent);
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(ims, 9), dp(ims, 9));
        dotLp.rightMargin = dp(ims, 8);
        row.addView(dot, dotLp);

        TextView status = new TextView(ims);
        status.setTag(TAG_STATUS);
        status.setText("Слушаю… 0 с");
        status.setTextColor(textPrimary);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setSingleLine(true);
        row.addView(status, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        ProgressBar level = new ProgressBar(
                ims, null, android.R.attr.progressBarStyleHorizontal);
        level.setTag(TAG_LEVEL);
        level.setMax(100);
        level.setProgress(0);
        level.setProgressTintList(ColorStateList.valueOf(accent));
        level.setProgressBackgroundTintList(ColorStateList.valueOf(
                dark ? 0xFF2D313B : 0xFFE3E6EC));
        LinearLayout.LayoutParams levelLp = new LinearLayout.LayoutParams(0, dp(ims, 6), 1f);
        levelLp.leftMargin = dp(ims, 12);
        levelLp.rightMargin = dp(ims, 10);
        row.addView(level, levelLp);

        TextView hint = new TextView(ims);
        hint.setTag(TAG_PTT_HINT);
        hint.setText("Отпустите пробел");
        hint.setTextColor(textSecondary);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        hint.setSingleLine(true);
        row.addView(hint, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        card.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        if (showStreamPreview) {
            ScrollView previewScroll = new ScrollView(ims);
            previewScroll.setTag(TAG_PREVIEW_SCROLL);
            previewScroll.setFillViewport(false);
            previewScroll.setVerticalScrollBarEnabled(false);
            GradientDrawable previewBg = new GradientDrawable();
            previewBg.setColor(previewBgColor);
            previewBg.setCornerRadius(dp(ims, 10));
            previewScroll.setBackground(previewBg);
            previewScroll.setVisibility(View.GONE);

            TextView preview = new TextView(ims);
            preview.setTag(TAG_PREVIEW);
            preview.setText("");
            preview.setTextColor(textPrimary);
            preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            preview.setGravity(Gravity.START | Gravity.TOP);
            preview.setPadding(dp(ims, 10), dp(ims, 5), dp(ims, 10), dp(ims, 5));
            previewScroll.addView(preview, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(ims, 44));
            previewLp.topMargin = dp(ims, 6);
            card.addView(previewScroll, previewLp);
        }

        int keyboardTopInHost = findKeyboardTopInHost(ims, host);
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        cardLp.leftMargin = dp(ims, 10);
        cardLp.rightMargin = dp(ims, 10);
        cardLp.topMargin = keyboardTopInHost + dp(ims, 4);
        container.addView(card, cardLp);

        host.addView(container, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    public static void updateLevel(InputMethodService ims, int level, long elapsedMs) {
        if (ims == null) return;
        MAIN.post(() -> {
            try {
                if (!VoiceRuntime.isRecording() || VoiceRuntime.isPaused()) return;
                sElapsedMs = elapsedMs;
                View modal = findModal(ims);
                if (modal == null) return;

                int clamped = Math.max(0, Math.min(100, level));
                View wf = modal.findViewWithTag(TAG_WAVEFORM);
                if (wf instanceof VoicePanelTheme.WaveformView) {
                    ((VoicePanelTheme.WaveformView) wf).pushLevel(clamped / 100f);
                }
                View bar = modal.findViewWithTag(TAG_LEVEL);
                if (bar instanceof ProgressBar) {
                    ((ProgressBar) bar).setProgress(clamped);
                }
                View timer = modal.findViewWithTag(TAG_TIMER);
                if (timer instanceof TextView) {
                    ((TextView) timer).setText(formatTimerClock(elapsedMs));
                } else if (bar != null) {
                    View status = modal.findViewWithTag(TAG_STATUS);
                    if (status instanceof TextView) {
                        ((TextView) status).setText("Слушаю… " + formatElapsed(elapsedMs));
                    }
                }
            } catch (Throwable ignored) {}
        });
    }

    public static void setPaused(InputMethodService ims, boolean paused, long elapsedMs) {
        if (ims == null) return;
        MAIN.post(() -> {
            try {
                sPaused = paused;
                sElapsedMs = elapsedMs;
                if (!sEditMode) {
                    sStatusText = paused ? "На паузе" : "Слушаю…";
                }
                View modal = findModal(ims);
                if (modal == null) return;

                VoicePanelConfig cfg = sEditMode && sEditorController != null
                        ? sEditorController.getDraft()
                        : VoiceSettings.getPanelConfig(ims);
                VoicePanelTheme.Palette p = VoicePanelTheme.resolvePalette(ims, cfg);

                View icon = modal.findViewWithTag(TAG_PAUSE_ICON);
                if (icon instanceof VoicePanelTheme.PausePlayIconView) {
                    ((VoicePanelTheme.PausePlayIconView) icon).setPaused(paused);
                }
                View box = modal.findViewWithTag(TAG_PAUSE_BOX);
                if (box != null) {
                    box.setBackground(VoicePanelTheme.makeOvalRipple(
                            ims, paused ? p.accentFill : p.recCol, 0x44FFFFFF));
                    box.setContentDescription(paused ? "Продолжить диктовку" : "Пауза диктовки");
                }
                View timer = modal.findViewWithTag(TAG_TIMER);
                if (timer instanceof TextView) {
                    ((TextView) timer).setText(formatTimerClock(elapsedMs));
                    ((TextView) timer).setTextColor(paused ? p.accentFill : p.recCol);
                }
                if (!sEditMode) {
                    View status = modal.findViewWithTag(TAG_STATUS);
                    if (status instanceof TextView) {
                        ((TextView) status).setText(paused ? "На паузе" : "Слушаю…");
                    }
                }
                View bar = modal.findViewWithTag(TAG_LEVEL);
                if (bar instanceof ProgressBar && paused) {
                    ((ProgressBar) bar).setProgress(0);
                }
            } catch (Throwable ignored) {}
        });
    }

    public static void updateTranscript(InputMethodService ims, String text) {
        if (ims == null) return;
        MAIN.post(() -> {
            try {
                sTranscriptText = text == null ? "" : text;
                View modal = findModal(ims);
                if (modal == null) return;
                View preview = modal.findViewWithTag(TAG_PREVIEW);
                View scrollView = modal.findViewWithTag(TAG_PREVIEW_SCROLL);
                if (preview instanceof TextView) {
                    if (scrollView != null) scrollView.setVisibility(View.VISIBLE);
                    TextView tv = (TextView) preview;
                    tv.setText(sTranscriptText);
                    tv.setVisibility(View.VISIBLE);
                    if (scrollView instanceof ScrollView) {
                        final ScrollView sv = (ScrollView) scrollView;
                        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
                    }
                } else if (!sEditMode) {
                    View status = modal.findViewWithTag(TAG_STATUS);
                    if (status instanceof TextView && !sTranscriptText.isEmpty()) {
                        sStatusText = sTranscriptText;
                        ((TextView) status).setText(sTranscriptText);
                    }
                }
            } catch (Throwable ignored) {}
        });
    }

    public static void flashCopyFeedback(InputMethodService ims, String statusText) {
        if (ims == null) return;
        MAIN.post(() -> {
            try {
                if (statusText != null) sStatusText = statusText;
                View modal = findModal(ims);
                if (modal == null) return;
                if (!sEditMode) {
                    View status = modal.findViewWithTag(TAG_STATUS);
                    if (status instanceof TextView && statusText != null) {
                        ((TextView) status).setText(statusText);
                    }
                }
                View copyBtn = modal.findViewWithTag(TAG_COPY_BTN);
                if (copyBtn instanceof TextView) {
                    final TextView tv = (TextView) copyBtn;
                    tv.setText("\u2713 Скопировано");
                    MAIN.postDelayed(() -> {
                        try {
                            if (tv.isAttachedToWindow()) {
                                tv.setText("Копировать");
                            }
                        } catch (Throwable ignored) {}
                    }, 1500L);
                }
            } catch (Throwable ignored) {}
        });
    }

    public static void setStatus(InputMethodService ims, String text) {
        if (ims == null) return;
        MAIN.post(() -> {
            try {
                if (text != null) sStatusText = text;
                View modal = findModal(ims);
                if (modal == null) return;
                if (!sEditMode) {
                    View status = modal.findViewWithTag(TAG_STATUS);
                    if (status instanceof TextView) ((TextView) status).setText(text);
                }
                if (text != null && text.startsWith("Распознаю")) {
                    View pttHint = modal.findViewWithTag(TAG_PTT_HINT);
                    if (pttHint != null) {
                        pttHint.setVisibility(View.GONE);
                    }
                    View bar = modal.findViewWithTag(TAG_LEVEL);
                    if (bar instanceof ProgressBar) {
                        ProgressBar pb = (ProgressBar) bar;
                        pb.setIndeterminateTintList(ColorStateList.valueOf(0xFF5A9BFF));
                        pb.setIndeterminate(true);
                    }
                }
            } catch (Throwable ignored) {}
        });
    }

    public static void dismiss(InputMethodService ims) {
        if (ims == null) return;
        MAIN.post(() -> {
            try {
                sEditMode = false;
                sEditorController = null;
                dismissActivePopup();
                Dialog window = ims.getWindow();
                if (window == null || window.getWindow() == null) return;
                View decorView = window.getWindow().getDecorView();
                if (!(decorView instanceof ViewGroup)) return;
                removeExistingModal((ViewGroup) decorView);
            } catch (Throwable ignored) {}
        });
    }

    public static void reattachIfActive(InputMethodService ims) {
        if (ims == null) return;
        MAIN.post(() -> {
            if (!VoiceRuntime.isRecording()) return;
            boolean wasEdit = sEditMode;
            VoicePanelEditorController savedEditor = sEditorController;
            scheduleReattachOrCancel(ims, wasEdit, savedEditor, 140);
        });
    }

    private static void scheduleReattachOrCancel(
            InputMethodService ims,
            boolean wasEdit,
            VoicePanelEditorController savedEditor,
            long delayMs) {
        cancelPendingReattach();
        Runnable task = () -> {
            sPendingReattachRunnable = null;
            if (!VoiceRuntime.isRecording()) return;
            try {
                Dialog w = ims.getWindow();
                View dv = (w != null && w.getWindow() != null) ? w.getWindow().getDecorView() : null;
                FrameLayout newHost = (dv instanceof ViewGroup) ? findBestFrameHost((ViewGroup) dv) : null;
                if (newHost != null && newHost.isAttachedToWindow()
                        && newHost.getWindowToken() != null && ims.isInputViewShown()) {
                    if (sActivePopup != null && sActivePopup.isShowing()) {
                        int nowOrient = ims.getResources().getConfiguration().orientation;
                        if (nowOrient == sRenderedOrientation) return;
                    }
                    if (wasEdit && savedEditor != null) {
                        sEditMode = true;
                        sEditorController = savedEditor;
                        renderDynamicModal(ims, savedEditor.getDraft());
                    } else {
                        renderDynamicModal(ims, VoiceSettings.getPanelConfig(ims));
                    }
                } else {
                    sEditMode = false;
                    sEditorController = null;
                    VoiceRuntime.cancelDictationFromOverlay();
                }
            } catch (Throwable ignored) {
                sEditMode = false;
                sEditorController = null;
            }
        };
        sPendingReattachRunnable = task;
        MAIN.postDelayed(task, delayMs);
    }

    private static void cancelPendingReattach() {
        Runnable r = sPendingReattachRunnable;
        sPendingReattachRunnable = null;
        if (r != null) {
            MAIN.removeCallbacks(r);
        }
    }

    private static void dismissActivePopup() {
        cancelPendingReattach();
        try {
            if (sPopupHost != null && sHostDetachListener != null) {
                sPopupHost.removeOnAttachStateChangeListener(sHostDetachListener);
            }
            if (sPopupHost != null && sHostLayoutListener != null) {
                sPopupHost.removeOnLayoutChangeListener(sHostLayoutListener);
            }
        } catch (Throwable ignored) {}
        sPopupHost = null;
        sHostDetachListener = null;
        sHostLayoutListener = null;
        PopupWindow popup = sActivePopup;
        sActivePopup = null;
        if (popup != null) {
            try {
                if (popup.isShowing()) {
                    popup.dismiss();
                }
            } catch (Throwable ignored) {}
        }
    }

    private static View findModal(InputMethodService ims) {
        PopupWindow popup = sActivePopup;
        if (popup != null && popup.isShowing() && popup.getContentView() != null) {
            return popup.getContentView();
        }
        Dialog window = ims.getWindow();
        if (window == null || window.getWindow() == null) return null;
        View decorView = window.getWindow().getDecorView();
        if (!(decorView instanceof ViewGroup)) return null;
        return ((ViewGroup) decorView).findViewWithTag(TAG_MODAL);
    }

    private static void removeExistingModal(ViewGroup decor) {
        View existing = decor.findViewWithTag(TAG_MODAL);
        if (existing != null && existing.getParent() instanceof ViewGroup) {
            ((ViewGroup) existing.getParent()).removeView(existing);
        }
    }

    private static String formatTimerClock(long elapsedMs) {
        long totalSec = Math.max(0L, elapsedMs / 1000L);
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        return (min < 10L ? "0" : "") + min + ":" + (sec < 10L ? "0" : "") + sec;
    }

    private static String formatElapsed(long elapsedMs) {
        long totalSec = Math.max(0L, elapsedMs / 1000L);
        if (totalSec < 60L) return totalSec + " с";
        long rem = totalSec % 60L;
        return (totalSec / 60L) + ":" + (rem < 10L ? "0" : "") + rem;
    }

    private static int extractNavBottomInset(WindowInsets insets) {
        if (insets == null) return 0;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                int nav = insets.getInsets(
                        WindowInsets.Type.navigationBars()
                                | WindowInsets.Type.tappableElement()
                                | WindowInsets.Type.displayCutout()).bottom;
                if (nav > 0) return nav;
                return insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
            }
            if (Build.VERSION.SDK_INT >= 23) {
                return insets.getSystemWindowInsetBottom();
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static int resolveBottomNavInset(InputMethodService ims, ViewGroup decor, FrameLayout host) {
        int hostPadBottom = host != null ? Math.max(0, host.getPaddingBottom()) : 0;
        int inset = 0;
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                if (decor != null) {
                    inset = Math.max(inset, extractNavBottomInset(decor.getRootWindowInsets()));
                }
                if (host != null) {
                    inset = Math.max(inset, extractNavBottomInset(host.getRootWindowInsets()));
                }
            }
        } catch (Throwable ignored) {}
        int effectiveInset = Math.max(0, inset - hostPadBottom);

        if (host != null && host.getHeight() > 0) {
            int[] hostLoc = new int[2];
            host.getLocationOnScreen(hostLoc);
            int hostInnerBottom = hostLoc[1] + host.getHeight() - hostPadBottom;
            int kbBottom = findPriorityViewBottom(host, new String[]{
                    "keyboard_body_view_holder",
                    "key_pos_space",
                    "keyboard_area",
                    "keyboard_holder"
            });
            if (kbBottom > 0) {
                int kbGap = hostInnerBottom - kbBottom;
                if (kbGap > 0 && kbGap <= dp(ims, 96)) {
                    effectiveInset = Math.max(effectiveInset, kbGap);
                }
            }
        }
        return effectiveInset;
    }

    private static int findPriorityViewBottom(View root, String[] namesInPriorityOrder) {
        for (String targetName : namesInPriorityOrder) {
            int found = findSingleNamedViewBottom(root, targetName);
            if (found > 0) return found;
        }
        return -1;
    }

    private static int findSingleNamedViewBottom(View root, String targetName) {
        if (root == null || !root.isShown() || root.getHeight() <= 0) return -1;
        int id = root.getId();
        if (id != View.NO_ID) {
            try {
                String entry = root.getResources().getResourceEntryName(id);
                if (targetName.equals(entry)) {
                    int[] loc = new int[2];
                    root.getLocationOnScreen(loc);
                    return loc[1] + root.getHeight();
                }
            } catch (Throwable ignored) {}
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                int found = findSingleNamedViewBottom(vg.getChildAt(i), targetName);
                if (found > 0) return found;
            }
        }
        return -1;
    }

    private static int findKeyboardTopInHost(InputMethodService ims, FrameLayout host) {
        int[] hostLoc = new int[2];
        host.getLocationOnScreen(hostLoc);
        int hostHeight = host.getHeight();

        int best = findNamedViewTop(host, hostLoc[1], hostHeight, new String[]{
                "keyboard_header_view_holder",
                "keyboard_area",
                "keyboard_holder",
                "key_pos_header_voice",
                "key_pos_header_access_points_menu"
        });
        if (best >= 0) return best;

        int minKeyTop = findMinPrefixViewTop(host, hostLoc[1], hostHeight, "key_pos_");
        if (minKeyTop >= 0) {
            return Math.max(0, minKeyTop - dp(ims, 48));
        }
        return Math.max(0, hostHeight - dp(ims, 290));
    }

    private static int findNamedViewTop(View root, int hostTopOnScreen, int hostHeight, String[] names) {
        if (root == null || !root.isShown() || root.getHeight() <= 0) return -1;
        int id = root.getId();
        if (id != View.NO_ID) {
            try {
                String entry = root.getResources().getResourceEntryName(id);
                for (String n : names) {
                    if (n.equals(entry)) {
                        int[] loc = new int[2];
                        root.getLocationOnScreen(loc);
                        int rel = loc[1] - hostTopOnScreen;
                        if (rel > dp(root.getContext(), 40) && rel < hostHeight - dp(root.getContext(), 40)) {
                            return rel;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                int found = findNamedViewTop(vg.getChildAt(i), hostTopOnScreen, hostHeight, names);
                if (found >= 0) return found;
            }
        }
        return -1;
    }

    private static int findMinPrefixViewTop(View root, int hostTopOnScreen, int hostHeight, String prefix) {
        if (root == null || !root.isShown() || root.getHeight() <= 0) return -1;
        int best = -1;
        int id = root.getId();
        if (id != View.NO_ID) {
            try {
                String entry = root.getResources().getResourceEntryName(id);
                if (entry != null && entry.startsWith(prefix)) {
                    int[] loc = new int[2];
                    root.getLocationOnScreen(loc);
                    int rel = loc[1] - hostTopOnScreen;
                    if (rel > dp(root.getContext(), 40) && rel < hostHeight - dp(root.getContext(), 20)) {
                        best = rel;
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                int childTop = findMinPrefixViewTop(vg.getChildAt(i), hostTopOnScreen, hostHeight, prefix);
                if (childTop >= 0 && (best < 0 || childTop < best)) {
                    best = childTop;
                }
            }
        }
        return best;
    }

    private static FrameLayout findBestFrameHost(ViewGroup root) {
        if (root == null) return null;
        View inputArea = root.findViewById(android.R.id.inputArea);
        if (inputArea instanceof FrameLayout) return (FrameLayout) inputArea;
        if (root instanceof FrameLayout) return (FrameLayout) root;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child instanceof FrameLayout) return (FrameLayout) child;
        }
        return null;
    }

    private static int dp(Context ctx, int value) {
        return VoicePanelTheme.dp(ctx, value);
    }
}
