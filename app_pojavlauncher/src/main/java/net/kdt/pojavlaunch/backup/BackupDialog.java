package net.kdt.pojavlaunch.backup;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Toast;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import android.text.InputFilter;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import net.kdt.pojavlaunch.LwjglGlfwKeycode;
import net.kdt.pojavlaunch.MainActivity;
import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;

import org.lwjgl.glfw.CallbackBridge;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Date;
import java.util.List;

import static net.kdt.pojavlaunch.backup.WorldBackups.Backup;
import static net.kdt.pojavlaunch.backup.WorldBackups.World;

/** Keep the list mounted while navigating, confirming and editing a copy name. */
public final class BackupDialog {
    private final Activity activity;
    private final WorldBackups store;
    private final SnapshotUi ui;
    private final boolean incremental;
    private Button snapshot;

    public static void show(Activity activity, File game) {
        try {
            new BackupDialog(activity, game).openManager();
        } catch (IOException e) {
            Tools.showError(activity, e);
        }
    }

    public static boolean intercept(Activity activity, File game, File requested) {
        try {
            if (!WorldBackups.matches(game, requested)) return false;
            show(activity, game);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private BackupDialog(Activity activity, File game) throws IOException {
        this.activity = activity;
        ui = new SnapshotUi(activity);
        incremental = net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles
                .getCurrentProfile().incrementalBackups;
        store = new WorldBackups(game, BackupDialog::inUse);
    }

    // Check HotSpot's open descriptors without opening or closing its session.lock.
    private static boolean inUse(File lock) throws IOException {
        StructStat target;
        try {
            target = Os.stat(lock.getPath());
        } catch (ErrnoException e) {
            if (e.errno == OsConstants.ENOENT) return false;
            throw new IOException(e);
        }
        File[] descriptors = new File("/proc/self/fd").listFiles();
        if (descriptors == null) throw new IOException("Cannot inspect world lock");
        for (File fd : descriptors) {
            try {
                if (!Os.readlink(fd.getPath()).endsWith("/session.lock")) continue;
                StructStat open = Os.stat(fd.getPath());
                if (target.st_dev == open.st_dev && target.st_ino == open.st_ino) return true;
            } catch (ErrnoException e) {
                // Other threads can close descriptors during enumeration.
                if (e.errno != OsConstants.ENOENT) throw new IOException(e);
            }
        }
        return false;
    }

    private final List<Backup> all = new ArrayList<>();
    private final List<Backup> visible = new ArrayList<>();
    private final Rows rows = new Rows();
    private Dialog panel;
    private ProgressBar progress;
    private LinearLayout header, inspector;
    private ScrollView detailsScroll;
    private ImageView delete;
    private EditText search;
    private TextView summary, placeholder, notice, status;
    private Button primary, secondary, close;
    private Backup selected;
    private World world;
    private boolean wide, busy, confirming, filtering;
    private int request;

    private String text(int id, Object... args) {
        return activity.getString(id, args);
    }

    private void openManager() {
        panel = new Dialog(activity, android.R.style.Theme_Material_Dialog_NoActionBar) {
            @Override public void onBackPressed() { back(); }
        };
        Window window = panel.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        panel.setContentView(R.layout.dialog_world_backups);
        progress = panel.findViewById(R.id.backup_progress);
        ListView list = panel.findViewById(R.id.backup_items);
        list.setItemsCanFocus(true);
        list.setAdapter(rows);
        inspector = panel.findViewById(R.id.backup_inspector);
        detailsScroll = panel.findViewById(R.id.backup_details_scroll);
        header = panel.findViewById(R.id.backup_header);
        summary = panel.findViewById(R.id.backup_summary);
        placeholder = panel.findViewById(R.id.backup_placeholder);
        notice = panel.findViewById(R.id.backup_notice);
        status = panel.findViewById(R.id.backup_status);
        primary = panel.findViewById(R.id.backup_primary);
        secondary = panel.findViewById(R.id.backup_secondary);
        delete = panel.findViewById(R.id.backup_delete_action);
        close = panel.findViewById(R.id.backup_close);
        close.setOnClickListener(v -> back());
        Button folder = panel.findViewById(R.id.backup_folder);
        snapshot = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        snapshot.setText(ui.create());
        snapshot.setContentDescription(ui.title());
        snapshot.setAllCaps(false);
        snapshot.setTextColor(0xFFD8B6FF);
        snapshot.setTextSize(14);
        snapshot.setMinWidth(0);
        snapshot.setMinimumWidth(0);
        snapshot.setVisibility(incremental ? View.VISIBLE : View.GONE);
        snapshot.setOnClickListener(v -> chooseWorld());
        LinearLayout bar = (LinearLayout) folder.getParent();
        int heightPx = folder.getLayoutParams().height;
        bar.addView(snapshot, bar.indexOfChild(folder) - 1, new LinearLayout.LayoutParams(-2, heightPx));
        folder.setOnClickListener(v -> {
            if (busy) return;
            try {
                Tools.openPath(activity, store.backups, false);
                panel.dismiss();
            } catch (RuntimeException e) {
                Tools.showError(activity, e);
            }
        });
        search = panel.findViewById(R.id.backup_filter);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { filter(); }
        });
        panel.findViewById(R.id.backup_search_toggle).setOnClickListener(v -> {
            if (!busy) toggleSearch(!filtering);
        });
        panel.setOnKeyListener((dialog, key, e) -> {
            if (key != KeyEvent.KEYCODE_ESCAPE && key != KeyEvent.KEYCODE_BUTTON_B) return false;
            if (e.getAction() == KeyEvent.ACTION_UP) back();
            return true;
        });
        float scale = activity.getResources().getDisplayMetrics().density;
        Configuration config = activity.getResources().getConfiguration();
        int width = Math.min(900, config.screenWidthDp - 20);
        int height = Math.min(560, config.screenHeightDp - (config.screenHeightDp < 420 ? 12 : 24));
        wide = width >= 620;
        if (width < (incremental ? 660 : 520) * config.fontScale) {
            summary.setMaxLines(2);
            header.setOrientation(LinearLayout.VERTICAL);
            header.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            folder.setText(null);
            folder.setCompoundDrawablePadding(0);
        }
        if (incremental && width < 440 * config.fontScale) {
            snapshot.setText("＋");
            snapshot.setContentDescription(ui.create());
            snapshot.setLayoutParams(new LinearLayout.LayoutParams(heightPx, heightPx));
        }
        panel.show();
        window.setLayout(Math.round(width * scale), Math.round(height * scale));
        run(R.string.backup_reading, store::list, items -> replaceList(items, 0));
    }

