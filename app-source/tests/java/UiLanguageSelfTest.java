package com.jun1wata.astrocameravr;

import java.util.Locale;

public final class UiLanguageSelfTest {
    public static void main(String[] args) {
        for (String tag : new String[]{"ja", "ja-JP", "ja-Latn-JP"}) {
            assert UiLanguage.forSystemTag(tag).equals(Locale.JAPANESE) : tag;
        }
        for (String tag : new String[]{"en", "en-US", "zh", "ko", "de", "fr", "es", "en-JP", "und", "", null}) {
            assert UiLanguage.forSystemTag(tag).equals(Locale.ENGLISH) : tag;
        }
        System.out.println("UiLanguageSelfTest PASS: primary language, Japanese and English fallback");
    }
}
