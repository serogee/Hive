package io.github.serogee.hive.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.core.model.BeeBody
import io.github.serogee.hive.core.model.BeeEyes
import io.github.serogee.hive.core.model.BeeEyewear
import io.github.serogee.hive.core.model.BeeHeadgear
import io.github.serogee.hive.core.model.BeeMouth
import io.github.serogee.hive.core.model.BeePattern
import io.github.serogee.hive.core.model.BeeStripes
import io.github.serogee.hive.core.model.BeeWings
import io.github.serogee.hive.ui.theme.Graphite
import io.github.serogee.hive.ui.theme.HEXAGON_CORNER
import io.github.serogee.hive.ui.theme.HEXAGON_RATIO
import io.github.serogee.hive.ui.theme.HexagonShape
import io.github.serogee.hive.ui.theme.Honey
import io.github.serogee.hive.ui.theme.addRoundedPolygon
import io.github.serogee.hive.ui.theme.honeyShadow

/** Strictly light/pastel backdrops so Graphite outlines and antennae always stay sharp. */
val BeeBackdropColors: List<Pair<String, Color>> = listOf(
    "Honey Soft" to Color(0xFFFFF1C7),
    "Warm Wax" to Color(0xFFE8EAE2),
    "Apricot" to Color(0xFFFCE2C4),
    "Sage Mist" to Color(0xFFD9ECD6),
    "Sky Wash" to Color(0xFFD4E9F7),
    "Blush Clay" to Color(0xFFF9DDD5),
    "Lilac" to Color(0xFFE6DDF7),
    "Mint" to Color(0xFFD2EFE6),
    "Periwinkle" to Color(0xFFDCE2FA),
    "Butter" to Color(0xFFFFF7CF),
)

val BeeCoatColors: List<Pair<String, Color>> = listOf(
    "Hive Honey" to Color(0xFFF2A900),
    "Sunbeam" to Color(0xFFFFD24C),
    "Amber" to Color(0xFFEB7D2B),
    "Peach" to Color(0xFFF49D83),
    "Cream" to Color(0xFFF7EFE0),
    "Sage" to Color(0xFF7EC28A),
    "Sky" to Color(0xFF6EB6E8),
    "Lavender" to Color(0xFFAF92E8),
)

val BeeAccentColors: List<Pair<String, Color>> = listOf(
    "Terracotta" to Color(0xFFE06443),
    "Cobalt" to Color(0xFF3E7FD5),
    "Hive Gold" to Color(0xFFF2A900),
    "Forest" to Color(0xFF469963),
    "Plum" to Color(0xFF845EC2),
    "Berry" to Color(0xFFD95B82),
    "Teal" to Color(0xFF2A9D8F),
    "Slate" to Color(0xFF465260),
)

val BeeWingTints: List<Pair<String, Color>> = listOf(
    "Clear" to Color(0xE6FFFFFF),
    "Honey" to Color(0xEBFFE28A),
    "Frost" to Color(0xE6CBEBFF),
    "Blush" to Color(0xE6FFD6D0),
)

private const val BOX = 120f

private data class BodyAnchors(
    val wingY: Float,
    val wingSpread: Float,
    val faceY: Float,
    val faceScale: Float,
    val headTopY: Float,
    val earX: Float,
    val isRiso: Boolean = false,
)

private fun BeeBody.anchors(): BodyAnchors = when (this) {
    BeeBody.PLUSH -> BodyAnchors(wingY = 57f, wingSpread = 33f, faceY = 54f, faceScale = 1.00f, headTopY = 34f, earX = 30f)
    BeeBody.HEXA -> BodyAnchors(wingY = 58f, wingSpread = 34f, faceY = 55f, faceScale = 0.95f, headTopY = 31f, earX = 31f)
    BeeBody.FLUFFY -> BodyAnchors(wingY = 61f, wingSpread = 34f, faceY = 48f, faceScale = 0.90f, headTopY = 29f, earX = 32f)
    BeeBody.RISO -> BodyAnchors(wingY = 56f, wingSpread = 33f, faceY = 53f, faceScale = 0.98f, headTopY = 35f, earX = 30f, isRiso = true)
}

/**
 * Renders a composable [BeeAvatar] inside Hive's rounded pointy-top [HexagonShape].
 * Every trait draws relative to per-body [BodyAnchors] so all combinations fit cleanly.
 */
