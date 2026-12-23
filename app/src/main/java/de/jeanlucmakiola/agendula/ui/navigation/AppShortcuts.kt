package de.jeanlucmakiola.agendula.ui.navigation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import androidx.core.graphics.drawable.IconCompat
import de.jeanlucmakiola.agendula.MainActivity
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.ui.views.unnamedViewLabel
import de.jeanlucmakiola.agendula.ui.views.vector

/**
 * The launcher's long-press shortcuts: New task, Today, then every view (#59),
 * as many as the launcher takes. Published at runtime rather than from a static
 * `shortcuts.xml`, whose intents would have to name the release package and so
 * break in the suffixed debug and releaseTest builds — and so the labels follow
 * the app language.
 */
object AppShortcuts {

    /** The views last published, for a republish that doesn't come with them; `null` before the first. */
    @Volatile private var lastViews: List<View>? = null
    @Volatile private var lastStored: Set<Long>? = null

    /**
     * Publishes the shortcuts with [views]. Without them, before the views were
     * ever published, only the fixed shortcuts are refreshed and the views'
     * left as they are, rather than wiped.
     */
    @Synchronized
    fun publish(context: Context, views: List<View>? = lastViews, stored: Set<Long>? = lastStored) {
        val fixed = listOf(
            ShortcutInfoCompat.Builder(context, "new_task")
                .setShortLabel(context.getString(R.string.shortcut_new_task))
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_new_task))
                .setIntent(MainActivity.newTaskIntent(context))
                .setRank(0)
                .build(),
            ShortcutInfoCompat.Builder(context, "today")
                .setShortLabel(context.getString(R.string.shortcut_today))
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_today))
                .setIntent(MainActivity.todayIntent(context))
                .setRank(1)
                .build(),
        )
        if (views == null) {
            fixed.forEach { runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, it) } }
            return
        }
        lastViews = views
        lastStored = stored
        val room = runCatching { ShortcutManagerCompat.getMaxShortcutCountPerActivity(context) }.getOrDefault(fixed.size)
        val all = views.mapIndexed { index, view ->
            val label = view.name.ifBlank { context.getString(unnamedViewLabel(view.id)) }
            ShortcutInfoCompat.Builder(context, "view_${view.id}")
                .setShortLabel(label)
                .setIcon(IconCompat.createWithBitmap(shortcutBitmap(context, view.icon.vector)))
                .setIntent(MainActivity.viewIntent(context, view.id))
                .setRank(fixed.size + index)
                .build()
        }
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, fixed + all.take((room - fixed.size).coerceAtLeast(0))) }
        // Pinned to the home screen, a view's shortcut follows its renames, and is disabled once it is deleted.
        runCatching {
            val pinned = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
                .map { it.id }
                .filter { it.startsWith("view_") }
                .toSet()
            val (present, missing) = pinned.partition { id -> all.any { it.id == id } }
            if (present.isNotEmpty()) {
                // One disabled while it didn't read comes back with its view.
                ShortcutManagerCompat.enableShortcuts(context, all.filter { it.id in present })
                ShortcutManagerCompat.updateShortcuts(context, all.filter { it.id in present })
            }
            // Only a view no longer stored at all is gone; while the views are another version's, none is.
            val gone = if (stored == null) emptyList() else missing.filter { it.removePrefix("view_").toLongOrNull() !in stored }
            if (gone.isNotEmpty()) {
                ShortcutManagerCompat.disableShortcuts(context, gone, context.getString(R.string.view_shortcut_gone))
            }
        }
    }

    /** Tells the launcher a view's shortcut was used, so it can rank it. */
    fun reportUsed(context: Context, viewId: Long) {
        runCatching { ShortcutManagerCompat.reportShortcutUsed(context, "view_$viewId") }
    }

    /** [icon] white on the brand circle, as the drawn shortcut icons are; launchers don't tint them. */
    private fun shortcutBitmap(context: Context, icon: ImageVector): Bitmap {
        val size = (48 * context.resources.displayMetrics.density).toInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = ContextCompat.getColor(context, R.color.ic_launcher_background)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = android.graphics.Color.WHITE
        // The glyph takes 58% of the circle, as in the drawn icons.
        val glyph = size * 0.58f
        canvas.translate((size - glyph) / 2f, (size - glyph) / 2f)
        canvas.scale(glyph / icon.viewportWidth, glyph / icon.viewportHeight)
        drawGroup(canvas, icon.root, paint)
        return bitmap
    }

    private fun drawGroup(canvas: Canvas, group: VectorGroup, paint: Paint): Unit = canvas.withSave {
        translate(group.translationX + group.pivotX, group.translationY + group.pivotY)
        rotate(group.rotation)
        scale(group.scaleX, group.scaleY)
        translate(-group.pivotX, -group.pivotY)
        for (node in group) {
            when (node) {
                is VectorGroup -> drawGroup(this, node, paint)
                is VectorPath -> {
                    val path = node.pathData.toPath().asAndroidPath()
                    if (node.pathFillType == PathFillType.EvenOdd) path.fillType = android.graphics.Path.FillType.EVEN_ODD
                    drawPath(path, paint)
                }
            }
        }
    }
}
