// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ai

/** What a refusal says about the next attempt. */
enum class Refusal { QUOTA, CROWDED, KEY, MODEL, REQUEST, NETWORK }

/** Which key and which model to ask next. Whoever has just refused rests a while, longer each time, and comes back by itself. Nobody is struck off. Pure. */
class Rota(private val now: () -> Long) {
    private val until = HashMap<String, Long>(); private val times = HashMap<String, Int>()

    /** Every pair, the best first: the order of the models matters more than the order of the keys. */
    @Synchronized fun order(keys: Int, models: List<String>): List<Pair<Int, String>> {
        val all = models.flatMap { m -> (0 until keys).map { it to m } }
        val (ready, resting) = all.partition { (k, m) -> rest(k, m) == 0L }
        return ready + resting.sortedBy { (k, m) -> rest(k, m) }.take(if (ready.isEmpty()) 1 else 0) // all of them rest: the one that has rested most is asked anyway
    }
    @Synchronized fun rest(key: Int, model: String): Long = maxOf(until["k$key"] ?: 0, until["m$model"] ?: 0, until["$key/$model"] ?: 0).let { (it - now()).coerceAtLeast(0) }

    /** @param wait what the service itself asked for, in milliseconds */
    @Synchronized fun refused(key: Int, model: String, r: Refusal, wait: Long = 0) {
        val (who, first, most) = when (r) {
            Refusal.QUOTA -> Triple("$key/$model", 30_000L, 60 * MINUTE) // the free plan counts for each model apart
            Refusal.CROWDED -> Triple("m$model", 10_000L, 5 * MINUTE)
            Refusal.KEY -> Triple("k$key", 30 * MINUTE, 12 * 60 * MINUTE)
            Refusal.MODEL -> Triple("$key/$model", 6 * 60 * MINUTE, 24 * 60 * MINUTE)
            else -> return
        }
        val n = (times[who] ?: 0) + 1; times[who] = n; until[who] = now() + maxOf(wait, (first shl (n - 1).coerceAtMost(12)).coerceAtMost(most))
    }
    @Synchronized fun fine(key: Int, model: String) { for (w in listOf("k$key", "m$model", "$key/$model")) { until.remove(w); times.remove(w) } }
    @Synchronized fun forget() { until.clear(); times.clear() }

    companion object {
        private const val MINUTE = 60_000L
        fun read(code: Int, body: String): Refusal = when {
            code == 429 -> Refusal.QUOTA
            code in setOf(500, 502, 503, 504) -> Refusal.CROWDED
            code == 401 || body.contains("API_KEY_INVALID") || body.contains("API key not valid") || body.contains("API key expired") -> Refusal.KEY
            code == 403 && (body.contains("model", true) || body.contains("not available", true)) -> Refusal.MODEL
            code == 403 -> Refusal.KEY
            code == 404 -> Refusal.MODEL
            else -> Refusal.REQUEST
        }
        /** "retryDelay": "37s" */
        fun wait(body: String): Long = Regex("\"retryDelay\"\\s*:\\s*\"([0-9.]+)s\"").find(body)?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 1000).toLong() } ?: 0
    }
}
