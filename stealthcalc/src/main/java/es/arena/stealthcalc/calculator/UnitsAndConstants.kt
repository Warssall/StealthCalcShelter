/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Unit conversion engine: categories, linear factor units (with offset for temperatures) and
 * human readable formatting.  All factors are exact decimals where the definition is exact
 * (e.g. 1 in = 0.0254 m) and high precision otherwise.
 */
package es.arena.stealthcalc.calculator

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

data class UnitDef(
    val id: String,
    val symbol: String,
    /** Value of one unit expressed in the category's base unit. */
    val factor: BigDecimal,
    /** Offset applied after scaling (temperature conversion: base = value * factor + offset). */
    val offset: BigDecimal = BigDecimal.ZERO,
)

data class UnitCategory(
    val id: String,
    val displayName: String,
    val baseUnit: UnitDef,
    val units: List<UnitDef>,
)

object UnitConverter {

    private fun d(s: String) = BigDecimal(s)

    val categories: List<UnitCategory> by lazy {
        listOf(
            UnitCategory(
                "length", "Longitud", UnitDef("m", "m", d("1")),
                listOf(
                    UnitDef("nm", "nm", d("1E-9")),
                    UnitDef("µm", "µm", d("1E-6")),
                    UnitDef("mm", "mm", d("0.001")),
                    UnitDef("cm", "cm", d("0.01")),
                    UnitDef("dm", "dm", d("0.1")),
                    UnitDef("m", "m", d("1")),
                    UnitDef("km", "km", d("1000")),
                    UnitDef("in", "in", d("0.0254")),
                    UnitDef("ft", "ft", d("0.3048")),
                    UnitDef("yd", "yd", d("0.9144")),
                    UnitDef("mi", "mi", d("1609.344")),
                    UnitDef("nmi", "nmi", d("1852")),
                    UnitDef("ly", "ly", d("9460730472580800")),
                    UnitDef("au", "au", d("149597870700"))
                )
            ),
            UnitCategory(
                "mass", "Masa", UnitDef("kg", "kg", d("1")),
                listOf(
                    UnitDef("µg", "µg", d("1E-9")),
                    UnitDef("mg", "mg", d("1E-6")),
                    UnitDef("g", "g", d("0.001")),
                    UnitDef("kg", "kg", d("1")),
                    UnitDef("t", "t", d("1000")),
                    UnitDef("oz", "oz", d("0.028349523125")),
                    UnitDef("lb", "lb", d("0.45359237")),
                    UnitDef("st", "st", d("6.35029318")),
                    UnitDef("ct", "ct", d("0.0002"))
                )
            ),
            UnitCategory(
                "temperature", "Temperatura", UnitDef("K", "K", d("1")),
                listOf(
                    UnitDef("C", "°C", d("1"), d("273.15")),
                    UnitDef("F", "°F", d("0.5555555555555555555555555555556"), d("255.3722222222222222222222222222")),
                    UnitDef("K", "K", d("1")),
                    UnitDef("R", "°R", d("0.5555555555555555555555555555556"))
                )
            ),
            UnitCategory(
                "time", "Tiempo", UnitDef("s", "s", d("1")),
                listOf(
                    UnitDef("ns", "ns", d("1E-9")),
                    UnitDef("µs", "µs", d("1E-6")),
                    UnitDef("ms", "ms", d("1E-3")),
                    UnitDef("s", "s", d("1")),
                    UnitDef("min", "min", d("60")),
                    UnitDef("h", "h", d("3600")),
                    UnitDef("d", "d", d("86400")),
                    UnitDef("wk", "sem", d("604800")),
                    UnitDef("yr", "año", d("31557600"))
                )
            ),
            UnitCategory(
                "area", "Área", UnitDef("m2", "m²", d("1")),
                listOf(
                    UnitDef("mm2", "mm²", d("1E-6")),
                    UnitDef("cm2", "cm²", d("1E-4")),
                    UnitDef("m2", "m²", d("1")),
                    UnitDef("km2", "km²", d("1E6")),
                    UnitDef("ha", "ha", d("10000")),
                    UnitDef("acre", "acre", d("4046.8564224")),
                    UnitDef("in2", "in²", d("0.00064516")),
                    UnitDef("ft2", "ft²", d("0.09290304")),
                    UnitDef("mi2", "mi²", d("2589988.110336"))
                )
            ),
            UnitCategory(
                "volume", "Volumen", UnitDef("m3", "m³", d("1")),
                listOf(
                    UnitDef("ml", "mL", d("1E-6")),
                    UnitDef("l", "L", d("0.001")),
                    UnitDef("m3", "m³", d("1")),
                    UnitDef("cm3", "cm³", d("1E-6")),
                    UnitDef("gal", "gal", d("0.003785411784")),
                    UnitDef("qt", "qt", d("0.000946352946")),
                    UnitDef("pt", "pt", d("0.000473176473")),
                    UnitDef("cup", "taza", d("0.0002365882365")),
                    UnitDef("floz", "fl oz", d("0.0000295735295625")),
                    UnitDef("tbsp", "cda", d("0.00001478676478125")),
                    UnitDef("tsp", "cdta", d("0.00000492892159375"))
                )
            ),
            UnitCategory(
                "speed", "Velocidad", UnitDef("mps", "m/s", d("1")),
                listOf(
                    UnitDef("mps", "m/s", d("1")),
                    UnitDef("kph", "km/h", d("0.2777777777777777777777777777778")),
                    UnitDef("mph", "mph", d("0.44704")),
                    UnitDef("kn", "kn", d("0.5144444444444444444444444444444")),
                    UnitDef("c", "c", d("299792458"))
                )
            ),
            UnitCategory(
                "energy", "Energía", UnitDef("j", "J", d("1")),
                listOf(
                    UnitDef("j", "J", d("1")),
                    UnitDef("kj", "kJ", d("1000")),
                    UnitDef("cal", "cal", d("4.184")),
                    UnitDef("kcal", "kcal", d("4184")),
                    UnitDef("wh", "Wh", d("3600")),
                    UnitDef("kwh", "kWh", d("3600000")),
                    UnitDef("ev", "eV", d("1.602176634E-19")),
                    UnitDef("btu", "BTU", d("1055.05585262"))
                )
            ),
            UnitCategory(
                "pressure", "Presión", UnitDef("pa", "Pa", d("1")),
                listOf(
                    UnitDef("pa", "Pa", d("1")),
                    UnitDef("kpa", "kPa", d("1000")),
                    UnitDef("bar", "bar", d("100000")),
                    UnitDef("atm", "atm", d("101325")),
                    UnitDef("psi", "psi", d("6894.757293168")),
                    UnitDef("mmhg", "mmHg", d("133.322387415"))
                )
            ),
            UnitCategory(
                "data", "Datos", UnitDef("byte", "B", d("1")),
                listOf(
                    UnitDef("bit", "bit", d("0.125")),
                    UnitDef("byte", "B", d("1")),
                    UnitDef("kb", "kB", d("1000")),
                    UnitDef("kib", "KiB", d("1024")),
                    UnitDef("mb", "MB", d("1000000")),
                    UnitDef("mib", "MiB", d("1048576")),
                    UnitDef("gb", "GB", d("1000000000")),
                    UnitDef("gib", "GiB", d("1073741824")),
                    UnitDef("tb", "TB", d("1000000000000"))
                )
            ),
            UnitCategory(
                "angle", "Ángulo", UnitDef("rad", "rad", d("1")),
                listOf(
                    UnitDef("rad", "rad", d("1")),
                    UnitDef("deg", "°", d("0.017453292519943295769236907684886")),
                    UnitDef("grad", "grad", d("0.015707963267948966192313216916398")),
                    UnitDef("turn", "vuelta", d("6.283185307179586476925286766559"))
                )
            )
        )
    }

