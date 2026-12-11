package com.jun1wata.astrocameravr;

import android.app.Application;
import android.app.LocaleManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;

/** Resolves the two UI languages from the primary system locale in every process. */
public final class AppText extends Application {
    private static AppText application;
    private static volatile Resources text;

    @Override public void onCreate() {
        super.onCreate();
        application = this;
        refresh();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        refresh();
    }

    private static void refresh() {
        String tag = null;
        try {
            LocaleList locales = Resources.getSystem().getConfiguration().getLocales();
            if (Build.VERSION.SDK_INT >= 33) {
                LocaleManager manager = application.getSystemService(LocaleManager.class);
                if (manager != null) locales = manager.getSystemLocales();
            }
            if (!locales.isEmpty()) tag = locales.get(0).toLanguageTag();
        } catch (RuntimeException ignored) {
            // English is the fallback when system language retrieval fails.
        }
        Configuration configuration = new Configuration(application.getResources().getConfiguration());
        configuration.setLocales(new LocaleList(UiLanguage.forSystemTag(tag)));
        text = application.createConfigurationContext(configuration).getResources();
    }

    static String get(int id, Object... args) {
        return args.length == 0 ? text.getString(id) : text.getString(id, args);
    }

    static String quantity(int id, int count) {
        return text.getQuantityString(id, count, count);
    }

    static String[] array(int id) {
        return text.getStringArray(id);
    }
}
