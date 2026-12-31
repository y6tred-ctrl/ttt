package com.personal.flacdriveplayer

object WavpackNative {
    init {
        System.loadLibrary("wavpack_jni")
    }

    fun interface Reader {
        /** Returns bytes read into [buffer], -1 on end of input, -2 on I/O error. */
        fun read(buffer: ByteArray, length: Int): Int
    }

    external fun openStream(reader: Reader): Long
    external fun getFormat(handle: Long): IntArray?
    external fun readPcm(handle: Long, outPcm: ByteArray): Int
    external fun close(handle: Long)
}
