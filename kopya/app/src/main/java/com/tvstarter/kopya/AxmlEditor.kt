package com.tvstarter.kopya

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * İkili (binary) AndroidManifest.xml düzenleyici. Yalnızca gerekli işi yapar:
 * metin öznitelik değerlerini değiştirir, dizge havuzunun sonuna yeni dizgeler ekler.
 * Düğüm (element) parçaları aynı boyutta kalır, bu yüzden başka bir yeri bozmaz.
 * Android'e bağımlı değildir (JVM'de test edilebilir).
 */
class AxmlEditor(private val data: ByteArray) {

    companion object {
        private const val RES_XML_TYPE = 0x0003
        private const val RES_STRING_POOL_TYPE = 0x0001
        private const val RES_XML_START_ELEMENT_TYPE = 0x0102
        private const val FLAG_UTF8 = 0x100

        const val TYPE_STRING = 0x03
        const val TYPE_BOOLEAN = 0x12
    }

    /** Tek bir öznitelik kaydı (düzenleme için konumuyla birlikte). */
    class Attr(
        val element: String,
        val name: String,
        /** Metin değeri; metin türünde değilse null. */
        val value: String?,
        internal val offset: Int,
        val dataType: Int,
    )

    private val buf: ByteBuffer = ByteBuffer.wrap(data.copyOf()).order(ByteOrder.LITTLE_ENDIAN)

    private var poolOffset = -1
    private var poolHeaderSize = 0
    private var poolSize = 0
    private var stringCount = 0
    private var styleCount = 0
    private var poolFlags = 0
    private var stringsStart = 0
    private var utf8 = false

    private val strings = ArrayList<String>()
    private val added = ArrayList<String>()
    private val addedIndex = HashMap<String, Int>()

    init {
        require(buf.getShort(0).toInt() and 0xFFFF == RES_XML_TYPE) { "İkili XML değil" }
        var pos = buf.getShort(2).toInt() and 0xFFFF
        val total = buf.getInt(4)
        while (pos < total) {
            val type = buf.getShort(pos).toInt() and 0xFFFF
            val size = buf.getInt(pos + 4)
            if (type == RES_STRING_POOL_TYPE) {
                parsePool(pos)
                break
            }
            pos += size
        }
        require(poolOffset >= 0) { "Dizge havuzu bulunamadı" }
    }

    private fun parsePool(off: Int) {
        poolOffset = off
        poolHeaderSize = buf.getShort(off + 2).toInt() and 0xFFFF
        poolSize = buf.getInt(off + 4)
        stringCount = buf.getInt(off + 8)
        styleCount = buf.getInt(off + 12)
        poolFlags = buf.getInt(off + 16)
        stringsStart = buf.getInt(off + 20)
        utf8 = poolFlags and FLAG_UTF8 != 0
        require(styleCount == 0) { "Stilli dizge havuzu desteklenmiyor" }
        for (i in 0 until stringCount) {
            val rel = buf.getInt(off + poolHeaderSize + i * 4)
            strings.add(readString(off + stringsStart + rel))
        }
    }

    private fun readString(p0: Int): String {
        var p = p0
        return if (utf8) {
            // karakter sayısı, bayt sayısı (her biri 1 ya da 2 bayt)
            var l = buf.get(p++).toInt() and 0xFF
            if (l and 0x80 != 0) {
                l = ((l and 0x7F) shl 8) or (buf.get(p++).toInt() and 0xFF)
            }
            var bl = buf.get(p++).toInt() and 0xFF
            if (bl and 0x80 != 0) {
                bl = ((bl and 0x7F) shl 8) or (buf.get(p++).toInt() and 0xFF)
            }
            val bytes = ByteArray(bl)
            for (i in 0 until bl) bytes[i] = buf.get(p + i)
            String(bytes, StandardCharsets.UTF_8)
        } else {
            var l = buf.getShort(p).toInt() and 0xFFFF
            p += 2
            if (l and 0x8000 != 0) {
                l = ((l and 0x7FFF) shl 16) or (buf.getShort(p).toInt() and 0xFFFF)
                p += 2
            }
            val sb = StringBuilder(l)
            for (i in 0 until l) sb.append((buf.getShort(p + i * 2).toInt() and 0xFFFF).toChar())
            sb.toString()
        }
    }

