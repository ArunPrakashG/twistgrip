package com.arunprakashg.pitwall.ui.map

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Point

/** MapLibre needs its native library; without it (Robolectric, an unsupported ABI) we draw a plain card. */
object MapSupport {
    private var checked: Boolean? = null

    fun available(context: Context): Boolean = checked ?: runCatching {
        System.loadLibrary("maplibre")
        MapLibre.getInstance(context.applicationContext)
        true
    }.getOrElse { false }.also { checked = it }

    const val STYLE = "asset://map/night-circuit.json"
}

/**
 * A pin on the Night Circuit map, from OpenFreeMap tiles (free, no key). The map follows the
 * screen's lifecycle so it stops drawing when the screen is gone.
 */
@Composable
fun SpotMap(lat: Double, lon: Double, description: String, modifier: Modifier = Modifier, shape: Shape = Shapes.card, bottomInsetPx: Int = 0) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val semantics = Modifier.semantics { contentDescription = description }.testTag("spot-map")
    if (!remember { MapSupport.available(context) }) {
        Box(modifier.clip(shape).background(c.bg1).then(semantics), contentAlignment = Alignment.Center) {
            BasicText("%.5f, %.5f".format(lat, lon), style = Pitwall.type.label.copy(color = c.text2))
        }
        return
    }
    val accent = c.accent.toArgb()
    val ink = c.bg0.toArgb()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember {
        MapView(context).apply {
            onCreate(null)
            getMapAsync { map ->
                map.uiSettings.apply {
                    isCompassEnabled = false
                    isLogoEnabled = false
                    isRotateGesturesEnabled = false
                }
                // Keep the pin clear of whatever covers the bottom of the map.
                map.setPadding(0, 0, 0, bottomInsetPx)
                map.cameraPosition = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(15.5).build()
                map.setStyle(
                    Style.Builder().fromUri(MapSupport.STYLE)
                        .withSource(GeoJsonSource("spot", Point.fromLngLat(lon, lat)))
                        .withLayer(
                            CircleLayer("spot-halo", "spot").withProperties(
                                PropertyFactory.circleRadius(22f), PropertyFactory.circleColor(accent), PropertyFactory.circleOpacity(0.18f),
                            ),
                        )
                        .withLayer(
                            CircleLayer("spot-pin", "spot").withProperties(
                                PropertyFactory.circleRadius(8f), PropertyFactory.circleColor(accent),
                                PropertyFactory.circleStrokeColor(ink), PropertyFactory.circleStrokeWidth(3f),
                            ),
                        ),
                )
            }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.onPause(); view.onStop(); view.onDestroy()
        }
    }
    AndroidView({ view }, modifier.clip(shape).then(semantics))
}
