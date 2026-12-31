package io.github.veibai.vml.runtime

/**
 * Pure heap sizing safety guard for the embedded HotSpot JVM on Android phones.
 *
 * Why this is needed:
 * - Logs like "[RAM] Available: 3.2 GB" in Mindustry print Runtime.maxMemory() (i.e. -Xmx), NOT free device RAM.
 * - Giving -Xmx3072m on a phone with ~3GB free RAM lets Java heap + native Pixmap/malloc + Mali driver
 *   buffers + NIO direct buffers exceed physical memory right as the main menu textures upload, causing
 *   Android lmkd / cgroup OOM to SIGKILL the process with zero Java stack trace.
 */
object HeapSafety {

    data class Plan(
        val requestedMaxMb: Int,
        val maxHeapMb: Int,
        val minHeapMb: Int,
        val maxDirectMb: Int,
        val wasCapped: Boolean
    )

    fun plan(
        requestedMaxMb: Int,
        requestedMinMb: Int,
        availMemMb: Long,
        totalMemMb: Long
    ): Plan {
        val reqMax = requestedMaxMb.coerceIn(256, 8192)

        // Devices with >= 10GB total RAM can tolerate up to 3GB heap; typical 6-8GB phones stay <= 2GB.
        val hardCeiling = if (totalMemMb >= 10_240L) 3072 else 2048
        val totalBudget = if (totalMemMb > 0) (totalMemMb * 35L / 100L).toInt() else hardCeiling
        val availBudget = if (availMemMb > 0) (availMemMb * 50L / 100L).toInt() else hardCeiling

        val rawCap = minOf(hardCeiling, totalBudget, availBudget)
        val safeCap = ((rawCap / 64) * 64).coerceIn(512, hardCeiling)

        val effMax = minOf(reqMax, safeCap)
        // HotSpot requires 128MB <= Xms < Xmx; keep initial commit modest to avoid upfront RSS bloat.
        val effMin = minOf(requestedMinMb, effMax / 2).coerceIn(128, effMax - 64)
        // HotSpot defaults MaxDirectMemorySize to Xmx if unset — cap NIO direct buffers explicitly.
        val effDirect = (effMax / 4).coerceIn(128, 256)

        return Plan(
            requestedMaxMb = reqMax,
            maxHeapMb = effMax,
            minHeapMb = effMin,
            maxDirectMb = effDirect,
            wasCapped = effMax < reqMax
        )
    }
}
