package org.refugio.messenger.crypto

/** RMP-PAD v1 — relleno de mensajes (protocol/SPEC.md §3). */
object Padding {
    val BUCKETS = intArrayOf(256, 1024, 4096, 16384, 65536, 262144, 1048576, 4194304)

    fun pad(data: ByteArray): ByteArray {
        require(data.size + 1 <= BUCKETS.last()) { "datos demasiado grandes para RMP-PAD" }
        for (bucket in BUCKETS) {
            if (data.size + 1 <= bucket) {
                return data + 0x80.toByte() + ByteArray(bucket - data.size - 1)
            }
        }
        error("inacabable")
    }

    fun unpad(block: ByteArray): ByteArray {
        require(block.isNotEmpty()) { "bloque vacío" }
        var end = block.size
        while (end > 0 && block[end - 1] == 0.toByte()) end--
        require(end > 0 && block[end - 1] == 0x80.toByte()) { "relleno inválido" }
        return block.copyOf(end - 1)
    }
}
