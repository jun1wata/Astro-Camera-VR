package com.jun1wata.astrocameravr;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.Function;

final class DiagnosticDialog {
    record Input(int outcome, String model, String hub, String power, String notes) {}
    private static final String[] FORMATS = {"Markdown", "TXT", "JSON"};

    static void show(MainActivity activity, Function<Input, DiagnosticReport.Output> build) {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (16 * activity.getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding, padding, padding);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        Spinner outcome = new Spinner(activity);
        String[] options = AppText.array(R.array.diag_outcomes);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        outcome.setAdapter(adapter);
        outcome.setSelection(options.length - 1);
        content.addView(outcome);
        EditText model = field(activity, content, R.string.diag_model, 80, true);
        EditText hub = field(activity, content, R.string.diag_hub, 100, true);
        EditText power = field(activity, content, R.string.diag_power, 100, true);
        EditText notes = field(activity, content, R.string.diag_notes, 1500, false);
        TextView preview = new TextView(activity);
        preview.setTextIsSelectable(true);
        ScrollView summaryScroll = new ScrollView(activity);
        summaryScroll.setNestedScrollingEnabled(true);
        summaryScroll.addView(preview);
        int summaryHeight = Math.round(120 * activity.getResources().getDisplayMetrics().density);
        content.addView(summaryScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, summaryHeight));
        java.util.function.Supplier<DiagnosticReport.Output> report = () -> {
            var output = build.apply(new Input(outcome.getSelectedItemPosition(), model.getText().toString(),
                    hub.getText().toString(), power.getText().toString(), notes.getText().toString()));
            preview.setText(output.markdown());
            return output;
        };
        Runnable refresh = report::get;
        refresh.run();
        outcome.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { refresh.run(); }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                preview.removeCallbacks(refresh);
                preview.postDelayed(refresh, 250);
            }
            @Override public void afterTextChanged(Editable s) { }
        };
        for (EditText field : new EditText[]{model, hub, power, notes}) field.addTextChangedListener(watcher);
        button(activity, content, R.string.diag_review, () -> {
            TextView detail = new TextView(activity);
            detail.setTextIsSelectable(true);
            detail.setHorizontallyScrolling(false);
            detail.setPadding(padding, padding, padding, padding);
            detail.setText(report.get().text());
            ScrollView detailScroll = new ScrollView(activity);
            detailScroll.addView(detail);
            new AlertDialog.Builder(activity).setTitle(AppText.get(R.string.diag_title)).setView(detailScroll)
                    .setNegativeButton(AppText.get(R.string.diag_close), null).show();
        });
        LinearLayout row = new LinearLayout(activity);
        content.addView(row);
        button(activity, row, R.string.diag_copy, () -> choose(activity, (index) -> {
            var result = report.get();
            var clipboard = activity.getSystemService(ClipboardManager.class);
            if (clipboard == null) return;
            clipboard.setPrimaryClip(ClipData.newPlainText("Astro Camera VR report", result.content(index)));
        }));
        button(activity, row, R.string.diag_save, () -> choose(activity, (index) ->
                activity.saveDiagnosticDocument(FORMATS[index], report.get().content(index))));
        button(activity, content, R.string.diag_github, () -> github(activity, report.get()));
        new AlertDialog.Builder(activity).setTitle(AppText.get(R.string.diag_title)).setView(scroll)
                .setNegativeButton(AppText.get(R.string.diag_close), null).show();
    }

    private static EditText field(MainActivity activity, LinearLayout content, int label, int limit, boolean oneLine) {
        EditText text = new EditText(activity);
        text.setSingleLine(oneLine);
        text.setHint(AppText.get(label));
        text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        content.addView(text);
        return text;
    }

    private static void button(MainActivity activity, LinearLayout container, int label, Runnable action) {
        Button button = new Button(activity);
        button.setText(AppText.get(label));
        button.setOnClickListener(view -> action.run());
        container.addView(button);
    }

    private static void choose(MainActivity activity, java.util.function.IntConsumer select) {
        new AlertDialog.Builder(activity).setTitle(AppText.get(R.string.diag_format))
                .setItems(FORMATS, (dialog, index) -> select.accept(index)).show();
    }

    private static void github(MainActivity activity, DiagnosticReport.Output report) {
        TextView text = new TextView(activity);
        text.setTextIsSelectable(true);
        text.setText(AppText.get(R.string.diag_github_preview, AppText.get(R.string.diag_manual_attachment),
                report.markdown(), report.url()));
        ScrollView body = new ScrollView(activity);
        body.addView(text);
        new AlertDialog.Builder(activity).setTitle(AppText.get(R.string.diag_github)).setView(body)
                .setNegativeButton(AppText.get(R.string.diag_close), null)
                .setPositiveButton(AppText.get(R.string.diag_github), (dialog, which) -> {
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(report.url())));
                    } catch (RuntimeException e) {
                        Toast.makeText(activity, AppText.get(R.string.diag_open_failed), Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private DiagnosticDialog() {}
}
