package com.duckhunt.original;

import android.os.Bundle;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;
import android.widget.Toast;
import org.libsdl.app.SDLActivity;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** SDL2 Android entry point for the statically recompiled original Duck Hunt. */
public final class DuckHuntActivity extends SDLActivity {
    private static final String TAG = "DuckHuntNative";
    private static final String ROM_ASSET = "Duck Hunt (World).nes";
    private static final long ROM_SIZE = 24592L;
    private String romPath;
    private String configPath;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        try {
            prepareWritableRuntimePaths();
            romPath = installRomFromAssets();
        } catch (IOException e) {
            Log.e(TAG, "Unable to prepare the original Duck Hunt runtime", e);
            Toast.makeText(this, "Não foi possível preparar os arquivos internos do Duck Hunt.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        super.onCreate(savedInstanceState);
    }

    /**
     * The desktop host normally stores config.ini and mods beside its executable.
     * Android's /proc/self/exe resolves to the system app_process binary, which is
     * read-only. Give NESRecomp app-private writable paths explicitly instead.
     */
    private void prepareWritableRuntimePaths() throws IOException {
        File runtimeRoot = new File(getFilesDir(), "nesrecomp");
        if (!runtimeRoot.isDirectory() && !runtimeRoot.mkdirs()) {
            throw new IOException("Could not create the app-private NESRecomp data folder.");
        }

        File diagnosticsRoot = new File(runtimeRoot, "diagnostics");
        if (!diagnosticsRoot.isDirectory() && !diagnosticsRoot.mkdirs()) {
            throw new IOException("Could not create the app-private diagnostics folder.");
        }

        configPath = new File(runtimeRoot, "config.ini").getAbsolutePath();
        try {
            // /proc/self/exe resolves to app_process on Android; its system
            // directory is read-only, so route native diagnostics to app data.
            Os.setenv("NESRECOMP_DIAGNOSTICS_DIR", diagnosticsRoot.getAbsolutePath(), true);
        } catch (ErrnoException e) {
            Log.w(TAG, "Could not configure native diagnostics directory", e);
        }
        Log.i(TAG, "Using app-private writable runtime and diagnostics paths.");
    }

    private String installRomFromAssets() throws IOException {
        File output = new File(getFilesDir(), ROM_ASSET);
        if (output.isFile() && output.length() == ROM_SIZE) return output.getAbsolutePath();

        File temporary = new File(getFilesDir(), ROM_ASSET + ".tmp");
        try (InputStream input = getAssets().open(ROM_ASSET);
             FileOutputStream stream = new FileOutputStream(temporary)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) stream.write(buffer, 0, count);
            stream.getFD().sync();
        }

        if (!temporary.isFile() || temporary.length() != ROM_SIZE) {
            temporary.delete();
            throw new IOException("The bundled Duck Hunt cartridge has an unexpected size.");
        }
        if (output.exists() && !output.delete()) {
            temporary.delete();
            throw new IOException("Could not replace the cached Duck Hunt cartridge.");
        }
        if (!temporary.renameTo(output)) {
            temporary.delete();
            throw new IOException("Could not install the Duck Hunt cartridge in private storage.");
        }
        return output.getAbsolutePath();
    }

    @Override
    protected String[] getArguments() {
        if (romPath == null || configPath == null) {
            return new String[0];
        }

        // String[] preserves paths as individual arguments, including spaces.
        return new String[] {
            romPath,
            "--config", configPath
        };
    }
}
