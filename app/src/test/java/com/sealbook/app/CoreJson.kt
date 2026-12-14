package com.sealbook.app

import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Constructor
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import kotlin.reflect.full.primaryConstructor

/**
 * Converts between the fixtures' snake_case JSON and core's generated records,
 * so a case table needs no per-type mapper. Records are read and built through
 * their fields and canonical constructor.
 */
object CoreJson {

    private fun snake(name: String) = name.replace(Regex("([A-Z])")) { "_" + it.value.lowercase() }

    private fun fieldsOf(type: Class<*>) =
        type.declaredFields.filter { !Modifier.isStatic(it.modifiers) }

    private fun isRecord(type: Class<*>) = type.name.startsWith("uniffi.sealbook_core.") && !type.isEnum

    private fun isUnsigned(type: Class<*>) = type.name in
        setOf("kotlin.UInt", "kotlin.ULong", "kotlin.UShort", "kotlin.UByte")

    /** A record as plain maps, lists and scalars. */
    fun tree(value: Any?): Any? = when {
        value == null -> null
        value is String || value is Boolean -> value
        value is Number -> value.toLong()
        value is List<*> -> value.map { tree(it) }
        value is Map<*, *> -> value.entries.associate { it.key as String to tree(it.value) }
        value.javaClass.isEnum -> value.toString().lowercase()
        isUnsigned(value.javaClass) -> value.toString().toLong()
        isRecord(value.javaClass) -> fieldsOf(value.javaClass).associate { field ->
            field.isAccessible = true
            snake(field.name) to tree(field.get(value))
        }
        else -> error("no tree for ${value.javaClass}")
    }

    /** Drops what serde leaves out: null keys, empty lists and false flags. */
    fun canon(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> value.keys().asSequence().associateWith { canon(value.get(it)) }.let(::pruned)
        is Map<*, *> -> value.entries.associate { it.key as String to canon(it.value) }.let(::pruned)
        is JSONArray -> (0 until value.length()).map { canon(value.get(it)) }
        is List<*> -> value.map { canon(it) }
        is Number -> if (value.toDouble() % 1.0 == 0.0) value.toLong() else value.toDouble()
        else -> value
    }

    private fun pruned(map: Map<String, Any?>): Map<String, Any?> =
        map.filterValues { it != null && it != false && !(it is List<*> && it.isEmpty()) }.toSortedMap()

    fun <T> build(type: Class<T>, json: Any?): T {
        @Suppress("UNCHECKED_CAST")
        return convert(type, type, json) as T
    }

    private fun convert(type: Class<*>, generic: Type, json: Any?): Any? {
        if (json == null || json == JSONObject.NULL) return when {
            List::class.java.isAssignableFrom(type) -> emptyList<Any>()
            type == Boolean::class.javaPrimitiveType -> false
            else -> null
        }
        return when {
            type == String::class.java -> json as String
            type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType -> json as Boolean
            type == Int::class.javaPrimitiveType || type == Int::class.javaObjectType -> (json as Number).toInt()
            type == Long::class.javaPrimitiveType || type == Long::class.javaObjectType -> (json as Number).toLong()
            type == Double::class.javaPrimitiveType || type == Double::class.javaObjectType -> (json as Number).toDouble()
            type == UInt::class.java -> (json as Number).toInt().toUInt()
            type == ULong::class.java -> (json as Number).toLong().toULong()
            type == UShort::class.java -> (json as Number).toInt().toUShort()
            type == UByte::class.java -> (json as Number).toInt().toUByte()
            type.isEnum -> type.enumConstants.first { it.toString().equals(json as String, ignoreCase = true) }
            List::class.java.isAssignableFrom(type) -> {
                val element = (generic as ParameterizedType).actualTypeArguments[0]
                val array = json as JSONArray
                (0 until array.length()).map { convert(rawOf(element), element, array.get(it)) }
            }
            isRecord(type) -> record(type, json as JSONObject)
            else -> error("no conversion to $type")
        }
    }

    private fun rawOf(type: Type): Class<*> = when (type) {
        is Class<*> -> type
        is ParameterizedType -> type.rawType as Class<*>
        else -> error("unsupported type $type")
    }

    private fun record(type: Class<*>, json: JSONObject): Any {
        val fields = fieldsOf(type)
        val constructor: Constructor<*> = type.declaredConstructors.first { it.parameterCount == fields.size }
            .also { it.isAccessible = true }
        val required = type.kotlin.primaryConstructor?.parameters.orEmpty()
            .filter { !it.type.isMarkedNullable }.mapNotNull { it.name }.toSet()
        val args = constructor.genericParameterTypes.mapIndexed { index, generic ->
            val name = fields[index].name
            val value = convert(rawOf(generic), generic, json.opt(snake(name)))
            // A missing string core reads with #[serde(default)] arrives as "".
            if (value == null && rawOf(generic) == String::class.java && name in required) "" else value
        }
        return constructor.newInstance(*args.toTypedArray())
    }
}
