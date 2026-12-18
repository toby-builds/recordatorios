package de.jeanlucmakiola.agendula.ui.common

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.graphics.shapes.RoundedPolygon

/**
 * Named shapes for the app's top-bar actions, so each action is recognisably
 * "its own" when the expressive button style is on, and new actions just pick
 * the next unused shape. Expose the expressive [MaterialShapes] through a
 * single opt-in site.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
object ActionShapes {
    /** Settings — a 4-sided cookie (rounded, scalloped square). */
    val Settings: RoundedPolygon get() = MaterialShapes.Cookie4Sided

    /** Search — a 6-sided cookie, the same family as [Settings] but distinct. */
    val Search: RoundedPolygon get() = MaterialShapes.Cookie6Sided

    /** New list — a sunny burst beside the Lists header. */
    val AddList: RoundedPolygon get() = MaterialShapes.Sunny

    /** New view — the same burst as [AddList], beside the views it adds to. */
    val AddView: RoundedPolygon get() = MaterialShapes.Sunny

    /** What [AddList], [AddFilter] and [AddView] morph into on press. */
    val AddListPressed: RoundedPolygon get() = MaterialShapes.Circle

    /** New filter — the same burst as [AddList], so both "add" actions read alike. */
    val AddFilter: RoundedPolygon get() = MaterialShapes.Sunny

    /** Reorder the lists — a four-leaf clover. */
    val Reorder: RoundedPolygon get() = MaterialShapes.Clover4Leaf

    /** A list's view options (sort, group, filter) — a 9-sided cookie. */
    val ViewOptions: RoundedPolygon get() = MaterialShapes.Cookie9Sided

    /** Edit a task, list or filter — a flower. */
    val Edit: RoundedPolygon get() = MaterialShapes.Flower

    /** Delete — a pentagon, set apart from the softer shapes. */
    val Delete: RoundedPolygon get() = MaterialShapes.Pentagon

    /** The overflow menu — a puffy cloud. */
    val More: RoundedPolygon get() = MaterialShapes.Puffy

    /** Add a block to a view's layout — the same burst as the other "add" actions. */
    val AddBlock: RoundedPolygon get() = MaterialShapes.Sunny

    /** Switch a block between half and full width — a pill, wide like what it makes. */
    val ResizeBlock: RoundedPolygon get() = MaterialShapes.Pill

    /** Throw away a layout's edits — a clover, apart from the softer ✓ beside it. */
    val DiscardLayout: RoundedPolygon get() = MaterialShapes.Clover8Leaf

    /** Open what the quick-add bar holds in the full editor — a gem, apart from the round ✓ beside it. */
    val ExpandQuickAdd: RoundedPolygon get() = MaterialShapes.Gem

    /** Take a block out of a layout — a soft burst, apart from [Delete], since it can be undone. */
    val RemoveBlock: RoundedPolygon get() = MaterialShapes.SoftBurst
}