@Composable
fun HexBeeAvatar(
    avatar: BeeAvatar,
    size: Dp,
    modifier: Modifier = Modifier,
    withShadow: Boolean = false,
    contentDescription: String? = null,
) {
    val clean = avatar.sanitized()
    val backdrop = BeeBackdropColors[clean.backdrop].second
    val coat = BeeCoatColors[clean.coat].second
    val accent = BeeAccentColors[clean.accent].second
    val wingTint = BeeWingTints[clean.wingTint].second
    val anchors = clean.body.anchors()

    Box(
        modifier = modifier
            .then(if (withShadow) Modifier.honeyShadow(HexagonShape) else Modifier)
            .size(width = size * HEXAGON_RATIO, height = size)
            .clip(HexagonShape)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            // Map 120x120 artboard cleanly onto the pointy-top hexagon box (width = height * 0.866).
            val scaleFactor = this.size.height / BOX
            val xOffset = (this.size.width - BOX * scaleFactor) / 2f
            translate(left = xOffset, top = 0f) {
                scale(scale = scaleFactor, pivot = Offset.Zero) {
                    drawRect(color = backdrop, topLeft = Offset.Zero, size = Size(BOX, BOX))
                    drawBackdropPattern(clean.pattern)
                    drawWings(clean.wings, anchors, wingTint, accent, clean.wingTint == 0)
                    drawBody(clean.body, clean.stripes, coat)
                    drawEyes(clean.eyes, anchors)
                    drawMouth(clean.mouth, anchors)
                    drawEyewear(clean.eyewear, anchors)
                    drawHeadgear(clean.headgear, anchors, accent)
                }
            }

            // Crisp outer hexagon ink border matching Hive's Wax & Graphite aesthetic.
            val borderPath = Path().apply {
                val inset = (this@Canvas.size.height * 0.015f).coerceAtLeast(1f)
                val w = this@Canvas.size.width - inset * 2
                val h = this@Canvas.size.height - inset * 2
                addRoundedPolygon(
                    listOf(
                        Offset(inset + w * 0.5f, inset),
                        Offset(inset + w, inset + h * 0.25f),
                        Offset(inset + w, inset + h * 0.75f),
                        Offset(inset + w * 0.5f, inset + h),
                        Offset(inset, inset + h * 0.75f),
                        Offset(inset, inset + h * 0.25f),
                    ),
                    h * HEXAGON_CORNER,
                )
            }
            drawPath(
                path = borderPath,
                color = Graphite,
                style = Stroke(width = (this.size.height * 0.03f).coerceIn(1.5f, 4f), join = StrokeJoin.Round),
            )
        }
    }
}

/**
 * Overlays a circular badge with a [containerColor] cutout ring at BottomEnd, matching PR #61's
 * choice-peek cutout idiom.
 */
@Composable
fun CutoutBadgeOverlay(
    containerColor: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    badgeColor: Color = Honey,
    iconTint: Color = Graphite,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        content()
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 3.dp, y = 3.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(badgeColor)
                .border(2.dp, containerColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(10.dp),
            )
        }
    }
}

private fun DrawScope.drawBackdropPattern(pattern: BeePattern) {
    val lineColor = Graphite.copy(alpha = 0.08f)
    when (pattern) {
        BeePattern.CLEAN -> Unit
        BeePattern.HONEYCOMB -> {
            val centers = listOf(Offset(24f, 24f), Offset(96f, 24f), Offset(24f, 96f), Offset(96f, 96f))
            centers.forEach { c ->
                val hex = Path().apply {
                    addRoundedPolygon(
                        listOf(
                            Offset(c.x, c.y - 14f),
                            Offset(c.x + 12f, c.y - 7f),
                            Offset(c.x + 12f, c.y + 7f),
                            Offset(c.x, c.y + 14f),
                            Offset(c.x - 12f, c.y + 7f),
                            Offset(c.x - 12f, c.y - 7f),
                        ),
                        2f,
                    )
                }
                drawPath(hex, lineColor, style = Stroke(width = 1.6f, join = StrokeJoin.Round))
            }
        }
        BeePattern.DOTS -> {
            listOf(
                Offset(24f, 26f) to 3.2f,
                Offset(96f, 26f) to 3.2f,
                Offset(18f, 60f) to 2.6f,
                Offset(102f, 60f) to 2.6f,
                Offset(26f, 94f) to 3.2f,
                Offset(94f, 94f) to 3.2f,
            ).forEach { (center, radius) -> drawCircle(lineColor, radius, center) }
        }
        BeePattern.RAYS -> {
            val targets = listOf(
                Offset(60f, 4f),
                Offset(112f, 30f),
                Offset(112f, 90f),
                Offset(60f, 116f),
                Offset(8f, 90f),
                Offset(8f, 30f),
            )
            targets.forEach { end ->
                drawLine(lineColor, start = Offset(60f, 60f), end = end, strokeWidth = 4f, cap = StrokeCap.Round)
            }
        }
    }
}