    private void replaceList(List<Backup> items, int index) {
        clearDetails();
        all.clear();
        all.addAll(items);
        filter(index);
    }

    private String label(Backup item) {
        if (item.snapshot == null) return item.file.getName();
        return item.snapshot.name + " · " + ui.type(item.snapshot) + " · "
                + DateFormat.format("MM-dd HH:mm:ss", item.modified);
    }

    private void chooseWorld() {
        if (busy) return;
        run(R.string.backup_reading, store::worlds, dirs -> {
            if (dirs.isEmpty()) {
                Toast.makeText(activity, ui.label("No saved worlds in this profile", "当前配置没有存档", "目前設定沒有存檔"),
                        Toast.LENGTH_SHORT).show();
                return;
            }
            String[] names = new String[dirs.size()];
            for (int i = 0; i < names.length; i++) names[i] = dirs.get(i).getName();
            new AlertDialog.Builder(activity)
                    .setTitle(ui.label("Choose a world", "选择要备份的世界", "選擇要備份的世界"))
                    .setItems(names, (dialog, i) -> {
                        File dir = dirs.get(i);
                        for (Backup b : all) {
                            if (b.snapshot != null && b.snapshot.folder.equals(dir.getName())) {
                                create(dir);
                                return;
                            }
                        }
                        new AlertDialog.Builder(activity).setTitle(dir.getName()).setMessage(ui.initial())
                                .setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(android.R.string.ok, (d, which) -> create(dir)).show();
                    }).setNegativeButton(android.R.string.cancel, null).show();
        });
    }

