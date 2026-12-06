package cf.playhi.freezeyou.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.Serializable;
import java.util.Collections;
import java.util.Date;

import cf.playhi.freezeyou.Freeze;
import cf.playhi.freezeyou.R;
import cf.playhi.freezeyou.app.FreezeYouBaseActivity;
import cf.playhi.freezeyou.utils.CriticalPackagesUtils;
import cf.playhi.freezeyou.utils.FUFUtils;
import cf.playhi.freezeyou.utils.LauncherShortcutUtils;
import cf.playhi.freezeyou.utils.SettingsUtils;
import cf.playhi.freezeyou.utils.ShortcutTokenUtils;
import cf.playhi.freezeyou.utils.ThemeUtils;

import static cf.playhi.freezeyou.app.FreezeYouAlertDialogBuilderKt.FreezeYouAlertDialogBuilder;
import static cf.playhi.freezeyou.storage.key.DefaultMultiProcessMMKVStorageBooleanKeys.needConfirmWhenFreezeUseShortcutAutoFUF;
import static cf.playhi.freezeyou.storage.key.DefaultMultiProcessMMKVStorageBooleanKeys.openImmediatelyAfterUnfreezeUseShortcutAutoFUF;
import static cf.playhi.freezeyou.utils.ApplicationIconUtils.getApplicationIcon;
import static cf.playhi.freezeyou.utils.ApplicationIconUtils.getBitmapFromDrawable;
import static cf.playhi.freezeyou.utils.ApplicationInfoUtils.getApplicationInfoFromPkgName;
import static cf.playhi.freezeyou.utils.FUFUtils.realGetFrozenStatus;
import static cf.playhi.freezeyou.utils.LauncherShortcutUtils.createShortCut;
import static cf.playhi.freezeyou.utils.MoreUtils.requestOpenWebSite;
import static cf.playhi.freezeyou.utils.ThemeUtils.processActionBar;
import static cf.playhi.freezeyou.utils.ThemeUtils.processSetTheme;
import static cf.playhi.freezeyou.utils.ToastUtils.showToast;

public class LauncherShortcutConfirmAndGenerateActivity extends FreezeYouBaseActivity {

    private static final int REQUEST_TARGET = 8;
    private static final int REQUEST_PACKAGE = 11;
    private static final int REQUEST_ICON = 21;

    /**
     * Keeps the unsaved shortcut fields, picked icon, and advanced-panel toggle across
     * configuration changes such as screen rotation.
     */
    public static class ShortcutDraftViewModel extends ViewModel {
        boolean initialized;
        boolean requestFromLauncher;
        boolean activityShortcutMode;
        boolean openTargetPickerOnNextInit;
        Class<?> targetSelfCls;
        String pkgName = "";
        String displayName = "";
        String target = "";
        String task = "";
        String shortcutId = "";
        Drawable finalDrawable;
        boolean advancedExpanded;
    }

    private ShortcutDraftViewModel mDraft;
    private boolean mBindingDraft;

    private TextView mPreviewNameTextView;
    private TextView mPreviewPackageTextView;
    private EditText mPackageEditText;
    private EditText mDisplayNameEditText;
    private EditText mTargetEditText;
    private EditText mTaskEditText;
    private EditText mIdEditText;
    private ImageButton mIconImageButton;
    private MaterialButton mAdvancedToggleButton;
    private LinearLayout mAdvancedContainer;
    private Button mGenerateButton;
    private Button mSimulateButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        processSetTheme(this);
        super.onCreate(savedInstanceState);
        processActionBar(getSupportActionBar());

        setContentView(R.layout.lscaga_main);

        mDraft = new ViewModelProvider(this).get(ShortcutDraftViewModel.class);
        bindViews();