private fun DrawScope.drawWings(
    wings: BeeWings,
    anchors: BodyAnchors,
    wingTint: Color,
    accent: Color,
    defaultTint: Boolean,
) {
    if (anchors.isRiso) {
        val fill = if (defaultTint) accent.copy(alpha = 0.58f) else wingTint.copy(alpha = 0.65f)
        translate(left = 4f, top = 4f) {
            drawWingGeometry(wings, anchors.wingY, anchors.wingSpread, fill = fill, stroke = null)
        }
        drawWingGeometry(wings, anchors.wingY, anchors.wingSpread, fill = null, stroke = Graphite)
    } else {
        drawWingGeometry(wings, anchors.wingY, anchors.wingSpread, fill = wingTint, stroke = Graphite)
    }
}

private fun DrawScope.drawWingGeometry(
    wings: BeeWings,
    cy: Float,
    spread: Float,
    fill: Color?,
    stroke: Color?,
) {
    val lx = 60f - spread
    val rx = 60f + spread
    val strokeStyle = Stroke(width = 2.6f, join = StrokeJoin.Round)

    fun oval(cx: Float, y: Float, rxRadius: Float, ryRadius: Float, deg: Float) {
        rotate(deg, pivot = Offset(cx, y)) {
            val topLeft = Offset(cx - rxRadius, y - ryRadius)
            val sz = Size(rxRadius * 2f, ryRadius * 2f)
            if (fill != null) drawOval(fill, topLeft, sz)
            if (stroke != null) drawOval(stroke, topLeft, sz, style = strokeStyle)
        }
    }

    fun shape(path: Path) {
        if (fill != null) drawPath(path, fill)
        if (stroke != null) drawPath(path, stroke, style = strokeStyle)
    }

    when (wings) {
        BeeWings.CLASSIC -> {
            oval(lx, cy, 17f, 11f, -22f)
            oval(rx, cy, 17f, 11f, 22f)
        }
        BeeWings.FLUTTER -> {
            oval(lx, cy - 5f, 16f, 9.5f, -24f)
            oval(lx + 5f, cy + 8f, 11.5f, 7f, -6f)
            oval(rx, cy - 5f, 16f, 9.5f, 24f)
            oval(rx - 5f, cy + 8f, 11.5f, 7f, 6f)
        }
        BeeWings.SHARP -> {
            val left = Path().apply {
                moveTo(lx + 12f, cy)
                lineTo(lx - 16f, cy - 15f)
                lineTo(lx - 10f, cy + 5f)
                lineTo(lx + 10f, cy + 10f)
                close()
            }
            val right = Path().apply {
                moveTo(rx - 12f, cy)
                lineTo(rx + 16f, cy - 15f)
                lineTo(rx + 10f, cy + 5f)
                lineTo(rx - 10f, cy + 10f)
                close()
            }
            shape(left)
            shape(right)
        }
        BeeWings.HEX -> {
            val left = Path().apply {
                addRoundedPolygon(
                    listOf(
                        Offset(lx + 10f, cy - 6f),
                        Offset(lx - 12f, cy - 16f),
                        Offset(lx - 16f, cy + 3f),
                        Offset(lx + 2f, cy + 14f),
                    ),
                    5f,
                )
            }
            val right = Path().apply {
                addRoundedPolygon(
                    listOf(
                        Offset(rx - 10f, cy - 6f),
                        Offset(rx + 12f, cy - 16f),
                        Offset(rx + 16f, cy + 3f),
                        Offset(rx - 2f, cy + 14f),
                    ),
                    5f,
                )
            }
            shape(left)
            shape(right)
        }
        BeeWings.CLOVER -> {
            val left = Path().apply {
                moveTo(lx + 12f, cy + 2f)
                cubicTo(lx - 8f, cy - 22f, lx - 20f, cy - 4f, lx - 9f, cy + 4f)
                cubicTo(lx - 18f, cy + 13f, lx - 4f, cy + 21f, lx + 10f, cy + 9f)
                close()
            }
            val right = Path().apply {
                moveTo(rx - 12f, cy + 2f)
                cubicTo(rx + 8f, cy - 22f, rx + 20f, cy - 4f, rx + 9f, cy + 4f)
                cubicTo(rx + 18f, cy + 13f, rx + 4f, cy + 21f, rx - 10f, cy + 9f)
                close()
            }
            shape(left)
            shape(right)
        }
    }
}

