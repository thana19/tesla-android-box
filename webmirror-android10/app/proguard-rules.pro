# Readable crash stack traces (mapping.txt is written to app/build/outputs/mapping/<variant>/).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Hotspot callback (box/TetherCallback): the system calls these by name, and its superclass is a hidden system
# class that is on no classpath R8 sees (compile-only stub in :hidden-stubs).
-keep class app.webmirror.android.box.TetherCallback extends android.net.ConnectivityManager$OnStartTetheringCallback {
    public <init>(...);
    public void onTetheringStarted();
    public void onTetheringFailed();
}
-dontwarn android.net.ConnectivityManager$OnStartTetheringCallback
