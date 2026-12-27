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

/** Observed average bytes per second between emitted samples of the same pass. */
internal data class TransferSample(val progress: TransferProgress, val bytesPerSecond: Long?)

internal class TransferRate {
    private var previous: TransferProgress? = null
    private var previousTime = 0L

    fun observe(progress: TransferProgress, nowMillis: Long): TransferSample {
        val old = previous
        val oldTime = previousTime
        previous = progress
        previousTime = nowMillis
        val rate = if (old == null || old.pass != progress.pass ||
            progress.bytes < old.bytes || oldTime < 0 || nowMillis <= oldTime ||
            nowMillis - oldTime < 250L) null else {
            val value = (progress.bytes - old.bytes).toDouble() * 1000.0 / (nowMillis - oldTime)
            if (value >= Long.MAX_VALUE.toDouble()) null else value.toLong()
        }
        return TransferSample(progress, rate)
    }
}
