package com.niteowltv.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Process
import android.os.Handler
import android.os.Looper
import android.view.View
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Home's fixed artwork is view content. Only the live views own strong bitmap
 * references. There is no dependency on an initial draw, the catalog or a
 * speculative cache entry surviving a memory trim.
 */
internal class LocalHomeImage private constructor(
    private val view: View,
    private val source: Source,
    private val portrait: Boolean
) : View.OnAttachStateChangeListener {
    private enum class Source(val resource: Int = 0, val asset: String = "") {
        BRAND(asset = "masthead/platinum.webp"),
        RIBBON(asset = "masthead/ribbon.webp"),
        TALL(asset = "masthead/ribbon-tall.webp"),
        BROADCASTS(R.drawable.zz_elite_broadcasts),
        STADIUM(R.drawable.zz_elite_stadium),
        GRID(R.drawable.zz_elite_tv_grid)
    }

    private data class Key(val source: Source, val sample: Int)

    var bitmap: Bitmap? = null
        private set
    private var desired: Key? = null
    private var bound: Key? = null
    // A damaged resource must never leave the entire window waiting for a retry.
    val firstAttemptFinished: Boolean get() = bitmap != null || failures > 0
    private var failures = 0
    private val retry = Runnable { if (view.isAttachedToWindow) load() }

    init {
        view.addOnAttachStateChangeListener(this)
        // Header measurement may arrive later. Start at the display tier now.
        resize(view.resources.displayMetrics.widthPixels)
    }

    fun resize(width: Int) {
        if (width <= 0) return
        // Same sampling tiers and heap thresholds as M08.4, with no density scaling.
        val sample = when {
            source == Source.BROADCASTS -> if (budget < (16 shl 20)) 2 else 1
            source.resource != 0 -> if (budget < (16 shl 20)) 4 else 2
            source == Source.TALL -> if (width <= 720) 2 else 1
            !portrait && width <= 960 -> 4
            (!portrait && width <= 1920) || (portrait && width <= 1080) || budget < (10 shl 20) -> 2
            else -> 1
        }
        val key = Key(source, sample)
        if (key == desired) return
        view.removeCallbacks(retry)
        desired = key
        failures = 0
        load()
    }

    override fun onViewAttachedToWindow(v: View) {
        failures = 0
        load()
        // A decode may have completed between detach and reattach.
        if (bitmap != null) v.invalidate()
    }

    override fun onViewDetachedFromWindow(v: View) {
        v.removeCallbacks(retry)
    }

    private fun load() {
        val key = desired ?: return
        if (bound == key) return
        ready[key]?.get()?.let { accept(key, it); return }
        pending[key]?.let { it[this] = true; return }
        pending[key] = WeakHashMap<LocalHomeImage, Boolean>().apply { put(this@LocalHomeImage, true) }
        decode(view.context.applicationContext, key)
    }

    private fun accept(key: Key, result: Bitmap?) {
        if (key != desired) return // Late result for a superseded display tier.
        if (result != null) {
            bound = key
            bitmap = result
            view.removeCallbacks(retry)
            view.invalidate()
            // An idle first window may already regard an empty child as dirty.
            // A layout request also schedules a traversal when invalidate() is
            // coalesced away. Only do this after layout, never from onDraw.
            if (view.isAttachedToWindow && view.isLaidOut && !view.isLayoutRequested) {
                view.requestLayout()
            }
        } else if (view.isAttachedToWindow && failures < 3) {
            // Retry transient resource pressure even if the screen is completely idle.
            view.postDelayed(retry, 200L shl failures++)
        }
    }

    companion object {
        fun layer(view: View, brand: Boolean, portrait: Boolean) = LocalHomeImage(
            view, if (brand) Source.BRAND else if (portrait) Source.TALL else Source.RIBBON, portrait
        )

        fun card(view: View, slot: Int) = LocalHomeImage(view, when (slot) {
            1 -> Source.STADIUM
            2 -> Source.GRID
            else -> Source.BROADCASTS // Live TV and On Demand share the same atlas.
        }, false)

        private val budget = (Runtime.getRuntime().maxMemory() / 6).coerceIn(8L shl 20, 32L shl 20)
        // Independent of provider, image download and maintenance executors.
        // Async delivery can pass a traversal barrier without jumping ahead of input.
        private val main = if (Build.VERSION.SDK_INT >= 28) Handler.createAsync(Looper.getMainLooper())
                           else Handler(Looper.getMainLooper())
        private val worker = ThreadPoolExecutor(2, 2, 10, TimeUnit.SECONDS, LinkedBlockingQueue()) { task ->
            Thread({
                // Some device policies restrict raising thread priority. Always run the job.
                try { Process.setThreadPriority(Process.THREAD_PRIORITY_FOREGROUND) }
                catch (_: SecurityException) { /* use the inherited priority */ }
                task.run()
            }, "HomeArtwork")
        }.apply { allowCoreThreadTimeOut(true) }
        // Only the UI thread touches these tables. The worker never holds a view or activity.
        private val ready = mutableMapOf<Key, WeakReference<Bitmap>>()
        private val pending = mutableMapOf<Key, WeakHashMap<LocalHomeImage, Boolean>>()

        private fun decode(app: Context, key: Key) {
            worker.execute {
                val result = try {
                    val options = BitmapFactory.Options().apply {
                        inScaled = false
                        inSampleSize = key.sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val src = key.source
                    if (src.resource != 0) BitmapFactory.decodeResource(app.resources, src.resource, options)
                    else app.assets.open(src.asset).use { BitmapFactory.decodeStream(it, null, options) }
                } catch (_: IOException) { null }
                  catch (_: RuntimeException) { null }
                  catch (_: OutOfMemoryError) { null }
                // Upload is a hint. A driver rejecting it must not lose a decoded image.
                if (result != null) {
                    try { result.prepareToDraw() }
                    catch (_: RuntimeException) { /* draw normally */ }
                    catch (_: OutOfMemoryError) { /* retain the completed decode */ }
                }
                main.post {
                    if (result != null) ready[key] = WeakReference(result)
                    pending.remove(key)?.keys?.toList()?.forEach { it.accept(key, result) }
                }
            }
        }
    }
}