    private void create(File dir) {
        if (filtering) toggleSearch(false);
        String saving = ui.label("Saving snapshot", "正在保存快照", "正在儲存快照");
        run(R.string.backup_reading, () -> {
            store.snapshot(dir, percent -> activity.runOnUiThread(() -> {
                if (!alive()) return;
                status.setText(saving + " " + percent + "%");
                progress.setIndeterminate(false);
                progress.setProgress(percent);
            }));
            return store.list();
        }, items -> {
            replaceList(items, 0);
            ((ListView)panel.findViewById(R.id.backup_items)).setSelection(0);
            Toast.makeText(activity, ui.label("Snapshot saved", "快照已保存", "快照已儲存"), Toast.LENGTH_SHORT).show();
        });
        status.setText(saving);
    }

    private void toggleSearch(boolean on) {
        filtering = on;
        updateHeader();
        ImageView toggle = panel.findViewById(R.id.backup_search_toggle);
        toggle.setImageResource(on ? android.R.drawable.ic_menu_close_clear_cancel : android.R.drawable.ic_menu_search);
        toggle.setContentDescription(text(on ? R.string.backup_close : R.string.backup_search));
        InputMethodManager keyboard = (InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
        if (on) {
            if (!wide) clearDetails();
            search.requestFocus();
            if (keyboard != null) keyboard.showSoftInput(search, 0);
        } else {
            if (keyboard != null) keyboard.hideSoftInputFromWindow(search.getWindowToken(), 0);
            search.setText("");
        }
    }

    private void back() {
        if (busy) return;
        if (confirming) actions();
        else if (!wide && selected != null) clearDetails();
        else if (filtering) toggleSearch(false);
        else panel.dismiss();
    }

    private void clearDetails() {
        request++;
        selected = null;
        world = null;
        confirming = false;
        inspector.setVisibility(View.GONE);
        panel.findViewById(R.id.backup_browser).setVisibility(View.VISIBLE);
        close.setText(R.string.backup_close);
        rows.notifyDataSetChanged();
    }

    private void filter() {
        filter(0);
    }

    private void filter(int preferred) {
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        visible.clear();
        long total = store.snapshotBytes;
        for (Backup item : all) {
            if (item.snapshot == null) total += item.size;
            String key = label(item) + (item.snapshot == null ? "" : " " + item.snapshot.folder);
            if (key.toLowerCase(Locale.ROOT).contains(query)) visible.add(item);
        }
        summary.setText(text(R.string.backup_count, all.size(),
                ui.label("Total ", "总占用 ", "總佔用 ") + size(total)));
        placeholder.setText(all.isEmpty() ? R.string.backup_empty : R.string.backup_no_results);
        if (all.isEmpty() && incremental) placeholder.setText(ui.create() + "\n" + ui.initial());
        placeholder.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
        if (!visible.contains(selected)) {
            clearDetails();
            if (wide && !visible.isEmpty()) select(visible.get(Math.min(preferred, visible.size() - 1)), false);
        }
        rows.notifyDataSetChanged();
    }

    private String size(long bytes) {
        return Formatter.formatFileSize(activity, bytes);
    }

    private String timestamp(Backup item) {
        Date time = new Date(item.modified);
        return DateFormat.getDateFormat(activity).format(time) + "  " + DateFormat.format("HH:mm:ss", time);
    }

    private String details(Backup item) {
        String time = timestamp(item);
        if (item.snapshot == null) return time + "  ·  " + size(item.size);
        if (item.snapshot.folder.isEmpty()) return time;
        return time + "  ·  " + ui.label("Added ", "新增 ", "新增 ") + size(item.addedBytes());
    }

    private String snapshotDetails(Backup item) {
        Snapshots.Info info = item.snapshot;
        String heading = ui.type(info) + "  ·  " + timestamp(item);
        if (info.folder.isEmpty()) return heading;
        return heading + "\n" + ui.label("World size ", "世界大小 ", "世界大小 ") + size(info.full)
                + "\n" + ui.label("Added at creation ", "创建时新增 ", "建立時新增 ") + size(item.addedBytes())
                + "\n" + ui.label("All snapshots of this world ", "该世界快照总占用 ", "此世界快照總佔用 ")
                + size(info.poolBytes);
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return visible.size(); }
        @Override public Backup getItem(int position) { return visible.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int pos, View recycled, ViewGroup parent) {
            View row = recycled != null ? recycled : activity.getLayoutInflater()
                    .inflate(R.layout.item_world_backup, parent, false);
            Backup item = getItem(pos);
            TextView title = row.findViewById(R.id.backup_filename);
            TextView detail = row.findViewById(R.id.backup_detail);
            String file = item.file.getName();
            String name = file.substring(0, file.length() - 4)
                    .replaceFirst("^\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}_", "");
            String display = item.snapshot == null ? (name.isEmpty() ? file : name) : item.snapshot.name;
            title.setText(ui.type(item.snapshot) + "  ·  " + display);
            title.setTextColor(item.snapshot == null ? 0xFFFAF8FF : 0xFFE2C9FF);
            file = label(item);
            detail.setText(details(item));
            row.setActivated(selected == item);
            row.setFocusable(true);
            row.setOnClickListener(v -> select(item, false));
            View restore = row.findViewById(R.id.backup_restore_action);
            restore.setContentDescription(text(R.string.backup_restore) + " · " + file);
            restore.setOnClickListener(v -> select(item, true));
            View more = row.findViewById(R.id.backup_more);
            more.setVisibility(wide ? View.GONE : View.VISIBLE);
            more.setContentDescription(text(R.string.backup_more) + " · " + file);
            more.setOnClickListener(v -> select(item, false));
            return row;
        }
    }

