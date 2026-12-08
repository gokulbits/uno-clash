package dev.colorclash.app.ui.game

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import dev.colorclash.app.ui.game.fx.TableFx
import dev.colorclash.app.ui.theme.GameTheme
import dev.colorclash.app.ui.theme.LocalTableStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * The table itself: a felt inside a rim, with arrows round the rim for the way play goes.
 * Drawn once and cached; it only redraws while a Reverse slides the arrows or the table goes dark.
 */
@Composable
internal fun TableFelt(clockwise: Boolean, fx: TableFx, modifier: Modifier) {
    val style = LocalTableStyle.current
    val mid = lerp(style.top, style.bottom, 0.5f)
    val feltCenter = lerp(mid, GameTheme.text, 0.06f)
    val feltEdge = lerp(mid, GameTheme.shadow, 0.3f)
    // A padded bumper, lit from above.
    val rimTop = lerp(style.top, GameTheme.text, 0.16f)
    val rimBottom = lerp(style.bottom, GameTheme.text, 0.06f)
    val edge = style.edge
    Spacer(
        modifier.drawWithCache {
            val band = RIM_WIDTH.toPx()
            val corner = min(size.width, size.height) * 0.42f
            val felt = Brush.radialGradient(
                listOf(feltCenter, feltEdge),
                center = Offset(size.width / 2, size.height * 0.55f),
                radius = maxOf(size.width, size.height) * 0.62f,
            )
            // The arrows ride the middle of the rim band.
            val track = Size(size.width - band, size.height - band)
            val trackCorner = corner - band / 2
            val perimeter = rimLength(track.width, track.height, trackCorner)
            val spacing = perimeter / floor(perimeter / ARROW_SPACING.toPx()).coerceAtLeast(4f)
            val arm = ARROW_SIZE.toPx()
            val chevron = Path().apply {
                moveTo(-arm * 0.45f, -arm * 0.6f)
                lineTo(arm * 0.35f, 0f)
                lineTo(-arm * 0.45f, arm * 0.6f)
            }
            val arrowStroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val shade = Offset(0f, 4.dp.toPx())
            val rim = Brush.verticalGradient(listOf(rimTop, rimBottom))
            onDrawBehind {
                drawRoundRect(GameTheme.shadow.copy(alpha = 0.3f), shade, size, CornerRadius(corner))
                drawRoundRect(rim, cornerRadius = CornerRadius(corner))
                drawRoundRect(edge, cornerRadius = CornerRadius(corner), style = Stroke(1.dp.toPx()))
                val inner = Size(size.width - band * 2, size.height - band * 2)
                drawRoundRect(felt, Offset(band, band), inner, CornerRadius(corner - band))
                drawRoundRect(GameTheme.shadow.copy(alpha = 0.35f), Offset(band, band), inner, CornerRadius(corner - band), style = Stroke(2.dp.toPx()))

                if (!fx.pileCleared) {
                    // A Reverse spins arrowSpin a full turn; the arrows slide three gaps along with it.
                    val slide = fx.arrowSpin.value / 360f * spacing * 3f
                    var d = (slide % spacing + spacing) % spacing
                    while (d < perimeter) {
                        val p = rimAt(d, track.width, track.height, trackCorner)
                        translate(band / 2 + p.x, band / 2 + p.y) {
                            rotate(if (clockwise) p.heading else p.heading + 180f, pivot = Offset.Zero) {
                                drawPath(chevron, GameTheme.text.copy(alpha = 0.5f), style = arrowStroke)
                            }
                        }
                        d += spacing
                    }
                }

                val dark = fx.darkness.value
                if (dark > 0f) {
                    drawRoundRect(GameTheme.darkSideTop.copy(alpha = 0.85f * dark), cornerRadius = CornerRadius(corner))
                }
            }
        },
    )
}

/** A point on a rounded rectangle's outline and the way it's heading, in degrees (0 is right, 90 is down). */
internal data class RimPoint(val x: Float, val y: Float, val heading: Float)

internal fun rimLength(width: Float, height: Float, corner: Float): Float =
    2 * (width - 2 * corner) + 2 * (height - 2 * corner) + 2 * PI.toFloat() * corner

/**
 * Walks [distance] clockwise round a [width] x [height] rounded rectangle, starting at the middle
 * of the top edge. Screen coordinates, so clockwise is rightwards along the top.
 */
internal fun rimAt(distance: Float, width: Float, height: Float, corner: Float): RimPoint {
    val c = corner.coerceIn(0f, min(width, height) / 2)
    val sx = width - 2 * c
    val sy = height - 2 * c
    val arc = PI.toFloat() / 2 * c
    var d = distance.mod(rimLength(width, height, c))

    fun line(x0: Float, y0: Float, heading: Float, len: Float): RimPoint? {
        if (d > len) {
            d -= len
            return null
        }
        val rad = heading * PI.toFloat() / 180
        return RimPoint(x0 + d * cos(rad), y0 + d * sin(rad), heading)
    }

    fun bend(cx: Float, cy: Float, startDeg: Float): RimPoint? {
        if (d > arc) {
            d -= arc
            return null
        }
        val deg = startDeg + (if (c > 0f) d / c else 0f) * 180 / PI.toFloat()
        val rad = deg * PI.toFloat() / 180
        return RimPoint(cx + c * cos(rad), cy + c * sin(rad), deg + 90f)
    }

    return line(width / 2, 0f, 0f, sx / 2)
        ?: bend(width - c, c, -90f)
        ?: line(width, c, 90f, sy)
        ?: bend(width - c, height - c, 0f)
        ?: line(width - c, height, 180f, sx)
        ?: bend(c, height - c, 90f)
        ?: line(0f, height - c, 270f, sy)
        ?: bend(c, c, 180f)
        ?: line(c, 0f, 0f, sx / 2)
        ?: RimPoint(width / 2, 0f, 0f)
}

private val RIM_WIDTH = 14.dp
private val ARROW_SPACING = 46.dp
private val ARROW_SIZE = 7.dp
