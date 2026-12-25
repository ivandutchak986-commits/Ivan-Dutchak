package com.example.oldgames;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class MainActivity extends Activity {
    private static final int PICK_APK = 1;
    private static final String ADB_COMMAND = "adb install --bypass-low-target-sdk-block game.apk";

    private TextView info;
    private Button install, copy, play;
    private Uri apkUri;
    private String gamePackage;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        button(root, "Вибрати APK гри", v -> pick());
        info = new TextView(this);
        info.setTextSize(16);
        info.setPadding(0, pad, 0, pad);
        info.setText("Виберіть файл .apk старої гри.");
        root.addView(info);
        install = button(root, "Встановити", v -> install());
        copy = button(root, "Скопіювати ADB-команду", v -> copyCommand());
        play = button(root, "Грати", v -> play());
        hideActions();

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(root);
        setContentView(scroll);
    }

    private Button button(LinearLayout root, String text, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(action);
        root.addView(b);
        return b;
    }

    private void hideActions() {
        install.setVisibility(View.GONE);
        copy.setVisibility(View.GONE);
        play.setVisibility(View.GONE);
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*"); // деякі файлові менеджери не знають MIME-тип APK
        startActivityForResult(i, PICK_APK);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_APK || result != RESULT_OK || data == null) return;
        apkUri = data.getData();
        gamePackage = null;
        hideActions();
        info.setText("Перевіряю…");
        Uri uri = apkUri;
        // Великі ігри копіюються довго, тому не в головному потоці.
        new Thread(() -> analyze(uri)).start();
    }

    private void analyze(Uri uri) {
        File file = null;
        try {
            file = File.createTempFile("game", ".apk", getCacheDir());
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(file)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            }
            PackageInfo pkg = getPackageManager().getPackageArchiveInfo(file.getPath(), 0);
            if (pkg == null) throw new Exception("це не APK або файл пошкоджений");
            ApplicationInfo app = pkg.applicationInfo;
            app.sourceDir = app.publicSourceDir = file.getPath();
            String name = app.loadLabel(getPackageManager()).toString();

            Set<String> abis = new HashSet<>();
            try (ZipFile zip = new ZipFile(file)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    String[] parts = entries.nextElement().getName().split("/");
                    if (parts.length == 3 && parts[0].equals("lib") && parts[2].endsWith(".so")) {
                        abis.add(parts[1]);
                    }
                }
            }
            Compatibility.Result verdict = Compatibility.check(Build.VERSION.SDK_INT,
                    Arrays.asList(Build.SUPPORTED_ABIS),
                    app.minSdkVersion, app.targetSdkVersion, abis);
            String details = name + "\n" + pkg.packageName
                    + "\n\nПотрібен API: " + app.minSdkVersion + " (у вас " + Build.VERSION.SDK_INT + ")"
                    + "\nЗроблена під API: " + app.targetSdkVersion
                    + "\nПроцесори гри: " + (abis.isEmpty() ? "будь-які" : android.text.TextUtils.join(", ", abis))
                    + "\n\n" + explain(verdict);
            String found = pkg.packageName;
            runOnUiThread(() -> {
                if (!uri.equals(apkUri)) return;
                gamePackage = found;
                info.setText(details);
                if (verdict == Compatibility.Result.OK) install.setVisibility(View.VISIBLE);
                if (verdict == Compatibility.Result.NEEDS_ADB) copy.setVisibility(View.VISIBLE);
                showPlayIfInstalled();
            });
        } catch (Exception e) {
            runOnUiThread(() -> {
                if (uri.equals(apkUri)) info.setText("Не вдалося прочитати файл: " + e.getMessage());
            });
        } finally {
            if (file != null) file.delete();
        }
    }

    private String explain(Compatibility.Result verdict) {
        switch (verdict) {
            case TOO_NEW:
                return "Гра потребує новішого Android.";
            case WRONG_CPU:
                return "Ваш процесор не запускає бібліотеки цієї гри (часто це 32-бітна гра "
                        + "на 64-бітному телефоні). Пошукайте версію arm64 або скористайтеся старим пристроєм.";
            case NEEDS_ADB:
                return "Android блокує встановлення такої старої гри. Увімкніть «Налагодження USB», "
                        + "підключіть телефон до комп'ютера та виконайте:\n\n" + ADB_COMMAND
                        + "\n\n(game.apk замініть на назву файлу на комп'ютері.)";
            default:
                return "Гру можна спробувати встановити.";
        }
    }

    private void install() {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(apkUri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Не вдалося відкрити встановлювач", Toast.LENGTH_LONG).show();
        }
    }

    private void copyCommand() {
        getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("adb", ADB_COMMAND));
    }

    private void showPlayIfInstalled() {
        boolean installed = gamePackage != null
                && getPackageManager().getLaunchIntentForPackage(gamePackage) != null;
        play.setVisibility(installed ? View.VISIBLE : View.GONE);
    }

    private void play() {
        Intent i = getPackageManager().getLaunchIntentForPackage(gamePackage);
        if (i != null) startActivity(i);
    }

    @Override
    protected void onResume() {
        super.onResume();
        showPlayIfInstalled(); // після повернення зі встановлювача
    }
}
