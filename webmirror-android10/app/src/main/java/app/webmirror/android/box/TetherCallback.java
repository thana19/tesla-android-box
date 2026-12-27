package app.webmirror.android.box;

import java.util.function.Consumer;

/**
 * Result of startTethering: true = started. In Java because the hidden superclass has a '$' in its binary name
 * (see :hidden-stubs). Kept by name in proguard-rules.pro.
 */
public final class TetherCallback extends android.net.ConnectivityManager$OnStartTetheringCallback {
    private final Consumer<Boolean> onResult;

    public TetherCallback(Consumer<Boolean> onResult) {
        this.onResult = onResult;
    }

    @Override
    public void onTetheringStarted() {
        onResult.accept(true);
    }

    @Override
    public void onTetheringFailed() {
        onResult.accept(false);
    }
}
