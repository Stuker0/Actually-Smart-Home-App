package com.actuallysmarthome.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The phone app's own icons (same path data as its vector drawables), so no icon library is needed. */
object Icons {
    val refresh = icon("M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z")
    val schedule = icon("M22,5.72l-4.6,-3.86 -1.29,1.53 4.6,3.86L22,5.72zM7.88,3.39L6.6,1.86 2,5.71l1.29,1.53 4.59,-3.85zM12.5,8L11,8v6l4.75,2.85 0.75,-1.23 -4,-2.37L12.5,8zM12,4c-4.97,0 -9,4.03 -9,9s4.02,9 9,9c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9zM12,20c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z")
    val add = icon("M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z")
    val back = icon("M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z")
    val power = icon("M13,3h-2v10h2L13,3zM17.83,5.17l-1.42,1.42C17.99,7.86 19,9.81 19,12c0,3.87 -3.13,7 -7,7s-7,-3.13 -7,-7c0,-2.19 1.01,-4.14 2.58,-5.42L6.17,5.17C4.23,6.82 3,9.26 3,12c0,4.97 4.03,9 9,9s9,-4.03 9,-9c0,-2.74 -1.23,-5.18 -3.17,-6.83z")
    val bulb = icon("M12,2C8.1,2 5,5.1 5,9C5,11.4 6.2,13.5 8,14.7L8,17L16,17L16,14.7C17.8,13.5 19,11.4 19,9C19,5.1 15.9,2 12,2ZM9,19L15,19L15,20.5L9,20.5ZM10,21.5L14,21.5L14,22.5L10,22.5Z")
    val home = icon("M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z")
    val pin = icon("M16,9V4l1,0c0.55,0 1,-0.45 1,-1v0c0,-0.55 -0.45,-1 -1,-1H7C6.45,2 6,2.45 6,3v0c0,0.55 0.45,1 1,1l1,0v5c0,1.66 -1.34,3 -3,3h0v2h5.97v7l1,1l1,-1v-7H19v-2h0C17.34,12 16,10.66 16,9z")
    val expand = icon("M21,11V3h-8l3.29,3.29l-10,10L3,13v8h8l-3.29,-3.29l10,-10L21,11z")
    val shrink = icon("M22,3.41l-5.29,5.29L20,12h-8V4l3.29,3.29L20.59,2L22,3.41z M3.41,22l5.29,-5.29L12,20v-8H4l3.29,3.29L2,20.59L3.41,22z")
    val more = icon("M16.59,8.59L12,13.17 7.41,8.59 6,10l6,6 6,-6z")
    val less = icon("M12,8l-6,6 1.41,1.41L12,10.83l4.59,4.58L18,14z")
    val theatre = icon("M21,3H3C1.9,3 1,3.9 1,5v12c0,1.1 0.9,2 2,2h5v2h8v-2h5c1.1,0 1.99,-0.9 1.99,-2L23,5c0,-1.1 -0.9,-2 -2,-2zM21,17H3V5h18v12z")

    /** The app icon: the amber bulb from the phone's launcher icon. */
    val app = ImageVector.Builder("app", 108.dp, 108.dp, 108f, 108f)
        .addPath(addPathNodes("M54,30C43,30 35,38.5 35,49C35,56 38.5,61 43,64.5L43,70L65,70L65,64.5C69.5,61 73,56 73,49C73,38.5 65,30 54,30Z"), fill = SolidColor(Color(0xFFFFC857)))
        .addPath(addPathNodes("M45,73L63,73L63,76L45,76ZM47,79L61,79L61,82L47,82Z"), fill = SolidColor(Color(0xFFE0E0E0)))
        .build()

    private fun icon(path: String) = ImageVector.Builder(path.take(8), 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.White))
        .build()
}
