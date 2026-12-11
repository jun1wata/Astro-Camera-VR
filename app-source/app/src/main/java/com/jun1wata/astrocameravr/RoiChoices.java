package com.jun1wata.astrocameravr;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

final class RoiChoices {
    record Size(int width, int height) {
        String text() { return width + " × " + height; }
    }

    record Option(Size size, int x, int y, String suffix) {
        String title() { return size.text() + suffix; }
        long payload() { return (long) size.width() * size.height(); }
    }

    static final Size DEFAULT = new Size(2892, 2180);
    private static final Size[] STANDARD = {new Size(1920, 1080), new Size(1280, 720), new Size(640, 480)};
    static final int BUTTON_COUNT = 10;
    private static final int ALIGN = 2; // Stage 2.2.1 verified-model policy, not a probed SDK minimum.

    record Ranking(int inputCount, int duplicates, List<Option> ordered) {
        List<Option> shown() { return ordered.subList(0, Math.min(BUTTON_COUNT, ordered.size())); }
        List<Option> omitted() { return ordered.subList(shown().size(), ordered.size()); }
    }

    static List<Option> candidates(FrameFormat.Rect area, int sensorWidth, int sensorHeight) {
        return candidates(area, sensorWidth, sensorHeight, true);
    }

    static List<Option> candidates(FrameFormat.Rect area, int sensorWidth, int sensorHeight, boolean baseline) {
        if (area == null || area.x() < 0 || area.y() < 0 || area.width() < ALIGN || area.height() < ALIGN
                || (long) area.x() + area.width() > sensorWidth || (long) area.y() + area.height() > sensorHeight) {
            return List.of();
        }
        int startX = (int) (((long) area.x() + ALIGN - 1) / ALIGN * ALIGN);
        int startY = (int) (((long) area.y() + ALIGN - 1) / ALIGN * ALIGN);
        int maxW = (area.x() + area.width() - startX) / ALIGN * ALIGN;
        int maxH = (area.y() + area.height() - startY) / ALIGN * ALIGN;
        var result = new ArrayList<Option>();
        add(result, new Size(maxW, maxH), startX, startY, area, "（全画面）");
        if (baseline) add(result, DEFAULT, startX, startY, area, "（既定）");
        else if ((long) maxW * maxH > FrameFormat.MAX_PIXELS) {
            int width = Math.min(maxW, FrameFormat.MAX_PIXELS / ALIGN);
            int height = Math.min(maxH, FrameFormat.MAX_PIXELS / width / ALIGN * ALIGN);
            add(result, new Size(width, height), startX, startY, area, "（中央・上限内）");
        }
        int square = Math.min(maxW, maxH);
        add(result, new Size(square, square), startX, startY, area, "（正方形）");
        for (Size size : STANDARD) add(result, size, startX, startY, area, "");
        return List.copyOf(result);
    }

    private static void add(List<Option> options, Size size, int startX, int startY, FrameFormat.Rect area, String suffix) {
        long endX = (long) area.x() + area.width(), endY = (long) area.y() + area.height();
        if (size.width() < ALIGN || size.height() < ALIGN || size.width() % ALIGN != 0 || size.height() % ALIGN != 0
                || size.width() > endX - startX || size.height() > endY - startY
                || (long) size.width() * size.height() > FrameFormat.MAX_PIXELS) return;
        int x = (int) (startX + ((endX - startX - size.width()) / 2 / ALIGN * ALIGN));
        int y = (int) (startY + ((endY - startY - size.height()) / 2 / ALIGN * ALIGN));
        options.add(new Option(size, x, y, suffix));
    }

    static boolean canSelect(boolean live, boolean saving, boolean connecting, boolean healthyIdle) {
        return !live && !saving && !connecting && healthyIdle;
    }

    static Ranking rank(List<Option> candidates, FrameFormat.Rect area) {
        var seen = new HashSet<Size>();
        var valid = new ArrayList<Option>();
        int duplicates = 0;
        for (Option option : candidates) {
            Size size = option.size();
            if (area == null || size.width() <= 0 || size.height() <= 0 || option.payload() > FrameFormat.MAX_PIXELS
                    || size.width() % ALIGN != 0 || size.height() % ALIGN != 0
                    || option.x() % ALIGN != 0 || option.y() % ALIGN != 0 || option.x() < area.x() || option.y() < area.y()
                    || (long) option.x() + size.width() > (long) area.x() + area.width()
                    || (long) option.y() + size.height() > (long) area.y() + area.height()) continue;
            if (seen.add(size)) valid.add(option);
            else duplicates++;
        }
        valid.sort(Comparator.comparingLong(Option::payload).thenComparingInt(option -> option.size().width())
                .thenComparingInt(option -> option.size().height()).reversed());
        return new Ranking(candidates.size(), duplicates, List.copyOf(valid));
    }

    static Size initial(List<Option> options, Size preferred) {
        if (options.stream().anyMatch(option -> option.size().equals(preferred))) return preferred;
        return options.isEmpty() ? null : options.get(0).size();
    }

    static Size buttonSize(int index, List<Option> options) {
        return index < options.size() ? options.get(index).size() : null;
    }

    static String buttonText(Size size) { return size == null ? "" : size.width() + "\n" + size.height(); }

    static boolean buttonEnabled(int index, List<Option> options, boolean selectable) {
        return selectable && index < options.size();
    }

    static int buttonWidth(int rowWidth) { return rowWidth / BUTTON_COUNT; }

    static int buttonLeft(int rowWidth, int index) {
        int width = buttonWidth(rowWidth);
        return (rowWidth - width * BUTTON_COUNT) / 2 + index * width;
    }

    static Size fit(int rawWidth, int rawHeight, int viewWidth, int viewHeight) {
        if ((long) viewWidth * rawHeight <= (long) viewHeight * rawWidth) {
            return new Size(viewWidth, Math.max(1, (int) ((long) viewWidth * rawHeight / rawWidth)));
        }
        return new Size(Math.max(1, (int) ((long) viewHeight * rawWidth / rawHeight)), viewHeight);
    }
}