    fun category(id: String): UnitCategory? = categories.firstOrNull { it.id == id }

    /** Converts [value] from unit [from] to unit [to] inside [categoryId]. */
    fun convert(categoryId: String, fromId: String, toId: String, value: BigDecimal): BigDecimal {
        val cat = category(categoryId) ?: throw CalcException(CalcErrorKind.UNSUPPORTED, "Unknown category")
        val from = cat.units.firstOrNull { it.id == fromId }
            ?: throw CalcException(CalcErrorKind.UNSUPPORTED, "Unknown unit $fromId")
        val to = cat.units.firstOrNull { it.id == toId }
            ?: throw CalcException(CalcErrorKind.UNSUPPORTED, "Unknown unit $toId")
        val base = value.multiply(from.factor).add(from.offset)
        return base.subtract(to.offset).divide(to.factor, MathContext(28, RoundingMode.HALF_EVEN))
    }
}

/** Physical and mathematical constants available from the calculator keypad and the reference screen. */
data class PhysicalConstant(
    val id: String,
    val symbol: String,
    val name: String,
    val value: String,
    val unit: String
) {
    fun asCalcValue(): CalcValue = CalcValue.Real(BigDecimal(value))
}

object ConstantsLibrary {
    val math: List<PhysicalConstant> = listOf(
        PhysicalConstant("pi", "π", "Número pi", "3.14159265358979323846264338327950288", ""),
        PhysicalConstant("e", "e", "Número de Euler", "2.71828182845904523536028747135266250", ""),
        PhysicalConstant("phi", "φ", "Número áureo", "1.61803398874989484820458683436563812", ""),
        PhysicalConstant("sqrt2", "√2", "Raíz cuadrada de 2", "1.41421356237309504880168872420969808", ""),
        PhysicalConstant("sqrt3", "√3", "Raíz cuadrada de 3", "1.73205080756887729352744634150587237", ""),
        PhysicalConstant("ln2", "ln 2", "Logaritmo natural de 2", "0.69314718055994530941723212145817657", ""),
        PhysicalConstant("euler", "γ", "Constante de Euler–Mascheroni", "0.57721566490153286060651209008240243", ""),
        PhysicalConstant("catalan", "G", "Constante de Catalan", "0.91596559417721901505460351493238411", "")
    )