    // A late preview must never replace the current selection or its action callbacks.
    private void select(Backup item, boolean restore) {
        if (busy) return;
        if (search.hasFocus()) {
            InputMethodManager keyboard = (InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
            if (keyboard != null && (!wide || restore)) keyboard.hideSoftInputFromWindow(search.getWindowToken(), 0);
        }
        int ticket = ++request;
        selected = item;
        world = null;
        confirming = false;
        rows.notifyDataSetChanged();
        if (!wide) panel.findViewById(R.id.backup_browser).setVisibility(View.GONE);
        inspector.setVisibility(View.VISIBLE);
        detailsScroll.scrollTo(0, 0);
        close.setText(wide ? R.string.backup_close : R.string.backup_back);
        TextView title = panel.findViewById(R.id.backup_world);
        TextView path = panel.findViewById(R.id.backup_path);
        TextView target = panel.findViewById(R.id.backup_target);
        target.setVisibility(View.GONE);
        ImageView icon = panel.findViewById(R.id.backup_icon);
        title.setText(R.string.backup_reading);
        path.setVisibility(View.VISIBLE);
        path.setText(label(item));
        icon.setImageResource(R.drawable.ic_file);
        primary.setVisibility(View.GONE);
        secondary.setVisibility(View.GONE);
        delete.setVisibility(View.GONE);
        notice.setVisibility(View.GONE);
        PojavApplication.sExecutorService.execute(() -> {
            World info = null;
            Bitmap image = null;
            try {
                info = store.inspect(item);
                byte[] bytes = store.icon(info);
                if (bytes != null) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
                    if (opts.outWidth == 64 && opts.outHeight == 64) {
                        image = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    }
                }
            } catch (IOException | RuntimeException e) {
                Log.w("WorldBackups", "Cannot read backup preview", e);
            }
            World result = info;
            Bitmap bitmap = image;
            activity.runOnUiThread(() -> {
                if (!alive() || ticket != request) return;
                world = result;
                if (bitmap != null) icon.setImageBitmap(bitmap);
                title.setText(world == null ? label(item) : world.name);
                if (world != null && world.folder != null) {
                    target.setText("saves/" + world.folder);
                    target.setVisibility(View.VISIBLE);
                }
                path.setText(item.snapshot == null ? (world == null ? "" : label(item) + "\n") + details(item)
                        : snapshotDetails(item));
                actions();
                if (restore && world != null && world.folder != null) confirmRestore();
            });
        });
    }

