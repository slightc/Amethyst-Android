package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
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
import net.kdt.pojavlaunch.modloaders.HandheldPack;

public class ProfileTypeSelectFragment extends Fragment {
    public static final String TAG = "ProfileTypeSelectFragment";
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
        view.findViewById(R.id.handheld_profile).setOnClickListener(v -> installHandheld());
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

    private void installHandheld() {
        if (!Tools.requireNonDemoProfile(requireActivity())) return;
        Context app = requireContext().getApplicationContext();
        if (ProgressLayout.hasProcesses()) {
            Toast.makeText(app, R.string.tasks_ongoing, Toast.LENGTH_LONG).show();
            return;
        }
        // Reserve the task before queuing the worker so a second tap cannot start another install.
        ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.handheld_progress, "Fabric");
        PojavApplication.sExecutorService.execute(() -> {
            try {
                HandheldPack.install((percent, name) -> ProgressLayout.setProgress(
                        ProgressLayout.INSTALL_MODPACK, percent, R.string.handheld_progress, name));
            } catch (Exception error) {
                ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                Tools.showErrorRemote(app, R.string.handheld_failed, error);
                return;
            }
            Tools.runOnUiThread(() -> {
                try {
                    String key = HandheldPack.registerProfile();
                    if (isResumed() && !getParentFragmentManager().isStateSaved()) {
                        ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, key);
                        Tools.backToMainMenu(requireActivity());
                    }
                    Toast.makeText(app, R.string.handheld_ready, Toast.LENGTH_LONG).show();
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
