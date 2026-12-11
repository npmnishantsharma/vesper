package `in`.nishantapps.vesper.data.catalog



import kotlinx.coroutines.*
import java.util.LinkedHashMap

/** Bounded stale-while-revalidate cache. The owner scope, not a screen, owns requests. */
internal class CatalogCache<K, V>(
    private val scope: CoroutineScope,
    private val capacity: Int,
    private val freshMs: Long,
    private val retainMs: Long = 6 * 60 * 60 * 1000L,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    data class Entry<V>(val value: V, val ageMs: Long, val fresh: Boolean)
    private data class Stored<V>(val value: V, val at: Long)
    private val values = LinkedHashMap<K, Stored<V>>(16, .75f, true)
    private val running = mutableMapOf<K, Deferred<V>>()
    private var generation = 0L

    @Synchronized fun peek(key: K): Entry<V>? {
        val entry = values[key] ?: return null
        val age = (clock() - entry.at).coerceAtLeast(0L)
        if (age > retainMs) { values.remove(key); return null }
        return Entry(entry.value, age, age < freshMs)
    }

    @Synchronized fun put(key: K, value: V) {
        values[key] = Stored(value, clock())
        while (values.size > capacity) values.remove(values.keys.first())
    }

    @Synchronized private fun task(key: K, force: Boolean, loader: suspend () -> V): Deferred<V> {
        // An awaiting caller can resume just before the completed job's cleanup
        // callback runs. Do not mistake a completed request for in-flight work,
        // especially for an explicit forced refresh.
        running[key]?.let { if(!it.isCompleted)return it else running.remove(key) }
        if (!force) peek(key)?.takeIf { it.fresh }?.let { return CompletableDeferred(it.value) }
        val epoch = generation
        val job = scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val loaded = loader()
            synchronized(this@CatalogCache) {
                if (generation == epoch) put(key, loaded)
                else throw CancellationException("Cache scope changed")
            }
            loaded
        }
        running[key] = job
        job.invokeOnCompletion { synchronized(this) { if (running[key] === job) running.remove(key) } }
        job.start()
        return job
    }

    suspend fun get(key: K, force: Boolean = false, loader: suspend () -> V): V =
        task(key, force, loader).await()

    @Synchronized fun clear() {
        generation++
        values.clear()
        val jobs = running.values.toList()
        running.clear()
        jobs.forEach { it.cancel() }
    }
}
