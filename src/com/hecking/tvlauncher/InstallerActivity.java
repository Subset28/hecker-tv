package com.hecking.tvlauncher;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.format.Formatter;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/**
 * Installs an APK the user chooses from the .apk files in storage.
 *
 * Nothing is downloaded or suggested here. The user picks a file from the list and confirms in Android's
 * own install screen. Android also asks to allow "Install unknown apps" for this launcher the first time.
 */
public class InstallerActivity extends Activity {

    private static final int REQ_PERM = 42;
    private static final String HELP = "Android shows what the app is and asks you before anything is installed.\n\n"
            + "Only install apps from places you trust.";

    // a new name every time: below Android 13 any app can send to this receiver, so the name must not be guessable
    private final String resultAction = "com.hecking.tvlauncher.INSTALL_RESULT." + UUID.randomUUID();

    private Panel panel;
    private String status = HELP;
    private boolean hadAccess;

    private final BroadcastReceiver result = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) startActivity(confirm);
            } else if (code == PackageInstaller.STATUS_SUCCESS) {
                tell("Installed. It is on the home screen now.");
            } else if (code == PackageInstaller.STATUS_FAILURE_ABORTED) {
                tell("Cancelled. Nothing was installed.");
            } else {
                tell("Not installed: " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            }
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        panel = new Panel(this, this::finish);
        panel.setBackgroundColor(0xFF1E1815);
        setContentView(panel);
        IntentFilter f = new IntentFilter(resultAction);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(result, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(result, f);
        hadAccess = hasStorageAccess();
        panel.open(files());
        // opened with a file, for example from a file manager: go straight to that one
        if (saved == null && getIntent() != null && getIntent().getData() != null) {
            Uri u = getIntent().getData();
            install(u, u.getLastPathSegment() == null ? "this file" : u.getLastPathSegment());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hadAccess != hasStorageAccess()) { // back from the permission screen
            hadAccess = !hadAccess;
            panel.refresh();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(result);
    }

    @Override
    public void onBackPressed() { if (!panel.back()) super.onBackPressed(); }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == REQ_PERM) {
            hadAccess = hasStorageAccess();
            panel.refresh();
        }
    }

    private void tell(String s) {
        status = s;
        panel.setHint(s);
    }

    private Panel.Page files() {
        return new Panel.Page("Install an app", HELP) {
            @Override
            void rows(Panel p) {
                p.setHint(status);
                if (!hasStorageAccess()) {
                    p.note(Build.VERSION.SDK_INT >= 30
                            ? "To find .apk files, Android needs \u201CAll files access\u201D switched on for Hecker TV."
                            : "To find .apk files, Hecker TV needs access to this TV's storage.");
                    p.action("Allow access", null, InstallerActivity.this::askForAccess);
                    p.action("Not now", null, InstallerActivity.this::finish);
                    return;
                }
                int found = 0;
                Uri all = MediaStore.Files.getContentUri("external");
                try (Cursor c = getContentResolver().query(all, new String[] { MediaStore.Files.FileColumns._ID,
                                MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.SIZE },
                        MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ?", new String[] { "%.apk" },
                        MediaStore.Files.FileColumns.DISPLAY_NAME + " COLLATE NOCASE")) {
                    while (c != null && c.moveToNext()) {
                        Uri uri = Uri.withAppendedPath(all, String.valueOf(c.getLong(0)));
                        String name = c.getString(1);
                        p.action(name, Formatter.formatShortFileSize(InstallerActivity.this, c.getLong(2)), () -> install(uri, name));
                        found++;
                    }
                } catch (SecurityException e) {
                    p.note("Storage access was refused, so no files can be listed.");
                }
                if (found == 0) p.note("No .apk files here yet. Put one in the Download folder, then look again.");
                p.action("Look again", null, p::refresh);
            }
        };
    }

    private boolean hasStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void askForAccess() {
        if (Build.VERSION.SDK_INT < 30) {
            requestPermissions(new String[] { Manifest.permission.READ_EXTERNAL_STORAGE }, REQ_PERM);
            return;
        }
        Uri me = Uri.parse("package:" + getPackageName());
        // not every TV has the direct screen: fall back to the list, then to this app's own page
        Intent[] ways = {
                new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, me),
                new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me),
        };
        for (Intent way : ways) {
            try {
                startActivity(way);
                return;
            } catch (Exception ignored) {
                // try the next one
            }
        }
        tell("This TV has no screen for that permission.");
    }

    private void install(Uri apk, String name) {
        tell("Preparing " + name + " \u2026");
        new Thread(() -> {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            PackageInstaller.Session session = null;
            try {
                int id = installer.createSession(new PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL));
                session = installer.openSession(id);
                try (InputStream in = getContentResolver().openInputStream(apk);
                     OutputStream out = session.openWrite("base.apk", 0, -1)) {
                    if (in == null) throw new IOException("the file is gone");
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    session.fsync(out);
                }
                runOnUiThread(() -> tell("Installing " + name + " \u2026"));
                PendingIntent done = PendingIntent.getBroadcast(this, id,
                        new Intent(resultAction).setPackage(getPackageName()),
                        PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
                session.commit(done.getIntentSender());
                session.close();
            } catch (Exception e) {
                if (session != null) session.abandon(); // no half-written session left behind
                runOnUiThread(() -> tell("Could not read this file: " + e.getMessage()));
            }
        }, "apk-install").start();
    }
}
