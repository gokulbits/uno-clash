package dev.colorclash.app.ui.components

/**
 * Where item [index] of [count] is in a staggered entrance, given the whole entrance's [progress]
 * from 0 to 1. Each item takes [span] of the whole, and their starts spread evenly over the rest,
 * so the first starts at once and the last finishes exactly at the end.
 */
fun staggered(progress: Float, index: Int, count: Int, span: Float = 0.5f): Float {
    if (count <= 1 || span >= 1f) return progress.coerceIn(0f, 1f)
    val start = (1f - span) * index.coerceIn(0, count - 1) / (count - 1)
    return ((progress - start) / span).coerceIn(0f, 1f)
}
