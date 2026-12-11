package com.jun1wata.astrocameravr;

import java.util.ArrayList;
import java.util.List;

public final class RoiChoicesSelfTest {
    public static void main(String[] args) {
        var area = new FrameFormat.Rect(0, 0, 3856, 2180);
        var full = RoiChoices.rank(RoiChoices.candidates(area, 3856, 2180), area).shown();
        int[][] sizes = {{3856,2180,0,0,8406080},{2892,2180,482,0,6304560},
                {2180,2180,838,0,4752400},{1920,1080,968,550,2073600},
                {1280,720,1288,730,921600},{640,480,1608,850,307200}};
        assert full.size() == sizes.length;
        for (int i = 0; i < sizes.length; i++) {
            var option = full.get(i);
            int[] row = sizes[i];
            assert option.size().equals(new RoiChoices.Size(row[0], row[1]));
            assert option.x() == row[2] && option.y() == row[3] && option.payload() == row[4];
            assert BayerDetection.toOutput(BayerDetection.Pattern.RGGB, BayerDetection.Basis.SENSOR,
                    option.x(), option.y(), row[0], row[1], false, false) == BayerDetection.Pattern.RGGB;
        }
        assert full.get(1).size().equals(RoiChoices.DEFAULT);
        var smallArea = new FrameFormat.Rect(7, 13, 1931, 1089);
        var small = RoiChoices.rank(RoiChoices.candidates(smallArea, 2100, 1200), smallArea).shown();
        assert small.get(0).size().equals(new RoiChoices.Size(1930, 1088));
        assert small.get(0).x() == 8 && small.get(0).y() == 14;
        assert small.get(1).size().equals(new RoiChoices.Size(1920, 1080));
        assert small.get(2).size().equals(new RoiChoices.Size(1088, 1088));
        assert small.stream().noneMatch(o -> o.size().equals(RoiChoices.DEFAULT));
        assert small.stream().allMatch(o -> o.x() % 2 == 0 && o.y() % 2 == 0
                && o.x() >= 7 && o.y() >= 13 && o.x() + o.size().width() <= 1938
                && o.y() + o.size().height() <= 1102);
        var duplicateArea = new FrameFormat.Rect(0, 0, 1280, 720);
        var duplicates = RoiChoices.rank(RoiChoices.candidates(duplicateArea, 1280, 720), duplicateArea);
        assert duplicates.shown().size() == 3 && duplicates.duplicates() == 1;
        assert RoiChoices.candidates(null, 200, 200).isEmpty();
        assert RoiChoices.candidates(new FrameFormat.Rect(-1, 0, 10, 10), 200, 200).isEmpty();
        assert RoiChoices.candidates(new FrameFormat.Rect(Integer.MAX_VALUE, 1, 9, 10), Integer.MAX_VALUE, 10).isEmpty();
        assert RoiChoices.candidates(new FrameFormat.Rect(0, 0, 7000, 3000), 7000, 3000)
                .stream().noneMatch(o -> o.payload() > FrameFormat.MAX_PIXELS);

        assert RoiChoices.canSelect(false, false, false, true); // successfully connected and stopped
        assert !RoiChoices.canSelect(true, false, false, true); // live
        assert !RoiChoices.canSelect(false, false, true, true); // pending transition
        assert !RoiChoices.canSelect(false, true, false, true); // saving
        assert !RoiChoices.canSelect(false, false, false, false); // SDK not known idle
        assert RoiChoices.BUTTON_COUNT == 10;
        assert RoiChoices.initial(full, RoiChoices.DEFAULT).equals(RoiChoices.DEFAULT);
        assert RoiChoices.initial(small, RoiChoices.DEFAULT).equals(small.get(0).size());
        assert RoiChoices.initial(List.of(), RoiChoices.DEFAULT) == null;
        for (int i = 0; i < RoiChoices.BUTTON_COUNT; i++) {
            assert RoiChoices.buttonSize(i, List.of()) == null;
            var candidate = RoiChoices.buttonSize(i, full);
            assert RoiChoices.buttonText(candidate).equals(i < full.size() ? sizes[i][0] + "\n" + sizes[i][1] : "");
            assert RoiChoices.DEFAULT.equals(candidate) == (i == 1);
            assert !RoiChoices.buttonEnabled(i, List.of(), true);
            assert RoiChoices.buttonEnabled(i, full, true) == (i < full.size());
            assert !RoiChoices.buttonEnabled(i, full, false);
        }
        var requested = full.get(3).size();
        int selected = 0;
        for (int i = 0; i < RoiChoices.BUTTON_COUNT; i++) {
            var size = RoiChoices.buttonSize(i, full);
            if (requested.equals(size)) selected++;
            var dynamic = RoiChoices.buttonSize(i, small);
            assert i < small.size() ? dynamic.equals(small.get(i).size()) : dynamic == null;
            assert RoiChoices.buttonEnabled(i, small, true) == (i < small.size());
        }
        assert selected == 1;
        assert RoiChoices.buttonText(null).isEmpty();
        for (int count : new int[]{0, 1, 3, 6, 9, 10, 11, 20}) {
            var candidates = new ArrayList<RoiChoices.Option>();
            for (int i = 0; i < count; i++) candidates.add(option(100 + i * 2, 100));
            var ranked = RoiChoices.rank(candidates, area);
            assert ranked.shown().size() == Math.min(count, 10);
            assert ranked.omitted().size() == Math.max(0, count - 10);
            for (int slot = 0; slot < RoiChoices.BUTTON_COUNT; slot++) {
                var size = RoiChoices.buttonSize(slot, ranked.shown());
                assert slot >= count ? size == null : size.width() == 100 + (count - slot - 1) * 2;
                assert RoiChoices.buttonEnabled(slot, ranked.shown(), true) == (slot < count);
            }
        }
        var invalid = RoiChoices.rank(List.of(option(0, 40), option(3858, 100), option(999_999_998, 999_999_998),
                option(100, 200), option(100, 200), option(200, 100), option(99, 40)), area);
        assert invalid.inputCount() == 7 && invalid.duplicates() == 1;
        assert invalid.shown().equals(List.of(option(200, 100), option(100, 200)));
        for (int rowWidth : new int[]{534, 533, 535, 390}) {
            int width = RoiChoices.buttonWidth(rowWidth);
            int end = 0;
            for (int i = 0; i < RoiChoices.BUTTON_COUNT; i++) {
                int left = RoiChoices.buttonLeft(rowWidth, i);
                assert left >= end && left + width <= rowWidth;
                if (i > 0) assert left == end;
                end = left + width;
            }
            assert rowWidth - end < RoiChoices.BUTTON_COUNT;
        }
        assert RoiChoices.buttonWidth(534) == 53;

        assert RoiChoices.fit(2892, 2180, 1446, 1090).equals(new RoiChoices.Size(1446, 1090));
        assert RoiChoices.fit(3856, 2180, 1446, 1090).equals(new RoiChoices.Size(1446, 817));
        assert RoiChoices.fit(2180, 2180, 1446, 1090).equals(new RoiChoices.Size(1090, 1090));
        var fit = RoiChoices.fit(640, 480, 1446, 1090);
        assert fit.equals(new RoiChoices.Size(1446, 1084));
        var viewport = ZoomViewport.centered(0.5, 320, 240, 640, 480, 320, 240);
        var picture = new ZoomCenter.Picture(0, 3, fit.width(), 3 + fit.height(), viewport);
        assert picture.pick(723, 545).equals(new ZoomCenter.RawPoint(320, 240));
        assert picture.pick(723, 1) == null;
        System.out.println("RoiChoicesSelfTest PASS: 0/1/3/6/9/10/11/20 candidates, area/ranking/duplicates, blank slots, gating, origins and Fit");
    }

    private static RoiChoices.Option option(int width, int height) {
        return new RoiChoices.Option(new RoiChoices.Size(width, height), 0, 0, "");
    }
}

