package com.tanb.alarmclock.data

import org.json.JSONArray
import org.json.JSONObject

/** A single condition in the repeat configuration */
data class RepeatCondition(
    val type: String,   // WORKDAY, HOLIDAY, LAST_REST, BEFORE_REST, NTH_WORKDAY, DAY_OF_WEEK, SHIFT
    val mode: String,   // YES, NO, IGNORE
    val param: Int = 0  // N days, day bitmask, or shift config
)

/** Full repeat configuration: list of conditions + AND/OR logic */
data class RepeatConfig(
    val conditions: List<RepeatCondition>,
    val andOr: String = "AND"  // "AND" or "OR"
) {
    companion object {
        const val AND = "AND"
        const val OR = "OR"
    }
}

/** JSON serializer using Android's built-in org.json */
object RepeatConfigSerializer {

    private const val KEY_CONDITIONS = "conditions"
    private const val KEY_AND_OR = "andOr"
    private const val KEY_TYPE = "type"
    private const val KEY_MODE = "mode"
    private const val KEY_PARAM = "param"

    fun toJson(config: RepeatConfig): String {
        val root = JSONObject()
        root.put(KEY_AND_OR, config.andOr)
        val arr = JSONArray()
        for (c in config.conditions) {
            val obj = JSONObject()
            obj.put(KEY_TYPE, c.type)
            obj.put(KEY_MODE, c.mode)
            obj.put(KEY_PARAM, c.param)
            arr.put(obj)
        }
        root.put(KEY_CONDITIONS, arr)
        return root.toString()
    }

    fun fromJson(json: String): RepeatConfig? {
        if (json.isBlank()) return null
        return try {
            val root = JSONObject(json)
            val andOr = root.optString(KEY_AND_OR, "AND")
            val arr = root.optJSONArray(KEY_CONDITIONS)
            val conditions = mutableListOf<RepeatCondition>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    conditions.add(RepeatCondition(
                        type = obj.getString(KEY_TYPE),
                        mode = obj.getString(KEY_MODE),
                        param = obj.optInt(KEY_PARAM, 0)
                    ))
                }
            }
            RepeatConfig(conditions = conditions, andOr = andOr)
        } catch (e: Exception) {
            null
        }
    }

    /** Parse a single condition from a JSON string (used for backward compat) */
    fun parseConfig(json: String): RepeatConfig = fromJson(json) ?: RepeatConfig(emptyList(), "AND")

    /** Check if a config has any active condition */
    fun isActive(config: RepeatConfig): Boolean =
        config.conditions.any { it.mode != "IGNORE" }
}
