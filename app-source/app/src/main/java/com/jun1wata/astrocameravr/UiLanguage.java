package com.jun1wata.astrocameravr;

import java.util.Locale;

final class UiLanguage {
    static Locale forSystemTag(String tag) {
        return tag != null && "ja".equals(Locale.forLanguageTag(tag).getLanguage())
                ? Locale.JAPANESE : Locale.ENGLISH;
    }

    private UiLanguage() {}
}
