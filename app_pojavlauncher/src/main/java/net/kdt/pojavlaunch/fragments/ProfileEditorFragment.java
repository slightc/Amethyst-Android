package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.util.Base64OutputStream;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.widget.SwitchCompat;
import com.kdt.mcgui.ProgressLayout;
import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.modloaders.ProfileMods;
import net.kdt.pojavlaunch.modloaders.PerformanceMod;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatCheckBox;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.multirt.MultiRTUtils;
import net.kdt.pojavlaunch.multirt.RTSpinnerAdapter;
import net.kdt.pojavlaunch.multirt.Runtime;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.profiles.ProfileIconCache;
import net.kdt.pojavlaunch.profiles.VersionSelectorDialog;
import net.kdt.pojavlaunch.utils.CropperUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;

public class ProfileEditorFragment extends Fragment implements CropperUtils.CropperListener{
    public static final String TAG = "ProfileEditorFragment";
    public static final String DELETED_PROFILE = "deleted_profile";

    private String mProfileKey;
    private MinecraftProfile mTempProfile = null;
    private String mValueToConsume = "";
    private Button mSaveButton, mDeleteButton, mControlSelectButton, mGameDirButton, mVersionSelectButton;
    private Spinner mDefaultRuntime, mDefaultRenderer;
    private CheckBox mUseANGLE;
    private SwitchCompat controller, snapshots;
    private ShaderControls shaders;
    private final EnumMap<PerformanceMod, SwitchCompat> performance = new EnumMap<>(PerformanceMod.class);
    private TextView controllerNote, sodiumNote;
    private EditText mDefaultName, mDefaultJvmArgument;
    private TextView mDefaultPath, mDefaultVersion, mDefaultControl;
    private ImageView mProfileIcon;
    private final ActivityResultLauncher<?> mCropperLauncher = CropperUtils.registerCropper(this, this);

    private List<String> mRenderNames;

    public ProfileEditorFragment(){
        super(R.layout.fragment_profile_editor);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        // Paths, which can be changed
        String value = (String) ExtraCore.consumeValue(ExtraConstants.FILE_SELECTOR);
        if(value != null){
            if(mValueToConsume.equals(FileSelectorFragment.BUNDLE_SELECT_FOLDER)){
                mTempProfile.gameDir = value;
            }else{
                mTempProfile.controlFile = value;
            }
        }
        return super.onCreateView(inflater, container, savedInstanceState);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        bindViews(view);

        Tools.RenderersList renderersList = Tools.getCompatibleRenderers(view.getContext());
        mRenderNames = renderersList.rendererIds;
        List<String> renderList = new ArrayList<>(renderersList.rendererDisplayNames.length + 1);
        renderList.addAll(Arrays.asList(renderersList.rendererDisplayNames));
        renderList.add(view.getContext().getString(R.string.global_default));
        mDefaultRenderer.setAdapter(new ArrayAdapter<>(getContext(), R.layout.item_simple_list_1, renderList));

        // Set up behaviors
        mSaveButton.setOnClickListener(v -> save());

        mDeleteButton.setOnClickListener(v -> {
            if(LauncherProfiles.mainProfileJson.profiles.size() > 1){
                ProfileIconCache.dropIcon(mProfileKey);
                LauncherProfiles.mainProfileJson.profiles.remove(mProfileKey);
                LauncherProfiles.write();
                ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, DELETED_PROFILE);
            }

            Tools.removeCurrentFragment(requireActivity());
        });


        View.OnClickListener gameDirListener = getGameDirListener();
        mGameDirButton.setOnClickListener(gameDirListener);
        mDefaultPath.setOnClickListener(gameDirListener);

        View.OnClickListener controlSelectListener = getControlSelectListener();
        mControlSelectButton.setOnClickListener(controlSelectListener);
        mDefaultControl.setOnClickListener(controlSelectListener);

        // Setup the expendable list behavior
        View.OnClickListener versionSelectListener = getVersionSelectListener();
        mVersionSelectButton.setOnClickListener(versionSelectListener);
        mDefaultVersion.setOnClickListener(versionSelectListener);

        mUseANGLE.setOnClickListener(v -> mTempProfile.useANGLE = ((CheckBox) v).isChecked());

        // Set up the icon change click listener
        mProfileIcon.setOnClickListener(v -> CropperUtils.startCropper(mCropperLauncher));

