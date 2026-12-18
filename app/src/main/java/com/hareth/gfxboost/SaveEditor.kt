package com.hareth.gfxboost

/**
 * يقرأ ويعدّل خاصية FPSLevel داخل ملف Active.sav (صيغة حفظ Unreal Engine 4).
 * شكل الخاصية: FString اسم ← FString نوع ("IntProperty") ← int64 حجم ← بايت ← int32 القيمة.
 */
object SaveEditor {

    val PACKAGES = linkedMapOf(
        "com.tencent.ig" to "ببجي العالمية",
        "com.pubg.imobile" to "BGMI الهندية",
        "com.pubg.krmobile" to "ببجي الكورية",
        "com.vng.pubgmobile" to "ببجي الفيتنامية",
        "com.rekoo.pubgm" to "ببجي التايوانية"
    )

    /** رقم المستوى بالملف ← اسمه باللعبة. */
    val LEVELS = linkedMapOf(
        1 to "منخفض (20)",
        2 to "متوسط (25)",
        3 to "عالي (30)",
        4 to "فائق (40)",
        5 to "متطرف (60)",
        6 to "متطرف+ (90)",
        7 to "فائق المتطرف (120)"
    )

    fun dir(pkg: String) =
        "/storage/emulated/0/Android/data/$pkg/files/UE4Game/ShadowTrackerExtra/ShadowTrackerExtra/Saved/SaveGames"

    fun savePath(pkg: String) = "${dir(pkg)}/Active.sav"
    fun backupPath(pkg: String) = "${dir(pkg)}/Active.sav.gfxbak"

    private val KEY = "FPSLevel\u0000".toByteArray(Charsets.US_ASCII)

    /** مواقع قيمة FPSLevel داخل الملف. */
    fun findOffsets(data: ByteArray): List<Int> {
        val res = mutableListOf<Int>()
        var i = indexOf(data, KEY, 0)
        while (i >= 0) {
            if (i >= 4 && readInt(data, i - 4) == KEY.size) {
                var p = i + KEY.size
                if (p + 4 <= data.size) {
                    val tLen = readInt(data, p); p += 4
                    if (tLen in 2..64 && p + tLen <= data.size) {
                        val type = String(data, p, tLen - 1, Charsets.US_ASCII); p += tLen
                        if (type == "IntProperty") {
                            p += 8 + 1 // int64 size + بايت GUID
                            if (p + 4 <= data.size) res += p
                        }
                    }
                }
            }
            i = indexOf(data, KEY, i + 1)
        }
        return res
    }

    fun readLevel(data: ByteArray): Int? = findOffsets(data).firstOrNull()?.let { readInt(data, it) }

    /** يرجّع نسخة معدّلة، أو null إذا ما لكى الخاصية. */
    fun setLevel(data: ByteArray, level: Int): ByteArray? {
        val offs = findOffsets(data)
        if (offs.isEmpty()) return null
        val out = data.copyOf()
        for (o in offs) writeInt(out, o, level)
        return out
    }

    private fun readInt(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun writeInt(b: ByteArray, o: Int, v: Int) {
        b[o] = v.toByte(); b[o + 1] = (v shr 8).toByte()
        b[o + 2] = (v shr 16).toByte(); b[o + 3] = (v shr 24).toByte()
    }

    private fun indexOf(data: ByteArray, pat: ByteArray, from: Int): Int {
        outer@ for (i in from..data.size - pat.size) {
            for (j in pat.indices) if (data[i + j] != pat[j]) continue@outer
            return i
        }
        return -1
    }
}
