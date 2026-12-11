package com.jun1wata.astrocameravr;

public final class CaptureMemoryBudgetSelfTest {
    private static final long GIB = 1024L * 1024 * 1024;

    public static void main(String[] args) {
        for (int megapixels : new int[]{2, 6, 8, 12, 20, 26, 47, 62, 100}) {
            int width = megapixels * 100;
            int height = 10_000;
            for (int bits : new int[]{8, 16}) {
                long bytes = (long) width * height * (bits / 8);
                var mono = CaptureMemoryBudget.assess(width, height, bits, 1, bytes, false,
                        640, 480, 0, 4 * GIB, 0, false);
                var color = CaptureMemoryBudget.assess(width, height, bits, 1, bytes, true,
                        640, 480, 0, 4 * GIB, 0, false);
                assert mono.payload() == bytes;
                assert color.peak() - mono.peak() == (long) width * height * 3;
                if (megapixels > 12) assert "unverified_large_format".equals(color.result());
            }
        }
        var roi = CaptureMemoryBudget.assess(640, 480, 8, 1, 80_000_000, false, 320, 240, 0, GIB, 0, false);
        assert !roi.allowed() && "unverified_large_format".equals(roi.result());
        assert !CaptureMemoryBudget.assess(640, 480, 8, 1, 307_200, false, 320, 240, 0, GIB, 0, true).allowed();
        assert CaptureMemoryBudget.assess(640, 480, 8, 1, 307_200, false, 320, 240, 0, GIB, 0, false).allowed();
        assert !CaptureMemoryBudget.assess(640, 480, 8, 1, 7, false, 320, 240, 0, GIB, 0, false).allowed();
        assert "arithmetic_overflow".equals(CaptureMemoryBudget.assess(Integer.MAX_VALUE, Integer.MAX_VALUE,
                16, 3, Long.MAX_VALUE, true, 1, 1, 0, GIB, 0, false).result());
        System.out.println("Capture budget 2–100MP, depth, SDK buffer, pressure and overflow PASS");
    }
}
