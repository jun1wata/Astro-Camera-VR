package com.jun1wata.astrocameravr;

import android.content.Context;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class Stage3Log {
    private static final long MAX_BYTES = 512 * 1024;
    private final File file;
    private final File previous;
    private final String role;
    private final ThreadPoolExecutor deferred = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(128), task -> new Thread(task, "QHY-Input-Log"),
            new ThreadPoolExecutor.DiscardOldestPolicy());
    private boolean reportedError;

    Stage3Log(Context context, String role) {
        this.role = role;
        file = new File(context.getFilesDir(), "stage3-" + role + ".log");
        previous = new File(context.getFilesDir(), "stage3-" + role + ".1.log");
    }

    void addAsync(String text) {
        deferred.execute(() -> add(text));
    }

    synchronized void add(String text) {
        String line = Instant.now() + " uptimeMs=" + SystemClock.elapsedRealtime()
                + " pid=" + Process.myPid() + " " + text;
        Log.i("QHYStage3", role + " " + text);
        byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
        try {
            if (file.length() + bytes.length > MAX_BYTES) {
                if ((previous.exists() && !previous.delete()) || !file.renameTo(previous)) {
                    throw new IOException("cannot rotate " + file.getName());
                }
            }
            try (FileOutputStream out = new FileOutputStream(file, true)) {
                out.write(bytes);
            }
        } catch (IOException e) {
            if (!reportedError) Log.w("QHYStage3", "diagnostic file unavailable", e);
            reportedError = true;
        }
    }
}
