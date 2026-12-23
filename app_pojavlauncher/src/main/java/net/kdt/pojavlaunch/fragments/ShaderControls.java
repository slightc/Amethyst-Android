package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;

import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.modloaders.ProfileMods;
import net.kdt.pojavlaunch.modloaders.ShaderPack;
import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.util.ArrayList;
import java.util.List;

/** Editor state only. Downloads are deferred until the profile is saved. */
final class ShaderControls {
    private final ProfileEditorFragment editor;
    private final SwitchCompat toggle, sodium;
    private final Button picker;
    private final TextView note;
    private MinecraftProfile profile;
    private ShaderPack pack = ShaderPack.MAKEUP;
    private boolean standalone, busy;
    private String version = "";

    ShaderControls(ProfileEditorFragment editor, LinearLayout parent, SwitchCompat sodium, TextView style) {
        this.editor = editor;
        this.sodium = sodium;
        Context context = parent.getContext();
        toggle = new SwitchCompat(context);
        toggle.setText(t("Shader support · Iris", "光影支持 · Iris", "光影支援 · Iris"));
        toggle.setTextSize(TypedValue.COMPLEX_UNIT_PX, sodium.getTextSize());
        toggle.setTextColor(sodium.getTextColors());
        toggle.setMinHeight(sodium.getMinHeight());
        int spacing = Math.round(8 * context.getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, -2);
        row.topMargin = spacing;
        parent.addView(toggle, row);
        picker = new Button(context);
        picker.setAllCaps(false);
        picker.setTextSize(14);
        picker.setMinHeight(6 * spacing);
        parent.addView(picker, -1, -2);
        note = new TextView(context);
        note.setTextColor(style.getTextColors());
        note.setTextSize(13);
        note.setPadding(0, 0, 0, spacing);
        parent.addView(note, -1, -2);
        picker.setOnClickListener(v -> choose(false));
        toggle.setOnCheckedChangeListener((v, checked) -> {
            if (checked) standalone = sodium.isChecked();
            sodium.setChecked(checked || standalone);
            refresh();
        });
    }

    private String t(String en, String cn, String tw) {
        return editor.localized(en, cn, tw);
    }

    void load(MinecraftProfile value, String base) {
        profile = value;
        version = AsyncMinecraftDownloader.normalizeVersionId(base);
        pack = ShaderPack.selected(value);
        standalone = sodium.isChecked();
        toggle.setChecked(value.shaderSupport);
        refresh();
    }

    void version(String value) {
        version = AsyncMinecraftDownloader.normalizeVersionId(value);
        if (!ProfileMods.supports(value)) standalone = false;
        if (!supported()) toggle.setChecked(false);
        if (!pack.supports(version)) {
            for (ShaderPack option : ShaderPack.values()) {
                if (option.supports(version)) { pack = option; break; }
            }
        }
        refresh();
    }

    private boolean supported() {
        if (!ProfileMods.supports(version)) return false;
        for (ShaderPack option : ShaderPack.values()) if (option.supports(version)) return true;
        return false;
    }

    void busy(boolean value) {
        busy = value;
        refresh();
    }

    boolean standaloneSodium() {
        return toggle.isChecked() ? standalone : sodium.isChecked();
    }

    void save(MinecraftProfile draft) {
        draft.shaderSupport = toggle.isChecked();
        draft.shaderPack = pack.name();
    }

    private String nameOf(ShaderPack option) {
        if (option == ShaderPack.MAKEUP_VILLAGE_90)
            return t(option.label, "MakeUp · 村庄 90", "MakeUp · 村莊 90");
        return option == ShaderPack.MAKEUP_NATURAL_90
                ? t(option.label, "MakeUp · 自然 90", "MakeUp · 自然 90") : option.label;
    }

