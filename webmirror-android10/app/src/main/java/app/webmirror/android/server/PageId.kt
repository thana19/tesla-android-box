package app.webmirror.android.server

import android.content.res.AssetManager
import android.util.Log
import java.io.IOException
import java.security.MessageDigest

/**
 * Identifies the web page files of this build (`hello.page`). A page that stayed open in the car while the app was
 * updated sees another id when it reconnects and reloads itself. The content is hashed instead of using the version
 * name, so test builds with the same version count too and an update that leaves the page alone does not reload it.
 */
object PageId {
    private const val TAG = "WebMirror"

    /** The id of assets/web, or "" when it cannot be read (the page then never reloads by itself). */
    fun of(assets: AssetManager): String = try {
        of(assets.list("web").orEmpty().associateWith { name -> assets.open("web/$name").use { it.readBytes() } })
    } catch (e: IOException) {
        Log.w(TAG, "page id: cannot read the page files", e)
        ""
    }

    fun of(files: Map<String, ByteArray>): String {
        val md = MessageDigest.getInstance("SHA-256")
        for ((name, bytes) in files.toSortedMap()) {
            md.update("$name:${bytes.size}:".toByteArray())
            md.update(bytes)
        }
        return md.digest().take(6).joinToString("") { "%02x".format(it) }
    }
}
