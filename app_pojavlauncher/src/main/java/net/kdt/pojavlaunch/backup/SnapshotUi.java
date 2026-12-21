package net.kdt.pojavlaunch.backup;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.widget.SwitchCompat;
import java.util.Locale;

/** Short labels for both the compact landscape manager and the profile editor. */
public final class SnapshotUi {
    private final boolean chinese, traditional;

    SnapshotUi(Context context) {
        Locale locale = context.getResources().getConfiguration().locale;
        chinese = "zh".equals(locale.getLanguage());
        traditional = "TW".equals(locale.getCountry()) || "HK".equals(locale.getCountry())
                || "Hant".equals(locale.getScript());
    }

    String label(String en, String cn, String tw) {
        return chinese ? (traditional ? tw : cn) : en;
    }

    String title() { return label("Incremental backups", "增量备份", "增量備份"); }
    String create() { return label("+ Snapshot", "＋ 快照", "＋ 快照"); }
    String type(Snapshots.Info info) {
        if (info == null) return "ZIP";
        return info.first ? label("Initial snapshot", "首次快照", "首次快照")
                : label("Snapshot", "增量快照", "增量快照");
    }
    String initial() {
        return label("The first snapshot saves this entire world. Later snapshots share unchanged data. Existing ZIPs stay intact.",
                "首次快照会保存整个世界，后续仅新增变化的数据。已有 ZIP 保持不变。",
                "首次快照會儲存整個世界，後續僅新增變動的資料。已有 ZIP 保持不變。");
    }

    public static SwitchCompat attach(TextView note) {
        Context context = note.getContext();
        SnapshotUi ui = new SnapshotUi(context);
        ViewGroup parent = (ViewGroup)note.getParent();
        int index = parent.indexOfChild(note);
        // Keep the original ConstraintLayout anchor for the next field.
        LinearLayout section = new LinearLayout(context);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setId(note.getId());
        ViewGroup.LayoutParams original = note.getLayoutParams();
        parent.removeView(note);
        note.setId(View.NO_ID);
        parent.addView(section, index, original);
        section.addView(note, -1, -2);
        SwitchCompat toggle = new SwitchCompat(context);
        toggle.setText(ui.title());
        toggle.setMinHeight(Math.round(48 * context.getResources().getDisplayMetrics().density));
        section.addView(toggle, -1, -2);
        TextView hint = new TextView(context);
        hint.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, note.getTextSize());
        hint.setTextColor(note.getTextColors());
        hint.setText(ui.label("Use + Snapshot in World backups. Compatible games also use snapshots for Make Backup. Other versions keep ZIP.",
                "在「世界备份」中点「＋ 快照」。兼容版本的游戏内备份也会改用快照，其他版本仍生成 ZIP。",
                "在「世界備份」中點「＋ 快照」。相容版本的遊戲內備份也會改用快照，其他版本仍產生 ZIP。"));
        section.addView(hint, -1, -2);
        return toggle;
    }
}
