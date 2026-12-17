package tn.cruisetunisie.ui.events.create

import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.google.android.material.color.MaterialColors
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.infowindow.MarkerInfoWindow
import tn.cruisetunisie.R
import tn.cruisetunisie.core.EventDraft
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.PolylineCodec
import tn.cruisetunisie.data.local.entities.EventType
import kotlin.math.roundToInt

/**
 * osmdroid side of the "places" step: long press listener, then the draft drawn as markers
 * (start red dot or car meet blue pin, amber stops, hollow red destination ring) and the red 6dp route.
 */
class PlacesMapController(
    private val map: MapView,
    onLongPress: (GeoPoint) -> Unit,
) {
    private val density = map.resources.displayMetrics.density
    private val red = MaterialColors.getColor(map, androidx.appcompat.R.attr.colorPrimary)
    private val amber = MaterialColors.getColor(map, R.attr.colorAccentAmber)
    private val surface = MaterialColors.getColor(map, com.google.android.material.R.attr.colorSurface)

    private val startIcon: Drawable = dot(START_DP, fill = red, strokeDp = 3f, stroke = surface)
    private val stopIcon: Drawable = dot(STOP_DP, fill = amber, strokeDp = 2f, stroke = surface)
    private val endIcon: Drawable = dot(END_DP, fill = surface, strokeDp = 4f, stroke = red)
    private val meetIcon: Drawable = meetPin()

    init {
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.setTilesScaledToDpi(true)
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        map.overlays.add(
            MapEventsOverlay(object : MapEventsReceiver {
                override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false
                override fun longPressHelper(p: GeoPoint?): Boolean {
                    if (p == null) return false
                    onLongPress(p)
                    return true
                }
            }),
        )
    }

    fun moveTo(point: LatLng, zoom: Double) {
        map.controller.setZoom(zoom)
        map.controller.setCenter(GeoPoint(point.lat, point.lng))
    }

    fun center(): LatLng = LatLng(map.mapCenter.latitude, map.mapCenter.longitude)

    fun zoom(): Double = map.zoomLevelDouble

    /** Redraws the draft. The long press overlay (index 0) is kept. */
    fun render(draft: EventDraft) {
        while (map.overlays.size > 1) map.overlays.removeAt(map.overlays.size - 1)
        val isMeet = draft.type == EventType.CAR_MEET

        draft.route?.takeIf { !isMeet }?.let { route ->
            val line = Polyline(map)
            line.setPoints(PolylineCodec.decode(route.polyline).map { GeoPoint(it.lat, it.lng) })
            line.outlinePaint.apply {
                color = red
                strokeWidth = ROUTE_WIDTH_DP * density
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                isAntiAlias = true
            }
            line.infoWindow = null
            map.overlays.add(line)
        }
        if (!isMeet) {
            draft.waypoints.forEach { addMarker(it.lat, it.lng, it.label, stopIcon, bottomAnchor = false) }
            draft.destination?.let { addMarker(it.lat, it.lng, it.label, endIcon, bottomAnchor = false) }
        }
        draft.meeting?.let {
            if (isMeet) addMarker(it.lat, it.lng, it.label, meetIcon, bottomAnchor = true)
            else addMarker(it.lat, it.lng, it.label, startIcon, bottomAnchor = false)
        }
        map.invalidate()
    }

    private fun addMarker(lat: Double, lng: Double, label: String, icon: Drawable, bottomAnchor: Boolean) {
        val marker = Marker(map)
        marker.position = GeoPoint(lat, lng)
        marker.title = label
        marker.setIcon(icon)
        marker.setAnchor(Marker.ANCHOR_CENTER, if (bottomAnchor) Marker.ANCHOR_BOTTOM else Marker.ANCHOR_CENTER)
        marker.setInfoWindow(null as MarkerInfoWindow?)
        marker.setOnMarkerClickListener { _, _ -> true }
        map.overlays.add(marker)
    }

    private fun dot(sizeDp: Int, fill: Int, strokeDp: Float, stroke: Int): Drawable {
        val px = (sizeDp * density).roundToInt()
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke((strokeDp * density).roundToInt(), stroke)
            setSize(px, px)
        }
    }

    /** The design's blue car meet pin, enlarged for the map. */
    private fun meetPin(): Drawable {
        val source = checkNotNull(ContextCompat.getDrawable(map.context, R.drawable.meet_pin))
        val width = (PIN_WIDTH_DP * density).roundToInt()
        val height = (PIN_HEIGHT_DP * density).roundToInt()
        return BitmapDrawable(map.resources, source.toBitmap(width, height))
    }

    private companion object {
        const val START_DP = 18
        const val STOP_DP = 14
        const val END_DP = 20
        const val PIN_WIDTH_DP = 28
        const val PIN_HEIGHT_DP = 35
        const val ROUTE_WIDTH_DP = 6f
    }
}
