package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.modloaders.HandheldCatalog;
import net.kdt.pojavlaunch.modloaders.HandheldPack;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import java.util.ArrayList;
import java.util.List;

public class ProfileTypeSelectFragment extends Fragment {
    public static final String TAG = "ProfileTypeSelectFragment";
    private static final String LAST_HANDHELD_GAME = "last_handheld_game";

    public ProfileTypeSelectFragment() {
        super(R.layout.fragment_profile_type);
    }
    public ProfileTypeSelectFragment(int layout) {
        super(layout);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        view.findViewById(R.id.vanilla_profile).setOnClickListener(v -> Tools.swapFragment(requireActivity(), ProfileEditorFragment.class,
                ProfileEditorFragment.TAG, new Bundle(1)));

        // NOTE: Special care needed! If you wll decide to add these to the back stack, please read
        // the comment in FabricInstallFragment.onDownloadFinished() and amend the code
        // in FabricInstallFragment.onDownloadFinished() and ModVersionListFragment.onDownloadFinished()
        view.findViewById(R.id.optifine_profile).setOnClickListener(v ->
                tryInstall(OptiFineInstallFragment.class, OptiFineInstallFragment.TAG));
        bindHandheldPicker(view);
        view.findViewById(R.id.modded_profile_fabric).setOnClickListener((v)->
                tryInstall(FabricInstallFragment.class, FabricInstallFragment.TAG));
        view.findViewById(R.id.modded_profile_forge).setOnClickListener((v)->
                tryInstall(ForgeInstallFragment.class, ForgeInstallFragment.TAG));
        view.findViewById(R.id.modded_profile_neoforge).setOnClickListener((v)->
                tryInstall(NeoForgeInstallFragment.class, NeoForgeInstallFragment.TAG));
        view.findViewById(R.id.modded_profile_modpack).setOnClickListener((v)->
                tryInstall(ModpackCreateFragment.class, ModpackCreateFragment.TAG));
        view.findViewById(R.id.modded_profile_lwjgl3ify).setOnClickListener((v)->
                tryInstall(LWJGL3ifyInstallFragment.class, LWJGL3ifyInstallFragment.TAG));
        view.findViewById(R.id.modded_profile_quilt).setOnClickListener((v)->
                tryInstall(QuiltInstallFragment.class, QuiltInstallFragment.TAG));
        view.findViewById(R.id.modded_profile_bta).setOnClickListener((v)->
                tryInstall(BTAInstallFragment.class, BTAInstallFragment.TAG));
    }

    private void bindHandheldPicker(View view) {
        View refresh = view.findViewById(R.id.handheld_refresh);
        refresh.setOnClickListener(v -> loadVersions(view, true));
        loadVersions(view, false);
    }

    private void loadVersions(View view, boolean force) {
        Spinner picker = view.findViewById(R.id.handheld_game);
        TextView preview = view.findViewById(R.id.handheld_versions);
        View install = view.findViewById(R.id.handheld_profile);
        View refresh = view.findViewById(R.id.handheld_refresh);
        String previous = (String) picker.getTag();
        picker.setEnabled(false);
        install.setEnabled(false);
        refresh.setEnabled(false);
        preview.setText(R.string.handheld_loading);
        PojavApplication.sExecutorService.execute(() -> {
            try {
                HandheldCatalog catalog = HandheldCatalog.load(force);
                Tools.runOnUiThread(() -> {
                    if (getView() != view) return;
                    refresh.setEnabled(true);
                    showVersions(picker, preview, install, catalog, previous);
                });
            } catch (Exception error) {
                Tools.runOnUiThread(() -> {
                    if (getView() != view) return;
                    refresh.setEnabled(true);
                    preview.setText(getString(R.string.handheld_unavailable, error.getMessage()));
                });
            }
        });
    }

    private void showVersions(Spinner picker, TextView preview, View install,
                              HandheldCatalog catalog, String previous) {
        List<HandheldPack> packs = catalog.presets();
        String last = previous != null ? previous :
                LauncherPreferences.DEFAULT_PREF.getString(LAST_HANDHELD_GAME, HandheldPack.DEFAULT_GAME);
        List<String> labels = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < packs.size(); i++) {
            HandheldPack pack = packs.get(i);
            String label = "Minecraft " + pack.game;
            labels.add(pack.hasBeta() ? getString(R.string.handheld_beta, label) : label);
            if (pack.game.equals(last)) selected = i;
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        picker.setOnItemSelectedListener(null);
        picker.setAdapter(adapter);
        picker.setEnabled(true);
        install.setEnabled(true);
        String status = catalog.stale ? getString(R.string.handheld_cached) + "\n" : "";
        picker.setSelection(selected);
        picker.setTag(packs.get(selected).game);
        preview.setText(status + packs.get(selected).preview());
        picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View item, int position, long id) {
                picker.setTag(packs.get(position).game);
                preview.setText(status + packs.get(position).preview());
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        install.setOnClickListener(v -> {
            int index = picker.getSelectedItemPosition();
            if (index >= 0 && index < packs.size()) installHandheld(packs.get(index));
        });
    }

    private void installHandheld(HandheldPack pack) {
        if (!Tools.requireNonDemoProfile(requireActivity())) return;
        Context app = requireContext().getApplicationContext();
        if (ProgressLayout.hasProcesses()) {
            Toast.makeText(app, R.string.tasks_ongoing, Toast.LENGTH_LONG).show();
            return;
        }
        // Reserve the task before queuing the worker so a second tap cannot start another install.
        ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.handheld_progress, "Fabric");
        PojavApplication.sExecutorService.execute(() -> {
            String adjusted;
            try {
                adjusted = pack.install((percent, name) -> ProgressLayout.setProgress(
                        ProgressLayout.INSTALL_MODPACK, percent, R.string.handheld_progress, name));
            } catch (Exception error) {
                ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                Tools.showErrorRemote(app, R.string.handheld_failed, error);
                return;
            }
            Tools.runOnUiThread(() -> {
                try {
                    String key = pack.registerProfile();
                    LauncherPreferences.DEFAULT_PREF.edit().putString(LAST_HANDHELD_GAME, pack.game).apply();
                    if (isResumed() && !getParentFragmentManager().isStateSaved()) {
                        ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, key);
                        Tools.backToMainMenu(requireActivity());
                    }
                    String message = app.getString(R.string.handheld_ready, pack.game);
                    if (!adjusted.isEmpty()) message += "\n" + app.getString(R.string.handheld_adjusted, adjusted);
                    Toast.makeText(app, message, Toast.LENGTH_LONG).show();
                } catch (RuntimeException error) {
                    Tools.showErrorRemote(app, R.string.handheld_failed, error);
                } finally {
                    ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                }
            });
        });
    }

    private void tryInstall(Class<? extends Fragment> fragmentClass, String tag){
        if (Tools.requireNonDemoProfile(requireActivity())) {
            Tools.swapFragment(requireActivity(), fragmentClass, tag, null);
        }
    }
}
