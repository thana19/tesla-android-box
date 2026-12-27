package app.webmirror.android.box

/** Why and when (wall clock) a box session stopped by itself, for the launcher's start page. */
data class StopNote(val atMs: Long, val reason: Reason, val limitSeconds: Int) {

    enum class Reason { POWER_LOST, NO_VIEWER, HOTSPOT_LOST }

    /** [time] is [atMs] as the phone shows it. Pure. */
    fun text(time: String): String {
        val limit = if (limitSeconds >= 60 && limitSeconds % 60 == 0) "${limitSeconds / 60} นาที" else "$limitSeconds วินาที"
        val why = when (reason) {
            Reason.POWER_LOST -> "ไฟชาร์จหายเกิน $limit"
            Reason.NO_VIEWER -> "ไม่มีจอรถเชื่อมต่อเกิน $limit"
            Reason.HOTSPOT_LOST -> "hotspot ดับ"
        }
        return "หยุดเอง $time $why"
    }

    fun encode() = "$atMs|${reason.name}|$limitSeconds"

    companion object {
        fun decode(data: String?): StopNote? {
            val f = data?.split('|') ?: return null
            if (f.size != 3) return null
            val reason = Reason.entries.firstOrNull { it.name == f[1] } ?: return null
            return StopNote(f[0].toLongOrNull() ?: return null, reason, f[2].toIntOrNull() ?: return null)
        }
    }
}
