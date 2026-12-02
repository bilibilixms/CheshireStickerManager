package com.bilibilixms.stickermanager;

import android.Manifest;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.text.LineBreaker;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.graphics.Insets;
import androidx.core.os.BundleCompat;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bilibilixms.stickermanager.NavigationDrawer.Destination;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends ComponentActivity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final String NIGHT_MODE = "night_mode";
    private final ExecutorService images = Executors.newFixedThreadPool(2);
    private LibraryViewModel model;
    private ThemeTransition themeTransition;
    private LibraryViewModel.State current = LibraryViewModel.State.loading();
    private String filter;
    private DrawerLayout drawer;
    private NavigationDrawer sidebar;
    private LinearLayout libraryPage;
    private CategoryTabs categoryTabs;
    private CategorySettings categorySettings;
    private ScrollView settingsPage;
    private TutorialPage tutorialPage;
    private ProjectInfo infoPage;
    private TextView destinationTitle;
    private final Set<String> selectedStickers = new LinkedHashSet<>();
    private Destination destination = Destination.HOME;
    private final OnBackPressedCallback pageBack = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            if (drawer.isDrawerVisible(sidebar)) {
                drawer.closeDrawer(sidebar);
            } else if (!selectedStickers.isEmpty()) {
                clearSelection();
            } else {
                showDestination(Destination.HOME);
            }
        }
    };
    private String restoredDetail;
    private Uri animationToSave;
    private ActivityResultLauncher<Intent> animationSaver;
    private ActivityResultLauncher<String> zipSaver;
    private ActivityResultLauncher<PickVisualMediaRequest> referencePicker;
    private ActivityResultLauncher<PickVisualMediaRequest> singleReferencePicker;
    private ActivityResultLauncher<String> importNotificationPermission;
    private Dialog detail;
    private AlertDialog libraryDialog;
    private ImportReferenceDialog importPrompt;
    private AlertDialog exportPicker;
    private boolean restoreExportPicker;
    private Button chooseExport;
    private Button exportAll;
    private TextView exportStatus;
    private ProgressBar exportProgress;
    private LibraryViewModel.ExportStatus zipState = LibraryViewModel.ExportStatus.done("");
    private String detailDigest;

    private Button importButton;
    private EditText search;
    private Button clearSearch;
    private TextView count;
    private LinearLayout statusPanel;
    private TextView status;
    private Button resumeImport;
    private ProgressBar progress;
    private RecyclerView grid;
    private StickerAdapter adapter;
    private ScrollView empty;
    private StickerStack stack;
    private TextView emptyTitle;
    private TextView emptyMessage;
    private Button emptyAction;
    private LinearLayout selectionBar;
    private TextView selectionCount;
    private Button moveSelected;
    private Button removeSelected;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        Configuration appearance = new Configuration();
        appearance.uiMode = appearancePreferences(base).getBoolean(NIGHT_MODE, false)
                ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
        applyOverrideConfiguration(appearance);
    }

    private static SharedPreferences appearancePreferences(Context context) {
        return context.getSharedPreferences("appearance", Context.MODE_PRIVATE);
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ViewModelProvider viewModels = new ViewModelProvider(this);
        model = viewModels.get(LibraryViewModel.class);
        themeTransition = viewModels.get(ThemeTransition.class);
        ActivityResultLauncher<String[]> filePicker = registerForActivityResult(
                new ActivityResultContracts.OpenMultipleDocuments(), this::receiveImport);
        ActivityResultLauncher<PickVisualMediaRequest> photoPicker = registerForActivityResult(
                new ActivityResultContracts.PickMultipleVisualMedia(LibraryStore.MAX_IMPORT_COUNT),
                this::receiveImport);
        animationSaver = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            Uri source = animationToSave;
            animationToSave = null;
            Intent data = result.getData();
            if (result.getResultCode() != RESULT_OK || data == null || source == null) {
                return;
            }
            Uri destination = data.getData();
            if (destination != null && ContentResolver.SCHEME_CONTENT.equals(destination.getScheme())
                    && !source.getAuthority().equals(destination.getAuthority())) {
                model.saveAnimation(source, destination);
            }
        });
        zipSaver = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/zip"),
                model::finishZipExport);
        referencePicker = registerForActivityResult(
                new ActivityResultContracts.PickMultipleVisualMedia(ImportReferenceGroup.MAX_IMAGES),
                this::receiveReferenceImages);
        singleReferencePicker = registerForActivityResult(new ActivityResultContracts.PickVisualMedia(),
                image -> receiveReferenceImages(image == null ? Collections.emptyList()
                        : Collections.singletonList(image)));
        importNotificationPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(),
                ignored -> {});
        if (saved != null) {
            filter = saved.getString("category");
            restoredDetail = saved.getString("detail");
            animationToSave = BundleCompat.getParcelable(saved, "animationToSave", Uri.class);
            restoreExportPicker = saved.getBoolean("exportPicker");
            String previousPage = saved.getBoolean("settings") ? Destination.SETTINGS.name()
                    : Destination.HOME.name();
            destination = Destination.valueOf(saved.getString("page", previousPage));
        }
        PickVisualMediaRequest imagesOnly = new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build();
        createLibrary(() -> chooseImportSource(
                () -> photoPicker.launch(imagesOnly),
                () -> filePicker.launch(new String[] { "image/*" })));
        getOnBackPressedDispatcher().addCallback(this, pageBack);
        if (saved != null) {
            tutorialPage.showImageGuide(saved.getBoolean("tutorialImages"));
            search.setText(saved.getString("query", ""));
            search.setSelection(search.length());
            ArrayList<String> selection = saved.getStringArrayList("selection");
            if (destination == Destination.HOME && selection != null) {
                selectedStickers.addAll(selection);
                updateSelection();
            }
        }
        model.state().observe(this, state -> {
            showState(state);
            int duplicates = model.takeDuplicateCount();
            if (duplicates > 0) {
                Toast.makeText(this, "导入图片中存在重复图片，已跳过 " + duplicates + " 张。",
                        Toast.LENGTH_LONG).show();
            }
        });
        model.zipExport().observe(this, state -> {
            zipState = state;
            updateExportPanel();
        });
        if (saved == null) {
            importSharedImages(getIntent());
        }
        showImportPrompt();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ImportService.resumeIfPending(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        importSharedImages(intent);
    }

    private void chooseImportSource(Runnable pickPhotos, Runnable pickFiles) {
        showLibraryDialog(new AlertDialog.Builder(this)
                .setTitle("导入图片")
                .setItems(new String[] { "系统照片", "文件目录" }, (ignored, source) -> {
                    try {
                        (source == 0 ? pickPhotos : pickFiles).run();
                    } catch (ActivityNotFoundException error) {
                        Toast.makeText(this, "当前设备没有可用的图片选择器。", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("取消", null)
                .create());
    }

    private void importSharedImages(Intent intent) {
        if (!StickerSharing.isImageShare(intent)) {
            return;
        }
        List<Uri> shared = StickerSharing.sharedImages(intent);
        if (shared.isEmpty()) {
            Toast.makeText(this, "分享内容中没有可导入的图片。", Toast.LENGTH_SHORT).show();
            return;
        }
        if (destination != Destination.HOME) {
            selectCategory(null);
        }
        receiveImport(shared);
    }

    private void receiveImport(List<Uri> selected) {
        if (selected.isEmpty()) {
            return;
        }
        if (model.deepSeek().isEnabled()) {
            model.addImportDraft(selected);
            showImportPrompt();
        } else {
            submitImport(selected, null);
        }
    }

    private void submitImport(List<Uri> selected, LibraryViewModel.ImportInstructions instructions) {
        model.importImages(selected, instructions);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            SharedPreferences prefs = getSharedPreferences("import_preferences", MODE_PRIVATE);
            if (!prefs.getBoolean("askedNotifications", false)) {
                prefs.edit().putBoolean("askedNotifications", true).apply();
                importNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    private void showImportPrompt() {
        LibraryViewModel.ImportDraft draft = model.nextImportDraft();
        if (draft == null || importPrompt != null || isFinishing() || isDestroyed()) {
            return;
        }
        importPrompt = new ImportReferenceDialog(this, draft, images, group -> chooseReferenceImages(draft, group),
                instructions -> submitImport(draft.images, instructions), () -> {
                    importPrompt = null;
                    model.finishImportDraft();
                    showImportPrompt();
                });
        importPrompt.show();
    }

    private void chooseReferenceImages(LibraryViewModel.ImportDraft draft, ImportReferenceGroup group) {
        int remaining = ImportReferenceGroup.MAX_IMAGES - group.images.size();
        if (remaining <= 0 || draft.pickingFor != null) {
            return;
        }
        PickVisualMediaRequest.Builder request = new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE);
        draft.pickingFor = group;
        try {
            if (remaining == 1) {
                singleReferencePicker.launch(request.build());
            } else {
                referencePicker.launch(request.setMaxItems(remaining).build());
            }
        } catch (ActivityNotFoundException error) {
            draft.pickingFor = null;
            Toast.makeText(this, "找不到图片选择器", Toast.LENGTH_SHORT).show();
        }
    }

    private void receiveReferenceImages(List<Uri> selected) {
        LibraryViewModel.ImportDraft draft = model.nextImportDraft();
        if (draft == null || draft.pickingFor == null) {
            return;
        }
        draft.pickingFor.addImages(selected);
        draft.pickingFor = null;
        if (importPrompt != null) {
            importPrompt.refreshImages();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("category", filter);
        out.putString("page", destination.name());
        out.putBoolean("tutorialImages", tutorialPage.isImageGuideShown());
        out.putString("query", search.getText().toString());
        out.putString("detail", detailDigest == null ? restoredDetail : detailDigest);
        out.putParcelable("animationToSave", animationToSave);
        out.putBoolean("exportPicker", restoreExportPicker || (exportPicker != null && exportPicker.isShowing()));
        out.putStringArrayList("selection", new ArrayList<>(selectedStickers));
    }

    @Override
    protected void onDestroy() {
        if (detail != null) {
            detail.dismiss();
        }
        if (libraryDialog != null) {
            libraryDialog.dismiss();
        }
        if (importPrompt != null) {
            importPrompt.dismissSilently();
        }
        if (exportPicker != null) {
            exportPicker.dismiss();
        }
        categorySettings.dismissDialog();
        grid.setAdapter(null);
        images.shutdownNow();
        super.onDestroy();
    }

    private void createLibrary(Runnable startImport) {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        drawer = new DrawerLayout(this);
        drawer.setId(R.id.navigation_drawer);
        drawer.setScrimColor(getColor(R.color.ui_drawer_scrim));
        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(getColor(Ui.PAGE));
        page.setFocusableInTouchMode(true);
        drawer.addView(page, new DrawerLayout.LayoutParams(MATCH, MATCH));
        sidebar = new NavigationDrawer(this, () -> drawer.closeDrawer(sidebar), this::navigateFromDrawer);
        int screenWidth = getResources().getConfiguration().screenWidthDp;
        drawer.addView(sidebar, new DrawerLayout.LayoutParams(dp(Math.min(320, screenWidth - 48)),
                MATCH, GravityCompat.START));
        drawer.setDrawerTitle(GravityCompat.START, "应用导航");
        ViewCompat.setOnApplyWindowInsetsListener(drawer, (view, insets) -> {
            Insets safe = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            page.setPadding(safe.left, safe.top, safe.right, Math.max(safe.bottom, keyboard.bottom));
            sidebar.applyInsets(safe);
            return WindowInsetsCompat.CONSUMED;
        });

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(heading, pageRow(20, 16, 0));

        ImageButton avatar = Ui.iconButton(this, R.mipmap.ic_launcher,
                "打开导航侧边栏", Ui.ACCENT_SURFACE);
        avatar.setBackground(Ui.surface(this, Ui.ACCENT_SURFACE, 24));
        avatar.setForeground(Ui.pressable(this, android.R.color.transparent, 24));
        avatar.setScaleType(ImageButton.ScaleType.CENTER_CROP);
        avatar.setClipToOutline(true);
        avatar.setOnClickListener(view -> {
            WindowCompat.getInsetsController(getWindow(), search).hide(WindowInsetsCompat.Type.ime());
            search.clearFocus();
            drawer.openDrawer(sidebar);
        });
        heading.addView(avatar, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout titleArea = Ui.column(this);
        LinearLayout.LayoutParams titleLayout = new LinearLayout.LayoutParams(0, WRAP, 1);
        titleLayout.setMarginStart(dp(12));
        titleLayout.setMarginEnd(dp(8));
        heading.addView(titleArea, titleLayout);
        destinationTitle = Ui.text(this, getText(R.string.app_name), 22, Ui.INK, true);
        destinationTitle.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED);
        destinationTitle.setAccessibilityHeading(true);
        titleArea.addView(destinationTitle);
        count = Ui.text(this, "", 13, Ui.MUTED, false);
        count.setSingleLine(true);
        count.setEllipsize(TextUtils.TruncateAt.END);
        titleArea.addView(count);

        importButton = Ui.button(this, "＋ 导入", Ui.PRIMARY, Ui.ON_PRIMARY);
        importButton.setContentDescription("导入图片");
        importButton.setOnClickListener(view -> startImport.run());
        heading.addView(importButton, new LinearLayout.LayoutParams(WRAP, WRAP));

        createStatus(page);
        FrameLayout screens = new FrameLayout(this);
        page.addView(screens, new LinearLayout.LayoutParams(MATCH, 0, 1));
        libraryPage = Ui.column(this);
        createSearch(libraryPage);
        categoryTabs = new CategoryTabs(this, this::selectCategory);
        libraryPage.addView(categoryTabs, pageRow(0, 0, 8));
        createContent(libraryPage, startImport);
        createSelectionBar(libraryPage);
        screens.addView(libraryPage, new FrameLayout.LayoutParams(MATCH, MATCH));
        categorySettings = new CategorySettings(this, this::selectCategory,
                model::addCategory, model::deleteCategory);
        screens.addView(categorySettings, new FrameLayout.LayoutParams(MATCH, MATCH));
        settingsPage = createSettingsPage();
        screens.addView(settingsPage, new FrameLayout.LayoutParams(MATCH, MATCH));
        tutorialPage = new TutorialPage(this);
        screens.addView(tutorialPage, new FrameLayout.LayoutParams(MATCH, MATCH));
        infoPage = new ProjectInfo(this);
        screens.addView(infoPage, new FrameLayout.LayoutParams(MATCH, MATCH));
        showDestination(destination);
        setContentView(drawer);
        themeTransition.fadeInto(drawer);
        page.requestFocus();
        ViewCompat.requestApplyInsets(drawer);
        showState(current);
    }

    private void createSearch(LinearLayout page) {
        LinearLayout field = new LinearLayout(this);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setBackground(Ui.outlined(this, Ui.SURFACE, 15));
        field.setPadding(dp(4), 0, dp(3), 0);
        page.addView(field, pageRow(20, 16, 10));

        search = new EditText(this);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setTextSize(15);
        search.setTextColor(getColor(Ui.INK));
        search.setHintTextColor(getColor(Ui.MUTED));
        search.setHint("搜索文件名、图片文字或 #标签");
        search.setBackground(null);
        search.setPadding(dp(10), dp(5), dp(5), dp(5));
        search.setMinHeight(dp(48));
        field.addView(search, new LinearLayout.LayoutParams(0, WRAP, 1));

        clearSearch = Ui.button(this, "×", Ui.SURFACE, Ui.MUTED);
        clearSearch.setTextSize(24);
        clearSearch.setContentDescription("清空搜索");
        clearSearch.setVisibility(View.GONE);
        clearSearch.setOnClickListener(view -> search.setText(""));
        field.addView(clearSearch, new LinearLayout.LayoutParams(dp(48), WRAP));

        search.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) {
                return false;
            }
            WindowCompat.getInsetsController(getWindow(), search).hide(WindowInsetsCompat.Type.ime());
            search.clearFocus();
            return true;
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
                clearSearch.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
                clearSelection();
                grid.scrollToPosition(0);
                showStickers();
            }

            @Override
            public void afterTextChanged(Editable text) {}
        });
    }

    private ScrollView createSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = Ui.column(this);
        scroll.addView(page);
        SharedPreferences appearance = appearancePreferences(this);
        Switch nightMode = new Switch(this);
        nightMode.setText("夜间模式");
        nightMode.setTextSize(16);
        nightMode.setTextColor(getColor(Ui.INK));
        nightMode.setMinHeight(dp(52));
        nightMode.setPaddingRelative(dp(14), dp(4), dp(14), dp(4));
        nightMode.setShowText(false);
        nightMode.setBackground(Ui.pressable(this, Ui.SURFACE, 14));
        nightMode.setChecked(appearance.getBoolean(NIGHT_MODE, false));
        nightMode.setOnCheckedChangeListener((button, enabled) -> {
            themeTransition.capture(drawer);
            appearance.edit().putBoolean(NIGHT_MODE, enabled).apply();
            recreate();
        });
        page.addView(nightMode, pageRow(20, 22, 0));
        page.addView(createExportPanel(), pageRow(20, 12, 0));
        page.addView(new DeepSeekPanel(this, model.deepSeek()), pageRow(20, 12, 20));
        return scroll;
    }

    private LinearLayout createExportPanel() {
        LinearLayout panel = Ui.column(this);
        panel.setBackground(Ui.surface(this, Ui.SURFACE, 14));
        panel.setPaddingRelative(dp(14), dp(12), dp(14), dp(14));
        TextView heading = Ui.text(this, "导出表情包", 16, Ui.INK, true);
        heading.setAccessibilityHeading(true);
        panel.addView(heading);

        LinearLayout actions = new LinearLayout(this);
        actions.setBaselineAligned(false);
        panel.addView(actions, pageRow(0, 10, 0));
        chooseExport = Ui.button(this, "选择表情", Ui.ACCENT_SURFACE, Ui.PRIMARY);
        chooseExport.setOnClickListener(view -> openExportPicker(false));
        actions.addView(chooseExport, new LinearLayout.LayoutParams(0, WRAP, 1));
        exportAll = Ui.button(this, "一键导出全部", Ui.PRIMARY, Ui.ON_PRIMARY);
        exportAll.setOnClickListener(view -> saveZip(null));
        LinearLayout.LayoutParams allLayout = new LinearLayout.LayoutParams(0, WRAP, 1);
        allLayout.setMarginStart(dp(8));
        actions.addView(exportAll, allLayout);

        exportStatus = Ui.text(this, "", 14, Ui.MUTED, false);
        exportStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(exportStatus, pageRow(0, 8, 0));
        exportProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        panel.addView(exportProgress, new LinearLayout.LayoutParams(MATCH, dp(8)));
        updateExportPanel();
        return panel;
    }

    private void updateExportPanel() {
        boolean ready = !zipState.busy && !current.busy && !current.stickers.isEmpty();
        chooseExport.setEnabled(ready);
        exportAll.setEnabled(ready);
        String message = zipState.message;
        if (zipState.total > 0) {
            message += " " + zipState.completed + " / " + zipState.total + " 张";
        } else if (message.isEmpty() && !current.busy && current.stickers.isEmpty()) {
            message = "表情包库为空。";
        }
        exportStatus.setText(message);
        exportStatus.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        exportProgress.setVisibility(zipState.total > 0 ? View.VISIBLE : View.GONE);
        if (zipState.total > 0) {
            exportProgress.setMax(zipState.total);
            exportProgress.setProgress(zipState.completed);
        }
    }

    private void openExportPicker(boolean restoring) {
        if (exportPicker != null || current.stickers.isEmpty() || zipState.busy) {
            return;
        }
        Set<String> selected = model.exportPickerSelection();
        if (!restoring) {
            selected.clear();
        }
        exportPicker = StickerExportPicker.create(this, current.stickers, images, selected,
                this::saveZip, () -> exportPicker = null);
        exportPicker.show();
    }

    private void saveZip(Set<String> selection) {
        if ((selection != null && selection.isEmpty()) || zipState.busy) {
            return;
        }
        if (!model.prepareZipExport(selection)) {
            Toast.makeText(this, "无法准备导出，请检查剩余空间。", Toast.LENGTH_LONG).show();
            return;
        }
        if (exportPicker != null) {
            exportPicker.dismiss();
        }
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT));
        try {
            zipSaver.launch("柴郡表情包-" + timestamp + ".zip");
        } catch (ActivityNotFoundException error) {
            model.finishZipExport(null);
            Toast.makeText(this, "当前设备没有可用的文件选择器。", Toast.LENGTH_LONG).show();
        }
    }

    private void navigateFromDrawer(Destination target) {
        if (target == Destination.HOME) {
            selectCategory(null);
        } else {
            showDestination(target);
            drawer.closeDrawer(sidebar);
        }
    }

    private void selectCategory(String id) {
        clearSelection();
        filter = id;
        showDestination(Destination.HOME);
        grid.scrollToPosition(0);
        showStickers();
        drawer.closeDrawer(sidebar);
    }

    private void showDestination(Destination target) {
        if (destination == Destination.CATEGORIES && target != Destination.CATEGORIES) {
            categorySettings.dismissDialog();
        }
        destination = target;
        boolean home = target == Destination.HOME;
        if (!home) {
            clearSelection();
        }
        updateSelection();
        destinationTitle.setText(home ? getText(R.string.app_name) : target.title);
        count.setVisibility(home ? View.VISIBLE : View.GONE);
        importButton.setVisibility(home ? View.VISIBLE : View.GONE);
        libraryPage.setVisibility(home ? View.VISIBLE : View.GONE);
        categorySettings.setVisibility(target == Destination.CATEGORIES ? View.VISIBLE : View.GONE);
        settingsPage.setVisibility(target == Destination.SETTINGS ? View.VISIBLE : View.GONE);
        tutorialPage.setVisibility(target == Destination.TUTORIAL ? View.VISIBLE : View.GONE);
        infoPage.setVisibility(target == Destination.INFO ? View.VISIBLE : View.GONE);
        sidebar.select(target);
        updateStatusVisibility();
        updateCategoryView();
    }

    private void createStatus(LinearLayout page) {
        statusPanel = Ui.column(this);
        statusPanel.setBackground(Ui.surface(this, Ui.ACCENT_SURFACE, 13));
        statusPanel.setPadding(dp(12), dp(7), dp(12), dp(7));
        page.addView(statusPanel, pageRow(20, 12, 0));
        status = Ui.text(this, "", 13, Ui.INK, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusPanel.addView(status, new LinearLayout.LayoutParams(MATCH, WRAP));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        statusPanel.addView(progress, new LinearLayout.LayoutParams(MATCH, dp(8)));
        resumeImport = Ui.button(this, "继续导入", Ui.SURFACE, Ui.PRIMARY);
        resumeImport.setVisibility(View.GONE);
        resumeImport.setOnClickListener(view -> ImportService.resume(this));
        statusPanel.addView(resumeImport, pageRow(0, 5, 0));
    }

    private void createContent(LinearLayout page, Runnable startImport) {
        FrameLayout content = new FrameLayout(this);
        page.addView(content, new LinearLayout.LayoutParams(MATCH, 0, 1));
        grid = new RecyclerView(this);
        grid.setId(R.id.sticker_grid);
        grid.setClipToPadding(false);
        grid.setPadding(dp(15), 0, dp(15), dp(12));
        int screenWidth = getResources().getConfiguration().screenWidthDp;
        int columns = screenWidth >= 840 ? 4 : screenWidth >= 560 ? 3 : 2;
        grid.setLayoutManager(new GridLayoutManager(this, columns));
        adapter = new StickerAdapter(images, this::clickSticker, this::toggleSelection);
        adapter.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        grid.setAdapter(adapter);
        content.addView(grid, new FrameLayout.LayoutParams(MATCH, MATCH));

        empty = new ScrollView(this);
        empty.setFillViewport(true);
        content.addView(empty, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout card = Ui.column(this);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(26), dp(22), dp(26), dp(34));
        empty.addView(card, new ScrollView.LayoutParams(MATCH, WRAP));

        stack = new StickerStack(this);
        card.addView(stack, new LinearLayout.LayoutParams(dp(160), dp(120)));
        emptyTitle = Ui.text(this, "", 23, Ui.INK, true);
        emptyTitle.setGravity(Gravity.CENTER);
        emptyTitle.setAccessibilityHeading(true);
        card.addView(emptyTitle, pageRow(0, 10, 0));
        emptyMessage = Ui.text(this, "", 15, Ui.MUTED, false);
        emptyMessage.setGravity(Gravity.CENTER);
        card.addView(emptyMessage, pageRow(0, 7, 0));
        emptyAction = Ui.button(this, "选择图片", Ui.PRIMARY, Ui.ON_PRIMARY);
        emptyAction.setOnClickListener(view -> startImport.run());
        LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(WRAP, WRAP);
        action.topMargin = dp(16);
        card.addView(emptyAction, action);
    }

    private void createSelectionBar(LinearLayout page) {
        selectionBar = new LinearLayout(this);
        selectionBar.setGravity(Gravity.CENTER_VERTICAL);
        selectionBar.setBackground(Ui.surface(this, Ui.ACCENT_SURFACE, 14));
        selectionBar.setPaddingRelative(dp(8), dp(3), dp(3), dp(3));
        page.addView(selectionBar, pageRow(15, 5, 8));

        selectionCount = Ui.text(this, "", 13, Ui.INK, true);
        selectionCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        selectionBar.addView(selectionCount, new LinearLayout.LayoutParams(0, WRAP, 1));
        moveSelected = addSelectionAction("改分类", Ui.PRIMARY, this::chooseSelectionCategory);
        removeSelected = addSelectionAction("移除", Ui.RED, this::confirmSelectionRemoval);
        addSelectionAction("取消", Ui.INK, this::clearSelection);
    }

    private Button addSelectionAction(String title, int color, Runnable action) {
        Button button = Ui.button(this, title, Ui.ACCENT_SURFACE, color);
        button.setPadding(dp(8), dp(4), dp(8), dp(4));
        button.setOnClickListener(view -> action.run());
        selectionBar.addView(button, new LinearLayout.LayoutParams(WRAP, WRAP));
        return button;
    }

    private void clickSticker(Sticker sticker) {
        if (selectedStickers.isEmpty()) {
            openSticker(sticker);
        } else {
            toggleSelection(sticker);
        }
    }

    private void toggleSelection(Sticker sticker) {
        if (!selectedStickers.add(sticker.digest)) {
            selectedStickers.remove(sticker.digest);
        }
        updateSelection();
    }

    private void clearSelection() {
        if (!selectedStickers.isEmpty()) {
            selectedStickers.clear();
            updateSelection();
        }
    }

    private void updateSelection() {
        adapter.select(selectedStickers);
        boolean selecting = !selectedStickers.isEmpty();
        selectionBar.setVisibility(selecting ? View.VISIBLE : View.GONE);
        selectionCount.setText("已选 " + selectedStickers.size() + " 张");
        moveSelected.setEnabled(!current.busy);
        removeSelected.setEnabled(!current.busy);
        pageBack.setEnabled(selecting || destination != Destination.HOME);
    }

    private List<Sticker> selectedEntries() {
        List<Sticker> entries = new ArrayList<>();
        for (Sticker sticker : current.stickers) {
            if (selectedStickers.contains(sticker.digest)) {
                entries.add(sticker);
            }
        }
        return entries;
    }

    private void chooseSelectionCategory() {
        List<Sticker> entries = selectedEntries();
        if (entries.isEmpty()) {
            return;
        }
        showLibraryDialog(StickerCategoryPicker.create(this, "为 " + entries.size() + " 张表情设置相同分类",
                current.categories, category -> entries.stream().allMatch(sticker -> sticker.belongsTo(category.id)),
                selected -> {
                    clearSelection();
                    model.setCategories(entries, selected);
                }));
    }

    private void confirmSelectionRemoval() {
        List<Sticker> entries = selectedEntries();
        if (entries.isEmpty()) {
            return;
        }
        showLibraryDialog(new AlertDialog.Builder(this)
                .setTitle("移除选中的 " + entries.size() + " 张表情？")
                .setMessage("将从表情包库移除所选图片，相册里的原图会保留。")
                .setNegativeButton("取消", null)
                .setPositiveButton("移除", (ignored, which) -> {
                    clearSelection();
                    model.delete(entries);
                })
                .create());
        libraryDialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(getColor(Ui.RED));
    }

    private void showLibraryDialog(AlertDialog dialog) {
        libraryDialog = dialog;
        dialog.setOnDismissListener(ignored -> libraryDialog = null);
        dialog.show();
    }

    private void showState(LibraryViewModel.State state) {
        boolean changed = state.stickers != current.stickers;
        current = state;
        updateExportPanel();
        if (restoreExportPicker && !state.busy) {
            restoreExportPicker = false;
            openExportPicker(true);
        }
        importButton.setEnabled(!state.busy);
        importButton.setAlpha(state.busy ? 0.58f : 1f);
        if (changed && !selectedStickers.isEmpty()) {
            Set<String> available = new LinkedHashSet<>();
            state.stickers.forEach(sticker -> available.add(sticker.digest));
            selectedStickers.retainAll(available);
        }
        updateSelection();
        updateCategoryView();
        updateStatusVisibility();
        boolean paused = model.importPaused();
        resumeImport.setVisibility(paused && !state.busy ? View.VISIBLE : View.GONE);
        progress.setVisibility(state.total > 0 ? View.VISIBLE : View.GONE);
        if (state.total > 0) {
            status.setText(state.message + (paused ? "\n已处理 " : " ")
                    + state.processed + " / " + state.total + " 张");
            progress.setMax(state.total);
            progress.setProgress(state.processed);
        } else {
            status.setText(state.message);
        }
        if (changed || state.stickers.isEmpty()) {
            showStickers();
        }
        if (restoredDetail != null) {
            for (Sticker sticker : state.stickers) {
                if (sticker.digest.equals(restoredDetail)) {
                    restoredDetail = null;
                    openSticker(sticker);
                    break;
                }
            }
            if (!state.busy) {
                restoredDetail = null;
            }
        }
    }

    private void updateStatusVisibility() {
        boolean libraryScreen = destination == Destination.HOME || destination == Destination.CATEGORIES;
        boolean visible = libraryScreen && (current.busy || !current.message.isEmpty());
        statusPanel.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void updateCategoryView() {
        String title = CategoryTabs.shortcutTitle(filter);
        if (title == null) {
            for (LibraryCategory category : current.categories) {
                if (category.id.equals(filter)) {
                    title = category.title;
                    break;
                }
            }
        }
        if (title == null && !current.busy) {
            filter = null;
        }
        count.setText(title == null ? "本地收藏 " + current.stickers.size() + " 张" : title);
        categoryTabs.render(current.categories, filter);
        categorySettings.render(current.categories, filter, current.busy);
    }

    private void showStickers() {
        StickerSearch query = new StickerSearch(search.getText());
        List<Sticker> visible = new ArrayList<>();
        for (Sticker sticker : current.stickers) {
            if (matchesFilter(sticker) && query.matches(sticker)) {
                visible.add(sticker);
            }
        }
        if (CategoryTabs.RECENT.equals(filter)) {
            visible.sort(Comparator.comparingLong((Sticker sticker) -> sticker.sharedAt).reversed());
        }
        adapter.submitList(visible);
        grid.setVisibility(visible.isEmpty() ? View.GONE : View.VISIBLE);
        if (!visible.isEmpty() || (current.busy && current.stickers.isEmpty())) {
            empty.setVisibility(View.GONE);
            return;
        }

        empty.setVisibility(View.VISIBLE);
        boolean newLibrary = current.stickers.isEmpty() && filter == null && query.isEmpty();
        stack.setVisibility(newLibrary ? View.VISIBLE : View.GONE);
        emptyAction.setVisibility(newLibrary ? View.VISIBLE : View.GONE);
        if (newLibrary) {
            emptyTitle.setText("表情包库还是空的");
            emptyMessage.setText("导入图片后，可按文件名、标签或已保存的图片文字搜索。");
        } else if (!query.isEmpty()) {
            emptyTitle.setText("没有找到匹配的表情包");
            emptyMessage.setText("试试其他关键词，或切换到「全部」。");
        } else if (CategoryTabs.FAVORITES.equals(filter)) {
            emptyTitle.setText("还没有收藏的表情");
            emptyMessage.setText("打开表情详情，点「收藏」。");
        } else if (CategoryTabs.RECENT.equals(filter)) {
            emptyTitle.setText("还没有分享记录");
            emptyMessage.setText("从表情详情发起分享后，图片会出现在这里。");
        } else {
            emptyTitle.setText("这个分类还没有图片");
            emptyMessage.setText("可以在表情包详情里修改分类。");
        }
    }

    private boolean matchesFilter(Sticker sticker) {
        if (CategoryTabs.FAVORITES.equals(filter)) {
            return sticker.favorite;
        }
        if (CategoryTabs.RECENT.equals(filter)) {
            return sticker.sharedAt > 0;
        }
        return filter == null || sticker.belongsTo(filter);
    }

    private void openSticker(Sticker sticker) {
        if (detail != null && detail.isShowing()) {
            return;
        }
        detailDigest = sticker.digest;
        detail = new StickerDetail(this, sticker, current.categories, model, images, !current.busy,
                () -> saveAnimation(sticker))
                .show(() -> {
                    detail = null;
                    detailDigest = null;
                });
    }

    private void saveAnimation(Sticker sticker) {
        if (!sticker.file.isFile()) {
            Toast.makeText(this, "图片已不存在，请重新导入。", Toast.LENGTH_SHORT).show();
            return;
        }
        animationToSave = StickerSharing.originalUri(this, sticker);
        Intent createFile = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(sticker.mimeType)
                .putExtra(Intent.EXTRA_TITLE, StickerSharing.fileName(sticker));
        try {
            animationSaver.launch(createFile);
        } catch (ActivityNotFoundException error) {
            animationToSave = null;
            Toast.makeText(this, "当前设备没有可用的文件选择器。", Toast.LENGTH_LONG).show();
        }
    }

    private LinearLayout.LayoutParams pageRow(int side, int top, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.setMargins(dp(side), dp(top), dp(side), dp(bottom));
        return params;
    }

    private int dp(float value) {
        return Ui.dp(this, value);
    }
}