        if (!mDraft.initialized) {
            Intent intent = getIntent();
            mDraft.requestFromLauncher = intent != null && Intent.ACTION_CREATE_SHORTCUT.equals(intent.getAction());
            mDraft.activityShortcutMode = intent != null && intent.getBooleanExtra("activityShortcutMode", false);
            // Not after a rotation: the picked activity is already in the draft, and reopening
            // the list would throw it away.
            mDraft.openTargetPickerOnNextInit = mDraft.activityShortcutMode && savedInstanceState == null;
            mDraft.targetSelfCls = resolveTargetSelfClass(intent, mDraft.requestFromLauncher);
            initializeDraftFromIntent(intent);
            mDraft.initialized = true;
        }

        wireViewListeners();
        applyModeAndDraftToViews();

        if (mDraft.activityShortcutMode && mDraft.openTargetPickerOnNextInit) {
            mDraft.openTargetPickerOnNextInit = false;
            startSelectTargetActivityForResult(mDraft.pkgName);
        }
    }

    private static Class<?> resolveTargetSelfClass(Intent intent, boolean requestFromLauncher) {
        if (requestFromLauncher || intent == null) {
            return Freeze.class;
        }
        try {
            Serializable s = intent.getSerializableExtra("class");
            if (s instanceof Class) {
                Class<?> cls = (Class<?>) s;
                if (Activity.class.isAssignableFrom(cls)
                        && LauncherShortcutUtils.isAllowedShortcutClass(cls.getName())) {
                    return cls;
                }
            }
        } catch (Exception ignored) {
        }
        return Freeze.class;
    }

    private void bindViews() {
        mPreviewNameTextView = findViewById(R.id.lscaga_preview_name_textView);
        mPreviewPackageTextView = findViewById(R.id.lscaga_preview_package_textView);
        mPackageEditText = findViewById(R.id.lscaga_package_editText);
        mDisplayNameEditText = findViewById(R.id.lscaga_displayName_editText);
        mTargetEditText = findViewById(R.id.lscaga_target_editText);
        mTaskEditText = findViewById(R.id.lscaga_task_editText);
        mIdEditText = findViewById(R.id.lscaga_id_editText);
        mIconImageButton = findViewById(R.id.lscaga_icon_imageButton);
        mAdvancedToggleButton = findViewById(R.id.lscaga_advanced_toggle_button);
        mAdvancedContainer = findViewById(R.id.lscaga_advanced_container);
        mGenerateButton = findViewById(R.id.lscaga_generate_button);
        mSimulateButton = findViewById(R.id.lscaga_simulate_button);
    }

    @Override
    public boolean onCreateOptionsMenu(@NonNull Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.lscaga_menu, menu);
        String cTheme = ThemeUtils.getUiTheme(this);
        if ("white".equals(cTheme) || "default".equals(cTheme)) {
            menu.findItem(R.id.lscaga_menu_help).setIcon(R.drawable.ic_action_help_outline_light);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case android.R.id.home:
                finish();
                return true;
            case R.id.lscaga_menu_help:
                requestOpenWebSite(this,
                        String.format("https://www.zidon.net/%1$s/guide/schedules.html",
                                getString(R.string.correspondingAndAvailableWebsiteUrlLanguageCode)));
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        switch (requestCode) {
            case REQUEST_TARGET:
                if (resultCode == RESULT_OK && data != null) {
                    mDraft.target = checkAndAvoidNull(data.getStringExtra("name"), "");
                    mDraft.shortcutId = checkAndAvoidNull(data.getStringExtra("id"), mDraft.shortcutId);
                    mDraft.displayName = checkAndAvoidNull(data.getStringExtra("label"), mDraft.displayName);
                    Bitmap bm = data.getParcelableExtra("icon");
                    if (bm != null) {
                        mDraft.finalDrawable = new BitmapDrawable(getApplicationContext().getResources(), bm);
                    }
                    applyModeAndDraftToViews();
                } else if (mDraft.activityShortcutMode && mDraft.target.isEmpty()) {
                    // The pick is the whole point of this screen; a cancelled picker leaves
                    // nothing to generate.
                    finish();
                }
                break;
            case REQUEST_PACKAGE:
                if (resultCode == RESULT_OK && data != null) {
                    setIntent(data);
                    // A different package means a different activity list, so ask again.
                    mDraft.openTargetPickerOnNextInit = mDraft.activityShortcutMode;
                    initializeDraftFromIntent(data);
                    applyModeAndDraftToViews();
                    if (mDraft.openTargetPickerOnNextInit) {
                        mDraft.openTargetPickerOnNextInit = false;
                        startSelectTargetActivityForResult(mDraft.pkgName);
                    }
                }
                break;
            case REQUEST_ICON:
                if (resultCode == RESULT_OK && data != null) {
                    Bitmap iconBitmap = data.getParcelableExtra("Icon");
                    if (iconBitmap != null) {
                        mDraft.finalDrawable = new BitmapDrawable(getApplicationContext().getResources(), iconBitmap);
                        mIconImageButton.setImageDrawable(mDraft.finalDrawable);
                    }
                }
                break;
            default:
                break;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mDraft != null && mDraft.activityShortcutMode) {
            updateActionButtons();
        }
    }

    private String checkAndAvoidNull(String s, String alternate) {
        return s == null ? (alternate == null ? "" : alternate) : s;
    }

    private void initializeDraftFromIntent(Intent source) {
        String name = source == null ? getString(R.string.name)
                : checkAndAvoidNull(source.getStringExtra("name"), getString(R.string.name));
        String id = source == null ? Long.toString(new Date().getTime())
                : checkAndAvoidNull(source.getStringExtra("id"), Long.toString(new Date().getTime()));
        String pkgName = source == null ? getString(R.string.plsSelect)
                : checkAndAvoidNull(source.getStringExtra("pkgName"), getString(R.string.plsSelect));

        mDraft.displayName = name;
        mDraft.shortcutId = id;
        mDraft.pkgName = pkgName;
        // In the activity-shortcut mode the target is the picked activity itself: no "launch
        // the app" default until the auto-opened picker returns.
        mDraft.target = mDraft.activityShortcutMode ? "" : getString(R.string.launch);
        mDraft.task = "";
        mDraft.finalDrawable = resolveDefaultIcon(getApplicationContext(), pkgName);
    }

    private Drawable resolveDefaultIcon(Context appContext, String pkgName) {
        if (pkgName == null) {
            return ContextCompat.getDrawable(appContext, R.drawable.grid_add);
        }
        switch (pkgName) {
            case "cf.playhi.freezeyou.extra.fuf":
            case "OF":
            case "UF":
            case "OO":
            case "OOU":
            case "FOQ":
            case "OS":
            case "OU":
            case "UFU":
                return ContextCompat.getDrawable(appContext, R.mipmap.ic_launcher_round);
            case "cf.playhi.freezeyou.extra.oklock":
                return ContextCompat.getDrawable(appContext, R.drawable.screenlock);
            default:
                if (pkgName.startsWith("CATEGORY") || pkgName.startsWith("FORCESTOPCATEGORY")) {
                    return ContextCompat.getDrawable(appContext, R.mipmap.ic_launcher_round);
                }
                if (getString(R.string.plsSelect).equals(pkgName)) {
                    return ContextCompat.getDrawable(appContext, R.drawable.grid_add);
                }
                return getApplicationIcon(
                        appContext,
                        pkgName,
                        getApplicationInfoFromPkgName(pkgName, appContext),
                        false
                );
        }
    }

    private void wireViewListeners() {
        View.OnClickListener pickPackageListener = v -> startSelectPackageActivityForResult();
        findViewById(R.id.lscaga_package_button).setOnClickListener(pickPackageListener);
        mPackageEditText.setOnClickListener(pickPackageListener);

        View.OnClickListener pickTargetListener = v -> {
            if (!mDraft.activityShortcutMode) {
                startSelectTargetActivityForResult(mDraft.pkgName);
            }
        };
        findViewById(R.id.lscaga_target_button).setOnClickListener(pickTargetListener);
        mTargetEditText.setOnClickListener(pickTargetListener);

        mIconImageButton.setOnClickListener(v ->
                startActivityForResult(
                        new Intent(
                                LauncherShortcutConfirmAndGenerateActivity.this,
                                SelectShortcutIconActivity.class
                        ),
                        REQUEST_ICON
                )
        );

        mAdvancedToggleButton.setOnClickListener(v -> {
            mDraft.advancedExpanded = !mDraft.advancedExpanded;
            updateAdvancedVisibility();
        });

        mDisplayNameEditText.addTextChangedListener(new SimpleAfterTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                if (!mBindingDraft) {
                    mDraft.displayName = s.toString();
                    updateHeaderPreview();
                }
            }
        });
        mTaskEditText.addTextChangedListener(new SimpleAfterTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                if (!mBindingDraft) {
                    mDraft.task = s.toString();
                }
            }
        });
        mIdEditText.addTextChangedListener(new SimpleAfterTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                if (!mBindingDraft) {
                    mDraft.shortcutId = s.toString();
                }
            }
        });

        findViewById(R.id.lscaga_cancel_button).setOnClickListener(v -> finish());
        mSimulateButton.setOnClickListener(v -> onSimulateClicked());
        mGenerateButton.setOnClickListener(v -> onGenerateClicked());
    }

    private void applyModeAndDraftToViews() {
        mBindingDraft = true;
        try {
            mPackageEditText.setText(mDraft.pkgName);
            mDisplayNameEditText.setText(mDraft.displayName);
            mTargetEditText.setText(mDraft.target);
            mTaskEditText.setText(mDraft.task);
            mIdEditText.setText(mDraft.shortcutId);
            if (mDraft.finalDrawable != null) {
                mIconImageButton.setImageDrawable(mDraft.finalDrawable);
            }
        } finally {
            mBindingDraft = false;
        }

        updateHeaderPreview();

        if (mDraft.activityShortcutMode) {
            hidePackagePicker();
            hideFieldsThatBelongToFreezing();
            prepareTargetAsReadOnly();
            mAdvancedToggleButton.setVisibility(View.GONE);
            mAdvancedContainer.setVisibility(View.GONE);
        } else {
            showPackagePickerAndFreezingFields();
            mAdvancedToggleButton.setVisibility(View.VISIBLE);
            updateAdvancedVisibility();
        }

        updateSimulateVisibility();
        updateActionButtons();
    }

    private void updateHeaderPreview() {
        String namePreview = mDraft.displayName.trim().isEmpty()
                ? getString(R.string.name)
                : mDraft.displayName;
        mPreviewNameTextView.setText(namePreview);

        boolean hasPkg = mDraft.pkgName != null
                && !mDraft.pkgName.trim().isEmpty()
                && !getString(R.string.plsSelect).equals(mDraft.pkgName);
        if (hasPkg) {
            mPreviewPackageTextView.setText(mDraft.pkgName);
            mPreviewPackageTextView.setVisibility(View.VISIBLE);
        } else {
            mPreviewPackageTextView.setVisibility(View.GONE);
        }
    }

    private void updateAdvancedVisibility() {
        if (mDraft.activityShortcutMode) {
            return;
        }
        mAdvancedContainer.setVisibility(mDraft.advancedExpanded ? View.VISIBLE : View.GONE);
        mAdvancedToggleButton.setText(
                mDraft.advancedExpanded ? R.string.hideAdvancedOptions : R.string.showAdvancedOptions
        );
        mAdvancedToggleButton.setIconResource(
                mDraft.advancedExpanded ? R.drawable.ic_expand_less : R.drawable.ic_expand_more
        );
    }

    private void showPackagePickerAndFreezingFields() {
        int[] visibleIds = {
                R.id.lscaga_package_textView,
                R.id.lscaga_package_linearLayout,
                R.id.lscaga_package_hint_textView,
                R.id.lscaga_target_button,
                R.id.lscaga_target_hint_textView,
                R.id.lscaga_task_textView,
                R.id.lscaga_task_editText,
                R.id.lscaga_id_textView,
                R.id.lscaga_id_editText
        };
        for (int id : visibleIds) {
            View view = findViewById(id);
            if (view != null) {
                view.setVisibility(View.VISIBLE);
            }
        }
    }

    private void hideFieldsThatBelongToFreezing() {
        int[] ids = {
                R.id.lscaga_task_textView,
                R.id.lscaga_task_editText,
                R.id.lscaga_id_textView,
                R.id.lscaga_id_editText
        };
        for (int id : ids) {
            View view = findViewById(id);
            if (view != null) {
                view.setVisibility(View.GONE);
            }
        }
    }

    private void hidePackagePicker() {
        int[] ids = {
                R.id.lscaga_package_textView,
                R.id.lscaga_package_linearLayout,
                R.id.lscaga_package_hint_textView
        };
        for (int id : ids) {
            View view = findViewById(id);
            if (view != null) {
                view.setVisibility(View.GONE);
            }
        }
    }

    private void prepareTargetAsReadOnly() {
        mTargetEditText.setKeyListener(null);
        mTargetEditText.setCursorVisible(false);
        findViewById(R.id.lscaga_target_button).setVisibility(View.GONE);
        findViewById(R.id.lscaga_target_hint_textView).setVisibility(View.GONE);
    }

    private void updateActionButtons() {
        if (!mDraft.activityShortcutMode) {
            mGenerateButton.setEnabled(true);
            mSimulateButton.setEnabled(true);
            return;
        }
        boolean picked = mTargetEditText.length() > 0;
        mGenerateButton.setEnabled(picked);
        mSimulateButton.setEnabled(picked);
    }

    private void updateSimulateVisibility() {
        if (mDraft.pkgName == null
                || mDraft.pkgName.trim().isEmpty()
                || getString(R.string.plsSelect).equals(mDraft.pkgName)
                || isBatchOrSystemShortcut(mDraft.pkgName)) {
            mSimulateButton.setVisibility(View.GONE);
        } else {
            mSimulateButton.setVisibility(View.VISIBLE);
        }
    }

    private boolean isBatchOrSystemShortcut(String pkgName) {
        if (mDraft.targetSelfCls != null && !Freeze.class.equals(mDraft.targetSelfCls)) {
            return true;
        }
        if (pkgName == null) {
            return false;
        }
        switch (pkgName) {
            case "cf.playhi.freezeyou.extra.fuf":
            case "cf.playhi.freezeyou.extra.oklock":
            case "OF":
            case "UF":
            case "OO":
            case "OOU":
            case "FOQ":
            case "OS":
            case "OU":
            case "UFU":
                return true;
            default:
                return pkgName.startsWith("CATEGORY") || pkgName.startsWith("FORCESTOPCATEGORY");
        }
    }

    private void syncDraftFromInputs() {
        mDraft.pkgName = mPackageEditText.getText().toString();
        mDraft.displayName = mDisplayNameEditText.getText().toString();
        mDraft.target = mTargetEditText.getText().toString();
        mDraft.task = mTaskEditText.getText().toString();
        mDraft.shortcutId = mIdEditText.getText().toString();
    }

    private void onGenerateClicked() {
        syncDraftFromInputs();
        String pkgName = mDraft.pkgName;
        if (!mDraft.activityShortcutMode
                && (pkgName == null || pkgName.trim().isEmpty() || getString(R.string.plsSelect).equals(pkgName))) {
            showToast(this, R.string.plsSelect);
            return;
        }
        Drawable icon = mDraft.finalDrawable;
        if (icon == null) {
            icon = ContextCompat.getDrawable(getApplicationContext(), R.drawable.grid_add);
        }
        Context context = getApplicationContext();
        String title = mDraft.displayName;
        String rawTarget = mDraft.target;
        String tasks = mDraft.task;
        String normalizedTarget = FUFUtils.normalizeSelectedTarget(this, rawTarget);
        if (mDraft.requestFromLauncher) {
            Intent shortcutIntent = new Intent(LauncherShortcutConfirmAndGenerateActivity.this, Freeze.class);
            shortcutIntent.putExtra("pkgName", pkgName);
            shortcutIntent.putExtra("target", normalizedTarget);
            shortcutIntent.putExtra("tasks", tasks);
            shortcutIntent.putExtra("justLaunch", mDraft.activityShortcutMode);
            ShortcutTokenUtils.attachToken(shortcutIntent, ShortcutTokenUtils.ACTION_FREEZE);
            Intent intent = new Intent();
            intent.putExtra(Intent.EXTRA_SHORTCUT_INTENT, shortcutIntent);
            intent.putExtra(Intent.EXTRA_SHORTCUT_NAME, title);
            intent.putExtra(Intent.EXTRA_SHORTCUT_ICON, getBitmapFromDrawable(icon));
            setResult(RESULT_OK, intent);
            finish();
        } else {
            String shortcutId = mDraft.shortcutId;
            // An empty id makes ShortcutInfo.Builder throw; fall back to a time-based one.
            if (shortcutId == null || shortcutId.trim().isEmpty()) {
                shortcutId = Long.toString(new Date().getTime());
            }
            createShortCut(
                    title,
                    pkgName,
                    icon,
                    mDraft.targetSelfCls,
                    shortcutId,
                    context,
                    normalizedTarget,
                    tasks,
                    mDraft.activityShortcutMode
            );
        }
    }

    private void onSimulateClicked() {
        syncDraftFromInputs();
        final String currentPkgName = mDraft.pkgName;
        if (currentPkgName == null
                || currentPkgName.trim().isEmpty()
                || getString(R.string.plsSelect).equals(currentPkgName)) {
            return;
        }
        final String rawTarget = mDraft.target;
        final String tasks = mDraft.task;
        final String normalizedTarget = FUFUtils.normalizeSelectedTarget(this, rawTarget);
        final String displayTarget = rawTarget == null || rawTarget.trim().isEmpty()
                ? getString(R.string.launch)
                : rawTarget.trim();

        boolean frozen = realGetFrozenStatus(this, currentPkgName, null);
        boolean isCritical = !CriticalPackagesUtils
                .findCriticalPackages(this, Collections.singletonList(currentPkgName))
                .isEmpty();
        String clickAction = SettingsUtils.resolveShortcutClickAction();
        boolean openAfterUnfreeze = openImmediatelyAfterUnfreezeUseShortcutAutoFUF.getValue(null);
        boolean confirmBeforeFreeze = needConfirmWhenFreezeUseShortcutAutoFUF.getValue(null);

        @StringRes int actionResId = describeShortcutAction(
                clickAction,
                frozen,
                openAfterUnfreeze,
                confirmBeforeFreeze,
                isCritical,
                mDraft.activityShortcutMode,
                normalizedTarget
        );

        String message = buildSimulateConfirmationMessage(
                getString(actionResId),
                currentPkgName,
                getString(R.string.shortcutTargetValue, displayTarget),
                tasks != null && !tasks.trim().isEmpty()
                        ? getString(R.string.shortcutTaskValue, tasks.trim())
                        : null
        );

        FreezeYouAlertDialogBuilder(this)
                .setTitle(R.string.testShortcut)
                .setMessage(message)
                .setPositiveButton(R.string.runNow, (dialog, which) ->
                        launchSimulateIntent(currentPkgName, normalizedTarget, tasks))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void launchSimulateIntent(String pkgName, String normalizedTarget, String tasks) {
        Intent simIntent = new Intent(LauncherShortcutConfirmAndGenerateActivity.this, Freeze.class)
                .putExtra("pkgName", pkgName)
                .putExtra("target", normalizedTarget)
                .putExtra("tasks", tasks)
                .putExtra("justLaunch", mDraft.activityShortcutMode);
        ShortcutTokenUtils.attachToken(simIntent, ShortcutTokenUtils.ACTION_FREEZE);
        startActivity(simIntent);
    }

    /**
     * Resolves which Freeze.class outcome tapping the generated shortcut will trigger, mirroring
     * {@link cf.playhi.freezeyou.viewmodel.FreezeActivityViewModel#go()}.
     */
    @StringRes
    public static int describeShortcutAction(
            String clickAction,
            boolean frozen,
            boolean openAfterUnfreeze,
            boolean confirmBeforeFreeze,
            boolean isCritical,
            boolean justLaunch,
            String normalizedTarget
    ) {
        if (justLaunch) {
            return frozen ? R.string.UFAndRun : R.string.launch;
        }
        boolean onlyUnfreeze = FUFUtils.isOnlyUnfreezeTarget(normalizedTarget);
        if ("toggle".equals(clickAction)) {
            if (frozen) {
                return (openAfterUnfreeze && !onlyUnfreeze)
                        ? R.string.UFAndRun
                        : R.string.UFImmediately;
            }
            return (isCritical || confirmBeforeFreeze)
                    ? R.string.chooseAction
                    : R.string.freezeImmediately;
        }
        if ("open_and_uf".equals(clickAction)) {
            if (onlyUnfreeze) {
                return R.string.onlyUnfreeze;
            }
            return frozen ? R.string.UFAndRun : R.string.launch;
        }
        return R.string.chooseAction;
    }

    public static String buildSimulateConfirmationMessage(
            String actionLabel,
            String pkgName,
            String targetLine,
            String taskLine
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append(actionLabel).append('\n').append(pkgName).append('\n').append(targetLine);
        if (taskLine != null && !taskLine.trim().isEmpty()) {
            sb.append('\n').append(taskLine);
        }
        return sb.toString();
    }

    private void startSelectPackageActivityForResult() {
        startActivityForResult(
                new Intent(LauncherShortcutConfirmAndGenerateActivity.this, FUFLauncherShortcutCreator.class)
                        .putExtra("returnPkgName", true),
                REQUEST_PACKAGE
        );
    }

    private void startSelectTargetActivityForResult(final String pkgName) {
        try {
            // Only that the package exists. Asking for its activities here as well used to throw
            // for a package too large to cross a binder transaction — Google Play services,
            // Settings — and the picker then refused to open at all, although it knows how to
            // read those from the APK instead.
            //
            // The flag is what the rest of the application uses (see ApplicationInfoUtils): a
            // frozen package is disabled or hidden, and without it the lookup throws for exactly
            // the applications this screen is most wanted for.
            //noinspection deprecation
            getPackageManager().getApplicationInfo(
                    pkgName, PackageManager.GET_UNINSTALLED_PACKAGES);
            startActivityForResult(
                    new Intent(
                            LauncherShortcutConfirmAndGenerateActivity.this,
                            SelectTargetActivityActivity.class)
                            .putExtra("pkgName", pkgName)
                            .putExtra("activityShortcutMode", mDraft.activityShortcutMode),
                    REQUEST_TARGET
            );
        } catch (PackageManager.NameNotFoundException e) {
            e.printStackTrace();
            showToast(LauncherShortcutConfirmAndGenerateActivity.this, R.string.packageNotFound);
        } catch (Exception e) {
            e.printStackTrace();
            showToast(LauncherShortcutConfirmAndGenerateActivity.this,
                    getString(R.string.failed) + File.separator + e.getLocalizedMessage());
        }
    }

    private abstract static class SimpleAfterTextWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }
    }
}
