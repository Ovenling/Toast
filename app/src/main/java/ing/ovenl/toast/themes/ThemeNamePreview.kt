package ing.ovenl.toast.themes

import ing.ovenl.toast.policy.InputDecision
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.text.isWellFormedUnicode

/** Saved theme names have looser limits than signs. Adapt only the preview, never the saved name. */
internal fun themeNamePreviewText(name: String, fallback: String): String {
    val policy = InputPolicy()
    val boundaries = AndroidTextBoundaries()
    val original = policy.validate(name, false, boundaries)
    if (original is InputDecision.Accepted) return original.message
    if (!isWellFormedUnicode(name)) return fallback

    val cleaned = buildString(name.length) { name.forEach { append(if (Character.isISOControl(it)) ' ' else it) } }
    val preview = StringBuilder()
    var start = 0
    var count = 0
    for (end in boundaries.graphemeEnds(cleaned)) {
        val cluster = cleaned.substring(start, end)
        start = end
        val safe = if (policy.checkClusterLimit(cluster, intArrayOf(cluster.length)) == null) cluster else "�"
        // Reserve room for an ellipsis and stop at a complete grapheme boundary.
        if (policy.checkCharacterLimit(count + 2) != null || policy.checkByteLimit("$preview$safe…") != null) {
            preview.append('…')
            break
        }
        preview.append(safe)
        count++
    }
    return (policy.validate(preview.toString(), false, boundaries) as? InputDecision.Accepted)?.message ?: fallback
}