private fun DrawScope.drawStripes(stripes: BeeStripes, topY: Float, wavy: Boolean) {
    when (stripes) {
        BeeStripes.CLASSIC -> {
            if (wavy) {
                val band1 = Path().apply {
                    moveTo(30f, topY + 1f)
                    quadraticTo(60f, topY + 5f, 90f, topY + 1f)
                    lineTo(90f, topY + 8f)
                    quadraticTo(60f, topY + 12f, 30f, topY + 8f)
                    close()
                }
                val band2 = Path().apply {
                    moveTo(30f, topY + 14f)
                    quadraticTo(60f, topY + 17f, 90f, topY + 14f)
                    lineTo(90f, topY + 20f)
                    quadraticTo(60f, topY + 23f, 30f, topY + 20f)
                    close()
                }
                drawPath(band1, Graphite)
                drawPath(band2, Graphite)
            } else {
                drawRect(Graphite, topLeft = Offset(26f, topY), size = Size(68f, 8f))
                drawRect(Graphite, topLeft = Offset(26f, topY + 13f), size = Size(68f, 8f))
            }
        }
        BeeStripes.BOLD -> {
            drawRect(Graphite, topLeft = Offset(26f, topY + 3f), size = Size(68f, 14f))
        }
        BeeStripes.CHEVRON -> {
            val stroke = Stroke(width = 7f, join = StrokeJoin.Round)
            val v1 = Path().apply {
                moveTo(28f, topY - 1f)
                lineTo(60f, topY + 9f)
                lineTo(92f, topY - 1f)
            }
            val v2 = Path().apply {
                moveTo(28f, topY + 12f)
                lineTo(60f, topY + 22f)
                lineTo(92f, topY + 12f)
            }
            drawPath(v1, Graphite, style = stroke)
            drawPath(v2, Graphite, style = stroke)
        }
        BeeStripes.PATCH -> {
            drawRect(Graphite, topLeft = Offset(26f, topY + 12f), size = Size(68f, 8f))
            drawOval(Color(0xFFFBFBF8), topLeft = Offset(47f, topY - 2f), size = Size(26f, 18f))
            drawOval(Graphite, topLeft = Offset(47f, topY - 2f), size = Size(26f, 18f), style = Stroke(width = 2.4f))
        }
    }
}

private fun DrawScope.drawBody(body: BeeBody, stripes: BeeStripes, coat: Color) {
    val outline = Stroke(width = 3f, join = StrokeJoin.Round)
    when (body) {
        BeeBody.PLUSH -> {
            val clip = Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        rect = Rect(33f, 34f, 87f, 96f),
                        cornerRadius = CornerRadius(27f, 27f),
                    ),
                )
            }
            drawPath(clip, coat)
            clipPath(clip) {
                drawStripes(stripes, 70f, wavy = false)
                rotate(-18f, pivot = Offset(47f, 43f)) {
                    drawOval(Color.White.copy(alpha = 0.35f), Offset(39f, 39.2f), Size(16f, 7.6f))
                }
            }
            drawPath(clip, Graphite, style = outline)
        }
        BeeBody.HEXA -> {
            val hex = Path().apply {
                addRoundedPolygon(
                    listOf(
                        Offset(60f, 31f),
                        Offset(86f, 46f),
                        Offset(86f, 79f),
                        Offset(60f, 95f),
                        Offset(34f, 79f),
                        Offset(34f, 46f),
                    ),
                    7f,
                )
            }
            drawPath(hex, coat)
            clipPath(hex) {
                drawStripes(stripes, 69f, wavy = false)
                val sheen = Path().apply {
                    moveTo(60f, 31f)
                    lineTo(86f, 46f)
                    lineTo(60f, 46f)
                    close()
                }
                drawPath(sheen, Color.White.copy(alpha = 0.22f))
            }
            drawPath(hex, Graphite, style = outline)
        }
        BeeBody.FLUFFY -> {
            val tummy = Path().apply { addOval(Rect(32f, 56f, 88f, 98f)) }
            drawPath(tummy, coat)
            clipPath(tummy) { drawStripes(stripes, 75f, wavy = false) }
            drawPath(tummy, Graphite, style = outline)

            // Scalloped cream fuzz collar
            val collarStroke = Stroke(width = 2.5f)
            val puffs = listOf(
                Offset(38f, 67f) to 7.5f,
                Offset(48f, 71f) to 8f,
                Offset(60f, 73f) to 8.5f,
                Offset(72f, 71f) to 8f,
                Offset(82f, 67f) to 7.5f,
            )
            puffs.forEach { (center, r) ->
                drawCircle(Color(0xFFFBFBF8), r, center)
                drawCircle(Graphite, r, center, style = collarStroke)
            }
            drawRoundRect(Color(0xFFFBFBF8), Offset(37f, 57f), Size(46f, 13f), CornerRadius(6f, 6f))

            // Round head
            drawOval(coat, Offset(36f, 29f), Size(48f, 40f))
            drawOval(Graphite, Offset(36f, 29f), Size(48f, 40f), style = outline)
            rotate(-18f, pivot = Offset(48f, 39f)) {
                drawOval(Color.White.copy(alpha = 0.35f), Offset(42f, 36f), Size(12f, 6f))
            }
        }
        BeeBody.RISO -> {
            // Offset print color pass shifted (+4, +4)
            drawRoundRect(coat, Offset(38f, 39f), Size(52f, 58f), CornerRadius(26f, 26f))
            val inkBody = Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        rect = Rect(34f, 35f, 86f, 93f),
                        cornerRadius = CornerRadius(26f, 26f),
                    ),
                )
            }
            clipPath(inkBody) { drawStripes(stripes, 70f, wavy = true) }
            drawPath(inkBody, Graphite, style = outline)
        }
    }
}