    val physics: List<PhysicalConstant> = listOf(
        PhysicalConstant("c", "c", "Velocidad de la luz", "299792458", "m/s"),
        PhysicalConstant("g", "g₀", "Aceleración estándar de la gravedad", "9.80665", "m/s²"),
        PhysicalConstant("G", "G", "Constante de gravitación universal", "6.6743E-11", "m³/(kg·s²)"),
        PhysicalConstant("h", "h", "Constante de Planck", "6.62607015E-34", "J·s"),
        PhysicalConstant("hbar", "ħ", "Constante de Planck reducida", "1.054571817E-34", "J·s"),
        PhysicalConstant("k", "k_B", "Constante de Boltzmann", "1.380649E-23", "J/K"),
        PhysicalConstant("Na", "N_A", "Número de Avogadro", "6.02214076E23", "1/mol"),
        PhysicalConstant("R", "R", "Constante de los gases", "8.31446261815324", "J/(mol·K)"),
        PhysicalConstant("e0", "ε₀", "Permitividad del vacío", "8.8541878128E-12", "F/m"),
        PhysicalConstant("mu0", "μ₀", "Permeabilidad del vacío", "1.25663706212E-6", "H/m"),
        PhysicalConstant("me", "m_e", "Masa del electrón", "9.1093837015E-31", "kg"),
        PhysicalConstant("mp", "m_p", "Masa del protón", "1.67262192369E-27", "kg"),
        PhysicalConstant("mn", "m_n", "Masa del neutrón", "1.67492749804E-27", "kg"),
        PhysicalConstant("qe", "q_e", "Carga elemental", "1.602176634E-19", "C"),
        PhysicalConstant("sigma", "σ", "Constante de Stefan–Boltzmann", "5.670374419E-8", "W/(m²·K⁴)"),
        PhysicalConstant("atm", "atm", "Presión atmosférica estándar", "101325", "Pa"),
        PhysicalConstant("Ry", "R_∞", "Constante de Rydberg", "10973731.568160", "1/m"),
        PhysicalConstant("a0", "a₀", "Radio de Bohr", "5.29177210903E-11", "m"),
        PhysicalConstant("muB", "μ_B", "Magnetón de Bohr", "9.2740100783E-24", "J/T"),
        PhysicalConstant("alpha", "α", "Constante de estructura fina", "0.0072973525693", "")
    )

    fun all(): List<PhysicalConstant> = math + physics
}
