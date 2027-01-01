package com.nkdraw.overlay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot

enum class Tool(val label: String) {
    SELECT("Move"),
    LINE("Line"),
    CIRCLE("Circle")
}

enum class OverlayMode(val label: String) {
    EDIT("EDIT"),
    PLAY("PLAY"),
    PASS_SOUND("PASS"),
    LOCK("LOCK")
}

enum class SoundType(val label: String, val spokenText: String?) {
    NONE("Off", null),
    LONG("Long", "Long"),
    MEDIUM("Medium", "Medium"),
    SHORT("Short", "Short");

    companion object {
        fun fromName(raw: String?): SoundType =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

enum class ShapeKind {
    LINE,
    CIRCLE;

    companion object {
        fun fromName(raw: String?): ShapeKind =
            entries.firstOrNull { it.name == raw } ?: LINE
    }
}

/**
 * For [ShapeKind.LINE], `(x1, y1)` and `(x2, y2)` are the endpoints.
 * For [ShapeKind.CIRCLE], `(x1, y1)` is the center and `(x2, y2)` is the radius handle point.
 */
data class ShapeItem(
    val id: Int,
    val kind: ShapeKind,
    val name: String,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val color: Int,
    val strokeWidth: Float,
    val sound: SoundType = SoundType.NONE
) {
    val radius: Float get() = hypot(x2 - x1, y2 - y1)

    fun badgeText(): String =
        if (sound == SoundType.NONE) name else "$name \u2022 ${sound.label.uppercase()}"

    fun translated(dx: Float, dy: Float): ShapeItem =
        copy(x1 = x1 + dx, y1 = y1 + dy, x2 = x2 + dx, y2 = y2 + dy)

    fun scaled(sx: Float, sy: Float): ShapeItem =
        copy(
            x1 = x1 * sx,
            y1 = y1 * sy,
            x2 = x2 * sx,
            y2 = y2 * sy
        )
}

data class SavedShapes(
    val shapes: List<ShapeItem>,
    val nextId: Int,
    val canvasWidth: Int,
    val canvasHeight: Int,
    val showLabels: Boolean,
    val shapeAlpha: Float = 0.70f
)

object ShapeStorage {
    private const val PREFS_NAME = "nk_draw_shapes_v2"
    private const val KEY_PAYLOAD = "payload"

    fun save(
        context: Context,
        shapes: List<ShapeItem>,
        nextId: Int,
        canvasWidth: Int,
        canvasHeight: Int,
        showLabels: Boolean,
        shapeAlpha: Float = 0.70f
    ) {
        val arr = JSONArray()
        shapes.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("kind", s.kind.name)
                put("name", s.name)
                put("x1", s.x1.toDouble())
                put("y1", s.y1.toDouble())
                put("x2", s.x2.toDouble())
                put("y2", s.y2.toDouble())
                put("color", s.color)
                put("strokeWidth", s.strokeWidth.toDouble())
                put("sound", s.sound.name)
            })
        }
        val root = JSONObject().apply {
            put("nextId", nextId)
            put("w", canvasWidth)
            put("h", canvasHeight)
            put("showLabels", showLabels)
            put("alpha", shapeAlpha.toDouble())
            put("shapes", arr)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PAYLOAD, root.toString())
            .apply()
    }

    fun load(context: Context): SavedShapes? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PAYLOAD, null) ?: return null
        return try {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("shapes") ?: JSONArray()
            val shapes = ArrayList<ShapeItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                shapes.add(
                    ShapeItem(
                        id = o.getInt("id"),
                        kind = ShapeKind.fromName(o.optString("kind")),
                        name = o.optString("name", "S${i + 1}"),
                        x1 = o.getDouble("x1").toFloat(),
                        y1 = o.getDouble("y1").toFloat(),
                        x2 = o.getDouble("x2").toFloat(),
                        y2 = o.getDouble("y2").toFloat(),
                        color = o.optInt("color", Neon.CYAN),
                        strokeWidth = o.optDouble("strokeWidth", 8.0).toFloat(),
                        sound = SoundType.fromName(o.optString("sound"))
                    )
                )
            }
            SavedShapes(
                shapes = shapes,
                nextId = root.optInt("nextId", (shapes.maxOfOrNull { it.id } ?: 0) + 1),
                canvasWidth = root.optInt("w", 0),
                canvasHeight = root.optInt("h", 0),
                showLabels = root.optBoolean("showLabels", true),
                shapeAlpha = root.optDouble("alpha", 0.70).toFloat().coerceIn(0.15f, 1f)
            )
        } catch (_: Exception) {
            null
        }
    }
}
