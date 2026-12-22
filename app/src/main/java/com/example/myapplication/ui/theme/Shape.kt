package com.example.myapplication.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val AppMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(AppShapes.smallControl),
    small = RoundedCornerShape(AppShapes.input),
    medium = RoundedCornerShape(AppShapes.card),
    large = RoundedCornerShape(AppShapes.largeContainer),
    extraLarge = RoundedCornerShape(AppShapes.bottomSheetTop)
)

val BottomSheetShape = RoundedCornerShape(
    topStart = 28.dp,
    topEnd = 28.dp,
    bottomStart = 0.dp,
    bottomEnd = 0.dp
)
