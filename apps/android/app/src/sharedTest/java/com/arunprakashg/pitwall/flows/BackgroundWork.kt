package com.arunprakashg.pitwall.flows

import androidx.arch.core.executor.ArchTaskExecutor
import kotlinx.coroutines.Dispatchers
import java.lang.reflect.Proxy
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.concurrent.thread

/**
 * Makes the flows wait for what the app does off the main thread. Compose counts as idle while a screen's rides are
 * still being read, so a check right after opening one could run before they arrived.
 *
 * Busy means a coroutine is running on Dispatchers.IO or Default, or Room is running a query. Neither offers this, so
 * their state is read by reflection. Work that only waits (delay) isn't busy, and work that never ends is let go after
 * [LET_GO_MS], so a flow is held up at most that long by it.
 */
object BackgroundWork {
    private const val LET_GO_MS = 3_000L

    private val busySince = HashMap<Any, Long>()
    @Volatile private var whenIdle: (() -> Unit)? = null
    @Volatile private var watching = false

    /**
     * Espresso's IdlingResource, which Compose's idle check asks. The Compose test library brings it at run time only,
     * so it is reached by name here and not added as a dependency.
     */
    private val resourceType = Class.forName("androidx.test.espresso.IdlingResource")
    private val resource: Any = Proxy.newProxyInstance(resourceType.classLoader, arrayOf(resourceType)) { self, method, args ->
        when (method.name) {
            "getName", "toString" -> "background work"
            "isIdleNow" -> idle().also { if (!it) tellWhenIdle() }
            "registerIdleTransitionCallback" -> {
                val told = args[0]
                val tell = Class.forName("androidx.test.espresso.IdlingResource\$ResourceCallback").getMethod("onTransitionToIdle")
                whenIdle = { tell.invoke(told) }
                null
            }
            "equals" -> self === args[0]
            "hashCode" -> System.identityHashCode(self)
            else -> null
        }
    }

    fun watch() { synchronized(busySince) { busySince.clear() }; registry("register") }
    fun forget() = registry("unregister")

    private fun registry(call: String) {
        val registry = Class.forName("androidx.test.espresso.IdlingRegistry")
        val one = java.lang.reflect.Array.newInstance(resourceType, 1).also { java.lang.reflect.Array.set(it, 0, resource) }
        registry.getMethod(call, one.javaClass).invoke(registry.getMethod("getInstance").invoke(null), one)
    }

    @Synchronized private fun tellWhenIdle() {
        if (watching) return
        watching = true
        thread(name = "background-work-watch", isDaemon = true) {
            while (!idle()) Thread.sleep(1)
            watching = false
            whenIdle?.invoke()
        }
    }

    private fun idle(): Boolean = synchronized(busySince) {
        val now = System.nanoTime() / 1_000_000
        val busy = Coroutines.busy() + Queries.busy()
        busySince.keys.retainAll(busy)
        busy.none { now - busySince.getOrPut(it) { now } < LET_GO_MS }
    }

    /** The threads behind Dispatchers.IO and Default. */
    private object Coroutines {
        private val scheduler: Any = Dispatchers.Default.field("coroutineScheduler")!!
        private val queues = listOf("globalCpuQueue", "globalBlockingQueue").map { scheduler.field(it)!! }

        fun busy(): Set<Any> {
            val busy = HashSet<Any>()
            queues.filterTo(busy) { it.javaClass.getMethod("getSize").invoke(it) != 0 }
            // Read each time: the array is replaced as it grows.
            val workers = scheduler.field("workers")!!.field("array") as AtomicReferenceArray<*>
            for (i in 0 until workers.length()) {
                val worker = workers.get(i) ?: continue
                if (worker.field("state").toString() in setOf("CPU_ACQUIRED", "BLOCKING")) busy += worker
            }
            return busy
        }
    }

    /** Room's queries run on the architecture components' disk threads. */
    private object Queries {
        private val pool = ArchTaskExecutor.getInstance().field("mDefaultTaskExecutor")!!.field("mDiskIO") as ThreadPoolExecutor

        fun busy(): Set<Any> = if (pool.activeCount > 0 || pool.queue.isNotEmpty()) setOf(pool) else emptySet()
    }
}

private fun Any.field(name: String): Any? {
    var type: Class<*>? = javaClass
    while (type != null) {
        type.declaredFields.firstOrNull { it.name == name }?.let { return it.apply { isAccessible = true }.get(this) }
        type = type.superclass
    }
    error("No field $name in $javaClass: the library changed, so BackgroundWork needs a look")
}