        loadValues(LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, ""), view.getContext());
    }

    private View.OnClickListener getGameDirListener() {
        return v -> {
            Bundle bundle = new Bundle(2);
            bundle.putBoolean(FileSelectorFragment.BUNDLE_SELECT_FOLDER, true);
            bundle.putString(FileSelectorFragment.BUNDLE_ROOT_PATH, Tools.DIR_GAME_HOME);
            bundle.putBoolean(FileSelectorFragment.BUNDLE_SHOW_FILE, false);
            mValueToConsume = FileSelectorFragment.BUNDLE_SELECT_FOLDER;

            Tools.swapFragment(requireActivity(),
                    FileSelectorFragment.class, FileSelectorFragment.TAG, bundle);
        };
    }

    private View.OnClickListener getControlSelectListener() {
        return v -> {
            Bundle bundle = new Bundle(3);
            bundle.putBoolean(FileSelectorFragment.BUNDLE_SELECT_FOLDER, false);
            bundle.putString(FileSelectorFragment.BUNDLE_ROOT_PATH, Tools.CTRLMAP_PATH);
            mValueToConsume = FileSelectorFragment.BUNDLE_SELECT_FILE;

            Tools.swapFragment(requireActivity(),
                    FileSelectorFragment.class, FileSelectorFragment.TAG, bundle);
        };
    }

    private View.OnClickListener getVersionSelectListener() {
        return v -> VersionSelectorDialog.open(v.getContext(), false, (id, snapshot)-> {
            if (!id.equals(ProfileMods.base(mTempProfile))) {
                mTempProfile.modBaseVersion = null;
                mTempProfile.sodiumJar = null;
                mTempProfile.sodiumSupport = null;
                mTempProfile.performanceMods.clear();
                mTempProfile.performanceJars.clear();
                mTempProfile.controllerJars = null;
                mTempProfile.controllerSupport = null;
            }
            mTempProfile.lastVersionId = id;
            updateModAvailability(id);
            mDefaultVersion.setText(id);
        });
    }

    private void loadValues(@NonNull String profile, @NonNull Context context){
        if(mTempProfile == null){
            mTempProfile = getProfile(profile);
        }
        // TODO: Remove this jank when it's not relevant anymore
        // Shitty hack to make OSMZink smoothly transition into kopper
        if ("vulkan_zink".equals(mTempProfile.pojavRendererName)) mTempProfile.pojavRendererName = "opengles3_desktopgl_zink_kopper";
        mProfileIcon.setImageDrawable(
                ProfileIconCache.fetchIcon(getResources(), mProfileKey, mTempProfile.icon)
        );

        // Runtime spinner
        List<Runtime> runtimes = MultiRTUtils.getInstalledRuntimes();
        int jvmIndex = runtimes.indexOf(new Runtime("<Default>"));
        if (mTempProfile.javaDir != null) {
            String selectedRuntime = mTempProfile.javaDir.substring(Tools.LAUNCHERPROFILES_RTPREFIX.length());
            int nindex = runtimes.indexOf(new Runtime(selectedRuntime));
            if (nindex != -1) jvmIndex = nindex;
        }
        mDefaultRuntime.setAdapter(new RTSpinnerAdapter(context, runtimes));
        if(jvmIndex == -1) jvmIndex = runtimes.size() - 1;
        mDefaultRuntime.setSelection(jvmIndex);

        // Renderer spinner
        int rendererIndex = mDefaultRenderer.getAdapter().getCount() - 1;
        if(mTempProfile.pojavRendererName != null) {
            int nindex = mRenderNames.indexOf(mTempProfile.pojavRendererName);
            if(nindex != -1) rendererIndex = nindex;
        }
        mDefaultRenderer.setSelection(rendererIndex);

        String base = ProfileMods.base(mTempProfile);
        mDefaultVersion.setText(base);
        controller.setChecked(ProfileMods.controllerEnabled(mTempProfile));
        for (PerformanceMod mod : PerformanceMod.values()) {
            performance.get(mod).setChecked(ProfileMods.enabled(mTempProfile, mod));
        }
        shaders.load(mTempProfile, base);
        snapshots.setChecked(mTempProfile.incrementalBackups);
        snapshots.setOnCheckedChangeListener((v, checked) -> mTempProfile.incrementalBackups = checked);
        updateModAvailability(base);
        mDefaultJvmArgument.setText(mTempProfile.javaArgs == null ? "" : mTempProfile.javaArgs);
        mDefaultName.setText(mTempProfile.name);
        mDefaultPath.setText(mTempProfile.gameDir == null ? "" : mTempProfile.gameDir);
        mDefaultControl.setText(mTempProfile.controlFile == null ? "" : mTempProfile.controlFile);
        mUseANGLE.setChecked(mTempProfile.useANGLE);
    }

    private MinecraftProfile getProfile(@NonNull String profile){
        MinecraftProfile minecraftProfile;
        if(getArguments() == null) {
            // EDGE CASE: User leaves Pojav in background. Pojav gets terminated in the background.
            // Current selected fragment and its arguments are saved.
            // User returns to Pojav. Android restarts process and reinitializes fragment without
            // going to the main screen. mainProfileJson and profiles left uninitialized, which
            // results in a crash.
            // Reload the profiles to avoid this edge case.
            LauncherProfiles.load();
            MinecraftProfile originalProfile = LauncherProfiles.mainProfileJson.profiles.get(profile);
            // EDGE CASE: User edits the JSON, so the profile that was edited no longer exists.
            // Create a brand new profile as a fallback for this case.
            if(originalProfile != null) minecraftProfile = new MinecraftProfile(originalProfile);
            else minecraftProfile = MinecraftProfile.createTemplate();
            mProfileKey = profile;
        }else{
            minecraftProfile = MinecraftProfile.createTemplate();
            mProfileKey = LauncherProfiles.getFreeProfileKey();
        }
        return minecraftProfile;
    }


    private void bindViews(@NonNull View view){
        mDefaultControl = view.findViewById(R.id.vprof_editor_ctrl_spinner);
        mDefaultRuntime = view.findViewById(R.id.vprof_editor_spinner_runtime);
        mDefaultRenderer = view.findViewById(R.id.vprof_editor_profile_renderer);
        mUseANGLE = view.findViewById(R.id.vprof_editor_profile_angle);
        controller = view.findViewById(R.id.vprof_controller_support);
        controllerNote = view.findViewById(R.id.vprof_controller_note);
        SwitchCompat sodium = view.findViewById(R.id.vprof_sodium_support);
        sodiumNote = view.findViewById(R.id.vprof_sodium_note);
        snapshots = net.kdt.pojavlaunch.backup.SnapshotUi.attach(sodiumNote);
        bindPerformanceMods(sodium);
        mDefaultVersion = view.findViewById(R.id.vprof_editor_version_spinner);

        mDefaultPath = view.findViewById(R.id.vprof_editor_path);
        mDefaultName = view.findViewById(R.id.vprof_editor_profile_name);
        mDefaultJvmArgument = view.findViewById(R.id.vprof_editor_jre_args);

        mSaveButton = view.findViewById(R.id.vprof_editor_save_button);
        mDeleteButton = view.findViewById(R.id.vprof_editor_delete_button);
        mControlSelectButton = view.findViewById(R.id.vprof_editor_ctrl_button);
        mVersionSelectButton = view.findViewById(R.id.vprof_editor_version_button);
        mGameDirButton = view.findViewById(R.id.vprof_editor_path_button);
        mProfileIcon = view.findViewById(R.id.vprof_editor_profile_icon);
    }

    String localized(String english, String simplified, String traditional) {
        java.util.Locale locale = getResources().getConfiguration().locale;
        if (!"zh".equals(locale.getLanguage())) return english;
        return "TW".equals(locale.getCountry()) || "HK".equals(locale.getCountry())
                || "Hant".equals(locale.getScript()) ? traditional : simplified;
    }

    private void bindPerformanceMods(SwitchCompat sodium) {
        // Replace the single Sodium row with a group, retaining the constraint anchor.
        ViewGroup parent = (ViewGroup) sodium.getParent();
        LinearLayout section = new LinearLayout(sodium.getContext());
        section.setOrientation(LinearLayout.VERTICAL);
        section.setId(sodium.getId());
        int index = parent.indexOfChild(sodium);
        ViewGroup.LayoutParams params = sodium.getLayoutParams();
        parent.removeView(sodium);
        sodium.setId(View.NO_ID);
        parent.addView(section, index, params);
        TextView heading = new TextView(sodium.getContext());
        heading.setText(localized("Performance mods", "性能优化模组", "效能最佳化模組"));
        heading.setTextColor(sodiumNote.getTextColors());
        heading.setTextSize(13);
        section.addView(heading, -1, -2);
        for (PerformanceMod mod : PerformanceMod.values()) {
            SwitchCompat toggle = mod == PerformanceMod.SODIUM ? sodium : new SwitchCompat(sodium.getContext());
            String purpose;
            switch (mod) {
                case SODIUM: purpose = localized("Terrain rendering", "地形渲染", "地形渲染"); break;
                case LITHIUM: purpose = localized("Game logic", "游戏逻辑", "遊戲邏輯"); break;
                case FERRITE_CORE: purpose = localized("Memory usage", "降低内存占用", "降低記憶體佔用"); break;
                case IMMEDIATELY_FAST: purpose = localized("HUD and entities", "界面与实体渲染", "介面與實體渲染"); break;
                case ENTITY_CULLING: purpose = localized("Skip occluded entities", "跳过被遮挡的实体", "略過被遮擋的實體"); break;
                case C2ME: purpose = localized("Parallel chunk generation and loading", "多线程区块生成与加载", "多執行緒區塊生成與載入"); break;
                case SCALABLE_LUX: purpose = localized("Chunk lighting updates", "区块光照更新优化", "區塊光照更新最佳化"); break;
                case CHUNK_MONITOR: purpose = localized("Chunk performance monitor", "区块性能监控", "區塊效能監控"); break;
                default: throw new AssertionError(mod);
            }
            toggle.setText(mod.label + " · " + purpose);
            toggle.setMinHeight(sodium.getMinHeight());
            toggle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sodium.getTextSize());
            toggle.setTextColor(sodium.getTextColors());
            section.addView(toggle, -1, -2);
            performance.put(mod, toggle);
        }
        shaders = new ShaderControls(this, section, sodium, sodiumNote);
    }

    private EnumSet<PerformanceMod> selectedMods() {
        EnumSet<PerformanceMod> selected = EnumSet.noneOf(PerformanceMod.class);
        for (PerformanceMod mod : PerformanceMod.values()) {
            if (mod == PerformanceMod.SODIUM ? shaders.standaloneSodium() : performance.get(mod).isChecked()) selected.add(mod);
        }
        return selected;
    }

    private void updateModAvailability(String version) {
        boolean supported = ProfileMods.supports(version);
        controller.setEnabled(supported);
        if (!supported) controller.setChecked(false);
        for (SwitchCompat toggle : performance.values()) {
            toggle.setEnabled(supported);
            if (!supported) toggle.setChecked(false);
        }
        shaders.version(version);
        sodiumNote.setText(supported ? localized(
                "Save to match each selected mod to your Minecraft version. Disable individual mods if issues occur.",
                "保存时自动匹配 Fabric 和所选模组的版本。如遇异常，可逐项关闭排查。",
                "儲存時自動比對 Fabric 和所選模組的版本。如遇異常，可逐項關閉排查。")
                : getString(R.string.controller_unsupported));
        controllerNote.setText(supported ? R.string.controller_support_note : R.string.controller_unsupported);
    }

    private void save(){
        String version = mDefaultVersion.getText().toString();
        mTempProfile.controlFile = mDefaultControl.getText().toString();
        mTempProfile.name = mDefaultName.getText().toString();
        mTempProfile.javaArgs = mDefaultJvmArgument.getText().toString()
                .replaceAll("[\r\n]+", " ")
                .trim();
        mTempProfile.gameDir = mDefaultPath.getText().toString();

        if(mTempProfile.controlFile.isEmpty()) mTempProfile.controlFile = null;
        if(mTempProfile.javaArgs.isEmpty()) mTempProfile.javaArgs = null;
        if(mTempProfile.gameDir.isEmpty()) mTempProfile.gameDir = null;

        Runtime selectedRuntime = (Runtime) mDefaultRuntime.getSelectedItem();
        mTempProfile.javaDir = (selectedRuntime.name.equals("<Default>") || selectedRuntime.versionString == null)
                ? null : Tools.LAUNCHERPROFILES_RTPREFIX + selectedRuntime.name;

        if(mDefaultRenderer.getSelectedItemPosition() == mRenderNames.size()) mTempProfile.pojavRendererName = null;
        else mTempProfile.pojavRendererName = mRenderNames.get(mDefaultRenderer.getSelectedItemPosition());


        MinecraftProfile original = LauncherProfiles.mainProfileJson.profiles.get(mProfileKey);
        MinecraftProfile draft = new MinecraftProfile(mTempProfile);
        draft.incrementalBackups = snapshots.isChecked();
        shaders.save(draft);
        boolean withController = controller.isChecked();
        EnumSet<PerformanceMod> selected = selectedMods();
        if (!ProfileMods.prepare(draft, original, version, withController, selected)) {
            commit(draft);
            return;
        }
        if (!Tools.requireNonDemoProfile(requireActivity())) return;
        if (ProgressLayout.hasProcesses()) {
            Toast.makeText(requireContext(), R.string.tasks_ongoing, Toast.LENGTH_LONG).show();
            return;
        }
        View editor = requireView();
        setEditable(false);
        ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.handheld_progress, "Fabric");
        PojavApplication.sExecutorService.execute(() -> {
            try {
                String beta = ProfileMods.install(draft, withController, selected, (percent, name) ->
                        ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, percent, R.string.handheld_progress, name));
                Tools.runOnUiThread(() -> finishInstall(editor, draft, beta, null));
            } catch (Exception failure) {
                Tools.runOnUiThread(() -> finishInstall(editor, draft, "", failure));
            }
        });
    }

    void setEditable(boolean enabled) {
        for (View input : new View[]{mSaveButton, mDeleteButton, mGameDirButton, mDefaultPath,
                mVersionSelectButton, mDefaultVersion, mControlSelectButton, mDefaultControl,
                mDefaultRuntime, mDefaultRenderer, mUseANGLE, mDefaultName, mDefaultJvmArgument,
                mProfileIcon, controller, snapshots}) {
            input.setEnabled(enabled);
        }
        for (SwitchCompat toggle : performance.values()) toggle.setEnabled(enabled);
        shaders.busy(!enabled);
    }

    private void finishInstall(View editor, MinecraftProfile draft, String beta, Exception error) {
        ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
        if (getView() != editor) return;
        setEditable(true);
        if (error != null) {
            Tools.showError(requireActivity(), getString(R.string.profile_mods_failed, error.getMessage()), error);
            return;
        }
        if (controller.isChecked() != Boolean.TRUE.equals(draft.controllerSupport)
                || !ProfileMods.base(draft).equals(mDefaultVersion.getText().toString())) return;
        EnumSet<PerformanceMod> selected = selectedMods();
        for (PerformanceMod mod : PerformanceMod.values()) {
            if (selected.contains(mod) != ProfileMods.enabled(draft, mod)) return;
        }
        if (!beta.isEmpty()) Toast.makeText(requireContext(), beta, Toast.LENGTH_LONG).show();
        commit(draft);
    }

    private void commit(MinecraftProfile draft) {
        ProfileIconCache.dropIcon(mProfileKey);
        MinecraftProfile previous = LauncherProfiles.mainProfileJson.profiles.put(mProfileKey, draft);
        try {
            LauncherProfiles.write();
        } catch (RuntimeException e) {
            if (previous == null) LauncherProfiles.mainProfileJson.profiles.remove(mProfileKey);
            else LauncherProfiles.mainProfileJson.profiles.put(mProfileKey, previous);
            Tools.showError(requireActivity(), e);
            return;
        }
        mTempProfile = draft;
        ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, mProfileKey);
        if (!getParentFragmentManager().isStateSaved()) Tools.backToMainMenu(requireActivity());
    }

    @Override
    public void onCropped(Bitmap contentBitmap) {
        mProfileIcon.setImageBitmap(contentBitmap);
        Log.i("bitmap", "w="+contentBitmap.getWidth() +" h="+contentBitmap.getHeight());
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        try (Base64OutputStream base64OutputStream = new Base64OutputStream(byteArrayOutputStream, Base64.NO_WRAP)) {
            contentBitmap.compress(
                Build.VERSION.SDK_INT < Build.VERSION_CODES.R ?
                    // On Android < 30, there was no distinction between "lossy" and "lossless",
                    // and the type is picked by the quality parameter. We set the quality to 60.
                    // so it should be lossy,
                    Bitmap.CompressFormat.WEBP:
                    // On Android >= 30, we can explicitly specify that we want lossy compression
                    // with the visual quality of 60.
                    Bitmap.CompressFormat.WEBP_LOSSY,
                60,
                base64OutputStream
            );
            base64OutputStream.flush();
            byteArrayOutputStream.flush();
        }catch (IOException e) {
            Tools.showErrorRemote(e);
            return;
        }
        String iconLine = new String(byteArrayOutputStream.toByteArray(), StandardCharsets.UTF_8);
        mTempProfile.icon = "data:image/webp;base64," + iconLine;
    }

    @Override
    public void onFailed(Exception exception) {
        Tools.showErrorRemote(exception);
    }
}