    private void actions() {
        confirming = false;
        detailsScroll.scrollTo(0, 0);
        close.setText(wide ? R.string.backup_close : R.string.backup_back);
        panel.findViewById(R.id.backup_path).setVisibility(View.VISIBLE);
        primary.setTextColor(0xFFEBDFFF);
        boolean valid = world != null;
        boolean canRestore = valid && world.folder != null;
        notice.setVisibility(canRestore ? View.GONE : View.VISIBLE);
        notice.setText(valid ? R.string.backup_flat : R.string.backup_invalid);
        if (!valid && selected != null && selected.snapshot != null)
            notice.setText(ui.label("Cannot read snapshot", "无法读取快照", "無法讀取快照"));
        primary.setVisibility(valid ? View.VISIBLE : View.GONE);
        primary.setText(canRestore ? R.string.backup_restore : R.string.backup_copy);
        primary.setOnClickListener(v -> { if (canRestore) confirmRestore(); else copy(world); });
        secondary.setVisibility(canRestore ? View.VISIBLE : View.GONE);
        secondary.setText(R.string.backup_copy);
        secondary.setOnClickListener(v -> copy(world));
        delete.setVisibility(View.VISIBLE);
        delete.setOnClickListener(v -> confirmDelete(selected));
    }

    private void confirmDelete(Backup item) {
        run(R.string.backup_reading, () -> store.previewDelete(item), estimate -> {
            if (item != selected) return;
            String message = ui.label("Estimated space freed ", "预计释放空间 ", "預計釋放空間 ")
                    + size(estimate.freed) + "\n" + text(R.string.backup_confirm_delete, label(item));
            if (item.snapshot != null) {
                message += "\n" + (estimate.lastSnapshot
                        ? ui.label("Last snapshot. The next backup starts fresh. ZIPs are kept.",
                            "这是该世界最后一份快照。下次将重新全量保存，旧 ZIP 不受影响。",
                            "這是該世界最後一份快照。下次將重新完整儲存，舊 ZIP 不受影響。")
                        : ui.label("Other snapshots keep their shared data.",
                            "其他快照仍可恢复，共享数据会保留。", "其他快照仍可還原，共用資料會保留。"));
            }
            confirm(message, R.string.backup_delete_forever, () -> remove(item));
        });
    }

    private void confirm(String message, int label, Runnable apply) {
        confirming = true;
        detailsScroll.scrollTo(0, 0);
        close.setText(R.string.backup_back);
        notice.setVisibility(View.VISIBLE);
        panel.findViewById(R.id.backup_path).setVisibility(View.GONE);
        primary.setTextColor(label == R.string.backup_restore ? 0xFFEBDFFF : 0xFFFFB6AE);
        notice.setText(message);
        primary.setVisibility(View.VISIBLE);
        primary.setText(label);
        primary.setOnClickListener(v -> apply.run());
        secondary.setVisibility(View.VISIBLE);
        secondary.setText(android.R.string.cancel);
        secondary.setOnClickListener(v -> actions());
        delete.setVisibility(View.GONE);
        if (!secondary.isInTouchMode()) secondary.requestFocus();
    }

