package com.duckhunt.original;

import android.os.Bundle;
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
    private String romPath;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        try {
            romPath = installRomFromAssets();
        } catch (IOException e) {
            Log.e(TAG, "Unable to prepare the original Duck Hunt cartridge", e);
            Toast.makeText(this, "Não foi possível preparar a ROM original do Duck Hunt.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        super.onCreate(savedInstanceState);
    }

    private String installRomFromAssets() throws IOException {
        File output = new File(getFilesDir(), ROM_ASSET);
        if (output.isFile() && output.length() == 24592L) return output.getAbsolutePath();
        File temporary = new File(getFilesDir(), ROM_ASSET + ".tmp");
        try (InputStream input = getAssets().open(ROM_ASSET);
             FileOutputStream stream = new FileOutputStream(temporary)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) stream.write(buffer, 0, count);
            stream.getFD().sync();
        }
        if (!temporary.isFile() || temporary.length() != 24592L) {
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
        return romPath == null ? new String[0] : new String[] { romPath };
    }
}