private fun DrawScope.drawEyes(eyes: BeeEyes, anchors: BodyAnchors) {
    val s = anchors.faceScale
    val ey = anchors.faceY
    val lx = 60f - 11f * s
    val rx = 60f + 11f * s
    val roundCap = Stroke(width = 2.7f, cap = StrokeCap.Round)

    when (eyes) {
        BeeEyes.SPARKLE -> {
            drawCircle(Graphite, 4.3f * s, Offset(lx, ey))
            drawCircle(Color.White, 1.5f * s, Offset(lx - 1.4f * s, ey - 1.4f * s))
            drawCircle(Graphite, 4.3f * s, Offset(rx, ey))
            drawCircle(Color.White, 1.5f * s, Offset(rx - 1.4f * s, ey - 1.4f * s))
        }
        BeeEyes.HAPPY -> {
            listOf(lx, rx).forEach { x ->
                val arc = Path().apply {
                    moveTo(x - 4.5f * s, ey + 1f)
                    quadraticTo(x, ey - 5f * s, x + 4.5f * s, ey + 1f)
                }
                drawPath(arc, Graphite, style = roundCap)
            }
        }
        BeeEyes.WINK -> {
            drawCircle(Graphite, 3.6f * s, Offset(lx, ey))
            val wink = Path().apply {
                moveTo(rx - 4.5f * s, ey)
                quadraticTo(rx, ey - 4f * s, rx + 4.5f * s, ey)
            }
            drawPath(wink, Graphite, style = roundCap)
        }
        BeeEyes.COOL -> {
            listOf(lx, rx).forEach { x ->
                drawLine(Graphite, Offset(x - 4.5f * s, ey - 1f), Offset(x + 4.5f * s, ey - 1f), strokeWidth = 2.6f, cap = StrokeCap.Round)
                drawCircle(Graphite, 2.1f * s, Offset(x, ey + 1.8f * s))
            }
        }
        BeeEyes.SLEEPY -> {
            listOf(lx, rx).forEach { x ->
                val lid = Path().apply {
                    moveTo(x - 4.5f * s, ey)
                    quadraticTo(x, ey + 4.5f * s, x + 4.5f * s, ey)
                }
                drawPath(lid, Graphite, style = Stroke(width = 2.5f, cap = StrokeCap.Round))
            }
        }
        BeeEyes.FIERCE -> {
            drawLine(Graphite, Offset(lx - 5f * s, ey - 4f * s), Offset(lx + 4f * s, ey - 1.5f * s), strokeWidth = 2.5f, cap = StrokeCap.Round)
            drawCircle(Graphite, 3.2f * s, Offset(lx, ey + 1f))
            drawLine(Graphite, Offset(rx + 5f * s, ey - 4f * s), Offset(rx - 4f * s, ey - 1.5f * s), strokeWidth = 2.5f, cap = StrokeCap.Round)
            drawCircle(Graphite, 3.2f * s, Offset(rx, ey + 1f))
        }
    }
}

