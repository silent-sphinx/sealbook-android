package com.sealbook.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * The four corner radii the app uses, matching the web's `rounded-md`, `-lg`,
 * `-xl` and `-full`. Anything else is a sign a screen is inventing its own.
 */
object Radius {
    /** In-row controls, chips and ticks. */
    val Sm = RoundedCornerShape(6.dp)

    /** Buttons, fields and list rows. */
    val Md = RoundedCornerShape(8.dp)

    /** Floating surfaces: dialogs, sheets, menus and cards. */
    val Lg = RoundedCornerShape(12.dp)

    /** Avatars, dots and switches. */
    val Full = CircleShape
}

/** Material's own components (dialogs, menus, sheets) follow the same scale. */
val SealbookShapes = Shapes(
    extraSmall = Radius.Sm,
    small = Radius.Md,
    medium = Radius.Lg,
    large = Radius.Lg,
    extraLarge = Radius.Lg,
)
