package app.streamme.core

/** values by a number that stands for a name: far smaller than a map of names */
internal class Numbered<V : Any>(room: Int) {
    private var keys = LongArray(Integer.highestOneBit(maxOf(8, room)) * 2)
    private var values = arrayOfNulls<Any>(keys.size); private var size = 0
    private fun place(k: Long): Int { var i = ((k xor (k ushr 29)) * -0x61c8864680b583ebL ushr 20).toInt() and (keys.size - 1); while (values[i] != null && keys[i] != k) i = (i + 1) and (keys.size - 1); return i }
    @Suppress("UNCHECKED_CAST") operator fun get(k: Long): V? = values[place(k)] as V?
    operator fun set(k: Long, v: V) {
        if (size * 3 > keys.size * 2) { val a = keys; val b = values; keys = LongArray(a.size * 2); values = arrayOfNulls(keys.size); for (i in a.indices) if (b[i] != null) { val p = place(a[i]); keys[p] = a[i]; values[p] = b[i] } }
        val p = place(k); if (values[p] == null) size++; keys[p] = k; values[p] = v
    }
}