private fun DrawScope.drawMouth(mouth: BeeMouth, anchors: BodyAnchors) {
    val s = anchors.faceScale
    val my = anchors.faceY + 8.5f * s
    val stroke = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)

    when (mouth) {
        BeeMouth.SMILE -> {
            val path = Path().apply {
                moveTo(60f - 5.5f * s, my)
                quadraticTo(60f, my + 5.5f * s, 60f + 5.5f * s, my)
            }
            drawPath(path, Graphite, style = stroke)
        }
        BeeMouth.GRIN -> {
            val path = Path().apply {
                moveTo(60f - 7f * s, my - 1f)
                quadraticTo(60f, my + 7.5f * s, 60f + 7f * s, my - 1f)
                close()
            }
            drawPath(path, Color.White)
            drawPath(path, Graphite, style = Stroke(width = 2.2f, join = StrokeJoin.Round))
        }
        BeeMouth.CAT -> {
            val path = Path().apply {
                moveTo(60f - 6f * s, my)
                quadraticTo(60f - 3f * s, my + 4f * s, 60f, my)
                quadraticTo(60f + 3f * s, my + 4f * s, 60f + 6f * s, my)
            }
            drawPath(path, Graphite, style = Stroke(width = 2.3f, cap = StrokeCap.Round))
        }
        BeeMouth.TINY_O -> {
            drawCircle(Graphite, 3.1f * s, Offset(60f, my + 1f))
        }
        BeeMouth.CALM -> {
            drawLine(Graphite, Offset(60f - 4.5f * s, my + 1f), Offset(60f + 4.5f * s, my + 1f), strokeWidth = 2.5f, cap = StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawEyewear(eyewear: BeeEyewear, anchors: BodyAnchors) {
    val s = anchors.faceScale
    val ey = anchors.faceY
    val lx = 60f - 11f * s
    val rx = 60f + 11f * s
    val frame = Stroke(width = 2.3f)

    when (eyewear) {
        BeeEyewear.NONE -> Unit
        BeeEyewear.ROUND -> {
            val r = 8f * s
            drawCircle(Color.White.copy(alpha = 0.28f), r, Offset(lx, ey))
            drawCircle(Graphite, r, Offset(lx, ey), style = frame)
            drawCircle(Color.White.copy(alpha = 0.28f), r, Offset(rx, ey))
            drawCircle(Graphite, r, Offset(rx, ey), style = frame)
            drawLine(Graphite, Offset(lx + r, ey), Offset(rx - r, ey), strokeWidth = 2.3f)
        }
        BeeEyewear.SQUARE -> {
            val w = 17f * s
            val h = 11f * s
            val cr = CornerRadius(2.8f, 2.8f)
            drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(lx - w / 2f, ey - h / 2f), Size(w, h), cr)
            drawRoundRect(Graphite, Offset(lx - w / 2f, ey - h / 2f), Size(w, h), cr, style = frame)
            drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(rx - w / 2f, ey - h / 2f), Size(w, h), cr)
            drawRoundRect(Graphite, Offset(rx - w / 2f, ey - h / 2f), Size(w, h), cr, style = frame)
            drawLine(Graphite, Offset(lx + w / 2f, ey), Offset(rx - w / 2f, ey), strokeWidth = 2.3f)
        }
        BeeEyewear.SHADES -> {
            val w = 18f * s
            val h = 11f * s
            val cr = CornerRadius(3.2f, 3.2f)
            drawRoundRect(Graphite, Offset(lx - w / 2f, ey - h / 2f), Size(w, h), cr)
            drawRoundRect(Graphite, Offset(rx - w / 2f, ey - h / 2f), Size(w, h), cr)
            drawLine(Graphite, Offset(lx + w / 2f, ey - 1.5f * s), Offset(rx - w / 2f, ey - 1.5f * s), strokeWidth = 2.6f)
            drawLine(Color.White, Offset(lx - 5f * s, ey - 2f * s), Offset(lx - 1f * s, ey - 2f * s), strokeWidth = 1.8f, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(rx - 5f * s, ey - 2f * s), Offset(rx - 1f * s, ey - 2f * s), strokeWidth = 1.8f, cap = StrokeCap.Round)
        }
        BeeEyewear.FRECKLES -> {
            val blush = Color(0x80E86A58)
            drawOval(blush, Offset(lx - 10.3f * s, ey + 2.8f * s), Size(9.6f * s, 5.4f * s))
            drawOval(blush, Offset(rx + 0.7f * s, ey + 2.8f * s), Size(9.6f * s, 5.4f * s))
            drawCircle(Graphite, 1f, Offset(lx - 6f * s, ey + 5f * s))
            drawCircle(Graphite, 1f, Offset(lx - 3.5f * s, ey + 6.2f * s))
            drawCircle(Graphite, 1f, Offset(rx + 6f * s, ey + 5f * s))
            drawCircle(Graphite, 1f, Offset(rx + 3.5f * s, ey + 6.2f * s))
        }
    }
}

private fun DrawScope.drawMiniAntennae(ty: Float) {
    val st = Stroke(width = 2.2f, cap = StrokeCap.Round)
    val left = Path().apply {
        moveTo(50f, ty + 1f)
        quadraticTo(46f, ty - 8f, 42f, ty - 9f)
    }
    val right = Path().apply {
        moveTo(70f, ty + 1f)
        quadraticTo(74f, ty - 8f, 78f, ty - 9f)
    }
    drawPath(left, Graphite, style = st)
    drawCircle(Graphite, 2.5f, Offset(41f, ty - 9f))
    drawPath(right, Graphite, style = st)
    drawCircle(Graphite, 2.5f, Offset(79f, ty - 9f))
}

private fun DrawScope.drawHeadgear(headgear: BeeHeadgear, anchors: BodyAnchors, accent: Color) {
    val ty = anchors.headTopY
    val ey = anchors.faceY
    val outline = Stroke(width = 2.5f, join = StrokeJoin.Round, cap = StrokeCap.Round)

    when (headgear) {
        BeeHeadgear.ANTENNAE -> {
            val st = Stroke(width = 2.7f, cap = StrokeCap.Round)
            val left = Path().apply {
                moveTo(49f, ty + 2f)
                quadraticTo(43f, ty - 12f, 37f, ty - 11f)
            }
            val right = Path().apply {
                moveTo(71f, ty + 2f)
                quadraticTo(77f, ty - 12f, 83f, ty - 11f)
            }
            drawPath(left, Graphite, style = st)
            drawCircle(Graphite, 3.6f, Offset(36f, ty - 11f))
            drawPath(right, Graphite, style = st)
            drawCircle(Graphite, 3.6f, Offset(84f, ty - 11f))
        }
        BeeHeadgear.CROWN -> {
            val crown = Path().apply {
                moveTo(46f, ty + 3f)
                lineTo(48f, ty - 11f)
                lineTo(55f, ty - 5f)
                lineTo(60f, ty - 14f)
                lineTo(65f, ty - 5f)
                lineTo(72f, ty - 11f)
                lineTo(74f, ty + 3f)
                close()
            }
            drawPath(crown, Color(0xFFFFD66B))
            drawPath(crown, Graphite, style = outline)
        }
        BeeHeadgear.SPROUT -> {
            drawLine(Graphite, Offset(60f, ty + 2f), Offset(60f, ty - 11f), strokeWidth = 2.6f, cap = StrokeCap.Round)
            val leftLeaf = Path().apply {
                moveTo(60f, ty - 8f)
                quadraticTo(49f, ty - 17f, 46f, ty - 9f)
                quadraticTo(52f, ty - 4f, 60f, ty - 7f)
                close()
            }
            val rightLeaf = Path().apply {
                moveTo(60f, ty - 9f)
                quadraticTo(71f, ty - 18f, 74f, ty - 10f)
                quadraticTo(68f, ty - 5f, 60f, ty - 8f)
                close()
            }
            drawPath(leftLeaf, Color(0xFF6BC47D))
            drawPath(leftLeaf, Graphite, style = Stroke(width = 2.2f, join = StrokeJoin.Round))
            drawPath(rightLeaf, Color(0xFF4FA368))
            drawPath(rightLeaf, Graphite, style = Stroke(width = 2.2f, join = StrokeJoin.Round))
        }
        BeeHeadgear.BEANIE -> {
            val dome = Path().apply {
                moveTo(38f, ty + 8f)
                cubicTo(39f, ty - 11f, 81f, ty - 11f, 82f, ty + 8f)
                close()
            }
            drawPath(dome, accent)
            drawPath(dome, Graphite, style = outline)
            drawRoundRect(Color(0xFFFBFBF8), Offset(35f, ty + 4f), Size(50f, 7f), CornerRadius(3.5f, 3.5f))
            drawRoundRect(Graphite, Offset(35f, ty + 4f), Size(50f, 7f), CornerRadius(3.5f, 3.5f), style = Stroke(width = 2.3f))
            drawCircle(Color(0xFFFBFBF8), 4.5f, Offset(60f, ty - 9f))
            drawCircle(Graphite, 4.5f, Offset(60f, ty - 9f), style = Stroke(width = 2.3f))
        }
        BeeHeadgear.FLOWER -> {
            drawMiniAntennae(ty)
            val cx = 76f
            val cy = ty + 5f
            val petals = listOf(
                Offset(0f, -6f),
                Offset(5.7f, -1.8f),
                Offset(3.5f, 4.8f),
                Offset(-3.5f, 4.8f),
                Offset(-5.7f, -1.8f),
            )
            petals.forEach { d ->
                drawCircle(Color(0xFFFBFBF8), 4f, Offset(cx + d.x, cy + d.y))
                drawCircle(Graphite, 4f, Offset(cx + d.x, cy + d.y), style = Stroke(width = 1.8f))
            }
            drawCircle(accent, 3.6f, Offset(cx, cy))
            drawCircle(Graphite, 3.6f, Offset(cx, cy), style = Stroke(width = 1.8f))
        }
        BeeHeadgear.HEADPHONES -> {
            val ex = anchors.earX
            val band = Path().apply {
                moveTo(ex, ey)
                cubicTo(ex, ty - 13f, 120f - ex, ty - 13f, 120f - ex, ey)
            }
            drawPath(band, Graphite, style = Stroke(width = 4f, cap = StrokeCap.Round))
            val cr = CornerRadius(4f, 4f)
            drawRoundRect(accent, Offset(ex - 4.5f, ey - 7.5f), Size(8.5f, 17f), cr)
            drawRoundRect(Graphite, Offset(ex - 4.5f, ey - 7.5f), Size(8.5f, 17f), cr, style = Stroke(width = 2.3f))
            drawRoundRect(accent, Offset(120f - ex - 4f, ey - 7.5f), Size(8.5f, 17f), cr)
            drawRoundRect(Graphite, Offset(120f - ex - 4f, ey - 7.5f), Size(8.5f, 17f), cr, style = Stroke(width = 2.3f))
        }
        BeeHeadgear.CAP -> {
            val dome = Path().apply {
                moveTo(36f, ty + 7f)
                cubicTo(38f, ty - 10f, 82f, ty - 10f, 84f, ty + 7f)
                close()
            }
            drawPath(dome, accent)
            drawPath(dome, Graphite, style = outline)
            val brim = Path().apply {
                moveTo(33f, ty + 7f)
                lineTo(91f, ty + 7f)
                cubicTo(89f, ty + 2f, 77f, ty + 1f, 60f, ty + 1f)
                cubicTo(43f, ty + 1f, 35f, ty + 3f, 33f, ty + 7f)
                close()
            }
            drawPath(brim, Graphite)
        }
        BeeHeadgear.BERET -> {
            val beret = Path().apply {
                moveTo(34f, ty + 5f)
                cubicTo(32f, ty - 10f, 79f, ty - 14f, 87f, ty + 2f)
                cubicTo(78f, ty + 8f, 44f, ty + 9f, 34f, ty + 5f)
                close()
            }
            drawPath(beret, accent)
            drawPath(beret, Graphite, style = outline)
            drawLine(Graphite, Offset(62f, ty - 9f), Offset(65f, ty - 15f), strokeWidth = 2.6f, cap = StrokeCap.Round)
        }
        BeeHeadgear.HALO -> {
            drawMiniAntennae(ty)
            drawOval(Honey, Offset(43f, ty - 14.8f), Size(34f, 9.6f), style = Stroke(width = 4.5f))
            drawOval(Graphite, Offset(43f, ty - 14.8f), Size(34f, 9.6f), style = Stroke(width = 1.6f))
        }
        BeeHeadgear.BOW -> {
            drawMiniAntennae(ty)
            val cy = ty + 2f
            val leftLoop = Path().apply {
                moveTo(60f, cy)
                lineTo(46f, cy - 7f)
                cubicTo(43f, cy - 2f, 43f, cy + 4f, 47f, cy + 7f)
                close()
            }
            val rightLoop = Path().apply {
                moveTo(60f, cy)
                lineTo(74f, cy - 7f)
                cubicTo(77f, cy - 2f, 77f, cy + 4f, 73f, cy + 7f)
                close()
            }
            drawPath(leftLoop, accent)
            drawPath(leftLoop, Graphite, style = Stroke(width = 2.2f, join = StrokeJoin.Round))
            drawPath(rightLoop, accent)
            drawPath(rightLoop, Graphite, style = Stroke(width = 2.2f, join = StrokeJoin.Round))
            drawCircle(accent, 4f, Offset(60f, cy))
            drawCircle(Graphite, 4f, Offset(60f, cy), style = Stroke(width = 2.2f))
        }
        BeeHeadgear.WIZARD -> {
            drawOval(accent, Offset(35f, ty - 1.5f), Size(50f, 11f))
            drawOval(Graphite, Offset(35f, ty - 1.5f), Size(50f, 11f), style = Stroke(width = 2.4f))
            val cone = Path().apply {
                moveTo(43f, ty + 4f)
                lineTo(57f, ty - 18f)
                lineTo(66f, ty - 14f)
                lineTo(77f, ty + 4f)
                close()
            }
            drawPath(cone, accent)
            drawPath(cone, Graphite, style = outline)
            val ribbon = Path().apply {
                moveTo(44f, ty + 1f)
                quadraticTo(60f, ty + 4f, 76f, ty + 1f)
            }
            drawPath(ribbon, Color(0xFFFFD66B), style = Stroke(width = 3.2f, cap = StrokeCap.Round))
        }
    }
}