    private fun encodeString(s: String): ByteArray {
        val out = ByteArrayOutputStream()
        if (utf8) {
            val b = s.toByteArray(StandardCharsets.UTF_8)
            fun len(n: Int) {
                if (n > 0x7F) {
                    out.write((n shr 8) or 0x80)
                    out.write(n and 0xFF)
                } else {
                    out.write(n)
                }
            }
            len(s.length)
            len(b.size)
            out.write(b)
            out.write(0)
        } else {
            if (s.length > 0x7FFF) {
                val hi = (s.length shr 16) or 0x8000
                out.write(hi and 0xFF); out.write((hi shr 8) and 0xFF)
                out.write(s.length and 0xFF); out.write((s.length shr 8) and 0xFF)
            } else {
                out.write(s.length and 0xFF); out.write((s.length shr 8) and 0xFF)
            }
            for (c in s) {
                out.write(c.code and 0xFF); out.write((c.code shr 8) and 0xFF)
            }
            out.write(0); out.write(0)
        }
        return out.toByteArray()
    }

    private fun str(i: Int): String? =
        if (i < 0) null else if (i < strings.size) strings[i] else added.getOrNull(i - strings.size)

    /** Tüm öznitelikleri belge sırasıyla döndürür. */
    fun attributes(): List<Attr> {
        val result = ArrayList<Attr>()
        var pos = buf.getShort(2).toInt() and 0xFFFF
        val total = buf.getInt(4)
        while (pos < total) {
            val type = buf.getShort(pos).toInt() and 0xFFFF
            val size = buf.getInt(pos + 4)
            if (type == RES_XML_START_ELEMENT_TYPE) {
                val elementName = str(buf.getInt(pos + 20)) ?: ""
                val attrStart = buf.getShort(pos + 24).toInt() and 0xFFFF
                val attrSize = buf.getShort(pos + 26).toInt() and 0xFFFF
                val attrCount = buf.getShort(pos + 28).toInt() and 0xFFFF
                for (i in 0 until attrCount) {
                    val a = pos + 16 + attrStart + i * attrSize
                    val name = str(buf.getInt(a + 4)) ?: ""
                    val raw = buf.getInt(a + 8)
                    val dt = buf.get(a + 15).toInt() and 0xFF
                    val value = if (dt == TYPE_STRING) str(buf.getInt(a + 16)) else null
                    result.add(Attr(elementName, name, value, a, dt))
                }
            }
            pos += size
        }
        return result
    }

    private fun addString(s: String): Int {
        addedIndex[s]?.let { return it }
        val idx = strings.size + added.size
        added.add(s)
        addedIndex[s] = idx
        return idx
    }

    fun setString(attr: Attr, value: String) {
        val idx = addString(value)
        buf.putInt(attr.offset + 8, idx)          // rawValue
        buf.put(attr.offset + 15, TYPE_STRING.toByte())
        buf.putInt(attr.offset + 16, idx)         // data
    }

    fun setBoolean(attr: Attr, value: Boolean) {
        buf.putInt(attr.offset + 8, -1)
        buf.put(attr.offset + 15, TYPE_BOOLEAN.toByte())
        buf.putInt(attr.offset + 16, if (value) -1 else 0)
    }

    /** Düzenlenmiş ikili XML'i üretir (yeni dizgeler havuzun sonuna eklenir). */
    fun toByteArray(): ByteArray {
        val src = buf.array()
        if (added.isEmpty()) return src.copyOf()

        // Özgün dizge verisi: stringsStart'tan havuz sonuna kadar
        val dataBegin = poolOffset + stringsStart
        val dataEnd = poolOffset + poolSize
        val origData = src.copyOfRange(dataBegin, dataEnd)

        val newOffsets = IntArray(added.size)
        val extra = ByteArrayOutputStream()
        for ((i, s) in added.withIndex()) {
            newOffsets[i] = origData.size + extra.size()
            extra.write(encodeString(s))
        }
        while (extra.size() % 4 != 0) extra.write(0)

        val totalCount = stringCount + added.size
        val newStringsStart = poolHeaderSize + totalCount * 4
        val newPoolSize = newStringsStart + origData.size + extra.size()

        val pool = ByteBuffer.allocate(newPoolSize).order(ByteOrder.LITTLE_ENDIAN)
        // başlık: özgün başlığı kopyala, sonra alanları güncelle
        pool.put(src, poolOffset, poolHeaderSize)
        pool.putInt(4, newPoolSize)
        pool.putInt(8, totalCount)
        pool.putInt(20, newStringsStart)
        // Android 7'de ByteBuffer.position(int) kovaryant sürümü yok; Buffer üzerinden çağır
        (pool as java.nio.Buffer).position(poolHeaderSize)
        for (i in 0 until stringCount) pool.putInt(buf.getInt(poolOffset + poolHeaderSize + i * 4))
        for (o in newOffsets) pool.putInt(o)
        pool.put(origData)
        pool.put(extra.toByteArray())

        val out = ByteArrayOutputStream()
        out.write(src, 0, poolOffset)
        out.write(pool.array())
        val after = poolOffset + poolSize
        out.write(src, after, src.size - after)
        val result = out.toByteArray()
        ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).putInt(4, result.size)
        return result
    }
}
