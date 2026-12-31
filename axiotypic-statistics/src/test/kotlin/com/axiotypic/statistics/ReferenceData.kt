package com.axiotypic.statistics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/** Reads a file of reference values from axiotypic-dotnet. */
internal fun readReference(name: String): JsonObject =
    Json.parseToJsonElement(File("../test-data/axiotypic-dotnet/$name").readText()).jsonObject

internal fun JsonObject.number(name: String): Double = getValue(name).jsonPrimitive.double

internal fun JsonObject.numbers(name: String): List<Double> = getValue(name).jsonArray.map { it.jsonPrimitive.double }

internal fun JsonObject.objects(name: String): List<JsonObject> = getValue(name).jsonArray.map { it.jsonObject }

internal val JsonObject.name: String get() = getValue("name").jsonPrimitive.content