    private void confirmRestore() {
        World target = world;
        run(R.string.backup_reading, () -> store.editing(target), editing -> {
            int message = !target.exists ? R.string.backup_recreate
                    : editing ? R.string.backup_exit_restore : R.string.backup_replace;
            confirm(text(message, label(target.backup), target.folder),
                    target.exists ? R.string.backup_overwrite : R.string.backup_restore, () -> {
                        if (editing && activity instanceof MainActivity) {
                            CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ESCAPE);
                        }
                        install(target, null, editing);
                    });
        });
    }

    private void copy(World source) {
        EditText name = new EditText(activity);
        name.setSingleLine();
        name.setHint(R.string.backup_name);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        name.setText(text(R.string.backup_copy_name, source.name));
        name.selectAll();
        FrameLayout content = new FrameLayout(activity);
        int padding = (int) (20 * activity.getResources().getDisplayMetrics().density);
        content.setPadding(padding, 0, padding, 0);
        content.addView(name);
        AlertDialog prompt = new AlertDialog.Builder(activity).setTitle(R.string.backup_copy).setView(content)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(android.R.string.cancel, null).show();
        prompt.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = name.getText().toString().trim();
            if (!WorldBackups.validName(value)) {
                name.setError(text(R.string.backup_name_error));
                return;
            }
            if (store.taken(value)) {
                name.setError(text(R.string.backup_taken));
                return;
            }
            prompt.dismiss();
            install(source, value, false);
        });
    }

    private void install(World target, String name, boolean waitForEditor) {
        run(name == null ? R.string.backup_restoring : R.string.backup_creating, () -> {
            if (waitForEditor) {
                for (int i = 0; i < 40 && store.editing(target); i++) Thread.sleep(100);
                if (store.editing(target)) throw new WorldBackups.Busy();
            }
            store.install(target, name, percent -> activity.runOnUiThread(() -> {
                if (!alive()) return;
                if (percent == 100) {
                    progress.setIndeterminate(true);
                    status.setText(R.string.backup_finishing);
                } else {
                    progress.setIndeterminate(false);
                    progress.setProgress(percent);
                    status.setText(text(R.string.backup_progress_label, percent));
                }
            }));
            return name == null ? target.folder : name;
        }, folder -> {
            panel.dismiss();
            String title = text(name == null ? R.string.backup_restored : R.string.backup_created);
            Toast.makeText(activity, title + "\n" + text(R.string.backup_done, folder), Toast.LENGTH_LONG).show();
        });
    }

    private void remove(Backup item) {
        int index = visible.indexOf(item);
        run(R.string.backup_delete, () -> {
            store.delete(item);
            return store.list();
        }, items -> {
            replaceList(items, Math.max(index, 0));
            Toast.makeText(activity, R.string.backup_deleted, Toast.LENGTH_SHORT).show();
        });
    }

    private boolean alive() {
        return !activity.isDestroyed() && !activity.isFinishing() && panel.isShowing();
    }

    private interface Work<T> { T run() throws Exception; }
    private interface Result<T> { void accept(T result); }

    private <T> void run(int label, Work<T> work, Result<T> done) {
        if (busy) return;
        setBusy(true, label);
        PojavApplication.sExecutorService.execute(() -> {
            Runnable next;
            try {
                T result = work.run();
                next = () -> done.accept(result);
            } catch (Exception e) {
                Log.w("WorldBackups", "Backup operation failed", e);
                next = () -> error(e);
            }
            Runnable finish = next;
            activity.runOnUiThread(() -> {
                if (!alive()) return;
                setBusy(false, label);
                finish.run();
            });
        });
    }

    private void setBusy(boolean running, int label) {
        busy = running;
        panel.setCancelable(!running);
        panel.setCanceledOnTouchOutside(!running);
        for (View v : new View[]{primary, secondary, delete, close, search, snapshot,
                panel.findViewById(R.id.backup_folder), panel.findViewById(R.id.backup_search_toggle)}) {
            v.setEnabled(!running);
        }
        progress.setIndeterminate(true);
        progress.setVisibility(running ? View.VISIBLE : View.INVISIBLE);
        status.setText(running ? text(label) : "");
        updateHeader();
    }

    private void updateHeader() {
        boolean showSearch = filtering && !busy;
        snapshot.setVisibility(incremental && !showSearch && !busy ? View.VISIBLE : View.GONE);
        header.setVisibility(showSearch ? View.GONE : View.VISIBLE);
        search.setVisibility(showSearch ? View.VISIBLE : View.GONE);
        summary.setVisibility(busy ? View.GONE : View.VISIBLE);
        status.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private void error(Exception e) {
        int message = e instanceof WorldBackups.Busy ? R.string.backup_busy
                : e instanceof WorldBackups.Conflict ? R.string.backup_conflict
                : e instanceof WorldBackups.NoSpace ? R.string.backup_space
                : R.string.backup_failed;
        if (selected != null) actions();
        new AlertDialog.Builder(activity).setTitle(message).setMessage(e.getMessage())
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.backup_list, (d, i) -> {
                    panel.dismiss();
                    show(activity, store.backups.getParentFile());
                }).show();
    }
}
