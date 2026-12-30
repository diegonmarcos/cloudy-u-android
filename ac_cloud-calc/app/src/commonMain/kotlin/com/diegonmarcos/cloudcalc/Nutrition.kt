package com.diegonmarcos.cloudcalc

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Convert ▸ Nutrition – Food: food quantities by density, calories and kJ, macros per portion and oven
 * temperatures, in exact decimals (Dec). Every number is read from nutrition.json (generated from USDA FoodData Central
 * by data/usda-extract.py, cited in its `sources`); nothing is typed in here. Pure, so the JVM suite holds each rule.
 */
object Nutrition {
    /** A mass ([perBase] = grams), volume (millilitres) or energy (joules) unit. */
    data class Qty(val name: String, val label: String, val perBase: Dec)
    data class Food(
        val id: String, val name: String, val aliases: List<String>, val fdcId: Int, val usda: String, val portion: String,
        val cupG: Dec, val kcal: Dec, val protein: Dec, val fat: Dec, val carbs: Dec, val fiber: Dec,
    )
    data class Oven(val gas: String, val c: Dec, val f: Dec, val desc: String)
    data class Data(val mass: List<Qty>, val volume: List<Qty>, val energy: List<Qty>, val oven: List<Oven>, val foods: List<Food>, val sources: Map<String, String>) {
        fun food(id: String): Food? = foods.firstOrNull { it.id == id }
        val cupMl: Dec get() = volume.first { it.name == "cup" }.perBase
        /** Mass then volume, the order of the pickers. */
        val quantityUnits: List<Qty> get() = mass + volume
        fun quantityUnit(name: String): Qty? = quantityUnits.firstOrNull { it.name == name }
    }

    /** What a macros line shows for one portion; every amount in grams except [kcal]/[kj]. */
    data class Macros(val grams: Dec, val kcal: Dec, val kj: Dec, val protein: Dec, val fat: Dec, val carbs: Dec, val fiber: Dec)

    private val HUNDRED = Dec(100)
    private val NINE = Dec(9)
    private val FIVE = Dec(5)
    private val THIRTY_TWO = Dec(32)
    private val KCAL_J = Dec("4184")

    /** The bundled table (nutrition.json, in the APK and in the web build). */
    val bundled: Data by lazy { parse(calcResource("nutrition.json")) }

    fun parse(json: String): Data {
        val o = Json.parseToJsonElement(json).jsonObject
        fun JsonObject.text(k: String) = getValue(k).jsonPrimitive.content
        fun JsonObject.num(k: String) = Dec(text(k))
        fun objects(k: String) = o.getValue(k).jsonArray.map { it.jsonObject }
        fun units(key: String, field: String) = objects(key).map { Qty(it.text("name"), it.text("label"), it.num(field)) }
        val src = o.getValue("sources").jsonObject.mapValues { it.value.jsonObject.text("name") }
        val oven = objects("oven").map { Oven(it.text("gas"), it.num("c"), it.num("f"), it.text("desc")) }
        val foods = objects("foods").map { f ->
            Food(
                f.text("id"), f.text("name"), f.getValue("aliases").jsonArray.map { it.jsonPrimitive.content },
                f.text("fdc_id").toInt(), f.text("usda"), f.text("portion"), f.num("cup_g"),
                f.num("kcal"), f.num("protein"), f.num("fat"), f.num("carbs"), f.num("fiber"),
            )
        }
        return Data(units("mass", "g"), units("volume", "ml"), units("energy", "j"), oven, foods, src)
    }

    /** Grams of [x] [unit] of [food]: a mass is itself, a volume weighs its density (cup_g per cup) times the volume. */
    fun grams(d: Data, food: Food, x: Dec, unit: Qty): Dec =
        if (d.mass.any { it.name == unit.name }) x * unit.perBase
        else DataUnits.divide(x * unit.perBase * food.cupG, d.cupMl)

    /** [x] of [from] expressed in [to] for [food]: a mass↔volume conversion goes through the food's density. */
    fun convert(d: Data, food: Food, x: Dec, from: Qty, to: Qty): Dec {
        val g = grams(d, food, x, from)
        return if (d.mass.any { it.name == to.name }) DataUnits.divide(g, to.perBase)
        else DataUnits.divide(DataUnits.divide(g * d.cupMl, food.cupG), to.perBase)
    }

    /** Macros of a portion of [x] [unit] of [food]. */
    fun macros(d: Data, food: Food, x: Dec, unit: Qty): Macros {
        val g = grams(d, food, x, unit)
        fun per(v: Dec) = g * v / HUNDRED
        val kcal = per(food.kcal)
        return Macros(g, kcal, kcal * KCAL_J / Dec(1000), per(food.protein), per(food.fat), per(food.carbs), per(food.fiber))
    }

    /** [x] of energy unit [from] in [to] (kcal = 4184 J exactly). */
    fun energy(x: Dec, from: Qty, to: Qty): Dec = DataUnits.divide(x * from.perBase, to.perBase)

    fun cToF(c: Dec): Dec = c * NINE / FIVE + THIRTY_TWO
    fun fToC(f: Dec): Dec = (f - THIRTY_TWO) * FIVE / NINE

    /** A gas mark as typed: "1/4", "¼", "1/2", "½", "4"; the table row, or null. */
    fun gasRow(d: Data, text: String): Oven? {
        val t = text.trim().replace("¼", "1/4").replace("½", "1/2").replace(" ", "")
        return d.oven.firstOrNull { it.gas == t }
    }

    /** The table row nearest [c] degrees Celsius; a tie goes to the cooler mark. */
    fun nearestGas(d: Data, c: Dec): Oven = d.oven.minWithOrNull(compareBy<Oven>({ (it.c - c).abs() }, { it.c }))!!

    /** Display: 4 significant digits, no trailing zeros, no exponent (1 cup flour = 4.409 oz). */
    fun show(x: Dec): String = if (x.signum() == 0) "0" else x.significant(4).strip().toPlainString()

    /** Display for macros and energy: one decimal, no trailing zeros. */
    fun show1(x: Dec): String = x.round(1).strip().toPlainString()
}

/** [ConvertSearch.index] over the whole Nutrition table. */
fun ConvertSearch.index(modes: List<Declarations.Mode>, food: Nutrition.Data?): List<ConvertSearch.Entry> =
    index(modes, food?.foods.orEmpty().map { ConvertSearch.Food(it.id, it.name, it.aliases) })
