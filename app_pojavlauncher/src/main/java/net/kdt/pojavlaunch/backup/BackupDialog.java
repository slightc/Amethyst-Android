package net.kdt.pojavlaunch.backup;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import net.kdt.pojavlaunch.LwjglGlfwKeycode;
import net.kdt.pojavlaunch.MainActivity;
import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;

import org.lwjgl.glfw.CallbackBridge;

import java.io.File;
import java.io.IOException;
import java.util.Date;
import java.util.List;

import static net.kdt.pojavlaunch.backup.WorldBackups.Backup;
import static net.kdt.pojavlaunch.backup.WorldBackups.World;

/** Android UI for the current game directory. Only one dialog is shown at a time. */
public final class BackupDialog {
    private final Activity activity;
    private final WorldBackups store;

    public static void show(Activity activity, File game) {
        try {
            new BackupDialog(activity, game).list();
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

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(activity);
    }

    private String text(int id, Object... args) {
        return activity.getString(id, args);
    }

    private interface Work<T> { T run() throws Exception; }
    private interface Result<T> { void accept(T result); }

    private <T> void run(int title, Work<T> work, Result<T> done) {
        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        AlertDialog progress = dialog().setTitle(title).setView(bar).setCancelable(false).show();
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
                if (activity.isDestroyed() || activity.isFinishing()) return;
                progress.dismiss();
                finish.run();
            });
        });
    }

    private void error(Exception e) {
        int message = e instanceof WorldBackups.Busy ? R.string.backup_busy
                : e instanceof WorldBackups.Conflict ? R.string.backup_conflict
                : e instanceof WorldBackups.NoSpace ? R.string.backup_space
                : R.string.backup_failed;
        dialog().setTitle(message).setMessage(e.getMessage())
                .setNeutralButton(R.string.backup_open, (d, i) -> open())
                .setPositiveButton(R.string.backup_list, (d, i) -> list()).show();
    }

    private void open() {
        try {
            Tools.openPath(activity, store.backups, false);
        } catch (RuntimeException e) {
            Tools.showError(activity, e);
        }
    }

    private void list() {
        run(R.string.backup_reading, store::list, this::showList);
    }

    private void showList(List<Backup> items) {
        AlertDialog.Builder builder = dialog().setTitle(R.string.backup_list)
                .setNeutralButton(R.string.backup_open, (d, i) -> open())
                .setNegativeButton(android.R.string.cancel, null);
        if (items.isEmpty()) {
            builder.setMessage(R.string.backup_empty);
        } else {
            builder.setAdapter(new ArrayAdapter<Backup>(activity, android.R.layout.simple_list_item_2,
                    android.R.id.text1, items) {
                @Override public View getView(int pos, View recycled, ViewGroup parent) {
                    View row = super.getView(pos, recycled, parent);
                    Backup item = getItem(pos);
                    TextView title = row.findViewById(android.R.id.text1);
                    title.setSingleLine();
                    title.setTextSize(16);
                    title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                    title.setText(item.file.getName());
                    Date time = new Date(item.modified);
                    TextView detail = row.findViewById(android.R.id.text2);
                    detail.setText(DateFormat.getDateFormat(activity).format(time) + "  "
                            + DateFormat.getTimeFormat(activity).format(time) + "   ·   "
                            + Formatter.formatFileSize(activity, item.size));
                    return row;
                }
            }, (d, i) -> inspect(items.get(i)));
        }
        builder.show();
    }

    private void inspect(Backup item) {
        run(R.string.backup_reading, () -> {
            try {
                return store.inspect(item);
            } catch (IOException | IllegalArgumentException e) {
                Log.w("WorldBackups", "Unreadable backup", e);
                return null;
            }
        }, world -> {
            AlertDialog.Builder builder = dialog().setOnCancelListener(d -> list());
            if (world == null) {
                builder.setTitle(item.file.getName()).setMessage(R.string.backup_invalid)
                        .setNeutralButton(R.string.backup_delete, (d, i) -> delete(item))
                        .setNegativeButton(android.R.string.cancel, (d, i) -> list()).show();
                return;
            }
            String[] choices = world.folder == null
                    ? new String[]{text(R.string.backup_copy), text(R.string.backup_delete)}
                    : new String[]{text(R.string.backup_restore), text(R.string.backup_copy), text(R.string.backup_delete)};
            builder.setTitle(world.name).setItems(choices, (d, i) -> {
                int action = world.folder == null ? i + 1 : i;
                if (action == 0) confirmRestore(world);
                else if (action == 1) copy(world);
                else delete(item);
            }).show();
        });
    }

    private void confirmRestore(World world) {
        run(R.string.backup_reading, () -> store.editing(world), editing -> {
            int message = !world.exists ? R.string.backup_recreate
                    : editing ? R.string.backup_exit_restore : R.string.backup_replace;
            dialog().setTitle(R.string.backup_restore)
                    .setMessage(text(message, world.backup.file.getName(), world.folder))
                    .setNegativeButton(android.R.string.cancel, (d, i) -> list())
                    .setOnCancelListener(d -> list())
                    .setPositiveButton(R.string.backup_restore, (d, i) -> {
                        if (editing && activity instanceof MainActivity) {
                            CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ESCAPE);
                        }
                        install(world, null, editing);
                    }).show();
        });
    }

    private void copy(World world) {
        EditText name = new EditText(activity);
        name.setSingleLine();
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        name.setText(text(R.string.backup_copy_name, world.name));
        name.selectAll();
        FrameLayout content = new FrameLayout(activity);
        int padding = (int) (20 * activity.getResources().getDisplayMetrics().density);
        content.setPadding(padding, 0, padding, 0);
        content.addView(name);
        AlertDialog prompt = dialog().setTitle(R.string.backup_copy).setView(content)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(android.R.string.cancel, (d, i) -> list())
                .setOnCancelListener(d -> list()).show();
        prompt.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = name.getText().toString().trim();
            if (!WorldBackups.validName(value)) {
                name.setError(text(R.string.backup_name_error));
                return;
            }
            prompt.dismiss();
            install(world, value, false);
        });
    }

    private void install(World world, String name, boolean waitForEditor) {
        run(name == null ? R.string.backup_restoring : R.string.backup_creating, () -> {
            if (waitForEditor) {
                for (int i = 0; i < 40 && store.editing(world); i++) Thread.sleep(100);
                if (store.editing(world)) throw new WorldBackups.Busy();
            }
            return store.install(world, name);
        }, snapshot -> {
            String message = text(R.string.backup_done, name == null ? world.folder : name);
            if (snapshot != null) message += "\n\n" + text(R.string.backup_saved, snapshot.getName());
            dialog().setTitle(name == null ? R.string.backup_restored : R.string.backup_created)
                    .setMessage(message).setPositiveButton(android.R.string.ok, null).show();
        });
    }

    private void delete(Backup item) {
        dialog().setTitle(R.string.backup_delete).setMessage(text(R.string.backup_confirm_delete, item.file.getName()))
                .setOnCancelListener(d -> list())
                .setNegativeButton(android.R.string.cancel, (d, i) -> list())
                .setPositiveButton(R.string.backup_delete, (d, i) ->
                        run(R.string.backup_delete, () -> { store.delete(item); return null; }, ignored -> list()))
                .show();
    }
}
