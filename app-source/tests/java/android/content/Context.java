package android.content;

import java.io.File;

/** Minimal file destination for host tests, separate from the Android source set. */
public abstract class Context {
    public abstract File getFilesDir();
}
