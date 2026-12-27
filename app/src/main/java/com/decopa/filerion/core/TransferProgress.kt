package com.decopa.filerion.core

enum class TransferPass { COPY, READBACK }
data class TransferProgress(val pass: TransferPass, val bytes: Long, val total: Long?) {
    init { require(bytes >= 0 && (total == null || total >= bytes)) }
    // A pass reaching its byte count does not establish successful verification.
    val percent: Int? get() = total?.let {
        if (it == 0L) 0 else ((bytes.toDouble() / it) * 100).toInt().coerceIn(0, 100)
    }
}

/** Worker-confined sampling, at most one sample per interval within a pass. */
internal class TransferSampler(private val nowMillis: () -> Long,
                               private val emit: (TransferProgress) -> Unit) {
    private var last: TransferProgress? = null
    private var lastTime = 0L
    fun accept(progress: TransferProgress) {
        val time = nowMillis()
        val previous = last
        if (previous == null || progress.pass != previous.pass ||
            (time >= lastTime && time - lastTime >= 250L)) {
            last = progress
            lastTime = time
            emit(progress)
        }
    }
}