    private void refresh() {
        if (profile == null) return;
        boolean enabled = toggle.isChecked();
        toggle.setEnabled(!busy && supported());
        sodium.setEnabled(!busy && !enabled && ProfileMods.supports(version));
        picker.setEnabled(!busy);
        boolean cached = false;
        for (ShaderPack option : ShaderPack.values()) cached |= option.downloaded(profile);
        picker.setVisibility(enabled || cached ? View.VISIBLE : View.GONE);
        picker.setText(enabled ? nameOf(pack) + " " + pack.version + "  ▾" : t("Manage shader packs", "管理光影包", "管理光影包"));
        note.setVisibility(enabled || !supported() ? View.VISIBLE : View.GONE);
        if (!supported()) {
            note.setText(t("No bundled packs for this version", "此版本暂无适用光影包", "此版本暫無適用光影包"));
        } else if (enabled) {
            String status = pack.downloaded(profile)
                    ? t("Downloaded", "已下载", "已下載") : t("Download on save", "保存时下载", "儲存時下載");
            if (pack == ShaderPack.MAKEUP_VILLAGE_90) {
                note.setText(t("Natural 90 with shorter shadows (40 blocks for terrain, 16 for entities). Block entity shadows are off. View distance is unchanged.",
                        "沿用自然 90 的光照和云层。地形投影约 40 格，实体投影约 16 格，关闭箱子等方块实体的投影。视距不变。",
                        "沿用自然 90 的光照和雲層。地形投影約 40 格，實體投影約 16 格，關閉箱子等方塊實體的投影。視距不變。"));
                return;
            }
            if (pack == ShaderPack.MAKEUP_NATURAL_90) {
                note.setText(t("Targets 90 FPS with nearby shadows, brighter daylight in shade, natural clouds and TAA. Resolution adapts during play.",
                        "近景动态阴影、自然体积云和 TAA，提亮白天的树荫。目标 90 FPS，持续掉帧时自动降低分辨率。",
                        "近景動態陰影、自然體積雲和 TAA，提亮白天的樹蔭。目標 90 FPS，持續掉幀時自動降低解析度。"));
                return;
            }
            if (pack == ShaderPack.MAKEUP_90) {
                note.setText(t("Targets 90 FPS without shadows. Resolution starts at up to 720p and may drop during play. Adjust it manually to override for this session.",
                        "目标 90 FPS，关闭动态阴影。渲染短边最高约 720 像素，持续掉帧时自动降低。游戏内可手动接管本次分辨率。",
                        "目標 90 FPS，關閉動態陰影。渲染短邊最高約 720 像素，持續掉幀時自動降低。遊戲內可手動接管本次解析度。"));
                return;
            }
            note.setText(status + t(" · Iris selects a compatible Sodium build.",
                    " · 自动匹配 Iris 和 Sodium，关闭后恢复原设置。", " · 自動配對 Iris 和 Sodium，關閉後恢復原設定。"));
        }
    }

    private void choose(boolean deleting) {
        List<ShaderPack> options = new ArrayList<>();
        List<String> rows = new ArrayList<>();
        boolean downloaded = false;
        int selected = -1;
        for (ShaderPack option : ShaderPack.values()) {
            boolean local = option.downloaded(profile);
            downloaded |= local;
            if (deleting ? !local : !option.supports(version)) continue;
            if (option == pack && toggle.isChecked()) selected = rows.size();
            options.add(option);
            rows.add(nameOf(option) + (local && !deleting ? "  ✓" : ""));
        }
        if (rows.isEmpty() && !deleting && downloaded) {
            choose(true);
            return;
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(picker.getContext())
                .setTitle(deleting ? t("Delete shader pack", "删除光影包", "刪除光影包")
                        : t("Choose shader pack", "选择光影包", "選擇光影包"))
                .setNegativeButton(android.R.string.cancel, null);
        if (deleting) {
            dialog.setItems(rows.toArray(new String[0]), (d, i) -> confirmDelete(options.get(i)));
        } else {
            dialog.setSingleChoiceItems(rows.toArray(new String[0]), selected, (d, i) -> {
                d.dismiss();
                pack = options.get(i);
                toggle.setChecked(true);
                refresh();
            });
            if (downloaded) dialog.setNeutralButton(t("Delete…", "删除…", "刪除…"), (d, i) -> choose(true));
        }
        dialog.show();
    }

    private void confirmDelete(ShaderPack option) {
        Context context = picker.getContext();
        if (option.inUse(profile, LauncherProfiles.mainProfileJson.profiles.values())) {
            Toast.makeText(context, t("In use. Switch packs or disable shaders and save first.",
                    "有配置正在使用，请先切换或关闭光影并保存。", "有設定正在使用，請先切換或關閉光影並儲存。"), Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(context).setTitle(nameOf(option))
                .setMessage(t("Delete the downloaded ZIP now? Shader settings will be kept.",
                        "立即删除已下载的 ZIP？光影参数会保留。", "立即刪除已下載的 ZIP？光影參數會保留。"))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(t("Delete", "删除", "刪除"), (d, i) -> {
                    editor.setEditable(false);
                    PojavApplication.sExecutorService.execute(() -> {
                        try {
                            option.delete(profile);
                            Tools.runOnUiThread(() -> afterDelete(null));
                        } catch (Exception failure) {
                            Tools.runOnUiThread(() -> afterDelete(failure));
                        }
                    });
                }).show();
    }

    private void afterDelete(Exception failure) {
        if (!picker.isAttachedToWindow()) return;
        editor.setEditable(true);
        if (failure != null) Tools.showError(editor.requireActivity(), failure);
    }
}
