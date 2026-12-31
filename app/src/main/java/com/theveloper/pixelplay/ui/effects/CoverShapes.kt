package com.theveloper.pixelplay.ui.effects

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.theveloper.pixelplay.data.preferences.CoverShape

/** A Material shape. One is shared by all the covers in a list, which are the same size. */
private class PolygonShape(polygon: RoundedPolygon) : Shape {
    // MaterialShapes fill a unit box.
    private val unit = polygon.toPath().asComposePath()
    private var last: Pair<Size, Outline>? = null

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        last?.let { (lastSize, outline) -> if (lastSize == size) return outline }
        val path = Path().apply {
            addPath(unit)
            transform(Matrix().apply { scale(size.width, size.height) })
        }
        return Outline.Generic(path).also { last = size to it }
    }
}

private val shapes = mutableMapOf<CoverShape, Shape>()

/** Null for [CoverShape.DEFAULT], where every list keeps the shape it was designed with. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun CoverShape.shape(): Shape? = when (this) {
    CoverShape.DEFAULT -> null
    CoverShape.CIRCLE -> CircleShape
    CoverShape.SQUARE -> RectangleShape
    else -> synchronized(shapes) {
        shapes.getOrPut(this) {
            PolygonShape(
                when (this) {
                    CoverShape.COOKIE -> MaterialShapes.Cookie9Sided
                    CoverShape.CLOVER -> MaterialShapes.Clover4Leaf
                    CoverShape.FLOWER -> MaterialShapes.Flower
                    CoverShape.SUNNY -> MaterialShapes.Sunny
                    CoverShape.PUFFY -> MaterialShapes.Puffy
                    CoverShape.GEM -> MaterialShapes.Gem
                    else -> MaterialShapes.Heart
                }
            )
        }
    }
}

/** What the mini player's cover is cut to, one per song. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
val SongCuts: List<RoundedPolygon> by lazy {
    listOf(
        MaterialShapes.Circle, MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny,
        MaterialShapes.Cookie6Sided, MaterialShapes.Flower, MaterialShapes.Puffy, MaterialShapes.Cookie12Sided,
    )
}
