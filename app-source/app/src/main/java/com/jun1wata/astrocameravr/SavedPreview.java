package com.jun1wata.astrocameravr;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.InsetDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Offline pane, attached only in place of the existing left preview. */
final class SavedPreview {
    private enum Page { CLOSED, LIST, LOADING, IMAGE, CONFIRM, WORKING, CLOSING }
    private final Context context;
    private final Path frames;
    private final Stage3Log log;
    private final Runnable controlsChanged;
    private final BooleanSupplier color;
    private final Supplier<PreviewGamma.Settings> tone;
    private final FrameLayout layer;
    private final SavedImageView image;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "Astro-SavedPreview"));
    private final Set<Path> selected = new HashSet<>();
    private final DateTimeFormatter localTime = DateTimeFormatter.ofPattern("uuuu/MM/dd HH:mm:ss", Locale.ROOT);
    private Page page = Page.CLOSED;
    private List<SavedFrames.Entry> entries = List.of();
    private Future<?> reading;
    private long epoch;
    private boolean destroyed, rendering, renderPending;
    private SavedStillRenderer renderer;
    private CheckBox all;
    private TextView count;
    private Button delete, move;

    SavedPreview(Context context, Stage3Log log, Runnable controlsChanged, BooleanSupplier color,
                 Supplier<PreviewGamma.Settings> tone) {
        this.context = context;
        this.log = log;
        this.controlsChanged = controlsChanged;
        this.color = color;
        this.tone = tone;
        frames = context.getFilesDir().toPath().resolve("frames");
        layer = new FrameLayout(context);
        layer.setBackgroundColor(Color.BLACK);
        image = new SavedImageView(context, this::render);
    }

    View view() { return layer; }
    boolean blocksConnect() { return page == Page.WORKING || page == Page.CLOSING; }
    boolean canToggle() { return !blocksConnect() && page != Page.CONFIRM; }
    boolean showingImage() { return page == Page.IMAGE; }

    void list() {
        if (!canToggle()) return;
        if (page == Page.CLOSED) log.addAsync("SAVED_PREVIEW_BEGIN");
        reload("");
    }

    boolean handle(MotionEvent event, ZoomPress.Route route) {
        return page == Page.IMAGE && image.handle(event, route);
    }

    void displaySettingsChanged() { if (page == Page.IMAGE) render(); }

    void closeForConnect(Runnable resume) {
        if (blocksConnect()) return;
        resetImage();
        selected.clear();
        entries = List.of();
        layer.removeAllViews();
        setPage(Page.CLOSING);
        // Wait for a cancelled read or native render to return before starting a capture session.
        worker.execute(() -> ui.post(() -> {
            if (destroyed) return;
            log.addAsync("SAVED_PREVIEW_END reason=connect; pending image work drained");
            setPage(Page.CLOSED);
            resume.run();
        }));
    }

    void destroy() {
        destroyed = true;
        resetImage();
        worker.shutdown(); // A confirmed delete or move may finish even as the Activity closes.
    }

    private void setPage(Page next) {
        page = next;
        controlsChanged.run();
    }

    private void resetImage() {
        epoch++;
        if (reading != null) reading.cancel(true);
        reading = null;
        if (renderer != null) log.addAsync("SAVED_PREVIEW_BUFFER_RELEASED");
        renderer = null;
        rendering = renderPending = false;
        image.clear();
    }

    private void reload(String message) {
        resetImage();
        long request = epoch;
        setPage(Page.LOADING);
        pageBody(AppText.get(R.string.saved_list), message.isEmpty() ? AppText.get(R.string.loading) : message);
        reading = worker.submit(() -> {
            try {
                var found = SavedFrames.scan(frames, log::addAsync);
                ui.post(() -> {
                    if (!current(request)) return;
                    entries = found;
                    selected.retainAll(found.stream().map(SavedFrames.Entry::path).collect(java.util.stream.Collectors.toSet()));
                    log.addAsync("SAVED_LIST count=" + found.size());
                    showList(message);
                });
            } catch (IOException | RuntimeException e) {
                ui.post(() -> {
                    if (!current(request)) return;
                    entries = List.of();
                    selected.clear();
                    log.addAsync("SAVED_LIST_FAILED " + e);
                    showList(AppText.get(R.string.saved_list_failed));
                });
            }
        });
    }

    private boolean current(long request) { return !destroyed && epoch == request; }

    private void showList(String message) {
        setPage(Page.LIST);
        LinearLayout panel = pageBody(AppText.get(R.string.saved_list), message);
        ListView list = new ListView(context);
        list.setAdapter(new Rows());
        panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        if (entries.isEmpty()) panel.addView(label(AppText.get(R.string.saved_none)));
        var actions = new LinearLayout(context);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(actions);
        all = previewCheckBox();
        all.setText(AppText.get(R.string.saved_select_all));
        all.setTextColor(Color.WHITE);
        actions.addView(all);
        count = label("");
        actions.addView(count);
        delete = button(AppText.get(R.string.button_delete), () -> confirm(false));
        move = button(AppText.get(R.string.button_move_to_gallery), () -> confirm(true));
        actions.addView(delete);
        actions.addView(move);
        all.setOnClickListener(view -> {
            selected.clear();
            if (all.isChecked()) for (var entry : entries) selected.add(entry.path());
            ((Rows) list.getAdapter()).notifyDataSetChanged();
            updateSelection();
        });
        updateSelection();
    }

    private void updateSelection() {
        count.setText(AppText.quantity(R.plurals.saved_selected_count, selected.size()));
        all.setEnabled(!entries.isEmpty());
        all.setChecked(!entries.isEmpty() && selected.size() == entries.size());
        delete.setEnabled(!selected.isEmpty());
        move.setEnabled(!selected.isEmpty());
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return entries.size(); }
        @Override public SavedFrames.Entry getItem(int position) { return entries.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            var entry = getItem(position);
            Row row = recycled == null ? new Row() : (Row) recycled.getTag();
            row.box.setOnCheckedChangeListener(null);
            row.box.setChecked(selected.contains(entry.path()));
            row.box.setContentDescription(entry.name() + AppText.get(R.string.saved_select_suffix));
            row.box.setOnCheckedChangeListener((button, checked) -> {
                if (page != Page.LIST) return;
                if (checked) selected.add(entry.path());
                else selected.remove(entry.path());
                updateSelection();
            });
            row.name.setText(rowText(entry));
            row.name.setOnClickListener(view -> open(entry));
            return row.layout;
        }
    }

    private final class Row {
        final LinearLayout layout = new LinearLayout(context);
        final CheckBox box = previewCheckBox();
        final TextView name = label("");
        Row() {
            layout.setGravity(Gravity.CENTER_VERTICAL);
            layout.setTag(this);
            layout.addView(box);
            name.setFocusable(true);
            layout.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    private CheckBox previewCheckBox() {
        CheckBox box = new CheckBox(context);
        var original = box.getButtonDrawable();
        var mark = context.getDrawable(R.drawable.saved_preview_checkbox);
        int width = original == null ? mark.getIntrinsicWidth() : original.getIntrinsicWidth();
        int height = original == null ? mark.getIntrinsicHeight() : original.getIntrinsicHeight();
        int side = Math.min(Math.min(width, height), mark.getIntrinsicWidth());
        int horizontal = width - side, vertical = height - side;
        int minHeight = box.getMinHeight();
        int minLines = box.getMinLines();
        box.setButtonTintList(null);
        // Preserve the original CompoundButton's intrinsic metrics and center the square within them.
        box.setButtonDrawable(new InsetDrawable(mark, horizontal / 2, vertical / 2,
                horizontal - horizontal / 2, vertical - vertical / 2) {
            @Override public int getIntrinsicWidth() { return width; }
            @Override public int getIntrinsicHeight() { return height; }
        });
        if (minLines >= 0) box.setMinLines(minLines);
        else if (box.getMinHeight() != minHeight) box.setMinHeight(minHeight);
        return box;
    }

    private String rowText(SavedFrames.Entry entry) {
        return localTime.withZone(ZoneId.systemDefault()).format(entry.time())
                + (entry.capturedTime() ? "" : AppText.get(R.string.saved_modified)) + "    " + entry.name() + "\n"
                + (entry.width() > 0 ? entry.width() + "×" + entry.height() + "    " + entry.bits() + "bit " : "")
                + (entry.raw() ? "RAW" : "PNG") + "    " + entry.bytes() + " B"
                + (entry.issue().isEmpty() ? "" : "    " + entry.issue());
    }

    private void open(SavedFrames.Entry entry) {
        if (page != Page.LIST) return;
        resetImage();
        long request = epoch;
        setPage(Page.LOADING);
        pageBody(entry.name(), AppText.get(R.string.saved_loading_image));
        log.addAsync("SAVED_OPEN file=" + entry.name());
        reading = worker.submit(() -> {
            try {
                var original = SavedFrames.read(entry);
                var prepared = new SavedStillRenderer(original);
                log.addAsync("SAVED_DECODE file=" + entry.name() + " dims=" + original.width() + "x" + original.height()
                        + " bits=" + original.bits() + " channels=" + original.channels() + " bayer=" + original.bayer()
                        + " originalBytes=" + original.pixels().length + " previewBytes="
                        + (original.width() * original.height() * original.channels()));
                ui.post(() -> {
                    if (!current(request)) return;
                    renderer = prepared;
                    layer.removeAllViews();
                    layer.addView(image, new FrameLayout.LayoutParams(-1, -1));
                    image.start(prepared.width, prepared.height);
                    setPage(Page.IMAGE);
                    image.post(this::render);
                });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                ui.post(() -> {
                    if (!current(request)) return;
                    log.addAsync("SAVED_OPEN_FAILED file=" + entry.name() + " reason=" + e);
                    showList(AppText.get(R.string.saved_open_failed) + entry.name());
                });
            }
        });
    }

    private void render() {
        if (page != Page.IMAGE || renderer == null) return;
        if (rendering) {
            renderPending = true;
            return;
        }
        ZoomViewport viewport = image.viewport();
        if (viewport == null) return;
        long request = epoch;
        SavedStillRenderer active = renderer;
        boolean inColor = color.getAsBoolean();
        PreviewGamma.Settings settings = tone.get();
        rendering = true;
        reading = worker.submit(() -> {
            try {
                Bitmap bitmap = active.render(viewport, inColor, settings);
                ui.post(() -> {
                    if (!current(request) || page != Page.IMAGE) {
                        bitmap.recycle();
                        return;
                    }
                    rendering = false;
                    if (renderPending) {
                        bitmap.recycle();
                        renderPending = false;
                        render();
                        return;
                    }
                    image.show(bitmap, viewport);
                    log.addAsync("SAVED_RENDER sourceRect=" + viewport.sourceRect() + " scale=" + viewport.scale()
                            + " argbBytes=" + bitmap.getByteCount());
                });
            } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError e) {
                ui.post(() -> {
                    if (!current(request)) return;
                    log.addAsync("SAVED_RENDER_FAILED " + e);
                    resetImage();
                    showList(AppText.get(R.string.saved_render_failed));
                });
            }
        });
    }

    private void confirm(boolean moving) {
        if (page != Page.LIST || selected.isEmpty()) return;
        List<SavedFrames.Entry> requested = List.copyOf(entries.stream().filter(e -> selected.contains(e.path()))
                .collect(java.util.stream.Collectors.toList()));
        String kind = moving ? "MOVE" : "DELETE";
        log.addAsync("SAVED_" + kind + "_REQUEST count=" + requested.size());
        setPage(Page.CONFIRM);
        var panel = pageBody(moving ? AppText.get(R.string.saved_move_title) : AppText.get(R.string.saved_delete_title),
                requested.size() + (moving ? AppText.get(R.string.saved_move_confirmation) : AppText.get(R.string.saved_delete_confirmation)));
        var names = new StringBuilder();
        for (var entry : requested) names.append(entry.name()).append('\n');
        var scroll = new ScrollView(context);
        scroll.addView(label(names.toString()));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        var actions = new LinearLayout(context);
        panel.addView(actions);
        actions.addView(button(AppText.get(R.string.cancel), () -> {
            if (page != Page.CONFIRM) return;
            log.addAsync("SAVED_" + kind + "_CANCEL count=" + requested.size());
            showList("");
        }));
        actions.addView(button(moving ? AppText.get(R.string.saved_move_button) : AppText.get(R.string.saved_delete_button), () -> operate(requested, moving, kind)));
    }

    private void operate(List<SavedFrames.Entry> requested, boolean moving, String kind) {
        if (page != Page.CONFIRM) return;
        setPage(Page.WORKING);
        log.addAsync("SAVED_" + kind + "_CONFIRM count=" + requested.size());
        pageBody(moving ? AppText.get(R.string.saved_moving) : AppText.get(R.string.saved_deleting), requested.size() + AppText.get(R.string.saved_files));
        var store = moving ? new GalleryStore(context.getApplicationContext().getContentResolver()) : null;
        worker.execute(() -> {
            var results = SavedFileOps.execute(requested, store, log::addAsync);
            ui.post(() -> {
                if (destroyed) return;
                selected.clear();
                long ok = results.stream().filter(r -> r.status() == SavedFileOps.Status.SUCCESS).count();
                var status = new StringBuilder(moving ? AppText.get(R.string.saved_move) : AppText.get(R.string.saved_delete)).append(AppText.get(R.string.saved_success)).append(ok)
                        .append(AppText.get(R.string.saved_incomplete)).append(results.size() - ok);
                for (var result : results) {
                    if (result.status() == SavedFileOps.Status.SUCCESS) continue;
                    status.append('\n').append(result.name()).append(" / ");
                    if (result.status() == SavedFileOps.Status.COPY_SOURCE_REMAINS) status.append(AppText.get(R.string.saved_source_retained));
                    else if (result.status() == SavedFileOps.Status.METADATA_CLEANUP_FAILED) status.append(AppText.get(R.string.saved_metadata_retained));
                    else status.append(AppText.get(R.string.saved_file_action_failed));
                }
                reload(status.toString());
            });
        });
    }

    private LinearLayout pageBody(String title, String message) {
        layer.removeAllViews();
        var panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        layer.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        panel.addView(label(title));
        if (!message.isEmpty()) {
            var summary = label(message);
            summary.setMaxLines(5);
            panel.addView(summary);
        }
        return panel;
    }

    private TextView label(String title) {
        TextView view = new TextView(context);
        view.setText(title);
        view.setTextColor(Color.WHITE);
        view.setPadding(16, 8, 16, 8);
        return view;
    }

    private Button button(String title, Runnable action) {
        Button view = new Button(context);
        view.setText(title);
        view.setOnClickListener(v -> action.run());
        return view;
    }
}
