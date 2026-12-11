package com.jun1wata.astrocameravr;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class LicenseDialog {
    private final MainActivity activity;
    private final AlertDialog dialog;
    private final LinearLayout root;
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final boolean japanese = "ja".equals(AppText.get(R.string.license_catalog_language));
    private List<LicenseDocuments.Item> items;
    private int generation;

    static void show(MainActivity activity) {
        new LicenseDialog(activity).open();
    }

    private LicenseDialog(MainActivity activity) {
        this.activity = activity;
        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(16);
        root.setPadding(padding, padding, padding, 0);
        dialog = new AlertDialog.Builder(activity).setTitle(AppText.get(R.string.license_title)).setView(root)
                .setNegativeButton(AppText.get(R.string.diag_close), null)
                .setNeutralButton(AppText.get(R.string.license_back), null)
                .setPositiveButton(AppText.get(R.string.license_copy), null)
                .create();
    }

    private void open() {
        dialog.setOnDismissListener(view -> {
            generation++;
            reader.shutdownNow();
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> showIndex());
        showIndex();
        if (items == null) load("INDEX.txt", text -> {
            try {
                items = LicenseDocuments.parse(text);
                showIndex();
            } catch (IOException e) {
                showError();
            }
        });
    }

    private void showIndex() {
        generation++;
        dialog.setTitle(AppText.get(R.string.license_title));
        root.removeAllViews();
        String version;
        try {
            version = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            version = AppText.get(R.string.license_unavailable);
        }
        TextView header = text(AppText.get(R.string.license_app_details, AppText.get(R.string.app_name), version));
        root.addView(header);
        ScrollView scroll = scroll(390);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        if (items == null) list.addView(text(AppText.get(R.string.license_loading)));
        else for (var item : items) {
            addButton(list, local(item.english(), item.japanese()), () -> {
                int document = 0;
                if (japanese) {
                    for (int i = 0; i < item.files().size(); i++) {
                        if (item.files().get(i).path().endsWith("_JA.txt")) {
                            document = i;
                            break;
                        }
                    }
                }
                showFile(item, document);
            });
        }
        visible(AlertDialog.BUTTON_NEUTRAL, false);
        visible(AlertDialog.BUTTON_POSITIVE, false);
    }

    private void showFile(LicenseDocuments.Item item, int fileIndex) {
        var file = item.files().get(fileIndex);
        dialog.setTitle(local(item.english(), item.japanese()));
        root.removeAllViews();
        if (item.files().size() > 1) {
            Button select = addButton(root, local(file.english(), file.japanese()) + " ▾", () -> {
                String[] titles = item.files().stream()
                        .map(entry -> local(entry.english(), entry.japanese())).toArray(String[]::new);
                new AlertDialog.Builder(activity).setTitle(AppText.get(R.string.license_choose))
                        .setItems(titles, (picker, choice) -> showFile(item, choice)).show();
            });
            select.setAllCaps(false);
        }
        ScrollView scroll = scroll(390);
        TextView body = text(AppText.get(R.string.license_loading));
        body.setTextIsSelectable(true);
        scroll.addView(body);
        visible(AlertDialog.BUTTON_NEUTRAL, true);
        visible(AlertDialog.BUTTON_POSITIVE, false);
        load(file.path(), original -> {
            showPages(scroll, body, LicenseDocuments.pages(original));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> copy(file, original));
            visible(AlertDialog.BUTTON_POSITIVE, true);
        });
    }

    private void showPages(ScrollView scroll, TextView body, List<String> pages) {
        body.setText(pages.get(0));
        if (pages.size() == 1) return;
        LinearLayout pagination = new LinearLayout(activity);
        root.addView(pagination);
        TextView count = text("");
        int[] current = {0};
        Button previous = addButton(pagination, AppText.get(R.string.license_previous), () -> {
            if (current[0] > 0) showPage(scroll, body, count, pages, --current[0]);
        });
        pagination.addView(count);
        Button next = addButton(pagination, AppText.get(R.string.license_next), () -> {
            if (current[0] + 1 < pages.size()) showPage(scroll, body, count, pages, ++current[0]);
        });
        previous.setAllCaps(false);
        next.setAllCaps(false);
        showPage(scroll, body, count, pages, 0);
    }

    private void showPage(ScrollView scroll, TextView body, TextView count, List<String> pages, int page) {
        count.setText(AppText.get(R.string.license_page, page + 1, pages.size()));
        body.setText(pages.get(page));
        scroll.scrollTo(0, 0);
    }

    private void load(String path, java.util.function.Consumer<String> loaded) {
        int request = ++generation;
        reader.execute(() -> {
            try {
                String text = LicenseDocuments.read(activity.getAssets().open(LicenseDocuments.ROOT + path));
                activity.runOnUiThread(() -> {
                    if (dialog.isShowing() && request == generation) loaded.accept(text);
                });
            } catch (IOException e) {
                activity.runOnUiThread(() -> {
                    if (dialog.isShowing() && request == generation) showError();
                });
            }
        });
    }

    private void copy(LicenseDocuments.File file, String original) {
        var clipboard = activity.getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        String label = local(file.english(), file.japanese());
        ClipData data;
        if (original.length() < 200_000) {
            data = ClipData.newPlainText(label, original);
        } else {
            Uri uri = new Uri.Builder().scheme("content").authority(activity.getPackageName() + ".license-text")
                    .appendPath(file.path()).build();
            data = ClipData.newUri(activity.getContentResolver(), label, uri);
        }
        clipboard.setPrimaryClip(data);
        Toast.makeText(activity, AppText.get(R.string.license_copied), Toast.LENGTH_SHORT).show();
    }

    private void showError() {
        root.removeAllViews();
        root.addView(text(AppText.get(R.string.license_error)));
        visible(AlertDialog.BUTTON_POSITIVE, false);
    }

    private void visible(int which, boolean show) {
        dialog.getButton(which).setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private ScrollView scroll(int height) {
        ScrollView scroll = new ScrollView(activity);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, dp(height)));
        return scroll;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private TextView text(String value) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setHorizontallyScrolling(false);
        return view;
    }

    private Button addButton(LinearLayout layout, String title, Runnable clicked) {
        Button button = new Button(activity);
        button.setText(title);
        button.setAllCaps(false);
        button.setOnClickListener(view -> clicked.run());
        layout.addView(button);
        return button;
    }

    private String local(String english, String japaneseValue) {
        return japanese ? japaneseValue : english;
    }
}
