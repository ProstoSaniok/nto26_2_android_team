package ru.nto.guestmanagement.mobile.ui.details

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
internal fun LoadingStrip(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "Loading strip")
    val position by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "Loading strip position",
    )

    Canvas(modifier.fillMaxWidth().height(4.dp).progressSemantics()) {
        val segmentWidth = size.width / 3
        drawRect(Color(0xFFCBCDC8))
        drawRect(
            color = Color(0xFF3B3B3B),
            topLeft = Offset((size.width - segmentWidth) * position, 0f),
            size = Size(segmentWidth, size.height),
        )
    }
}
